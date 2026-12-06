package com.astryxtv.composelauncher.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.astryxtv.composelauncher.model.ActiveModal
import com.astryxtv.composelauncher.model.FocusTarget
import com.astryxtv.composelauncher.render.drawVectorWeatherIcon
import com.astryxtv.composelauncher.state.LauncherViewModel
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

@Composable
fun TopLeftClockPill(
    vm: LauncherViewModel,
    yOffset: Dp,
    modifier: Modifier = Modifier,
) {
    if (!vm.config.showHeader) return
    val accent = vm.config.accent()
    val dockFill = vm.config.dockFill()
    val showWeather = vm.config.showWeather
    val weatherFocused = showWeather && vm.modal == ActiveModal.None && vm.focus == FocusTarget.Weather
    val w = vm.weather
    val wCond = w?.condition ?: "Cloudy"
    val wTxt = if (showWeather) {
        if (w != null) "${vm.fmtTemp(w.tempC)} ${w.condition}" else "Weather"
    } else ""

    val fill = if (weatherFocused) accent.copy(alpha = 72f / 255f) else dockFill
    val borderCol = if (weatherFocused) accent else Color(255, 255, 255, 48)
    val borderW = if (weatherFocused) 1.8.dp else 1.0.dp
    val shape = RoundedCornerShape(22.dp)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .padding(start = 28.dp, top = yOffset)
            .clip(shape)
            .background(fill)
            .border(borderW, borderCol, shape)
            .then(
                if (showWeather) {
                    Modifier.clickable {
                        vm.focus = FocusTarget.Weather
                        vm.openModal(ActiveModal.Weather)
                    }
                } else Modifier,
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = vm.cachedTimeStr,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "·",
            fontSize = 11.sp,
            color = Color(170, 186, 212, 180),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = vm.cachedDateShort,
            fontSize = 10.5.sp,
            color = Color(215, 226, 244, 210),
        )
        if (showWeather) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = "·",
                fontSize = 11.sp,
                color = Color(170, 186, 212, 180),
            )
            Spacer(Modifier.width(6.dp))
            Canvas(modifier = Modifier.size(18.dp)) {
                inLogicalDp { wDp, hDp ->
                    val animT = if (!vm.config.lightweightMode && vm.config.liveSkyMotion && vm.modal == ActiveModal.None) {
                        vm.ambientFxTimeSec
                    } else 0f
                    drawVectorWeatherIcon(Offset(wDp * 0.5f, hDp * 0.5f), wCond, 0.72f, animT)
                }
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = wTxt,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }
    }
}

@Composable
fun TopRightDockPill(
    vm: LauncherViewModel,
    yOffset: Float,
    collapsedSz: Float,
    slotSz: Float,
    baseR: Float,
    dotOff: Float,
    cornerR: Float,
    expandedPadX: Float,
    expandedPadY: Float,
    modifier: Modifier = Modifier,
) {
    val accent = vm.config.accent()
    val dockFill = vm.config.dockFill()
    val lightweight = vm.config.lightweightMode
    val pillFocused = vm.modal == ActiveModal.None && vm.focus is FocusTarget.Dock
    val focusedPos = (vm.focus as? FocusTarget.Dock)?.pos ?: 0

    // Exact 2-substep C2-continuous damped spring matching rust/src/app.rs lines 3385-3397
    var springPos by remember { mutableFloatStateOf(0f) }
    var springVel by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(pillFocused) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                val dt = if (lastNs == 0L) 0.016f else ((ns - lastNs) / 1_000_000_000f).coerceIn(0f, 0.033f)
                lastNs = ns
                val target = if (pillFocused) 1f else 0f
                val stiffness = 210f
                val damping = if (pillFocused) 24.6f else 29.0f
                val subDt = dt * 0.5f
                repeat(2) {
                    val acc = (target - springPos) * stiffness - springVel * damping
                    springVel += acc * subDt
                    springPos += springVel * subDt
                }
                if (abs(target - springPos) < 0.0015f && abs(springVel) < 0.005f) {
                    springPos = target
                    springVel = 0f
                }
            }
            if (springPos == (if (pillFocused) 1f else 0f) && springVel == 0f) {
                break
            }
        }
    }

    val s = max(0f, springPos)
    val s01 = s.coerceIn(0f, 1f)
    val items = vm.dockItems()
    val n = items.size
    val gap = 4.0f
    val fullIconsW = n * slotSz + max(0, n - 1) * gap
    val collapsedW = collapsedSz + 12f
    val collapsedH = collapsedSz + 12f
    val expandedW = fullIconsW + expandedPadX * 2f
    val expandedH = slotSz + expandedPadY * 2f

    val animSlot by animateFloatAsState(
        targetValue = focusedPos.toFloat(),
        animationSpec = tween(durationMillis = if (s01 < 0.08f) 0 else 110),
        label = "dockHaloSlot",
    )

    val apSnap = vm.airPlayStatus
    val isCastingNow = vm.castPlayback.active || apSnap.audioActive || apSnap.videoActive || apSnap.photoActive
    val hasBadge = isCastingNow || vm.hasUpdateAvailable()

    val areaW = expandedW + 18f
    val areaH = expandedH + 12f
    val rightOffset = 28f - 6f
    val topOffset = yOffset - 6f

    // Individual focus ramps for icon lift
    val focusRamps = items.mapIndexed { pos, (actionId, _) ->
        val isFoc = vm.modal == ActiveModal.None && vm.focus == FocusTarget.Dock(pos)
        val r by animateFloatAsState(
            targetValue = if (isFoc) 1f else 0f,
            animationSpec = tween(120),
            label = "dockBtn_$actionId",
        )
        r
    }

    Box(
        modifier = modifier
            .padding(top = topOffset.coerceAtLeast(0f).dp, end = rightOffset.coerceAtLeast(0f).dp)
            .size(width = areaW.dp, height = areaH.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            inLogicalDp { _, _ ->
                val needClock = !lightweight && vm.modal == ActiveModal.None
                val t = if (!needClock) 0f else if (s01 > 0.01f) vm.timeSec else vm.ambientFxTimeSec
                val pillRight = areaW - 6f
                val pillCy = 6f + expandedH * 0.5f
                val pillW = max(collapsedW, collapsedW + (expandedW - collapsedW) * s)
                val pillH = collapsedH + (expandedH - collapsedH) * s01
                val pillLeft = pillRight - pillW
                val pillTop = pillCy - pillH * 0.5f
                val collapsedCx = pillRight - collapsedW * 0.5f
                val iconsLeft = pillRight - expandedPadX - fullIconsW

                // Outer glow when expanding
                if (s01 > 0.02f) {
                    drawRoundRect(
                        color = accent.copy(alpha = (24f * s01) / 255f),
                        topLeft = Offset(pillLeft - 1.5f, pillTop - 1.5f),
                        size = Size(pillW + 3f, pillH + 3f),
                        cornerRadius = CornerRadius(cornerR + 1f, cornerR + 1f),
                        style = Stroke(width = 3.0f),
                    )
                }

                // Pill Glass Fill + Border
                drawRoundRect(
                    color = dockFill,
                    topLeft = Offset(pillLeft, pillTop),
                    size = Size(pillW, pillH),
                    cornerRadius = CornerRadius(cornerR, cornerR),
                )
                val borderCol = Color(
                    red = 1f + (accent.red - 1f) * s01,
                    green = 1f + (accent.green - 1f) * s01,
                    blue = 1f + (accent.blue - 1f) * s01,
                    alpha = (44f + 156f * s01) / 255f,
                )
                drawRoundRect(
                    color = borderCol,
                    topLeft = Offset(pillLeft, pillTop),
                    size = Size(pillW, pillH),
                    cornerRadius = CornerRadius(cornerR, cornerR),
                    style = Stroke(width = 1.0f + 0.6f * s01),
                )

                // 1. Collapsed ••• trigger
                val dotsAlphaFrac = (1f - (s01 / 0.32f).coerceIn(0f, 1f)).let { it * it }
                if (dotsAlphaFrac > 0.01f) {
                    val trigC = Offset(collapsedCx, pillCy)
                    drawCircle(
                        color = Color.White.copy(alpha = (18f * dotsAlphaFrac) / 255f),
                        radius = collapsedSz * 0.44f * (0.72f + 0.28f * dotsAlphaFrac),
                        center = trigC,
                    )
                    for (i in -1..1) {
                        val wave = if (lightweight) 0f else sin(t * 2.4f - i * 0.75f)
                        val dotPos = trigC + Offset(i * 4.5f, wave * 1.15f)
                        val dotR = 1.5f + if (lightweight) 0f else (wave * 0.5f + 0.5f) * 0.25f
                        drawCircle(
                            color = Color(220, 230, 245).copy(alpha = dotsAlphaFrac),
                            radius = dotR,
                            center = dotPos,
                        )
                    }
                    if (hasBadge) {
                        val badgeC = Offset(
                            trigC.x + collapsedSz * 0.5f - dotOff,
                            trigC.y - collapsedSz * 0.5f + dotOff,
                        )
                        val badgeCol = Color(52, 211, 153)
                        drawCircle(badgeCol.copy(alpha = dotsAlphaFrac), radius = 3.4f, center = badgeC)
                        if (!lightweight) {
                            val ringPhase = (t * 0.85f) - kotlin.math.floor(t * 0.85f)
                            val ringAlpha = (1f - ringPhase).let { it * it } * 0.65f * dotsAlphaFrac
                            if (ringAlpha > 0.02f) {
                                drawCircle(
                                    badgeCol.copy(alpha = ringAlpha),
                                    radius = 3.4f + ringPhase * 4.4f,
                                    center = badgeC,
                                    style = Stroke(width = 1.2f),
                                )
                            }
                        }
                    }
                }

                // 2. Fan-out icons + sliding focus halo
                if (s01 > 0.04f) {
                    val haloAlpha = ((s01 - 0.10f) / 0.45f).coerceIn(0f, 1f)
                    if (haloAlpha > 0.01f) {
                        val breath = if (pillFocused && !lightweight) sin(t * 2.6f) * 0.5f + 0.5f else 0f
                        val haloFinalCx = iconsLeft + animSlot * (slotSz + gap) + slotSz * 0.5f
                        val haloCx = collapsedCx + (haloFinalCx - collapsedCx) * s
                        val haloCenter = Offset(haloCx, pillCy - 1.4f * s01)
                        val haloR = (baseR + 1.8f + breath * 0.4f) * (0.78f + 0.22f * s01)
                        drawCircle(
                            color = accent.copy(alpha = (76f * haloAlpha) / 255f),
                            radius = haloR,
                            center = haloCenter,
                        )
                        drawCircle(
                            color = accent.copy(alpha = haloAlpha),
                            radius = haloR,
                            center = haloCenter,
                            style = Stroke(width = 1.8f),
                        )
                        val specR = (haloR - 1.8f).coerceAtLeast(1f)
                        val specBrush = Brush.linearGradient(
                            0.00f to Color.White.copy(alpha = (118f * haloAlpha) / 255f),
                            0.38f to Color.Transparent,
                            1.00f to Color.Transparent,
                            start = Offset(haloCenter.x - specR, haloCenter.y - specR),
                            end = Offset(haloCenter.x + specR, haloCenter.y + specR),
                        )
                        drawCircle(
                            brush = specBrush,
                            radius = specR,
                            center = haloCenter,
                            style = Stroke(width = 1.2f),
                        )
                    }

                    items.forEachIndexed { pos, (actionId, _) ->
                        val revIdx = max(0, n - 1 - pos).toFloat()
                        val delay = if (n > 1) (revIdx / (n - 1).toFloat()) * 0.22f else 0f
                        val rawA = ((s01 - delay) / max(0.15f, 0.55f - delay)).coerceIn(0f, 1f)
                        val itemAlpha = rawA * rawA * (3f - 2f * rawA)
                        if (itemAlpha <= 0.01f) return@forEachIndexed

                        val finalCx = iconsLeft + pos * (slotSz + gap) + slotSz * 0.5f
                        val curCx = collapsedCx + (finalCx - collapsedCx) * s
                        val focused = vm.modal == ActiveModal.None && vm.focus == FocusTarget.Dock(pos)
                        val focusAnim = focusRamps[pos]
                        val iconCenter = Offset(curCx, pillCy - focusAnim * 1.4f * s01)

                        val backingAlpha = (18f * itemAlpha * (1f - focusAnim * 0.85f)) / 255f
                        if (backingAlpha > 0.002f) {
                            drawCircle(
                                Color.White.copy(alpha = backingAlpha),
                                radius = baseR * (0.82f + 0.18f * itemAlpha),
                                center = iconCenter,
                            )
                        }

                        val baseIconColor = when {
                            actionId == 1 -> when {
                                vm.status.isVpnActive && focused -> Color(74, 222, 128)
                                vm.status.isVpnActive -> Color(52, 211, 153)
                                focused -> Color(252, 138, 138)
                                else -> Color(248, 113, 113)
                            }
                            actionId == 7 && !focused -> accent
                            actionId == 8 && isCastingNow -> Color(52, 211, 153)
                            focused -> Color.White
                            else -> Color(225, 232, 245)
                        }
                        drawDockIcon(iconCenter, actionId, baseIconColor.copy(alpha = baseIconColor.alpha * itemAlpha))

                        val dotBr = iconCenter + Offset(slotSz * 0.5f - dotOff, slotSz * 0.5f - dotOff)
                        val dotTr = iconCenter + Offset(slotSz * 0.5f - dotOff, -slotSz * 0.5f + dotOff)
                        when {
                            actionId == 0 -> {
                                val c = if (vm.status.isConnected) Color(52, 211, 153) else Color(248, 113, 113)
                                drawCircle(c.copy(alpha = itemAlpha), radius = 3.0f, center = dotBr)
                            }
                            actionId == 1 -> {
                                val c = if (vm.status.isVpnActive) Color(52, 211, 153) else Color(248, 113, 113)
                                drawCircle(c.copy(alpha = itemAlpha), radius = 3.0f, center = dotBr)
                            }
                            actionId == 6 && vm.hasUpdateAvailable() -> {
                                drawCircle(Color(52, 211, 153).copy(alpha = itemAlpha), radius = 3.6f, center = dotTr)
                            }
                            actionId == 8 -> {
                                val c = when {
                                    isCastingNow -> Color(52, 211, 153)
                                    vm.config.airplayEnabled || vm.castEnv.googleCastInstalled -> Color(56, 189, 248)
                                    else -> Color(148, 163, 184)
                                }
                                drawCircle(c.copy(alpha = itemAlpha), radius = 3.0f, center = dotBr)
                            }
                        }
                    }
                }

                // 3. Subtle top-rim specular light sweep
                if (s01 > 0.35f && !lightweight) {
                    val spanStart = pillLeft + cornerR
                    val spanEnd = pillRight - cornerR
                    val spanW = max(1f, spanEnd - spanStart)
                    val halfGlint = min(38f, spanW * 0.16f)
                    if (spanW > halfGlint * 2.2f) {
                        val sweepPhase = (t * 0.28f) - kotlin.math.floor(t * 0.28f)
                        val gx = spanStart + sweepPhase * spanW
                        val gx0 = max(spanStart, gx - halfGlint)
                        val gx1 = min(spanEnd, gx + halfGlint)
                        if (gx1 > gx0 + 2f) {
                            val mid = (gx0 + gx1) * 0.5f
                            val gy = pillTop + 0.8f
                            val alphaCore = (115f * s01 * (1f - abs(sweepPhase - 0.5f) * 2f).coerceIn(0.2f, 1f)) / 255f
                            val glintCol = Color.White.copy(alpha = alphaCore)
                            val fadeCol = Color.White.copy(alpha = alphaCore / 3f)
                            drawLine(fadeCol, Offset(gx0, gy), Offset(mid, gy), strokeWidth = 1.3f)
                            drawLine(glintCol, Offset(mid - halfGlint * 0.35f, gy), Offset(mid + halfGlint * 0.35f, gy), strokeWidth = 1.5f)
                            drawLine(fadeCol, Offset(mid, gy), Offset(gx1, gy), strokeWidth = 1.3f)
                        }
                    }
                }
            }
        }

        // Interactive hit target sized strictly to the visible pill (never steals touches in empty space)
        val hitW = if (pillFocused || s01 > 0.25f) expandedW else collapsedW
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 6.dp)
                .size(width = hitW.dp, height = expandedH.dp)
                .pointerInput(items, hitW) {
                    detectTapGestures { offset ->
                        val xDp = offset.x / density
                        val yDp = offset.y / density
                        val curS01 = max(0f, springPos).coerceIn(0f, 1f)
                        val cyLocal = expandedH * 0.5f
                        if (curS01 < 0.25f) {
                            vm.focus = FocusTarget.Dock(vm.settingsDockPos())
                            vm.markFocusChanged()
                        } else if (curS01 > 0.55f) {
                            val iconsLeft = hitW - expandedPadX - fullIconsW
                            items.forEachIndexed { pos, (actionId, _) ->
                                val cx = iconsLeft + pos * (slotSz + gap) + slotSz * 0.5f
                                if (abs(xDp - cx) <= slotSz * 0.5f && abs(yDp - cyLocal) <= slotSz * 0.55f) {
                                    vm.focus = FocusTarget.Dock(pos)
                                    vm.triggerDockAction(actionId)
                                    return@detectTapGestures
                                }
                            }
                        }
                    }
                },
        )
    }
}
