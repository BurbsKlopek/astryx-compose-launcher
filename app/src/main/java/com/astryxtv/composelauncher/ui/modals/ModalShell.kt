package com.astryxtv.composelauncher.ui.modals

import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.astryxtv.composelauncher.model.ActiveModal
import com.astryxtv.composelauncher.state.LauncherViewModel
import com.astryxtv.composelauncher.ui.inLogicalDp
import kotlin.math.min

fun isSelectKey(keyCode: Int): Boolean =
    keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
        keyCode == KeyEvent.KEYCODE_ENTER ||
        keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
        keyCode == KeyEvent.KEYCODE_SPACE

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.scrollFocusedIntoView(focused: Boolean, key: Any? = Unit): Modifier {
    val requester = remember(key) { BringIntoViewRequester() }
    LaunchedEffect(focused) {
        if (focused) requester.bringIntoView()
    }
    return this.bringIntoViewRequester(requester)
}

@Composable
fun ModalDpadHandler(
    vm: LauncherViewModel,
    key: Any? = vm.modal,
    onKey: (keyCode: Int) -> Boolean,
) {
    val latestOnKey by rememberUpdatedState(onKey)
    DisposableEffect(key) {
        vm.registerModalKeyHandler { code ->
            if (vm.modalCloseFocused) {
                when {
                    isSelectKey(code) -> {
                        vm.closeModalStep()
                        return@registerModalKeyHandler true
                    }
                    code == KeyEvent.KEYCODE_DPAD_DOWN -> {
                        vm.modalCloseFocused = false
                        return@registerModalKeyHandler true
                    }
                    else -> return@registerModalKeyHandler true
                }
            }
            latestOnKey(code)
        }
        onDispose {
            vm.registerModalKeyHandler(null)
        }
    }
}

@Composable
fun ModalShell(
    vm: LauncherViewModel,
    title: String,
    width: Dp,
    height: Dp,
    scrollable: Boolean = true,
    body: @Composable ColumnScope.() -> Unit,
) {
    val accent = vm.config.accent()
    val fill = vm.config.modalFill()

    var popped by remember(vm.modal) { mutableStateOf(!vm.config.modalPopIn || vm.config.lightweightMode) }
    LaunchedEffect(vm.modal) { popped = true }
    val popScale by animateFloatAsState(
        targetValue = if (popped) 1f else 0.93f,
        animationSpec = tween(durationMillis = if (vm.config.modalPopIn && !vm.config.lightweightMode) 85 else 0),
        label = "modalPop",
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(4, 6, 14, 150))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                vm.closeModalStep()
            },
        contentAlignment = Alignment.Center,
    ) {
        val w = min(width.value, maxWidth.value - 48f).dp
        val h = min(height.value, maxHeight.value - 48f).dp
        val shape = RoundedCornerShape(22.dp)

        Column(
            modifier = Modifier
                .width(w)
                .heightIn(max = h)
                .graphicsLayer {
                    scaleX = popScale
                    scaleY = popScale
                }
                .clip(shape)
                .background(fill)
                .border(1.5.dp, Color(255, 255, 255, 52), shape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {} // absorb inside clicks
                .padding(20.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = title,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                val closeFocused = vm.modalCloseFocused
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (closeFocused) accent else Color(255, 255, 255, 22))
                        .border(
                            width = if (closeFocused) 2.dp else 1.dp,
                            color = if (closeFocused) Color.White else accent,
                            shape = CircleShape,
                        )
                        .clickable { vm.closeModalStep() },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        inLogicalDp { cw, ch ->
                            val c = Offset(cw * 0.5f, ch * 0.5f)
                            drawLine(Color.White, c + Offset(-4.5f, -4.5f), c + Offset(4.5f, 4.5f), strokeWidth = 2f, cap = StrokeCap.Round)
                            drawLine(Color.White, c + Offset(4.5f, -4.5f), c + Offset(-4.5f, 4.5f), strokeWidth = 2f, cap = StrokeCap.Round)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = Color(255, 255, 255, 28))
            Spacer(Modifier.height(10.dp))

            val scrollState = remember(vm.modal) { ScrollState(0) }
            LaunchedEffect(vm.modalCloseFocused) {
                if (scrollable && vm.modalCloseFocused) {
                    scrollState.animateScrollTo(0)
                }
            }
            Column(
                modifier = if (scrollable) {
                    Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(scrollState)
                } else {
                    Modifier.fillMaxWidth()
                },
                content = body,
            )
        }
    }
}

@Composable
fun ModalActionButton(
    label: String,
    selected: Boolean,
    focused: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val fill = when {
        focused -> accent.copy(alpha = 85f / 255f)
        selected -> accent.copy(alpha = 40f / 255f)
        else -> Color(255, 255, 255, 18)
    }
    val stroke = when {
        focused -> accent
        selected -> accent
        else -> Color(255, 255, 255, 32)
    }
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(fill)
            .border(if (focused) 2.dp else if (selected) 1.2.dp else 1.dp, stroke, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
    }
}

@Composable
fun AstryxTogglePill(
    isOn: Boolean,
    focused: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val animT by animateFloatAsState(
        targetValue = if (isOn) 1f else 0f,
        animationSpec = tween(durationMillis = 120),
        label = "togglePill",
    )
    Canvas(modifier = modifier.size(width = 44.dp, height = 24.dp)) {
        inLogicalDp { w, h ->
            val r = h * 0.5f
            val trackFill = if (isOn) {
                accent.copy(alpha = if (focused) 235f / 255f else 185f / 255f)
            } else {
                Color(255, 255, 255, if (focused) 52 else 32)
            }
            drawRoundRect(trackFill, Offset.Zero, Size(w, h), CornerRadius(r, r))
            val strokeCol = when {
                focused -> Color.White
                isOn -> Color(255, 255, 255, 75)
                else -> Color(255, 255, 255, 42)
            }
            drawRoundRect(
                color = strokeCol,
                topLeft = Offset.Zero,
                size = Size(w, h),
                cornerRadius = CornerRadius(r, r),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = if (focused) 1.3f else 1.0f),
            )
            val pad = 3.0f
            val thumbR = r - pad
            val cx = r + (w - r * 2f) * animT
            val cy = h * 0.5f
            drawCircle(Color(0, 0, 0, 75), radius = thumbR, center = Offset(cx, cy + 0.8f))
            drawCircle(Color.White, radius = thumbR, center = Offset(cx, cy))
        }
    }
}

@Composable
fun AstryxModalsHost(vm: LauncherViewModel) {
    when (val m = vm.modal) {
        ActiveModal.None -> Unit
        ActiveModal.Welcome -> WelcomeModal(vm)
        ActiveModal.Weather -> WeatherModal(vm)
        ActiveModal.Theme -> ThemeModal(vm)
        ActiveModal.Settings -> SettingsModal(vm)
        ActiveModal.Updater -> UpdaterModal(vm)
        ActiveModal.Overlay -> OverlayModal(vm)
        ActiveModal.Donate -> DonateModal(vm)
        ActiveModal.WeatherCity -> WeatherCityModal(vm)
        ActiveModal.Folders -> FoldersModal(vm)
        ActiveModal.PowerMenu -> PowerMenuModal(vm)
        ActiveModal.PhoneCompanion -> PhoneCompanionModal(vm)
        ActiveModal.Backup -> BackupModal(vm)
        ActiveModal.StartupOptions -> StartupOptionsModal(vm)
        ActiveModal.Search -> SearchModal(vm)
        is ActiveModal.AppContext -> AppContextModal(vm, m.packageName)
        is ActiveModal.RenameApp -> RenameAppModal(vm, m.packageName)
        ActiveModal.SettingsQuickMenu -> SettingsQuickMenuModal(vm)
        ActiveModal.CastHub -> CastHubModal(vm)
    }
}
