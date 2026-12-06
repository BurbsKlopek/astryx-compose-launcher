package com.astryxtv.composelauncher.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.astryxtv.composelauncher.model.ActiveModal
import com.astryxtv.composelauncher.model.FocusTarget
import com.astryxtv.composelauncher.state.LauncherViewModel

@Composable
fun BottomStatusOverlays(
    vm: LauncherViewModel,
    modifier: Modifier = Modifier,
) {
    val accent = vm.config.accent()
    val ramFocused = vm.modal == ActiveModal.None && vm.focus == FocusTarget.RamPill
    val pillShape = RoundedCornerShape(14.dp)

    Box(modifier = modifier.fillMaxSize()) {
        // Bottom-left interactive RAM pill + Cast pill + Now Playing + Status indicators
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 24.dp, bottom = 12.dp),
        ) {
            // RAM Chip Icon Button
            Box(
                modifier = Modifier
                    .clip(pillShape)
                    .background(if (ramFocused) accent.copy(alpha = 88f / 255f) else Color(12, 16, 28, 175))
                    .border(
                        width = if (ramFocused) 2.dp else 1.dp,
                        color = if (ramFocused) accent else Color(255, 255, 255, 36),
                        shape = pillShape,
                    )
                    .clickable {
                        vm.focus = FocusTarget.RamPill
                        vm.clearRam()
                    }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            ) {
                Canvas(modifier = Modifier.size(20.dp)) {
                    inLogicalDp { w, h ->
                        drawSettingIcon(Offset(w * 0.5f, h * 0.5f), 101, if (ramFocused) Color.White else accent)
                    }
                }
            }

            // Live AirPlay / Cast Active Pill
            val ap = vm.airPlayStatus
            val pb = vm.castPlayback
            if (ap.audioActive || ap.videoActive || ap.photoActive || pb.active) {
                val castLbl = when {
                    ap.audioActive -> if (ap.nowPlayingTitle.isEmpty()) "AirPlay Audio Active" else "AirPlay · ${ap.nowPlayingTitle}"
                    ap.videoActive -> "AirPlay Video Active"
                    ap.photoActive -> "AirPlay Photo Active"
                    else -> "${pb.source} · ${pb.title}"
                }
                Box(
                    modifier = Modifier
                        .clip(pillShape)
                        .background(Color(16, 185, 129, 54))
                        .border(1.2.dp, Color(52, 211, 153), pillShape)
                        .clickable {
                            vm.bridge.refreshGoogleCastDiscovery()
                            vm.refreshCastEnv()
                            vm.openModal(ActiveModal.CastHub)
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(castLbl, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }

            // Live Now Playing Pill
            if (vm.config.showNowPlaying && vm.isMusicActive) {
                Box(
                    modifier = Modifier
                        .clip(pillShape)
                        .background(accent.copy(alpha = 58f / 255f))
                        .border(1.2.dp, accent, pillShape)
                        .clickable {
                            vm.bridge.mediaPlayPause()
                            vm.showToast("Toggled Play / Pause")
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("♫ Now Playing · Play/Pause", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }

            // Compact Live Network & VPN Icon Pill
            if (vm.config.showStatusPill) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(pillShape)
                        .background(Color(10, 14, 24, 155))
                        .border(1.dp, Color(255, 255, 255, 26), pillShape)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    val netC = if (vm.status.isConnected) Color(52, 211, 153) else Color(248, 113, 113)
                    Canvas(modifier = Modifier.size(20.dp)) {
                        inLogicalDp { w, h ->
                            val c = Offset(w * 0.5f, h * 0.5f)
                            drawDockIcon(c, 0, netC)
                            if (!vm.status.isConnected) {
                                drawLine(netC, c + Offset(-6f, 5.5f), c + Offset(6f, -5.5f), strokeWidth = 1.8f)
                            }
                        }
                    }
                    val vpnC = if (vm.status.isVpnActive) Color(52, 211, 153) else Color(248, 113, 113)
                    Canvas(modifier = Modifier.size(20.dp)) {
                        inLogicalDp { w, h ->
                            drawDockIcon(Offset(w * 0.5f, h * 0.5f), 1, vpnC)
                        }
                    }
                }
            }
        }

        // Floating Toast Notification (bottom-center)
        val toast = vm.toastMessage
        var lastToast by remember { mutableStateOf("") }
        if (toast != null) lastToast = toast
        AnimatedVisibility(
            visible = toast != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 26.dp),
        ) {
            if (lastToast.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(10, 14, 26, 226))
                        .border(1.2.dp, accent.copy(alpha = 0.78f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                ) {
                    Text(
                        text = lastToast,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                }
            }
        }
    }
}
