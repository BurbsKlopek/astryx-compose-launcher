package com.astryxtv.composelauncher.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import com.astryxtv.composelauncher.model.FocusAnimStyle
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

fun DrawScope.drawFocusEffects(
    center: Offset,
    radius: Float,
    focused: Boolean,
    focusAnim: FocusAnimStyle,
    lightweight: Boolean,
    accent: Color,
    focusElapsedSec: Float,
    timeSec: Float,
) {
    if (!focused || lightweight) return
    when (focusAnim) {
        FocusAnimStyle.KineticRipple -> {
            if (focusElapsedSec in 0f..0.36f) {
                val frac = (focusElapsedSec / 0.36f).coerceIn(0f, 1f)
                val ease = 1f - (1f - frac).pow(3)
                val r = radius + 2.0f + ease * 18.0f
                val alpha = (1f - frac) * (210f / 255f)
                drawCircle(
                    color = accent.copy(alpha = alpha.coerceIn(0f, 1f)),
                    radius = r,
                    center = center,
                    style = Stroke(width = 2.4f * (1f - frac * 0.5f)),
                )
            }
        }
        FocusAnimStyle.AmbientGlow -> {
            drawCircle(accent.copy(alpha = 22f / 255f), radius = radius * 1.55f, center = center)
            drawCircle(accent.copy(alpha = 38f / 255f), radius = radius * 1.34f, center = center)
            drawCircle(accent.copy(alpha = 58f / 255f), radius = radius * 1.16f, center = center)
        }
        FocusAnimStyle.BreathingHalo -> {
            val wave = sin(timeSec * 3.2f) * 0.5f + 0.5f
            val r = radius + 4.0f + wave * 5.0f
            val alpha = (70f + wave * 110f) / 255f
            drawCircle(
                color = accent.copy(alpha = alpha.coerceIn(0f, 1f)),
                radius = r,
                center = center,
                style = Stroke(width = 2.2f),
            )
        }
        FocusAnimStyle.MagneticWave, FocusAnimStyle.Minimal -> Unit
    }
}

fun restingFocusMotion(
    focused: Boolean,
    focusT: Float,
    focusAnim: FocusAnimStyle,
    lightweight: Boolean,
    timeSec: Float,
): Pair<Float, Float> {
    if (!focused || focusT < 0.01f || lightweight || focusAnim == FocusAnimStyle.Minimal) {
        return 0f to 0f
    }
    val wave = sin(timeSec * 2.1f)
    val floatY = wave * 2.4f * focusT
    val breath = (wave * 0.5f + 0.5f) * focusT
    return floatY to breath
}

fun DrawScope.drawRestingFocusOverlay(
    center: Offset,
    radius: Float,
    focused: Boolean,
    focusT: Float,
    focusAnim: FocusAnimStyle,
    lightweight: Boolean,
    accent: Color,
    timeSec: Float,
) {
    if (!focused || focusT < 0.01f || lightweight || focusAnim == FocusAnimStyle.Minimal) {
        return
    }
    val baseDeg = (timeSec * 1.45f) * (180f / PI.toFloat())
    val rimR = radius + 0.4f
    val headCol = Color(
        red = accent.red * 0.25f + 0.75f,
        green = accent.green * 0.25f + 0.75f,
        blue = accent.blue * 0.25f + 0.75f,
        alpha = (0.92f * focusT).coerceIn(0f, 1f),
    )
    val midCol = accent.copy(alpha = (0.58f * focusT).coerceIn(0f, 1f))
    val oppCol = Color.White.copy(alpha = (0.36f * focusT).coerceIn(0f, 1f))
    val cometBrush = Brush.sweepGradient(
        0.00f to Color.Transparent,
        0.30f to Color.Transparent,
        0.43f to midCol,
        0.50f to headCol,
        0.525f to Color.Transparent,
        0.88f to Color.Transparent,
        0.97f to oppCol,
        1.00f to Color.Transparent,
        center = center,
    )
    // Hardware analytical stroked circle (0 SW Path Mask uploads per frame)
    withTransform({ rotate(degrees = baseDeg, pivot = center) }) {
        drawCircle(
            brush = cometBrush,
            radius = rimR,
            center = center,
            style = Stroke(width = 2.6f * focusT),
        )
    }
}
