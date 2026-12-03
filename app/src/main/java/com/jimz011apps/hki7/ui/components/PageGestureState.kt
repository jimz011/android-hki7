package com.jimz011apps.hki7.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Lets a top-level view tell the host that it has opened a page of its own — Energy's Solar tab,
 * Climate's Gas group, a Security category.
 *
 * Paging between top-level views keeps working while one is open (since 1.4.0): locking it left
 * people stuck after swiping back onto a view still showing a sub-page. Back (or the header's
 * arrow) leaves the sub-page. Reported per route, because the pager composes its neighbours.
 */
val LocalSubPageReporter = staticCompositionLocalOf<((route: String, open: Boolean) -> Unit)?> { null }

/**
 * Bumped for a route when its tab is tapped while already open.
 *
 * Views remember where you scrolled to and never forget it on a timer — a position that expires
 * against a clock the user cannot see reads as a bug, and every platform that does this keeps the
 * position indefinitely. Tapping the current tab again is the escape hatch that makes that safe,
 * and is what App Store, Instagram and the Play Store all do: it returns to the top.
 *
 * Per route rather than one counter, because the pager keeps neighbours composed and they must not
 * throw away a position the user never asked to lose.
 */
val LocalScrollToTopSignals = staticCompositionLocalOf<Map<String, Int>> { emptyMap() }

/**
 * Runs [onScrollToTop] when [route]'s tab is re-tapped, and only then.
 *
 * The counter is state, not an event, so reacting to "it is greater than zero" fires again every
 * time the view re-enters composition — which the pager does constantly, since it keeps only the
 * current page and its neighbours. That is why views two tabs away kept losing their scroll
 * position. Remembering which value was already acted on makes a re-entry a no-op, and surviving
 * process death means a restored view does not scroll itself either.
 */
@Composable
fun ScrollToTopOnTabReselect(route: String, onScrollToTop: suspend () -> Unit) {
    val signal = LocalScrollToTopSignals.current[route] ?: 0
    var handled by rememberSaveable(route) { mutableIntStateOf(signal) }
    LaunchedEffect(signal) {
        if (signal != handled) {
            handled = signal
            onScrollToTop()
        }
    }
}

/**
 * Switches to a top-level tab by route, exactly as tapping it in the navigation bar does.
 *
 * A widget that wants to show its full view should land you *on that tab* — swiping left and right
 * keeps working, there is no back arrow that does not belong to a tab, and back follows the same
 * visited-tab history as any other tab change. Pushing the view as a detail screen instead gave it
 * a back button and took paging away.
 *
 * Null when no pager is hosting, and a no-op for a route the user has hidden from the bar, so
 * callers keep whatever fallback they had.
 */
val LocalOpenTopLevelRoute = staticCompositionLocalOf<((route: String) -> Boolean)?> { null }

/**
 * Where the current page wants the notification grabber: the top of the 64dp tab, measured from
 * the top of the page, or null for none.
 *
 * The grabber belongs to the screen, not to a page. Drawn inside each page it slid away with every
 * swipe and a second one slid in with the next view, so the pager host draws a single one instead
 * and pages only report where it goes. Null when no host does that; the page then draws its own.
 */
val LocalNotificationGrabberReporter = staticCompositionLocalOf<((top: androidx.compose.ui.unit.Dp?) -> Unit)?> { null }
