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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.astryxtv.composelauncher.model.ScreensaverStyle
import com.astryxtv.composelauncher.state.LauncherViewModel
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun AmbientScreensaver(
    vm: LauncherViewModel,
    modifier: Modifier = Modifier,
) {
    val timeStr = vm.cachedTimeStr
    val dateStr = vm.cachedDateStr
    val accent = vm.config.accent()
    val accent2 = vm.config.accent2()
    val wLine = vm.weather?.let { "${vm.fmtTemp(it.tempC)}  ·  ${it.condition}" }.orEmpty()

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
                alpha = 0.72f
            },
            contentAlignment = Alignment.Center,
        ) {
        when (vm.config.screensaverStyle) {
            ScreensaverStyle.Classic -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = timeStr,
                        fontSize = 92.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(255, 255, 255, 238),
                    )
                    Text(
                        text = dateStr,
                        fontSize = 20.sp,
                        color = Color(215, 228, 246, 200),
                    )
                    if (wLine.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = wLine,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = accent,
                        )
                    }
                }
            }
            ScreensaverStyle.GlassCard -> {
                val shape = RoundedCornerShape(28.dp)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(shape)
                        .background(Color(10, 14, 26, 188))
                        .border(1.5.dp, accent.copy(alpha = 145f / 255f), shape)
                        .padding(horizontal = 48.dp, vertical = 34.dp),
                ) {
                    Text(
                        text = timeStr,
                        fontSize = 84.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .size(width = 110.dp, height = 2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(accent),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = dateStr,
                        fontSize = 18.5.sp,
                        color = Color(208, 220, 240),
                    )
                    if (wLine.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = wLine,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = accent,
                        )
                    }
                }
            }
            ScreensaverStyle.MinimalClock -> {
                Text(
                    text = timeStr,
                    fontSize = 118.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(255, 255, 255, 242),
                )
            }
            ScreensaverStyle.EditorialSplit -> {
                val shape = RoundedCornerShape(24.dp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                    modifier = Modifier
                        .clip(shape)
                        .background(Color(8, 12, 22, 152))
                        .padding(horizontal = 36.dp, vertical = 24.dp),
                ) {
                    Text(
                        text = timeStr,
                        fontSize = 82.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Box(
                        modifier = Modifier
                            .size(width = 3.dp, height = 74.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(accent),
                    )
                    Column(verticalArrangement = Arrangement.Center) {
                        Text(
                            text = dateStr.uppercase(),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(226, 236, 250),
                        )
                        if (wLine.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = wLine,
                                fontSize = 16.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = accent,
                            )
                        }
                    }
                }
            }
            ScreensaverStyle.NeonRing -> {
                Box(
                    modifier = Modifier.size(290.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        inLogicalDp { w, h ->
                            val c = Offset(w * 0.5f, h * 0.5f)
                            val radius = 132f
                            drawCircle(Color(8, 12, 24, 178), radius = radius - 6f, center = c)
                            drawCircle(accent2.copy(alpha = 85f / 255f), radius = radius + 6f, center = c, style = Stroke(1.2f))
                            drawCircle(accent.copy(alpha = 205f / 255f), radius = radius, center = c, style = Stroke(2.6f))
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = timeStr,
                            fontSize = 58.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = vm.cachedDateShort,
                            fontSize = 15.5.sp,
                            color = Color(206, 220, 242),
                        )
                        if (wLine.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = wLine,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = accent,
                            )
                        }
                    }
                }
            }
        }
        }
    }
}
