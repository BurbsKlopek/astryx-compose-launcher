package com.astryxtv.composelauncher.data

import com.astryxtv.composelauncher.platform.PlatformBridge
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

private val WHITESPACE_RE = Regex("\\s+")

const val WEB_COMPANION_PORT = 8787
private const val MAX_WEB_CONNS = 16
private const val MAX_CONNS_PER_IP = 4
private const val MAX_WEB_HEADERS = 64
private const val MAX_WEB_LINE_BYTES = 8192
private const val MAX_WEB_BODY_BYTES = 16 * 1024 * 1024
private const val MAX_QUEUED_VOICE_BYTES = 16L * 1024L * 1024L

private const val SECURITY_HEADERS =
    "X-Content-Type-Options: nosniff\r\n" +
        "X-Frame-Options: DENY\r\n" +
        "Referrer-Policy: no-referrer\r\n" +
        "Cache-Control: no-store\r\n"

private val SUPPORTED_GEMINI_MODELS = setOf(
    "gemini-4-hydrogen",
    "gemini-4-neon",
    "gemini-3.5-flash-lite",
)

sealed interface WebCmd {
    data class SetCity(val city: String) : WebCmd
    data object ClearRam : WebCmd
    data object ToggleOverlay : WebCmd
    data class SetScene(val scene: String) : WebCmd
    data class SetTheme(val theme: String) : WebCmd
    data class CustomWallpaperUploaded(val path: String) : WebCmd
    data class PushA2ui(val payload: String) : WebCmd
    data class ImportConfigJson(val json: String) : WebCmd
    data object TriggerSleep : WebCmd
    data class SetGeminiKey(val key: String) : WebCmd
    data class SetGeminiModel(val model: String) : WebCmd
    data class AskGemini(val prompt: String) : WebCmd
    data class AskGeminiVoice(val bytes: ByteArray, val mime: String) : WebCmd
    data class GeminiA2ui(val prompt: String) : WebCmd
    data class SetScreensaverStyle(val style: String) : WebCmd
    data class CastVideoUrl(val url: String, val title: String) : WebCmd
    data class CastPhotoUploaded(val path: String) : WebCmd
    data object CastPlayPause : WebCmd
    data object CastStop : WebCmd
    data object ToggleAirPlay : WebCmd
    data class SetAirPlayName(val name: String) : WebCmd
}

internal class ConnGuard(
    private val total: AtomicInteger,
    private val perIp: ConcurrentHashMap<InetAddress, Int>,
    private val peerIp: InetAddress,
    private val maxTotal: Int,
    private val maxPerIp: Int,
) : AutoCloseable {
    var acquired: Boolean = false
        private set

    init {
        while (true) {
            val cur = total.get()
            if (cur >= maxTotal) {
                break
            }
            if (total.compareAndSet(cur, cur + 1)) {
                var ok = false
                perIp.compute(peerIp) { _, existing ->
                    val count = existing ?: 0
                    if (count >= maxPerIp) {
                        existing
                    } else {
                        ok = true
                        count + 1
                    }
                }
                if (ok) {
                    acquired = true
                } else {
                    total.decrementAndGet()
                }
                break
            }
        }
    }

    override fun close() {
        if (!acquired) return
        acquired = false
        perIp.computeIfPresent(peerIp) { _, count ->
            if (count <= 1) null else count - 1
        }
        total.decrementAndGet()
    }
}

internal fun normalizeIp(addr: InetAddress): InetAddress {
    if (addr is Inet6Address) {
        val raw = addr.address
        // Check ::ffff:a.b.c.d (InetAddress.getByAddress converts mapped IPv4 automatically, but keep explicit)
        val isV4Mapped = (0 until 10).all { raw[it].toInt() == 0 } &&
            raw[10] == 0xff.toByte() && raw[11] == 0xff.toByte()
        if (isV4Mapped) {
            return InetAddress.getByAddress(raw.copyOfRange(12, 16))
        }
    }
    return addr
}

internal fun isForbiddenIp(ip: InetAddress): Boolean {
    val norm = normalizeIp(ip)
    if (norm.isLoopbackAddress || norm.isAnyLocalAddress || norm.isLinkLocalAddress ||
        norm.isMulticastAddress || norm.isSiteLocalAddress
    ) {
        return true
    }
    if (norm is Inet4Address) {
        val b = norm.address
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        val b2 = b[2].toInt() and 0xFF
        if (b0 == 0 || b0 == 10 || b0 == 127) return true
        if (b0 == 100 && b1 in 64..127) return true
        if (b0 == 169 && b1 == 254) return true
        if (b0 == 172 && b1 in 16..31) return true
        if (b0 == 192 && b1 == 168) return true
        if (b0 == 192 && b1 == 0 && (b2 == 0 || b2 == 2)) return true
        if (b0 == 198 && (b1 == 18 || b1 == 19 || (b1 == 51 && b2 == 100))) return true
        if (b0 == 203 && b1 == 0 && b2 == 113) return true
        if (b0 >= 224) return true
        return false
    }
    if (norm is Inet6Address) {
        val b = norm.address
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        val b2 = b[2].toInt() and 0xFF
        val b3 = b[3].toInt() and 0xFF
        if ((b0 and 0xFE) == 0xFC) return true
        if (b0 == 0x00 && b1 == 0x64 && b2 == 0xFF && b3 == 0x9B) return true
        return false
    }
    return true
}

internal fun parseLiteralIp(raw: String): InetAddress? {
    val s = raw.trim().trimStart('[').trimEnd(']')
    if (s.isEmpty() || s.length > 45) return null
    if (!s.contains(':')) {
        val parts = s.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in 0 until 4) {
            val p = parts[i]
            if (p.isEmpty() || p.length > 3 || !p.all { it.isDigit() }) return null
            if (p.length > 1 && p.startsWith('0')) return null
            val v = p.toIntOrNull() ?: return null
            if (v !in 0..255) return null
            bytes[i] = v.toByte()
        }
        return runCatching { InetAddress.getByAddress(bytes) }.getOrNull()
    }
    if (!s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }) return null
    val colonCount = s.count { it == ':' }
    if (colonCount < 2 || colonCount > 7) return null
    return runCatching { InetAddress.getByName("[$s]") }.getOrNull()
}

internal fun isLanPeerIp(ip: InetAddress, allowLoopback: Boolean): Boolean {
    val norm = normalizeIp(ip)
    if (norm.isLoopbackAddress) return allowLoopback
    if (norm.isAnyLocalAddress || norm.isLinkLocalAddress || norm.isMulticastAddress) return false
    if (norm is Inet4Address) {
        val b = norm.address
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        return b0 == 10 ||
            (b0 == 172 && b1 in 16..31) ||
            (b0 == 192 && b1 == 168)
    }
    if (norm is Inet6Address) {
        val b0 = norm.address[0].toInt() and 0xFF
        return (b0 and 0xFE) == 0xFC
    }
    return false
}

internal fun isNonCanonicalNumericHost(host: String): Boolean {
    val h = host.trim().trimStart('[').trimEnd(']').trimEnd('.').lowercase()
    if (h.isEmpty()) return true
    if (h.toLongOrNull() != null || h.startsWith("0x")) return true
    val parts = h.split('.')
    if (parts.size in 2..4 && parts.all { p -> p.startsWith("0x", true) || (p.isNotEmpty() && p.all { it.isDigit() }) }) {
        if (parts.size != 4) return true
        for (p in parts) {
            if (p.startsWith("0x", true)) return true
            if (p.length > 1 && p.startsWith("0")) return true
            val v = p.toIntOrNull() ?: return true
            if (v !in 0..255) return true
        }
    }
    return false
}

internal fun isSafeHttpUrl(raw: String): Boolean {
    val clean = raw.trim()
    if (clean.isEmpty() || clean.length > 2048) return false
    if (clean.any { it.isISOControl() || it.isWhitespace() }) return false
    val uri = runCatching { URI(clean) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase() ?: return false
    if (scheme != "https") return false
    if (!uri.rawUserInfo.isNullOrEmpty()) return false
    val host = uri.host?.trimEnd('.') ?: return false
    if (host.isEmpty() || host.equals("localhost", true) || host.endsWith(".local", true) || isNonCanonicalNumericHost(host)) {
        return false
    }
    val parsedIp = parseLiteralIp(host)
    if (parsedIp != null && isForbiddenIp(parsedIp)) {
        return false
    }
    return true
}

internal fun isAllowedHost(
    host: String,
    localIp: String,
    expectedPort: Int,
    allowLoopback: Boolean,
    requirePort: Boolean = false,
): Boolean {
    val clean = host.trim()
    if (clean.isEmpty() || clean.any { it == '/' || it == '\\' || it == '@' || it == '?' || it == '#' }) {
        return false
    }
    val hostname: String
    val portStr: String?
    if (clean.startsWith('[')) {
        val end = clean.indexOf(']')
        if (end < 0) return false
        hostname = clean.substring(0, end + 1)
        val rest = clean.substring(end + 1)
        portStr = when {
            rest.isEmpty() -> null
            rest.startsWith(':') -> rest.substring(1)
            else -> return false
        }
    } else {
        val colonIdx = clean.lastIndexOf(':')
        if (colonIdx >= 0) {
            val p = clean.substring(colonIdx + 1)
            if (p.isEmpty() || !p.all { it.isDigit() }) return false
            hostname = clean.substring(0, colonIdx)
            portStr = p
        } else {
            hostname = clean
            portStr = null
        }
    }
    if (portStr != null) {
        if (portStr.toIntOrNull() != expectedPort) return false
    } else if (requirePort) {
        return false
    }
    val lower = hostname.lowercase()
    if (allowLoopback && (lower == "localhost" || lower == "127.0.0.1" || lower == "[::1]")) {
        return true
    }
    val lip = localIp.trim().lowercase()
    if (lip.isNotEmpty() && (lower == lip || lower == "[$lip]")) {
        return true
    }
    val addr = parseLiteralIp(lower) ?: return false
    return isLanPeerIp(addr, allowLoopback)
}

internal fun isSameOrigin(origin: String, host: String): Boolean {
    val cleanHost = host.trim()
    if (cleanHost.isEmpty()) return false
    val trimmed = origin.trim()
    val rest = when {
        trimmed.startsWith("https://", ignoreCase = true) -> trimmed.substring(8)
        trimmed.startsWith("http://", ignoreCase = true) -> trimmed.substring(7)
        else -> return false
    }
    val originAuthority = rest.split('/', '?', '#').firstOrNull().orEmpty()
    return originAuthority.isNotEmpty() && originAuthority.equals(cleanHost, ignoreCase = true)
}

internal fun sanitizeLogStr(raw: String, maxChars: Int): String {
    val sb = StringBuilder(minOf(raw.length, maxChars))
    for (c in raw) {
        if (sb.length >= maxChars) break
        if (!c.isISOControl()) sb.append(c)
    }
    return sb.toString()
}

internal fun readLineLimited(
    reader: BufferedInputStream,
    socket: Socket,
    maxBytes: Int,
    deadlineMs: Long,
    stopCheck: (() -> Boolean)? = null,
    pollSliceMs: Long = 1000L,
): String? {
    val buf = ByteArrayOutputStream(256)
    var lastTimeoutSet = -1
    while (true) {
        if (stopCheck?.invoke() == true) return null
        if (reader.available() == 0) {
            val rem = deadlineMs - System.currentTimeMillis()
            if (rem <= 0) return null
            val slice = rem.coerceIn(50L, pollSliceMs).toInt()
            if (slice != lastTimeoutSet) {
                runCatching { socket.soTimeout = slice }
                lastTimeoutSet = slice
            }
        }
        val b = try {
            reader.read()
        } catch (_: SocketTimeoutException) {
            if (stopCheck?.invoke() == true) return null
            if (System.currentTimeMillis() >= deadlineMs) return null
            continue
        } catch (_: Exception) {
            return null
        }
        if (b == -1) {
            return if (buf.size() == 0) null else buf.toString(Charsets.UTF_8.name())
        }
        if (buf.size() >= maxBytes) return null
        buf.write(b)
        if (b == '\n'.code) {
            return buf.toString(Charsets.UTF_8.name())
        }
    }
}

internal fun readBodyChunked(
    reader: InputStream,
    socket: Socket,
    len: Int,
    deadlineMs: Long,
    stopCheck: (() -> Boolean)? = null,
): ByteArray? {
    if (len == 0) return ByteArray(0)
    if (len < 0) return null
    val out = ByteArrayOutputStream(minOf(len, 16_384))
    val tmp = ByteArray(minOf(len, 16_384))
    var readTotal = 0
    var lastTimeoutSet = -1
    while (readTotal < len) {
        if (stopCheck?.invoke() == true) return null
        val rem = deadlineMs - System.currentTimeMillis()
        if (rem <= 0) return null
        val slice = rem.coerceIn(50L, 2_000L).toInt()
        if (slice != lastTimeoutSet) {
            runCatching { socket.soTimeout = slice }
            lastTimeoutSet = slice
        }
        val want = minOf(tmp.size, len - readTotal)
        val n = try {
            reader.read(tmp, 0, want)
        } catch (_: SocketTimeoutException) {
            if (stopCheck?.invoke() == true) return null
            if (System.currentTimeMillis() >= deadlineMs) return null
            continue
        } catch (_: Exception) {
            return null
        }
        if (n <= 0) return null
        out.write(tmp, 0, n)
        readTotal += n
    }
    return out.toByteArray()
}

class WebCompanionServer(private val bridge: PlatformBridge) {
    private val runStopRef = AtomicReference(AtomicBoolean(true))
    private val tokenRef = AtomicReference("")
    private val boundPeerIp = AtomicReference<InetAddress?>(null)
    private val queuedVoiceBytes = AtomicLong(0L)
    private val localIpRef = AtomicReference("")
    private val cmdQueue = LinkedBlockingQueue<WebCmd>(64)
    private val activeClientSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val clientPool = ThreadPoolExecutor(
        0,
        MAX_WEB_CONNS,
        30L,
        TimeUnit.SECONDS,
        SynchronousQueue(),
        { r -> Thread(r, "AstryxWebClient").apply { isDaemon = true } },
    )

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var acceptThread: Thread? = null

    @Volatile
    private var isPausedProvider: () -> Boolean = { false }

    @Volatile
    private var configSnapshotProvider: () -> String = { "{}" }

    @Volatile
    private var onCommandWakeup: () -> Unit = {}

    @Volatile
    var onStopAirPlayAudio: () -> Unit = {}

    fun isRunning(): Boolean = acceptThread?.isAlive == true && !runStopRef.get().get()

    fun token(): String = tokenRef.get()

    fun rotateToken(): String {
        val fresh = generatePairingToken()
        tokenRef.set(fresh)
        boundPeerIp.set(null)
        return fresh
    }

    fun releaseVoiceBytes(n: Int) {
        if (n <= 0) return
        queuedVoiceBytes.updateAndGet { cur -> (cur - n).coerceAtLeast(0L) }
    }

    fun setLocalIp(ip: String) {
        localIpRef.set(ip.trim())
    }

    fun pollCommand(): WebCmd? = cmdQueue.poll()

    fun start(
        cacheDir: String,
        localIp: String,
        configSnapshot: () -> String,
        isPaused: () -> Boolean,
        onWakeup: () -> Unit,
    ) {
        stop(clearToken = false)
        setLocalIp(localIp)
        configSnapshotProvider = configSnapshot
        isPausedProvider = isPaused
        onCommandWakeup = onWakeup
        val myStop = AtomicBoolean(false)
        runStopRef.set(myStop)
        if (tokenRef.get().isEmpty()) {
            tokenRef.set(generatePairingToken())
            boundPeerIp.set(null)
        }

        val thread = Thread({
            val sock = try {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(WEB_COMPANION_PORT), 32)
                    soTimeout = 500
                }
            } catch (_: Exception) {
                myStop.set(true)
                return@Thread
            }
            if (myStop.get()) {
                runCatching { sock.close() }
                return@Thread
            }
            serverSocket = sock
            val activeConns = AtomicInteger(0)
            val perIpConns = ConcurrentHashMap<InetAddress, Int>()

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
                val guard = ConnGuard(activeConns, perIpConns, peerIp, MAX_WEB_CONNS, MAX_CONNS_PER_IP)
                if (!guard.acquired) {
                    runCatching { client.close() }
                    continue
                }
                try {
                    clientPool.execute {
                        activeClientSockets.add(client)
                        guard.use {
                            try {
                                handleClient(client, peerIp, cacheDir, myStop)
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
        }, "AstryxWebServer").apply { isDaemon = true }
        acceptThread = thread
        thread.start()
    }

    fun stop(clearToken: Boolean = true) {
        runStopRef.getAndSet(AtomicBoolean(true)).set(true)
        if (clearToken) {
            tokenRef.set("")
            boundPeerIp.set(null)
        }
        runCatching { serverSocket?.close() }
        serverSocket = null
        for (sock in activeClientSockets) {
            runCatching { sock.close() }
        }
        activeClientSockets.clear()
        acceptThread?.let { t ->
            runCatching { t.join(800) }
        }
        acceptThread = null
    }

    private fun handleClient(socket: Socket, peerIp: InetAddress, cacheDir: String, myStop: AtomicBoolean) {
        socket.soTimeout = 10_000
        val reader = BufferedInputStream(socket.getInputStream())
        val headerDeadline = System.currentTimeMillis() + 15_000L
        val reqLine = readLineLimited(reader, socket, MAX_WEB_LINE_BYTES, headerDeadline, stopCheck = { myStop.get() }) ?: return
        val parts = reqLine.trim().split(WHITESPACE_RE)
        val method = parts.getOrNull(0).orEmpty()
        val rawTarget = parts.getOrNull(1) ?: "/"
        if (method.isEmpty()) return
        val path = rawTarget.substringBefore('?')

        var contentLenSeen = false
        var contentLen = 0
        var invalidFraming = false
        var contentType = "application/octet-stream"
        var hostHdr = ""
        var originHdr = ""
        var fetchSiteHdr = ""
        var tokenHdr = ""
        var hostSeen = false
        var originSeen = false
        var fetchSiteSeen = false
        var tokenSeen = false
        var hdrCount = 0

        while (true) {
            val h = readLineLimited(reader, socket, MAX_WEB_LINE_BYTES, headerDeadline, stopCheck = { myStop.get() }) ?: return
            val trimmed = h.trim()
            if (trimmed.isEmpty()) break
            hdrCount++
            if (hdrCount > MAX_WEB_HEADERS) {
                respond(socket, "400 Bad Request", "text/plain", "Too many headers")
                return
            }
            val colon = trimmed.indexOf(':')
            if (colon > 0) {
                val k = trimmed.substring(0, colon)
                val v = trimmed.substring(colon + 1).trim()
                when {
                    k.equals("Transfer-Encoding", true) -> invalidFraming = true
                    k.equals("Content-Length", true) -> {
                        if (contentLenSeen) invalidFraming = true
                        contentLenSeen = true
                        val parsed = v.toIntOrNull()
                        if (parsed == null || parsed < 0) invalidFraming = true else contentLen = parsed
                    }
                    k.equals("Content-Type", true) -> {
                        contentType = v.substringBefore(';').trim().ifEmpty { "audio/webm" }
                    }
                    k.equals("Host", true) -> {
                        if (hostSeen) invalidFraming = true
                        hostSeen = true
                        hostHdr = v
                    }
                    k.equals("Origin", true) -> {
                        if (originSeen) invalidFraming = true
                        originSeen = true
                        originHdr = v
                    }
                    k.equals("Sec-Fetch-Site", true) -> {
                        if (fetchSiteSeen) invalidFraming = true
                        fetchSiteSeen = true
                        fetchSiteHdr = v
                    }
                    k.equals("X-Astryx-Token", true) -> {
                        if (tokenSeen) invalidFraming = true
                        tokenSeen = true
                        tokenHdr = v
                    }
                }
            }
        }

        if (invalidFraming) {
            respond(socket, "400 Bad Request", "text/plain", "Invalid request framing")
            return
        }

        val expectedIp = localIpRef.get()
        if (!isAllowedHost(hostHdr, expectedIp, WEB_COMPANION_PORT, allowLoopback = false, requirePort = true)) {
            respond(socket, "403 Forbidden", "text/plain", "Untrusted Host header")
            return
        }

        val isApiOrPost = method.equals("POST", true) || path.startsWith("/api/")
        if (isApiOrPost) {
            if (fetchSiteHdr.isNotEmpty() &&
                !fetchSiteHdr.equals("same-origin", true) &&
                !fetchSiteHdr.equals("none", true)
            ) {
                respond(socket, "403 Forbidden", "text/plain", "Cross-site request blocked")
                return
            }
            if (originHdr.isNotEmpty() && !isSameOrigin(originHdr, hostHdr)) {
                respond(socket, "403 Forbidden", "text/plain", "Cross-origin request blocked")
                return
            }
        }

        if (path.startsWith("/api/")) {
            val activeTok = tokenRef.get()
            if (activeTok.isEmpty() || !ctEq(tokenHdr.toByteArray(), activeTok.toByteArray())) {
                respond(socket, "401 Unauthorized", "text/plain", "Missing or invalid pairing token")
                return
            }
            synchronized(boundPeerIp) {
                val existing = boundPeerIp.get()
                if (existing == null) {
                    boundPeerIp.set(peerIp)
                } else if (existing != peerIp) {
                    respond(
                        socket,
                        "403 Forbidden",
                        "text/plain",
                        "Pairing token bound to another device; rotate token on TV",
                    )
                    return
                }
            }
        }

        val (cap, bodyTimeoutMs) = routeBodyCap(method, path)
        if (contentLen > cap) {
            respond(socket, "413 Payload Too Large", "text/plain", "Payload Too Large")
            return
        }
        val body = readBodyChunked(reader, socket, contentLen, System.currentTimeMillis() + bodyTimeoutMs, stopCheck = { myStop.get() })
        if (body == null) {
            respond(socket, "408 Request Timeout", "text/plain", "Request body incomplete")
            return
        }

        when (method.uppercase() to path) {
            "GET" to "/" -> {
                respond(socket, "200 OK", "text/html; charset=utf-8", INDEX_HTML.toByteArray(Charsets.UTF_8))
            }
            "GET" to "/api/config" -> {
                val json = configSnapshotProvider().toByteArray(Charsets.UTF_8)
                val hdr = (
                    "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: application/json\r\n" +
                        "Content-Disposition: attachment; filename=\"astryx_backup.json\"\r\n" +
                        SECURITY_HEADERS +
                        "Content-Length: ${json.size}\r\n" +
                        "Connection: close\r\n\r\n"
                    ).toByteArray(Charsets.UTF_8)
                runCatching {
                    val out = socket.getOutputStream()
                    out.write(hdr)
                    out.write(json)
                    out.flush()
                }
            }
            "POST" to "/api/clear-ram" -> {
                if (sendWebCmd(socket, WebCmd.ClearRam)) {
                    respond(socket, "200 OK", "text/plain", "Clearing TV RAM...")
                }
            }
            "POST" to "/api/toggle-overlay" -> {
                if (sendWebCmd(socket, WebCmd.ToggleOverlay)) {
                    respond(socket, "200 OK", "text/plain", "Toggled HUD Overlay")
                }
            }
            "POST" to "/api/sleep" -> {
                if (sendWebCmd(socket, WebCmd.TriggerSleep)) {
                    respond(socket, "200 OK", "text/plain", "Starting TV Ambient Sleep")
                }
            }
            "POST" to "/api/city" -> {
                val city = sanitizeLogStr(body.toString(Charsets.UTF_8), 120).trim()
                if (city.isEmpty()) {
                    respond(socket, "400 Bad Request", "text/plain", "Enter a city name")
                } else if (sendWebCmd(socket, WebCmd.SetCity(city))) {
                    respond(socket, "200 OK", "text/plain", "Updating weather to $city...")
                }
            }
            "POST" to "/api/theme" -> {
                val t = sanitizeLogStr(body.toString(Charsets.UTF_8), 48).trim()
                if (sendWebCmd(socket, WebCmd.SetTheme(t))) {
                    respond(socket, "200 OK", "text/plain", "Theme -> $t")
                }
            }
            "POST" to "/api/scene" -> {
                val s = sanitizeLogStr(body.toString(Charsets.UTF_8), 48).trim()
                if (sendWebCmd(socket, WebCmd.SetScene(s))) {
                    respond(socket, "200 OK", "text/plain", "Wallpaper -> $s")
                }
            }
            "POST" to "/api/screensaver-style" -> {
                val s = sanitizeLogStr(body.toString(Charsets.UTF_8), 48).trim()
                if (sendWebCmd(socket, WebCmd.SetScreensaverStyle(s))) {
                    respond(socket, "200 OK", "text/plain", "Screensaver style -> $s")
                }
            }
            "POST" to "/api/wallpaper" -> {
                if (isPausedProvider()) {
                    respond(socket, "503 Service Unavailable", "text/plain", "TV launcher is currently backgrounded")
                } else if (body.size < 1024) {
                    respond(socket, "400 Bad Request", "text/plain", "Image too small")
                } else {
                    val check = WeatherRepository.validateImageHeader(body)
                    if (check.isFailure) {
                        respond(
                            socket,
                            "400 Bad Request",
                            "text/plain",
                            check.exceptionOrNull()?.message ?: "Unsupported image",
                        )
                    } else {
                        val ts = System.currentTimeMillis()
                        val tmpFile = File(cacheDir, "custom_wallpaper_$ts.tmp")
                        val file = File(cacheDir, "custom_wallpaper_$ts.img")
                        val writeOk = runCatching {
                            file.parentFile?.mkdirs()
                            tmpFile.writeBytes(body)
                            if (!tmpFile.renameTo(file)) {
                                tmpFile.delete()
                                throw java.io.IOException("rename failed")
                            }
                        }.isSuccess
                        if (writeOk) {
                            if (sendWebCmd(socket, WebCmd.CustomWallpaperUploaded(file.absolutePath))) {
                                respond(socket, "200 OK", "text/plain", "Applying 4K custom wallpaper...")
                            } else {
                                file.delete()
                            }
                        } else {
                            tmpFile.delete()
                            respond(socket, "500 Internal Server Error", "text/plain", "Write failed")
                        }
                    }
                }
            }
            "POST" to "/api/a2ui" -> {
                val payload = body.toString(Charsets.UTF_8)
                if (sendWebCmd(socket, WebCmd.PushA2ui(payload))) {
                    respond(socket, "200 OK", "text/plain", "Pushed A2UI surface to TV")
                }
            }
            "POST" to "/api/gemini-key" -> {
                val rawKey = body.toString(Charsets.UTF_8).trim()
                val cleanKey = GeminiClient.sanitizeApiKey(rawKey)
                if (rawKey.isNotEmpty() && cleanKey != rawKey) {
                    respond(socket, "400 Bad Request", "text/plain", "API key contains invalid characters")
                } else if (sendWebCmd(socket, WebCmd.SetGeminiKey(cleanKey))) {
                    respond(socket, "200 OK", "text/plain", if (cleanKey.isEmpty()) "Cleared Gemini API key" else "Saved Gemini API key on TV")
                }
            }
            "POST" to "/api/gemini-model" -> {
                val m = sanitizeLogStr(body.toString(Charsets.UTF_8), 64).trim()
                if (m !in SUPPORTED_GEMINI_MODELS) {
                    respond(socket, "400 Bad Request", "text/plain", "Unsupported Gemini model")
                } else if (sendWebCmd(socket, WebCmd.SetGeminiModel(m))) {
                    respond(socket, "200 OK", "text/plain", "Gemini model -> $m")
                }
            }
            "POST" to "/api/gemini-ask" -> {
                val prompt = body.toString(Charsets.UTF_8).trim()
                if (prompt.isEmpty()) {
                    respond(socket, "400 Bad Request", "text/plain", "Enter a prompt first")
                } else if (sendWebCmd(socket, WebCmd.AskGemini(prompt))) {
                    respond(socket, "200 OK", "text/plain", "Asking Gemini on TV...")
                }
            }
            "POST" to "/api/gemini-voice" -> {
                if (body.size < 800) {
                    respond(socket, "400 Bad Request", "text/plain", "Voice clip too short")
                } else {
                    val bodyLen = body.size.toLong()
                    var reserved = false
                    while (true) {
                        val cur = queuedVoiceBytes.get()
                        if (cur + bodyLen > MAX_QUEUED_VOICE_BYTES) break
                        if (queuedVoiceBytes.compareAndSet(cur, cur + bodyLen)) {
                            reserved = true
                            break
                        }
                    }
                    if (!reserved) {
                        respond(socket, "503 Service Unavailable", "text/plain", "Voice queue busy, try again")
                    } else {
                        val mime = if (contentType.startsWith("audio/")) contentType else "audio/webm"
                        if (sendWebCmd(socket, WebCmd.AskGeminiVoice(body, mime))) {
                            respond(socket, "200 OK", "text/plain", "Gemini Voice processing on TV...")
                        } else {
                            queuedVoiceBytes.updateAndGet { (it - bodyLen).coerceAtLeast(0L) }
                        }
                    }
                }
            }
            "POST" to "/api/gemini-a2ui" -> {
                val prompt = body.toString(Charsets.UTF_8).trim()
                if (prompt.isEmpty()) {
                    respond(socket, "400 Bad Request", "text/plain", "Enter a prompt first")
                } else if (sendWebCmd(socket, WebCmd.GeminiA2ui(prompt))) {
                    respond(socket, "200 OK", "text/plain", "Generating A2UI surface with Gemini...")
                }
            }
            "POST" to "/api/import-config" -> {
                val json = body.toString(Charsets.UTF_8)
                if (sendWebCmd(socket, WebCmd.ImportConfigJson(json))) {
                    respond(socket, "200 OK", "text/plain", "Restored backup config!")
                }
            }
            "POST" to "/api/cast-video" -> {
                if (isPausedProvider() && !bridge.getCastPlayback().active) {
                    respond(socket, "503 Service Unavailable", "text/plain", "TV launcher is currently backgrounded")
                } else {
                    val raw = body.toString(Charsets.UTF_8).trim()
                    val (url, title) = parseCastVideoPayload(raw)
                    when {
                        url.isEmpty() -> respond(socket, "400 Bad Request", "text/plain", "Missing video URL")
                        !isSafeHttpUrl(url) -> respond(socket, "400 Bad Request", "text/plain", "Invalid or disallowed https:// video URL")
                        else -> {
                            val lbl = if (title.isEmpty()) "Astryx Web Cast" else sanitizeLogStr(title, 64)
                            if (bridge.castPlayVideo(url, lbl, "Astryx Cast", 0.0)) {
                                cmdQueue.offer(WebCmd.CastVideoUrl(url, lbl))
                                onCommandWakeup()
                                respond(socket, "200 OK", "text/plain", "Casting video to TV...")
                            } else {
                                respond(socket, "500 Internal Server Error", "text/plain", "Failed to start video cast")
                            }
                        }
                    }
                }
            }
            "POST" to "/api/cast-photo" -> {
                if (isPausedProvider() && !bridge.getCastPlayback().active) {
                    respond(socket, "503 Service Unavailable", "text/plain", "TV launcher is currently backgrounded")
                } else if (body.size < 128) {
                    respond(socket, "400 Bad Request", "text/plain", "Photo too small")
                } else {
                    val check = WeatherRepository.validateImageHeader(body)
                    if (check.isFailure) {
                        respond(
                            socket,
                            "400 Bad Request",
                            "text/plain",
                            check.exceptionOrNull()?.message ?: "Unsupported image",
                        )
                    } else {
                        val ts = System.currentTimeMillis()
                        val tmpFile = File(cacheDir, "web_cast_photo_$ts.tmp")
                        val file = File(cacheDir, "web_cast_photo_$ts.img")
                        val writeOk = runCatching {
                            file.parentFile?.mkdirs()
                            tmpFile.writeBytes(body)
                            if (!tmpFile.renameTo(file)) {
                                tmpFile.delete()
                                throw java.io.IOException("rename failed")
                            }
                        }.isSuccess
                        if (writeOk && bridge.castShowPhoto(file.absolutePath, "Astryx Cast")) {
                            File(cacheDir).listFiles()?.forEach { old ->
                                if (old.name.startsWith("web_cast_photo_") && old.name != file.name) old.delete()
                            }
                            cmdQueue.offer(WebCmd.CastPhotoUploaded(file.absolutePath))
                            onCommandWakeup()
                            respond(socket, "200 OK", "text/plain", "Displaying photo on TV!")
                        } else {
                            tmpFile.delete()
                            file.delete()
                            respond(socket, "500 Internal Server Error", "text/plain", "Failed to display cast photo")
                        }
                    }
                }
            }
            "POST" to "/api/cast-playpause" -> {
                val pb = bridge.getCastPlayback()
                if (isPausedProvider() && !pb.active) {
                    respond(socket, "503 Service Unavailable", "text/plain", "TV launcher is currently backgrounded")
                } else {
                    val msg = if (pb.active && pb.isVideo) {
                        val nextRate = if (pb.isPlaying) 0.0f else 1.0f
                        bridge.castSetRate(nextRate)
                        if (nextRate > 0.0f) "Resumed TV Cast" else "Paused TV Cast"
                    } else {
                        bridge.mediaPlayPause()
                        "Toggled Play / Pause"
                    }
                    cmdQueue.offer(WebCmd.CastPlayPause)
                    onCommandWakeup()
                    respond(socket, "200 OK", "text/plain", msg)
                }
            }
            "POST" to "/api/cast-stop" -> {
                if (isPausedProvider() && !bridge.getCastPlayback().active) {
                    respond(socket, "503 Service Unavailable", "text/plain", "TV launcher is currently backgrounded")
                } else {
                    bridge.castStop()
                    onStopAirPlayAudio()
                    bridge.airPlayAudioStop()
                    File(cacheDir).listFiles()?.forEach { f ->
                        if (f.name.startsWith("web_cast_photo_") || f.name.startsWith("airplay_photo_")) f.delete()
                    }
                    cmdQueue.offer(WebCmd.CastStop)
                    onCommandWakeup()
                    respond(socket, "200 OK", "text/plain", "Stopped TV Cast")
                }
            }
            "POST" to "/api/airplay-toggle" -> {
                if (sendWebCmd(socket, WebCmd.ToggleAirPlay)) {
                    respond(socket, "200 OK", "text/plain", "Toggled AirPlay Receiver")
                }
            }
            "POST" to "/api/airplay-name" -> {
                val name = sanitizeLogStr(body.toString(Charsets.UTF_8), 48).trim()
                if (name.isEmpty()) {
                    respond(socket, "400 Bad Request", "text/plain", "Enter a TV name")
                } else if (sendWebCmd(socket, WebCmd.SetAirPlayName(name))) {
                    respond(socket, "200 OK", "text/plain", "AirPlay Name -> $name")
                }
            }
            else -> respond(socket, "404 Not Found", "text/plain", "Not Found")
        }
    }

    private fun parseCastVideoPayload(raw: String): Pair<String, String> {
        val parsed = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
        return if (parsed != null) {
            val u = runCatching { parsed["url"]?.jsonPrimitive?.content }.getOrNull().orEmpty().trim()
            val t = runCatching { parsed["title"]?.jsonPrimitive?.content }.getOrNull().orEmpty().trim()
            u to t
        } else {
            raw to ""
        }
    }

    private fun sendWebCmd(socket: Socket, cmd: WebCmd): Boolean {
        if (isPausedProvider()) {
            respond(socket, "503 Service Unavailable", "text/plain", "TV launcher is currently backgrounded")
            return false
        }
        return if (cmdQueue.offer(cmd)) {
            onCommandWakeup()
            true
        } else {
            respond(socket, "503 Service Unavailable", "text/plain", "TV command queue busy, try again")
            false
        }
    }

    private fun routeBodyCap(method: String, path: String): Pair<Int, Long> = when (method.uppercase() to path) {
        "POST" to "/api/wallpaper", "POST" to "/api/cast-photo" -> MAX_WEB_BODY_BYTES to 30_000L
        "POST" to "/api/gemini-voice" -> (8 * 1024 * 1024) to 30_000L
        "POST" to "/api/import-config", "POST" to "/api/a2ui" -> (256 * 1024) to 15_000L
        "POST" to "/api/gemini-ask", "POST" to "/api/gemini-a2ui" -> (16 * 1024) to 15_000L
        "POST" to "/api/cast-video" -> 4096 to 15_000L
        "POST" to "/api/gemini-key" -> 512 to 15_000L
        "POST" to "/api/city",
        "POST" to "/api/theme",
        "POST" to "/api/scene",
        "POST" to "/api/screensaver-style",
        "POST" to "/api/gemini-model",
        "POST" to "/api/airplay-name" -> 256 to 15_000L
        else -> 1024 to 15_000L
    }

    private fun respond(socket: Socket, status: String, ctype: String, body: String) {
        respond(socket, status, ctype, body.toByteArray(Charsets.UTF_8))
    }

    private fun respond(socket: Socket, status: String, ctype: String, body: ByteArray) {
        val hdr = (
            "HTTP/1.1 $status\r\n" +
                "Content-Type: $ctype\r\n" +
                SECURITY_HEADERS +
                "Content-Length: ${body.size}\r\n" +
                "Connection: close\r\n\r\n"
            ).toByteArray(Charsets.UTF_8)
        runCatching {
            val out = socket.getOutputStream()
            out.write(hdr)
            out.write(body)
            out.flush()
        }
    }

    private fun ctEq(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].toInt() xor b[i].toInt())
        }
        return diff == 0
    }

    private fun generatePairingToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }
}

private val INDEX_HTML = """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>Astryx TV Companion</title>
<style>
  *{box-sizing:border-box;margin:0;padding:0}
  body{font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;background:radial-gradient(circle at 20% 10%,#122347,#070b14 60%);color:#f1f5f9;min-height:100vh;padding:20px 16px 40px}
  .wrap{max-width:520px;margin:0 auto;display:flex;flex-direction:column;gap:14px}
  h1{font-size:24px;font-weight:800;background:linear-gradient(120deg,#fff,#38bdf8,#a855f7);-webkit-background-clip:text;-webkit-text-fill-color:transparent}
  .sub{font-size:12.5px;color:#94a3b8;margin-top:2px}
  .card{background:rgba(15,23,42,.72);border:1px solid rgba(255,255,255,.14);border-radius:18px;padding:15px;backdrop-filter:blur(16px);display:flex;flex-direction:column;gap:10px}
  .card h2{font-size:13px;text-transform:uppercase;letter-spacing:.08em;color:#38bdf8;font-weight:800}
  .row{display:flex;gap:8px;flex-wrap:wrap}
  input,textarea,select{width:100%;background:rgba(255,255,255,.07);border:1px solid rgba(255,255,255,.16);border-radius:12px;color:#fff;padding:10px 12px;font-size:14px;outline:none}
  button{background:linear-gradient(135deg,#38bdf8,#6366f1);color:#fff;border:none;border-radius:12px;padding:10px 14px;font-weight:700;font-size:13.5px;cursor:pointer;flex:1;min-width:110px}
  button.sec{background:rgba(255,255,255,.1);border:1px solid rgba(255,255,255,.18)}
  #msg{position:fixed;bottom:16px;left:50%;transform:translateX(-50%);background:#0f172a;border:1px solid #38bdf8;padding:10px 16px;border-radius:999px;font-size:13px;font-weight:700;display:none}
</style>
</head>
<body>
<div class="wrap">
  <div>
    <h1>Astryx TV Companion</h1>
    <div class="sub">Local Wi-Fi Remote &amp; 4K Configurator</div>
  </div>

  <div class="card" id="paircard">
    <h2>🔒 Pairing Token</h2>
    <div class="row">
      <input id="pairtok" type="password" autocomplete="off" placeholder="Scan QR on TV or paste pairing token..."/>
      <button class="sec" onclick="saveTok()">Pair</button>
    </div>
  </div>

  <div class="card">
    <h2>Quick TV Actions</h2>
    <div class="row">
      <button onclick="post('/api/clear-ram','')">⚡ Clear RAM</button>
      <button class="sec" onclick="post('/api/toggle-overlay','')">📊 HUD Overlay</button>
      <button class="sec" onclick="post('/api/sleep','')">🌙 Sleep TV</button>
    </div>
  </div>

  <div class="card" id="cast">
    <h2>📡 Cast &amp; AirPlay to TV</h2>
    <div class="row">
      <input id="casturl" placeholder="Video / HLS stream URL (https://...mp4 or .m3u8)"/>
    </div>
    <div class="row">
      <input id="casttitle" placeholder="Optional title"/>
      <button onclick="castVideo()">▶ Cast Video URL</button>
    </div>
    <div class="row">
      <input type="file" id="castphoto" accept="image/*"/>
      <button class="sec" onclick="castPhoto()">🖼 Cast Photo to TV</button>
    </div>
    <div class="row">
      <button class="sec" onclick="post('/api/cast-playpause','')">⏯ Play / Pause</button>
      <button class="sec" onclick="post('/api/cast-stop','')">⏹ Stop Cast</button>
    </div>
    <div class="row">
      <input id="apname" placeholder="AirPlay TV Name (e.g. Astryx TV)"/>
      <button class="sec" onclick="post('/api/airplay-name',document.getElementById('apname').value)">Set AirPlay Name</button>
      <button class="sec" onclick="post('/api/airplay-toggle','')">Toggle AirPlay ON/OFF</button>
    </div>
  </div>

  <div class="card">
    <h2>✨ Gemini AI (TV Assistant &amp; A2UI)</h2>
    <div class="row">
      <input id="gkey" type="password" placeholder="Paste Gemini API key (AIza...)"/>
      <button class="sec" onclick="post('/api/gemini-key',document.getElementById('gkey').value)">Save Key</button>
    </div>
    <div class="row">
      <select id="gmodel" onchange="post('/api/gemini-model',this.value)">
        <option value="gemini-4-hydrogen">gemini-4-hydrogen (Fast Balanced)</option>
        <option value="gemini-4-neon">gemini-4-neon (Frontier)</option>
        <option value="gemini-3.5-flash-lite">gemini-3.5-flash-lite (Ultra Fast)</option>
      </select>
    </div>
    <div class="row">
      <button id="micbtn" onclick="toggleMic()">🎤 Tap to Speak (Voice Chat)</button>
    </div>
    <div class="row">
      <input id="gprompt" placeholder="Or type a question / TV dashboard shelf..."/>
    </div>
    <div class="row">
      <button class="sec" onclick="post('/api/gemini-ask',document.getElementById('gprompt').value)">✨ Ask Text</button>
      <button class="sec" onclick="post('/api/gemini-a2ui',document.getElementById('gprompt').value)">🧩 Build A2UI Shelf</button>
    </div>
  </div>

  <div class="card">
    <h2>Weather City</h2>
    <div class="row">
      <input id="city" placeholder="e.g. London, Manchester, New York, Tokyo"/>
      <button onclick="post('/api/city',document.getElementById('city').value)">Set City</button>
    </div>
  </div>

  <div class="card">
    <h2>Theme &amp; Live Wallpaper</h2>
    <div class="row">
      <button class="sec" onclick="post('/api/theme','Gothic')">Gothic</button>
      <button class="sec" onclick="post('/api/theme','Y2k')">Y2K</button>
      <button class="sec" onclick="post('/api/theme','Matcha')">Matcha</button>
      <button class="sec" onclick="post('/api/theme','Neutral')">Neutral</button>
    </div>
    <div class="row">
      <button class="sec" onclick="post('/api/scene','LiveUkSat')">UK Sat 1km</button>
      <button class="sec" onclick="post('/api/scene','AuroraBorealis')">Aurora Shader</button>
      <button class="sec" onclick="post('/api/scene','LiquidMesh')">Liquid Mesh</button>
      <button class="sec" onclick="post('/api/scene','DeepSpace')">Deep Space</button>
      <button class="sec" onclick="post('/api/scene','OceanCaustics')">Abyssal Caustics</button>
      <button class="sec" onclick="post('/api/scene','SolarPlasma')">Solar Corona</button>
      <button class="sec" onclick="post('/api/scene','CyberGrid')">Synthwave Grid</button>
      <button class="sec" onclick="post('/api/scene','BiolumWave')">Silk Ribbons</button>
    </div>
    <div class="row">
      <button class="sec" onclick="post('/api/scene','Rain')">Rain</button>
      <button class="sec" onclick="post('/api/scene','Storm')">Storm</button>
      <button class="sec" onclick="post('/api/scene','Snow')">Snow</button>
      <button class="sec" onclick="post('/api/scene','Golden')">Golden</button>
      <button class="sec" onclick="post('/api/scene','Fog')">Fog</button>
      <button class="sec" onclick="post('/api/scene','Cloudy')">Cloudy</button>
      <button class="sec" onclick="post('/api/scene','ClearDay')">Clear Day</button>
      <button class="sec" onclick="post('/api/scene','ClearNight')">Starry Night</button>
    </div>
    <div class="row">
      <button class="sec" onclick="post('/api/screensaver-style','Classic')">SS: Classic</button>
      <button class="sec" onclick="post('/api/screensaver-style','GlassCard')">SS: Glass</button>
      <button class="sec" onclick="post('/api/screensaver-style','MinimalClock')">SS: Minimal</button>
      <button class="sec" onclick="post('/api/screensaver-style','EditorialSplit')">SS: Split</button>
      <button class="sec" onclick="post('/api/screensaver-style','NeonRing')">SS: Neon Dial</button>
    </div>
  </div>

  <div class="card">
    <h2>Upload Custom 4K Wallpaper</h2>
    <input type="file" id="wp" accept="image/*"/>
    <button onclick="uploadWp()">Upload &amp; Apply to TV</button>
  </div>

  <div class="card">
    <h2>Backup &amp; Restore Config</h2>
    <div class="row">
      <button class="sec" onclick="downloadCfg()">⬇ Download Backup JSON</button>
      <button class="sec" onclick="restoreCfg()">⬆ Restore JSON</button>
    </div>
    <textarea id="cfg" rows="3" placeholder="Paste exported config JSON here to restore..."></textarea>
  </div>
</div>
<div id="msg"></div>
<script>
(function initTok(){
  try{
    let t='';
    let cleanHash='';
    const rawHash=(window.location.hash||'').replace(/^#/,'');
    if(rawHash){
      const parts=rawHash.split('&');
      const kept=[];
      for(const p of parts){
        if(p.startsWith('token=')){
          t=decodeURIComponent(p.slice(6));
        }else if(p){
          kept.push(p);
        }
      }
      if(kept.length)cleanHash='#'+kept.join('&');
    }
    const qp=new URLSearchParams(window.location.search);
    if(!t)t=qp.get('token')||'';
    if(t){
      sessionStorage.setItem('astryx_token',t.trim());
      history.replaceState(null,'',window.location.pathname+cleanHash);
      if(cleanHash){
        const el=document.getElementById(cleanHash.slice(1));
        if(el)el.scrollIntoView();
      }
    }
    const stored=sessionStorage.getItem('astryx_token')||'';
    if(stored){
      document.getElementById('pairtok').value=stored;
      document.getElementById('paircard').style.display='none';
    }
  }catch(_){}
})();
function getTok(){return (sessionStorage.getItem('astryx_token')||document.getElementById('pairtok').value||'').trim();}
function saveTok(){
  const v=document.getElementById('pairtok').value.trim();
  if(!v){toast('Enter pairing token shown on TV');return;}
  sessionStorage.setItem('astryx_token',v);
  document.getElementById('paircard').style.display='none';
  toast('Pairing token saved');
}
function checkAuth(r){if(r.status===401||r.status===403)document.getElementById('paircard').style.display='flex';}
function toast(t){const m=document.getElementById('msg');m.textContent=t;m.style.display='block';setTimeout(()=>m.style.display='none',2400);}
async function post(url,body){
  const r=await fetch(url,{method:'POST',headers:{'X-Astryx-Token':getTok()},body});
  checkAuth(r);
  toast(await r.text());
}
async function downloadCfg(){
  const r=await fetch('/api/config',{headers:{'X-Astryx-Token':getTok()}});
  if(!r.ok){checkAuth(r);toast(await r.text());return;}
  const blob=await r.blob();
  const a=document.createElement('a');
  const objUrl=URL.createObjectURL(blob);
  a.href=objUrl;
  a.download='astryx_backup.json';
  a.click();
  setTimeout(()=>URL.revokeObjectURL(objUrl),1500);
}
async function uploadWp(){
  const f=document.getElementById('wp').files[0];
  if(!f){toast('Choose an image first');return;}
  toast('Uploading wallpaper...');
  const buf=await f.arrayBuffer();
  const r=await fetch('/api/wallpaper',{method:'POST',headers:{'X-Astryx-Token':getTok()},body:buf});
  checkAuth(r);
  toast(await r.text());
}
async function restoreCfg(){
  const txt=document.getElementById('cfg').value.trim();
  if(!txt){toast('Paste JSON first');return;}
  await post('/api/import-config',txt);
}
async function castVideo(){
  const u=document.getElementById('casturl').value.trim();
  const t=document.getElementById('casttitle').value.trim();
  if(!u){toast('Paste a video URL first');return;}
  await post('/api/cast-video',JSON.stringify({url:u,title:t}));
}
async function castPhoto(){
  const f=document.getElementById('castphoto').files[0];
  if(!f){toast('Choose a photo first');return;}
  toast('Casting photo to TV...');
  const buf=await f.arrayBuffer();
  const r=await fetch('/api/cast-photo',{method:'POST',headers:{'X-Astryx-Token':getTok()},body:buf});
  checkAuth(r);
  toast(await r.text());
}
let mediaRec=null,micChunks=[];
async function toggleMic(){
  const btn=document.getElementById('micbtn');
  if(mediaRec&&mediaRec.state==='recording'){
    mediaRec.stop();
    return;
  }
  if(!navigator.mediaDevices||!navigator.mediaDevices.getUserMedia){
    toast('Use HTTPS or TV mic for voice capture');return;
  }
  try{
    const stream=await navigator.mediaDevices.getUserMedia({audio:true});
    micChunks=[];
    mediaRec=new MediaRecorder(stream);
    mediaRec.ondataavailable=e=>{if(e.data.size>0)micChunks.push(e.data);};
    mediaRec.onstop=async()=>{
      stream.getTracks().forEach(t=>t.stop());
      btn.textContent='🎤 Tap to Speak (Voice Chat)';
      const mime=(mediaRec.mimeType||'audio/webm').split(';')[0];
      const blob=new Blob(micChunks,{type:mime});
      toast('Sending voice to Gemini on TV...');
      const r=await fetch('/api/gemini-voice',{method:'POST',headers:{'Content-Type':mime,'X-Astryx-Token':getTok()},body:await blob.arrayBuffer()});
      checkAuth(r);
      toast(await r.text());
    };
    mediaRec.start();
    btn.textContent='⏹ Tap to Send Voice...';
    toast('Listening...');
  }catch(err){toast('Mic error: '+err.message);}
}
</script>
</body>
</html>
"""
