package com.jimz011apps.hki7.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors

/** Width of one tab while the bar is scrollable; equal-width [Modifier.weight] tabs are used
 *  otherwise. Callers must size their tabs with this so the scroll-into-view maths below lines up. */
val HKIBottomBarTabWidth: Dp = 68.dp

/** Gap between tabs in scrollable mode. */
private val TabSpacing = 4.dp

/** Inset at both ends of the scrollable row. */
private val TabRowPadding = 10.dp

@Composable
fun HKIBottomBar(
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 64.dp,
    containerColor: Color? = null,
    scrollable: Boolean = false,
    showContainer: Boolean = true,
    /** Index of the selected tab in [content]. When the bar scrolls, that tab is kept centred so it
     *  never sits off-screen — and its neighbours stay visible as a hint that there is more to reach.
     *  Null (or non-scrollable mode) leaves the scroll position alone. */
    selectedIndex: Int? = null,
    /** Called with forward = true for a swipe to the next tab (leftwards, or rightwards in a
     *  right-to-left layout) and false for the previous one. While the bar overflows it scrolls
     *  under the finger like any list; only a swipe that starts with nothing left to reveal in its
     *  direction moves to the next tab. Null leaves just the scrolling. */
    onSwipe: ((forward: Boolean) -> Unit)? = null,
    content: @Composable RowScope.() -> Unit
) {
    val appColors = LocalHKIAppColors.current
    val barColor = containerColor ?: appColors.surface.copy(alpha = 0.9f)
    val barShape = itemCornerShape()
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    var viewportWidthPx by remember { mutableIntStateOf(0) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val currentOnSwipe by rememberUpdatedState(onSwipe)
    // Set when a swipe scrolled the bar: the selected tab then stays where it is on screen instead
    // of being pulled back to the middle, which would undo the scroll the user just asked for.
    var scrolledBySwipe by remember { mutableStateOf(false) }
    // Whether a swipe that way has tabs to bring into view, and so is the row's to scroll with.
    val scrolls: (Boolean) -> Boolean = { forward ->
        (scrollable && (if (forward) scrollState.canScrollForward else scrollState.canScrollBackward))
            .also { if (it) scrolledBySwipe = true }
    }
    val currentScrolls by rememberUpdatedState(scrolls)

    // Tabs are fixed-width in scrollable mode, so the target offset is arithmetic — no per-item
    // onGloballyPositioned bookkeeping needed. maxValue is a key because the row is measured after
    // the first composition: without it the very first selection would scroll against a 0 range.
    if (scrollable && selectedIndex != null) {
        LaunchedEffect(selectedIndex, scrollState.maxValue, viewportWidthPx) {
            if (scrollState.maxValue <= 0 || viewportWidthPx <= 0) return@LaunchedEffect
            val tabWidthPx = with(density) { HKIBottomBarTabWidth.toPx() }
            val spacingPx = with(density) { TabSpacing.toPx() }
            val paddingPx = with(density) { TabRowPadding.toPx() }
            val tabStart = paddingPx + selectedIndex * (tabWidthPx + spacingPx)
            if (scrolledBySwipe) {
                val visible = tabStart >= scrollState.value && tabStart + tabWidthPx <= scrollState.value + viewportWidthPx
                if (visible) return@LaunchedEffect
            }
            scrolledBySwipe = false
            val centred = tabStart - (viewportWidthPx - tabWidthPx) / 2f
            scrollState.animateScrollTo(centred.toInt().coerceIn(0, scrollState.maxValue))
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = horizontalPadding, end = horizontalPadding, bottom = 15.dp)
            .height(64.dp)
            .then(
                if (showContainer) {
                    // Soft shadow + hairline border lift the floating bar off busy page content.
                    Modifier
                        .shadow(10.dp, barShape)
                        .clip(barShape)
                        .background(surfaceGradient(barColor))
                        .border(1.dp, appColors.onMuted.copy(alpha = 0.10f), barShape)
                } else Modifier
            )
            .then(
                if (onSwipe != null) {
                    Modifier.pointerInput(rtl) { detectBarSwipes(rtl, { currentScrolls(it) }) { forward -> currentOnSwipe?.invoke(forward) } }
                } else Modifier
            )
    ) {
        // weight()-based equal-width tabs can't live in a scrollable Row (unbounded width),
        // so scrollable mode uses fixed-width tabs with spacing instead of SpaceEvenly.
        Row(
            modifier = if (scrollable) {
                Modifier
                    .fillMaxHeight()
                    .onSizeChanged { viewportWidthPx = it.width }
                    .horizontalScroll(scrollState)
                    .padding(horizontal = TabRowPadding)
            } else {
                Modifier.fillMaxSize()
            },
            horizontalArrangement = if (scrollable) Arrangement.spacedBy(TabSpacing) else Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )

        // Edge affordances: shown only while the bar actually overflows, and only on the side that
        // still has content left to reach — no left chevron at the start, none on the right at the end.
        if (scrollable) {
            ScrollEdgeChevron(
                visible = scrollState.canScrollBackward,
                fadeColor = barColor,
                fromStart = true,
                modifier = Modifier.align(Alignment.CenterStart)
            )
            ScrollEdgeChevron(
                visible = scrollState.canScrollForward,
                fadeColor = barColor,
                fromStart = false,
                modifier = Modifier.align(Alignment.CenterEnd)
            )
        }
    }
}


/**
 * Turns a horizontal drag anywhere on the bar into one step to the neighbouring tab, unless
 * [scrolls] says the bar itself can still scroll that way: such a drag is left to it entirely.
 *
 * Runs on the Initial pass so it sees the drag before the tabs do, and consumes it once it is
 * clearly horizontal: otherwise the tab under the finger would still take the lift as a tap and
 * jump there instead. Vertical drags are left alone for the media-bar reveal gesture above.
 */
private suspend fun PointerInputScope.detectBarSwipes(rtl: Boolean, scrolls: (forward: Boolean) -> Boolean, onSwipe: (forward: Boolean) -> Unit) {
    val slop = viewConfiguration.touchSlop
    val commitPx = 40.dp.toPx()
    val flingDistancePx = 12.dp.toPx()
    val flingVelocityPx = 500.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val tracker = VelocityTracker()
        tracker.addPointerInputChange(down)
        var totalX = 0f
        var totalY = 0f
        var dragging = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                if (dragging) {
                    change.consume()
                    val velocityX = tracker.calculateVelocity().x
                    val leftwards = totalX < 0f
                    val flung = abs(totalX) >= flingDistancePx && abs(velocityX) >= flingVelocityPx &&
                        (velocityX < 0f) == leftwards
                    if (abs(totalX) >= commitPx || flung) onSwipe(leftwards != rtl)
                }
                break
            }
            val delta = change.position - change.previousPosition
            totalX += delta.x
            totalY += delta.y
            tracker.addPointerInputChange(change)
            if (!dragging) {
                if (abs(totalX) > slop && abs(totalX) > abs(totalY)) {
                    if (scrolls((totalX < 0f) != rtl)) break
                    dragging = true
                } else if (abs(totalY) > slop) {
                    break
                }
            }
            if (dragging) change.consume()
        }
    }
}
