package com.astryxtv.composelauncher

import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.astryxtv.composelauncher.platform.PlatformBridge
import com.astryxtv.composelauncher.state.LauncherViewModel
import com.astryxtv.composelauncher.ui.AmbientScreensaver
import com.astryxtv.composelauncher.ui.BackdropLayer
import com.astryxtv.composelauncher.ui.BottomStatusOverlays
import com.astryxtv.composelauncher.ui.HomeScreens
import com.astryxtv.composelauncher.ui.modals.AstryxModalsHost
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

class MainActivity : ComponentActivity() {
    private lateinit var bridge: PlatformBridge
    private lateinit var viewModel: LauncherViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        bridge = PlatformBridge(applicationContext)
        bridge.attachActivity(this)
        viewModel = LauncherViewModel(bridge)

        enterFullscreen()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                // Allow TV panel sleep/daydream during ambient screensaver for OLED protection
                LaunchedEffect(viewModel.ambientActive) {
                    if (viewModel.ambientActive) {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }
                AstryxComposeRoot(viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Returning from a video/app must reset the idle timer and exit screensaver
        // BEFORE unpausing housekeeping so stale idle time never triggers screensaver.
        viewModel.notifyUserActivity()
        viewModel.isPaused = false
        bridge.attachActivity(this)
        enterFullscreen()
        viewModel.refreshApps()
        viewModel.refreshStatus()
        viewModel.ensureWallpaper()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME) || intent.action == Intent.ACTION_MAIN) {
            viewModel.onHomePressed()
        } else {
            viewModel.notifyUserActivity()
        }
    }

    override fun onPause() {
        viewModel.isPaused = true
        super.onPause()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::viewModel.isInitialized) {
            viewModel.onTrimMemory(level)
        }
    }

    override fun onDestroy() {
        viewModel.shutdown()
        bridge.detachActivity(this)
        bridge.shutdown()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterFullscreen()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val isDown = event.action == KeyEvent.ACTION_DOWN
        val isUp = event.action == KeyEvent.ACTION_UP
        if (isDown || isUp) {
            if (viewModel.handleKeyEvent(event.keyCode, isDown, event.repeatCount)) {
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun enterFullscreen() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}

@Composable
fun AstryxComposeRoot(vm: LauncherViewModel) {
    // Low-overhead 250ms housekeeping loop (clock, toasts, web commands, ambient idle, polling)
    LaunchedEffect(vm) {
        while (true) {
            if (!vm.isPaused) {
                vm.tickHousekeeping()
            }
            delay(250L)
        }
    }

    // Demand-driven VSYNC animation clock: sleeps at 0 FPS when on static wallpaper/shader/ambient
    LaunchedEffect(vm) {
        snapshotFlow { vm.needsComposeAnimation() }
            .distinctUntilChanged()
            .collectLatest { animating ->
                if (animating) {
                    while (true) {
                        withFrameNanos {
                            if (!vm.isPaused) {
                                vm.tickAnimation()
                            }
                        }
                    }
                }
            }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Real-time GLSL Shader or WeatherFX / 4K Satellite Wallpaper backdrop
        BackdropLayer(vm)

        if (vm.ambientActive) {
            AmbientScreensaver(vm)
        } else {
            // Classic / Zenith Home layout
            HomeScreens(vm)

            // Bottom RAM chip, Cast status, Now Playing, Net/VPN pill & Toast
            BottomStatusOverlays(vm)

            // Active Modal Dialog / Cinema Ribbon Settings
            AstryxModalsHost(vm)
        }
    }
}
