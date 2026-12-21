package com.astryxtv.composelauncher.ui.modals

import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.astryxtv.composelauncher.data.AIRPLAY_AUDIO_PORT
import com.astryxtv.composelauncher.data.OtaUpdater
import com.astryxtv.composelauncher.data.QrCodeGenerator
import com.astryxtv.composelauncher.data.WEB_COMPANION_PORT
import com.astryxtv.composelauncher.model.ActiveModal
import com.astryxtv.composelauncher.model.DONATE_URL
import com.astryxtv.composelauncher.model.GITHUB_REPO
import com.astryxtv.composelauncher.model.IconSize
import com.astryxtv.composelauncher.model.LayoutStyle
import com.astryxtv.composelauncher.model.ScreensaverStyle
import com.astryxtv.composelauncher.model.SettingsZone
import com.astryxtv.composelauncher.model.SortOrder
import com.astryxtv.composelauncher.model.UpdaterState
import com.astryxtv.composelauncher.model.WEATHER_CITY_PRESETS
import com.astryxtv.composelauncher.state.LauncherViewModel
import com.astryxtv.composelauncher.ui.QrCodeView
import com.astryxtv.composelauncher.ui.drawSettingIcon
import com.astryxtv.composelauncher.ui.inLogicalDp
import com.astryxtv.composelauncher.ui.settingIconColor
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private data class SettingRow(
    val label: String,
    val desc: String,
    val valTxt: String,
    val isOn: Boolean,
    val icon: Int,
    val kind: Int, // 0=toggle, 1=cycle, 2=open
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsModal(vm: LauncherViewModel) {
    val tabs = listOf(
        "Appearance" to 201,
        "Weather & HUD" to 4,
        "Apps" to 2,
        "System" to 204,
    )
    val tab = vm.settingsTab.coerceIn(0, tabs.lastIndex)
    val accent = vm.config.accent()
    val accent2 = vm.config.accent2()
    val fill = vm.config.modalFill()

    val rows: List<SettingRow> = when (tab) {
        0 -> listOf(
            SettingRow("Theme & Glass", "Customize surface tint, 4K live weather or shader wallpaper, accent hue, and frosted glass blur.", vm.config.astryxTheme.label.replace("Manticore ", ""), true, 0, 2),
            SettingRow("Home Layout", "Switch between Zenith Horizon floating bottom dock and Classic full-screen App Grid.", vm.config.layoutStyle.label, true, 1, 1),
            SettingRow("Screensaver Style", "Pick the centered ambient clock aesthetic shown when your TV sits idle.", vm.config.screensaverStyle.label, true, 8, 1),
            SettingRow(
                "Ambient Clock Timer",
                "Idle timeout before Manticore dims the home grid into the static centered screensaver.",
                when (vm.config.ambientTimeoutSecs) {
                    0 -> "OFF"
                    60 -> "1 min"
                    180 -> "3 min"
                    else -> "5 min"
                },
                vm.config.ambientTimeoutSecs > 0,
                3,
                1,
            ),
            SettingRow("App Icon Size", "Scale home screen app tiles for comfortable 10-foot living-room readability.", vm.config.iconSize.label, true, 1, 1),
            SettingRow("Clock & Weather Header", "Display live time, date, and weather headline in the top-left of the home screen.", if (vm.config.showHeader) "ON" else "OFF", vm.config.showHeader, 6, 0),
            SettingRow("Show App Labels", "Display app names underneath each icon tile on the home screen.", if (vm.config.showLabels) "ON" else "OFF", vm.config.showLabels, 5, 0),
            SettingRow("Auto Night Dimming", "Gently dim background wallpaper luminance during late evening viewing hours.", if (vm.config.autoNightDim) "ON" else "OFF", vm.config.autoNightDim, 8, 0),
            SettingRow("Lightweight Mode", "Reduce tessellation detail and shader glow for lowest CPU/VRAM usage on older TVs.", if (vm.config.lightweightMode) "ON" else "OFF", vm.config.lightweightMode, 101, 0),
            SettingRow(
                "Allow VRR (Adaptive Refresh)",
                if (vm.vrrSupported) "Seamless variable refresh rate supported: steps display Hz cleanly between idle, scenes, and 120Hz motion."
                else "Allow seamless Android adaptive refresh voting when supported by TV panel & HDMI input.",
                when {
                    !vm.config.allowVrr -> "OFF"
                    vm.vrrSupported -> "ON · ${vm.displayHz.roundToInt()}Hz"
                    else -> "ON"
                },
                vm.config.allowVrr,
                14,
                0,
            ),
            SettingRow(
                "Auto Background Frame Rate",
                "Automatically tune backdrop & weather FX FPS to the optimal cadence for scene motion and GPU headroom.",
                if (vm.config.autoBgFps) "AUTO · VRR" else "MAX ${vm.maxDisplayHz.roundToInt()}Hz",
                vm.config.autoBgFps,
                14,
                0,
            ),
        )
        1 -> listOf(
            SettingRow("Live Weather Forecast", "Fetch and show real-time temperature and sky conditions in the header and ambient clock.", if (vm.config.showWeather) "ON" else "OFF", vm.config.showWeather, 4, 0),
            SettingRow("Weather City", "Choose your city or town for live forecast, temperature & automatic sky lighting.", vm.config.weatherCity, true, 4, 2),
            SettingRow("24-Hour UK Clock", "Format time as 24-hour digital (e.g. 21:45) or 12-hour AM/PM.", if (vm.config.clock24h) "ON" else "OFF", vm.config.clock24h, 3, 0),
            SettingRow("Live Status Pill", "Display compact Wi-Fi & VPN connectivity indicator icons in the top dock.", if (vm.config.showStatusPill) "ON" else "OFF", vm.config.showStatusPill, 7, 0),
            SettingRow("Now Playing Pill", "Show active music playback & play/pause badge when another media app is playing.", if (vm.config.showNowPlaying) "ON" else "OFF", vm.config.showNowPlaying, 7, 0),
            SettingRow("Performance HUD Overlay", "Configure FPS counter, display refresh Hz, CPU/GPU usage & RAM telemetry.", if (vm.config.showFpsMeter) "ON" else "OFF", vm.config.showFpsMeter, 14, 2),
            SettingRow("Realistic Weather FX Overlay", "Layer 3D rain, snow, storm bolts & rays gently over Custom Photos & UK Sat 1km maps.", if (vm.config.weatherFxOverlay) "ON" else "OFF", vm.config.weatherFxOverlay, 4, 0),
        )
        2 -> listOf(
            SettingRow("App Sort Order", "Arrange Home apps alphabetically or by most recently opened.", if (vm.config.sortOrder == SortOrder.Alpha) "A – Z" else "Recent", true, 2, 1),
            SettingRow("App Folders", "Browse Streaming, Live TV, Games & Tools folders (hold OK on any app to assign).", "${vm.config.appFolders.size} folders", vm.config.appFolders.isNotEmpty(), 201, 2),
            SettingRow("Mobile / Sideloaded Apps", "Include standard phone/sideloaded APKs alongside native Android TV apps.", if (vm.config.showMobileApps) "ON" else "OFF", vm.config.showMobileApps, 9, 0),
            SettingRow("System Apps", "Show built-in Android system utilities alongside your installed TV apps.", if (vm.config.showSystemApps) "ON" else "OFF", vm.config.showSystemApps, 10, 0),
            SettingRow("Auto-Clear RAM on Home", "Automatically trim idle background processes when launching Manticore Home.", if (vm.config.autoClearRamOnHome) "ON" else "OFF", vm.config.autoClearRamOnHome, 101, 0),
            SettingRow("Restore Hidden Apps", "Unhide all apps previously hidden from the Home screen (${vm.config.hiddenApps.size} hidden).", "${vm.config.hiddenApps.size} hidden", vm.config.hiddenApps.isNotEmpty(), 12, 2),
        )
        else -> listOf(
            SettingRow("Startup Options", "Auto-launch a favorite app, last used app, or HDMI input when your TV powers on.", vm.config.startupMode.label, vm.config.startupMode.ordinal > 0, 100, 2),
            SettingRow("Default Home Launcher", "Set Manticore as your permanent Android TV Home screen when pressing Home.", if (vm.isDefaultHome) "Active" else "Set ›", vm.isDefaultHome, 11, 2),
            SettingRow("Power & Devices", "Bluetooth audio, 4K HDR HDMI display, Ambient Clock & TV Sleep.", "Open ›", false, 100, 2),
            SettingRow("AirPlay & Google Cast", "Classic AirPlay Audio (:${AIRPLAY_AUDIO_PORT}), Web Cast & Chromecast status.", if (vm.config.airplayEnabled) "AirPlay ON" else "Cast Hub ›", vm.config.airplayEnabled, 16, 2),
            SettingRow("Phone Companion", "Scan QR on your phone to search cities, upload wallpapers, or edit backups (:${WEB_COMPANION_PORT}).", "QR Code ›", vm.config.webCompanionEnabled, 200, 2),
            SettingRow("Backup & Restore", "Export or restore your full Manticore configuration JSON backup.", "JSON ›", false, 102, 2),
            SettingRow(
                "App Updates",
                "Check GitHub ($GITHUB_REPO) for newer Manticore APK releases.",
                when (val us = vm.updaterState) {
                    is UpdaterState.Available -> "Update ${us.release.tag}"
                    is UpdaterState.Downloading -> "${((us.downloaded.toFloat() / us.total.coerceAtLeast(1L).toFloat()) * 100).roundToInt()}%"
                    is UpdaterState.UpToDate -> "v${vm.appVersion} ✓"
                    else -> "v${vm.appVersion}"
                },
                vm.hasUpdateAvailable(),
                13,
                2,
            ),
            SettingRow("Buy Me a Coffee", "Support open-source Manticore Launcher development via QR code.", "QR ›", false, 15, 2),
        )
    }

    fun activateRow(tIdx: Int, rIdx: Int) {
        when (tIdx to rIdx) {
            0 to 0 -> vm.openModal(ActiveModal.Theme)
            0 to 1 -> {
                val next = if (vm.config.layoutStyle == LayoutStyle.Zenith) LayoutStyle.Classic else LayoutStyle.Zenith
                vm.updateConfig { it.copy(layoutStyle = next) }
                vm.showToast("Switched to ${next.label}")
            }
            0 to 2 -> {
                val next = vm.config.screensaverStyle.next()
                vm.updateConfig { it.copy(screensaverStyle = next) }
                vm.showToast("Screensaver Style: ${next.label}")
            }
            0 to 3 -> vm.updateConfig {
                val next = when (it.ambientTimeoutSecs) {
                    0 -> 60
                    60 -> 180
                    180 -> 300
                    else -> 0
                }
                it.copy(ambientTimeoutSecs = next)
            }
            0 to 4 -> vm.updateConfig {
                val next = when (it.iconSize) {
                    IconSize.Compact -> IconSize.Standard
                    IconSize.Standard -> IconSize.Large
                    IconSize.Large -> IconSize.Compact
                }
                it.copy(iconSize = next)
            }
            0 to 5 -> vm.updateConfig { it.copy(showHeader = !it.showHeader) }
            0 to 6 -> vm.updateConfig { it.copy(showLabels = !it.showLabels) }
            0 to 7 -> vm.updateConfig { it.copy(autoNightDim = !it.autoNightDim) }
            0 to 8 -> {
                vm.updateConfig { it.copy(lightweightMode = !it.lightweightMode) }
                vm.reloadVisibleIcons()
                vm.invalidateWallpaper()
                vm.ensureWallpaper()
                vm.showToast(if (vm.config.lightweightMode) "Lightweight Mode ON (low CPU/VRAM)" else "Full 4K Quality Mode ON")
            }
            0 to 9 -> {
                vm.updateConfig { it.copy(allowVrr = !it.allowVrr) }
                vm.bridge.setVrrEnabled(vm.config.allowVrr)
                vm.showToast(if (vm.config.allowVrr) "VRR Adaptive Refresh Enabled" else "Fixed Max Refresh Rate Locked")
            }
            0 to 10 -> {
                vm.updateConfig { it.copy(autoBgFps = !it.autoBgFps) }
                vm.showToast(if (vm.config.autoBgFps) "Auto Background Frame Rate ON" else "Background Frame Rate: Max Panel Hz")
            }
            1 to 0 -> vm.updateConfig { it.copy(showWeather = !it.showWeather) }
            1 to 1 -> vm.openModal(ActiveModal.WeatherCity)
            1 to 2 -> vm.updateConfig { it.copy(clock24h = !it.clock24h) }
            1 to 3 -> vm.updateConfig { it.copy(showStatusPill = !it.showStatusPill) }
            1 to 4 -> vm.updateConfig { it.copy(showNowPlaying = !it.showNowPlaying) }
            1 to 5 -> vm.openModal(ActiveModal.Overlay)
            1 to 6 -> {
                vm.updateConfig { it.copy(weatherFxOverlay = !it.weatherFxOverlay) }
                vm.showToast(if (vm.config.weatherFxOverlay) "Realistic Weather FX Overlay ON" else "Realistic Weather FX Overlay OFF")
            }
            2 to 0 -> vm.updateConfig {
                it.copy(sortOrder = if (it.sortOrder == SortOrder.Alpha) SortOrder.Recent else SortOrder.Alpha)
            }
            2 to 1 -> { vm.activeFolderIdx = null; vm.openModal(ActiveModal.Folders) }
            2 to 2 -> vm.updateConfig { it.copy(showMobileApps = !it.showMobileApps) }
            2 to 3 -> vm.updateConfig { it.copy(showSystemApps = !it.showSystemApps) }
            2 to 4 -> vm.updateConfig { it.copy(autoClearRamOnHome = !it.autoClearRamOnHome) }
            2 to 5 -> vm.unhideAllApps()
            3 to 0 -> vm.openModal(ActiveModal.StartupOptions)
            3 to 1 -> if (!vm.bridge.openHomeSettings()) vm.showToast("Open Android Settings → Apps → Default Home")
            3 to 2 -> vm.openModal(ActiveModal.PowerMenu)
            3 to 3 -> {
                vm.bridge.refreshGoogleCastDiscovery()
                vm.refreshCastEnv()
                vm.openModal(ActiveModal.CastHub)
            }
            3 to 4 -> vm.openModal(ActiveModal.PhoneCompanion)
            3 to 5 -> vm.openModal(ActiveModal.Backup)
            3 to 6 -> {
                vm.openModal(ActiveModal.Updater)
                if (vm.updaterState is UpdaterState.Idle || vm.updaterState is UpdaterState.Error) {
                    vm.checkForUpdate(silent = false)
                }
            }
            3 to 7 -> vm.openModal(ActiveModal.Donate)
        }
    }

    fun activateQuick(qIdx: Int) {
        when (qIdx) {
            0 -> vm.bridge.openSystemSettings("network")
            1 -> vm.bridge.openSystemSettings("apps")
            2 -> vm.bridge.openSystemSettings("display")
            3 -> vm.bridge.openSystemSettings("main")
            else -> vm.clearRam()
        }
    }

    var quickCol by remember { mutableStateOf(0) }

    ModalDpadHandler(vm, Triple(tab, rows.size, vm.settingsZone)) { code ->
        val up = code == KeyEvent.KEYCODE_DPAD_UP
        val down = code == KeyEvent.KEYCODE_DPAD_DOWN
        val left = code == KeyEvent.KEYCODE_DPAD_LEFT
        val right = code == KeyEvent.KEYCODE_DPAD_RIGHT
        val ok = isSelectKey(code)
        when (vm.settingsZone) {
            SettingsZone.Ribbon -> when {
                left -> {
                    vm.settingsRibbonFocus = (vm.settingsRibbonFocus - 1).coerceAtLeast(0)
                    if (vm.settingsRibbonFocus < tabs.size) {
                        vm.settingsTab = vm.settingsRibbonFocus
                        vm.modalFocus = 0
                    }
                    true
                }
                right -> {
                    vm.settingsRibbonFocus = (vm.settingsRibbonFocus + 1).coerceAtMost(tabs.size)
                    if (vm.settingsRibbonFocus < tabs.size) {
                        vm.settingsTab = vm.settingsRibbonFocus
                        vm.modalFocus = 0
                    }
                    true
                }
                down -> { vm.settingsZone = SettingsZone.List; true }
                ok -> {
                    if (vm.settingsRibbonFocus == tabs.size) vm.closeModalStep()
                    else {
                        vm.settingsTab = vm.settingsRibbonFocus
                        vm.settingsZone = SettingsZone.List
                    }
                    true
                }
                else -> false
            }
            SettingsZone.List -> when {
                up -> {
                    if (vm.modalFocus == 0) {
                        vm.settingsZone = SettingsZone.Ribbon
                        vm.settingsRibbonFocus = vm.settingsTab
                    } else vm.modalFocus--
                    true
                }
                down -> {
                    if (vm.modalFocus + 1 < rows.size) vm.modalFocus++
                    true
                }
                left -> {
                    vm.settingsZone = SettingsZone.Ribbon
                    vm.settingsRibbonFocus = vm.settingsTab
                    true
                }
                right -> {
                    vm.settingsZone = SettingsZone.QuickBar
                    quickCol = 0
                    true
                }
                ok -> { activateRow(tab, vm.modalFocus); true }
                else -> false
            }
            SettingsZone.QuickBar -> if (quickCol < 4) {
                when {
                    left -> { if (quickCol == 0) vm.settingsZone = SettingsZone.List else quickCol--; true }
                    right -> { quickCol = (quickCol + 1).coerceAtMost(3); true }
                    down -> { quickCol = 4; true }
                    up -> { vm.settingsZone = SettingsZone.Ribbon; vm.settingsRibbonFocus = vm.settingsTab; true }
                    ok -> { activateQuick(quickCol); true }
                    else -> false
                }
            } else {
                when {
                    up -> { quickCol = 0; true }
                    left -> { vm.settingsZone = SettingsZone.List; true }
                    ok -> { activateQuick(4); true }
                    else -> false
                }
            }
        }
    }

    var popped by remember { mutableStateOf(!vm.config.modalPopIn || vm.config.lightweightMode) }
    LaunchedEffect(Unit) { popped = true }
    val popScale by animateFloatAsState(if (popped) 1f else 0.94f, tween(85), label = "settingsPop")

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(4, 6, 14, 182))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                vm.closeModalStep()
            },
        contentAlignment = Alignment.Center,
    ) {
        val stageW = min(maxWidth.value - 44f, 912f)
        val stageH = min(maxHeight.value - 62f, 472f)
        val ribbonH = 48f
        val bodyH = (stageH - ribbonH - 12f).coerceAtLeast(320f)

        Column(
            modifier = Modifier
                .size(width = stageW.dp, height = stageH.dp)
                .graphicsLayer { scaleX = popScale; scaleY = popScale }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            // 1. TOP FLOATING CINEMA RIBBON
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(ribbonH.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(fill)
                    .border(1.3.dp, Color(255, 255, 255, 48), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text("MANTICORE", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.width(5.dp))
                Text("/ Settings", fontSize = 12.sp, color = Color(154, 172, 200))
                Spacer(Modifier.width(16.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                    tabs.forEachIndexed { tIdx, (tLbl, tIc) ->
                        val isActive = tab == tIdx
                        val isFoc = vm.settingsZone == SettingsZone.Ribbon && vm.settingsRibbonFocus == tIdx
                        val bg = when {
                            isFoc -> accent.copy(alpha = 88f / 255f)
                            isActive -> accent.copy(alpha = 46f / 255f)
                            else -> Color(255, 255, 255, 10)
                        }
                        val brd = when {
                            isFoc -> accent
                            isActive -> accent.copy(alpha = 140f / 255f)
                            else -> Color(255, 255, 255, 18)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .height(31.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(bg)
                                .border(if (isFoc) 1.6.dp else 1.dp, brd, RoundedCornerShape(11.dp))
                                .clickable {
                                    vm.settingsTab = tIdx
                                    vm.settingsRibbonFocus = tIdx
                                    vm.settingsZone = SettingsZone.List
                                    vm.modalFocus = 0
                                }
                                .padding(horizontal = 10.dp),
                        ) {
                            Canvas(modifier = Modifier.size(16.dp)) {
                                inLogicalDp { cw, ch ->
                                    drawSettingIcon(Offset(cw * 0.5f, ch * 0.5f), tIc, if (isActive || isFoc) accent else Color(190, 204, 226))
                                }
                            }
                            Spacer(Modifier.width(5.dp))
                            Text(tLbl, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }
                }

                val closeFoc = vm.settingsZone == SettingsZone.Ribbon && vm.settingsRibbonFocus == tabs.size
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (closeFoc) accent else Color(255, 255, 255, 22))
                        .border(if (closeFoc) 2.dp else 1.dp, if (closeFoc) Color.White else accent, CircleShape)
                        .clickable { vm.closeModalStep() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("✕", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }

            Spacer(Modifier.height(12.dp))

            // 2. TWO-PANE BODY
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().height(bodyH.dp),
            ) {
                // LEFT: Settings List
                Column(
                    modifier = Modifier
                        .weight(0.575f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(18.dp))
                        .background(fill)
                        .border(1.2.dp, Color(255, 255, 255, 42), RoundedCornerShape(18.dp))
                        .padding(14.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    val activeRow = rows.getOrNull(vm.modalFocus)
                    if (activeRow != null) {
                        Text(activeRow.desc, fontSize = 11.5.sp, color = Color(188, 206, 232))
                        Spacer(Modifier.height(8.dp))
                    }
                    rows.forEachIndexed { idx, row ->
                        val focused = vm.settingsZone == SettingsZone.List && vm.modalFocus == idx
                        val req = remember(tab, idx) { BringIntoViewRequester() }
                        LaunchedEffect(focused) { if (focused) req.bringIntoView() }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .bringIntoViewRequester(req)
                                .padding(vertical = 2.5.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (focused) accent.copy(alpha = 46f / 255f) else Color(255, 255, 255, 10))
                                .border(if (focused) 1.6.dp else 1.dp, if (focused) accent else Color(255, 255, 255, 18), RoundedCornerShape(12.dp))
                                .clickable {
                                    vm.settingsZone = SettingsZone.List
                                    vm.modalFocus = idx
                                    activateRow(tab, idx)
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Box(
                                modifier = Modifier.size(24.dp).clip(CircleShape).background(Color(255, 255, 255, if (focused) 32 else 16)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    inLogicalDp { cw, ch -> drawSettingIcon(Offset(cw * 0.5f, ch * 0.5f), row.icon, settingIconColor(row.icon)) }
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(row.label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.weight(1f))
                            if (row.kind == 0) {
                                AstryxTogglePill(isOn = row.isOn, focused = focused, accent = accent)
                            } else {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (focused) accent.copy(alpha = 115f / 255f) else Color(255, 255, 255, 18))
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(row.valTxt, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                }
                            }
                        }
                    }
                }

                // RIGHT: Live Stage Preview + Quick TV Tools
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(0.425f).fillMaxHeight(),
                ) {
                    // Live Preview Card
                    val surfTint = vm.config.astryxTheme.surfaceTint
                    val cardBg = Color(
                        (surfTint.first - 4).coerceAtLeast(0),
                        (surfTint.second - 4).coerceAtLeast(0),
                        (surfTint.third - 2).coerceAtLeast(0),
                        240,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(cardBg)
                            .border(1.2.dp, Color(255, 255, 255, 38), RoundedCornerShape(16.dp))
                            .padding(14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val isScreensaverPrev = tab == 0 && (vm.modalFocus == 2 || vm.modalFocus == 3)
                        if (isScreensaverPrev) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                Text(
                                    "SCREENSAVER · ${vm.config.screensaverStyle.label.uppercase()}",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = accent,
                                    letterSpacing = 0.8.sp,
                                )
                                when (vm.config.screensaverStyle) {
                                    ScreensaverStyle.Astrolabe -> {
                                        Box(
                                            modifier = Modifier
                                                .size(92.dp)
                                                .clip(CircleShape)
                                                .background(Color(12, 18, 34, 210))
                                                .border(1.8.dp, accent, CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(vm.cachedTimeStr.take(5), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                                Text("DIAL · 60T", fontSize = 8.sp, color = accent)
                                            }
                                        }
                                    }
                                    ScreensaverStyle.FlipClock -> {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            val parts = vm.cachedTimeStr.split(":")
                                            val hTxt = parts.getOrNull(0)?.take(2) ?: "21"
                                            val mTxt = parts.getOrNull(1)?.take(2) ?: "42"
                                            for (p in listOf(hTxt, mTxt)) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(54.dp, 62.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(Color(20, 28, 46, 225))
                                                        .border(1.2.dp, Color(255, 255, 255, 70), RoundedCornerShape(10.dp)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(p, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                                    Box(modifier = Modifier.fillMaxWidth().height(1.5.dp).background(Color(0, 0, 0, 170)))
                                                }
                                            }
                                        }
                                    }
                                    ScreensaverStyle.Orrery -> {
                                        Box(
                                            modifier = Modifier
                                                .size(136.dp, 86.dp)
                                                .clip(RoundedCornerShape(44.dp))
                                                .border(1.2.dp, accent2.copy(alpha = 0.55f), RoundedCornerShape(44.dp)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(64.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(14, 20, 38, 220))
                                                    .border(1.5.dp, accent, CircleShape),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(vm.cachedTimeStr.take(5), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                            }
                                        }
                                    }
                                    ScreensaverStyle.TelemetryHud -> {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(74.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color(8, 13, 26, 215))
                                                .border(1.2.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                                                .padding(horizontal = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(vm.weather?.let { vm.fmtTemp(it.tempC) } ?: "12°C", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = accent)
                                            Text(vm.cachedTimeStr, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                            Text("HUD", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = accent2)
                                        }
                                    }
                                    ScreensaverStyle.GlassBento -> {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.width(164.dp)) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1.4f)
                                                        .height(38.dp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(Color(18, 26, 46, 215))
                                                        .border(1.dp, Color(255, 255, 255, 65), RoundedCornerShape(8.dp)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(vm.cachedTimeStr.take(5), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(38.dp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(Color(18, 26, 46, 215))
                                                        .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(8.dp)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(vm.weather?.let { vm.fmtTemp(it.tempC) } ?: "12°", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = accent)
                                                }
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(26.dp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(Color(14, 20, 38, 205))
                                                        .border(1.dp, Color(255, 255, 255, 40), RoundedCornerShape(8.dp)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text("CAL", fontSize = 9.sp, color = Color(200, 216, 240))
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1.2f)
                                                        .height(26.dp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(Color(14, 20, 38, 205))
                                                        .border(1.dp, accent2.copy(alpha = 0.45f), RoundedCornerShape(8.dp)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text("DAY ARC", fontSize = 9.sp, color = accent2)
                                                }
                                            }
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ScreensaverStyle.entries.forEach { st ->
                                        val active = st == vm.config.screensaverStyle
                                        Box(
                                            modifier = Modifier
                                                .size(if (active) 16.dp else 6.dp, 6.dp)
                                                .clip(RoundedCornerShape(3.dp))
                                                .background(if (active) accent else Color(255, 255, 255, 55)),
                                        )
                                    }
                                }
                            }
                        } else {
                            Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text("${vm.cachedTimeStr} · ${vm.cachedDateShort}", fontSize = 10.5.sp, color = Color.White)
                                    Text("${vm.visibleApps.size} apps", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = accent)
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                                    Text(vm.config.astryxTheme.label, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                    Text("${vm.config.layoutStyle.label}  ·  ${vm.config.focusAnim.label}", fontSize = 11.5.sp, color = accent)
                                    Spacer(Modifier.height(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        repeat(5) { k ->
                                            Box(
                                                modifier = Modifier
                                                    .size(22.dp)
                                                    .clip(CircleShape)
                                                    .background(if (k == 2) accent.copy(alpha = 0.55f) else Color(255, 255, 255, 26))
                                                    .border(if (k == 2) 1.5.dp else 1.dp, if (k == 2) accent else Color(255, 255, 255, 45), CircleShape),
                                            )
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text("Scene: ${vm.config.weatherScene.label}", fontSize = 10.5.sp, color = Color(188, 204, 228))
                                    Text(if (vm.status.isConnected) vm.status.networkType else "Offline", fontSize = 10.5.sp, color = accent2)
                                }
                            }
                        }
                    }

                    // Bottom-right Quick System Tools & Boost RAM
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(fill)
                            .border(1.2.dp, Color(255, 255, 255, 38), RoundedCornerShape(16.dp))
                            .padding(12.dp),
                    ) {
                        val quickBtns = listOf("Network" to 200, "Apps" to 201, "Display" to 202, "Android" to 100)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            quickBtns.forEachIndexed { qIdx, (lbl, ic) ->
                                val qFoc = vm.settingsZone == SettingsZone.QuickBar && quickCol == qIdx
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (qFoc) accent.copy(alpha = 72f / 255f) else Color(255, 255, 255, 14))
                                        .border(if (qFoc) 1.6.dp else 1.dp, if (qFoc) accent else Color(255, 255, 255, 24), RoundedCornerShape(10.dp))
                                        .clickable {
                                            vm.settingsZone = SettingsZone.QuickBar
                                            quickCol = qIdx
                                            activateQuick(qIdx)
                                        }
                                        .padding(vertical = 6.dp),
                                ) {
                                    Canvas(modifier = Modifier.size(16.dp)) {
                                        inLogicalDp { cw, ch -> drawSettingIcon(Offset(cw * 0.5f, ch * 0.5f), ic, settingIconColor(ic)) }
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(lbl, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                }
                            }
                        }
                        val ramFoc = vm.settingsZone == SettingsZone.QuickBar && quickCol == 4
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (ramFoc) accent.copy(alpha = 88f / 255f) else Color(255, 255, 255, 16))
                                .border(if (ramFoc) 1.6.dp else 1.dp, if (ramFoc) accent else accent.copy(alpha = 110f / 255f), RoundedCornerShape(10.dp))
                                .clickable {
                                    vm.settingsZone = SettingsZone.QuickBar
                                    quickCol = 4
                                    vm.clearRam()
                                }
                                .padding(horizontal = 12.dp),
                        ) {
                            Canvas(modifier = Modifier.size(18.dp)) {
                                inLogicalDp { cw, ch -> drawSettingIcon(Offset(cw * 0.5f, ch * 0.5f), 101, Color.White) }
                            }
                            Spacer(Modifier.width(8.dp))
                            Text("Boost RAM  ·  ${vm.status.ramFreeMb} / ${vm.status.ramTotalMb} MB free", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun OverlayModal(vm: LauncherViewModel) {
    val accent = vm.config.accent()
    fun toggleRow(idx: Int) {
        vm.updateConfig { cfg ->
            when (idx) {
                0 -> cfg.copy(showFpsMeter = !cfg.showFpsMeter)
                1 -> cfg.copy(overlayShowFps = !cfg.overlayShowFps)
                2 -> cfg.copy(overlayShowHz = !cfg.overlayShowHz)
                3 -> cfg.copy(overlayShowCpu = !cfg.overlayShowCpu)
                4 -> cfg.copy(overlayShowGpu = !cfg.overlayShowGpu)
                5 -> cfg.copy(overlayShowNet = !cfg.overlayShowNet)
                else -> cfg.copy(overlayShowRam = !cfg.overlayShowRam)
            }
        }
        vm.syncOverlayService()
        if (idx == 0) {
            vm.showToast(if (vm.config.showFpsMeter) "HUD Overlay ON" else "HUD Overlay OFF")
        }
    }

    ModalDpadHandler(vm) { code ->
        when {
            code == KeyEvent.KEYCODE_DPAD_DOWN -> { vm.modalFocus = (vm.modalFocus + 1).coerceAtMost(6); true }
            code == KeyEvent.KEYCODE_DPAD_UP -> {
                if (vm.modalFocus == 0) vm.modalCloseFocused = true else vm.modalFocus--
                true
            }
            code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT || isSelectKey(code) -> {
                toggleRow(vm.modalFocus); true
            }
            else -> false
        }
    }

    ModalShell(vm, "HUD Overlay  ·  Up/Down move · OK toggle · BACK Settings", 660.dp, 440.dp) {
        val parts = buildList {
            if (vm.config.overlayShowFps) add("${vm.fpsCurrent.roundToInt()} FPS")
            if (vm.config.overlayShowHz) add("${vm.displayHz.roundToInt()}Hz")
            if (vm.config.overlayShowCpu) add("CPU 34%")
            if (vm.config.overlayShowGpu) add("GPU 18%")
            if (vm.config.overlayShowNet) add("↓ 8.4 MB/s")
            if (vm.config.overlayShowRam) add("RAM ${vm.status.ramFreeMb} MB")
        }
        val previewTxt = when {
            !vm.config.showFpsMeter -> "Overlay Disabled"
            parts.isEmpty() -> "All measurements hidden"
            else -> parts.joinToString("  ·  ")
        }
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(12, 16, 28, 224))
                    .border(1.2.dp, accent, RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 7.dp),
            ) {
                Text(previewTxt, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
        Spacer(Modifier.height(10.dp))

        val rows = listOf(
            "Enable System HUD Overlay" to vm.config.showFpsMeter,
            "Show FPS Counter" to vm.config.overlayShowFps,
            "Show Refresh Rate (Hz)" to vm.config.overlayShowHz,
            "Show CPU Load (%)" to vm.config.overlayShowCpu,
            "Show GPU Load (%)" to vm.config.overlayShowGpu,
            "Show Network Throughput" to vm.config.overlayShowNet,
            "Show Free RAM (MB)" to vm.config.overlayShowRam,
        )
        rows.forEachIndexed { idx, (label, isOn) ->
            val focused = !vm.modalCloseFocused && vm.modalFocus == idx
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .scrollFocusedIntoView(focused, "overlay_$idx")
                    .padding(vertical = 3.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (focused) accent.copy(alpha = 46f / 255f) else Color(255, 255, 255, 10))
                    .border(if (focused) 1.8.dp else 1.dp, if (focused) accent else Color(255, 255, 255, 20), RoundedCornerShape(10.dp))
                    .clickable { vm.modalFocus = idx; toggleRow(idx) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(label, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.weight(1f))
                AstryxTogglePill(isOn, focused, accent)
            }
        }
    }
}

@Composable
fun UpdaterModal(vm: LauncherViewModel) {
    val accent = vm.config.accent()
    fun triggerBtn(btnIdx: Int) {
        when (val st = vm.updaterState) {
            is UpdaterState.Available -> if (btnIdx == 0) vm.downloadUpdate(st.release) else vm.checkForUpdate(false)
            is UpdaterState.ReadyToInstall -> if (btnIdx == 0) vm.triggerInstallApk(st.release, st.apkPath) else vm.checkForUpdate(false)
            is UpdaterState.NeedPermission -> if (btnIdx == 0) vm.triggerInstallApk(st.release, st.apkPath) else vm.checkForUpdate(false)
            else -> if (btnIdx == 0) vm.checkForUpdate(false) else vm.closeModalStep()
        }
    }

    ModalDpadHandler(vm) { code ->
        when {
            code == KeyEvent.KEYCODE_DPAD_LEFT -> { vm.modalFocus = 0; true }
            code == KeyEvent.KEYCODE_DPAD_RIGHT -> { vm.modalFocus = 1; true }
            code == KeyEvent.KEYCODE_DPAD_UP -> { vm.modalCloseFocused = true; true }
            isSelectKey(code) -> { triggerBtn(vm.modalFocus); true }
            else -> false
        }
    }

    ModalShell(vm, "Internal Updater  ·  GitHub Releases", 680.dp, 405.dp) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(255, 255, 255, 12))
                .border(1.dp, Color(255, 255, 255, 24), RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Box(modifier = Modifier.size(30.dp).clip(CircleShape).background(accent.copy(alpha = 46f / 255f)), contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    inLogicalDp { cw, ch -> drawSettingIcon(Offset(cw * 0.5f, ch * 0.5f), 13, accent) }
                }
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text("Manticore Compose Launcher", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("Installed v${vm.appVersion}  ·  github.com/$GITHUB_REPO", fontSize = 11.5.sp, color = Color(175, 192, 218))
            }
        }
        Spacer(Modifier.height(10.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(10, 14, 24, 155))
                .border(1.dp, Color(255, 255, 255, 22), RoundedCornerShape(14.dp))
                .padding(horizontal = 16.dp, vertical = 16.dp),
        ) {
            when (val st = vm.updaterState) {
                UpdaterState.Idle, UpdaterState.Checking -> {
                    Text("Checking GitHub Releases...", fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
                is UpdaterState.UpToDate -> {
                    Text("✓ You are up to date (v${vm.appVersion})", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color(52, 211, 153))
                    if (!st.latest.isNullOrEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("Latest release on GitHub: v${st.latest}", fontSize = 12.sp, color = Color(185, 202, 226))
                    }
                }
                is UpdaterState.Available -> {
                    Text("Update Available: ${st.release.tag} — ${st.release.title}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color(52, 211, 153))
                    if (st.release.apkSize > 0) {
                        Text("Package: ${st.release.apkName} (${OtaUpdater.formatMb(st.release.apkSize)})", fontSize = 12.sp, color = accent)
                    }
                    if (st.release.notes.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(st.release.notes, fontSize = 12.sp, color = Color(200, 214, 236))
                    }
                }
                is UpdaterState.Downloading -> {
                    val frac = if (st.total > 0) (st.downloaded.toFloat() / st.total.toFloat()).coerceIn(0f, 1f) else 0f
                    Text("Downloading ${st.release.tag}... ${(frac * 100f).roundToInt()}%", fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Spacer(Modifier.height(8.dp))
                    Box(modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Color(255, 255, 255, 26))) {
                        Box(modifier = Modifier.fillMaxWidth(frac).height(8.dp).background(accent))
                    }
                }
                is UpdaterState.ReadyToInstall -> {
                    Text("Ready to install ${st.release.tag}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color(52, 211, 153))
                }
                is UpdaterState.NeedPermission -> {
                    Text("Enable 'Install unknown apps' for Manticore, then press Install.", fontSize = 14.sp, color = Color(251, 191, 36))
                }
                is UpdaterState.Error -> {
                    Text("Update error: ${st.message}", fontSize = 13.5.sp, color = Color(248, 113, 113))
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val primaryLbl = when (vm.updaterState) {
                is UpdaterState.Available -> "Download & Install"
                is UpdaterState.ReadyToInstall, is UpdaterState.NeedPermission -> "Install Now"
                else -> "↻ Check Now"
            }
            val secLbl = if (
                vm.updaterState is UpdaterState.Available ||
                vm.updaterState is UpdaterState.ReadyToInstall ||
                vm.updaterState is UpdaterState.NeedPermission
            ) "↻ Re-check" else "Close"
            ModalActionButton(primaryLbl, true, vm.modalFocus == 0, accent) { vm.modalFocus = 0; triggerBtn(0) }
            ModalActionButton(secLbl, false, vm.modalFocus == 1, accent) { vm.modalFocus = 1; triggerBtn(1) }
        }
    }
}

@Composable
fun WeatherCityModal(vm: LauncherViewModel) {
    val accent = vm.config.accent()
    val presets = WEATHER_CITY_PRESETS

    ModalDpadHandler(vm) { code ->
        when {
            code == KeyEvent.KEYCODE_DPAD_DOWN -> { vm.modalFocus = (vm.modalFocus + 1).coerceAtMost(presets.size - 1); true }
            code == KeyEvent.KEYCODE_DPAD_UP -> {
                if (vm.modalFocus == 0) vm.modalCloseFocused = true else vm.modalFocus--
                true
            }
            isSelectKey(code) -> {
                val (name, lat, lon) = presets[vm.modalFocus]
                vm.setCityCoordinates(name, lat, lon)
                vm.closeModalStep()
                true
            }
            else -> false
        }
    }

    ModalShell(vm, "Weather Location  ·  OK select · Or search custom city", 560.dp, 430.dp) {
        Text("Current: ${vm.config.weatherCity}", fontSize = 11.5.sp, color = Color(178, 196, 222))
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = vm.weatherCityInput,
                onValueChange = { vm.weatherCityInput = it },
                singleLine = true,
                placeholder = { Text("Search any city...", color = Color(148, 163, 184)) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    unfocusedBorderColor = Color(255, 255, 255, 38),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                ),
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { vm.textFieldFocused = it.isFocused },
            )
            ModalActionButton("Search", false, false, accent) {
                vm.geocodeAndSetCity(vm.weatherCityInput)
                vm.closeModalStep()
            }
        }
        Spacer(Modifier.height(10.dp))
        presets.forEachIndexed { idx, (city, lat, lon) ->
            val focused = !vm.modalCloseFocused && vm.modalFocus == idx
            val active = vm.config.weatherCity == city
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .scrollFocusedIntoView(focused, "city_$idx")
                    .padding(vertical = 2.5.dp)
                    .height(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (focused) accent.copy(alpha = 65f / 255f) else Color(255, 255, 255, 11))
                    .border(if (focused) 2.dp else 1.dp, if (focused) accent else Color(255, 255, 255, 20), RoundedCornerShape(10.dp))
                    .clickable {
                        vm.setCityCoordinates(city, lat, lon)
                        vm.closeModalStep()
                    }
                    .padding(horizontal = 16.dp),
            ) {
                Text(city, fontSize = 14.sp, color = Color.White, modifier = Modifier.weight(1f))
                if (active) Text("✓ Active", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(52, 211, 153))
            }
        }
    }
}

@Composable
fun BackupModal(vm: LauncherViewModel) {
    val accent = vm.config.accent()
    fun doAction(a: Int) {
        if (a == 0) {
            vm.exportBackupAsync { res ->
                if (res.startsWith("ERR:")) vm.showToast("Backup error: $res")
                else vm.showToast("✓ Exported astryx_launcher_backup.json")
            }
        } else {
            vm.importBackupAsync { ok ->
                if (ok) {
                    vm.showToast("✓ Restored launcher backup!")
                    vm.closeModalStep()
                } else {
                    vm.showToast("No valid backup file found")
                }
            }
        }
    }

    ModalDpadHandler(vm) { code ->
        when {
            code == KeyEvent.KEYCODE_DPAD_LEFT -> { vm.modalFocus = 0; true }
            code == KeyEvent.KEYCODE_DPAD_RIGHT -> { vm.modalFocus = 1; true }
            code == KeyEvent.KEYCODE_DPAD_UP -> { vm.modalCloseFocused = true; true }
            isSelectKey(code) -> { doAction(vm.modalFocus); true }
            else -> false
        }
    }

    ModalShell(vm, "Backup & Restore  ·  Launcher Configuration JSON", 560.dp, 250.dp) {
        Text(
            "Save or restore all pinned favorites, custom app names, folders, themes, weather city, and HUD overlay settings.",
            fontSize = 13.sp,
            color = Color(200, 214, 236),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Tip: You can also download/upload JSON backups from your phone via Phone Companion.",
            fontSize = 11.5.sp,
            color = Color(165, 184, 212),
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModalActionButton("Export Backup", true, vm.modalFocus == 0, accent) { vm.modalFocus = 0; doAction(0) }
            ModalActionButton("Restore Backup", false, vm.modalFocus == 1, accent) { vm.modalFocus = 1; doAction(1) }
        }
    }
}

@Composable
fun DonateModal(vm: LauncherViewModel) {
    val accent = vm.config.accent()
    val coffeeGold = Color(255, 221, 0)
    val qrMatrix = remember { QrCodeGenerator.encode(DONATE_URL) }

    ModalDpadHandler(vm) { code ->
        when {
            code == KeyEvent.KEYCODE_DPAD_LEFT -> { vm.modalFocus = 0; true }
            code == KeyEvent.KEYCODE_DPAD_RIGHT -> { vm.modalFocus = 1; true }
            code == KeyEvent.KEYCODE_DPAD_UP -> { vm.modalCloseFocused = true; true }
            isSelectKey(code) -> {
                if (vm.modalFocus == 0) vm.bridge.openUrl(DONATE_URL) else vm.closeModalStep()
                true
            }
            else -> false
        }
    }

    ModalShell(vm, "Buy Me a Coffee  ·  Support Manticore", 640.dp, 365.dp) {
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White)
                    .border(2.dp, coffeeGold, RoundedCornerShape(16.dp))
                    .padding(12.dp),
            ) {
                QrCodeView(qrMatrix, sizeDp = 186.dp)
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(30.dp).clip(CircleShape).background(Color(255, 221, 0, 42)), contentAlignment = Alignment.Center) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            inLogicalDp { cw, ch -> drawSettingIcon(Offset(cw * 0.5f, ch * 0.5f), 15, coffeeGold) }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("Support Development", fontSize = 17.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Enjoying Manticore Launcher? Scan the QR code with your phone camera to support updates and new features via Buy Me a Coffee.",
                    fontSize = 12.5.sp,
                    color = Color(200, 214, 236),
                )
                Spacer(Modifier.height(10.dp))
                Text(DONATE_URL, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = coffeeGold)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ModalActionButton("Open Link", true, vm.modalFocus == 0, accent) { vm.bridge.openUrl(DONATE_URL) }
                    ModalActionButton("Close", false, vm.modalFocus == 1, accent) { vm.closeModalStep() }
                }
            }
        }
    }
}
