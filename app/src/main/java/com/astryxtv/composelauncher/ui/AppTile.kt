package com.astryxtv.composelauncher.ui

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.astryxtv.composelauncher.model.ActiveModal
import com.astryxtv.composelauncher.model.FocusAnimStyle
import com.astryxtv.composelauncher.model.FocusTarget
import com.astryxtv.composelauncher.model.TvAppInfo
import com.astryxtv.composelauncher.state.LauncherViewModel

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AstryxAppTile(
    vm: LauncherViewModel,
    app: TvAppInfo,
    target: FocusTarget,
    tileW: Float,
    iconD: Float,
    isZenith: Boolean = false,
    neighborLift: Float = 0f,
    showFavoriteBadge: Boolean = false,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(app.packageName) {
        vm.requestAppIcon(app.packageName)
    }

    val focused by remember(target) {
        derivedStateOf { vm.modal == ActiveModal.None && vm.focus == target }
    }
    val accent = vm.config.accent()
    val focusAnim = vm.config.focusAnim
    val lightweight = vm.config.lightweightMode
    val showLabels = vm.config.showLabels
    val focusT by animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = tween(durationMillis = 70),
        label = "tileFocus_${app.packageName}",
    )

    val tileH = if (showLabels) iconD + 44f else iconD + 24f
    val baseFrac = if (isZenith) 0.45f else 0.47f
    val baseRadius = iconD * baseFrac
    val baseCenterY = iconD * 0.5f + 12f
    val bmp by remember(app.packageName) {
        derivedStateOf { vm.iconCache[app.packageName] }
    }
    val displayLbl = remember(app.packageName, app.label, vm.config.customLabels) {
        val raw = vm.displayLabel(app)
        val maxChars = if (isZenith) 12 else 14
        if (raw.length > maxChars) raw.take(maxChars - 1) + "…" else raw
    }

    Box(
        modifier = modifier
            .size(width = tileW.dp, height = tileH.dp)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {
                    vm.focus = target
                    vm.launchApp(app.packageName)
                },
                onLongClick = {
                    vm.focus = target
                    vm.openModal(ActiveModal.AppContext(app.packageName))
                },
            )
            // Grounded drop shadow, frosted glass outer halo & focus effects (draw-phase only)
            .drawBehind {
                inLogicalDp { wDp, _ ->
                    val cx = wDp * 0.5f
                    val isAnim = focused || focusT > 0.01f
                    val needTime = isAnim && !lightweight && focusAnim != FocusAnimStyle.Minimal
                    val tSec = if (needTime) vm.timeSec else 0f
                    val (floatY, breath) = if (isAnim) {
                        restingFocusMotion(focused, focusT, focusAnim, lightweight, tSec)
                    } else {
                        0f to 0f
                    }
                    val liftY = if (isZenith) {
                        -focusT * 4.5f - neighborLift * 2f - floatY
                    } else {
                        -focusT * 3.0f - floatY
                    }
                    val cy = baseCenterY + liftY
                    val radius = if (isZenith) {
                        iconD * (0.45f + focusT * 0.072f + neighborLift * 0.03f + breath * 0.008f)
                    } else {
                        iconD * (0.47f + focusT * 0.060f + breath * 0.008f)
                    }
                    val center = Offset(cx, cy)

                    // Grounded soft drop shadow so floating icons pop cleanly off any wallpaper
                    val shAlpha = ((105f + focusT * 42f - breath * 14f) / 255f).coerceIn(0f, 1f)
                    val shBaseY = baseCenterY - focusT * 2.0f
                    drawCircle(
                        color = Color.Black.copy(alpha = shAlpha),
                        radius = radius + 3.0f + breath * 1.6f,
                        center = Offset(cx, shBaseY + 5.0f + focusT * 2.5f),
                    )

                    // Soft frosted-glass outer bezel cushion around every circular icon
                    drawCircle(
                        color = Color.White.copy(alpha = if (focused) 0.16f else 0.12f),
                        radius = radius + 3.6f,
                        center = center,
                    )

                    // Vibrant focus glow + breathing aura
                    if (focusT > 0.01f) {
                        if (breath > 0.01f) {
                            drawCircle(
                                color = accent.copy(alpha = (breath * 40f / 255f).coerceIn(0f, 1f)),
                                radius = radius + 11.0f + breath * 3.8f,
                                center = center,
                            )
                        }
                        drawCircle(
                            color = accent.copy(alpha = ((focusT * 78f + breath * 22f) / 255f).coerceIn(0f, 1f)),
                            radius = radius + 7.0f * focusT + breath * 1.6f,
                            center = center,
                        )
                    }

                    if (isAnim) {
                        val focusElapsed = (SystemClock.elapsedRealtime() - vm.focusChangedAtMs) / 1000f
                        drawFocusEffects(
                            center = center,
                            radius = radius + 3.0f,
                            focused = focused,
                            focusAnim = focusAnim,
                            lightweight = lightweight,
                            accent = accent,
                            focusElapsedSec = focusElapsed,
                            timeSec = tSec,
                        )
                    }

                    if (bmp == null) {
                        drawCircle(Color(36, 46, 68), radius = radius, center = center)
                    }
                }
            }
            // Crisp liquid-glass circular border around each icon + specular sheen + focused comet rim
            .drawWithContent {
                drawContent()
                inLogicalDp { wDp, _ ->
                    val cx = wDp * 0.5f
                    val isAnim = focused || focusT > 0.01f
                    val needTime = isAnim && !lightweight && focusAnim != FocusAnimStyle.Minimal
                    val tSec = if (needTime) vm.timeSec else 0f
                    val (floatY, breath) = if (isAnim) {
                        restingFocusMotion(focused, focusT, focusAnim, lightweight, tSec)
                    } else {
                        0f to 0f
                    }
                    val liftY = if (isZenith) {
                        -focusT * 4.5f - neighborLift * 2f - floatY
                    } else {
                        -focusT * 3.0f - floatY
                    }
                    val center = Offset(cx, baseCenterY + liftY)
                    val radius = if (isZenith) {
                        iconD * (0.45f + focusT * 0.072f + neighborLift * 0.03f + breath * 0.008f)
                    } else {
                        iconD * (0.47f + focusT * 0.060f + breath * 0.008f)
                    }
                    val glassOuterR = radius + 3.2f

                    if (focused) {
                        // Luminous outer liquid-glass border tinted with accent + crisp inner white glass bevel
                        drawCircle(
                            color = accent,
                            radius = glassOuterR,
                            center = center,
                            style = Stroke(width = 2.6f),
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.62f),
                            radius = radius + 0.4f,
                            center = center,
                            style = Stroke(width = 1.4f),
                        )
                        val sheen = Brush.linearGradient(
                            0.00f to Color.White.copy(alpha = 0.90f),
                            0.30f to Color.White.copy(alpha = 0.14f),
                            0.60f to Color.Transparent,
                            1.00f to Color.White.copy(alpha = 0.24f),
                            start = Offset(center.x - glassOuterR, center.y - glassOuterR),
                            end = Offset(center.x + glassOuterR, center.y + glassOuterR),
                        )
                        drawCircle(
                            brush = sheen,
                            radius = glassOuterR,
                            center = center,
                            style = Stroke(width = 1.6f),
                        )
                    } else {
                        // Sleek translucent frosted glass border ring around each circular icon
                        drawCircle(
                            color = Color.White.copy(alpha = 0.46f),
                            radius = glassOuterR,
                            center = center,
                            style = Stroke(width = 1.8f),
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.24f),
                            radius = radius + 0.3f,
                            center = center,
                            style = Stroke(width = 1.0f),
                        )
                        // Top-left bright glass specular catchlight + subtle bottom-right counter-reflection
                        val glassSheen = Brush.linearGradient(
                            0.00f to Color.White.copy(alpha = 0.86f),
                            0.30f to Color.White.copy(alpha = 0.14f),
                            0.62f to Color.Transparent,
                            1.00f to Color(200, 228, 255, 125),
                            start = Offset(center.x - glassOuterR, center.y - glassOuterR),
                            end = Offset(center.x + glassOuterR, center.y + glassOuterR),
                        )
                        drawCircle(
                            brush = glassSheen,
                            radius = glassOuterR,
                            center = center,
                            style = Stroke(width = 1.6f),
                        )
                    }

                    if (isAnim) {
                        drawRestingFocusOverlay(
                            center = center,
                            radius = glassOuterR,
                            focused = focused,
                            focusT = focusT,
                            focusAnim = focusAnim,
                            lightweight = lightweight,
                            accent = accent,
                            timeSec = tSec,
                        )
                    }

                    if (showFavoriteBadge) {
                        val badgeC = center + Offset(glassOuterR * 0.68f, -glassOuterR * 0.68f)
                        drawCircle(Color(16, 20, 32), radius = 6.2f, center = badgeC)
                        drawCircle(Color(250, 204, 21), radius = 4.4f, center = badgeC)
                    }
                }
            },
    ) {
        // Static-size circular icon box (1 cached CircleShape GPU mask total; scale/float purely in graphicsLayer!)
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = (baseCenterY - baseRadius).dp)
                .size((baseRadius * 2f).dp)
                .graphicsLayer {
                    val isAnim = focused || focusT > 0.01f
                    val needTime = isAnim && !lightweight && focusAnim != FocusAnimStyle.Minimal
                    val tSec = if (needTime) vm.timeSec else 0f
                    val (floatY, breath) = if (isAnim) {
                        restingFocusMotion(focused, focusT, focusAnim, lightweight, tSec)
                    } else {
                        0f to 0f
                    }
                    val targetRadius = if (isZenith) {
                        iconD * (0.45f + focusT * 0.072f + neighborLift * 0.03f + breath * 0.008f)
                    } else {
                        iconD * (0.47f + focusT * 0.060f + breath * 0.008f)
                    }
                    val scale = targetRadius / baseRadius
                    val liftY = if (isZenith) {
                        -focusT * 4.5f - neighborLift * 2f - floatY
                    } else {
                        -focusT * 3.0f - floatY
                    }
                    scaleX = scale
                    scaleY = scale
                    translationY = liftY * density
                }
                .clip(CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            val currentBmp = bmp
            if (currentBmp != null) {
                Image(
                    bitmap = currentBmp,
                    contentDescription = displayLbl,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = app.label.firstOrNull()?.uppercaseChar()?.toString() ?: "A",
                    fontSize = (baseRadius * 0.72f).sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
        }

        // Crisp floating app label with subtle shadow for readability over any sky/wallpaper
        if (showLabels) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = (baseCenterY + baseRadius + if (isZenith) 10f else 11f).dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = displayLbl,
                    fontSize = if (isZenith) (if (focused) 12f else 11f).sp else (if (focused) 13f else 12f).sp,
                    fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                    style = TextStyle(
                        color = if (focused) Color.White else Color(236, 242, 252, 235),
                        shadow = Shadow(
                            color = Color(0, 0, 0, 190),
                            offset = Offset(0f, 1.5f),
                            blurRadius = 1f,
                        ),
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
