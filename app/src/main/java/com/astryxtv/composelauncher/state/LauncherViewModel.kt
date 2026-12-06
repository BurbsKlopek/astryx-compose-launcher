package com.astryxtv.composelauncher.state

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.astryxtv.composelauncher.data.A2uiEngine
import com.astryxtv.composelauncher.data.AirPlayReceiver
import com.astryxtv.composelauncher.data.AirPlayStatus
import com.astryxtv.composelauncher.model.GEMINI_MODELS
import com.astryxtv.composelauncher.data.GeminiClient
import com.astryxtv.composelauncher.data.OtaUpdater
import com.astryxtv.composelauncher.data.UpdateCheckOutcome
import com.astryxtv.composelauncher.data.WEB_COMPANION_PORT
import com.astryxtv.composelauncher.data.WeatherData
import com.astryxtv.composelauncher.data.WeatherRepository
import com.astryxtv.composelauncher.data.WebCmd
import com.astryxtv.composelauncher.data.WebCompanionServer
import com.astryxtv.composelauncher.model.ACCENT_PRESETS
import com.astryxtv.composelauncher.model.ActiveModal
import com.astryxtv.composelauncher.model.AppFolder
import com.astryxtv.composelauncher.model.AstryxThemeId
import com.astryxtv.composelauncher.model.CastEnvironmentInfo
import com.astryxtv.composelauncher.model.CastPlaybackSnapshot
import com.astryxtv.composelauncher.model.FocusAnimStyle
import com.astryxtv.composelauncher.model.FocusTarget
import com.astryxtv.composelauncher.model.IconSize
import com.astryxtv.composelauncher.model.LauncherConfig
import com.astryxtv.composelauncher.model.LayoutStyle
import com.astryxtv.composelauncher.model.PREF_CONFIG_KEY
import com.astryxtv.composelauncher.model.ReleaseInfo
import com.astryxtv.composelauncher.model.ScreensaverStyle
import com.astryxtv.composelauncher.model.SettingsZone
import com.astryxtv.composelauncher.model.SortOrder
import com.astryxtv.composelauncher.model.StartupMode
import com.astryxtv.composelauncher.model.TvAppInfo
import com.astryxtv.composelauncher.model.TvSystemStatus
import com.astryxtv.composelauncher.model.UpdaterState
import com.astryxtv.composelauncher.model.WeatherScene
import com.astryxtv.composelauncher.platform.PlatformBridge
import com.astryxtv.composelauncher.platform.UpdateInstallReceiver
import kotlinx.serialization.json.Json
import java.io.File
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

class LauncherViewModel(val bridge: PlatformBridge) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newFixedThreadPool(4) { r ->
        Thread(r, "AstryxIoWorker").apply { isDaemon = true }
    }
    private val serviceExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "AstryxNetSvc").apply { isDaemon = true }
    }
    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    val a2ui = A2uiEngine()
    val webCompanion = WebCompanionServer(bridge)
    val airPlay = AirPlayReceiver(bridge)

    // Persisted settings (atomic mirror allows safe off-main-thread reads from WebCompanionServer)
    private val configMirror = AtomicReference(LauncherConfig())
    var config by mutableStateOf(LauncherConfig())
        private set

    // Apps & icons
    var allApps by mutableStateOf<List<TvAppInfo>>(emptyList())
        private set
    var visibleApps by mutableStateOf<List<TvAppInfo>>(emptyList())
        private set
    var favoriteApps by mutableStateOf<List<TvAppInfo>>(emptyList())
        private set
    val iconCache = mutableStateMapOf<String, ImageBitmap>()
    private val iconLoading = HashSet<String>()
    private var iconCacheGen = 0L

    // Clock & environment
    var cachedTimeStr by mutableStateOf("")
        private set
    var cachedDateStr by mutableStateOf("")
        private set
    var cachedDateShort by mutableStateOf("")
        private set
    private var cachedEpochSec = -1L
    private var cachedClock24h = true
    private var cachedWeatherCity = ""
    private val timeFmt24 = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.getDefault())
    private val timeFmt12 = DateTimeFormatter.ofPattern("hh:mm:ss a", Locale.getDefault())
    private val dateFmtFull = DateTimeFormatter.ofPattern("EEEE, dd MMMM yyyy", Locale.getDefault())
    private val dateFmtShort = DateTimeFormatter.ofPattern("EEE dd MMM", Locale.getDefault())
    var currentHour by mutableIntStateOf(12)
        private set
    var currentMinute by mutableIntStateOf(0)
        private set

    var status by mutableStateOf(TvSystemStatus())
        private set
    var isDefaultHome by mutableStateOf(false)
        private set
    var isMusicActive by mutableStateOf(false)
        private set
    var localIp by mutableStateOf("127.0.0.1")
        private set
    var appVersion by mutableStateOf("1.3.0")
        private set

    // Weather & Wallpaper
    var weather by mutableStateOf<WeatherData?>(null)
        private set
    var useFahrenheit by mutableStateOf(false)
    var wallpaperBitmap by mutableStateOf<ImageBitmap?>(null)
        private set
    private var wallpaperLoadedKey: Pair<WeatherScene, Int>? = null
    private var wallpaperLoadingKey: Pair<WeatherScene, Int>? = null
    private var wallpaperInFlight = false
    private var wallpaperGen = 1L
    private var pendingWallpaperReload = false
    private var pendingCustomWallpaper: String? = null

    // Gemini AI & A2UI UI State
    var a2uiInput by mutableStateOf(A2uiEngine.SAMPLE_A2UI_PAYLOAD)
    var a2uiFeedback by mutableStateOf("")
    var a2uiRevision by mutableIntStateOf(0)
        private set
    var geminiPrompt by mutableStateOf("Suggest 3 great shows or movies to watch tonight")
    var geminiReply by mutableStateOf("")
    var geminiBusy by mutableStateOf(false)
    var geminiTextMode by mutableStateOf(false)
    var geminiListening by mutableStateOf(false)
    var geminiSpeaking by mutableStateOf(false)
    var geminiAudioLevel by mutableFloatStateOf(0f)
    private var geminiLastId: String? = null
    private var geminiWebLastId: String? = null

    // AirPlay / Cast / Updater
    var airPlayStatus by mutableStateOf(AirPlayStatus())
        private set
    var castEnv by mutableStateOf(CastEnvironmentInfo())
        private set
    var castPlayback by mutableStateOf(CastPlaybackSnapshot())
        private set
    var updaterState by mutableStateOf<UpdaterState>(UpdaterState.Idle)
        private set

    // Display VRR / FPS telemetry
    var displayHz by mutableFloatStateOf(60f)
        private set
    var maxDisplayHz by mutableFloatStateOf(60f)
        private set
    var vrrSupported by mutableStateOf(false)
        private set
    var fpsCurrent by mutableFloatStateOf(60f)
        private set
    var fpsOverlayActive by mutableStateOf(false)
        private set
    private var lastVrrVoteHz = -1f
    private var lastVrrVoteAtMs = 0L

    // Focus & Modal navigation
    var focus by mutableStateOf<FocusTarget>(FocusTarget.App(0))
    var lastAppIdx by mutableIntStateOf(0)
    var focusChangedTick by mutableIntStateOf(0)
        private set
    var focusChangedAtMs by mutableLongStateOf(0L)
        private set
    var lastGridCols by mutableIntStateOf(6)

    var modal by mutableStateOf<ActiveModal>(ActiveModal.None)
        private set
    private val modalStack = ArrayList<Pair<ActiveModal, Int>>()
    var modalFocus by mutableIntStateOf(0)
    var modalCloseFocused by mutableStateOf(false)
    var modalOpenedAtMs by mutableLongStateOf(0L)

    // Settings modal navigation state
    var settingsTab by mutableIntStateOf(0)
    var settingsZone by mutableStateOf(SettingsZone.List)
    var settingsRibbonFocus by mutableIntStateOf(0)

    // Text inputs & transient state
    var searchQuery by mutableStateOf("")
    var renameInput by mutableStateOf("")
    var weatherCityInput by mutableStateOf("")
    var folderNameInput by mutableStateOf("")
    var activeFolderIdx by mutableStateOf<Int?>(null)

    var toastMessage by mutableStateOf<String?>(null)
        private set
    private var toastAtMs = 0L

    // Screensaver & startup
    var ambientActive by mutableStateOf(false)
    var startupPending by mutableStateOf(false)
        private set
    private var startupStartedAtMs = 0L
    private var lastInputAtMs = SystemClock.elapsedRealtime()
    private val startTimeMs = SystemClock.elapsedRealtime()
    var timeSec by mutableFloatStateOf(0f)
        private set
    var ambientFxTimeSec by mutableFloatStateOf(0f)
        private set
    private var lastAmbientFxTickMs = 0L
    private var lastAirPlayPollMs = 0L

    // Lifecycle & background guards
    @Volatile
    var isPaused = false
    var companionStateRevision by mutableIntStateOf(0)
        private set
    var companionRunning by mutableStateOf(false)
        private set
    var textFieldFocused by mutableStateOf(false)
    private var geminiRequestGen = 0L
    private var lastAirPlaySpec: String? = null
    private var lastWebSpec: String? = null
    private val loadingApps = AtomicBoolean(false)
    private val loadingStatus = AtomicBoolean(false)
    private val loadingCastEnv = AtomicBoolean(false)
    private val clearingRam = AtomicBoolean(false)
    private val loadingWeather = AtomicBoolean(false)
    private val geocodingCity = AtomicBoolean(false)
    private var lastStatusPollMs = 0L
    private var lastWeatherPollMs = 0L
    private var lastSatRefreshMs = 0L
    private var lastHzPollMs = 0L

    // OK long-press state on TV remote
    private var selectDownSinceMs: Long? = null
    private var selectLongTriggered = false
    private var activeModalKeyHandler: ((Int) -> Boolean)? = null

    private fun runIo(task: () -> Unit) {
        if (ioExecutor.isShutdown) return
        try {
            ioExecutor.execute(task)
        } catch (_: Throwable) {
        }
    }

    init {
        val cacheDir = bridge.getCacheDirPath()
        val saved = bridge.getPref(PREF_CONFIG_KEY)
        var initialCfg = if (saved.isNotEmpty()) {
            runCatching { jsonCodec.decodeFromString<LauncherConfig>(saved) }.getOrElse { LauncherConfig() }
        } else {
            LauncherConfig()
        }
        // Migrate legacy plaintext Gemini key from JSON prefs into Android Keystore AES-256-GCM
        val encKey = bridge.getEncryptedSecret("gemini_api_key")
        val legacyKey = initialCfg.geminiApiKey.trim()
        val resolvedKey = when {
            encKey.isNotEmpty() -> encKey
            legacyKey.isNotEmpty() -> {
                bridge.setEncryptedSecret("gemini_api_key", legacyKey)
                legacyKey
            }
            else -> ""
        }
        initialCfg = initialCfg.copy(geminiApiKey = resolvedKey)
            .sanitize(cacheDir, emptyList(), WeatherRepository::isConfinedRegularFile)
        config = initialCfg
        configMirror.set(initialCfg)
        if (legacyKey.isNotEmpty()) {
            persistConfig()
        }
        appVersion = bridge.getAppVersion()
        localIp = bridge.getLocalIp()

        webCompanion.onStopAirPlayAudio = { airPlay.stopActiveAudioSession() }
        UpdateInstallReceiver.onInstallOutcome = { status, msg ->
            mainHandler.post {
                if (status == android.content.pm.PackageInstaller.STATUS_SUCCESS) {
                    updaterState = UpdaterState.UpToDate(appVersion)
                    showToast("✓ Astryx Launcher updated!")
                } else {
                    updaterState = UpdaterState.Error(msg)
                    showToast("Install error: $msg")
                }
            }
        }

        bridge.setVrrEnabled(config.allowVrr)
        displayHz = bridge.activeRefreshRateHz
        maxDisplayHz = maxOf(bridge.maxRefreshRateHz, displayHz)
        vrrSupported = bridge.vrrSupported

        if (!config.onboardingDone) {
            modal = ActiveModal.Welcome
            modalFocus = 4
        } else if (config.startupMode != StartupMode.Home) {
            startupPending = true
            startupStartedAtMs = SystemClock.elapsedRealtime()
        }

        bridge.onPackagesChanged = {
            mainHandler.post { refreshApps() }
        }
        bridge.onStatusChanged = {
            mainHandler.post { refreshStatus() }
        }

        updateClockCache()
        startOrStopNetworkServices()
        bridge.refreshGoogleCastDiscovery()
        refreshCastEnv()
        if (config.autoClearRamOnHome) {
            clearRam()
        }
        refreshApps()
        refreshStatus()
        refreshWeather()
        ensureWallpaper()
        checkForUpdate(silent = true)
        if (config.showFpsMeter) {
            fpsOverlayActive = bridge.setFpsOverlay(true, config.overlayFlags()) == "ON"
        }
    }

    fun shutdown() {
        bridge.onPackagesChanged = null
        bridge.onStatusChanged = null
        UpdateInstallReceiver.onInstallOutcome = null
        mainHandler.removeCallbacksAndMessages(null)
        serviceExecutor.shutdownNow()
        ioExecutor.shutdownNow()
        webCompanion.stop(clearToken = true)
        airPlay.stop()
    }

    fun registerModalKeyHandler(handler: ((Int) -> Boolean)?) {
        activeModalKeyHandler = handler
    }

    fun isTextEditingActive(): Boolean = textFieldFocused

    fun elapsedSec(): Float = ((SystemClock.elapsedRealtime() - startTimeMs) / 1000f) % 628.3185f

    fun needsComposeAnimation(): Boolean {
        if (isPaused || ambientActive) return false
        val now = SystemClock.elapsedRealtime()
        if (now - focusChangedAtMs < 650L || now - modalOpenedAtMs < 450L) return true
        return when (modal) {
            ActiveModal.Gemini -> true
            ActiveModal.Welcome -> !config.lightweightMode
            ActiveModal.Weather -> !config.lightweightMode && config.liveSkyMotion
            ActiveModal.None, ActiveModal.Theme -> {
                if (config.lightweightMode) return false
                val focusAnimActive = modal == ActiveModal.None && config.focusAnim != FocusAnimStyle.Minimal
                val sc = activeScene()
                val weatherFxActive = config.liveSkyMotion && !sc.isProceduralShader()
                focusAnimActive || weatherFxActive
            }
            else -> false
        }
    }

    fun tickAnimation() {
        val now = SystemClock.elapsedRealtime()
        val sec = ((now - startTimeMs) / 1000f) % 628.3185f
        timeSec = sec
        if (now - lastAmbientFxTickMs >= 40L) {
            lastAmbientFxTickMs = now
            ambientFxTimeSec = sec
        }
        if (geminiListening) {
            geminiAudioLevel = bridge.voiceLevel
            if (bridge.voiceAutoStopped) {
                finishGeminiVoiceListen()
            }
        } else if (bridge.isPlayingSpeech) {
            geminiSpeaking = true
            geminiAudioLevel = bridge.getSpeakLevel()
        } else if (geminiSpeaking) {
            geminiSpeaking = false
            geminiAudioLevel = 0f
        }
    }

    fun tickHousekeeping() {
        val now = SystemClock.elapsedRealtime()
        updateClockCache()
        drainWebCommands()

        if (toastMessage != null && now - toastAtMs > 3200L) {
            toastMessage = null
        }

        if (geminiListening) {
            geminiAudioLevel = bridge.voiceLevel
            if (bridge.voiceAutoStopped) {
                finishGeminiVoiceListen()
            }
        } else if (bridge.isPlayingSpeech) {
            geminiSpeaking = true
            geminiAudioLevel = bridge.getSpeakLevel()
        } else if (geminiSpeaking) {
            geminiSpeaking = false
            geminiAudioLevel = 0f
        }

        // Startup option delayed auto-launch
        if (startupPending && now - startupStartedAtMs >= config.startupDelaySecs * 1000L) {
            startupPending = false
            when (config.startupMode) {
                StartupMode.Home -> Unit
                StartupMode.LaunchApp -> {
                    val pkg = config.startupAppPkg
                    if (pkg.isNotEmpty()) launchApp(pkg)
                }
                StartupMode.LastUsedApp -> {
                    config.recents.firstOrNull()?.let { launchApp(it) }
                }
                StartupMode.HdmiInput -> {
                    bridge.openTvInputs()
                }
            }
        }

        // Ambient screensaver auto-idle
        if (!ambientActive &&
            modal == ActiveModal.None &&
            config.ambientTimeoutSecs > 0 &&
            now - lastInputAtMs >= config.ambientTimeoutSecs * 1000L
        ) {
            ambientActive = true
        }

        // Periodic background refreshes
        if (now - lastStatusPollMs >= 6000L) {
            refreshStatus()
        }
        if (now - lastWeatherPollMs >= 15 * 60_000L) {
            refreshWeather()
        }
        val sc = activeScene()
        if ((sc == WeatherScene.LiveUkSat || sc == WeatherScene.LiveEarth) &&
            now - lastSatRefreshMs >= 10 * 60_000L
        ) {
            lastSatRefreshMs = now
            invalidateWallpaper()
            ensureWallpaper()
        }
        if (vrrSupported && now - lastHzPollMs >= 1000L) {
            displayHz = bridge.activeRefreshRateHz
            lastHzPollMs = now
        }
        updateVrrVote(now)
    }

    private fun updateVrrVote(nowMs: Long) {
        if (!config.allowVrr) return
        val animActive = (nowMs - focusChangedAtMs < 600L) ||
            (nowMs - modalOpenedAtMs < 380L) ||
            (modal == ActiveModal.Gemini) ||
            (!config.lightweightMode && config.liveSkyMotion && activeScene().let {
                it.isProceduralShader() || it == WeatherScene.Rain || it == WeatherScene.Storm || it == WeatherScene.Snow
            })
        val targetHz = if (ambientActive) {
            min(30f, maxDisplayHz)
        } else if (animActive) {
            min(if (config.lightweightMode) 60f else maxDisplayHz, maxDisplayHz)
        } else if (config.autoBgFps) {
            min(48f, maxDisplayHz)
        } else {
            maxDisplayHz
        }
        if (abs(targetHz - lastVrrVoteHz) >= 1f && nowMs - lastVrrVoteAtMs >= 400L) {
            lastVrrVoteHz = targetHz
            lastVrrVoteAtMs = nowMs
            bridge.voteFrameRate(targetHz, force = false)
        }
    }

    fun notifyUserActivity() {
        lastInputAtMs = SystemClock.elapsedRealtime()
        if (ambientActive) {
            ambientActive = false
        }
    }

    fun showToast(msg: String) {
        toastMessage = msg
        toastAtMs = SystemClock.elapsedRealtime()
    }

    fun activeScene(): WeatherScene {
        if (config.weatherScene != WeatherScene.Auto) return config.weatherScene
        weather?.let { return it.scene }
        return when (currentHour) {
            in 6..7, in 16..18 -> WeatherScene.Golden
            in 8..15 -> WeatherScene.ClearDay
            else -> WeatherScene.ClearNight
        }
    }

    fun displayLabel(app: TvAppInfo): String {
        val custom = config.customLabels[app.packageName]?.trim()
        return if (!custom.isNullOrEmpty()) custom else app.label
    }

    fun fmtTemp(tempC: Int): String = if (useFahrenheit) {
        "${((tempC * 9f / 5f) + 32f).roundToInt()}°F"
    } else {
        "$tempC°C"
    }

    fun dockItems(): List<Pair<Int, String>> {
        val items = ArrayList<Pair<Int, String>>(9)
        items.add(0 to "Wi-Fi")
        items.add(1 to "VPN")
        items.add(2 to "Search")
        if (config.geminiEnabled) items.add(7 to "Gemini AI")
        if (config.castEnabled) items.add(8 to "AirPlay & Cast")
        items.add(3 to "Theme")
        items.add(4 to "A2UI")
        items.add(5 to "Refresh")
        items.add(6 to "Settings")
        return items
    }

    fun settingsDockPos(): Int {
        val items = dockItems()
        val idx = items.indexOfFirst { it.first == 6 }
        return if (idx >= 0) idx else (items.size - 1).coerceAtLeast(0)
    }

    fun hasUpdateAvailable(): Boolean = updaterState is UpdaterState.Available ||
        updaterState is UpdaterState.Downloading ||
        updaterState is UpdaterState.ReadyToInstall ||
        updaterState is UpdaterState.NeedPermission

    fun rotateCompanionToken(): String {
        val fresh = webCompanion.rotateToken()
        companionStateRevision++
        return fresh
    }

    fun companionUrl(fragment: String = ""): String {
        // Observe revision so Compose QR/URL refreshes immediately on token rotate or toggle
        @Suppress("UNUSED_VARIABLE")
        val rev = companionStateRevision
        val tok = webCompanion.token()
        val cleanFrag = fragment.trimStart('#')
        val sb = StringBuilder("http://$localIp:$WEB_COMPANION_PORT/")
        val hashParts = ArrayList<String>(2)
        if (cleanFrag.isNotEmpty()) hashParts.add(cleanFrag)
        if (tok.isNotEmpty()) hashParts.add("token=$tok")
        if (hashParts.isNotEmpty()) {
            sb.append('#').append(hashParts.joinToString("&"))
        }
        return sb.toString()
    }

    fun updateConfig(transform: (LauncherConfig) -> LauncherConfig) {
        val cacheDir = bridge.getCacheDirPath()
        val updated = transform(config).sanitize(cacheDir, allApps, WeatherRepository::isConfinedRegularFile)
        config = updated
        configMirror.set(updated)
        rebuildAppLists()
        persistConfig()
    }

    private fun persistConfig() {
        runCatching {
            val cur = configMirror.get()
            bridge.setEncryptedSecret("gemini_api_key", cur.geminiApiKey)
            val encoded = jsonCodec.encodeToString(LauncherConfig.serializer(), cur.copy(geminiApiKey = ""))
            bridge.setPref(PREF_CONFIG_KEY, encoded)
        }
    }

    fun exportConfigPretty(): String = runCatching {
        jsonCodec.encodeToString(LauncherConfig.serializer(), configMirror.get().sanitizedForExport())
    }.getOrDefault("{}")

    fun exportBackupAsync(onDone: (String) -> Unit) {
        val payload = exportConfigPretty()
        runIo {
            val res = bridge.exportBackup(payload)
            mainHandler.post { onDone(res) }
        }
    }

    fun importBackupAsync(onDone: (Boolean) -> Unit) {
        runIo {
            val raw = bridge.importBackup()
            mainHandler.post {
                val ok = raw.isNotBlank() && applyRestoredConfig(raw, allowKeyOverwrite = false)
                onDone(ok)
            }
        }
    }

    fun applyRestoredConfig(rawJson: String, allowKeyOverwrite: Boolean): Boolean {
        val parsed = runCatching {
            jsonCodec.decodeFromString(LauncherConfig.serializer(), rawJson)
        }.getOrNull() ?: return false
        val merged = if (!allowKeyOverwrite || parsed.geminiApiKey.isBlank()) {
            parsed.copy(
                geminiApiKey = config.geminiApiKey,
                airplayVideoEnabled = config.airplayVideoEnabled,
            )
        } else {
            parsed.copy(airplayVideoEnabled = config.airplayVideoEnabled)
        }
        val cacheDir = bridge.getCacheDirPath()
        val sanitized = merged.sanitize(cacheDir, allApps, WeatherRepository::isConfinedRegularFile)
        config = sanitized
        configMirror.set(sanitized)
        geminiLastId = null
        geminiWebLastId = null
        pendingCustomWallpaper = null
        rebuildAppLists()
        persistConfig()
        reloadVisibleIcons()
        bridge.setVrrEnabled(config.allowVrr)
        displayHz = bridge.activeRefreshRateHz
        maxDisplayHz = maxOf(bridge.maxRefreshRateHz, displayHz)
        vrrSupported = bridge.vrrSupported
        fpsOverlayActive = bridge.setFpsOverlay(config.showFpsMeter, config.overlayFlags()) == "ON"
        refreshWeather()
        invalidateWallpaper()
        ensureWallpaper()
        startOrStopNetworkServices()
        return true
    }

    fun reloadVisibleIcons() {
        iconCacheGen++
        iconCache.clear()
        iconLoading.clear()
        for (app in visibleApps) {
            requestAppIcon(app.packageName)
        }
    }

    fun startOrStopNetworkServices() {
        if (serviceExecutor.isShutdown) return
        val cacheDir = bridge.getCacheDirPath()
        val apEnabled = config.airplayEnabled
        val apName = config.airplayName
        val apVideo = config.airplayVideoEnabled
        val webEnabled = config.webCompanionEnabled
        try {
            serviceExecutor.execute {
                val ip = bridge.getLocalIp()
                val apSpec = "$apEnabled|$apName|$apVideo|$ip"
                val webSpec = "$webEnabled|$ip"
                if (apSpec != lastAirPlaySpec) {
                    lastAirPlaySpec = apSpec
                    if (apEnabled) {
                        airPlay.start(
                            deviceName = apName,
                            deviceId = bridge.getAirPlayDeviceId(),
                            cacheDir = cacheDir,
                            localIp = ip,
                            videoHttpEnabled = apVideo,
                            onStateChanged = {
                                mainHandler.post { airPlayStatus = airPlay.snapshot() }
                            },
                        )
                    } else {
                        airPlay.stop()
                    }
                    mainHandler.post {
                        localIp = ip
                        airPlayStatus = airPlay.snapshot()
                    }
                }
                if (webSpec != lastWebSpec) {
                    lastWebSpec = webSpec
                    if (webEnabled) {
                        webCompanion.start(
                            cacheDir = cacheDir,
                            localIp = ip,
                            configSnapshot = { exportConfigPretty() },
                            isPaused = { isPaused },
                            onWakeup = {
                                mainHandler.post { drainWebCommands() }
                            },
                        )
                    } else {
                        webCompanion.stop(clearToken = true)
                    }
                    mainHandler.post {
                        localIp = ip
                        companionRunning = webEnabled && webCompanion.isRunning()
                        companionStateRevision++
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun updateClockCache() {
        val epochSec = System.currentTimeMillis() / 1000L
        if (epochSec != cachedEpochSec ||
            cachedTimeStr.isEmpty() ||
            cachedClock24h != config.clock24h ||
            cachedWeatherCity != config.weatherCity
        ) {
            cachedEpochSec = epochSec
            cachedClock24h = config.clock24h
            cachedWeatherCity = config.weatherCity
            val zdt = ZonedDateTime.now()
            currentHour = zdt.hour
            currentMinute = zdt.minute
            cachedTimeStr = zdt.format(if (config.clock24h) timeFmt24 else timeFmt12)
            cachedDateStr = "${zdt.format(dateFmtFull)}  •  ${config.weatherCity}"
            cachedDateShort = zdt.format(dateFmtShort)
        }
    }

    private fun rebuildAppLists() {
        val vis = computeVisibleApps()
        val favs = config.favorites.mapNotNull { pkg -> vis.find { it.packageName == pkg } }
        visibleApps = vis
        favoriteApps = favs
        cachedEpochSec = -1L
        val dockMax = (dockItems().size - 1).coerceAtLeast(0)
        when (val f = focus) {
            is FocusTarget.Dock -> {
                if (!config.showHeader && vis.isNotEmpty()) {
                    focus = FocusTarget.App(0)
                } else if (f.pos > dockMax) {
                    focus = FocusTarget.Dock(dockMax)
                }
            }
            FocusTarget.Weather -> {
                if (!config.showHeader || !config.showWeather) {
                    focus = if (vis.isNotEmpty()) FocusTarget.App(0) else FocusTarget.Dock(settingsDockPos())
                }
            }
            is FocusTarget.Fav -> {
                focus = when {
                    favs.isEmpty() -> if (vis.isNotEmpty()) FocusTarget.App(0) else FocusTarget.Dock(settingsDockPos())
                    f.index >= favs.size -> FocusTarget.Fav(favs.size - 1)
                    else -> f
                }
            }
            is FocusTarget.App -> {
                focus = when {
                    vis.isEmpty() -> FocusTarget.Dock(settingsDockPos())
                    f.index >= vis.size -> FocusTarget.App(vis.size - 1)
                    else -> f
                }
            }
            else -> Unit
        }
    }

    private fun computeVisibleApps(): List<TvAppInfo> {
        var list = allApps.filter { app ->
            if (app.packageName in config.hiddenApps) return@filter false
            if (!config.showSystemApps && app.isSystemApp && !app.isLeanback) return@filter false
            if (!config.showMobileApps && !app.isLeanback) return@filter false
            true
        }
        list = when (config.sortOrder) {
            SortOrder.Alpha -> list.sortedBy { displayLabel(it).lowercase() }
            SortOrder.Recent -> list.sortedWith(
                compareBy<TvAppInfo> {
                    val idx = config.recents.indexOf(it.packageName)
                    if (idx < 0) Int.MAX_VALUE else idx
                }.thenBy { displayLabel(it).lowercase() },
            )
        }
        if (config.customOrder.isNotEmpty()) {
            list = list.sortedBy {
                val idx = config.customOrder.indexOf(it.packageName)
                if (idx < 0) Int.MAX_VALUE else idx
            }
        }
        if (config.layoutStyle == LayoutStyle.Zenith && config.favorites.isNotEmpty()) {
            list = list.sortedBy {
                val idx = config.favorites.indexOf(it.packageName)
                if (idx < 0) Int.MAX_VALUE else idx
            }
        }
        return list
    }

    fun requestAppIcon(pkg: String) {
        if (pkg in iconCache || pkg in iconLoading) return
        iconLoading.add(pkg)
        val iconPx = if (config.lightweightMode) 144 else 192
        val gen = iconCacheGen
        runIo {
            val bmp = bridge.getAppIconBitmap(pkg, iconPx)
            mainHandler.post {
                iconLoading.remove(pkg)
                if (bmp != null && gen == iconCacheGen) iconCache[pkg] = bmp
            }
        }
    }

    fun refreshApps() {
        if (!loadingApps.compareAndSet(false, true)) return
        val iconPx = if (config.lightweightMode) 144 else 192
        val gen = iconCacheGen
        runIo {
            try {
                val apps = bridge.getInstalledApps()
                val installedSet = apps.mapTo(HashSet()) { it.packageName }
                mainHandler.post {
                    allApps = apps
                    val staleKeys = iconCache.keys.filter { it !in installedSet }
                    staleKeys.forEach { iconCache.remove(it) }
                    if (apps.isNotEmpty() &&
                        config.startupAppPkg.isNotEmpty() &&
                        apps.none { it.packageName == config.startupAppPkg }
                    ) {
                        updateConfig {
                            it.copy(
                                startupAppPkg = "",
                                startupMode = if (it.startupMode == StartupMode.LaunchApp) StartupMode.Home else it.startupMode,
                            )
                        }
                    } else {
                        rebuildAppLists()
                    }
                    val missing = visibleApps.map { it.packageName }
                        .filter { it !in iconCache && iconLoading.add(it) }
                    if (missing.isNotEmpty()) {
                        runIo {
                            for (pkg in missing) {
                                val bmp = bridge.getAppIconBitmap(pkg, iconPx)
                                mainHandler.post {
                                    iconLoading.remove(pkg)
                                    if (bmp != null && gen == iconCacheGen) iconCache[pkg] = bmp
                                }
                            }
                        }
                    }
                }
            } finally {
                loadingApps.set(false)
            }
        }
    }

    fun refreshStatus() {
        lastStatusPollMs = SystemClock.elapsedRealtime()
        if (!loadingStatus.compareAndSet(false, true)) return
        ioExecutor.execute {
            try {
                val st = bridge.getSystemStatus()
                val home = bridge.isDefaultHome()
                val music = bridge.isMusicActive()
                val env = bridge.getCastEnvironment()
                val pb = bridge.getCastPlayback()
                mainHandler.post {
                    status = st
                    isDefaultHome = home
                    isMusicActive = music
                    castEnv = env
                    castPlayback = pb
                }
            } finally {
                loadingStatus.set(false)
            }
        }
    }

    fun refreshCastEnv() {
        if (!loadingCastEnv.compareAndSet(false, true)) return
        ioExecutor.execute {
            try {
                val env = bridge.getCastEnvironment()
                val pb = bridge.getCastPlayback()
                mainHandler.post {
                    castEnv = env
                    castPlayback = pb
                }
            } finally {
                loadingCastEnv.set(false)
            }
        }
    }

    fun refreshWeather() {
        lastWeatherPollMs = SystemClock.elapsedRealtime()
        if (!loadingWeather.compareAndSet(false, true)) return
        val lat = config.weatherLat
        val lon = config.weatherLon
        ioExecutor.execute {
            try {
                val w = WeatherRepository.fetchWeatherFor(lat, lon)
                if (w != null) {
                    mainHandler.post {
                        weather = w
                        ensureWallpaper()
                    }
                }
            } finally {
                loadingWeather.set(false)
            }
        }
    }

    fun invalidateWallpaper() {
        wallpaperGen++
        wallpaperBitmap = null
        wallpaperLoadedKey = null
        wallpaperLoadingKey = null
        pendingWallpaperReload = true
    }

    fun ensureWallpaper() {
        val scene = if (pendingCustomWallpaper != null) WeatherScene.CustomLocal else activeScene()
        if (scene.isProceduralShader()) {
            wallpaperBitmap = null
            wallpaperLoadedKey = null
            wallpaperLoadingKey = null
            pendingWallpaperReload = false
            return
        }
        val blur = config.bgBlur
        val key = scene to blur
        if (pendingCustomWallpaper == null && wallpaperLoadedKey == key && wallpaperBitmap != null) {
            return
        }
        if (wallpaperInFlight) {
            pendingWallpaperReload = true
            return
        }
        if (wallpaperLoadingKey == key && pendingCustomWallpaper == null) return
        wallpaperInFlight = true
        pendingWallpaperReload = false
        wallpaperLoadingKey = key
        val gen = wallpaperGen
        val customCommit = pendingCustomWallpaper
        val customPath = customCommit ?: config.customWallpaperPath
        val cacheDir = bridge.getCacheDirPath()
        val lw = config.lightweightMode

        runIo {
            val bmp = try {
                WeatherRepository.fetchWallpaperImage(scene, blur, customPath, cacheDir, lw)
            } catch (_: Throwable) {
                null
            }
            mainHandler.post {
                wallpaperInFlight = false
                if (wallpaperLoadingKey == key) wallpaperLoadingKey = null
                val isCur = gen == wallpaperGen
                if (customCommit != null) {
                    if (pendingCustomWallpaper == customCommit) pendingCustomWallpaper = null
                    if (isCur) {
                        if (bmp != null) {
                            val prevPath = config.customWallpaperPath
                            updateConfig {
                                it.copy(customWallpaperPath = customCommit, weatherScene = WeatherScene.CustomLocal)
                            }
                            if (prevPath.isNotEmpty() && prevPath != customCommit) {
                                runCatching { File(prevPath).delete() }
                            }
                            wallpaperBitmap = bmp
                            wallpaperLoadedKey = scene to blur
                            showToast("Applied custom 4K wallpaper!")
                        } else {
                            runCatching { File(customCommit).delete() }
                            showToast("Wallpaper image invalid or unreadable")
                        }
                    }
                } else if (isCur && scene == activeScene() && bmp != null) {
                    wallpaperBitmap = bmp
                    wallpaperLoadedKey = scene to blur
                }
                if (pendingWallpaperReload) {
                    pendingWallpaperReload = false
                    ensureWallpaper()
                }
            }
        }
    }

    fun forceRefreshAll() {
        refreshApps()
        refreshStatus()
        refreshWeather()
        val sc = activeScene()
        if (sc == WeatherScene.LiveUkSat || sc == WeatherScene.LiveEarth) {
            lastSatRefreshMs = SystemClock.elapsedRealtime()
            invalidateWallpaper()
            ensureWallpaper()
        }
        showToast("Refreshed apps, weather & live wallpaper")
    }

    fun clearRam() {
        if (!clearingRam.compareAndSet(false, true)) return
        showToast("Clearing background RAM...")
        runIo {
            try {
                val (beforeFree, afterFree) = bridge.clearRam()
                mainHandler.post {
                    if (afterFree > 0) {
                        status = status.copy(ramFreeMb = afterFree)
                        val freed = (afterFree - beforeFree).coerceAtLeast(0)
                        showToast(
                            if (freed > 0) "✓ RAM Cleared — +$freed MB freed ($afterFree MB free)"
                            else "✓ RAM Optimized — $afterFree MB free",
                        )
                    } else {
                        showToast("✓ RAM Optimized")
                    }
                }
            } finally {
                clearingRam.set(false)
            }
        }
    }

    fun checkForUpdate(silent: Boolean) {
        if (updaterState is UpdaterState.Checking || updaterState is UpdaterState.Downloading) return
        if (!silent) updaterState = UpdaterState.Checking
        val current = appVersion
        runIo {
            val outcome = OtaUpdater.checkForUpdate(current)
            mainHandler.post {
                when (outcome) {
                    is UpdateCheckOutcome.Available -> {
                        updaterState = UpdaterState.Available(outcome.release)
                        if (silent) {
                            showToast("Update ${outcome.release.tag} available — open Settings → App Updates")
                        }
                    }
                    is UpdateCheckOutcome.UpToDate -> {
                        runCatching { File(bridge.getCacheDirPath(), "astryx_update.apk").delete() }
                        if (!silent || !hasUpdateAvailable()) {
                            updaterState = UpdaterState.UpToDate(outcome.latest)
                        }
                    }
                    is UpdateCheckOutcome.Error -> {
                        if (!silent) updaterState = UpdaterState.Error(outcome.message)
                    }
                }
            }
        }
    }

    fun downloadUpdate(release: ReleaseInfo) {
        if (updaterState is UpdaterState.Downloading) return
        updaterState = UpdaterState.Downloading(release, 0L, release.apkSize)
        val cacheDir = bridge.getCacheDirPath()
        runIo {
            val res = OtaUpdater.downloadApk(
                url = release.apkUrl,
                cacheDir = cacheDir,
                expectedSize = release.apkSize,
                expectedSha256 = release.apkSha256,
            ) { dl, tot ->
                mainHandler.post {
                    val cur = updaterState
                    if (cur is UpdaterState.Downloading) {
                        updaterState = cur.copy(downloaded = dl, total = tot)
                    }
                }
            }
            mainHandler.post {
                res.onSuccess { apkPath ->
                    triggerInstallApk(release, apkPath)
                }.onFailure { err ->
                    val msg = err.message ?: "Download failed"
                    updaterState = UpdaterState.Error(msg)
                    showToast("Update failed: $msg")
                }
            }
        }
    }

    fun triggerInstallApk(release: ReleaseInfo, apkPath: String) {
        showToast("Verifying & preparing installer...")
        runIo {
            val res = bridge.installApk(apkPath)
            mainHandler.post {
                when {
                    res == "OK" -> {
                        updaterState = UpdaterState.ReadyToInstall(release, apkPath)
                        showToast("Launching Android TV installer...")
                    }
                    res == "NEED_PERMISSION" -> {
                        updaterState = UpdaterState.NeedPermission(release, apkPath)
                        showToast("Enable 'Install unknown apps' for Astryx, then press Install")
                    }
                    else -> {
                        val msg = res.removePrefix("ERR:")
                        updaterState = UpdaterState.Error(msg)
                        showToast("Install error: $msg")
                    }
                }
            }
        }
    }

    // Modal navigation
    fun openModal(newModal: ActiveModal) {
        if (newModal == ActiveModal.PhoneCompanion ||
            newModal == ActiveModal.CastHub ||
            newModal == ActiveModal.GeminiSettings ||
            newModal == ActiveModal.A2ui
        ) {
            localIp = bridge.getLocalIp()
            webCompanion.setLocalIp(localIp)
        }
        if (newModal == ActiveModal.Settings && modal == ActiveModal.None) {
            settingsTab = 0
            settingsZone = SettingsZone.List
            settingsRibbonFocus = 0
        }
        if (newModal == ActiveModal.WeatherCity) {
            weatherCityInput = ""
        }
        if (newModal is ActiveModal.RenameApp) {
            val app = allApps.find { it.packageName == newModal.packageName }
            renameInput = config.customLabels[newModal.packageName] ?: app?.label.orEmpty()
        }
        if (newModal == ActiveModal.None) {
            modalStack.clear()
        } else if (modal != ActiveModal.None && modal != newModal) {
            modalStack.add(modal to modalFocus)
        }
        modal = newModal
        modalFocus = if (newModal == ActiveModal.Welcome) 4 else 0
        modalCloseFocused = false
        modalOpenedAtMs = SystemClock.elapsedRealtime()
        selectDownSinceMs = null
        selectLongTriggered = false
    }

    fun closeModalStep() {
        if (modal == ActiveModal.Welcome && !config.onboardingDone) {
            updateConfig { it.copy(onboardingDone = true) }
        }
        if (modal == ActiveModal.Gemini) {
            geminiRequestGen++
            geminiBusy = false
            if (geminiListening) {
                bridge.stopVoiceRecording()
                geminiListening = false
            }
            bridge.stopSpeaking()
            geminiSpeaking = false
        }
        if (modal == ActiveModal.Folders) {
            activeFolderIdx = null
        }
        textFieldFocused = false
        modalCloseFocused = false
        activeModalKeyHandler = null
        if (modalStack.isNotEmpty()) {
            val (prevModal, prevFocus) = modalStack.removeAt(modalStack.lastIndex)
            if (prevModal == ActiveModal.Settings) settingsZone = SettingsZone.List
            modal = prevModal
            modalFocus = prevFocus
            modalOpenedAtMs = SystemClock.elapsedRealtime()
        } else {
            modal = ActiveModal.None
        }
    }

    // Actions
    fun launchApp(pkg: String) {
        val nextRecents = (listOf(pkg) + config.recents.filter { it != pkg }).take(24)
        updateConfig { it.copy(recents = nextRecents) }
        if (!bridge.launchApp(pkg)) {
            showToast("Could not launch $pkg")
        }
    }

    fun openVpnApp() {
        val vpn = allApps.find {
            val p = it.packageName.lowercase()
            val l = it.label.lowercase()
            "nordvpn" in p || "nordvpn" in l || "vpn" in p || "vpn" in l
        }
        if (vpn != null) {
            launchApp(vpn.packageName)
        } else {
            bridge.openSystemSettings("network")
        }
    }

    fun toggleFavorite(pkg: String) {
        val exists = pkg in config.favorites
        updateConfig { cfg ->
            cfg.copy(
                favorites = if (exists) cfg.favorites.filter { it != pkg } else cfg.favorites + pkg,
            )
        }
        showToast(if (exists) "Removed from Pinned Favorites" else "Pinned to Favorites")
    }

    fun moveAppOrder(pkg: String, delta: Int) {
        val favPos = config.favorites.indexOf(pkg)
        if (favPos >= 0) {
            val newPos = (favPos + delta).coerceIn(0, (config.favorites.size - 1).coerceAtLeast(0))
            if (newPos != favPos) {
                val list = config.favorites.toMutableList()
                val item = list.removeAt(favPos)
                list.add(newPos, item)
                updateConfig { it.copy(favorites = list) }
            }
            return
        }
        val baseOrder = if (config.customOrder.isEmpty()) {
            visibleApps.map { it.packageName }.toMutableList()
        } else {
            config.customOrder.toMutableList()
        }
        if (pkg !in baseOrder) baseOrder.add(pkg)
        val pos = baseOrder.indexOf(pkg)
        if (pos >= 0) {
            val newPos = (pos + delta).coerceIn(0, (baseOrder.size - 1).coerceAtLeast(0))
            if (newPos != pos) {
                val item = baseOrder.removeAt(pos)
                baseOrder.add(newPos, item)
                updateConfig { it.copy(customOrder = baseOrder) }
            }
        }
    }

    fun hideApp(pkg: String) {
        if (pkg !in config.hiddenApps) {
            updateConfig {
                it.copy(
                    hiddenApps = it.hiddenApps + pkg,
                    favorites = it.favorites.filter { f -> f != pkg },
                )
            }
            showToast("App hidden (restore in Settings)")
        }
    }

    fun unhideAllApps() {
        updateConfig { it.copy(hiddenApps = emptyList()) }
        showToast("Restored all hidden apps")
    }

    fun renameApp(pkg: String, newLabel: String) {
        val clean = newLabel.trim()
        updateConfig { cfg ->
            val map = cfg.customLabels.toMutableMap()
            if (clean.isEmpty()) map.remove(pkg) else map[pkg] = clean
            cfg.copy(customLabels = map)
        }
        showToast(if (clean.isEmpty()) "Reset app name" else "Renamed to $clean")
    }

    fun setCityCoordinates(label: String, lat: Double, lon: Double) {
        updateConfig { it.copy(weatherCity = label, weatherLat = lat, weatherLon = lon) }
        refreshWeather()
        showToast("Weather set to $label")
    }

    fun geocodeAndSetCity(query: String) {
        val clean = query.trim()
        if (clean.isEmpty() || !geocodingCity.compareAndSet(false, true)) return
        showToast("Searching '$clean'...")
        ioExecutor.execute {
            try {
                val res = WeatherRepository.geocodeCity(clean)
                mainHandler.post {
                    if (res != null) {
                        val (lbl, lat, lon) = res
                        setCityCoordinates(lbl, lat, lon)
                    } else {
                        showToast("City '$clean' not found")
                    }
                }
            } finally {
                geocodingCity.set(false)
            }
        }
    }

    fun setScene(scene: WeatherScene) {
        pendingCustomWallpaper = null
        updateConfig { it.copy(weatherScene = scene) }
        invalidateWallpaper()
        ensureWallpaper()
        showToast("Wallpaper: ${scene.label}")
    }

    fun syncOverlayService() {
        fpsOverlayActive = bridge.setFpsOverlay(config.showFpsMeter, config.overlayFlags()) == "ON"
    }

    fun triggerDockAction(actionId: Int) {
        when (actionId) {
            0 -> bridge.openSystemSettings("network")
            1 -> openVpnApp()
            2 -> {
                searchQuery = ""
                openModal(ActiveModal.Search)
            }
            3 -> openModal(ActiveModal.Theme)
            4 -> openModal(ActiveModal.A2ui)
            5 -> forceRefreshAll()
            6 -> openModal(ActiveModal.Settings)
            7 -> {
                geminiTextMode = false
                openModal(ActiveModal.Gemini)
                if (config.geminiApiKey.trim().isNotEmpty() && !geminiBusy) {
                    startGeminiVoiceListen()
                }
            }
            8 -> {
                localIp = bridge.getLocalIp()
                bridge.refreshGoogleCastDiscovery()
                refreshCastEnv()
                openModal(ActiveModal.CastHub)
            }
        }
    }

    // Gemini AI helpers
    private fun tvContextSummary(): String {
        val wStr = weather?.let { "${config.weatherCity}, ${it.condition} (${it.tempC}°C)" } ?: config.weatherCity
        val favNames = favoriteApps.take(6).map { displayLabel(it) }.filter { it.isNotEmpty() }
        return "Time: $cachedTimeStr $cachedDateStr; Weather: $wStr; Installed apps: ${allApps.size}; Pinned apps: [${favNames.joinToString(", ")}]"
    }

    fun startGeminiVoiceListen() {
        if (!config.geminiEnabled) {
            a2uiFeedback = "Gemini AI is disabled in Settings"
            return
        }
        if (config.geminiApiKey.trim().isEmpty()) {
            a2uiFeedback = "Add your Gemini API key via Phone Companion first"
            return
        }
        bridge.stopSpeaking()
        geminiSpeaking = false
        val st = bridge.startVoiceRecording()
        when {
            st == "OK" -> {
                geminiListening = true
                a2uiFeedback = "🎤 Listening — speak now (auto-sends on pause, or press OK)"
            }
            st == "NEED_MIC_PERMISSION" -> {
                geminiListening = false
                a2uiFeedback = "Allow microphone access on TV, then press Speak again"
            }
            else -> {
                geminiListening = false
                a2uiFeedback = st.removePrefix("ERR:")
            }
        }
    }

    fun finishGeminiVoiceListen() {
        geminiListening = false
        val wav = bridge.stopVoiceRecording()
        if (wav.size < 800) {
            a2uiFeedback = "Didn't catch that — press Speak and talk closer to the mic"
            return
        }
        askGeminiVoice(wav, "audio/wav", isWeb = false)
    }

    fun askGeminiVoice(audio: ByteArray, mime: String, isWeb: Boolean) {
        if (!config.geminiEnabled) {
            a2uiFeedback = "Gemini AI is disabled in Settings"
            showToast("Gemini AI is disabled in Settings")
            return
        }
        if (geminiBusy) return
        val apiKey = config.geminiApiKey
        val model = config.geminiModel
        val prevId = if (isWeb) geminiWebLastId else geminiLastId
        val tvCtx = tvContextSummary()
        val reqGen = ++geminiRequestGen
        geminiBusy = true
        a2uiFeedback = "✦ Gemini ($model) processing voice..."
        runIo {
            var res: Result<com.astryxtv.composelauncher.data.GeminiReply>? = null
            try {
                res = GeminiClient.askTvVoiceAssistant(apiKey, model, audio, mime, prevId, tvCtx)
            } finally {
                val finalRes = res ?: Result.failure(IllegalStateException("Gemini voice request aborted"))
                mainHandler.post {
                    if (reqGen != geminiRequestGen) return@post
                    geminiBusy = false
                    finalRes.onSuccess { reply ->
                        if (reply.interactionId.isNotEmpty()) {
                            if (isWeb) geminiWebLastId = reply.interactionId else geminiLastId = reply.interactionId
                        }
                        geminiReply = reply.text
                        val canSpeak = !isPaused && !geminiTextMode && (isWeb || modal == ActiveModal.Gemini)
                        if (canSpeak) {
                            val played = reply.ttsWav?.let { bridge.playWavBytes(it) } ?: false
                            if (!played) bridge.speakFallbackTts(reply.text)
                            a2uiFeedback = "🔊 Speaking (${config.geminiModel})"
                        } else {
                            a2uiFeedback = "✓ Gemini (${config.geminiModel}) replied"
                        }
                    }.onFailure { err ->
                        val msg = err.message ?: "Error"
                        a2uiFeedback = "Gemini error: $msg"
                        showToast("Gemini error: $msg")
                    }
                }
            }
        }
    }

    fun askGeminiText(prompt: String, isWeb: Boolean = false) {
        if (!config.geminiEnabled) {
            a2uiFeedback = "Gemini AI is disabled in Settings"
            showToast("Gemini AI is disabled in Settings")
            return
        }
        if (geminiBusy) return
        bridge.stopSpeaking()
        geminiSpeaking = false
        val apiKey = config.geminiApiKey
        val model = config.geminiModel
        val prevId = if (isWeb) geminiWebLastId else geminiLastId
        val tvCtx = tvContextSummary()
        val withTts = !geminiTextMode
        val reqGen = ++geminiRequestGen
        geminiBusy = true
        a2uiFeedback = "✦ Gemini ($model) thinking..."
        runIo {
            var res: Result<com.astryxtv.composelauncher.data.GeminiReply>? = null
            try {
                res = GeminiClient.askTvAssistant(apiKey, model, prompt, prevId, tvCtx, withTts)
            } finally {
                val finalRes = res ?: Result.failure(IllegalStateException("Gemini request aborted"))
                mainHandler.post {
                    if (reqGen != geminiRequestGen) return@post
                    geminiBusy = false
                    finalRes.onSuccess { reply ->
                        if (reply.interactionId.isNotEmpty()) {
                            if (isWeb) geminiWebLastId = reply.interactionId else geminiLastId = reply.interactionId
                        }
                        geminiReply = reply.text
                        val canSpeak = !isPaused && !geminiTextMode && (isWeb || modal == ActiveModal.Gemini)
                        if (canSpeak) {
                            val played = reply.ttsWav?.let { bridge.playWavBytes(it) } ?: false
                            if (!played) bridge.speakFallbackTts(reply.text)
                            a2uiFeedback = "🔊 Speaking (${config.geminiModel})"
                        } else {
                            a2uiFeedback = "✓ Gemini (${config.geminiModel}) replied"
                        }
                    }.onFailure { err ->
                        val msg = err.message ?: "Error"
                        a2uiFeedback = "Gemini error: $msg"
                        showToast("Gemini error: $msg")
                    }
                }
            }
        }
    }

    fun askGeminiA2ui(prompt: String) {
        if (!config.geminiEnabled) {
            a2uiFeedback = "Gemini AI is disabled in Settings"
            showToast("Gemini AI is disabled in Settings")
            return
        }
        if (geminiBusy) return
        val apiKey = config.geminiApiKey
        val model = config.geminiModel
        val tvCtx = tvContextSummary()
        val reqGen = ++geminiRequestGen
        geminiBusy = true
        a2uiFeedback = "🧩 Gemini ($model) building A2UI surface..."
        runIo {
            var res: Result<String>? = null
            try {
                res = GeminiClient.generateA2uiSurface(apiKey, model, prompt, tvCtx)
            } finally {
                val finalRes = res ?: Result.failure(IllegalStateException("Gemini A2UI request aborted"))
                mainHandler.post {
                    if (reqGen != geminiRequestGen) return@post
                    geminiBusy = false
                    finalRes.onSuccess { payload ->
                        a2uiInput = payload
                        a2ui.processJson(payload).onSuccess { count ->
                            a2uiRevision++
                            a2uiFeedback = "✓ Gemini generated & applied $count live A2UI surface message(s)"
                            showToast("✓ Gemini A2UI shelf added to Home!")
                        }.onFailure { err ->
                            a2uiFeedback = "Gemini JSON parse error: ${err.message}"
                        }
                    }.onFailure { err ->
                        val msg = err.message ?: "Error"
                        a2uiFeedback = "Gemini error: $msg"
                        showToast("Gemini error: $msg")
                    }
                }
            }
        }
    }

    fun applyA2uiJson(payload: String = a2uiInput) {
        a2ui.processJson(payload).onSuccess { n ->
            a2uiRevision++
            a2uiFeedback = "✓ Applied $n A2UI message(s)"
            showToast("✓ Applied $n A2UI message(s)")
        }.onFailure { err ->
            a2uiFeedback = "A2UI error: ${err.message}"
        }
    }

    fun clearCustomA2ui() {
        a2ui.clearCustom()
        a2uiRevision++
        a2uiFeedback = "Cleared all A2UI surfaces"
        showToast("Cleared A2UI surfaces")
    }

    private fun drainWebCommands() {
        while (true) {
            val cmd = webCompanion.pollCommand() ?: break
            notifyUserActivity()
            when (cmd) {
                is WebCmd.ClearRam -> clearRam()
                is WebCmd.ToggleOverlay -> {
                    updateConfig { it.copy(showFpsMeter = !it.showFpsMeter) }
                    syncOverlayService()
                    showToast(if (config.showFpsMeter) "HUD Overlay ON" else "HUD Overlay OFF")
                }
                is WebCmd.TriggerSleep -> bridge.triggerSleep()
                is WebCmd.SetCity -> geocodeAndSetCity(cmd.city)
                is WebCmd.SetTheme -> {
                    val theme = when (cmd.theme) {
                        "Y2k" -> AstryxThemeId.Y2k
                        "Matcha" -> AstryxThemeId.Matcha
                        "Neutral" -> AstryxThemeId.Neutral
                        else -> AstryxThemeId.Gothic
                    }
                    updateConfig { it.copy(astryxTheme = theme) }
                    showToast("Theme: ${theme.label}")
                }
                is WebCmd.SetScene -> {
                    val scene = WeatherScene.entries.find { it.name == cmd.scene } ?: WeatherScene.Auto
                    setScene(scene)
                }
                is WebCmd.CustomWallpaperUploaded -> {
                    if (WeatherRepository.isConfinedRegularFile(cmd.path, bridge.getCacheDirPath())) {
                        pendingCustomWallpaper = cmd.path
                        invalidateWallpaper()
                        ensureWallpaper()
                    } else {
                        showToast("Rejected invalid wallpaper path")
                    }
                }
                is WebCmd.PushA2ui -> applyA2uiJson(cmd.payload)
                is WebCmd.SetGeminiKey -> {
                    geminiLastId = null
                    geminiWebLastId = null
                    updateConfig { it.copy(geminiApiKey = cmd.key) }
                    showToast(if (cmd.key.isBlank()) "Cleared Gemini API key" else "✓ Saved Gemini API key")
                }
                is WebCmd.SetGeminiModel -> {
                    if (cmd.model in GEMINI_MODELS) {
                        geminiLastId = null
                        geminiWebLastId = null
                        updateConfig { it.copy(geminiModel = cmd.model) }
                        showToast("Gemini model: ${cmd.model}")
                    }
                }
                is WebCmd.AskGemini -> {
                    if (geminiListening) {
                        bridge.stopVoiceRecording()
                        geminiListening = false
                    }
                    geminiPrompt = cmd.prompt
                    openModal(ActiveModal.Gemini)
                    askGeminiText(cmd.prompt, isWeb = true)
                }
                is WebCmd.AskGeminiVoice -> {
                    webCompanion.releaseVoiceBytes(cmd.bytes.size)
                    if (geminiListening) {
                        bridge.stopVoiceRecording()
                        geminiListening = false
                    }
                    geminiTextMode = false
                    openModal(ActiveModal.Gemini)
                    askGeminiVoice(cmd.bytes, cmd.mime, isWeb = true)
                }
                is WebCmd.GeminiA2ui -> {
                    geminiPrompt = cmd.prompt
                    askGeminiA2ui(cmd.prompt)
                }
                is WebCmd.SetScreensaverStyle -> {
                    val style = ScreensaverStyle.entries.find { it.name == cmd.style } ?: ScreensaverStyle.Classic
                    updateConfig { it.copy(screensaverStyle = style) }
                    showToast("Screensaver Style: ${style.label}")
                }
                is WebCmd.ImportConfigJson -> {
                    if (applyRestoredConfig(cmd.json, allowKeyOverwrite = false)) {
                        showToast("Restored backup configuration!")
                    }
                }
                is WebCmd.CastVideoUrl -> {
                    refreshCastEnv()
                    showToast("Casting: ${cmd.title}")
                }
                is WebCmd.CastPhotoUploaded -> {
                    refreshCastEnv()
                    showToast("Displaying cast photo on TV")
                }
                is WebCmd.CastPlayPause -> refreshCastEnv()
                is WebCmd.CastStop -> {
                    refreshCastEnv()
                    showToast("Stopped Cast session")
                }
                is WebCmd.ToggleAirPlay -> {
                    updateConfig { it.copy(airplayEnabled = !it.airplayEnabled) }
                    startOrStopNetworkServices()
                    showToast(if (config.airplayEnabled) "AirPlay ON (${config.airplayName})" else "AirPlay Receiver OFF")
                }
                is WebCmd.SetAirPlayName -> {
                    val clean = cmd.name.trim().take(48)
                    if (clean.isNotEmpty()) {
                        updateConfig { it.copy(airplayName = clean) }
                        startOrStopNetworkServices()
                        showToast("AirPlay Name: $clean")
                    }
                }
            }
        }
    }

    // Hardware TV remote key handling
    fun handleKeyEvent(keyCode: Int, isDown: Boolean, repeatCount: Int): Boolean {
        if (isPaused) return false

        // Wake screensaver on first key press
        val hadAmbient = ambientActive
        notifyUserActivity()
        if (hadAmbient && isDown) {
            return true
        }

        if (startupPending && isDown && (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE)) {
            startupPending = false
            showToast("Startup auto-launch cancelled")
            return true
        }

        if (isDown && keyCode == KeyEvent.KEYCODE_HOME) {
            if (geminiListening) {
                bridge.stopVoiceRecording()
                geminiListening = false
            }
            bridge.stopSpeaking()
            geminiSpeaking = false
            modalStack.clear()
            modal = ActiveModal.None
            modalCloseFocused = false
            if (visibleApps.isNotEmpty()) focus = FocusTarget.App(0)
            return true
        }

        if (isDown && keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
            bridge.mediaPlayPause()
            showToast("Toggled Play / Pause")
            return true
        }

        if (isDown && (keyCode == KeyEvent.KEYCODE_SEARCH || keyCode == KeyEvent.KEYCODE_VOICE_ASSIST)) {
            if (modal == ActiveModal.None && config.geminiEnabled) {
                triggerDockAction(7)
                return true
            }
        }

        // Modal open path
        if (modal != ActiveModal.None) {
            if (!isDown) return false
            if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (modal == ActiveModal.Folders && activeFolderIdx != null) {
                    activeFolderIdx = null
                    modalFocus = 0
                    return true
                }
                closeModalStep()
                return true
            }
            // Ignore hardware key repeats on OK/Enter so long-pressing OK on a tile doesn't auto-click row 0
            val isSelect = keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                keyCode == KeyEvent.KEYCODE_ENTER ||
                keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                keyCode == KeyEvent.KEYCODE_SPACE
            if (isSelect && repeatCount > 0) return true
            // Allow normal typing / IME keys ONLY when an OutlinedTextField actually holds focus
            if (isTextEditingActive() && !modalCloseFocused) {
                val isNav = keyCode == KeyEvent.KEYCODE_DPAD_UP ||
                    keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                    keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
                    keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                if (!isNav) return false
            }
            return activeModalKeyHandler?.invoke(keyCode) == true
        }

        // Home screen key handling (exact match of handle_home_keys in app.rs)
        return handleHomeKeys(keyCode, isDown, repeatCount)
    }

    private fun handleHomeKeys(keyCode: Int, isDown: Boolean, repeatCount: Int): Boolean {
        val left = isDown && keyCode == KeyEvent.KEYCODE_DPAD_LEFT
        val right = isDown && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
        val up = isDown && keyCode == KeyEvent.KEYCODE_DPAD_UP
        val down = isDown && keyCode == KeyEvent.KEYCODE_DPAD_DOWN
        val isOkKey = keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
            keyCode == KeyEvent.KEYCODE_SPACE
        var menu = isDown && (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_F1 || keyCode == KeyEvent.KEYCODE_TAB)

        if (isDown && keyCode == KeyEvent.KEYCODE_BACK) {
            if ((focus is FocusTarget.Dock || focus is FocusTarget.Weather) && visibleApps.isNotEmpty()) {
                focus = FocusTarget.App(0)
                markFocusChanged()
            }
            return true
        }

        val dock = dockItems()
        val onAppTile = focus is FocusTarget.App || focus is FocusTarget.Fav
        val onSettingsDock = (focus as? FocusTarget.Dock)?.let { dock.getOrNull(it.pos)?.first == 6 } == true

        var select = false
        if (left || right || up || down) {
            selectDownSinceMs = null
            selectLongTriggered = false
        } else if (isOkKey && (onAppTile || onSettingsDock)) {
            if (isDown) {
                val now = SystemClock.elapsedRealtime()
                if (repeatCount == 0 && selectDownSinceMs == null) {
                    selectDownSinceMs = now
                    selectLongTriggered = false
                } else if (!selectLongTriggered) {
                    val elapsed = now - (selectDownSinceMs ?: now)
                    if (repeatCount >= 1 || elapsed >= 380L) {
                        selectLongTriggered = true
                        menu = true
                    }
                }
                if (!menu) return true
            } else {
                if (!selectLongTriggered) {
                    val since = selectDownSinceMs
                    if (since != null) {
                        if (SystemClock.elapsedRealtime() - since >= 380L) {
                            menu = true
                        } else {
                            select = true
                        }
                    }
                }
                selectDownSinceMs = null
                selectLongTriggered = false
                if (!select && !menu) return true
            }
        } else if (isOkKey) {
            selectDownSinceMs = null
            selectLongTriggered = false
            if (isDown && repeatCount == 0) select = true else return true
        }

        if (!(left || right || up || down || select || menu)) return false

        val dockLast = (dock.size - 1).coerceAtLeast(0)
        val hasWeather = config.showHeader && config.showWeather
        val favs = favoriteApps
        val vis = visibleApps
        val hasFavs = favs.isNotEmpty()
        val appLen = vis.size
        val cols = lastGridCols.coerceAtLeast(1)
        val prev = focus

        if (select) {
            when (val cur = focus) {
                is FocusTarget.Dock -> dock.getOrNull(cur.pos)?.let { (actionId, _) -> triggerDockAction(actionId) }
                FocusTarget.Weather -> openModal(ActiveModal.Weather)
                is FocusTarget.Fav -> favs.getOrNull(cur.index)?.let { launchApp(it.packageName) }
                is FocusTarget.App -> vis.getOrNull(cur.index)?.let { launchApp(it.packageName) }
                FocusTarget.RamPill -> clearRam()
            }
            return true
        }

        if (menu) {
            when (val cur = focus) {
                is FocusTarget.Dock -> if (dock.getOrNull(cur.pos)?.first == 6) {
                    openModal(ActiveModal.SettingsQuickMenu)
                }
                is FocusTarget.Fav -> favs.getOrNull(cur.index)?.let { openModal(ActiveModal.AppContext(it.packageName)) }
                is FocusTarget.App -> vis.getOrNull(cur.index)?.let { openModal(ActiveModal.AppContext(it.packageName)) }
                else -> Unit
            }
            return true
        }

        val isZenith = config.layoutStyle == LayoutStyle.Zenith
        val settingsPos = settingsDockPos()
        val hasHeader = config.showHeader
        when (val cur = focus) {
            is FocusTarget.Dock -> {
                val cPos = cur.pos.coerceAtMost(dockLast)
                when {
                    left -> if (cPos > 0) focus = FocusTarget.Dock(cPos - 1) else if (hasWeather) focus = FocusTarget.Weather
                    right -> focus = FocusTarget.Dock((cPos + 1).coerceAtMost(dockLast))
                    down -> when {
                        isZenith -> if (appLen > 0) focus = FocusTarget.App(0)
                        hasFavs -> focus = FocusTarget.Fav(0)
                        appLen > 0 -> focus = FocusTarget.App(0)
                    }
                }
            }
            FocusTarget.Weather -> when {
                right -> if (hasHeader) focus = FocusTarget.Dock(settingsPos)
                down -> when {
                    isZenith -> if (appLen > 0) focus = FocusTarget.App(0)
                    hasFavs -> focus = FocusTarget.Fav(0)
                    appLen > 0 -> focus = FocusTarget.App(0)
                }
            }
            is FocusTarget.Fav -> when {
                left -> focus = FocusTarget.Fav((cur.index - 1).coerceAtLeast(0))
                right -> focus = FocusTarget.Fav((cur.index + 1).coerceAtMost((favs.size - 1).coerceAtLeast(0)))
                up -> if (hasHeader) focus = if (hasWeather) FocusTarget.Weather else FocusTarget.Dock(settingsPos)
                down -> if (appLen > 0) focus = FocusTarget.App(cur.index.coerceAtMost(appLen - 1))
            }
            is FocusTarget.App -> {
                val i = cur.index
                if (isZenith) {
                    when {
                        left -> focus = FocusTarget.App((i - 1).coerceAtLeast(0))
                        right -> if (i + 1 < appLen) focus = FocusTarget.App(i + 1)
                        up -> if (hasHeader) focus = if (hasWeather) FocusTarget.Weather else FocusTarget.Dock(settingsPos)
                        down -> {
                            lastAppIdx = i
                            focus = FocusTarget.RamPill
                        }
                    }
                } else {
                    val col = i % cols
                    val row = i / cols
                    val totalRows = (appLen + cols - 1) / cols
                    when {
                        left -> if (col > 0) focus = FocusTarget.App(i - 1)
                        right -> if (col + 1 < cols && i + 1 < appLen) focus = FocusTarget.App(i + 1)
                        up -> when {
                            row > 0 -> focus = FocusTarget.App(i - cols)
                            hasFavs -> focus = FocusTarget.Fav(col.coerceAtMost(favs.size - 1))
                            hasWeather -> focus = FocusTarget.Weather
                            hasHeader -> focus = FocusTarget.Dock(settingsPos)
                        }
                        down -> if (row + 1 < totalRows) {
                            focus = FocusTarget.App((i + cols).coerceAtMost(appLen - 1))
                        } else {
                            lastAppIdx = i
                            focus = FocusTarget.RamPill
                        }
                    }
                }
            }
            FocusTarget.RamPill -> if (up) {
                focus = when {
                    appLen > 0 -> FocusTarget.App(lastAppIdx.coerceAtMost(appLen - 1))
                    hasHeader -> FocusTarget.Dock(settingsPos)
                    else -> FocusTarget.RamPill
                }
            }
        }

        if (focus != prev) {
            markFocusChanged()
        }
        return true
    }

    fun markFocusChanged() {
        focusChangedTick++
        focusChangedAtMs = SystemClock.elapsedRealtime()
    }
}
