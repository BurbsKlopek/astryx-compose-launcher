package com.astryxtv.composelauncher.data

import com.astryxtv.composelauncher.platform.PlatformBridge
import java.io.BufferedInputStream
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.pow

private val AP_WHITESPACE_RE = Regex("\\s+")
private const val RAOP_IDLE_PREEMPT_MS = 20_000L
private const val RAOP_INACTIVE_TIMEOUT_MS = 30_000L

const val AIRPLAY_VIDEO_PORT = 7000
const val AIRPLAY_AUDIO_PORT = 5000
private const val MAX_AIRPLAY_HTTP_CONNS = 8
private const val MAX_RAOP_CONNS = 8
private const val MAX_AP_CONNS_PER_IP = 4
private const val MAX_AIRPLAY_HEADERS = 64
private const val MAX_AIRPLAY_LINE_BYTES = 8192
private const val AIRPLAY_SEC_HEADERS = "X-Content-Type-Options: nosniff\r\nCache-Control: no-store\r\n"

data class AirPlayStatus(
    val running: Boolean = false,
    val nsdOk: Boolean = false,
    val deviceName: String = "Manticore TV",
    val deviceId: String = "",
    val audioActive: Boolean = false,
    val videoActive: Boolean = false,
    val photoActive: Boolean = false,
    val nowPlayingTitle: String = "",
    val nowPlayingArtist: String = "",
    val clientIp: String = "",
    val lastEvent: String = "",
)

private class ActiveRaopSession(
    val sessionId: String,
    val clientIp: InetAddress,
    val stop: AtomicBoolean,
    val recording: AtomicBoolean = AtomicBoolean(false),
    val resetSsrc: AtomicBoolean = AtomicBoolean(false),
    val lastActivityMs: AtomicLong = AtomicLong(System.currentTimeMillis()),
) {
    @Volatile
    var audioUdp: DatagramSocket? = null
    @Volatile
    var ctrlUdp: DatagramSocket? = null
    @Volatile
    var timingUdp: DatagramSocket? = null
    @Volatile
    var threads: List<Thread> = emptyList()

    fun closeAll(joinMs: Long = 200L) {
        stop.set(true)
        recording.set(false)
        runCatching { audioUdp?.close() }
        runCatching { ctrlUdp?.close() }
        runCatching { timingUdp?.close() }
        for (t in threads) {
            if (t !== Thread.currentThread()) {
                runCatching { t.join(joinMs) }
            }
        }
        threads = emptyList()
    }
}

class AirPlayReceiver(private val bridge: PlatformBridge) {
    private val runStopRef = AtomicReference(AtomicBoolean(true))
    private val statusRef = AtomicReference(AirPlayStatus())
    private val activeRaopSession = AtomicReference<ActiveRaopSession?>(null)
    private val activeClientSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val clientPool = ThreadPoolExecutor(
        0,
        MAX_AIRPLAY_HTTP_CONNS + MAX_RAOP_CONNS,
        30L,
        TimeUnit.SECONDS,
        SynchronousQueue(),
        { r -> Thread(r, "AstryxAirPlayClient").apply { isDaemon = true } },
    )

    @Volatile
    private var videoSocket: ServerSocket? = null

    @Volatile
    private var audioSocket: ServerSocket? = null

    @Volatile
    private var videoThread: Thread? = null

    @Volatile
    private var audioThread: Thread? = null

    @Volatile
    private var lastCacheDir: String = ""

    @Volatile
    private var onStateChangedCb: () -> Unit = {}

    fun snapshot(): AirPlayStatus = statusRef.get()

    private fun updateStatus(transform: (AirPlayStatus) -> AirPlayStatus) {
        statusRef.updateAndGet(transform)
    }

    fun stopActiveAudioSession() {
        val prev = activeRaopSession.getAndSet(null)
        prev?.closeAll(250L)
        bridge.airPlayAudioStop()
        updateStatus { st ->
            st.copy(
                audioActive = false,
                nowPlayingTitle = "",
                nowPlayingArtist = "",
                lastEvent = if (st.running) "AirPlay Audio Ready" else st.lastEvent,
            )
        }
        onStateChangedCb()
    }

    fun start(
        deviceName: String,
        deviceId: String,
        cacheDir: String,
        localIp: String,
        videoHttpEnabled: Boolean,
        onStateChanged: () -> Unit,
    ) {
        stop()
        lastCacheDir = cacheDir
        onStateChangedCb = onStateChanged
        val cleanName = if (deviceName.trim().isEmpty()) "Manticore TV" else deviceName.trim()
        val cleanId = if (deviceId.trim().isEmpty()) "AA:BB:CC:DD:EE:FF" else deviceId.trim()

        val nsdOk = bridge.startAirPlayNsd(cleanName, cleanId, AIRPLAY_AUDIO_PORT)
        val myStop = AtomicBoolean(false)
        runStopRef.set(myStop)
        statusRef.set(
            AirPlayStatus(
                running = true,
                nsdOk = nsdOk,
                deviceName = cleanName,
                deviceId = cleanId,
                lastEvent = if (nsdOk) {
                    if (videoHttpEnabled) {
                        "Listening on Wi-Fi ($cleanName)"
                    } else {
                        "AirPlay Audio Ready ($cleanName)"
                    }
                } else {
                    "Listening on ports :5000 / :7000 (mDNS busy)"
                },
            ),
        )
        onStateChanged()

        if (videoHttpEnabled) {
            val vThread = Thread({
                val sock = bindWithRetry(AIRPLAY_VIDEO_PORT, myStop)
                if (sock == null) {
                    if (!myStop.get()) {
                        updateStatus { it.copy(lastEvent = "Port :$AIRPLAY_VIDEO_PORT busy (Audio only)") }
                        onStateChanged()
                    }
                    return@Thread
                }
                if (myStop.get()) {
                    runCatching { sock.close() }
                    return@Thread
                }
                videoSocket = sock
                val activeConns = AtomicInteger(0)
                val perIp = ConcurrentHashMap<InetAddress, Int>()
                while (!myStop.get()) {
                    val client = try {
                        sock.accept()
                    } catch (_: SocketTimeoutException) {
                        continue
                    } catch (_: Exception) {
                        if (myStop.get()) break
                        Thread.sleep(50)
                        continue
                    }
                    val peerIp = normalizeIp(client.inetAddress ?: run {
                        runCatching { client.close() }
                        continue
                    })
                    if (!isLanPeerIp(peerIp, allowLoopback = false)) {
                        runCatching { client.close() }
                        continue
                    }
                    val guard = ConnGuard(activeConns, perIp, peerIp, MAX_AIRPLAY_HTTP_CONNS, MAX_AP_CONNS_PER_IP)
                    if (!guard.acquired) {
                        runCatching { client.close() }
                        continue
                    }
                    try {
                        clientPool.execute {
                            activeClientSockets.add(client)
                            guard.use {
                                try {
                                    handleAirPlayHttpConn(
                                        client,
                                        peerIp.hostAddress ?: "",
                                        localIp,
                                        cleanId,
                                        cacheDir,
                                        myStop,
                                        onStateChanged,
                                    )
                                } catch (_: Throwable) {
                                } finally {
                                    activeClientSockets.remove(client)
                                    runCatching { client.close() }
                                }
                            }
                        }
                    } catch (_: Throwable) {
                        guard.close()
                        runCatching { client.close() }
                    }
                }
                runCatching { sock.close() }
            }, "AstryxAirPlayVideo").apply { isDaemon = true }
            videoThread = vThread
            vThread.start()
        }

        val aThread = Thread({
            val sock = bindWithRetry(AIRPLAY_AUDIO_PORT, myStop)
            if (sock == null) {
                if (!myStop.get()) {
                    updateStatus { it.copy(running = false, lastEvent = "AirPlay port :$AIRPLAY_AUDIO_PORT unavailable") }
                    onStateChanged()
                }
                return@Thread
            }
            if (myStop.get()) {
                runCatching { sock.close() }
                return@Thread
            }
            audioSocket = sock
            val activeConns = AtomicInteger(0)
            val perIp = ConcurrentHashMap<InetAddress, Int>()
            while (!myStop.get()) {
                val client = try {
                    sock.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: Exception) {
                    if (myStop.get()) break
                    Thread.sleep(50)
                    continue
                }
                val peerIp = normalizeIp(client.inetAddress ?: run {
                    runCatching { client.close() }
                    continue
                })
                if (!isLanPeerIp(peerIp, allowLoopback = false)) {
                    runCatching { client.close() }
                    continue
                }
                val guard = ConnGuard(activeConns, perIp, peerIp, MAX_RAOP_CONNS, MAX_AP_CONNS_PER_IP)
                if (!guard.acquired) {
                    runCatching { client.close() }
                    continue
                }
                try {
                    clientPool.execute {
                        activeClientSockets.add(client)
                        guard.use {
                            try {
                                handleRaopRtspConn(client, peerIp, myStop, onStateChanged)
                            } catch (_: Throwable) {
                            } finally {
                                activeClientSockets.remove(client)
                                runCatching { client.close() }
                            }
                        }
                    }
                } catch (_: Throwable) {
                    guard.close()
                    runCatching { client.close() }
                }
            }
            runCatching { sock.close() }
        }, "AstryxAirPlayAudio").apply { isDaemon = true }
        audioThread = aThread
        aThread.start()
    }

    fun stop() {
        runStopRef.getAndSet(AtomicBoolean(true)).set(true)
        activeRaopSession.getAndSet(null)?.closeAll(250L)
        bridge.stopAirPlayNsd()
        bridge.airPlayAudioStop()
        runCatching { videoSocket?.close() }
        runCatching { audioSocket?.close() }
        videoSocket = null
        audioSocket = null
        for (sock in activeClientSockets) {
            runCatching { sock.close() }
        }
        activeClientSockets.clear()
        videoThread?.let { runCatching { it.join(600) } }
        audioThread?.let { runCatching { it.join(600) } }
        videoThread = null
        audioThread = null
        if (lastCacheDir.isNotEmpty()) {
            runCatching {
                File(lastCacheDir).listFiles()?.forEach { f ->
                    if (f.name.startsWith("airplay_photo_")) f.delete()
                }
            }
        }
        updateStatus {
            it.copy(
                running = false,
                nsdOk = false,
                audioActive = false,
                videoActive = false,
                photoActive = false,
                nowPlayingTitle = "",
                nowPlayingArtist = "",
                lastEvent = "AirPlay Receiver Off",
            )
        }
    }

    private fun bindWithRetry(port: Int, stop: AtomicBoolean): ServerSocket? {
        repeat(6) { attempt ->
            if (stop.get()) return null
            val sock = runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port), 16)
                    soTimeout = 500
                }
            }.getOrNull()
            if (sock != null) return sock
            if (attempt < 5) Thread.sleep(150)
        }
        return null
    }

    private fun bindUdpDualStack(): DatagramSocket? = runCatching {
        DatagramSocket(0).apply {
            reuseAddress = true
            soTimeout = 200
        }
    }.getOrNull()

    private fun airplayHttpBodyCap(method: String, path: String): Pair<Int, Long> = when (method.uppercase() to path) {
        "PUT" to "/photo" -> (16 * 1024 * 1024) to 25_000L
        "POST" to "/play", "PUT" to "/setProperty", "POST" to "/getProperty" -> (256 * 1024) to 10_000L
        else -> (64 * 1024) to 10_000L
    }

    private fun handleAirPlayHttpConn(
        socket: Socket,
        clientIp: String,
        localIp: String,
        deviceId: String,
        cacheDir: String,
        myStop: AtomicBoolean,
        onStateChanged: () -> Unit,
    ) {
        socket.soTimeout = 10_000
        val reader = BufferedInputStream(socket.getInputStream())
        var emptyLines = 0

        while (!myStop.get()) {
            val hdrDeadline = System.currentTimeMillis() + 15_000L
            val reqLine = readLineLimited(reader, socket, MAX_AIRPLAY_LINE_BYTES, hdrDeadline, stopCheck = { myStop.get() }) ?: break
            val reqTrimmed = reqLine.trim()
            if (reqTrimmed.isEmpty()) {
                emptyLines++
                if (emptyLines > 3) break
                continue
            }
            emptyLines = 0

            val parts = reqTrimmed.split(AP_WHITESPACE_RE)
            val method = parts.getOrNull(0) ?: "GET"
            val rawTarget = parts.getOrNull(1) ?: "/"
            val httpVer = parts.getOrNull(2).orEmpty()
            val qIdx = rawTarget.indexOf('?')
            val path = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
            val query = if (qIdx >= 0) rawTarget.substring(qIdx + 1) else ""

            var contentLenSeen = false
            var contentLen = 0
            var invalidFraming = false
            var closeConn = false
            var hostHdr = ""
            var hostSeen = false
            var browserOriginHdr = false
            var hdrCount = 0

            while (true) {
                val hdr = readLineLimited(reader, socket, MAX_AIRPLAY_LINE_BYTES, hdrDeadline, stopCheck = { myStop.get() }) ?: return
                val h = hdr.trim()
                if (h.isEmpty()) break
                hdrCount++
                if (hdrCount > MAX_AIRPLAY_HEADERS) return
                val colon = h.indexOf(':')
                if (colon > 0) {
                    val k = h.substring(0, colon)
                    val v = h.substring(colon + 1).trim()
                    when {
                        k.equals("Transfer-Encoding", true) -> invalidFraming = true
                        k.equals("Content-Length", true) -> {
                            if (contentLenSeen) invalidFraming = true
                            contentLenSeen = true
                            val parsed = v.toIntOrNull()
                            if (parsed == null || parsed < 0) invalidFraming = true else contentLen = parsed
                        }
                        k.equals("Connection", true) && v.equals("close", true) -> closeConn = true
                        k.equals("Host", true) -> {
                            if (hostSeen) invalidFraming = true
                            hostSeen = true
                            hostHdr = v
                        }
                        k.equals("Origin", true) || k.equals("Referer", true) || k.equals("Sec-Fetch-Site", true) -> {
                            browserOriginHdr = true
                        }
                    }
                }
            }

            if (invalidFraming) {
                sendHttp(socket, "400 Bad Request", "text/plain", "Invalid request framing", true)
                break
            }
            if (browserOriginHdr) {
                sendHttp(socket, "403 Forbidden", "text/plain", "Cross-origin requests disallowed", true)
                break
            }
            if ((httpVer.equals("HTTP/1.1", true) && hostHdr.isEmpty()) ||
                (hostHdr.isNotEmpty() && !isAllowedHost(hostHdr, localIp, AIRPLAY_VIDEO_PORT, allowLoopback = false, requirePort = true))
            ) {
                sendHttp(socket, "403 Forbidden", "text/plain", "Untrusted Host header", true)
                break
            }

            val (cap, bodyDur) = airplayHttpBodyCap(method, path)
            if (contentLen > cap) {
                sendHttp(socket, "413 Payload Too Large", "text/plain", "Payload Too Large", true)
                break
            }
            val body = readBodyChunked(reader, socket, contentLen, System.currentTimeMillis() + bodyDur, stopCheck = { myStop.get() }) ?: break

            when (method.uppercase() to path) {
                "GET" to "/server-info", "GET" to "/info" -> {
                    val escId = xmlEscape(deviceId)
                    val plist = """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>deviceid</key><string>$escId</string>
  <key>features</key><integer>59</integer>
  <key>macAddress</key><string>$escId</string>
  <key>model</key><string>AppleTV3,2</string>
  <key>protovers</key><string>1.0</string>
  <key>srcvers</key><string>220.68</string>
</dict>
</plist>
"""
                    sendHttp(socket, "200 OK", "text/x-apple-plist+xml", plist, closeConn)
                }
                "POST" to "/play" -> {
                    val snap = bridge.getCastPlayback()
                    if (snap.active && snap.source != "AirPlay") {
                        sendHttp(socket, "409 Conflict", "text/plain", "Active non-AirPlay session", closeConn)
                    } else {
                        val (url, startPos) = parseAirPlayPlayBody(body)
                        when {
                            url.isEmpty() -> sendHttp(socket, "400 Bad Request", "text/plain", "Missing Content-Location", closeConn)
                            !isSafeHttpUrl(url) -> sendHttp(socket, "400 Bad Request", "text/plain", "Invalid Content-Location URL", closeConn)
                            else -> {
                                val title = extractTitleFromUrl(url)
                                val ok = bridge.castPlayVideo(url, title, "AirPlay", startPos)
                                updateStatus {
                                    it.copy(
                                        videoActive = ok,
                                        photoActive = false,
                                        nowPlayingTitle = title,
                                        clientIp = clientIp,
                                        lastEvent = if (ok) "Playing video from $clientIp" else "Failed to start video player",
                                    )
                                }
                                onStateChanged()
                                sendHttp(socket, "200 OK", "text/parameters", "", closeConn)
                            }
                        }
                    }
                }
                "POST" to "/rate" -> {
                    val snap = bridge.getCastPlayback()
                    if (snap.active && snap.source != "AirPlay") {
                        sendHttp(socket, "409 Conflict", "text/plain", "Active non-AirPlay session", closeConn)
                    } else {
                        val rate = queryParam(query, "value")?.toFloatOrNull()?.takeIf { it.isFinite() }
                        if (rate != null) {
                            val clamped = rate.coerceIn(0.0f, 2.0f)
                            bridge.castSetRate(clamped)
                            updateStatus {
                                it.copy(lastEvent = if (clamped <= 0.01f) "AirPlay Paused" else "AirPlay Playing")
                            }
                            onStateChanged()
                            sendHttp(socket, "200 OK", "text/parameters", "", closeConn)
                        } else {
                            sendHttp(socket, "400 Bad Request", "text/plain", "Invalid rate", closeConn)
                        }
                    }
                }
                "GET" to "/scrub" -> {
                    val snap = bridge.getCastPlayback()
                    val owned = !snap.active || snap.source == "AirPlay"
                    val dur = if (owned) snap.durationSec.coerceAtLeast(0.0) else 0.0
                    val pos = if (owned) snap.positionSec.coerceAtLeast(0.0) else 0.0
                    val resp = String.format(Locale.US, "duration: %.6f\nposition: %.6f\n", dur, pos)
                    sendHttp(socket, "200 OK", "text/parameters", resp, closeConn)
                }
                "POST" to "/scrub" -> {
                    val snap = bridge.getCastPlayback()
                    if (snap.active && snap.source != "AirPlay") {
                        sendHttp(socket, "409 Conflict", "text/plain", "Active non-AirPlay session", closeConn)
                    } else {
                        val pos = queryParam(query, "position")?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
                        if (pos != null) {
                            bridge.castSeek(pos)
                            sendHttp(socket, "200 OK", "text/parameters", "", closeConn)
                        } else {
                            sendHttp(socket, "400 Bad Request", "text/plain", "Invalid position", closeConn)
                        }
                    }
                }
                "POST" to "/stop" -> {
                    val snap = bridge.getCastPlayback()
                    if (snap.active && snap.source != "AirPlay") {
                        sendHttp(socket, "409 Conflict", "text/plain", "Active non-AirPlay session", closeConn)
                    } else {
                        bridge.castStop()
                        updateStatus {
                            it.copy(
                                videoActive = false,
                                photoActive = false,
                                nowPlayingTitle = "",
                                lastEvent = "AirPlay Stopped",
                            )
                        }
                        onStateChanged()
                        sendHttp(socket, "200 OK", "text/parameters", "", closeConn)
                    }
                }
                "PUT" to "/photo" -> {
                    val snap = bridge.getCastPlayback()
                    if (snap.active && snap.source != "AirPlay") {
                        sendHttp(socket, "409 Conflict", "text/plain", "Active non-AirPlay session", closeConn)
                    } else if (body.size < 32) {
                        sendHttp(socket, "400 Bad Request", "text/plain", "Empty photo", closeConn)
                    } else {
                        val check = WeatherRepository.validateImageHeader(body)
                        if (check.isFailure) {
                            sendHttp(
                                socket,
                                "400 Bad Request",
                                "text/plain",
                                check.exceptionOrNull()?.message ?: "Invalid photo",
                                closeConn,
                            )
                        } else {
                            val ts = System.currentTimeMillis()
                            val tmpFile = File(cacheDir, "airplay_photo_$ts.tmp")
                            val photoFile = File(cacheDir, "airplay_photo_$ts.img")
                            val writeOk = runCatching {
                                photoFile.parentFile?.mkdirs()
                                tmpFile.writeBytes(body)
                                if (!tmpFile.renameTo(photoFile)) {
                                    tmpFile.delete()
                                    throw java.io.IOException("rename failed")
                                }
                            }.isSuccess
                            if (writeOk && bridge.castShowPhoto(photoFile.absolutePath, "AirPlay")) {
                                File(cacheDir).listFiles()?.forEach { old ->
                                    if (old.name.startsWith("airplay_photo_") && old.name != photoFile.name) old.delete()
                                }
                                updateStatus {
                                    it.copy(
                                        photoActive = true,
                                        videoActive = false,
                                        nowPlayingTitle = "AirPlay Photo",
                                        clientIp = clientIp,
                                        lastEvent = "Displaying photo from $clientIp",
                                    )
                                }
                                onStateChanged()
                                sendHttp(socket, "200 OK", "text/parameters", "", closeConn)
                            } else {
                                tmpFile.delete()
                                photoFile.delete()
                                sendHttp(socket, "500 Internal Server Error", "text/plain", "Photo failed", closeConn)
                            }
                        }
                    }
                }
                "GET" to "/playback-info" -> {
                    val snap = bridge.getCastPlayback()
                    val visible = snap.active && snap.source == "AirPlay"
                    val dur = if (visible) snap.durationSec.coerceAtLeast(0.0) else 0.0
                    val pos = if (visible) snap.positionSec.coerceAtLeast(0.0) else 0.0
                    val rate = if (visible && snap.isPlaying) 1.0 else 0.0
                    val ready = if (visible) "true" else "false"
                    val plist = String.format(
                        Locale.US,
                        """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>duration</key><real>%.3f</real>
  <key>position</key><real>%.3f</real>
  <key>rate</key><real>%.1f</real>
  <key>readyToPlay</key><%s/>
  <key>playbackBufferEmpty</key><false/>
  <key>playbackBufferFull</key><true/>
  <key>playbackLikelyToKeepUp</key><true/>
  <key>loadedTimeRanges</key>
  <array><dict><key>duration</key><real>%.3f</real><key>start</key><real>0.0</real></dict></array>
  <key>seekableTimeRanges</key>
  <array><dict><key>duration</key><real>%.3f</real><key>start</key><real>0.0</real></dict></array>
</dict>
</plist>
""",
                        dur,
                        pos,
                        rate,
                        ready,
                        dur,
                        dur,
                    )
                    sendHttp(socket, "200 OK", "text/x-apple-plist+xml", plist, closeConn)
                }
                "POST" to "/reverse" -> {
                    val hdr = "HTTP/1.1 101 Switching Protocols\r\nUpgrade: PTTH/1.0\r\nConnection: Upgrade\r\n\r\n"
                    runCatching {
                        socket.getOutputStream().write(hdr.toByteArray(Charsets.UTF_8))
                        socket.getOutputStream().flush()
                    }
                    break
                }
                "PUT" to "/setProperty", "POST" to "/getProperty" -> {
                    val emptyPlist = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                        "<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n" +
                        "<plist version=\"1.0\"><dict/></plist>\n"
                    sendHttp(socket, "200 OK", "text/x-apple-plist+xml", emptyPlist, closeConn)
                }
                else -> sendHttp(socket, "404 Not Found", "text/plain", "Not Found", closeConn)
            }

            if (closeConn) break
        }
    }

    private fun handleRaopRtspConn(
        socket: Socket,
        peerIp: InetAddress,
        myStop: AtomicBoolean,
        onStateChanged: () -> Unit,
    ) {
        socket.soTimeout = 1_000
        val reader = BufferedInputStream(socket.getInputStream())
        val clientIpStr = peerIp.hostAddress ?: ""
        var ownedSession: ActiveRaopSession? = null
        var emptyLines = 0

        while (!myStop.get()) {
            val curSess = ownedSession
            if (curSess?.stop?.get() == true) break
            // Wait for next RTSP request line while keeping active UDP audio streaming alive indefinitely
            var reqLine: String? = null
            val idleStart = System.currentTimeMillis()
            while (!myStop.get()) {
                if (curSess?.stop?.get() == true) break
                val now = System.currentTimeMillis()
                val lastAct = curSess?.lastActivityMs?.get() ?: idleStart
                if (now - lastAct > RAOP_INACTIVE_TIMEOUT_MS) {
                    reqLine = null
                    break
                }
                val sliceDeadline = now + 1_000L
                val line = readLineLimited(
                    reader,
                    socket,
                    MAX_AIRPLAY_LINE_BYTES,
                    sliceDeadline,
                    stopCheck = { myStop.get() || curSess?.stop?.get() == true },
                    pollSliceMs = 500L,
                )
                if (line != null) {
                    reqLine = line
                    break
                }
                if (socket.isClosed || socket.isInputShutdown) break
                if (System.currentTimeMillis() < sliceDeadline - 50L) {
                    // Immediate EOF or socket error rather than timeout
                    break
                }
            }
            val safeReqLine = reqLine ?: break
            val reqTrimmed = safeReqLine.trim()
            if (reqTrimmed.isEmpty()) {
                emptyLines++
                if (emptyLines > 3) break
                continue
            }
            emptyLines = 0

            val reqDeadline = System.currentTimeMillis() + 15_000L
            val reqParts = reqTrimmed.split(AP_WHITESPACE_RE)
            val method = reqParts.getOrNull(0).orEmpty()

            var cseq = "1"
            var contentLenSeen = false
            var contentLen = 0
            var invalidFraming = false
            var contentType = ""
            var reqSession = ""
            var hdrCount = 0

            while (true) {
                val hdr = readLineLimited(
                    reader,
                    socket,
                    MAX_AIRPLAY_LINE_BYTES,
                    reqDeadline,
                    stopCheck = { myStop.get() || curSess?.stop?.get() == true },
                )
                if (hdr == null) {
                    invalidFraming = true
                    break
                }
                val h = hdr.trim()
                if (h.isEmpty()) break
                hdrCount++
                if (hdrCount > MAX_AIRPLAY_HEADERS) {
                    invalidFraming = true
                    break
                }
                val colon = h.indexOf(':')
                if (colon > 0) {
                    val k = h.substring(0, colon)
                    val v = h.substring(colon + 1).trim()
                    when {
                        k.equals("CSeq", true) -> cseq = sanitizeCseq(v)
                        k.equals("Transfer-Encoding", true) -> invalidFraming = true
                        k.equals("Content-Length", true) -> {
                            if (contentLenSeen) invalidFraming = true
                            contentLenSeen = true
                            val parsed = v.toIntOrNull()
                            if (parsed == null || parsed < 0) invalidFraming = true else contentLen = parsed
                        }
                        k.equals("Content-Type", true) -> contentType = v
                        k.equals("Session", true) -> reqSession = v
                    }
                }
            }

            if (invalidFraming) {
                sendRtspStatus(socket, "400 Bad Request", cseq, emptyList(), ByteArray(0))
                break
            }
            val rtspBodyCap = if (method == "SET_PARAMETER" || method == "ANNOUNCE") 256 * 1024 else 64 * 1024
            if (contentLen > rtspBodyCap) {
                sendRtspStatus(socket, "413 Request Entity Too Large", cseq, emptyList(), ByteArray(0))
                break
            }
            val body = readBodyChunked(
                reader,
                socket,
                contentLen,
                reqDeadline,
                stopCheck = { myStop.get() || curSess?.stop?.get() == true },
            ) ?: break
            curSess?.lastActivityMs?.set(System.currentTimeMillis())

            fun verifySession(): Boolean {
                val myId = ownedSession?.sessionId ?: return false
                return reqSession.isEmpty() || reqSession == myId
            }

            when (method) {
                "OPTIONS" -> {
                    sendRtsp(
                        socket,
                        cseq,
                        listOf(
                            "Public" to "ANNOUNCE, SETUP, RECORD, PAUSE, FLUSH, TEARDOWN, OPTIONS, GET_PARAMETER, SET_PARAMETER",
                            "Audio-Jack-Status" to "connected; type=analog",
                        ),
                    )
                }
                "ANNOUNCE" -> {
                    val curActive = activeRaopSession.get()
                    if (curActive == null || curActive.clientIp == peerIp || curActive.stop.get()) {
                        updateStatus {
                            it.copy(
                                clientIp = clientIpStr,
                                lastEvent = "AirPlay Audio handshake from $clientIpStr",
                            )
                        }
                    }
                    sendRtsp(socket, cseq, emptyList())
                }
                "SETUP" -> {
                    ownedSession?.closeAll(200L)
                    ownedSession = null

                    val newSessId = generateSessionId()
                    val newStop = AtomicBoolean(false)
                    val newSession = ActiveRaopSession(newSessId, peerIp, newStop)
                    var busyOther = false
                    var evicted: ActiveRaopSession? = null
                    val nowMs = System.currentTimeMillis()
                    synchronized(activeRaopSession) {
                        val cur = activeRaopSession.get()
                        if (cur != null) {
                            val staleIdle = !cur.recording.get() && (nowMs - cur.lastActivityMs.get() > RAOP_IDLE_PREEMPT_MS)
                            if (cur.clientIp != peerIp && !cur.stop.get() && !staleIdle) {
                                busyOther = true
                            } else {
                                evicted = cur
                                cur.stop.set(true)
                            }
                        }
                        if (!busyOther) {
                            activeRaopSession.set(newSession)
                        }
                    }
                    if (busyOther) {
                        sendRtspStatus(socket, "453 Not Enough Bandwidth", cseq, emptyList(), ByteArray(0))
                        continue
                    }
                    evicted?.closeAll(200L)

                    val audioUdp = bindUdpDualStack()
                    val ctrlUdp = bindUdpDualStack()
                    val timingUdp = bindUdpDualStack()
                    if (audioUdp == null || ctrlUdp == null || timingUdp == null) {
                        runCatching { audioUdp?.close() }
                        runCatching { ctrlUdp?.close() }
                        runCatching { timingUdp?.close() }
                        synchronized(activeRaopSession) {
                            if (activeRaopSession.get()?.sessionId == newSessId) {
                                activeRaopSession.set(null)
                            }
                        }
                        sendRtspStatus(socket, "500 Internal Server Error", cseq, emptyList(), ByteArray(0))
                        break
                    }
                    newSession.audioUdp = audioUdp
                    newSession.ctrlUdp = ctrlUdp
                    newSession.timingUdp = timingUdp
                    ownedSession = newSession

                    val audioPort = audioUdp.localPort
                    val ctrlPort = ctrlUdp.localPort
                    val timingPort = timingUdp.localPort

                    if (myStop.get() || newStop.get()) {
                        newSession.closeAll(100L)
                        break
                    }
                    bridge.airPlayAudioStart(44_100, 2)
                    if (myStop.get() || newStop.get()) {
                        bridge.airPlayAudioStop()
                        newSession.closeAll(100L)
                        break
                    }

                    val tAudio = Thread({
                        val pktBuf = ByteArray(4096)
                        val leBuf = ByteArray(4096)
                        var pinnedSsrc: Long? = null
                        val dp = DatagramPacket(pktBuf, pktBuf.size)
                        while (!myStop.get() && !newStop.get()) {
                            try {
                                audioUdp.receive(dp)
                                if (newSession.resetSsrc.compareAndSet(true, false)) {
                                    pinnedSsrc = null
                                }
                                val srcIp = dp.address?.let(::normalizeIp)
                                val n = dp.length
                                if (srcIp == peerIp && n > 12 && (pktBuf[1].toInt() and 0x7F) == 96) {
                                    newSession.lastActivityMs.set(System.currentTimeMillis())
                                    if (!newSession.recording.get()) continue
                                    val ssrc = ((pktBuf[8].toLong() and 0xFF) shl 24) or
                                        ((pktBuf[9].toLong() and 0xFF) shl 16) or
                                        ((pktBuf[10].toLong() and 0xFF) shl 8) or
                                        (pktBuf[11].toLong() and 0xFF)
                                    if (pinnedSsrc == null) {
                                        pinnedSsrc = ssrc
                                    } else if (pinnedSsrc != ssrc) {
                                        continue
                                    }
                                    val evenLen = (n - 12) and 1.inv()
                                    if (evenLen > 0) {
                                        var i = 0
                                        while (i < evenLen) {
                                            leBuf[i] = pktBuf[12 + i + 1]
                                            leBuf[i + 1] = pktBuf[12 + i]
                                            i += 2
                                        }
                                        bridge.airPlayAudioWrite(leBuf, evenLen)
                                    }
                                }
                            } catch (_: SocketTimeoutException) {
                            } catch (_: Exception) {
                                break
                            }
                        }
                        runCatching { audioUdp.close() }
                    }, "AstryxRaopAudio").apply { isDaemon = true }

                    val tCtrl = Thread({
                        val buf = ByteArray(1024)
                        val dp = DatagramPacket(buf, buf.size)
                        while (!myStop.get() && !newStop.get()) {
                            try {
                                ctrlUdp.receive(dp)
                            } catch (_: SocketTimeoutException) {
                            } catch (_: Exception) {
                                break
                            }
                        }
                        runCatching { ctrlUdp.close() }
                    }, "AstryxRaopCtrl").apply { isDaemon = true }

                    val tTiming = Thread({
                        val buf = ByteArray(256)
                        val dp = DatagramPacket(buf, buf.size)
                        while (!myStop.get() && !newStop.get()) {
                            try {
                                timingUdp.receive(dp)
                                val srcIp = dp.address?.let(::normalizeIp)
                                val n = dp.length
                                if (srcIp == peerIp && n >= 32 && (buf[1].toInt() and 0x7F) == 0x52) {
                                    newSession.lastActivityMs.set(System.currentTimeMillis())
                                    val nowNtp = currentNtp64()
                                    val resp = ByteArray(32)
                                    resp[0] = 0x80.toByte()
                                    resp[1] = 0xD3.toByte()
                                    resp[2] = buf[2]
                                    resp[3] = buf[3]
                                    System.arraycopy(buf, 24, resp, 8, 8)
                                    System.arraycopy(nowNtp, 0, resp, 16, 8)
                                    System.arraycopy(nowNtp, 0, resp, 24, 8)
                                    timingUdp.send(DatagramPacket(resp, resp.size, dp.address, dp.port))
                                }
                            } catch (_: SocketTimeoutException) {
                            } catch (_: Exception) {
                                break
                            }
                        }
                        runCatching { timingUdp.close() }
                    }, "AstryxRaopTiming").apply { isDaemon = true }

                    newSession.threads = listOf(tAudio, tCtrl, tTiming)
                    tAudio.start()
                    tCtrl.start()
                    tTiming.start()

                    val transportHdr =
                        "RTP/AVP/UDP;unicast;mode=record;server_port=$audioPort;control_port=$ctrlPort;timing_port=$timingPort"
                    sendRtsp(
                        socket,
                        cseq,
                        listOf(
                            "Transport" to transportHdr,
                            "Session" to newSessId,
                            "Audio-Jack-Status" to "connected; type=analog",
                        ),
                    )
                }
                "RECORD" -> {
                    if (!verifySession()) {
                        sendRtspStatus(socket, "454 Session Not Found", cseq, emptyList(), ByteArray(0))
                        continue
                    }
                    ownedSession?.resetSsrc?.set(true)
                    ownedSession?.recording?.set(true)
                    ownedSession?.lastActivityMs?.set(System.currentTimeMillis())
                    updateStatus {
                        it.copy(
                            audioActive = true,
                            clientIp = clientIpStr,
                            lastEvent = "Streaming AirPlay Audio from $clientIpStr",
                        )
                    }
                    onStateChanged()
                    sendRtsp(
                        socket,
                        cseq,
                        listOf(
                            "Audio-Latency" to "11025",
                            "Audio-Jack-Status" to "connected; type=analog",
                        ),
                    )
                }
                "GET_PARAMETER" -> {
                    val reqTxt = body.toString(Charsets.UTF_8)
                    if (reqTxt.contains("volume")) {
                        sendRtspBody(
                            socket,
                            cseq,
                            listOf("Content-Type" to "text/parameters"),
                            "volume: 0.000000\r\n".toByteArray(Charsets.UTF_8),
                        )
                    } else {
                        sendRtsp(socket, cseq, emptyList())
                    }
                }
                "POST" -> sendRtsp(socket, cseq, emptyList())
                "GET" -> {
                    val devName = xmlEscape(statusRef.get().deviceName)
                    val plist = """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>audioLatencies</key><array><dict><key>inputLatencyMicros</key><integer>0</integer><key>outputLatencyMicros</key><integer>250000</integer><key>type</key><integer>100</integer></dict></array>
  <key>features</key><integer>59</integer>
  <key>model</key><string>Shairport</string>
  <key>name</key><string>$devName</string>
  <key>sourceVersion</key><string>130.14</string>
</dict>
</plist>
"""
                    sendRtspBody(
                        socket,
                        cseq,
                        listOf("Content-Type" to "text/x-apple-plist+xml"),
                        plist.toByteArray(Charsets.UTF_8),
                    )
                }
                "SET_PARAMETER" -> {
                    if (!verifySession()) {
                        sendRtspStatus(socket, "454 Session Not Found", cseq, emptyList(), ByteArray(0))
                        continue
                    }
                    if (contentType.contains("text/parameters", ignoreCase = true)) {
                        val txt = body.toString(Charsets.UTF_8)
                        for (line in txt.lines()) {
                            val idx = line.indexOf(':')
                            if (idx > 0) {
                                val k = line.substring(0, idx).trim()
                                val v = line.substring(idx + 1).trim()
                                if (k.equals("volume", ignoreCase = true)) {
                                    val db = v.toFloatOrNull()
                                    if (db != null && db.isFinite()) {
                                        val gain = if (db <= -144.0f) {
                                            0.0f
                                        } else {
                                            10f.pow(db / 20.0f).coerceIn(0.0f, 1.0f)
                                        }
                                        bridge.airPlayAudioSetVolume(gain)
                                    }
                                }
                            }
                        }
                    } else if (contentType.contains("application/x-dmap-tagged", ignoreCase = true)) {
                        val (title, artist) = parseDmapMetadata(body)
                        if (title != null || artist != null) {
                            updateStatus { st ->
                                st.copy(
                                    nowPlayingTitle = title ?: st.nowPlayingTitle,
                                    nowPlayingArtist = artist ?: st.nowPlayingArtist,
                                )
                            }
                            onStateChanged()
                        }
                    }
                    sendRtsp(socket, cseq, emptyList())
                }
                "FLUSH", "PAUSE" -> {
                    if (!verifySession()) {
                        sendRtspStatus(socket, "454 Session Not Found", cseq, emptyList(), ByteArray(0))
                        continue
                    }
                    ownedSession?.resetSsrc?.set(true)
                    if (method == "PAUSE") ownedSession?.recording?.set(false)
                    bridge.airPlayAudioFlush()
                    sendRtsp(socket, cseq, emptyList())
                }
                "TEARDOWN" -> {
                    if (!verifySession()) {
                        sendRtspStatus(socket, "454 Session Not Found", cseq, emptyList(), ByteArray(0))
                        continue
                    }
                    sendRtsp(socket, cseq, emptyList())
                    break
                }
                else -> sendRtsp(socket, cseq, emptyList())
            }
        }

        val mySess = ownedSession
        mySess?.closeAll(200L)
        var ownedReleased = false
        val myId = mySess?.sessionId
        if (myId != null) {
            synchronized(activeRaopSession) {
                if (activeRaopSession.get()?.sessionId == myId) {
                    activeRaopSession.set(null)
                    ownedReleased = true
                }
            }
        }
        if (ownedReleased) {
            bridge.airPlayAudioStop()
            updateStatus { st ->
                st.copy(
                    audioActive = false,
                    nowPlayingTitle = "",
                    nowPlayingArtist = "",
                    lastEvent = if (st.running) "AirPlay Audio Ready" else st.lastEvent,
                )
            }
            onStateChanged()
        }
    }

    private fun sanitizeCseq(raw: String): String {
        val clean = raw.trim().filter { it.isDigit() }
        return if (clean.isEmpty()) "1" else clean.take(12)
    }

    private fun xmlEscape(s: String): String = buildString(s.length) {
        for (c in s) {
            when (c) {
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '&' -> append("&amp;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(c)
            }
        }
    }

    private fun generateSessionId(): String {
        val bytes = ByteArray(8)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02X".format(it.toInt() and 0xFF) }
    }

    private fun sendHttp(socket: Socket, status: String, ctype: String, body: String, closeConn: Boolean) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val connHdr = if (closeConn) "close" else "keep-alive"
        val hdr = (
            "HTTP/1.1 $status\r\n" +
                "Content-Type: $ctype\r\n" +
                AIRPLAY_SEC_HEADERS +
                "Content-Length: ${bytes.size}\r\n" +
                "Connection: $connHdr\r\n\r\n"
            ).toByteArray(Charsets.UTF_8)
        runCatching {
            val out = socket.getOutputStream()
            out.write(hdr)
            out.write(bytes)
            out.flush()
        }
    }

    private fun queryParam(query: String, key: String): String? {
        for (pair in query.split('&')) {
            val idx = pair.indexOf('=')
            if (idx > 0 && pair.substring(0, idx) == key) {
                return pair.substring(idx + 1)
            }
        }
        return null
    }

    private fun sanitizeFinitePos(v: Double): Double = if (v.isFinite() && v >= 0.0) v else 0.0

    private fun parseAirPlayPlayBody(body: ByteArray): Pair<String, Double> {
        val text = body.toString(Charsets.UTF_8)
        var url = ""
        var startPos = 0.0
        for (line in text.lines()) {
            val idx = line.trim().indexOf(':')
            if (idx > 0) {
                val t = line.trim()
                val k = t.substring(0, idx).trim()
                val v = t.substring(idx + 1).trim()
                when {
                    k.equals("Content-Location", true) -> url = v
                    k.equals("Start-Position", true) -> {
                        v.toDoubleOrNull()?.let { startPos = sanitizeFinitePos(it) }
                    }
                }
            }
        }
        if (url.isEmpty()) {
            url = extractXmlPlistValue(text, "Content-Location", "string").orEmpty()
            val posStr = extractXmlPlistValue(text, "Start-Position", "real")
                ?: extractXmlPlistValue(text, "Start-Position", "integer")
            posStr?.toDoubleOrNull()?.let { startPos = sanitizeFinitePos(it) }
        }
        if (url.isEmpty()) {
            for (scheme in listOf("https://", "http://")) {
                val idx = text.indexOf(scheme)
                if (idx >= 0) {
                    val slice = text.substring(idx)
                    val end = slice.indexOfFirst { it.isISOControl() || it.isWhitespace() || it == '<' || it == '"' }
                    url = if (end >= 0) slice.substring(0, end) else slice
                    break
                }
            }
        }
        return url to sanitizeFinitePos(startPos)
    }

    private fun extractXmlPlistValue(xml: String, key: String, tag: String): String? {
        val needle = "<key>$key</key>"
        val pos = xml.indexOf(needle)
        if (pos < 0) return null
        val rest = xml.substring(pos + needle.length).trimStart()
        val open = "<$tag>"
        val close = "</$tag>"
        if (!rest.startsWith(open)) return null
        val s = open.length
        val e = rest.indexOf(close, startIndex = s)
        if (e < 0) return null
        return rest.substring(s, e)
            .trim()
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
    }

    private fun extractTitleFromUrl(url: String): String {
        val noQ = url.substringBefore('?')
        val seg = noQ.substringAfterLast('/').trim()
        return if (seg.isEmpty() || seg.length > 48) "AirPlay Video" else sanitizeLogStr(seg, 48)
    }

    private fun currentNtp64(): ByteArray {
        val nowMs = System.currentTimeMillis()
        val secsUnix = nowMs / 1000L
        val msRem = nowMs % 1000L
        val ntpSecs = secsUnix + 2_208_988_800L
        val ntpFrac = (msRem shl 32) / 1000L
        val out = ByteArray(8)
        out[0] = ((ntpSecs ushr 24) and 0xFF).toByte()
        out[1] = ((ntpSecs ushr 16) and 0xFF).toByte()
        out[2] = ((ntpSecs ushr 8) and 0xFF).toByte()
        out[3] = (ntpSecs and 0xFF).toByte()
        out[4] = ((ntpFrac ushr 24) and 0xFF).toByte()
        out[5] = ((ntpFrac ushr 16) and 0xFF).toByte()
        out[6] = ((ntpFrac ushr 8) and 0xFF).toByte()
        out[7] = (ntpFrac and 0xFF).toByte()
        return out
    }

    private fun sendRtsp(socket: Socket, cseq: String, headers: List<Pair<String, String>>) {
        sendRtspStatus(socket, "200 OK", cseq, headers, ByteArray(0))
    }

    private fun sendRtspBody(socket: Socket, cseq: String, headers: List<Pair<String, String>>, body: ByteArray) {
        sendRtspStatus(socket, "200 OK", cseq, headers, body)
    }

    private fun sendRtspStatus(
        socket: Socket,
        statusLine: String,
        cseq: String,
        headers: List<Pair<String, String>>,
        body: ByteArray,
    ) {
        val sb = StringBuilder()
        sb.append("RTSP/1.0 ").append(statusLine).append("\r\n")
        sb.append("CSeq: ").append(cseq).append("\r\n")
        sb.append("Server: AirTunes/130.14\r\n")
        for ((k, v) in headers) {
            sb.append(k).append(": ").append(v).append("\r\n")
        }
        if (body.isNotEmpty()) {
            sb.append("Content-Length: ").append(body.size).append("\r\n")
        }
        sb.append("\r\n")
        runCatching {
            val out = socket.getOutputStream()
            out.write(sb.toString().toByteArray(Charsets.UTF_8))
            if (body.isNotEmpty()) out.write(body)
            out.flush()
        }
    }

    private fun parseDmapMetadata(data: ByteArray): Pair<String?, String?> {
        var title: String? = null
        var artist: String? = null

        fun walk(slice: ByteArray, depth: Int) {
            if (depth >= 8) return
            var pos = 0
            while (pos + 8 <= slice.size) {
                val tag = slice.copyOfRange(pos, pos + 4).toString(Charsets.US_ASCII)
                val len = ((slice[pos + 4].toLong() and 0xFF) shl 24) or
                    ((slice[pos + 5].toLong() and 0xFF) shl 16) or
                    ((slice[pos + 6].toLong() and 0xFF) shl 8) or
                    (slice[pos + 7].toLong() and 0xFF)
                val valStart = pos + 8
                val valEnd = (valStart + len).coerceAtMost(slice.size.toLong()).toInt()
                val child = slice.copyOfRange(valStart, valEnd)
                when (tag) {
                    "mlit", "mdcl", "cmst" -> walk(child, depth + 1)
                    "minm" -> {
                        val s = sanitizeLogStr(child.toString(Charsets.UTF_8).trim(), 128)
                        if (s.isNotEmpty()) title = s
                    }
                    "asar" -> {
                        val s = sanitizeLogStr(child.toString(Charsets.UTF_8).trim(), 128)
                        if (s.isNotEmpty()) artist = s
                    }
                }
                pos = if (valEnd <= pos + 8 && len == 0L) pos + 8 else valEnd
            }
        }

        walk(data, 0)
        return title to artist
    }
}
