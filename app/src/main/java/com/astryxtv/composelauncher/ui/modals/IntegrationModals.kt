package com.astryxtv.composelauncher.ui.modals

import android.view.KeyEvent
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.astryxtv.composelauncher.data.AIRPLAY_AUDIO_PORT
import com.astryxtv.composelauncher.data.GeminiClient
import com.astryxtv.composelauncher.data.QrCodeGenerator
import com.astryxtv.composelauncher.data.WEB_COMPANION_PORT
import com.astryxtv.composelauncher.model.AIRPLAY_NAME_PRESETS
import com.astryxtv.composelauncher.model.ActiveModal
import com.astryxtv.composelauncher.state.LauncherViewModel
import com.astryxtv.composelauncher.ui.GeminiVoiceOrb
import com.astryxtv.composelauncher.ui.QrCodeView
import com.astryxtv.composelauncher.ui.drawSettingIcon
import com.astryxtv.composelauncher.ui.inLogicalDp
import com.astryxtv.composelauncher.ui.settingIconColor

@Composable
fun GeminiVoiceOrbModal(vm: LauncherViewModel) {
    val accent = vm.config.accent()
    val hasKey = vm.config.geminiApiKey.trim().isNotEmpty()
    val listeningNow = vm.geminiListening
    val busyNow = vm.geminiBusy
    val isSpeaking = vm.geminiSpeaking

    fun toggleVoice() {
        when {
            !hasKey -> vm.openModal(ActiveModal.GeminiSettings)
            listeningNow -> vm.finishGeminiVoiceListen()
            isSpeaking -> {
                vm.bridge.stopSpeaking()
                vm.geminiSpeaking = false
                vm.startGeminiVoiceListen()
            }
            !busyNow -> vm.startGeminiVoiceListen()
        }
    }

    ModalDpadHandler(vm) { code ->
        when {
            isSelectKey(code) -> { toggleVoice(); true }
            else -> false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(4, 7, 16, 178))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                vm.closeModalStep()
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .width(580.dp)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            GeminiVoiceOrb(
                timeProvider = { vm.timeSec },
                accent = accent,
                accent2 = vm.config.accent2(),
                listening = listeningNow,
                thinking = busyNow,
                speaking = isSpeaking,
                audioLevel = vm.geminiAudioLevel,
                onClick = { toggleVoice() },
            )
            Spacer(Modifier.height(6.dp))
            val caption = when {
                !hasKey -> "Set Gemini API key in Settings → Gemini AI"
                listeningNow -> "Listening..."
                busyNow -> "Thinking..."
                isSpeaking -> "Speaking..."
                else -> "Press OK to Speak"
            }
            val captionCol = when {
                listeningNow -> Color(52, 211, 153)
                !hasKey -> Color(251, 191, 36)
                else -> accent
            }
            Text(caption, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = captionCol)

            if (vm.geminiReply.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(vm.geminiReply, fontSize = 16.sp, color = Color(240, 246, 255, 235))
            } else if (vm.a2uiFeedback.startsWith("Gemini error:")) {
                Spacer(Modifier.height(8.dp))
                Text(vm.a2uiFeedback, fontSize = 13.5.sp, color = Color(248, 113, 113))
            }
        }
    }
}

@Composable
fun GeminiSettingsModal(vm: LauncherViewModel) {
    val accent = vm.config.accent()
    val hasKey = vm.config.geminiApiKey.trim().isNotEmpty()
    val compHost = "http://${vm.localIp}:$WEB_COMPANION_PORT"

    fun runRow(idx: Int) {
        when (idx) {
            0 -> {
                vm.updateConfig { it.copy(geminiEnabled = !it.geminiEnabled) }
                if (!vm.config.geminiEnabled) vm.geminiReply = ""
                vm.showToast(if (vm.config.geminiEnabled) "Gemini AI ON" else "Gemini AI OFF")
            }
            1 -> {
                val nextM = GeminiClient.nextModel(vm.config.geminiModel)
                vm.updateConfig { it.copy(geminiModel = nextM) }
                vm.showToast("Gemini Model: $nextM")
            }
            2 -> vm.openModal(ActiveModal.PhoneCompanion)
            3 -> {
                val p = vm.geminiPrompt.trim()
                if (p.isNotEmpty()) {
                    vm.geminiTextMode = false
                    vm.openModal(ActiveModal.Gemini)
                    vm.askGeminiText(p)
                }
            }
            4 -> {
                val p = "Recommend 3 great movies or shows to watch tonight with a quick spoken pitch for each."
                vm.geminiPrompt = p
                vm.geminiTextMode = false
                vm.openModal(ActiveModal.Gemini)
                vm.askGeminiText(p)
            }
            5 -> {
                val p = "Give me a warm, concise evening TV briefing based on my current time, city, and weather."
                vm.geminiPrompt = p
                vm.geminiTextMode = false
                vm.openModal(ActiveModal.Gemini)
                vm.askGeminiText(p)
            }
            else -> {
                vm.clearCustomA2ui()
                vm.geminiReply = ""
            }
        }
    }

    ModalDpadHandler(vm) { code ->
        when {
            code == KeyEvent.KEYCODE_DPAD_DOWN -> { vm.modalFocus = (vm.modalFocus + 1).coerceAtMost(6); true }
            code == KeyEvent.KEYCODE_DPAD_UP -> {
                if (vm.modalFocus == 0) vm.modalCloseFocused = true else vm.modalFocus--
                true
            }
            isSelectKey(code) -> { runRow(vm.modalFocus); true }
            else -> false
        }
    }

    ModalShell(vm, "Gemini AI Settings  (Up/Down move · OK select)", 760.dp, 470.dp) {
        val rows = listOf(
            Triple("Gemini AI & Top-Bar Icon", if (vm.config.geminiEnabled) "ON" else "OFF", vm.config.geminiEnabled),
            Triple("Gemini Model", vm.config.geminiModel, true),
            Triple("API Key (via Phone Companion)", if (hasKey) "✓ Configured ›" else "Set at $compHost ›", hasKey),
            Triple("Send Text Prompt", if (vm.geminiBusy) "Thinking..." else "Send", false),
            Triple("Quick Voice: What to Watch", "Run", false),
            Triple("Quick Voice: Evening Briefing", "Run", false),
            Triple("Clear Chat & A2UI Surfaces", "Reset", false),
        )
        rows.forEachIndexed { idx, (label, valTxt, isOn) ->
            val focused = vm.modalFocus == idx
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.5.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (focused) accent.copy(alpha = 46f / 255f) else Color(255, 255, 255, 10))
                    .border(if (focused) 1.8.dp else 1.dp, if (focused) accent else Color(255, 255, 255, 20), RoundedCornerShape(10.dp))
                    .clickable { vm.modalFocus = idx; runRow(idx) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(label, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.weight(1f))
                ModalActionButton(valTxt, isOn, focused, accent) { vm.modalFocus = idx; runRow(idx) }
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = vm.geminiPrompt,
            onValueChange = { vm.geminiPrompt = it },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = accent,
                unfocusedBorderColor = Color(255, 255, 255, 36),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { vm.textFieldFocused = it.isFocused },
        )
    }
}

@Composable
fun A2uiModal(vm: LauncherViewModel) {
    val accent = vm.config.accent()
    fun triggerBtn(idx: Int) {
        when (idx) {
            0 -> {
                val p = vm.geminiPrompt.trim()
                if (p.isNotEmpty()) vm.askGeminiText(p)
            }
            1 -> {
                val p = vm.geminiPrompt.trim().ifEmpty { "Create a Tonight on TV dashboard shelf" }
                vm.askGeminiA2ui(p)
            }
            2 -> {
                val nextM = GeminiClient.nextModel(vm.config.geminiModel)
                vm.updateConfig { it.copy(geminiModel = nextM) }
                vm.a2uiFeedback = "Switched Gemini model to $nextM"
            }
            3 -> vm.applyA2uiJson()
            else -> {
                vm.clearCustomA2ui()
                vm.geminiReply = ""
            }
        }
    }

    ModalDpadHandler(vm) { code ->
        when {
            code == KeyEvent.KEYCODE_DPAD_LEFT -> { vm.modalFocus = (vm.modalFocus - 1).coerceAtLeast(0); true }
            code == KeyEvent.KEYCODE_DPAD_RIGHT -> { vm.modalFocus = (vm.modalFocus + 1).coerceAtMost(4); true }
            code == KeyEvent.KEYCODE_DPAD_UP -> { vm.modalCloseFocused = true; true }
            isSelectKey(code) -> { triggerBtn(vm.modalFocus); true }
            else -> false
        }
    }

    ModalShell(vm, "A2UI v1.0 & Gemini Live Surfaces", 780.dp, 470.dp) {
        Text(
            "Ask Gemini to generate custom TV A2UI shelves, or paste A2UI JSON messages directly.",
            fontSize = 12.5.sp,
            color = Color(195, 210, 234),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = vm.geminiPrompt,
            onValueChange = { vm.geminiPrompt = it },
            singleLine = true,
            label = { Text("Gemini Prompt", color = accent) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = accent,
                unfocusedBorderColor = Color(255, 255, 255, 36),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { vm.textFieldFocused = it.isFocused },
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModalActionButton("Ask Gemini", false, vm.modalFocus == 0, accent) { vm.modalFocus = 0; triggerBtn(0) }
            ModalActionButton("Generate A2UI", true, vm.modalFocus == 1, accent) { vm.modalFocus = 1; triggerBtn(1) }
            ModalActionButton(vm.config.geminiModel, false, vm.modalFocus == 2, accent) { vm.modalFocus = 2; triggerBtn(2) }
            ModalActionButton("Apply JSON", false, vm.modalFocus == 3, accent) { vm.modalFocus = 3; triggerBtn(3) }
            ModalActionButton("Clear", false, vm.modalFocus == 4, accent) { vm.modalFocus = 4; triggerBtn(4) }
        }
        if (vm.a2uiFeedback.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(vm.a2uiFeedback, fontSize = 12.sp, color = accent)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = vm.a2uiInput,
            onValueChange = { vm.a2uiInput = it },
            maxLines = 6,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = accent,
                unfocusedBorderColor = Color(255, 255, 255, 36),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { vm.textFieldFocused = it.isFocused },
        )
    }
}

@Composable
fun CastHubModal(vm: LauncherViewModel) {
    val accent = vm.config.accent()
    val ap = vm.airPlayStatus
    val pb = vm.castPlayback
    val env = vm.castEnv
    val isCastingNow = pb.active || ap.audioActive || ap.videoActive || ap.photoActive
    @Suppress("UNUSED_VARIABLE")
    val compRev = vm.companionStateRevision
    val compOn = vm.config.webCompanionEnabled && vm.companionRunning
    val castUrl = if (compOn) vm.companionUrl("#cast") else ""
    val qrMatrix = remember(compOn, castUrl) {
        if (compOn && castUrl.isNotEmpty()) QrCodeGenerator.encode(castUrl) else null
    }
    val thirdPartyFirst = env.thirdPartyCastApps.firstOrNull()

    fun runRow(idx: Int) {
        when (idx) {
            0 -> {
                vm.updateConfig { it.copy(airplayEnabled = !it.airplayEnabled) }
                vm.startOrStopNetworkServices()
                vm.showToast(if (vm.config.airplayEnabled) "AirPlay ON (${vm.config.airplayName})" else "AirPlay Receiver OFF")
            }
            1 -> {
                val curIdx = AIRPLAY_NAME_PRESETS.indexOf(vm.config.airplayName)
                val next = AIRPLAY_NAME_PRESETS[(curIdx + 1) % AIRPLAY_NAME_PRESETS.size]
                vm.updateConfig { it.copy(airplayName = next) }
                vm.startOrStopNetworkServices()
                vm.showToast("AirPlay Name: $next")
            }
            2 -> when (vm.bridge.openGoogleCast()) {
                "LAUNCHED" -> vm.showToast("Opened Google Cast")
                "OPENED_SETTINGS" -> vm.showToast("Opened Android TV Cast Settings")
                else -> vm.showToast("Google Cast built-in not installed — opened Cast Settings")
            }
            3 -> if (thirdPartyFirst != null) {
                vm.closeModalStep()
                vm.launchApp(thirdPartyFirst.packageName)
            } else {
                vm.bridge.openCastSettings()
            }
            4 -> if (isCastingNow) {
                vm.bridge.castStop()
                vm.airPlay.stopActiveAudioSession()
                vm.bridge.airPlayAudioStop()
                vm.refreshCastEnv()
                vm.showToast("Stopped Cast session")
            } else {
                vm.bridge.refreshGoogleCastDiscovery()
                vm.refreshCastEnv()
                vm.showToast("Scanning Wi-Fi for Cast receivers...")
            }
            else -> vm.updateConfig { it.copy(castEnabled = !it.castEnabled) }
        }
    }

    ModalDpadHandler(vm) { code ->
        when {
            code == KeyEvent.KEYCODE_DPAD_DOWN -> { vm.modalFocus = (vm.modalFocus + 1).coerceAtMost(5); true }
            code == KeyEvent.KEYCODE_DPAD_UP -> {
                if (vm.modalFocus == 0) vm.modalCloseFocused = true else vm.modalFocus--
                true
            }
            code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT || isSelectKey(code) -> {
                runRow(vm.modalFocus); true
            }
            else -> false
        }
    }

    ModalShell(vm, "AirPlay & Google Cast  ·  Wireless Receiver Hub", 820.dp, 446.dp) {
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
            // Left column: 6 Interactive Glass Controls
            Column(modifier = Modifier.width(430.dp)) {
                val row3Title = thirdPartyFirst?.let { "Launch ${it.label}" } ?: "Android TV Cast Settings"
                val row3Sub = if (thirdPartyFirst != null) "Open installed AirPlay/Mirroring receiver app" else "Open system Cast & Google Cast receiver settings"
                val row3Val = if (thirdPartyFirst != null) "Open ›" else "Settings ›"
                val row4Title = if (isCastingNow) "Stop Active Cast" else "Rescan LAN Cast Devices"
                val row4Sub = if (isCastingNow) "End current AirPlay / Web Cast media session" else "Discover Google Cast receivers on your Wi-Fi"
                val row4Val = if (isCastingNow) "Stop" else "Scan"

                data class CastRow(val t: String, val s: String, val v: String, val ic: Int)
                val rows = listOf(
                    CastRow("AirPlay Receiver", "Classic AirPlay 1 Audio (:$AIRPLAY_AUDIO_PORT) · iPhone/iPad/Mac Music & Audio", if (vm.config.airplayEnabled) "ON · :$AIRPLAY_AUDIO_PORT" else "OFF", 16),
                    CastRow("AirPlay Device Name", "Press OK to cycle the name shown on iPhone / iPad / Mac", vm.config.airplayName, 100),
                    CastRow(
                        "Google Cast Built-In",
                        if (env.googleCastInstalled) "${env.googleCastStatus} · v${env.googleCastVersion.ifEmpty { "system" }}" else "System Chromecast receiver not detected",
                        if (env.googleCastInstalled) "Ready · ${env.googleCastFriendlyName}" else "Not Installed",
                        202,
                    ),
                    CastRow(row3Title, row3Sub, row3Val, 201),
                    CastRow(row4Title, row4Sub, row4Val, 7),
                    CastRow("Top-Bar Cast Icon", "Show the AirPlay & Cast shortcut in the home top bar", if (vm.config.castEnabled) "ON" else "OFF", 0),
                )

                rows.forEachIndexed { idx, row ->
                    val focused = vm.modalFocus == idx
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.5.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (focused) accent.copy(alpha = 48f / 255f) else Color(255, 255, 255, 10))
                            .border(if (focused) 1.8.dp else 1.dp, if (focused) accent else Color(255, 255, 255, 18), RoundedCornerShape(11.dp))
                            .clickable { vm.modalFocus = idx; runRow(idx) }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Box(modifier = Modifier.size(24.dp).clip(CircleShape).background(Color(255, 255, 255, if (focused) 32 else 16)), contentAlignment = Alignment.Center) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                inLogicalDp { cw, ch -> drawSettingIcon(Offset(cw * 0.5f, ch * 0.5f), row.ic, settingIconColor(row.ic)) }
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(row.t, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            Text(row.s, fontSize = 10.sp, color = Color(172, 188, 214), maxLines = 1)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(accent.copy(alpha = if (focused) 95f / 255f else 38f / 255f))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(row.v, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }
                }
            }

            // Right column: Live Receiver Cards + Instant Web Cast QR
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val apBadgeTxt = when {
                    ap.audioActive || ap.videoActive || ap.photoActive -> "PLAYING"
                    vm.config.airplayEnabled && ap.running -> "LISTENING"
                    else -> "OFF"
                }
                val apBadgeCol = when {
                    ap.audioActive || ap.videoActive || ap.photoActive -> Color(52, 211, 153)
                    vm.config.airplayEnabled -> Color(56, 189, 248)
                    else -> Color(148, 163, 184)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(255, 255, 255, 11))
                        .border(1.dp, Color(255, 255, 255, 24), RoundedCornerShape(12.dp))
                        .padding(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("AirPlay Receiver", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
                        Box(modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(apBadgeCol.copy(alpha = 40f / 255f)).padding(horizontal = 7.dp, vertical = 2.dp)) {
                            Text(apBadgeTxt, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = apBadgeCol)
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    val apDetail = when {
                        ap.nowPlayingTitle.isNotEmpty() -> if (ap.nowPlayingArtist.isEmpty()) "Now: ${ap.nowPlayingTitle}" else "Now: ${ap.nowPlayingTitle} · ${ap.nowPlayingArtist}"
                        pb.active -> "${pb.source}: ${pb.title}"
                        vm.config.airplayEnabled -> "\"${vm.config.airplayName}\" · Audio :$AIRPLAY_AUDIO_PORT · Web :$WEB_COMPANION_PORT\n${ap.lastEvent.ifEmpty { "Ready for Apple AirPlay Audio" }}"
                        else -> "Receiver disabled — press OK on row 1 to enable"
                    }
                    Text(apDetail, fontSize = 10.5.sp, color = Color(186, 202, 226))
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(255, 255, 255, 11))
                        .border(1.dp, Color(255, 255, 255, 24), RoundedCornerShape(12.dp))
                        .padding(10.dp),
                ) {
                    Text(
                        if (env.discoveredCastDevices.isEmpty()) "No external LAN Cast receivers discovered yet"
                        else "LAN Cast Devices (${env.discoveredCastDevices.size}): " + env.discoveredCastDevices.joinToString(", ") { it.name },
                        fontSize = 11.sp,
                        color = Color(186, 202, 226),
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(255, 255, 255, 11))
                        .border(1.dp, Color(255, 255, 255, 24), RoundedCornerShape(12.dp))
                        .padding(10.dp),
                ) {
                    if (qrMatrix != null) {
                        QrCodeView(qrMatrix, sizeDp = 96.dp)
                        Column {
                            Text("Phone Web Cast QR", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            Text("Scan to cast 4K MP4/WebM HTTPS URLs or photos straight from your phone browser.", fontSize = 10.sp, color = Color(178, 196, 222))
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(96.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(24, 30, 44)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("QR\nOFF", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(148, 163, 184))
                        }
                        Column {
                            Text("Phone Web Cast QR", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            Text("Enable Phone Companion in Settings to cast via QR.", fontSize = 10.sp, color = Color(178, 196, 222))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PhoneCompanionModal(vm: LauncherViewModel) {
    @Suppress("UNUSED_VARIABLE")
    val compRev = vm.companionStateRevision
    val accent = vm.config.accent()
    val isOn = vm.config.webCompanionEnabled && vm.companionRunning
    val url = if (isOn) vm.companionUrl() else "http://${vm.localIp}:$WEB_COMPANION_PORT"
    val tok = if (isOn) vm.webCompanion.token() else ""
    val qrMatrix = remember(isOn, url) { if (isOn) QrCodeGenerator.encode(url) else null }

    fun handleAction(btnIdx: Int) {
        if (btnIdx == 0) {
            vm.updateConfig { it.copy(webCompanionEnabled = !it.webCompanionEnabled) }
            vm.startOrStopNetworkServices()
            vm.showToast(if (vm.config.webCompanionEnabled) "Phone Companion ON" else "Phone Companion OFF")
        } else {
            if (isOn) {
                vm.rotateCompanionToken()
            } else {
                vm.showToast("Turn ON Phone Companion first")
            }
        }
    }

    ModalDpadHandler(vm) { code ->
        when {
            code == KeyEvent.KEYCODE_DPAD_LEFT -> { vm.modalFocus = 0; true }
            code == KeyEvent.KEYCODE_DPAD_RIGHT -> { vm.modalFocus = 1; true }
            code == KeyEvent.KEYCODE_DPAD_UP -> { vm.modalCloseFocused = true; true }
            isSelectKey(code) -> { handleAction(vm.modalFocus); true }
            else -> false
        }
    }

    ModalShell(vm, "Phone Wi-Fi Companion  ·  Scan with Phone", 680.dp, 400.dp) {
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (isOn) Color.White else Color(24, 30, 44))
                    .border(2.dp, accent, RoundedCornerShape(16.dp))
                    .padding(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (qrMatrix != null) {
                    QrCodeView(qrMatrix, sizeDp = 186.dp)
                } else {
                    Box(modifier = Modifier.size(186.dp), contentAlignment = Alignment.Center) {
                        Text("Companion\nOFF", fontSize = 16.sp, color = Color(165, 180, 205))
                    }
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text("Control Your TV From Your Phone", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Scan the QR code on the same Wi-Fi to:\n• Search & set any Weather City worldwide\n• Upload custom 4K wallpapers from your gallery\n• Clear RAM, switch themes & toggle HUD Overlay\n• Download or restore full JSON settings backups",
                    fontSize = 12.5.sp,
                    color = Color(200, 214, 236),
                )
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 32f / 255f))
                        .border(1.dp, accent, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(url, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
                    if (tok.isNotEmpty()) {
                        Text("Pairing Token: $tok", fontSize = 10.5.sp, color = Color(186, 204, 230))
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ModalActionButton(if (isOn) "Turn OFF" else "Turn ON", isOn, vm.modalFocus == 0, accent) {
                        vm.modalFocus = 0; handleAction(0)
                    }
                    ModalActionButton("Rotate Token", false, vm.modalFocus == 1, accent) {
                        vm.modalFocus = 1; handleAction(1)
                    }
                }
            }
        }
    }
}
