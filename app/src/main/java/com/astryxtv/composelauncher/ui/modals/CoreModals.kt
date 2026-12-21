package com.astryxtv.composelauncher.ui.modals

import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.astryxtv.composelauncher.model.ACCENT_PRESETS
import com.astryxtv.composelauncher.model.ActiveModal
import com.astryxtv.composelauncher.model.AppFolder
import com.astryxtv.composelauncher.model.AstryxThemeId
import com.astryxtv.composelauncher.model.FocusAnimStyle
import com.astryxtv.composelauncher.model.LayoutStyle
import com.astryxtv.composelauncher.model.SettingsViewMode
import com.astryxtv.composelauncher.model.StartupMode
import com.astryxtv.composelauncher.model.WeatherScene
import com.astryxtv.composelauncher.render.WeatherFxOverlay
import com.astryxtv.composelauncher.render.WeatherFxParams
import com.astryxtv.composelauncher.render.drawVectorWeatherIcon
import com.astryxtv.composelauncher.state.LauncherViewModel
import com.astryxtv.composelauncher.ui.drawActionIcon
import com.astryxtv.composelauncher.ui.drawFocusEffects
import com.astryxtv.composelauncher.ui.drawRestingFocusOverlay
import com.astryxtv.composelauncher.ui.drawSettingIcon
import com.astryxtv.composelauncher.ui.drawThemeIcon
import com.astryxtv.composelauncher.ui.inLogicalDp
import com.astryxtv.composelauncher.ui.settingIconColor
import com.astryxtv.composelauncher.ui.themeIconColor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun WelcomeModal(vm: LauncherViewModel) {
    val accent = vm.config.accent()
    val accentName = ACCENT_PRESETS[vm.config.accentIdx % ACCENT_PRESETS.size].name

    fun applyCard(idx: Int) {
        when (idx) {
            0 -> vm.updateConfig {
                it.copy(layoutStyle = if (it.layoutStyle == LayoutStyle.Zenith) LayoutStyle.Classic else LayoutStyle.Zenith)
            }
            1 -> {
                val all = WeatherScene.entries
                val next = (all.indexOf(vm.config.weatherScene) + 1) % all.size
                vm.setScene(all[next])
            }
            2 -> {
                val all = FocusAnimStyle.entries
                val next = (all.indexOf(vm.config.focusAnim) + 1) % all.size
                vm.updateConfig { it.copy(focusAnim = all[next]) }
            }
            3 -> vm.updateConfig { it.copy(accentIdx = (it.accentIdx + 1) % ACCENT_PRESETS.size) }
            else -> {
                vm.updateConfig { it.copy(onboardingDone = true) }
                vm.closeModalStep()
                vm.showToast("Welcome to Manticore Compose Launcher!")
            }
        }
    }

    ModalDpadHandler(vm) { code ->
        when {
            code == KeyEvent.KEYCODE_DPAD_RIGHT && (vm.modalFocus == 0 || vm.modalFocus == 2) -> {
                vm.modalFocus += 1; true
            }
            code == KeyEvent.KEYCODE_DPAD_LEFT && (vm.modalFocus == 1 || vm.modalFocus == 3) -> {
                vm.modalFocus -= 1; true
            }
            code == KeyEvent.KEYCODE_DPAD_DOWN -> {
                vm.modalFocus = when (vm.modalFocus) {
                    0 -> 2
                    1 -> 3
                    else -> 4
                }
                true
            }
            code == KeyEvent.KEYCODE_DPAD_UP -> {
                when (vm.modalFocus) {
                    0, 1 -> vm.modalCloseFocused = true
                    2 -> vm.modalFocus = 0
                    3 -> vm.modalFocus = 1
                    else -> vm.modalFocus = 2
                }
                true
            }
            isSelectKey(code) -> {
                applyCard(vm.modalFocus); true
            }
            else -> false
        }
    }

    ModalShell(vm, "Welcome to Manticore Launcher", 820.dp, 475.dp) {
        // Hero Emblem & Tagline
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(modifier = Modifier.size(46.dp)) {
                inLogicalDp { w, h ->
                    val c = Offset(w * 0.5f, h * 0.5f)
                    drawCircle(accent.copy(alpha = 45f / 255f), 22f, c)
                    drawCircle(accent, 22f, c, style = Stroke(1.8f))
                    val path = Path()
                    for (k in 0 until 8) {
                        val r = if (k % 2 == 0) 14f else 4.2f
                        val a = -(PI / 2.0).toFloat() + k * (PI / 4.0).toFloat()
                        val pt = c + Offset(cos(a) * r, sin(a) * r)
                        if (k == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                    }
                    path.close()
                    drawPath(path, Color.White, style = Fill)
                }
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    "Pure Kotlin & Jetpack Compose  ·  4K 60fps OpenGL ES",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                )
                Text(
                    "Your launcher is pre-configured with Zenith Horizon, Cinema Ribbon Settings, and Live 1km UK Satellite. Customize below or press OK to start.",
                    fontSize = 12.5.sp,
                    color = Color(215, 226, 244),
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        data class WCard(val title: String, val desc: String, val valTxt: String, val iconIdx: Int)
        val cards = listOf(
            WCard("Home Layout", "Switch Zenith dock or Classic grid", vm.config.layoutStyle.label, 0),
            WCard("Live Wallpaper", "1km UK Satellite, Space Earth, or Live Sky", vm.config.weatherScene.label, 1),
            WCard("60fps Animation", "Kinetic Ripple, Magnetic Wave, Glow, Halo", vm.config.focusAnim.label, 3),
            WCard("Accent Color", "Glow & highlight theme tint", accentName, 2),
        )

        for (rowI in 0..1) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                for (cI in 0..1) {
                    val idx = rowI * 2 + cI
                    val card = cards[idx]
                    val focused = vm.modalFocus == idx
                    val cardShape = RoundedCornerShape(14.dp)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .height(72.dp)
                            .clip(cardShape)
                            .background(if (focused) accent.copy(alpha = 52f / 255f) else Color(255, 255, 255, 12))
                            .border(if (focused) 2.dp else 1.dp, if (focused) accent else Color(255, 255, 255, 22), cardShape)
                            .clickable {
                                vm.modalFocus = idx
                                applyCard(idx)
                            }
                            .padding(horizontal = 12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(if (focused) accent.copy(alpha = 88f / 255f) else Color(255, 255, 255, 18)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                inLogicalDp { w, h ->
                                    drawThemeIcon(Offset(w * 0.5f, h * 0.5f), card.iconIdx, Color.White, accent)
                                }
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(card.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            Text(card.desc, fontSize = 11.sp, color = Color(185, 200, 224), maxLines = 1)
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (focused) accent.copy(alpha = 125f / 255f) else Color(52, 211, 153, 42))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(card.valTxt, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // Live 60fps Animation Preview Stage
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(10, 14, 24, 150))
                .border(1.dp, Color(255, 255, 255, 24), RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("LIVE ANIMATION PREVIEW", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = accent)
                Text(vm.config.focusAnim.label, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("OK Open · Hold OK Options · Down Clear RAM", fontSize = 10.5.sp, color = Color(175, 192, 218))
            }
            Canvas(modifier = Modifier.size(width = 220.dp, height = 54.dp)) {
                inLogicalDp { w, h ->
                    val t = vm.timeSec
                    val cycleDur = 1.15f
                    val cycleIdx = floor(t / cycleDur).toInt()
                    val activeOrb = ((cycleIdx % 3) + 3) % 3
                    val prevOrb = (activeOrb + 2) % 3
                    val localT = (t - cycleIdx * cycleDur).coerceIn(0f, cycleDur)
                    val slideU = (localT / 0.12f).coerceIn(0f, 1f)
                    val ease = slideU * slideU * (3f - 2f * slideU)
                    val spacing = 64f
                    val animX = (prevOrb + (activeOrb - prevOrb) * ease) * spacing
                    val baseX = w * 0.5f - spacing
                    val baseY = h * 0.5f
                    drawRoundRect(
                        accent.copy(alpha = 38f / 255f),
                        topLeft = Offset(baseX + animX - 24f, baseY - 23f),
                        size = androidx.compose.ui.geometry.Size(48f, 46f),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(14f, 14f),
                    )
                    for (k in 0..2) {
                        val isAct = k == activeOrb
                        val cx = baseX + k * spacing
                        val r = if (isAct) 18f else 15f
                        val col = when (k) {
                            0 -> Color(124, 58, 237)
                            1 -> Color(6, 182, 212)
                            else -> Color(59, 130, 246)
                        }
                        drawCircle(col, radius = r, center = Offset(cx, baseY))
                        if (isAct) {
                            drawCircle(accent, radius = r, center = Offset(cx, baseY), style = Stroke(2f))
                            drawFocusEffects(Offset(cx, baseY), r, true, vm.config.focusAnim, vm.config.lightweightMode, accent, localT, t)
                            drawRestingFocusOverlay(Offset(cx, baseY), r, true, 1f, vm.config.focusAnim, vm.config.lightweightMode, accent, t)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            ModalActionButton(
                label = "Start Manticore Launcher ›",
                selected = true,
                focused = vm.modalFocus >= 4,
                accent = accent,
                onClick = { applyCard(4) },
            )
        }
    }
}

@Composable
fun WeatherModal(vm: LauncherViewModel) {
    val accent = vm.config.accent()
    ModalDpadHandler(vm) { code ->
        when {
            code == KeyEvent.KEYCODE_DPAD_LEFT -> { vm.modalFocus = 0; true }
            code == KeyEvent.KEYCODE_DPAD_RIGHT -> { vm.modalFocus = 1; true }
            code == KeyEvent.KEYCODE_DPAD_UP -> { vm.modalCloseFocused = true; true }
            isSelectKey(code) -> {
                if (vm.modalFocus == 0) vm.useFahrenheit = !vm.useFahrenheit else vm.refreshWeather()
                true
            }
            else -> false
        }
    }

    val cityTitle = vm.config.weatherCity.substringBefore(" · ")
    ModalShell(vm, "$cityTitle Weather Forecast", 780.dp, 460.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModalActionButton(
                label = if (vm.useFahrenheit) "Switch to °C" else "Switch to °F",
                selected = false,
                focused = vm.modalFocus == 0,
                accent = accent,
                onClick = { vm.useFahrenheit = !vm.useFahrenheit },
            )
            ModalActionButton(
                label = "↻ Refresh",
                selected = false,
                focused = vm.modalFocus == 1,
                accent = accent,
                onClick = { vm.refreshWeather() },
            )
        }
        Spacer(Modifier.height(10.dp))

        val w = vm.weather
        if (w == null) {
            Text("Fetching live forecast from Open-Meteo...", fontSize = 14.sp, color = Color(200, 214, 236))
        } else {
            val motionFx = vm.config.liveSkyMotion && !vm.config.lightweightMode
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(82.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(12, 20, 38, 178))
                    .border(1.dp, Color(255, 255, 255, 44), RoundedCornerShape(14.dp)),
            ) {
                WeatherFxOverlay(
                    scene = w.scene,
                    windKmh = w.windKmh.toFloat(),
                    humidity = w.humidity.toFloat(),
                    motion = motionFx,
                    lightweight = true,
                    overlayOnly = false,
                    timeProvider = if (motionFx) ({ vm.timeSec }) else ({ 0f }),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Canvas(modifier = Modifier.size(56.dp)) {
                        inLogicalDp { cw, ch ->
                            val animT = if (motionFx) vm.ambientFxTimeSec else 0f
                            drawVectorWeatherIcon(Offset(cw * 0.5f, ch * 0.5f), w.condition, 2.1f, animT)
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(vm.fmtTemp(w.tempC), fontSize = 38.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "${w.condition}  •  Feels like ${vm.fmtTemp(w.feelsLikeC)}",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Text(
                            "Humidity ${w.humidity}%  •  Wind ${w.windKmh} km/h  •  Rain ${w.precipProb}%  •  Sunrise ${w.sunrise}  •  Sunset ${w.sunset}",
                            fontSize = 12.5.sp,
                            color = Color(200, 214, 236),
                        )
                    }
                    Canvas(modifier = Modifier.size(46.dp)) {
                        inLogicalDp { cw, ch ->
                            val cc = Offset(cw * 0.5f, ch * 0.5f)
                            drawCircle(Color(8, 14, 28, 125), 18f, cc)
                            drawCircle(Color(185, 215, 255, 85), 18f, cc, style = Stroke(1.1f))
                            val ang = 0.65f + if (motionFx) sin(vm.timeSec * 0.9f) * 0.14f else 0f
                            val tip = cc + Offset(cos(ang) * 11.5f, sin(ang) * 11.5f)
                            val tail = cc - Offset(cos(ang) * 8.5f, sin(ang) * 8.5f)
                            val perp = Offset(-sin(ang), cos(ang))
                            val path = Path().apply {
                                moveTo(tip.x, tip.y)
                                lineTo(cc.x + perp.x * 3.2f, cc.y + perp.y * 3.2f)
                                lineTo(tail.x, tail.y)
                                lineTo(cc.x - perp.x * 3.2f, cc.y - perp.y * 3.2f)
                                close()
                            }
                            drawPath(path, accent, style = Fill)
                            drawCircle(Color.White, 2.2f, cc)
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text("NEXT 8 HOURS", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = accent)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                w.hourly.take(8).forEach { h ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(255, 255, 255, 14))
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                    ) {
                        Text(h.hour, fontSize = 11.5.sp, color = Color(200, 214, 235))
                        Text(vm.fmtTemp(h.tempC), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text("${h.precipProb}%", fontSize = 11.sp, color = accent)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Text("5-DAY FORECAST", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = accent)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                w.daily.take(5).forEach { d ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(255, 255, 255, 16))
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                    ) {
                        Text(d.day, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Canvas(modifier = Modifier.size(26.dp)) {
                            inLogicalDp { cw, ch ->
                                val animT = if (motionFx) vm.ambientFxTimeSec else 0f
                                drawVectorWeatherIcon(Offset(cw * 0.5f, ch * 0.5f), d.condition, 1.05f, animT)
                            }
                        }
                        Text(d.condition, fontSize = 11.sp, color = Color(195, 210, 232), maxLines = 1)
                        Text("${vm.fmtTemp(d.highC)} / ${vm.fmtTemp(d.lowC)}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text("Rain ${d.precipProb}%", fontSize = 11.sp, color = accent)
                    }
                }
            }
        }
    }
}

@Composable
fun ThemeModal(vm: LauncherViewModel) {
    val isGrid = vm.config.settingsView == SettingsViewMode.Grid
    val accent = vm.config.accent()
    val count = 9
    val cols = 3

    fun applyStep(row: Int, dir: Int) {
        when (row) {
            0 -> {
                val all = AstryxThemeId.entries
                val idx = all.indexOf(vm.config.astryxTheme)
                val next = if (dir >= 0) (idx + 1) % all.size else (idx + all.size - 1) % all.size
                vm.updateConfig { it.copy(astryxTheme = all[next]) }
            }
            1 -> {
                val all = WeatherScene.entries
                val idx = all.indexOf(vm.config.weatherScene)
                val next = if (dir >= 0) (idx + 1) % all.size else (idx + all.size - 1) % all.size
                vm.setScene(all[next])
            }
            2 -> vm.updateConfig {
                val len = ACCENT_PRESETS.size
                val next = if (dir >= 0) (it.accentIdx + 1) % len else (it.accentIdx + len - 1) % len
                it.copy(accentIdx = next)
            }
            3 -> {
                val all = FocusAnimStyle.entries
                val idx = all.indexOf(vm.config.focusAnim)
                val next = if (dir >= 0) (idx + 1) % all.size else (idx + all.size - 1) % all.size
                vm.updateConfig { it.copy(focusAnim = all[next]) }
            }
            4 -> vm.updateConfig { it.copy(modalPopIn = !it.modalPopIn) }
            5 -> vm.updateConfig { it.copy(menuTransparency = !it.menuTransparency) }
            6 -> vm.updateConfig {
                val cur = (it.menuOpacity * 100f).roundToInt()
                val next = if (dir >= 0) {
                    when {
                        cur < 55 -> 0.60f
                        cur < 70 -> 0.72f
                        cur < 82 -> 0.85f
                        cur < 92 -> 0.95f
                        else -> 0.45f
                    }
                } else {
                    (it.menuOpacity - 0.08f).coerceIn(0.35f, 0.96f)
                }
                it.copy(menuOpacity = next)
            }
            7 -> {
                val nextBlur = if (dir >= 0) (vm.config.bgBlur + 1) % 6 else (vm.config.bgBlur + 5) % 6
                vm.updateConfig { it.copy(bgBlur = nextBlur) }
                vm.invalidateWallpaper()
                vm.ensureWallpaper()
            }
            8 -> vm.updateConfig { it.copy(liveSkyMotion = !it.liveSkyMotion) }
        }
    }

    ModalDpadHandler(vm, isGrid) { code ->
        if (isGrid) {
            val col = vm.modalFocus % cols
            when {
                code == KeyEvent.KEYCODE_DPAD_LEFT && col > 0 -> { vm.modalFocus--; true }
                code == KeyEvent.KEYCODE_DPAD_RIGHT && col + 1 < cols && vm.modalFocus + 1 < count -> { vm.modalFocus++; true }
                code == KeyEvent.KEYCODE_DPAD_UP -> {
                    if (vm.modalFocus >= cols) vm.modalFocus -= cols else vm.modalCloseFocused = true
                    true
                }
                code == KeyEvent.KEYCODE_DPAD_DOWN && vm.modalFocus + cols < count -> { vm.modalFocus += cols; true }
                isSelectKey(code) -> { applyStep(vm.modalFocus, 1); true }
                else -> false
            }
        } else {
            when {
                code == KeyEvent.KEYCODE_DPAD_DOWN -> { vm.modalFocus = (vm.modalFocus + 1).coerceAtMost(count - 1); true }
                code == KeyEvent.KEYCODE_DPAD_UP -> {
                    if (vm.modalFocus == 0) vm.modalCloseFocused = true else vm.modalFocus--
                    true
                }
                code == KeyEvent.KEYCODE_DPAD_RIGHT || isSelectKey(code) -> { applyStep(vm.modalFocus, 1); true }
                code == KeyEvent.KEYCODE_DPAD_LEFT -> { applyStep(vm.modalFocus, -1); true }
                else -> false
            }
        }
    }

    val title = if (isGrid) "Theme & Glass Customiser  ·  D-Pad navigate · OK change"
    else "Theme & Glass Customiser  ·  Up/Down move · OK change"

    ModalShell(vm, title, 820.dp, 440.dp) {
        val accentName = ACCENT_PRESETS[vm.config.accentIdx % ACCENT_PRESETS.size].name
        val rows = listOf(
            Triple("Manticore Theme", vm.config.astryxTheme.label, true),
            Triple("Live Wallpaper", vm.config.weatherScene.label, true),
            Triple("Accent Color", accentName, true),
            Triple("60fps Focus Anim", vm.config.focusAnim.label, true),
            Triple("Modal Pop-In", if (vm.config.modalPopIn) "ON (85ms)" else "OFF", vm.config.modalPopIn),
            Triple("Menu Transparency", if (vm.config.menuTransparency) "ON" else "OFF", vm.config.menuTransparency),
            Triple("Menu Opacity", "${(vm.config.menuOpacity * 100f).roundToInt()}%", true),
            Triple("Background Blur", if (vm.config.bgBlur == 0) "OFF (HD)" else "Level ${vm.config.bgBlur}/5", vm.config.bgBlur > 0),
            Triple("Real-Time Sky", if (vm.config.liveSkyMotion) "ON" else "OFF", vm.config.liveSkyMotion),
        )

        if (isGrid) {
            rows.chunked(cols).forEachIndexed { rowI, chunk ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    chunk.forEachIndexed { cI, (label, valTxt, isOn) ->
                        val idx = rowI * cols + cI
                        val focused = !vm.modalCloseFocused && vm.modalFocus == idx
                        val tc = themeIconColor(idx, accent)
                        val shape = RoundedCornerShape(14.dp)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .scrollFocusedIntoView(focused, "theme_grid_$idx")
                                .height(86.dp)
                                .clip(shape)
                                .background(if (focused) accent.copy(alpha = 50f / 255f) else Color(255, 255, 255, 11))
                                .border(if (focused) 2.dp else 1.dp, if (focused) accent else Color(255, 255, 255, 22), shape)
                                .clickable {
                                    vm.modalFocus = idx
                                    applyStep(idx, 1)
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(27.dp)
                                        .clip(CircleShape)
                                        .background(Color(255, 255, 255, if (focused) 34 else 18)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        inLogicalDp { w, h ->
                                            drawThemeIcon(Offset(w * 0.5f, h * 0.5f), idx, tc, accent)
                                        }
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            when {
                                                focused -> accent.copy(alpha = 120f / 255f)
                                                isOn -> Color(52, 211, 153, 42)
                                                else -> Color(255, 255, 255, 16)
                                            },
                                        )
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(valTxt, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
                                }
                            }
                            Text(
                                text = label,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (focused) Color.White else Color(225, 233, 246),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        } else {
            rows.forEachIndexed { idx, (label, valTxt, isOn) ->
                when (idx) {
                    0 -> Text("THEME & LIVE WALLPAPER", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = accent)
                    3 -> {
                        Spacer(Modifier.height(6.dp))
                        Text("60FPS ANIMATIONS", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = accent)
                    }
                    5 -> {
                        Spacer(Modifier.height(6.dp))
                        Text("GLASS, BLUR & MOTION", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = accent)
                    }
                }
                val focused = !vm.modalCloseFocused && vm.modalFocus == idx
                val tc = themeIconColor(idx, accent)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .scrollFocusedIntoView(focused, "theme_list_$idx")
                        .padding(vertical = 2.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (focused) accent.copy(alpha = 38f / 255f) else Color(255, 255, 255, 9))
                        .border(if (focused) 1.5.dp else 1.dp, if (focused) accent else Color(255, 255, 255, 16), RoundedCornerShape(10.dp))
                        .clickable {
                            vm.modalFocus = idx
                            applyStep(idx, 1)
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color(255, 255, 255, if (focused) 32 else 16)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            inLogicalDp { w, h -> drawThemeIcon(Offset(w * 0.5f, h * 0.5f), idx, tc, accent) }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(label, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
                    ModalActionButton(valTxt, isOn, focused, accent) {
                        vm.modalFocus = idx
                        applyStep(idx, 1)
                    }
                }
            }
        }
    }
}

@Composable
fun SearchModal(vm: LauncherViewModel) {
    val accent = vm.config.accent()
    val q = vm.searchQuery.lowercase()
    val matches = vm.visibleApps.filter {
        q.isEmpty() || vm.displayLabel(it).lowercase().contains(q) || it.packageName.lowercase().contains(q)
    }.take(24)

    ModalDpadHandler(vm, matches.size) { code ->
        when {
            code == KeyEvent.KEYCODE_DPAD_DOWN && matches.isNotEmpty() -> {
                vm.modalFocus = (vm.modalFocus + 1).coerceAtMost(matches.size - 1); true
            }
            code == KeyEvent.KEYCODE_DPAD_UP -> {
                if (vm.modalFocus == 0) vm.modalCloseFocused = true else vm.modalFocus--
                true
            }
            isSelectKey(code) -> {
                matches.getOrNull(vm.modalFocus)?.let {
                    vm.closeModalStep()
                    vm.launchApp(it.packageName)
                }
                true
            }
            else -> false
        }
    }

    ModalShell(vm, "Search Apps", 680.dp, 420.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = vm.searchQuery,
                onValueChange = { vm.searchQuery = it; vm.modalFocus = 0 },
                singleLine = true,
                placeholder = { Text("Type app name or package...", color = Color(148, 163, 184)) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    unfocusedBorderColor = Color(255, 255, 255, 42),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                ),
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { vm.textFieldFocused = it.isFocused },
            )
            ModalActionButton("Clear", false, false, accent) {
                vm.searchQuery = ""
                vm.modalFocus = 0
            }
        }
        Spacer(Modifier.height(10.dp))
        matches.forEachIndexed { idx, app ->
            LaunchedEffect(app.packageName) { vm.requestAppIcon(app.packageName) }
            val focused = !vm.modalCloseFocused && vm.modalFocus == idx
            val bmp = vm.iconCache[app.packageName]
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .scrollFocusedIntoView(focused, app.packageName)
                    .padding(vertical = 2.dp)
                    .height(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (focused) accent.copy(alpha = 85f / 255f) else Color(255, 255, 255, 14))
                    .border(if (focused) 2.dp else 1.dp, if (focused) accent else Color(255, 255, 255, 24), RoundedCornerShape(10.dp))
                    .clickable {
                        vm.closeModalStep()
                        vm.launchApp(app.packageName)
                    }
                    .padding(horizontal = 10.dp),
            ) {
                Box(modifier = Modifier.size(26.dp).clip(CircleShape).background(Color(40, 50, 74))) {
                    if (bmp != null) Image(bmp, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Spacer(Modifier.width(10.dp))
                Text("${vm.displayLabel(app)}   ·   ${app.packageName}", fontSize = 13.5.sp, color = Color.White, maxLines = 1)
            }
        }
    }
}

@Composable
fun AppContextModal(vm: LauncherViewModel, pkg: String) {
    val accent = vm.config.accent()
    val appLabel = vm.allApps.find { it.packageName == pkg }?.let { vm.displayLabel(it) } ?: pkg
    val isFav = pkg in vm.config.favorites
    val curFolder = vm.config.appFolders.find { pkg in it.packages }?.name ?: "None"

    val actions = listOf(
        "open" to "Open App",
        "pin" to if (isFav) "Unpin from Favorites" else "Pin to Favorites",
        "folder" to "Folder: $curFolder  (OK cycle)",
        "left" to "Move App Left",
        "right" to "Move App Right",
        "rename" to "Rename App",
        "hide" to "Hide App",
        "info" to "Android App Info",
        "force_stop" to "Force Stop App",
        "uninstall" to "Uninstall App",
    )

    fun runAction(id: String) {
        when (id) {
            "open" -> { vm.closeModalStep(); vm.launchApp(pkg) }
            "pin" -> { vm.toggleFavorite(pkg); vm.closeModalStep() }
            "folder" -> {
                val presets = listOf("Streaming", "Live TV", "Games", "Tools")
                val curIdx = vm.config.appFolders.find { pkg in it.packages }?.let { presets.indexOf(it.name) }
                val stripped = vm.config.appFolders.map { f -> f.copy(packages = f.packages.filter { it != pkg }) }.toMutableList()
                val nextName = when {
                    curIdx == null || curIdx < 0 -> presets[0]
                    curIdx + 1 < presets.size -> presets[curIdx + 1]
                    else -> null
                }
                if (nextName != null) {
                    val idxF = stripped.indexOfFirst { it.name == nextName }
                    if (idxF >= 0) {
                        stripped[idxF] = stripped[idxF].copy(packages = stripped[idxF].packages + pkg)
                    } else {
                        stripped.add(AppFolder(nextName, listOf(pkg)))
                    }
                    vm.showToast("Added to $nextName folder")
                } else {
                    vm.showToast("Removed from folder")
                }
                vm.updateConfig { it.copy(appFolders = stripped.filter { f -> f.packages.isNotEmpty() }) }
            }
            "left" -> { vm.moveAppOrder(pkg, -1); vm.showToast("Moved left") }
            "right" -> { vm.moveAppOrder(pkg, 1); vm.showToast("Moved right") }
            "rename" -> { vm.renameInput = appLabel; vm.openModal(ActiveModal.RenameApp(pkg)) }
            "hide" -> { vm.hideApp(pkg); vm.closeModalStep() }
            "info" -> { vm.bridge.openAppInfo(pkg); vm.closeModalStep() }
            "force_stop" -> {
                val res = vm.bridge.forceStopApp(pkg)
                vm.closeModalStep()
                when (res) {
                    "FORCED", "KILLED" -> vm.showToast("Force stopped $appLabel")
                    "SETTINGS" -> vm.showToast("Select Force stop for $appLabel")
                    "SELF" -> vm.showToast("Cannot force stop active launcher")
                    else -> vm.showToast("Could not stop $appLabel")
                }
            }
            "uninstall" -> { vm.bridge.uninstallApp(pkg); vm.closeModalStep() }
        }
    }

    ModalDpadHandler(vm, pkg) { code ->
        when {
            code == KeyEvent.KEYCODE_DPAD_DOWN -> { vm.modalFocus = (vm.modalFocus + 1).coerceAtMost(actions.size - 1); true }
            code == KeyEvent.KEYCODE_DPAD_UP -> {
                if (vm.modalFocus == 0) vm.modalCloseFocused = true else vm.modalFocus--
                true
            }
            isSelectKey(code) -> { runAction(actions[vm.modalFocus].first); true }
            else -> false
        }
    }

    ModalShell(vm, "App Options · $appLabel", 430.dp, 515.dp) {
        Text(pkg, fontSize = 11.5.sp, color = Color(175, 192, 218))
        Spacer(Modifier.height(8.dp))
        actions.forEachIndexed { idx, (id, label) ->
            val focused = !vm.modalCloseFocused && vm.modalFocus == idx
            val isUninst = id == "uninstall"
            val isForce = id == "force_stop"
            val fill = when {
                focused && isUninst -> Color(239, 68, 68, 95)
                focused && isForce -> Color(249, 115, 22, 92)
                focused -> accent.copy(alpha = 85f / 255f)
                isUninst -> Color(239, 68, 68, 22)
                isForce -> Color(249, 115, 22, 22)
                else -> Color(255, 255, 255, 16)
            }
            val border = when {
                focused && isUninst -> Color(248, 113, 113)
                focused && isForce -> Color(251, 146, 60)
                focused -> accent
                isUninst -> Color(248, 113, 113, 70)
                isForce -> Color(251, 146, 60, 70)
                else -> Color(255, 255, 255, 26)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .scrollFocusedIntoView(focused, id)
                    .padding(vertical = 2.5.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(fill)
                    .border(if (focused) 2.dp else 1.dp, border, RoundedCornerShape(10.dp))
                    .clickable { runAction(id) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Canvas(modifier = Modifier.size(20.dp)) {
                    inLogicalDp { w, h ->
                        val ic = when {
                            isUninst -> Color(248, 113, 113)
                            isForce -> Color(251, 146, 60)
                            focused -> Color.White
                            else -> accent
                        }
                        drawActionIcon(Offset(w * 0.5f, h * 0.5f), id, ic)
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(label, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        }
    }
}

@Composable
fun RenameAppModal(vm: LauncherViewModel, pkg: String) {
    val accent = vm.config.accent()
    ModalDpadHandler(vm, pkg) { code ->
        when {
            code == KeyEvent.KEYCODE_DPAD_LEFT -> { vm.modalFocus = 0; true }
            code == KeyEvent.KEYCODE_DPAD_RIGHT -> { vm.modalFocus = 1; true }
            code == KeyEvent.KEYCODE_DPAD_UP -> { vm.modalCloseFocused = true; true }
            isSelectKey(code) -> {
                if (vm.modalFocus == 0) vm.renameApp(pkg, vm.renameInput) else vm.renameApp(pkg, "")
                vm.closeModalStep()
                true
            }
            else -> false
        }
    }

    ModalShell(vm, "Rename App", 460.dp, 220.dp) {
        Text("Custom display name (leave blank to reset):", fontSize = 13.sp, color = Color(205, 220, 240))
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = vm.renameInput,
            onValueChange = { vm.renameInput = it },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = accent,
                unfocusedBorderColor = Color(255, 255, 255, 42),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { vm.textFieldFocused = it.isFocused },
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ModalActionButton("Save Name", true, vm.modalFocus == 0, accent) {
                vm.renameApp(pkg, vm.renameInput)
                vm.closeModalStep()
            }
            ModalActionButton("Reset Default", false, vm.modalFocus == 1, accent) {
                vm.renameApp(pkg, "")
                vm.closeModalStep()
            }
        }
    }
}

@Composable
fun FoldersModal(vm: LauncherViewModel) {
    val accent = vm.config.accent()
    val folders = vm.config.appFolders
    val fi = vm.activeFolderIdx
    val openFolder = fi?.let { folders.getOrNull(it) }

    if (openFolder != null) {
        val fApps = openFolder.packages.mapNotNull { p -> vm.allApps.find { it.packageName == p } }
        ModalDpadHandler(vm, "folder_$fi") { code ->
            when {
                code == KeyEvent.KEYCODE_DPAD_DOWN && fApps.isNotEmpty() -> {
                    vm.modalFocus = (vm.modalFocus + 1).coerceAtMost(fApps.size - 1); true
                }
                code == KeyEvent.KEYCODE_DPAD_UP -> {
                    if (vm.modalFocus == 0) vm.modalCloseFocused = true else vm.modalFocus--
                    true
                }
                code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE -> {
                    vm.activeFolderIdx = null; vm.modalFocus = 0; true
                }
                isSelectKey(code) -> {
                    fApps.getOrNull(vm.modalFocus)?.let {
                        vm.activeFolderIdx = null
                        vm.closeModalStep()
                        vm.launchApp(it.packageName)
                    }
                    true
                }
                else -> false
            }
        }
        ModalShell(vm, "Folder · ${openFolder.name}  (OK launch · BACK close)", 560.dp, 380.dp) {
            fApps.forEachIndexed { idx, app ->
                LaunchedEffect(app.packageName) { vm.requestAppIcon(app.packageName) }
                val focused = !vm.modalCloseFocused && vm.modalFocus == idx
                val bmp = vm.iconCache[app.packageName]
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .scrollFocusedIntoView(focused, "fapp_${app.packageName}")
                        .padding(vertical = 3.dp)
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (focused) accent.copy(alpha = 65f / 255f) else Color(255, 255, 255, 11))
                        .border(if (focused) 2.dp else 1.dp, if (focused) accent else Color(255, 255, 255, 20), RoundedCornerShape(10.dp))
                        .clickable {
                            vm.activeFolderIdx = null
                            vm.closeModalStep()
                            vm.launchApp(app.packageName)
                        }
                        .padding(horizontal = 10.dp),
                ) {
                    Box(modifier = Modifier.size(28.dp).clip(CircleShape).background(Color(36, 46, 68))) {
                        if (bmp != null) Image(bmp, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(vm.displayLabel(app), fontSize = 14.5.sp, color = Color.White)
                }
            }
        }
    } else {
        ModalDpadHandler(vm, "folders_${folders.size}") { code ->
            when {
                code == KeyEvent.KEYCODE_DPAD_DOWN && folders.isNotEmpty() -> {
                    vm.modalFocus = (vm.modalFocus + 1).coerceAtMost(folders.size - 1); true
                }
                code == KeyEvent.KEYCODE_DPAD_UP -> {
                    if (vm.modalFocus == 0) vm.modalCloseFocused = true else vm.modalFocus--
                    true
                }
                isSelectKey(code) -> {
                    if (vm.modalFocus in folders.indices) {
                        vm.activeFolderIdx = vm.modalFocus
                        vm.modalFocus = 0
                    }
                    true
                }
                else -> false
            }
        }
        ModalShell(vm, "App Folders  ·  Hold OK on any app to assign folders", 580.dp, 360.dp) {
            if (folders.isEmpty()) {
                Spacer(Modifier.height(36.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text("No folders created yet", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Hold OK on any app on Home → choose 'Folder' to group apps into Streaming, Live TV, Games, or Tools.",
                        fontSize = 12.5.sp,
                        color = Color(185, 202, 226),
                    )
                }
            } else {
                folders.forEachIndexed { idx, f ->
                    val focused = !vm.modalCloseFocused && vm.modalFocus == idx
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .scrollFocusedIntoView(focused, "folder_${f.name}_$idx")
                            .padding(vertical = 3.dp)
                            .height(46.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (focused) accent.copy(alpha = 65f / 255f) else Color(255, 255, 255, 12))
                            .border(if (focused) 2.dp else 1.dp, if (focused) accent else Color(255, 255, 255, 22), RoundedCornerShape(12.dp))
                            .clickable {
                                vm.activeFolderIdx = idx
                                vm.modalFocus = 0
                            }
                            .padding(horizontal = 16.dp),
                    ) {
                        Text(f.name, fontSize = 15.sp, color = Color.White, modifier = Modifier.weight(1f))
                        Text("${f.packages.size} apps  ›", fontSize = 12.5.sp, color = accent)
                    }
                }
            }
        }
    }
}

@Composable
fun PowerMenuModal(vm: LauncherViewModel) {
    val accent = vm.config.accent()
    val rows = listOf(
        Triple("Bluetooth Audio & Devices", "Pair or switch headphones / soundbar", 200),
        Triple("Display & HDMI Settings", "Picture mode, 4K resolution & HDR", 100),
        Triple("Start Ambient Clock Now", "OLED-safe giant UK clock & live sky", 8),
        Triple("TV Sleep / Daydream", "Launch Android TV system screensaver", 101),
    )

    fun runRow(idx: Int) {
        when (idx) {
            0 -> vm.bridge.openSystemSettings("bluetooth")
            1 -> vm.bridge.openSystemSettings("display")
            2 -> { vm.closeModalStep(); vm.ambientActive = true }
            else -> vm.bridge.triggerSleep()
        }
    }

    ModalDpadHandler(vm) { code ->
        when {
            code == KeyEvent.KEYCODE_DPAD_DOWN -> { vm.modalFocus = (vm.modalFocus + 1).coerceAtMost(3); true }
            code == KeyEvent.KEYCODE_DPAD_UP -> {
                if (vm.modalFocus == 0) vm.modalCloseFocused = true else vm.modalFocus--
                true
            }
            isSelectKey(code) -> { runRow(vm.modalFocus); true }
            else -> false
        }
    }

    ModalShell(vm, "Power & Devices  ·  Bluetooth · Display · Ambient · Sleep", 560.dp, 320.dp) {
        rows.forEachIndexed { idx, (title, sub, ic) ->
            val focused = !vm.modalCloseFocused && vm.modalFocus == idx
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .scrollFocusedIntoView(focused, "power_$idx")
                    .padding(vertical = 3.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (focused) accent.copy(alpha = 52f / 255f) else Color(255, 255, 255, 11))
                    .border(if (focused) 2.dp else 1.dp, if (focused) accent else Color(255, 255, 255, 20), RoundedCornerShape(12.dp))
                    .clickable { runRow(idx) }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            ) {
                Box(
                    modifier = Modifier.size(26.dp).clip(CircleShape).background(Color(255, 255, 255, if (focused) 32 else 16)),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        inLogicalDp { w, h -> drawSettingIcon(Offset(w * 0.5f, h * 0.5f), ic, settingIconColor(ic)) }
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(sub, fontSize = 11.sp, color = Color(176, 194, 220))
                }
            }
        }
    }
}

@Composable
fun SettingsQuickMenuModal(vm: LauncherViewModel) {
    val accent = vm.config.accent()
    val rows = listOf(
        Triple("Open Android TV Settings", "Open your TV's native system settings", 999),
        Triple("Manticore Launcher Settings", "Layout, themes, weather, apps & updates", 0),
        Triple("Cancel", "Return to Home screen", 100),
    )

    fun runRow(idx: Int) {
        when (idx) {
            0 -> { vm.closeModalStep(); vm.bridge.openSystemSettings("main") }
            1 -> { vm.openModal(ActiveModal.Settings) }
            else -> vm.closeModalStep()
        }
    }

    ModalDpadHandler(vm) { code ->
        when {
            code == KeyEvent.KEYCODE_DPAD_DOWN -> { vm.modalFocus = (vm.modalFocus + 1).coerceAtMost(2); true }
            code == KeyEvent.KEYCODE_DPAD_UP -> {
                if (vm.modalFocus == 0) vm.modalCloseFocused = true else vm.modalFocus--
                true
            }
            isSelectKey(code) -> { runRow(vm.modalFocus); true }
            else -> false
        }
    }

    ModalShell(vm, "Settings Options", 500.dp, 270.dp) {
        rows.forEachIndexed { idx, (title, sub, ic) ->
            val focused = !vm.modalCloseFocused && vm.modalFocus == idx
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (focused) accent.copy(alpha = 56f / 255f) else Color(255, 255, 255, 11))
                    .border(if (focused) 2.dp else 1.dp, if (focused) accent else Color(255, 255, 255, 20), RoundedCornerShape(12.dp))
                    .clickable { runRow(idx) }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            ) {
                Box(
                    modifier = Modifier.size(26.dp).clip(CircleShape).background(Color(255, 255, 255, if (focused) 32 else 16)),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        inLogicalDp { w, h ->
                            val c = Offset(w * 0.5f, h * 0.5f)
                            if (idx == 2) {
                                val xc = Color(176, 194, 220)
                                drawLine(xc, c + Offset(-4f, -4f), c + Offset(4f, 4f), strokeWidth = 1.8f)
                                drawLine(xc, c + Offset(4f, -4f), c + Offset(-4f, 4f), strokeWidth = 1.8f)
                            } else {
                                drawSettingIcon(c, ic, settingIconColor(ic))
                            }
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(sub, fontSize = 11.sp, color = Color(176, 194, 220))
                }
            }
        }
    }
}

@Composable
fun StartupOptionsModal(vm: LauncherViewModel) {
    val accent = vm.config.accent()
    val appName = if (vm.config.startupAppPkg.isEmpty()) {
        "None selected"
    } else {
        vm.allApps.find { it.packageName == vm.config.startupAppPkg }?.let { vm.displayLabel(it) } ?: vm.config.startupAppPkg
    }

    fun applyIdx(idx: Int) {
        when (idx) {
            0 -> vm.updateConfig { it.copy(startupMode = it.startupMode.next()) }
            1 -> if (vm.allApps.isNotEmpty()) {
                val cur = vm.allApps.indexOfFirst { it.packageName == vm.config.startupAppPkg }
                val next = (cur + 1) % vm.allApps.size
                vm.updateConfig { it.copy(startupAppPkg = vm.allApps[next].packageName) }
            }
            2 -> vm.updateConfig {
                val nextDelay = when (it.startupDelaySecs) {
                    0 -> 2
                    2 -> 3
                    3 -> 5
                    else -> 0
                }
                it.copy(startupDelaySecs = nextDelay)
            }
            else -> when (vm.config.startupMode) {
                StartupMode.Home -> vm.showToast("Startup mode is Home Screen")
                StartupMode.LaunchApp -> {
                    val pkg = vm.config.startupAppPkg
                    if (pkg.isNotEmpty()) {
                        vm.closeModalStep()
                        vm.launchApp(pkg)
                    } else vm.showToast("Choose a Startup App first")
                }
                StartupMode.LastUsedApp -> {
                    val last = vm.config.recents.firstOrNull()
                    if (last != null) {
                        vm.closeModalStep()
                        vm.launchApp(last)
                    } else vm.showToast("No recent app yet")
                }
                StartupMode.HdmiInput -> {
                    vm.closeModalStep()
                    vm.bridge.openTvInputs()
                }
            }
        }
    }

    ModalDpadHandler(vm) { code ->
        when {
            code == KeyEvent.KEYCODE_DPAD_DOWN -> { vm.modalFocus = (vm.modalFocus + 1).coerceAtMost(3); true }
            code == KeyEvent.KEYCODE_DPAD_UP -> {
                if (vm.modalFocus == 0) vm.modalCloseFocused = true else vm.modalFocus--
                true
            }
            code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT || isSelectKey(code) -> {
                applyIdx(vm.modalFocus); true
            }
            else -> false
        }
    }

    ModalShell(vm, "Startup Options  ·  Action when TV turns on", 640.dp, 365.dp) {
        Text(
            "Choose what Manticore opens automatically when your TV boots up. Press BACK during the startup countdown to stay on Home.",
            fontSize = 12.sp,
            color = Color(185, 202, 226),
        )
        Spacer(Modifier.height(10.dp))

        val rows = listOf(
            listOf("On TV Turn-On", "Stay on Home, launch a chosen app, resume last app, or open TV/HDMI input", vm.config.startupMode.label, 100),
            listOf("Chosen Startup App", "Press OK to cycle through installed apps", appName, 201),
            listOf(
                "Startup Delay",
                "Grace period before auto-launching (press BACK to cancel)",
                if (vm.config.startupDelaySecs == 0) "Instant" else "${vm.config.startupDelaySecs}s",
                3,
            ),
            listOf("Test Startup Action Now", "Run your configured startup action immediately", "Run ›", 14),
        )

        rows.forEachIndexed { idx, row ->
            val title = row[0] as String
            val sub = row[1] as String
            val valTxt = row[2] as String
            val ic = row[3] as Int
            val focused = !vm.modalCloseFocused && vm.modalFocus == idx
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .scrollFocusedIntoView(focused, "startup_$idx")
                    .padding(vertical = 3.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (focused) accent.copy(alpha = 48f / 255f) else Color(255, 255, 255, 10))
                    .border(if (focused) 1.8.dp else 1.dp, if (focused) accent else Color(255, 255, 255, 18), RoundedCornerShape(12.dp))
                    .clickable { vm.modalFocus = idx; applyIdx(idx) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Box(
                    modifier = Modifier.size(26.dp).clip(CircleShape).background(Color(255, 255, 255, if (focused) 32 else 16)),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        inLogicalDp { w, h -> drawSettingIcon(Offset(w * 0.5f, h * 0.5f), ic, settingIconColor(ic)) }
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(sub, fontSize = 11.sp, color = Color(176, 194, 220))
                }
                ModalActionButton(valTxt, false, focused, accent) { vm.modalFocus = idx; applyIdx(idx) }
            }
        }
    }
}
