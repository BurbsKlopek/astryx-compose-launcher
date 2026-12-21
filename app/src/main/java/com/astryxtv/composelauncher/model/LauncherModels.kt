package com.astryxtv.composelauncher.model

import androidx.compose.ui.graphics.Color
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

const val PREF_CONFIG_KEY = "astryx_rust_config_v1"
const val DONATE_URL = "https://buymeacoffee.com/burbsklopek"
const val GITHUB_REPO = "BurbsKlopek/manticore-compose-launcher"

@Serializable
enum class AstryxThemeId(val label: String, val surfaceTint: Triple<Int, Int, Int>) {
    Gothic("Manticore Gothic", Triple(14, 16, 28)),
    Neutral("Manticore Neutral", Triple(18, 20, 26)),
    Y2k("Manticore Y2K", Triple(14, 22, 38)),
    Matcha("Manticore Matcha", Triple(14, 24, 20)),
}

@Serializable
enum class WeatherScene(val label: String) {
    Auto("Auto (Live)"),
    ClearDay("Clear Day"),
    Golden("Golden Hour"),
    ClearNight("Starry Night"),
    Cloudy("Cloudy"),
    Fog("Fog"),
    Rain("Rain"),
    Storm("Storm"),
    Snow("Snow"),
    LiveUkSat("Live UK Sat"),
    LiveEarth("Live Earth"),
    AuroraBorealis("Aurora Shader"),
    LiquidMesh("Liquid Mesh"),
    DeepSpace("Deep Space"),
    OceanCaustics("Abyssal Caustics"),
    SolarPlasma("Solar Corona"),
    CyberGrid("Synthwave Grid"),
    BiolumWave("Silk Ribbons"),
    CustomLocal("Custom 4K Photo");

    fun isProceduralShader(): Boolean = when (this) {
        AuroraBorealis, LiquidMesh, DeepSpace, OceanCaustics, SolarPlasma, CyberGrid, BiolumWave -> true
        else -> false
    }
}

@Serializable
enum class StartupMode(val label: String) {
    Home("Stay on Home"),
    LaunchApp("Open Chosen App"),
    LastUsedApp("Resume Last App"),
    HdmiInput("TV / HDMI Input");

    fun next(): StartupMode = when (this) {
        Home -> LaunchApp
        LaunchApp -> LastUsedApp
        LastUsedApp -> HdmiInput
        HdmiInput -> Home
    }
}

@Serializable
data class AppFolder(
    val name: String = "Folder",
    val packages: List<String> = emptyList(),
)

val WEATHER_CITY_PRESETS: List<Triple<String, Double, Double>> = listOf(
    Triple("London · UK", 51.5074, -0.1278),
    Triple("Birmingham · UK", 52.4862, -1.8904),
    Triple("Manchester · UK", 53.4808, -2.2426),
    Triple("Edinburgh · UK", 55.9533, -3.1883),
    Triple("Bristol · UK", 51.4545, -2.5879),
    Triple("New York · US", 40.7128, -74.0060),
    Triple("Tokyo · JP", 35.6762, 139.6503),
)

val AIRPLAY_NAME_PRESETS: List<String> = listOf(
    "Manticore TV",
    "Living Room TV",
    "Google Streamer",
    "Cinema Room",
    "Bedroom TV",
)

@Serializable
enum class IconSize(val px: Float, val label: String) {
    Compact(62f, "Compact"),
    Standard(74f, "Standard"),
    Large(88f, "Large"),
}

@Serializable
enum class SortOrder {
    Alpha,
    Recent,
}

@Serializable
enum class LayoutStyle(val label: String) {
    Zenith("Zenith Horizon"),
    Classic("Classic Grid"),
}

@Serializable
enum class SettingsViewMode(val label: String) {
    Grid("Grid Cards"),
    List("Compact List"),
}

@Serializable
enum class FocusAnimStyle(val label: String) {
    KineticRipple("Kinetic Ripple"),
    MagneticWave("Magnetic Wave"),
    AmbientGlow("Ambient Glow"),
    BreathingHalo("Breathing Halo"),
    Minimal("Minimal"),
}

object ScreensaverStyleSerializer : KSerializer<ScreensaverStyle> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("ScreensaverStyle", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: ScreensaverStyle) {
        encoder.encodeString(value.name)
    }

    override fun deserialize(decoder: Decoder): ScreensaverStyle {
        return ScreensaverStyle.fromNameOrLegacy(decoder.decodeString())
    }
}

@Serializable(with = ScreensaverStyleSerializer::class)
enum class ScreensaverStyle(val label: String) {
    Astrolabe("Astrolabe Chronometer"),
    FlipClock("Split-Flap Flip Clock"),
    Orrery("Celestial Orrery"),
    TelemetryHud("Telemetry HUD"),
    GlassBento("Liquid Glass Bento");

    fun next(): ScreensaverStyle = when (this) {
        Astrolabe -> FlipClock
        FlipClock -> Orrery
        Orrery -> TelemetryHud
        TelemetryHud -> GlassBento
        GlassBento -> Astrolabe
    }

    companion object {
        fun fromNameOrLegacy(raw: String): ScreensaverStyle = when (raw.trim()) {
            "Astrolabe", "Classic" -> Astrolabe
            "FlipClock", "GlassCard" -> FlipClock
            "Orrery", "MinimalClock" -> Orrery
            "TelemetryHud", "EditorialSplit" -> TelemetryHud
            "GlassBento", "NeonRing" -> GlassBento
            else -> Astrolabe
        }
    }
}

data class AccentPreset(val name: String, val primary: Color, val secondary: Color)

val ACCENT_PRESETS: List<AccentPreset> = listOf(
    AccentPreset("Sky Blue", Color(56, 189, 248), Color(168, 85, 247)),
    AccentPreset("Violet", Color(168, 85, 247), Color(56, 189, 248)),
    AccentPreset("Neon Rose", Color(244, 63, 94), Color(167, 139, 250)),
    AccentPreset("Emerald", Color(16, 185, 129), Color(45, 212, 191)),
    AccentPreset("Amber Gold", Color(245, 158, 11), Color(251, 113, 133)),
    AccentPreset("Ice White", Color(226, 232, 240), Color(96, 165, 250)),
)

private fun sanitizeConfigText(s: String, maxChars: Int): String =
    s.trim().filter { !it.isISOControl() }.take(maxChars).trim()

private fun sanitizeStringList(items: List<String>, maxItems: Int, maxChars: Int): List<String> {
    val seen = LinkedHashSet<String>()
    val out = ArrayList<String>(items.size.coerceAtMost(maxItems))
    for (item in items) {
        if (out.size >= maxItems) break
        val clean = sanitizeConfigText(item, maxChars)
        if (clean.isNotEmpty() && seen.add(clean)) {
            out.add(clean)
        }
    }
    return out
}

@Serializable
data class LauncherConfig(
    @SerialName("astryx_theme") val astryxTheme: AstryxThemeId = AstryxThemeId.Gothic,
    @SerialName("weather_scene") val weatherScene: WeatherScene = WeatherScene.LiveUkSat,
    @SerialName("accent_idx") val accentIdx: Int = 0,
    @SerialName("menu_transparency") val menuTransparency: Boolean = true,
    @SerialName("menu_opacity") val menuOpacity: Float = 0.72f,
    @SerialName("bg_blur") val bgBlur: Int = 0,
    @SerialName("layout_style") val layoutStyle: LayoutStyle = LayoutStyle.Zenith,
    @SerialName("settings_view") val settingsView: SettingsViewMode = SettingsViewMode.Grid,
    @SerialName("focus_anim") val focusAnim: FocusAnimStyle = FocusAnimStyle.KineticRipple,
    @SerialName("modal_pop_in") val modalPopIn: Boolean = true,
    @SerialName("live_sky_motion") val liveSkyMotion: Boolean = true,
    @SerialName("show_status_pill") val showStatusPill: Boolean = true,
    @SerialName("weather_fx_overlay") val weatherFxOverlay: Boolean = true,
    @SerialName("auto_night_dim") val autoNightDim: Boolean = true,
    @SerialName("onboarding_done") val onboardingDone: Boolean = false,
    @SerialName("show_fps_meter") val showFpsMeter: Boolean = false,
    @SerialName("overlay_show_fps") val overlayShowFps: Boolean = true,
    @SerialName("overlay_show_hz") val overlayShowHz: Boolean = true,
    @SerialName("overlay_show_net") val overlayShowNet: Boolean = true,
    @SerialName("overlay_show_ram") val overlayShowRam: Boolean = false,
    @SerialName("overlay_show_cpu") val overlayShowCpu: Boolean = true,
    @SerialName("overlay_show_gpu") val overlayShowGpu: Boolean = true,
    @SerialName("weather_city") val weatherCity: String = "London · UK",
    @SerialName("weather_lat") val weatherLat: Double = 51.5074,
    @SerialName("weather_lon") val weatherLon: Double = -0.1278,
    @SerialName("ambient_timeout_secs") val ambientTimeoutSecs: Int = 180,
    @SerialName("screensaver_style") val screensaverStyle: ScreensaverStyle = ScreensaverStyle.Astrolabe,
    @SerialName("auto_clear_ram_on_home") val autoClearRamOnHome: Boolean = false,
    @SerialName("show_now_playing") val showNowPlaying: Boolean = true,
    @SerialName("web_companion_enabled") val webCompanionEnabled: Boolean = true,
    @SerialName("custom_wallpaper_path") val customWallpaperPath: String = "",
    @SerialName("app_folders") val appFolders: List<AppFolder> = emptyList(),
    @SerialName("startup_mode") val startupMode: StartupMode = StartupMode.Home,
    @SerialName("startup_app_pkg") val startupAppPkg: String = "",
    @SerialName("startup_delay_secs") val startupDelaySecs: Int = 2,
    @SerialName("lightweight_mode") val lightweightMode: Boolean = false,
    @SerialName("allow_vrr") val allowVrr: Boolean = true,
    @SerialName("auto_bg_fps") val autoBgFps: Boolean = true,
    @SerialName("icon_size") val iconSize: IconSize = IconSize.Standard,
    @SerialName("sort_order") val sortOrder: SortOrder = SortOrder.Alpha,
    @SerialName("show_header") val showHeader: Boolean = true,
    @SerialName("show_weather") val showWeather: Boolean = true,
    @SerialName("show_labels") val showLabels: Boolean = true,
    @SerialName("clock_24h") val clock24h: Boolean = true,
    @SerialName("show_mobile_apps") val showMobileApps: Boolean = true,
    @SerialName("show_system_apps") val showSystemApps: Boolean = false,
    @SerialName("favorites") val favorites: List<String> = emptyList(),
    @SerialName("hidden_apps") val hiddenApps: List<String> = emptyList(),
    @SerialName("recents") val recents: List<String> = emptyList(),
    @SerialName("custom_order") val customOrder: List<String> = emptyList(),
    @SerialName("custom_labels") val customLabels: Map<String, String> = emptyMap(),
    @SerialName("cast_enabled") val castEnabled: Boolean = true,
    @SerialName("airplay_enabled") val airplayEnabled: Boolean = true,
    @SerialName("airplay_video_enabled") val airplayVideoEnabled: Boolean = false,
    @SerialName("airplay_name") val airplayName: String = "Manticore TV",
) {
    fun accent(): Color {
        val idx = ((accentIdx % ACCENT_PRESETS.size) + ACCENT_PRESETS.size) % ACCENT_PRESETS.size
        return ACCENT_PRESETS[idx].primary
    }

    fun accent2(): Color {
        val idx = ((accentIdx % ACCENT_PRESETS.size) + ACCENT_PRESETS.size) % ACCENT_PRESETS.size
        return ACCENT_PRESETS[idx].secondary
    }

    fun modalFill(): Color {
        val (r, g, b) = astryxTheme.surfaceTint
        val a = if (menuTransparency) (menuOpacity.coerceIn(0.32f, 0.96f) * 255f).toInt() else 246
        return Color(r, g, b, a)
    }

    fun dockFill(): Color {
        val (r, g, b) = astryxTheme.surfaceTint
        val a = if (menuTransparency) ((menuOpacity - 0.14f).coerceIn(0.28f, 0.9f) * 255f).toInt() else 232
        return Color(r, g, b, a)
    }

    fun overlayFlags(): Int {
        var f = 0
        if (overlayShowFps) f = f or 1
        if (overlayShowHz) f = f or 2
        if (overlayShowNet) f = f or 4
        if (overlayShowRam) f = f or 8
        if (overlayShowCpu) f = f or 16
        if (overlayShowGpu) f = f or 32
        return f
    }

    fun sanitizedForExport(): LauncherConfig = this

    fun sanitize(
        cacheDir: String,
        installedApps: List<TvAppInfo> = emptyList(),
        isConfinedFile: (String, String) -> Boolean = { _, _ -> false },
    ): LauncherConfig {
        val blur = bgBlur.coerceIn(0, 5)
        val op = if (menuOpacity.isFinite()) menuOpacity.coerceIn(0.35f, 0.96f) else 0.72f
        val delay = startupDelaySecs.coerceIn(0, 30)
        val lat = if (weatherLat.isFinite() && weatherLat in -90.0..90.0) weatherLat else 51.5074
        val lon = if (weatherLon.isFinite() && weatherLon in -180.0..180.0) weatherLon else -0.1278
        val cleanCity = sanitizeConfigText(weatherCity, 120).ifEmpty { "London · UK" }
        val cleanAp = sanitizeConfigText(airplayName, 48).ifEmpty { "Manticore TV" }

        var cleanCustomWp = sanitizeConfigText(customWallpaperPath, 512)
        var cleanScene = weatherScene
        if (cleanCustomWp.isNotEmpty() && !isConfinedFile(cleanCustomWp, cacheDir)) {
            cleanCustomWp = ""
        }
        if (cleanScene == WeatherScene.CustomLocal && cleanCustomWp.isEmpty()) {
            cleanScene = WeatherScene.Auto
        }

        var cleanStartupPkg = sanitizeConfigText(startupAppPkg, 128)
        var cleanStartupMode = startupMode
        if (installedApps.isNotEmpty() && cleanStartupPkg.isNotEmpty() &&
            installedApps.none { it.packageName == cleanStartupPkg }
        ) {
            cleanStartupPkg = ""
            if (cleanStartupMode == StartupMode.LaunchApp) {
                cleanStartupMode = StartupMode.Home
            }
        }

        val cleanLabels = LinkedHashMap<String, String>()
        for ((k, v) in customLabels) {
            if (cleanLabels.size >= 256) break
            val ck = sanitizeConfigText(k, 128)
            val cv = sanitizeConfigText(v, 64)
            if (ck.isNotEmpty() && cv.isNotEmpty()) cleanLabels[ck] = cv
        }

        val cleanFolders = ArrayList<AppFolder>()
        for (folder in appFolders) {
            if (cleanFolders.size >= 32) break
            val fname = sanitizeConfigText(folder.name, 48).ifEmpty { "Folder" }
            val pkgs = sanitizeStringList(folder.packages, 64, 128)
            cleanFolders.add(AppFolder(name = fname, packages = pkgs))
        }

        return copy(
            bgBlur = blur,
            menuOpacity = op,
            startupDelaySecs = delay,
            weatherLat = lat,
            weatherLon = lon,
            weatherCity = cleanCity,
            airplayName = cleanAp,
            customWallpaperPath = cleanCustomWp,
            weatherScene = cleanScene,
            startupAppPkg = cleanStartupPkg,
            startupMode = cleanStartupMode,
            favorites = sanitizeStringList(favorites, 64, 128),
            hiddenApps = sanitizeStringList(hiddenApps, 256, 128),
            recents = sanitizeStringList(recents, 64, 128),
            customOrder = sanitizeStringList(customOrder, 256, 128),
            customLabels = cleanLabels,
            appFolders = cleanFolders,
            ambientTimeoutSecs = ambientTimeoutSecs.coerceAtLeast(0),
            accentIdx = ((accentIdx % ACCENT_PRESETS.size) + ACCENT_PRESETS.size) % ACCENT_PRESETS.size,
        )
    }
}

@Serializable
data class TvAppInfo(
    val packageName: String,
    val label: String,
    val category: String = "tv",
    val isLeanback: Boolean = true,
    val isSystemApp: Boolean = false,
    val versionName: String = "",
    val lastUpdateTime: Long = 0L,
)

@Serializable
data class TvSystemStatus(
    val networkType: String = "Offline",
    val isConnected: Boolean = false,
    val isVpnActive: Boolean = false,
    val deviceModel: String = "Android TV",
    val androidVersion: String = "12",
    val ramFreeMb: Int = 0,
    val ramTotalMb: Int = 0,
    val storageFreeGb: Double = 0.0,
    val storageTotalGb: Double = 0.0,
)

@Serializable
data class DiscoveredCastDevice(
    val name: String = "",
    val model: String = "",
    val status: String = "",
    val ip: String = "",
    val port: Int = 0,
    val isThisTv: Boolean = false,
)

@Serializable
data class ThirdPartyCastApp(
    val packageName: String = "",
    val label: String = "",
)

@Serializable
data class CastEnvironmentInfo(
    val googleCastInstalled: Boolean = false,
    val googleCastVersion: String = "",
    val googleCastFriendlyName: String = "",
    val googleCastStatus: String = "",
    val deviceMacId: String = "",
    val discoveredCastDevices: List<DiscoveredCastDevice> = emptyList(),
    val thirdPartyCastApps: List<ThirdPartyCastApp> = emptyList(),
)

@Serializable
data class CastPlaybackSnapshot(
    val active: Boolean = false,
    val isVideo: Boolean = false,
    val isPlaying: Boolean = false,
    val durationSec: Double = 0.0,
    val positionSec: Double = 0.0,
    val rate: Float = 0f,
    val title: String = "",
    val source: String = "",
)

sealed interface FocusTarget {
    data class Dock(val pos: Int) : FocusTarget
    data object Weather : FocusTarget
    data class Fav(val index: Int) : FocusTarget
    data class App(val index: Int) : FocusTarget
    data object RamPill : FocusTarget
}

sealed interface ActiveModal {
    data object None : ActiveModal
    data object Welcome : ActiveModal
    data object Weather : ActiveModal
    data object Theme : ActiveModal
    data object Settings : ActiveModal
    data object Updater : ActiveModal
    data object Overlay : ActiveModal
    data object Donate : ActiveModal
    data object WeatherCity : ActiveModal
    data object Folders : ActiveModal
    data object PowerMenu : ActiveModal
    data object PhoneCompanion : ActiveModal
    data object Backup : ActiveModal
    data object StartupOptions : ActiveModal
    data object Search : ActiveModal
    data class AppContext(val packageName: String) : ActiveModal
    data class RenameApp(val packageName: String) : ActiveModal
    data object SettingsQuickMenu : ActiveModal
    data object CastHub : ActiveModal
}

enum class SettingsZone {
    Ribbon,
    List,
    QuickBar,
}

data class ReleaseInfo(
    val version: String,
    val tag: String,
    val title: String,
    val notes: String,
    val publishedDate: String,
    val apkName: String,
    val apkUrl: String,
    val apkSize: Long,
    val apkSha256: String = "",
)

sealed interface UpdaterState {
    data object Idle : UpdaterState
    data object Checking : UpdaterState
    data class UpToDate(val latest: String? = null) : UpdaterState
    data class Available(val release: ReleaseInfo) : UpdaterState
    data class Downloading(val release: ReleaseInfo, val downloaded: Long, val total: Long) : UpdaterState
    data class ReadyToInstall(val release: ReleaseInfo, val apkPath: String) : UpdaterState
    data class NeedPermission(val release: ReleaseInfo, val apkPath: String) : UpdaterState
    data class Error(val message: String) : UpdaterState
}

fun sanitizeSingleLine(s: String, maxChars: Int): String =
    s.map { if (it.isISOControl()) ' ' else it }
        .joinToString("")
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .joinToString(" ")
        .take(maxChars)
