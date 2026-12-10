package com.singalarm.ui

import androidx.compose.foundation.clickable
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.snapping.SnapLayoutInfoProvider
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.snapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.launch

internal fun wheelSelection(first: Int, offset: Int, rowPixels: Int, count: Int): Int =
    (first + if (offset * 2L >= rowPixels) 1 else 0).coerceIn(0, count - 1)

@Composable
internal fun WheelPicker(
    initial: Int,
    count: Int,
    rowHeight: Dp,
    modifier: Modifier = Modifier,
    visibleCount: Int = 5,
    animateTap: Boolean = true,
    change: (Int) -> Unit,
    content: @Composable (index: Int, selected: Int) -> Unit
) {
    val list = rememberLazyListState(initial.coerceIn(0, count - 1))
    val scope = rememberCoroutineScope()
    val rowPixels = with(LocalDensity.current) { rowHeight.roundToPx() }
    val selected by remember(list, rowPixels, count) {
        derivedStateOf {
            wheelSelection(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, rowPixels, count)
        }
    }
    val notify by rememberUpdatedState(change)
    val view = LocalView.current
    LaunchedEffect(list, view, rowPixels, count) {
        launch { WheelTickPlayer.prepare(view.context) }
        var previous = selected
        var lastTick = Long.MIN_VALUE
        snapshotFlow { selected }.collect { index ->
            val now = SystemClock.uptimeMillis()
            if (index != previous && shouldEmitWheelTick(now, lastTick)) {
                WheelTickPlayer.play(view.context)
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                lastTick = now
            }
            previous = index
            notify(index)
        }
    }
    LazyColumn(
        modifier = modifier.height(rowHeight * visibleCount),
        state = list,
        contentPadding = PaddingValues(vertical = rowHeight * ((visibleCount - 1) / 2)),
        flingBehavior = remember(list) {
            snapFlingBehavior(
                SnapLayoutInfoProvider(list, SnapPosition.Center),
                exponentialDecay(frictionMultiplier = 1.35f),
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
            )
        }
    ) {
        items(count) { index ->
            Box(Modifier.fillMaxWidth().height(rowHeight).clickable {
                scope.launch {
                    if (animateTap) list.animateScrollToItem(index) else list.scrollToItem(index)
                }
            }, contentAlignment = Alignment.Center) {
                content(index, selected)
            }
        }
    }
}
