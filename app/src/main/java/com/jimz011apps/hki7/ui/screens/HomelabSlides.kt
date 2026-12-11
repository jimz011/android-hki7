package com.jimz011apps.hki7.ui.screens

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.R
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds

/** Whether a widget sits in a swiping stack, where a sideways swipe belongs to the stack. */
val LocalInSwipingStack = compositionLocalOf { false }

/** Widget option: seconds between slides, 0 to only change by swiping. */
const val HOMELAB_OPT_INTERVAL = "interval"
internal const val HOMELAB_DEFAULT_MEDIA_INTERVAL = 5

private val HOMELAB_INTERVALS = listOf(0, 5, 10, 15, 30, 60, 120, 300, 600)

internal fun homelabInterval(options: Map<String, String>, default: Int): Int =
    options[HOMELAB_OPT_INTERVAL]?.toIntOrNull()?.let { if (it <= 0) 0 else it.coerceAtLeast(5) } ?: default

/** The slide after [index] in direction [by], wrapping round at both ends. */
internal fun slideIndex(index: Int, by: Int, count: Int): Int = if (count <= 0) 0 else (index + by).mod(count)

/** Which slide a card shows, and how it got there. */
@Stable
internal class HomelabSlides(private val count: Int) {
    private var position by mutableIntStateOf(0)
    val index: Int get() = position

    /** The last change went to the previous slide, so it comes in from the other side. */
    var backward by mutableStateOf(false)
        private set

    /** Goes up with every swipe; the timer starts over on it. */
    var swipes by mutableIntStateOf(0)
        private set

    /** Off in edit mode, and in a swiping stack. */
    var swipeable by mutableStateOf(false)

    fun step(by: Int, swiped: Boolean) {
        if (count < 2) return
        backward = by < 0
        position = slideIndex(position, by, count)
        if (swiped) swipes++
    }
}

/**
 * Slides for a card with [count] pictures, starting over when [key] changes and moving on every
 * [interval] seconds (never at 0).
 */
@Composable
internal fun rememberHomelabSlides(key: Any?, count: Int, interval: Int, isEditMode: Boolean): HomelabSlides {
    val slides = remember(key, count) { HomelabSlides(count) }
    slides.swipeable = !isEditMode && count > 1 && !LocalInSwipingStack.current
    LaunchedEffect(slides, interval, slides.swipes) {
        if (count < 2 || interval <= 0) return@LaunchedEffect
        while (true) {
            delay(interval.seconds)
            slides.step(1, swiped = false)
        }
    }
    return slides
}

/** Swiping sideways shows the next or previous slide, and keeps the page underneath from moving. */
@Composable
internal fun Modifier.homelabSlideSwipe(slides: HomelabSlides?): Modifier {
    if (slides == null) return this
    val threshold = with(LocalDensity.current) { 40.dp.toPx() }
    val flick = with(LocalDensity.current) { 300.dp.toPx() }
    var dragged by remember(slides) { mutableFloatStateOf(0f) }
    return draggable(
        state = rememberDraggableState { dragged += it },
        orientation = Orientation.Horizontal,
        enabled = slides.swipeable,
        reverseDirection = LocalLayoutDirection.current == LayoutDirection.Rtl,
        onDragStarted = { dragged = 0f },
        onDragStopped = { velocity ->
            val pull = if (abs(velocity) > flick) velocity else dragged.takeIf { abs(it) > threshold } ?: 0f
            if (pull != 0f) slides.step(if (pull < 0) 1 else -1, swiped = true)
            dragged = 0f
        }
    )
}

/** The time between slides, for a widget's settings. */
@Composable
internal fun HomelabIntervalPicker(title: String, options: Map<String, String>, default: Int, onOptions: (Map<String, String>) -> Unit) {
    val current = homelabInterval(options, default)
    Text(title, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HOMELAB_INTERVALS.forEach { seconds ->
            FilterChip(
                selected = current == seconds,
                onClick = { onOptions(options + (HOMELAB_OPT_INTERVAL to seconds.toString())) },
                label = { Text(if (seconds == 0) stringResource(R.string.uif_off) else if (seconds < 60) "${seconds}s" else "${seconds / 60}m") }
            )
        }
    }
}
