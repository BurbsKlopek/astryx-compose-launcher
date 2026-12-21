package com.astryxtv.composelauncher.platform

import android.app.Activity
import android.app.ActivityManager
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.hardware.display.DisplayManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Display
import android.view.KeyEvent
import android.view.Surface
import android.view.Window
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.astryxtv.composelauncher.model.CastEnvironmentInfo
import com.astryxtv.composelauncher.model.CastPlaybackSnapshot
import com.astryxtv.composelauncher.model.DiscoveredCastDevice
import com.astryxtv.composelauncher.model.ThirdPartyCastApp
import com.astryxtv.composelauncher.model.TvAppInfo
import com.astryxtv.composelauncher.model.TvSystemStatus
import java.io.File
import java.io.FileInputStream
import java.lang.ref.WeakReference
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

class PlatformBridge(context: Context) {

    companion object {
        private const val MAX_CAST_DEVICES = 32
        private const val MAX_RESOLVE_QUEUE = 64
        private const val MAX_TXT_ATTR_LEN = 128
        private val CTRL_CHAR_RE = Regex("[\\u0000-\\u001F\\u007F]")
    }

    val appContext: Context = context.applicationContext
    private val prefs by lazy {
        appContext.getSharedPreferences("astryx_tv_compose_prefs", Context.MODE_PRIVATE)
    }

    @Volatile
    private var activityRef: WeakReference<Activity>? = null

    @Volatile
    var onStatusChanged: (() -> Unit)? = null

    @Volatile
    var onPackagesChanged: (() -> Unit)? = null

    @Volatile var activeRefreshRateHz: Float = 60f
        private set
    @Volatile var maxRefreshRateHz: Float = 60f
        private set
    @Volatile var minRefreshRateHz: Float = 60f
        private set
    @Volatile var vrrSupported: Boolean = false
        private set
    @Volatile var vrrEnabled: Boolean = true
        private set
    @Volatile private var lastVotedFrameRateHz: Float = -1f

    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private var packageReceiver: BroadcastReceiver? = null
    private var displayListener: DisplayManager.DisplayListener? = null

    fun attachActivity(activity: Activity) {
        activityRef = WeakReference(activity)
        applyWindowDisplayMode()
        registerWatchers()
    }

    fun detachActivity(activity: Activity) {
        if (activityRef?.get() === activity) {
            activityRef = null
        }
    }

    private var watchersRegistered = false

    @Synchronized
    private fun registerWatchers() {
        if (watchersRegistered) return
        watchersRegistered = true
        registerDisplayWatcher()
        registerNetworkWatcher()
        registerPackageWatcher()
    }

    @Volatile
    private var isShutdown = false
    private val castDiscLock = Any()
    @Volatile private var lastNetKey: String = ""

    @Synchronized
    fun shutdown() {
        isShutdown = true
        stopAirPlayNsd()
        stopGoogleCastDiscovery()
        airPlayAudioStop()
        unregisterDisplayWatcher()
        unregisterPackageWatcher()
        unregisterNetworkWatcher()
        watchersRegistered = false
    }

    private fun registerPackageWatcher() {
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            }
            val recv = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    val act = intent?.action ?: return
                    if ((act == Intent.ACTION_PACKAGE_ADDED || act == Intent.ACTION_PACKAGE_REMOVED) &&
                        intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
                    ) {
                        return
                    }
                    onPackagesChanged?.invoke()
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(recv, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                appContext.registerReceiver(recv, filter)
            }
            packageReceiver = recv
        } catch (_: Throwable) {
        }
    }

    private fun unregisterPackageWatcher() {
        try {
            val recv = packageReceiver ?: return
            appContext.unregisterReceiver(recv)
            packageReceiver = null
        } catch (_: Throwable) {
        }
    }

    private fun registerNetworkWatcher() {
        try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val req = NetworkRequest.Builder()
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            fun notifyIfNetChanged() {
                val active = cm.activeNetwork
                val caps = if (active != null) cm.getNetworkCapabilities(active) else null
                val conn = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
                val wifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
                val eth = caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
                val vpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
                val key = "$conn:$wifi:$eth:$vpn"
                if (key != lastNetKey) {
                    lastNetKey = key
                    onStatusChanged?.invoke()
                }
            }
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    lastNetKey = ""
                    onStatusChanged?.invoke()
                }

                override fun onLost(network: Network) {
                    lastNetKey = ""
                    onStatusChanged?.invoke()
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                        lastNetKey = ""
                        onStatusChanged?.invoke()
                    } else {
                        notifyIfNetChanged()
                    }
                }
            }
            cm.registerNetworkCallback(req, cb)
            netCallback = cb
        } catch (_: Throwable) {
        }
    }

    private fun unregisterNetworkWatcher() {
        try {
            val cb = netCallback ?: return
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.unregisterNetworkCallback(cb)
            netCallback = null
        } catch (_: Throwable) {
        }
    }

    private fun registerDisplayWatcher() {
        try {
            val dm = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return
            val listener = object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(displayId: Int) {}
                override fun onDisplayRemoved(displayId: Int) {}
                override fun onDisplayChanged(displayId: Int) {
                    if (displayId == Display.DEFAULT_DISPLAY) refreshDisplayCapabilities()
                }
            }
            dm.registerDisplayListener(listener, null)
            displayListener = listener
        } catch (_: Throwable) {
        }
    }

    private fun unregisterDisplayWatcher() {
        try {
            val listener = displayListener ?: return
            val dm = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            dm?.unregisterDisplayListener(listener)
            displayListener = null
        } catch (_: Throwable) {
        }
    }

    fun refreshDisplayCapabilities() {
        try {
            val act = activityRef?.get()
            val dm = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            val d = if (act != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                act.display
            } else {
                dm?.getDisplay(Display.DEFAULT_DISPLAY)
            } ?: return

            activeRefreshRateHz = d.refreshRate.coerceIn(20f, 240f)
            val modes = d.supportedModes
            val activeMode = d.mode
            val activePixels = (activeMode?.physicalWidth ?: 0) * (activeMode?.physicalHeight ?: 0)

            var bestPixels = 0
            if (modes != null) {
                for (m in modes) {
                    val px = m.physicalWidth * m.physicalHeight
                    if (px > bestPixels) bestPixels = px
                }
            }
            val targetPixels = if (activePixels > 0 && activePixels >= bestPixels) activePixels else bestPixels

            val rates = mutableListOf<Float>()
            var hasAltRates = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && activeMode != null) {
                val alts = activeMode.alternativeRefreshRates
                if (alts.isNotEmpty()) {
                    hasAltRates = true
                    for (r in alts) rates.add(r)
                }
            }
            if (modes != null) {
                for (m in modes) {
                    if (m.physicalWidth * m.physicalHeight == targetPixels || targetPixels == 0) {
                        rates.add(m.refreshRate)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && m.alternativeRefreshRates.isNotEmpty()) {
                            hasAltRates = true
                            for (r in m.alternativeRefreshRates) rates.add(r)
                        }
                    }
                }
            }
            if (rates.isEmpty()) rates.add(activeRefreshRateHz)

            val maxHz = (rates.maxOrNull() ?: activeRefreshRateHz).coerceIn(24f, 240f)
            val minHz = (rates.minOrNull() ?: activeRefreshRateHz).coerceIn(20f, maxHz)
            maxRefreshRateHz = maxHz
            minRefreshRateHz = minHz

            var arrSupported = false
            try {
                val m = Display::class.java.methods.firstOrNull {
                    it.name == "hasArrSupport" && it.parameterCount == 0
                }
                if (m != null) {
                    arrSupported = (m.invoke(d) as? Boolean) == true
                }
            } catch (_: Throwable) {
            }

            val distinctRounded = rates.map { it.roundToInt() }.toSet().size
            vrrSupported = arrSupported || hasAltRates || distinctRounded > 1
        } catch (_: Throwable) {
        }
    }

    fun applyWindowDisplayMode(afterRefresh: (() -> Unit)? = null) {
        val act = activityRef?.get() ?: return
        act.runOnUiThread {
            try {
                refreshDisplayCapabilities()
                val lp = act.window.attributes
                if (vrrEnabled && vrrSupported) {
                    lp.preferredDisplayModeId = 0
                    lp.preferredRefreshRate = 0f
                    act.window.attributes = lp
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                        act.window.setFrameRateBoostOnTouchEnabled(true)
                    }
                } else {
                    val dm = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
                    val d = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) act.display else dm?.getDisplay(Display.DEFAULT_DISPLAY)
                    val modes = d?.supportedModes
                    val best = modes?.filter { it.refreshRate <= 240f }
                        ?.maxWithOrNull(compareBy<Display.Mode>({ it.physicalWidth * it.physicalHeight }, { it.refreshRate }))
                    if (best != null) {
                        val fixedHz = best.refreshRate.coerceIn(24f, 240f)
                        activeRefreshRateHz = fixedHz
                        lp.preferredDisplayModeId = best.modeId
                        lp.preferredRefreshRate = fixedHz
                        act.window.attributes = lp
                    } else {
                        lp.preferredDisplayModeId = 0
                        lp.preferredRefreshRate = maxRefreshRateHz.coerceIn(24f, 240f)
                        act.window.attributes = lp
                    }
                }
                afterRefresh?.invoke()
            } catch (_: Throwable) {
            }
        }
    }

    fun setVrrEnabled(enabled: Boolean) {
        vrrEnabled = enabled
        applyWindowDisplayMode {
            voteFrameRate(if (enabled && vrrSupported) 0f else maxRefreshRateHz, force = true)
        }
    }

    fun voteFrameRate(targetHz: Float, force: Boolean = false) {
        if (!vrrEnabled || !vrrSupported || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val vote = if (targetHz <= 0.5f) 0f else targetHz.coerceIn(20f, maxRefreshRateHz.coerceAtLeast(60f))
        if (!force && lastVotedFrameRateHz >= 0f && abs(vote - lastVotedFrameRateHz) < 0.75f && (vote == 0f) == (lastVotedFrameRateHz == 0f)) {
            return
        }
        val act = activityRef?.get() ?: return
        lastVotedFrameRateHz = vote
        act.runOnUiThread {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    act.window.decorView.requestedFrameRate = vote
                } else {
                    val lp = act.window.attributes
                    lp.preferredRefreshRate = vote
                    act.window.attributes = lp
                }
            } catch (_: Throwable) {
            }
        }
    }

    fun setFpsOverlay(enabled: Boolean, flags: Int): String {
        return try {
            val svcIntent = Intent(appContext, FpsOverlayService::class.java).apply {
                putExtra(FpsOverlayService.EXTRA_FLAGS, flags)
            }
            if (!enabled) {
                appContext.stopService(svcIntent)
                return "OFF"
            }
            if (!Settings.canDrawOverlays(appContext)) {
                try {
                    val permIntent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${appContext.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    appContext.startActivity(permIntent)
                } catch (_: Throwable) {
                }
                return "NEED_PERMISSION"
            }
            appContext.startForegroundService(svcIntent)
            "ON"
        } catch (t: Throwable) {
            "ERR:${t.message ?: t.javaClass.simpleName}"
        }
    }

    fun getInstalledApps(): List<TvAppInfo> {
        val pm = appContext.packageManager
        val pkgInfoMap = try {
            pm.getInstalledPackages(0).associate { it.packageName to ((it.versionName ?: "") to it.lastUpdateTime) }
        } catch (_: Throwable) {
            emptyMap()
        }
        val seen = LinkedHashMap<String, TvAppInfo>()
        fun collect(intent: Intent, isLeanback: Boolean) {
            val resolved = try {
                pm.queryIntentActivities(intent, 0)
            } catch (_: Throwable) {
                emptyList()
            }
            for (ri in resolved) {
                val ai = ri.activityInfo ?: continue
                val pkg = ai.packageName ?: continue
                if (pkg == appContext.packageName || seen.containsKey(pkg)) continue
                val label = try {
                    ri.loadLabel(pm).toString().trim().ifEmpty { pkg }
                } catch (_: Throwable) {
                    pkg
                }
                val flags = ai.applicationInfo?.flags ?: 0
                val isSystem = (flags and ApplicationInfo.FLAG_SYSTEM) != 0
                val (versionName, lastUpdateTime) = pkgInfoMap[pkg] ?: ("" to 0L)
                seen[pkg] = TvAppInfo(
                    packageName = pkg,
                    label = label,
                    category = if (isLeanback) "tv" else "app",
                    isLeanback = isLeanback,
                    isSystemApp = isSystem,
                    versionName = versionName,
                    lastUpdateTime = lastUpdateTime,
                )
            }
        }
        collect(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), true)
        collect(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), false)
        return seen.values.toList()
    }

    private fun loadHighestResAppDrawable(pkg: String, targetSize: Int): Drawable? {
        val pm = appContext.packageManager
        val reqDensity = if (targetSize <= 192) DisplayMetrics.DENSITY_XXHIGH else DisplayMetrics.DENSITY_XXXHIGH
        try {
            val la = appContext.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? android.content.pm.LauncherApps
            val actInfo = la?.getActivityList(pkg, android.os.Process.myUserHandle())?.firstOrNull()
            if (actInfo != null) {
                val hi = actInfo.getIcon(reqDensity)
                if (hi != null) return hi
            }
        } catch (_: Throwable) {
        }
        try {
            val appInfo = pm.getApplicationInfo(pkg, 0)
            if (appInfo.icon != 0) {
                val res = pm.getResourcesForApplication(appInfo)
                val hi = res.getDrawableForDensity(appInfo.icon, reqDensity, null)
                if (hi != null) return hi
            }
        } catch (_: Throwable) {
        }
        return try {
            pm.getApplicationIcon(pkg)
        } catch (_: Throwable) {
            try {
                pm.getApplicationBanner(pkg)
            } catch (_: Throwable) {
                null
            }
        }
    }

    fun getAppIconBitmap(pkg: String, targetSize: Int = 144): ImageBitmap? {
        var raw: Bitmap? = null
        var tmp: Bitmap? = null
        return try {
            val size = targetSize.coerceIn(128, 512)
            val drawable: Drawable = (loadHighestResAppDrawable(pkg, size) ?: return null).mutate()
            raw = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val rawCanvas = Canvas(raw)
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.rgb(22, 28, 44) }
            rawCanvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bgPaint)

            if (drawable is AdaptiveIconDrawable) {
                val inset = -(size * 0.14f).roundToInt()
                drawable.background?.mutate()?.let { bg ->
                    bg.setBounds(inset, inset, size - inset, size - inset)
                    bg.draw(rawCanvas)
                }
                drawable.foreground?.mutate()?.let { fg ->
                    fg.setBounds(inset, inset, size - inset, size - inset)
                    fg.draw(rawCanvas)
                }
            } else {
                val iw = drawable.intrinsicWidth.takeIf { it > 0 } ?: size
                val ih = drawable.intrinsicHeight.takeIf { it > 0 } ?: size
                tmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val tmpCanvas = Canvas(tmp)
                val fitScale = minOf(size.toFloat() / iw.toFloat(), size.toFloat() / ih.toFloat())
                val fw = (iw * fitScale).roundToInt().coerceAtLeast(1)
                val fh = (ih * fitScale).roundToInt().coerceAtLeast(1)
                val fl = (size - fw) / 2
                val ft = (size - fh) / 2

                val hqFlags = Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG
                val srcBmp = (drawable as? BitmapDrawable)?.bitmap?.takeIf { !it.isRecycled }
                if (srcBmp != null) {
                    tmpCanvas.drawBitmap(srcBmp, null, Rect(fl, ft, fl + fw, ft + fh), Paint(hqFlags))
                } else {
                    drawable.setBounds(fl, ft, fl + fw, ft + fh)
                    drawable.draw(tmpCanvas)
                }

                val mx = fl + fw / 2
                val my = ft + fh / 2
                val edgeInset = (size / 32).coerceAtLeast(4)
                val opaqueEdges = listOf(
                    AndroidColor.alpha(tmp.getPixel(mx, (ft + edgeInset).coerceIn(0, size - 1))),
                    AndroidColor.alpha(tmp.getPixel(mx, (ft + fh - edgeInset - 1).coerceIn(0, size - 1))),
                    AndroidColor.alpha(tmp.getPixel((fl + edgeInset).coerceIn(0, size - 1), my)),
                    AndroidColor.alpha(tmp.getPixel((fl + fw - edgeInset - 1).coerceIn(0, size - 1), my)),
                ).count { it >= 220 }

                val paint = Paint(hqFlags)
                if (opaqueEdges >= 3) {
                    val cropScale = maxOf(size.toFloat() / fw.toFloat(), size.toFloat() / fh.toFloat()) * 1.12f
                    val dw = (fw * cropScale).roundToInt()
                    val dh = (fh * cropScale).roundToInt()
                    val dl = (size - dw) / 2
                    val dt = (size - dh) / 2
                    rawCanvas.drawBitmap(tmp, Rect(fl, ft, fl + fw, ft + fh), Rect(dl, dt, dl + dw, dt + dh), paint)
                } else {
                    val pad = (size * 0.14f).roundToInt()
                    rawCanvas.drawBitmap(tmp, Rect(0, 0, size, size), Rect(pad, pad, size - pad, size - pad), paint)
                }
            }

            val circ = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val cCanvas = Canvas(circ)
            val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE }
            val r = size * 0.5f - 1f
            cCanvas.drawCircle(size * 0.5f, size * 0.5f, r, maskPaint)
            val xferPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            }
            cCanvas.drawBitmap(raw, Rect(0, 0, size, size), RectF(0f, 0f, size.toFloat(), size.toFloat()), xferPaint)
            // Promote finalized immutable icon to GPU-only HARDWARE bitmap (zero CPU heap duplicate)
            val hw = try {
                circ.copy(Bitmap.Config.HARDWARE, false)
            } catch (_: Throwable) {
                null
            }
            val finalBmp = if (hw != null) {
                circ.recycle()
                hw
            } else {
                circ
            }
            finalBmp.asImageBitmap()
        } catch (_: Throwable) {
            null
        } finally {
            tmp?.recycle()
            raw?.recycle()
        }
    }

    fun launchApp(pkg: String): Boolean = try {
        val pm = appContext.packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(pkg)
            ?: pm.getLaunchIntentForPackage(pkg)
            ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(intent)
        true
    } catch (_: Throwable) {
        false
    }

    fun openAppInfo(pkg: String) {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$pkg")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
        } catch (_: Throwable) {
        }
    }

    fun openUrl(url: String): Boolean = try {
        val parsed = Uri.parse(url.trim())
        val scheme = parsed.scheme?.lowercase(Locale.US)
        if ((scheme != "https" && scheme != "http") || parsed.host.isNullOrBlank()) {
            false
        } else {
            val intent = Intent(Intent.ACTION_VIEW, parsed).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
            true
        }
    } catch (_: Throwable) {
        false
    }

    fun uninstallApp(pkg: String) {
        try {
            val intent = Intent(Intent.ACTION_DELETE).apply {
                data = Uri.parse("package:$pkg")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
        } catch (_: Throwable) {
            try {
                @Suppress("DEPRECATION")
                val fallback = Intent(Intent.ACTION_UNINSTALL_PACKAGE).apply {
                    data = Uri.parse("package:$pkg")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                appContext.startActivity(fallback)
            } catch (_: Throwable) {
                openAppInfo(pkg)
            }
        }
    }

    fun forceStopApp(pkg: String): String {
        if (pkg.isBlank()) return "ERR"
        if (pkg == appContext.packageName) return "SELF"
        return try {
            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                openAppInfo(pkg)
                "SETTINGS"
            } else {
                am.killBackgroundProcesses(pkg)
                "KILLED"
            }
        } catch (_: Throwable) {
            openAppInfo(pkg)
            "SETTINGS"
        }
    }

    fun openSystemSettings(section: String) {
        val action = when (section) {
            "network" -> Settings.ACTION_WIFI_SETTINGS
            "apps" -> Settings.ACTION_APPLICATION_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "dream" -> Settings.ACTION_DREAM_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        try {
            appContext.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Throwable) {
            try {
                appContext.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Throwable) {
            }
        }
    }

    fun getLocalIp(): String = try {
        val ifaces = NetworkInterface.getNetworkInterfaces()
        while (ifaces != null && ifaces.hasMoreElements()) {
            val iface = ifaces.nextElement()
            if (!iface.isUp || iface.isLoopback) continue
            val name = iface.name.lowercase(Locale.US)
            if (name.contains("tun") || name.contains("ppp") || name.contains("nord")) continue
            val addrs = iface.inetAddresses
            while (addrs.hasMoreElements()) {
                val addr = addrs.nextElement()
                if (!addr.isLoopbackAddress && addr is Inet4Address) {
                    val b = addr.address
                    val b0 = b[0].toInt() and 0xFF
                    val b1 = b[1].toInt() and 0xFF
                    if (b0 == 10 || (b0 == 192 && b1 == 168) || (b0 == 172 && b1 in 16..31)) {
                        return addr.hostAddress ?: continue
                    }
                }
            }
        }
        "127.0.0.1"
    } catch (_: Throwable) {
        "127.0.0.1"
    }

    fun isMusicActive(): Boolean = try {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.isMusicActive
    } catch (_: Throwable) {
        false
    }

    fun mediaPlayPause() {
        try {
            val am = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val now = SystemClock.uptimeMillis()
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
        } catch (_: Throwable) {
        }
    }

    fun triggerSleep() {
        try {
            val dream = Intent(Intent.ACTION_MAIN).apply {
                setClassName("com.android.systemui", "com.android.systemui.Somnambulator")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(dream)
        } catch (_: Throwable) {
            openSystemSettings("dream")
        }
    }

    fun openTvInputs(): Boolean {
        val candidates = listOf(
            Intent("com.android.tv.action.OPEN_INPUTS"),
            Intent(Intent.ACTION_VIEW, Uri.parse("content://android.media.tv/channel")),
            Intent(Intent.ACTION_VIEW, Uri.parse("content://android.media.tv/passthrough")),
            Intent(Settings.ACTION_DISPLAY_SETTINGS),
        )
        for (i in candidates) {
            try {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (i.resolveActivity(appContext.packageManager) != null) {
                    appContext.startActivity(i)
                    return true
                }
            } catch (_: Throwable) {
            }
        }
        return false
    }

    fun exportBackup(json: String): String = try {
        if (json.toByteArray(Charsets.UTF_8).size > 512 * 1024) {
            "ERR:Backup exceeds 512 KiB size limit"
        } else {
            val f = File(appContext.filesDir, "astryx_launcher_backup.json")
            val tmp = File(appContext.filesDir, "astryx_launcher_backup.json.tmp")
            tmp.writeText(json)
            if (!tmp.renameTo(f)) {
                f.writeText(json)
                tmp.delete()
            }
            f.absolutePath
        }
    } catch (t: Throwable) {
        "ERR:${t.message ?: "export failed"}"
    }

    fun importBackup(): String = try {
        val f = File(appContext.filesDir, "astryx_launcher_backup.json")
        if (!f.isFile || f.length() <= 0L || f.length() > 512L * 1024L) "" else f.readText()
    } catch (_: Throwable) {
        ""
    }

    fun isDefaultHome(): Boolean = try {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val ri = appContext.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        ri?.activityInfo?.packageName == appContext.packageName
    } catch (_: Throwable) {
        false
    }

    fun openHomeSettings(): Boolean {
        val act = activityRef?.get()
        if (act != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val rm = appContext.getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                    @Suppress("DEPRECATION")
                    act.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 902)
                    return true
                }
            } catch (_: Throwable) {
            }
        }
        val candidates = listOf(
            Intent(Settings.ACTION_HOME_SETTINGS),
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
        )
        val pm = appContext.packageManager
        for (intent in candidates) {
            try {
                if (intent.resolveActivity(pm) != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    appContext.startActivity(intent)
                    return true
                }
            } catch (_: Throwable) {
            }
        }
        return try {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val chooser = Intent.createChooser(homeIntent, "Choose Default Home Launcher")
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(chooser)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun getSystemStatus(): TvSystemStatus {
        return try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork
            val caps = if (net != null) cm.getNetworkCapabilities(net) else null
            val connected = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val netType = when {
                caps == null -> "Offline"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                else -> "Online"
            }
            var vpnActive = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            if (!vpnActive) {
                @Suppress("DEPRECATION")
                for (n in cm.allNetworks) {
                    val c = cm.getNetworkCapabilities(n)
                    if (c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                        vpnActive = true
                        break
                    }
                }
            }
            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val ramFreeMb = (mi.availMem / (1024L * 1024L)).toInt()
            val ramTotalMb = (mi.totalMem / (1024L * 1024L)).toInt()

            val stat = StatFs(Environment.getDataDirectory().path)
            val freeGb = ((stat.availableBytes.toDouble() / 1_073_741_824.0) * 10.0).roundToInt() / 10.0
            val totalGb = ((stat.totalBytes.toDouble() / 1_073_741_824.0) * 10.0).roundToInt() / 10.0

            TvSystemStatus(
                networkType = netType,
                isConnected = connected,
                isVpnActive = vpnActive,
                deviceModel = Build.MODEL ?: "Android TV",
                androidVersion = Build.VERSION.RELEASE ?: "12",
                ramFreeMb = ramFreeMb,
                ramTotalMb = ramTotalMb,
                storageFreeGb = freeGb,
                storageTotalGb = totalGb,
            )
        } catch (_: Throwable) {
            TvSystemStatus()
        }
    }

    fun clearRam(): Pair<Int, Int> = try {
        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val beforeMi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(beforeMi)
        val beforeMb = (beforeMi.availMem / (1024L * 1024L)).toInt()

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val packages = appContext.packageManager.getInstalledApplications(0)
            for (app in packages) {
                val pkg = app.packageName ?: continue
                if (pkg == appContext.packageName) continue
                if (pkg.contains("vpn", ignoreCase = true)) continue
                try {
                    am.killBackgroundProcesses(pkg)
                } catch (_: Throwable) {
                }
            }
        }
        val afterMi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(afterMi)
        val afterMb = (afterMi.availMem / (1024L * 1024L)).toInt()
        beforeMb to afterMb
    } catch (_: Throwable) {
        0 to 0
    }

    fun getPref(key: String): String = prefs.getString(key, "") ?: ""

    fun setPref(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    private fun signingCertDigests(pkgInfo: android.content.pm.PackageInfo?): Set<String> {
        if (pkgInfo == null) return emptySet()
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val si = pkgInfo.signingInfo ?: return emptySet()
            if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.signatures
        } ?: return emptySet()
        val md = MessageDigest.getInstance("SHA-256")
        return sigs.map { sig ->
            md.reset()
            md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    private fun verifyApkMatchesCurrentApp(apkFile: File): String? = try {
        val pm = appContext.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        @Suppress("DEPRECATION")
        val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            ?: return "Invalid APK archive"
        if (archiveInfo.packageName != appContext.packageName) {
            return "APK package mismatch (${archiveInfo.packageName})"
        }
        @Suppress("DEPRECATION")
        val installedInfo = pm.getPackageInfo(appContext.packageName, flags)
        val installedCerts = signingCertDigests(installedInfo)
        val archiveCerts = signingCertDigests(archiveInfo)
        if (installedCerts.isEmpty() || archiveCerts.isEmpty() || installedCerts.intersect(archiveCerts).isEmpty()) {
            return "APK signing certificate does not match installed app"
        }
        null
    } catch (t: Throwable) {
        "APK verification failed: ${t.message ?: t.javaClass.simpleName}"
    }

    fun getAppVersion(): String = try {
        appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName ?: "1.3.0"
    } catch (_: Throwable) {
        "1.3.0"
    }

    fun getCacheDirPath(): String = appContext.cacheDir.absolutePath

    fun installApk(apkPath: String): String = try {
        val file = File(apkPath).canonicalFile
        val cachePrefix = appContext.cacheDir.canonicalFile.path + File.separator
        val apkSize = if (file.isFile) file.length() else -1L
        if (!file.path.startsWith(cachePrefix)) {
            "ERR:Refused APK outside app cache directory"
        } else if (apkSize < 100_000L || apkSize > 120L * 1024L * 1024L) {
            "ERR:Downloaded APK file is missing or incomplete"
        } else {
            val verifyErr = verifyApkMatchesCurrentApp(file)
            if (verifyErr != null) {
                file.delete()
                "ERR:$verifyErr"
            } else if (!appContext.packageManager.canRequestPackageInstalls()) {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${appContext.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    appContext.startActivity(permIntent)
                } catch (_: Throwable) {
                }
                "NEED_PERMISSION"
            } else {
                val installer = appContext.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(appContext.packageName)
                    setSize(apkSize)
                }
                val sessionId = installer.createSession(params)
                var session: PackageInstaller.Session? = null
                var committed = false
                try {
                    session = installer.openSession(sessionId)
                    session.openWrite("astryx_update", 0, apkSize).use { out ->
                        FileInputStream(file).use { input ->
                            val buf = ByteArray(65_536)
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                            }
                        }
                        session.fsync(out)
                    }
                    val callbackIntent = Intent(appContext, UpdateInstallReceiver::class.java).apply {
                        action = UpdateInstallReceiver.ACTION_INSTALL_STATUS
                    }
                    val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                    } else {
                        PendingIntent.FLAG_UPDATE_CURRENT
                    }
                    val pending = PendingIntent.getBroadcast(appContext, sessionId, callbackIntent, flags)
                    session.commit(pending.intentSender)
                    committed = true
                    "OK"
                } finally {
                    if (!committed) {
                        try {
                            session?.abandon()
                        } catch (_: Throwable) {
                        }
                        try {
                            installer.abandonSession(sessionId)
                        } catch (_: Throwable) {
                        }
                    }
                    try {
                        session?.close()
                    } catch (_: Throwable) {
                    }
                }
            }
        }
    } catch (t: Throwable) {
        "ERR:${t.message ?: t.javaClass.simpleName}"
    }

    // =========================================================================
    // AirPlay (NSD/mDNS + RAOP AudioTrack) & Google Cast Discovery / Launcher
    // =========================================================================

    private val nsdManager: NsdManager? by lazy {
        appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    }
    private val airPlayNsdLock = Any()
    private var airPlayAudioRegListener: NsdManager.RegistrationListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    private var googleCastDiscListener: NsdManager.DiscoveryListener? = null
    private val discoveredCastDevices = ConcurrentHashMap<String, DiscoveredCastDevice>()
    private val resolveQueue = ArrayDeque<NsdServiceInfo>()
    private val resolveLock = Any()

    @Volatile private var isResolvingCast = false
    private var airPlayAudioTrack: AudioTrack? = null
    private val airPlayAudioLock = Any()

    fun getAirPlayDeviceId(): String {
        val existing = prefs.getString("airplay_device_id", "") ?: ""
        if (existing.matches(Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$"))) return existing
        val seed = try {
            @Suppress("HardwareIds")
            Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
                ?.filter { it.isLetterOrDigit() }
                ?.uppercase(Locale.US)
                .orEmpty()
        } catch (_: Throwable) {
            ""
        }.ifEmpty {
            UUID.randomUUID().toString().replace("-", "").uppercase(Locale.US)
        }
        val padded = (seed + "A57F01B2").take(8).padEnd(8, '0')
        val hex = padded.map {
            if (it in '0'..'9' || it in 'A'..'F') it else ((it.code % 6) + 'A'.code).toChar()
        }.joinToString("")
        val mac = "AA:57:${hex.substring(0, 2)}:${hex.substring(2, 4)}:${hex.substring(4, 6)}:${hex.substring(6, 8)}"
        prefs.edit().putString("airplay_device_id", mac).apply()
        return mac
    }

    fun startAirPlayNsd(deviceName: String, deviceId: String, audioPort: Int): Boolean {
        synchronized(airPlayNsdLock) {
            stopAirPlayNsd()
            val mgr = nsdManager ?: return false
            return try {
                try {
                    val wm = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    val lock = wm?.createMulticastLock("astryx_airplay_mdns")
                    lock?.setReferenceCounted(false)
                    lock?.acquire()
                    multicastLock = lock
                } catch (_: Throwable) {
                }

                val cleanName = deviceName.trim().ifEmpty { "Manticore TV" }.take(48)
                val cleanId = deviceId.trim().ifEmpty { getAirPlayDeviceId() }
                val raopPrefix = cleanId.replace(":", "")
                val audioInfo = NsdServiceInfo().apply {
                    serviceName = "${raopPrefix}@${cleanName.take(40)}"
                    serviceType = "_raop._tcp."
                    port = audioPort
                    setAttribute("txtvers", "1")
                    setAttribute("ch", "2")
                    setAttribute("cn", "0")
                    setAttribute("et", "0")
                    setAttribute("md", "0,1,2")
                    setAttribute("pw", "false")
                    setAttribute("sm", "false")
                    setAttribute("sr", "44100")
                    setAttribute("ss", "16")
                    setAttribute("sv", "false")
                    setAttribute("tp", "UDP")
                    setAttribute("vn", "3")
                    setAttribute("vs", "130.14")
                    setAttribute("am", "Shairport")
                    setAttribute("sf", "0x4")
                }
                val audioListener = object : NsdManager.RegistrationListener {
                    override fun onServiceRegistered(info: NsdServiceInfo) {}
                    override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                        synchronized(airPlayNsdLock) {
                            if (airPlayAudioRegListener === this) {
                                airPlayAudioRegListener = null
                                multicastLock?.let { l -> runCatching { if (l.isHeld) l.release() } }
                                multicastLock = null
                            }
                        }
                    }
                    override fun onServiceUnregistered(info: NsdServiceInfo) {}
                    override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
                }
                airPlayAudioRegListener = audioListener
                mgr.registerService(audioInfo, NsdManager.PROTOCOL_DNS_SD, audioListener)
                true
            } catch (_: Throwable) {
                airPlayAudioRegListener = null
                multicastLock?.let { l -> runCatching { if (l.isHeld) l.release() } }
                multicastLock = null
                false
            }
        }
    }

    fun stopAirPlayNsd() {
        synchronized(airPlayNsdLock) {
            val mgr = nsdManager
            airPlayAudioRegListener?.let { listener ->
                try {
                    mgr?.unregisterService(listener)
                } catch (_: Throwable) {
                }
            }
            airPlayAudioRegListener = null
            multicastLock?.let { lock ->
                try {
                    if (lock.isHeld) lock.release()
                } catch (_: Throwable) {
                }
            }
            multicastLock = null
        }
    }

    private fun stopGoogleCastDiscovery() {
        synchronized(castDiscLock) {
            val mgr = nsdManager
            googleCastDiscListener?.let { listener ->
                try {
                    mgr?.stopServiceDiscovery(listener)
                } catch (_: Throwable) {
                }
            }
            googleCastDiscListener = null
        }
        synchronized(resolveLock) {
            resolveQueue.clear()
            isResolvingCast = false
        }
    }

    private fun cleanNsdName(raw: String?): String =
        raw?.replace(CTRL_CHAR_RE, " ")?.trim()?.take(MAX_TXT_ATTR_LEN) ?: "Google Cast Device"

    private fun processNextCastResolve() {
        val mgr = nsdManager ?: return
        val next: NsdServiceInfo?
        synchronized(resolveLock) {
            if (isResolvingCast || resolveQueue.isEmpty()) return
            isResolvingCast = true
            next = resolveQueue.removeFirst()
        }
        if (next == null) return
        try {
            @Suppress("DEPRECATION")
            mgr.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    synchronized(resolveLock) { isResolvingCast = false }
                    processNextCastResolve()
                }

                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    try {
                        val attrs = resolved.attributes
                        fun attr(k: String): String {
                            val b = attrs[k] ?: return ""
                            return String(b, Charsets.UTF_8)
                                .replace(CTRL_CHAR_RE, " ")
                                .trim()
                                .take(MAX_TXT_ATTR_LEN)
                        }
                        @Suppress("DEPRECATION")
                        val ip = (resolved.host?.hostAddress ?: "").take(64)
                        val localIp = getLocalIp()
                        val rawName = cleanNsdName(resolved.serviceName)
                        val name = attr("fn").ifEmpty { rawName }
                        val model = attr("md").ifEmpty { "Chromecast" }
                        val status = attr("rs")
                        val key = "${rawName}@$ip:${resolved.port}"
                        if (discoveredCastDevices.size < MAX_CAST_DEVICES || discoveredCastDevices.containsKey(key)) {
                            discoveredCastDevices[key] = DiscoveredCastDevice(
                                name = name,
                                model = model,
                                status = status,
                                ip = ip,
                                port = resolved.port,
                                isThisTv = ip.isNotEmpty() && ip == localIp,
                            )
                            onStatusChanged?.invoke()
                        }
                    } catch (_: Throwable) {
                    } finally {
                        synchronized(resolveLock) { isResolvingCast = false }
                        processNextCastResolve()
                    }
                }
            })
        } catch (_: Throwable) {
            synchronized(resolveLock) { isResolvingCast = false }
        }
    }

    fun refreshGoogleCastDiscovery() {
        val mgr = nsdManager ?: return
        stopGoogleCastDiscovery()
        discoveredCastDevices.clear()
        try {
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}
                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    synchronized(resolveLock) {
                        if (resolveQueue.size < MAX_RESOLVE_QUEUE) resolveQueue.addLast(serviceInfo)
                    }
                    processNextCastResolve()
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                    val prefix = "${cleanNsdName(serviceInfo.serviceName)}@"
                    discoveredCastDevices.keys.filter { it.startsWith(prefix) }.forEach {
                        discoveredCastDevices.remove(it)
                    }
                    onStatusChanged?.invoke()
                }

                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    stopGoogleCastDiscovery()
                }

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }
            synchronized(castDiscLock) {
                googleCastDiscListener = listener
                mgr.discoverServices("_googlecast._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
            }
        } catch (_: Throwable) {
        }
    }

    fun getCastEnvironment(): CastEnvironmentInfo = try {
        val pm = appContext.packageManager
        var castInstalled = false
        var castVersion = ""
        try {
            val pi = pm.getPackageInfo("com.google.android.apps.mediashell", 0)
            if (pi.applicationInfo?.enabled != false) {
                castInstalled = true
                castVersion = pi.versionName ?: ""
            }
        } catch (_: Throwable) {
        }

        var friendlyName = ""
        var castStatus = ""
        val devices = discoveredCastDevices.values.toList()
        for (d in devices) {
            if (d.isThisTv) {
                if (friendlyName.isEmpty()) friendlyName = d.name
                if (castStatus.isEmpty()) castStatus = d.status
            }
        }
        if (friendlyName.isEmpty()) {
            friendlyName = try {
                Settings.Global.getString(appContext.contentResolver, "device_name")?.trim().orEmpty()
            } catch (_: Throwable) {
                ""
            }.ifEmpty { Build.MODEL ?: "Google TV" }
        }
        if (castStatus.isEmpty()) {
            castStatus = if (castInstalled) "Ready to Cast" else "Not Installed"
        }

        val thirdPartyCandidates = listOf(
            "com.ionitech.airscreen" to "AirScreen",
            "com.softmedia.receiver" to "AirPlay / DLNA Receiver",
            "com.waxrain.airplaydmr3" to "AirPin PRO",
            "com.waxrain.airplaydmr2" to "AirPin",
            "com.apowersoft.mirror.tv" to "ApowerMirror TV",
        )
        val thirdParty = ArrayList<ThirdPartyCastApp>()
        for ((pkg, fallbackLabel) in thirdPartyCandidates) {
            try {
                val ai = pm.getApplicationInfo(pkg, 0)
                val label = pm.getApplicationLabel(ai).toString().ifBlank { fallbackLabel }
                thirdParty.add(ThirdPartyCastApp(packageName = pkg, label = label))
            } catch (_: Throwable) {
            }
        }

        CastEnvironmentInfo(
            googleCastInstalled = castInstalled,
            googleCastVersion = castVersion,
            googleCastFriendlyName = friendlyName,
            googleCastStatus = castStatus,
            deviceMacId = getAirPlayDeviceId(),
            discoveredCastDevices = devices,
            thirdPartyCastApps = thirdParty,
        )
    } catch (_: Throwable) {
        CastEnvironmentInfo()
    }

    fun openGoogleCast(): String {
        val pkg = "com.google.android.apps.mediashell"
        val pm = appContext.packageManager
        val installed = try {
            pm.getPackageInfo(pkg, 0)
            true
        } catch (_: Throwable) {
            false
        }
        if (!installed) {
            openCastSettings()
            return "NOT_INSTALLED"
        }
        val intents = listOfNotNull(
            Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                setClassName(pkg, "org.chromium.chromecast.shell.CastWebContentsActivity")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            pm.getLeanbackLaunchIntentForPackage(pkg)?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) },
            pm.getLaunchIntentForPackage(pkg)?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) },
        )
        for (i in intents) {
            try {
                if (i.resolveActivity(pm) != null) {
                    appContext.startActivity(i)
                    return "LAUNCHED"
                }
            } catch (_: Throwable) {
            }
        }
        openCastSettings()
        return "OPENED_SETTINGS"
    }

    fun openCastSettings(): Boolean {
        val candidates = mutableListOf(Intent(Settings.ACTION_CAST_SETTINGS))
        try {
            appContext.packageManager.getPackageInfo("com.google.android.apps.mediashell", 0)
            candidates.add(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:com.google.android.apps.mediashell")
                },
            )
        } catch (_: Throwable) {
        }
        candidates.add(Intent(Settings.ACTION_DISPLAY_SETTINGS))
        candidates.add(Intent(Settings.ACTION_SETTINGS))
        for (i in candidates) {
            try {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (i.resolveActivity(appContext.packageManager) != null) {
                    appContext.startActivity(i)
                    return true
                }
            } catch (_: Throwable) {
            }
        }
        return false
    }

    fun castPlayVideo(url: String, title: String, source: String, startPosSec: Double): Boolean =
        CastPlayerActivity.launchVideo(appContext, url, title, source, startPosSec)

    fun castShowPhoto(filePath: String, source: String): Boolean =
        CastPlayerActivity.launchPhoto(appContext, filePath, source)

    fun castSetRate(rate: Float) = CastPlayerActivity.remoteSetRate(rate)
    fun castSeek(posSec: Double) = CastPlayerActivity.remoteSeek(posSec)
    fun castStop() = CastPlayerActivity.remoteStop()
    fun getCastPlayback(): CastPlaybackSnapshot = CastPlayerActivity.snapshot()

    fun airPlayAudioStart(sampleRate: Int, channels: Int): Boolean {
        val chMask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val rate = sampleRate.coerceIn(8_000, 48_000)
        return synchronized(airPlayAudioLock) {
            val prev = airPlayAudioTrack
            airPlayAudioTrack = null
            if (prev != null) {
                try {
                    prev.pause()
                    prev.flush()
                    prev.stop()
                } catch (_: Throwable) {
                }
                try {
                    prev.release()
                } catch (_: Throwable) {
                }
            }
            var track: AudioTrack? = null
            try {
                val minBuf = AudioTrack.getMinBufferSize(rate, chMask, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(8192)
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(rate)
                            .setChannelMask(chMask)
                            .build(),
                    )
                    .setBufferSizeInBytes(minBuf * 4)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                track.play()
                airPlayAudioTrack = track
                true
            } catch (_: Throwable) {
                runCatching { track?.release() }
                false
            }
        }
        }

    fun airPlayAudioWrite(pcmLe: ByteArray, length: Int = pcmLe.size): Int {
        if (length <= 0 || length > pcmLe.size) return 0
        synchronized(airPlayAudioLock) {
            val track = airPlayAudioTrack ?: return 0
            return try {
                track.write(pcmLe, 0, length, AudioTrack.WRITE_NON_BLOCKING)
            } catch (_: Throwable) {
                -1
            }
        }
    }

    fun airPlayAudioSetVolume(gain: Float) {
        synchronized(airPlayAudioLock) {
            val track = airPlayAudioTrack ?: return
            try {
                track.setVolume(gain.coerceIn(0f, 1f))
            } catch (_: Throwable) {
            }
        }
    }

    fun airPlayAudioFlush() {
        synchronized(airPlayAudioLock) {
            val track = airPlayAudioTrack ?: return
            try {
                track.pause()
                track.flush()
                track.play()
            } catch (_: Throwable) {
            }
        }
    }

    fun airPlayAudioStop() {
        synchronized(airPlayAudioLock) {
            val track = airPlayAudioTrack ?: return
            airPlayAudioTrack = null
            try {
                track.pause()
                track.flush()
                track.stop()
            } catch (_: Throwable) {
            }
            try {
                track.release()
            } catch (_: Throwable) {
            }
        }
    }
}
