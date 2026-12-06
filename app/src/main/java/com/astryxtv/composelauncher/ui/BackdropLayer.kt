package com.astryxtv.composelauncher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.astryxtv.composelauncher.model.ActiveModal
import com.astryxtv.composelauncher.model.WeatherScene
import com.astryxtv.composelauncher.render.ShaderWallpaperView
import com.astryxtv.composelauncher.render.WeatherFxOverlay
import com.astryxtv.composelauncher.state.LauncherViewModel
import kotlin.math.sin

@Composable
fun BackdropLayer(
    vm: LauncherViewModel,
    modifier: Modifier = Modifier,
) {
    val cfg = vm.config
    val scene = vm.activeScene()
    val motion = cfg.liveSkyMotion &&
        !cfg.lightweightMode &&
        (vm.modal == ActiveModal.None || vm.modal == ActiveModal.Theme)

    Box(modifier = modifier.fillMaxSize()) {
        val wp = vm.wallpaperBitmap
        when {
            scene.isProceduralShader() -> {
                ShaderWallpaperView(
                    scene = scene,
                    accent1 = cfg.accent(),
                    accent2 = cfg.accent2(),
                    animate = motion,
                    lightweight = cfg.lightweightMode,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            wp != null -> {
                if (scene == WeatherScene.LiveEarth) {
                    val screenH = LocalConfiguration.current.screenHeightDp.toFloat().coerceAtLeast(360f)
                    val globeDp = (screenH * 0.94f).dp
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(2, 4, 10)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = wp,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .size(globeDp)
                                .graphicsLayer {
                                    val driftX = if (motion) sin(vm.ambientFxTimeSec * 0.02f) * 4f else 0f
                                    translationX = driftX * density
                                    translationY = -6f * density
                                },
                        )
                    }
                } else {
                    // 1:1 unscaled crisp full-screen blit keeps Mali TV GPUs on the fast texture path
                    Image(
                        bitmap = wp,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            else -> {
                val (topC, botC) = when (scene) {
                    WeatherScene.ClearDay, WeatherScene.Auto, WeatherScene.LiveUkSat ->
                        Color(16, 46, 94) to Color(10, 18, 36)
                    WeatherScene.Golden -> Color(82, 44, 62) to Color(18, 16, 30)
                    WeatherScene.ClearNight, WeatherScene.LiveEarth -> Color(4, 8, 22) to Color(2, 4, 10)
                    WeatherScene.Cloudy, WeatherScene.Fog -> Color(30, 38, 52) to Color(12, 16, 24)
                    WeatherScene.Rain -> Color(18, 28, 46) to Color(8, 12, 22)
                    WeatherScene.Storm -> Color(16, 16, 34) to Color(6, 8, 16)
                    WeatherScene.Snow -> Color(28, 42, 66) to Color(12, 18, 30)
                    else -> Color(10, 16, 32) to Color(5, 8, 16)
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(topC, botC))),
                )
            }
        }

        // Auto Night Dimming (22:00 - 06:29)
        if (cfg.autoNightDim) {
            val mins = vm.currentHour * 60 + vm.currentMinute
            if (mins >= 22 * 60 || mins < 6 * 60 + 30) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(4, 6, 14, 72)),
                )
            }
        }

        // Real-time multi-layered 3D WeatherFX overlay
        val allowFx = vm.modal == ActiveModal.None || vm.modal == ActiveModal.Theme
        val fxTarget: Pair<WeatherScene, Boolean>? = if (allowFx) {
            val hasPhotoBackdrop = wp != null
            when (scene) {
                WeatherScene.ClearDay,
                WeatherScene.Golden,
                WeatherScene.ClearNight,
                WeatherScene.Cloudy,
                WeatherScene.Fog -> scene to hasPhotoBackdrop
                WeatherScene.Rain,
                WeatherScene.Storm,
                WeatherScene.Snow,
                WeatherScene.LiveEarth -> scene to false
                WeatherScene.LiveUkSat, WeatherScene.CustomLocal -> {
                    if (cfg.weatherFxOverlay) {
                        when (val ws = vm.weather?.scene) {
                            WeatherScene.Rain,
                            WeatherScene.Storm,
                            WeatherScene.Snow,
                            WeatherScene.Fog,
                            WeatherScene.Cloudy,
                            WeatherScene.Golden,
                            WeatherScene.ClearDay,
                            WeatherScene.ClearNight -> ws to true
                            else -> null
                        }
                    } else null
                }
                else -> null
            }
        } else null

        if (fxTarget != null) {
            val (fxScene, overlayOnly) = fxTarget
            val wind = vm.weather?.windKmh?.toFloat() ?: 16f
            val hum = vm.weather?.humidity?.toFloat() ?: 72f
            val fastScene = fxScene == WeatherScene.Rain || fxScene == WeatherScene.Storm || fxScene == WeatherScene.Snow
            WeatherFxOverlay(
                scene = fxScene,
                windKmh = wind,
                humidity = hum,
                motion = motion,
                lightweight = cfg.lightweightMode,
                overlayOnly = overlayOnly,
                timeProvider = if (!motion) {
                    { 0f }
                } else if (fastScene) {
                    { vm.timeSec }
                } else {
                    { vm.ambientFxTimeSec }
                },
            )
        }
    }
}
