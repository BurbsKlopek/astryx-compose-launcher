package com.astryxtv.composelauncher.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.astryxtv.composelauncher.model.FocusAnimStyle
import com.astryxtv.composelauncher.model.FocusTarget
import com.astryxtv.composelauncher.model.LayoutStyle
import com.astryxtv.composelauncher.state.LauncherViewModel
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

@Composable
fun HomeScreens(
    vm: LauncherViewModel,
    modifier: Modifier = Modifier,
) {
    if (vm.config.layoutStyle == LayoutStyle.Zenith) {
        ZenithHomeScreen(vm, modifier)
    } else {
        ClassicHomeScreen(vm, modifier)
    }
}

@Composable
private fun ClassicHomeScreen(
    vm: LauncherViewModel,
    modifier: Modifier = Modifier,
) {
    val visible = vm.visibleApps
    val favs = vm.favoriteApps
    val iconD = vm.config.iconSize.px
    val tileW = iconD + 30f
    val tileH = if (vm.config.showLabels) iconD + 44f else iconD + 22f

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val screenW = maxWidth.value
        val screenH = maxHeight.value
        val availW = (screenW - 56f).coerceAtLeast(tileW)
        val cols = floor(availW / (tileW + 10f)).toInt().coerceIn(3, 10)
        SideEffect { vm.lastGridCols = cols }

        // Top-left clock + weather pill & Top-right animated quick dock pill
        TopLeftClockPill(
            vm = vm,
            yOffset = 14.dp,
            modifier = Modifier.align(Alignment.TopStart),
        )
        if (vm.config.showHeader) {
            TopRightDockPill(
                vm = vm,
                yOffset = 14f,
                collapsedSz = 34f,
                slotSz = 38f,
                baseR = 15.5f,
                dotOff = 5f,
                cornerR = 22f,
                expandedPadX = 10f,
                expandedPadY = 6f,
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }

        val favRows = remember(favs, cols) { favs.chunked(cols) }
        val appRows = remember(visible, cols) { visible.chunked(cols) }
        val hasA2ui = remember(vm.a2uiRevision) { vm.a2ui.surfaces.isNotEmpty() }
        val a2uiOffset = if (hasA2ui) 1 else 0
        val listState = rememberLazyListState()

        val focusedRowIndex = when (val f = vm.focus) {
            is FocusTarget.Fav -> if (favRows.isNotEmpty()) a2uiOffset + 1 + (f.index / cols).coerceIn(0, favRows.lastIndex) else null
            is FocusTarget.App -> {
                val offset = a2uiOffset + if (favRows.isNotEmpty()) 1 + favRows.size else 0
                if (appRows.isNotEmpty()) offset + (f.index / cols).coerceIn(0, appRows.lastIndex) else null
            }
            else -> null
        }

        LaunchedEffect(focusedRowIndex, vm.focusChangedTick) {
            if (focusedRowIndex != null) {
                listState.animateScrollToItem(focusedRowIndex)
            }
        }

        val maxGridH = (screenH - 136f).coerceAtLeast(tileH + 20f)
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = 8.dp)
                .widthIn(max = availW.dp)
                .heightIn(max = maxGridH.dp),
        ) {
            if (visible.isEmpty() && favs.isEmpty()) {
                Text(
                    text = "Loading installed Android TV apps...",
                    fontSize = 15.sp,
                    color = Color(200, 214, 235),
                    modifier = Modifier.padding(24.dp),
                )
            } else {
                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (hasA2ui) {
                        item(key = "a2ui") {
                            A2uiSurfacesSection(vm)
                        }
                    }
                    if (favRows.isNotEmpty()) {
                        item(key = "fav_hdr") {
                            Text(
                                text = "PINNED FAVORITES",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(230, 238, 250, 220),
                            )
                        }
                        itemsIndexed(
                            items = favRows,
                            key = { rIdx, _ -> "fav_row_$rIdx" },
                        ) { rIdx, chunk ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                chunk.forEachIndexed { cIdx, app ->
                                    val idx = rIdx * cols + cIdx
                                    AstryxAppTile(
                                        vm = vm,
                                        app = app,
                                        target = FocusTarget.Fav(idx),
                                        tileW = tileW,
                                        iconD = iconD,
                                        isZenith = false,
                                    )
                                }
                            }
                        }
                    }
                    itemsIndexed(
                        items = appRows,
                        key = { rIdx, _ -> "app_row_$rIdx" },
                    ) { rIdx, chunk ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            chunk.forEachIndexed { cIdx, app ->
                                val idx = rIdx * cols + cIdx
                                AstryxAppTile(
                                    vm = vm,
                                    app = app,
                                    target = FocusTarget.App(idx),
                                    tileW = tileW,
                                    iconD = iconD,
                                    isZenith = false,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZenithHomeScreen(
    vm: LauncherViewModel,
    modifier: Modifier = Modifier,
) {
    val visible = vm.visibleApps
    val hasA2ui = remember(vm.a2uiRevision) { vm.a2ui.surfaces.isNotEmpty() }
    val iconD = (vm.config.iconSize.px * 0.94f).coerceIn(60f, 82f)
    val slotW = iconD + 30f
    val slotH = if (vm.config.showLabels) iconD + 44f else iconD + 24f
    val gapDp = 8f
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val screenW = maxWidth.value
        val stripMaxW = (screenW - 56f).coerceAtLeast(320f)

        // 1. Top-Left Clock + Weather Pill & Top-Right Quick Dock Pill
        if (vm.config.showHeader) {
            TopLeftClockPill(
                vm = vm,
                yOffset = 18.dp,
                modifier = Modifier.align(Alignment.TopStart),
            )
            TopRightDockPill(
                vm = vm,
                yOffset = 18f,
                collapsedSz = 32f,
                slotSz = 36f,
                baseR = 14.5f,
                dotOff = 4.5f,
                cornerR = 26f,
                expandedPadX = 12f,
                expandedPadY = 8f,
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }

        // Optional A2UI Surfaces in center-top horizon
        if (hasA2ui) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 74.dp)
                    .heightIn(max = 180.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                A2uiSurfacesSection(vm)
            }
        }

        // 2. Vertically Centered Floating App Icons (no spotlight title & no outer pill box)
        val focusedIdx = (vm.focus as? FocusTarget.App)?.index?.takeIf { it in visible.indices }
        val listState = rememberLazyListState()

        LaunchedEffect(focusedIdx, vm.focusChangedTick) {
            if (focusedIdx != null) {
                val info = listState.layoutInfo
                val viewportW = info.viewportEndOffset - info.viewportStartOffset
                val itemPx = info.visibleItemsInfo.firstOrNull()?.size
                    ?: with(density) { slotW.dp.toPx() }.roundToInt()
                val centerOffset = -((viewportW - itemPx) / 2).coerceAtLeast(0)
                listState.animateScrollToItem(focusedIdx, centerOffset)
            }
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.align(Alignment.Center),
        ) {
            if (visible.isEmpty()) {
                Text(
                    text = "Loading installed Android TV apps...",
                    fontSize = 15.sp,
                    color = Color(200, 214, 235),
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp),
                )
            } else {
                LazyRow(
                    state = listState,
                    horizontalArrangement = Arrangement.spacedBy(gapDp.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    modifier = Modifier
                        .widthIn(max = stripMaxW.dp)
                        .height(slotH.dp),
                ) {
                    itemsIndexed(
                        items = visible,
                        key = { _, app -> app.packageName },
                    ) { idx, app ->
                        val target = FocusTarget.App(idx)
                        val isNeighbor = vm.config.focusAnim == FocusAnimStyle.MagneticWave &&
                            focusedIdx != null &&
                            abs(focusedIdx - idx) == 1
                        val nt by animateFloatAsState(
                            targetValue = if (isNeighbor) 1f else 0f,
                            animationSpec = tween(durationMillis = 80),
                            label = "zenithNeighbor_$idx",
                        )
                        AstryxAppTile(
                            vm = vm,
                            app = app,
                            target = target,
                            tileW = slotW,
                            iconD = iconD,
                            isZenith = true,
                            neighborLift = nt,
                            showFavoriteBadge = app.packageName in vm.config.favorites,
                        )
                    }
                }
            }
        }
    }
}
