package com.astryxtv.composelauncher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.astryxtv.composelauncher.model.ScreensaverStyle
import com.astryxtv.composelauncher.state.LauncherViewModel
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun AmbientScreensaver(
    vm: LauncherViewModel,
    modifier: Modifier = Modifier,
) {
    val accent = vm.config.accent()
    val accent2 = vm.config.accent2()

    Box(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                vm.notifyUserActivity()
            },
        contentAlignment = Alignment.Center,
    ) {
        // Gentle OLED burn-in orbital pixel shift updated once per minute
        Box(
            modifier = Modifier.graphicsLayer {
                val m = vm.currentMinute.toFloat()
                translationX = sin(m * 0.41f) * 44f * density
                translationY = cos(m * 0.27f) * 26f * density
                alpha = 0.88f
            },
            contentAlignment = Alignment.Center,
        ) {
            when (vm.config.screensaverStyle) {
                ScreensaverStyle.Astrolabe -> AstrolabeChronometerScreensaver(vm, accent, accent2)
                ScreensaverStyle.FlipClock -> SplitFlapFlipClockScreensaver(vm, accent, accent2)
                ScreensaverStyle.Orrery -> CelestialOrreryScreensaver(vm, accent, accent2)
                ScreensaverStyle.TelemetryHud -> TelemetryHudScreensaver(vm, accent, accent2)
                ScreensaverStyle.GlassBento -> LiquidGlassBentoScreensaver(vm, accent, accent2)
            }
        }
    }
}

private fun formatHourMinute(vm: LauncherViewModel): Pair<String, String> {
    val h = if (vm.config.clock24h) {
        vm.currentHour
    } else {
        val h12 = vm.currentHour % 12
        if (h12 == 0) 12 else h12
    }
    return "%02d".format(h) to "%02d".format(vm.currentMinute)
}

private fun dayProgressFraction(vm: LauncherViewModel): Float {
    val secs = vm.currentHour * 3600 + vm.currentMinute * 60 + vm.currentSecond
    return (secs / 86400f).coerceIn(0f, 1f)
}

private fun DrawScope.drawMinimalWeatherIcon(center: Offset, r: Float, accent: Color) {
    // Soft sun/moon halo behind cloud
    drawCircle(
        color = accent.copy(alpha = 0.28f),
        radius = r * 0.52f,
        center = Offset(center.x + r * 0.26f, center.y - r * 0.22f),
    )
    drawCircle(
        color = accent.copy(alpha = 0.85f),
        radius = r * 0.30f,
        center = Offset(center.x + r * 0.26f, center.y - r * 0.22f),
    )
    // Crisp frosted vector cloud
    val cloudColor = Color(236, 244, 255, 235)
    drawCircle(cloudColor, r * 0.34f, Offset(center.x - r * 0.22f, center.y + r * 0.14f))
    drawCircle(cloudColor, r * 0.42f, Offset(center.x + r * 0.04f, center.y + r * 0.02f))
    drawCircle(cloudColor, r * 0.28f, Offset(center.x + r * 0.36f, center.y + r * 0.18f))
    drawRoundRect(
        color = cloudColor,
        topLeft = Offset(center.x - r * 0.54f, center.y + r * 0.08f),
        size = Size(r * 1.12f, r * 0.40f),
        cornerRadius = CornerRadius(r * 0.20f, r * 0.20f),
    )
}

private fun DrawScope.drawCrescentMoon(center: Offset, r: Float, color: Color) {
    val path = Path().apply {
        val steps = 28
        for (i in 0..steps) {
            val a = -PI * 0.65 + (PI * 1.30 * i / steps)
            val x = center.x + cos(a).toFloat() * r
            val y = center.y + sin(a).toFloat() * r
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        for (i in steps downTo 0) {
            val a = -PI * 0.55 + (PI * 1.10 * i / steps)
            val x = center.x + r * 0.34f + cos(a).toFloat() * (r * 0.82f)
            val y = center.y + sin(a).toFloat() * (r * 0.82f)
            lineTo(x, y)
        }
        close()
    }
    drawPath(path, color = color)
}

// =========================================================================
// 1. ASTROLABE CHRONOMETER
// =========================================================================
@Composable
private fun AstrolabeChronometerScreensaver(
    vm: LauncherViewModel,
    accent: Color,
    accent2: Color,
) {
    val hour = vm.currentHour
    val min = vm.currentMinute
    val sec = vm.currentSecond
    val dayFrac = dayProgressFraction(vm)
    val tempStr = vm.weather?.let { vm.fmtTemp(it.tempC) } ?: "--°"
    val condStr = vm.weather?.condition ?: "Clear"
    val dateShortUpper = vm.cachedDateShort.uppercase()

    Box(modifier = Modifier.size(410.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val center = Offset(cx, cy)
            val outerR = size.minDimension * 0.485f

            // Ambient radial backlight
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.16f), accent2.copy(alpha = 0.06f), Color.Transparent),
                    center = center,
                    radius = outerR * 1.12f,
                ),
                radius = outerR * 1.12f,
                center = center,
            )

            // Dark translucent liquid-glass watch body
            drawCircle(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(16, 22, 38, 214), Color(8, 12, 24, 226)),
                    startY = cy - outerR,
                    endY = cy + outerR,
                ),
                radius = outerR,
                center = center,
            )

            // Outer liquid-glass bezel rim + top-left specular catchlight + bottom-right counter reflection
            drawCircle(
                color = Color(255, 255, 255, 42),
                radius = outerR,
                center = center,
                style = Stroke(width = 2.2f * density),
            )
            drawArc(
                color = Color(255, 255, 255, 165),
                startAngle = 200f,
                sweepAngle = 78f,
                useCenter = false,
                topLeft = Offset(cx - outerR, cy - outerR),
                size = Size(outerR * 2f, outerR * 2f),
                style = Stroke(width = 2.4f * density, cap = StrokeCap.Round),
            )
            drawArc(
                color = accent2.copy(alpha = 0.42f),
                startAngle = 22f,
                sweepAngle = 62f,
                useCenter = false,
                topLeft = Offset(cx - outerR, cy - outerR),
                size = Size(outerR * 2f, outerR * 2f),
                style = Stroke(width = 1.6f * density, cap = StrokeCap.Round),
            )

            // 24-hour glowing solar progress arc along top/outer track
            val arcR = outerR - 8f * density
            drawCircle(
                color = Color(255, 255, 255, 22),
                radius = arcR,
                center = center,
                style = Stroke(width = 3.2f * density),
            )
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(accent2.copy(alpha = 0.4f), accent, accent2, accent),
                    center = center,
                ),
                startAngle = -90f,
                sweepAngle = (dayFrac * 360f).coerceAtLeast(4f),
                useCenter = false,
                topLeft = Offset(cx - arcR, cy - arcR),
                size = Size(arcR * 2f, arcR * 2f),
                style = Stroke(width = 3.2f * density, cap = StrokeCap.Round),
            )

            // 60 precision calibrated bezel ticks
            val tickOuter = outerR - 15f * density
            for (i in 0 until 60) {
                val angle = (i * 6.0 - 90.0) * PI / 180.0
                val isCardinal = i % 15 == 0
                val isHour = i % 5 == 0
                val len = when {
                    isCardinal -> 14f * density
                    isHour -> 9.5f * density
                    else -> 4.5f * density
                }
                val strokeW = when {
                    isCardinal -> 2.8f * density
                    isHour -> 1.8f * density
                    else -> 1.0f * density
                }
                val col = when {
                    isCardinal -> accent
                    isHour -> Color(235, 245, 255, 210)
                    else -> Color(185, 204, 232, 85)
                }
                val ca = cos(angle).toFloat()
                val sa = sin(angle).toFloat()
                drawLine(
                    color = col,
                    start = Offset(cx + ca * (tickOuter - len), cy + sa * (tickOuter - len)),
                    end = Offset(cx + ca * tickOuter, cy + sa * tickOuter),
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round,
                )
            }

            // Inner astrolabe concentric rings & subtle degree crosshairs
            val midRing = outerR * 0.64f
            drawCircle(
                color = Color(255, 255, 255, 26),
                radius = midRing,
                center = center,
                style = Stroke(width = 1.0f * density),
            )
            drawCircle(
                color = accent.copy(alpha = 0.22f),
                radius = outerR * 0.34f,
                center = center,
                style = Stroke(width = 1.0f * density),
            )

            // Left & Right sub-dial rings
            val subR = outerR * 0.255f
            val subOffsetX = outerR * 0.44f
            val leftSub = Offset(cx - subOffsetX, cy + 4f * density)
            val rightSub = Offset(cx + subOffsetX, cy + 4f * density)
            for (subCenter in listOf(leftSub, rightSub)) {
                drawCircle(
                    color = Color(14, 20, 36, 175),
                    radius = subR,
                    center = subCenter,
                )
                drawCircle(
                    color = Color(255, 255, 255, 48),
                    radius = subR,
                    center = subCenter,
                    style = Stroke(width = 1.2f * density),
                )
                drawArc(
                    color = accent.copy(alpha = 0.55f),
                    startAngle = 205f,
                    sweepAngle = 70f,
                    useCenter = false,
                    topLeft = Offset(subCenter.x - subR, subCenter.y - subR),
                    size = Size(subR * 2f, subR * 2f),
                    style = Stroke(width = 1.4f * density, cap = StrokeCap.Round),
                )
            }
            // Weather icon inside left sub-dial top
            drawMinimalWeatherIcon(Offset(leftSub.x, leftSub.y - subR * 0.38f), subR * 0.28f, accent)
            // Crescent moon inside right sub-dial top
            drawCrescentMoon(Offset(rightSub.x, rightSub.y - subR * 0.36f), subR * 0.22f, Color(224, 238, 255, 230))

            // Precision hands (Hour, Minute, sweeping Second)
            val hourAngle = (((hour % 12) + min / 60f) * 30f - 90f) * PI.toFloat() / 180f
            val minAngle = ((min + sec / 60f) * 6f - 90f) * PI.toFloat() / 180f
            val secAngle = (sec * 6f - 90f) * PI.toFloat() / 180f

            // Hour hand
            val hLen = outerR * 0.48f
            drawLine(
                color = Color(245, 250, 255, 240),
                start = Offset(cx - cos(hourAngle) * 12f * density, cy - sin(hourAngle) * 12f * density),
                end = Offset(cx + cos(hourAngle) * hLen, cy + sin(hourAngle) * hLen),
                strokeWidth = 5.0f * density,
                cap = StrokeCap.Round,
            )
            // Minute hand
            val mLen = outerR * 0.72f
            drawLine(
                color = Color.White,
                start = Offset(cx - cos(minAngle) * 14f * density, cy - sin(minAngle) * 14f * density),
                end = Offset(cx + cos(minAngle) * mLen, cy + sin(minAngle) * mLen),
                strokeWidth = 3.2f * density,
                cap = StrokeCap.Round,
            )
            // Luminous cyan second hand
            val sLen = outerR * 0.80f
            val sTip = Offset(cx + cos(secAngle) * sLen, cy + sin(secAngle) * sLen)
            drawLine(
                color = accent.copy(alpha = 0.32f),
                start = center,
                end = sTip,
                strokeWidth = 4.6f * density,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = accent,
                start = Offset(cx - cos(secAngle) * 20f * density, cy - sin(secAngle) * 20f * density),
                end = sTip,
                strokeWidth = 1.8f * density,
                cap = StrokeCap.Round,
            )
            drawCircle(color = accent, radius = 3.2f * density, center = sTip)

            // Center jewelled pivot
            drawCircle(color = accent, radius = 6.5f * density, center = center)
            drawCircle(color = Color(10, 14, 26), radius = 3.0f * density, center = center)
        }

        // Left sub-dial text (Temp & condition)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .padding(end = 176.dp, top = 28.dp)
                .width(88.dp),
        ) {
            Text(
                text = tempStr,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
            )
            Text(
                text = condStr,
                fontSize = 9.5.sp,
                color = Color(195, 212, 238, 200),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Right sub-dial text (Date)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .padding(start = 176.dp, top = 28.dp)
                .width(88.dp),
        ) {
            Text(
                text = dateShortUpper,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            Text(
                text = vm.config.weatherCity.uppercase(),
                fontSize = 8.5.sp,
                color = accent,
                letterSpacing = 0.8.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Bottom digital readout capsule inside the dial
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 52.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(8, 12, 24, 210))
                .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                .padding(horizontal = 16.dp, vertical = 5.dp),
        ) {
            Text(
                text = vm.cachedTimeStr,
                style = TextStyle(fontFeatureSettings = "tnum"),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = Color(240, 248, 255),
                letterSpacing = 1.4.sp,
            )
        }
    }
}

// =========================================================================
// 2. SPLIT-FLAP FLIP CLOCK
// =========================================================================
@Composable
private fun SplitFlapFlipClockScreensaver(
    vm: LauncherViewModel,
    accent: Color,
    accent2: Color,
) {
    val (hh, mm) = formatHourMinute(vm)
    val ss = "%02d".format(vm.currentSecond)
    val dayFrac = dayProgressFraction(vm)
    val weatherSummary = vm.weather?.let { "${vm.fmtTemp(it.tempC)}  ${it.condition.uppercase()}" } ?: "LIVE"

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            FlipClockTile(text = hh, width = 178.dp, height = 196.dp, fontSize = 114f, accent = accent)

            // Glowing vertical colon dots
            Column(
                verticalArrangement = Arrangement.spacedBy(26.dp),
                modifier = Modifier.padding(bottom = 66.dp),
            ) {
                val dotAlpha = if (vm.currentSecond % 2 == 0) 0.95f else 0.42f
                Box(
                    modifier = Modifier
                        .size(13.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = dotAlpha)),
                )
                Box(
                    modifier = Modifier
                        .size(13.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = dotAlpha)),
                )
            }

            FlipClockTile(text = mm, width = 178.dp, height = 196.dp, fontSize = 114f, accent = accent)

            // Compact seconds flip tile aligned bottom
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!vm.config.clock24h) {
                    Text(
                        text = if (vm.currentHour >= 12) "PM" else "AM",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        letterSpacing = 1.5.sp,
                    )
                }
                FlipClockTile(text = ss, width = 94.dp, height = 108.dp, fontSize = 54f, accent = accent)
            }
        }

        Spacer(Modifier.height(26.dp))

        // Frosted liquid-glass weather & date ribbon + day progress bar
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .clip(RoundedCornerShape(22.dp))
                .background(Color(10, 15, 28, 198))
                .border(1.2.dp, Color(255, 255, 255, 48), RoundedCornerShape(22.dp))
                .padding(horizontal = 28.dp, vertical = 12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = vm.cachedDateShort.uppercase(),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    letterSpacing = 1.6.sp,
                )
                Text("•", fontSize = 14.sp, color = accent)
                Text(
                    text = vm.config.weatherCity.uppercase(),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(210, 224, 245),
                    letterSpacing = 1.4.sp,
                )
                Text("•", fontSize = 14.sp, color = accent)
                Canvas(modifier = Modifier.size(18.dp)) {
                    drawMinimalWeatherIcon(center, size.minDimension * 0.45f, accent)
                }
                Text(
                    text = weatherSummary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                    letterSpacing = 1.0.sp,
                )
            }

            Spacer(Modifier.height(8.dp))

            // Thin glowing day progress bar
            Box(
                modifier = Modifier
                    .width(340.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(255, 255, 255, 28)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(dayFrac.coerceAtLeast(0.02f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(Brush.horizontalGradient(listOf(accent, accent2))),
                )
            }
        }
    }
}

@Composable
private fun FlipClockTile(
    text: String,
    width: Dp,
    height: Dp,
    fontSize: Float,
    accent: Color,
) {
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier = Modifier
            .size(width, height)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(28, 36, 56, 222), Color(13, 18, 32, 236)),
                ),
            )
            .border(
                width = 1.4.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(255, 255, 255, 130),
                        Color(255, 255, 255, 24),
                        accent.copy(alpha = 0.40f),
                    ),
                ),
                shape = shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        // Lower-half darker mechanical depth panel
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.5f)
                .align(Alignment.BottomCenter)
                .background(Color(4, 7, 15, 76)),
        )

        // Digit readout
        Text(
            text = text,
            style = TextStyle(fontFeatureSettings = "tnum"),
            fontSize = fontSize.sp,
            fontWeight = FontWeight.Bold,
            color = Color(246, 250, 255),
            letterSpacing = (-2).sp,
        )

        // Horizontal center hinge seam + metallic corner hinge pins
        Canvas(modifier = Modifier.fillMaxSize()) {
            val midY = size.height * 0.5f
            drawLine(
                color = Color(0, 0, 0, 195),
                start = Offset(0f, midY),
                end = Offset(size.width, midY),
                strokeWidth = 2.6f * density,
            )
            drawLine(
                color = Color(255, 255, 255, 42),
                start = Offset(0f, midY + 1.6f * density),
                end = Offset(size.width, midY + 1.6f * density),
                strokeWidth = 1.0f * density,
            )
            // Metallic left/right hinge pins
            val pinW = 5.5f * density
            val pinH = 14f * density
            drawRoundRect(
                color = Color(195, 212, 236, 155),
                topLeft = Offset(3f * density, midY - pinH * 0.5f),
                size = Size(pinW, pinH),
                cornerRadius = CornerRadius(2.5f * density, 2.5f * density),
            )
            drawRoundRect(
                color = Color(195, 212, 236, 155),
                topLeft = Offset(size.width - pinW - 3f * density, midY - pinH * 0.5f),
                size = Size(pinW, pinH),
                cornerRadius = CornerRadius(2.5f * density, 2.5f * density),
            )
        }
    }
}

// =========================================================================
// 3. CELESTIAL ORRERY
// =========================================================================
@Composable
private fun CelestialOrreryScreensaver(
    vm: LauncherViewModel,
    accent: Color,
    accent2: Color,
) {
    val (hh, mm) = formatHourMinute(vm)
    val sec = vm.currentSecond
    val totalSecs = vm.currentHour * 3600 + vm.currentMinute * 60 + sec
    val weatherLine = vm.weather?.let {
        "${vm.config.weatherCity.uppercase()}  ·  ${vm.fmtTemp(it.tempC)} ${it.condition.uppercase()}"
    } ?: vm.config.weatherCity.uppercase()

    Box(modifier = Modifier.size(560.dp, 440.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val center = Offset(cx, cy)

            // Subtle nebula glow behind orrery
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.18f), accent2.copy(alpha = 0.08f), Color.Transparent),
                    center = center,
                    radius = size.minDimension * 0.52f,
                ),
                radius = size.minDimension * 0.52f,
                center = center,
            )

            // 4 tilted elliptical orbital rings + dynamic planets with comet trails
            data class OrbitSpec(
                val rx: Float,
                val ry: Float,
                val tiltDeg: Float,
                val angleRad: Float,
                val planetR: Float,
                val color: Color,
            )

            val orbits = listOf(
                OrbitSpec(132f * density, 108f * density, -14f, (sec / 60f) * 2f * PI.toFloat(), 5.5f * density, accent),
                OrbitSpec(174f * density, 134f * density, 18f, ((vm.currentMinute + sec / 60f) / 60f) * 2f * PI.toFloat() + 1.1f, 7.0f * density, Color(190, 224, 255)),
                OrbitSpec(218f * density, 162f * density, -9f, (totalSecs / 43200f) * 2f * PI.toFloat() + 2.6f, 8.2f * density, accent2),
                OrbitSpec(258f * density, 186f * density, 6f, (totalSecs / 86400f) * 2f * PI.toFloat() + 4.4f, 6.4f * density, Color(125, 211, 252)),
            )

            for (o in orbits) {
                rotate(degrees = o.tiltDeg, pivot = center) {
                    drawOval(
                        color = o.color.copy(alpha = 0.28f),
                        topLeft = Offset(cx - o.rx, cy - o.ry),
                        size = Size(o.rx * 2f, o.ry * 2f),
                        style = Stroke(width = 1.25f * density),
                    )
                    // Comet trail behind planet (8 fading dots)
                    for (t in 1..8) {
                        val ta = o.angleRad - t * 0.085f
                        val tx = cx + cos(ta) * o.rx
                        val ty = cy + sin(ta) * o.ry
                        drawCircle(
                            color = o.color.copy(alpha = (0.45f * (1f - t / 9f)).coerceAtLeast(0.04f)),
                            radius = o.planetR * (1f - t * 0.09f),
                            center = Offset(tx, ty),
                        )
                    }
                    // Glowing planet node
                    val px = cx + cos(o.angleRad) * o.rx
                    val py = cy + sin(o.angleRad) * o.ry
                    drawCircle(
                        color = o.color.copy(alpha = 0.30f),
                        radius = o.planetR * 2.4f,
                        center = Offset(px, py),
                    )
                    drawCircle(
                        color = o.color,
                        radius = o.planetR,
                        center = Offset(px, py),
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.88f),
                        radius = o.planetR * 0.42f,
                        center = Offset(px - o.planetR * 0.22f, py - o.planetR * 0.22f),
                    )
                }
            }

            // Central liquid-glass circular time lens
            val coreR = 96f * density
            drawCircle(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(20, 28, 48, 224), Color(9, 13, 26, 236)),
                    startY = cy - coreR,
                    endY = cy + coreR,
                ),
                radius = coreR,
                center = center,
            )
            drawCircle(
                color = Color(255, 255, 255, 58),
                radius = coreR,
                center = center,
                style = Stroke(width = 1.8f * density),
            )
            // Specular catchlight arc on core lens
            drawArc(
                color = Color(255, 255, 255, 175),
                startAngle = 205f,
                sweepAngle = 72f,
                useCenter = false,
                topLeft = Offset(cx - coreR, cy - coreR),
                size = Size(coreR * 2f, coreR * 2f),
                style = Stroke(width = 2.2f * density, cap = StrokeCap.Round),
            )
            // Perimeter seconds sweep arc
            val secR = coreR - 7f * density
            drawArc(
                color = accent,
                startAngle = -90f,
                sweepAngle = ((sec / 60f) * 360f).coerceAtLeast(3f),
                useCenter = false,
                topLeft = Offset(cx - secR, cy - secR),
                size = Size(secR * 2f, secR * 2f),
                style = Stroke(width = 2.6f * density, cap = StrokeCap.Round),
            )
        }

        // Top orbital telemetry badge (Date)
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(10, 14, 28, 196))
                .border(1.dp, Color(255, 255, 255, 48), RoundedCornerShape(16.dp))
                .padding(horizontal = 18.dp, vertical = 6.dp),
        ) {
            Text(
                text = vm.cachedDateShort.uppercase(),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Color(230, 240, 255),
                letterSpacing = 2.2.sp,
            )
        }

        // Central digital time inside the liquid-glass lens
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$hh:$mm",
                style = TextStyle(fontFeatureSettings = "tnum"),
                fontSize = 48.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                letterSpacing = (-1).sp,
            )
            Text(
                text = "%02d".format(sec),
                style = TextStyle(fontFeatureSettings = "tnum"),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                letterSpacing = 2.0.sp,
            )
        }

        // Bottom orbital telemetry badge (City & Weather)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(10, 14, 28, 196))
                .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                .padding(horizontal = 18.dp, vertical = 6.dp),
        ) {
            Canvas(modifier = Modifier.size(16.dp)) {
                drawMinimalWeatherIcon(center, size.minDimension * 0.46f, accent)
            }
            Text(
                text = weatherLine,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                letterSpacing = 1.4.sp,
            )
        }
    }
}

// =========================================================================
// 4. TELEMETRY HUD
// =========================================================================
@Composable
private fun TelemetryHudScreensaver(
    vm: LauncherViewModel,
    accent: Color,
    accent2: Color,
) {
    val dayFrac = dayProgressFraction(vm)
    val dayPct = (dayFrac * 100f).roundToInt()
    val secFrac = vm.currentSecond / 59f
    val tempVal = vm.weather?.tempC ?: 12
    val tempStr = vm.weather?.let { vm.fmtTemp(it.tempC) } ?: "--°"
    val condStr = vm.weather?.condition?.uppercase() ?: "LIVE"
    val netLabel = if (vm.status.isConnected) vm.status.networkType.uppercase() else "OFFLINE"
    val vpnLabel = if (vm.status.isVpnActive) "VPN" else "DIRECT"
    val hzLabel = "${vm.displayHz.roundToInt()}HZ"

    Box(
        modifier = Modifier
            .size(780.dp, 288.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Color(8, 13, 24, 204)),
        contentAlignment = Alignment.Center,
    ) {
        // Crisp HUD corner bracket reticles + calibration hairlines
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val pad = 10f * density
            val arm = 24f * density
            val sw = 2.4f * density
            val col = accent

            // Top-left bracket
            drawLine(col, Offset(pad, pad + arm), Offset(pad, pad), sw, StrokeCap.Round)
            drawLine(col, Offset(pad, pad), Offset(pad + arm, pad), sw, StrokeCap.Round)
            // Top-right bracket
            drawLine(col, Offset(w - pad - arm, pad), Offset(w - pad, pad), sw, StrokeCap.Round)
            drawLine(col, Offset(w - pad, pad), Offset(w - pad, pad + arm), sw, StrokeCap.Round)
            // Bottom-left bracket
            drawLine(col, Offset(pad, h - pad - arm), Offset(pad, h - pad), sw, StrokeCap.Round)
            drawLine(col, Offset(pad, h - pad), Offset(pad + arm, h - pad), sw, StrokeCap.Round)
            // Bottom-right bracket
            drawLine(col, Offset(w - pad - arm, h - pad), Offset(w - pad, h - pad), sw, StrokeCap.Round)
            drawLine(col, Offset(w - pad, h - pad), Offset(w - pad, h - pad - arm), sw, StrokeCap.Round)

            // Subtle vertical wing dividers
            drawLine(
                Color(255, 255, 255, 26),
                Offset(w * 0.27f, 34f * density),
                Offset(w * 0.27f, h - 34f * density),
                1f * density,
            )
            drawLine(
                Color(255, 255, 255, 26),
                Offset(w * 0.73f, 34f * density),
                Offset(w * 0.73f, h - 34f * density),
                1f * density,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left Wing: Circular Weather / Compass Radar Gauge
            Box(
                modifier = Modifier
                    .weight(0.27f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(164.dp)) {
                    val r = size.minDimension * 0.44f
                    val c = center
                    // 36 fine compass ticks
                    for (i in 0 until 36) {
                        val a = (i * 10.0) * PI / 180.0
                        val maj = i % 9 == 0
                        val len = if (maj) 8f * density else 4f * density
                        drawLine(
                            color = if (maj) accent else Color(200, 220, 248, 70),
                            start = Offset(c.x + cos(a).toFloat() * (r - len), c.y + sin(a).toFloat() * (r - len)),
                            end = Offset(c.x + cos(a).toFloat() * r, c.y + sin(a).toFloat() * r),
                            strokeWidth = if (maj) 2f * density else 1f * density,
                        )
                    }
                    // Temperature progress arc (-10°C..40°C mapped to 240 deg)
                    val tFrac = ((tempVal + 10f) / 50f).coerceIn(0.08f, 1f)
                    val arcR = r - 12f * density
                    drawArc(
                        color = Color(255, 255, 255, 22),
                        startAngle = 150f,
                        sweepAngle = 240f,
                        useCenter = false,
                        topLeft = Offset(c.x - arcR, c.y - arcR),
                        size = Size(arcR * 2f, arcR * 2f),
                        style = Stroke(width = 3.5f * density, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = accent,
                        startAngle = 150f,
                        sweepAngle = 240f * tFrac,
                        useCenter = false,
                        topLeft = Offset(c.x - arcR, c.y - arcR),
                        size = Size(arcR * 2f, arcR * 2f),
                        style = Stroke(width = 3.5f * density, cap = StrokeCap.Round),
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(modifier = Modifier.size(22.dp)) {
                        drawMinimalWeatherIcon(center, size.minDimension * 0.46f, accent)
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tempStr,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        text = vm.config.weatherCity.uppercase(),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        letterSpacing = 1.4.sp,
                        maxLines = 1,
                    )
                    Text(
                        text = condStr,
                        fontSize = 9.sp,
                        color = Color(190, 208, 232, 185),
                        maxLines = 1,
                    )
                }
            }

            // Center Column: Tabular Digital Clock + Segmented Seconds Bar + Date
            Column(
                modifier = Modifier.weight(0.46f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "MANTICORE TELEMETRY",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent.copy(alpha = 0.85f),
                    letterSpacing = 3.2.sp,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = vm.cachedTimeStr,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    fontSize = 62.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    letterSpacing = 1.5.sp,
                    maxLines = 1,
                )
                Spacer(Modifier.height(12.dp))
                // 30-segment live seconds telemetry bar
                Canvas(modifier = Modifier.size(270.dp, 8.dp)) {
                    val segs = 30
                    val gap = 3f * density
                    val segW = (size.width - gap * (segs - 1)) / segs
                    val lit = (secFrac * segs).roundToInt().coerceIn(0, segs)
                    for (i in 0 until segs) {
                        val x = i * (segW + gap)
                        drawRoundRect(
                            color = if (i < lit) accent else Color(255, 255, 255, 28),
                            topLeft = Offset(x, 0f),
                            size = Size(segW, size.height),
                            cornerRadius = CornerRadius(2f * density, 2f * density),
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "${vm.cachedDateShort.uppercase()}  ${vm.currentYear}",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(216, 230, 248),
                    letterSpacing = 2.6.sp,
                )
            }

            // Right Wing: Solar Day-Progress Arc + System Micro-Indicators
            Column(
                modifier = Modifier
                    .weight(0.27f)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Canvas(modifier = Modifier.size(152.dp, 84.dp)) {
                    val w = size.width
                    val h = size.height
                    val baseY = h * 0.80f
                    val arcH = h * 0.62f

                    // Horizon baseline
                    drawLine(
                        color = Color(255, 255, 255, 42),
                        start = Offset(8f * density, baseY),
                        end = Offset(w - 8f * density, baseY),
                        strokeWidth = 1.2f * density,
                    )

                    // Full smooth sine horizon curve (dim track)
                    val fullPath = Path()
                    val litPath = Path()
                    val steps = 40
                    val litSteps = (dayFrac * steps).roundToInt().coerceIn(1, steps)
                    var dotPos = Offset(8f * density, baseY)
                    for (i in 0..steps) {
                        val t = i / steps.toFloat()
                        val x = 8f * density + t * (w - 16f * density)
                        val y = baseY - sin(t * PI).toFloat() * arcH
                        if (i == 0) fullPath.moveTo(x, y) else fullPath.lineTo(x, y)
                        if (i <= litSteps) {
                            if (i == 0) litPath.moveTo(x, y) else litPath.lineTo(x, y)
                            dotPos = Offset(x, y)
                        }
                    }
                    drawPath(fullPath, Color(255, 255, 255, 36), style = Stroke(2.2f * density, cap = StrokeCap.Round))
                    drawPath(
                        litPath,
                        Brush.horizontalGradient(listOf(accent, accent2)),
                        style = Stroke(3.0f * density, cap = StrokeCap.Round),
                    )
                    // Current solar dot
                    drawCircle(accent.copy(alpha = 0.35f), 9f * density, dotPos)
                    drawCircle(Color.White, 4f * density, dotPos)
                }
                Text(
                    text = "$dayPct% DAY",
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    letterSpacing = 1.8.sp,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "$netLabel · $vpnLabel · $hzLabel",
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent.copy(alpha = 0.88f),
                    letterSpacing = 1.1.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

// =========================================================================
// 5. LIQUID GLASS BENTO
// =========================================================================
@Composable
private fun LiquidGlassBentoScreensaver(
    vm: LauncherViewModel,
    accent: Color,
    accent2: Color,
) {
    val (hh, mm) = formatHourMinute(vm)
    val ss = "%02d".format(vm.currentSecond)
    val dayFrac = dayProgressFraction(vm)
    val dayPct = (dayFrac * 100f).roundToInt()
    val tempStr = vm.weather?.let { vm.fmtTemp(it.tempC) } ?: "--°"
    val condStr = vm.weather?.condition ?: "Clear"

    Column(
        modifier = Modifier.size(680.dp, 368.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Top Row: Hero Clock (left) + Live Weather (right)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1.08f),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Tile 1: Hero Oversized Clock + Date
            BentoGlassCard(
                modifier = Modifier
                    .weight(1.48f)
                    .fillMaxHeight(),
                accent = accent,
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = "$hh:$mm",
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            fontSize = 76.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            letterSpacing = (-2).sp,
                        )
                        Text(
                            text = ":$ss",
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = accent,
                            modifier = Modifier.padding(bottom = 12.dp, start = 4.dp),
                        )
                    }
                    Text(
                        text = vm.currentDayFull,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(214, 228, 248, 215),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Tile 2: Live Weather Card
            BentoGlassCard(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                accent = accent2,
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Canvas(modifier = Modifier.size(44.dp)) {
                            drawMinimalWeatherIcon(center, size.minDimension * 0.45f, accent)
                        }
                        Text(
                            text = tempStr,
                            fontSize = 42.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                    }
                    Column {
                        Text(
                            text = condStr,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(236, 244, 255),
                            maxLines = 1,
                        )
                        Text(
                            text = vm.config.weatherCity,
                            fontSize = 13.sp,
                            color = accent,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Bottom Row: Live Mini Month Calendar (left) + Solar Daylight Arc (right)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Tile 3: Compact Current Month Calendar
            BentoGlassCard(
                modifier = Modifier
                    .weight(1.12f)
                    .fillMaxHeight(),
                accent = accent,
            ) {
                val headers = listOf("M", "T", "W", "T", "F", "S", "S")
                val totalDays = vm.currentMonthDays.coerceIn(28, 31)
                val startOffset = vm.currentMonthFirstDow.coerceIn(0, 6)
                val today = vm.currentDayOfMonth

                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${vm.currentMonthName.uppercase()} ${vm.currentYear}",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = accent,
                            letterSpacing = 1.4.sp,
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        for (h in headers) {
                            Text(
                                text = h,
                                modifier = Modifier.weight(1f),
                                textAlign = TextAlign.Center,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(172, 192, 222, 165),
                            )
                        }
                    }
                    val rowsCount = ((startOffset + totalDays + 6) / 7).coerceAtMost(6)
                    for (r in 0 until rowsCount) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            for (c in 0 until 7) {
                                val dayNum = r * 7 + c - startOffset + 1
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(17.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (dayNum in 1..totalDays) {
                                        val isToday = dayNum == today
                                        Box(
                                            modifier = if (isToday) {
                                                Modifier
                                                    .size(17.dp)
                                                    .clip(CircleShape)
                                                    .background(accent)
                                            } else {
                                                Modifier
                                            },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = dayNum.toString(),
                                                fontSize = 9.5.sp,
                                                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isToday) Color(8, 12, 24) else Color(224, 236, 252, 210),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Tile 4: Solar / Day Progress Horizon Arc
            BentoGlassCard(
                modifier = Modifier
                    .weight(1.36f)
                    .fillMaxHeight(),
                accent = accent2,
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "DAYLIGHT · $dayPct%",
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = accent,
                            letterSpacing = 1.6.sp,
                        )
                        Text(
                            text = if (vm.currentHour in 6..18) "DAY CYCLE" else "NIGHT CYCLE",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(195, 212, 238, 175),
                            letterSpacing = 1.2.sp,
                        )
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(vertical = 4.dp),
                    ) {
                        val w = size.width
                        val h = size.height
                        val baseY = h * 0.82f
                        val arcH = h * 0.68f

                        // Horizon line
                        drawLine(
                            color = Color(255, 255, 255, 38),
                            start = Offset(4f * density, baseY),
                            end = Offset(w - 4f * density, baseY),
                            strokeWidth = 1.1f * density,
                        )

                        val track = Path()
                        val lit = Path()
                        val steps = 44
                        val litSteps = (dayFrac * steps).roundToInt().coerceIn(1, steps)
                        var orb = Offset(4f * density, baseY)
                        for (i in 0..steps) {
                            val t = i / steps.toFloat()
                            val x = 4f * density + t * (w - 8f * density)
                            val y = baseY - sin(t * PI).toFloat() * arcH
                            if (i == 0) track.moveTo(x, y) else track.lineTo(x, y)
                            if (i <= litSteps) {
                                if (i == 0) lit.moveTo(x, y) else lit.lineTo(x, y)
                                orb = Offset(x, y)
                            }
                        }
                        drawPath(track, Color(255, 255, 255, 34), style = Stroke(2.4f * density, cap = StrokeCap.Round))
                        drawPath(
                            lit,
                            Brush.horizontalGradient(listOf(accent, accent2)),
                            style = Stroke(3.6f * density, cap = StrokeCap.Round),
                        )
                        drawCircle(accent.copy(alpha = 0.34f), 11f * density, orb)
                        drawCircle(Color.White, 4.8f * density, orb)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("00:00", fontSize = 10.sp, color = Color(180, 198, 224, 165))
                        Text("12:00", fontSize = 10.sp, color = Color(180, 198, 224, 165))
                        Text("24:00", fontSize = 10.sp, color = Color(180, 198, 224, 165))
                    }
                }
            }
        }
    }
}

@Composable
private fun BentoGlassCard(
    modifier: Modifier,
    accent: Color,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(22, 30, 50, 196), Color(10, 14, 28, 214)),
                ),
            )
            .border(
                width = 1.3.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(255, 255, 255, 128),
                        Color(255, 255, 255, 24),
                        accent.copy(alpha = 0.38f),
                    ),
                ),
                shape = shape,
            )
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        content()
    }
}
