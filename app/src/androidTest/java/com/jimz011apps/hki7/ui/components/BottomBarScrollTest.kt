package com.jimz011apps.hki7.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** An overflowing bar follows the finger; only at its end does a swipe change tab. */
class BottomBarScrollTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun barFollowsTheFingerThenPages() {
        val swipes = mutableListOf<Boolean>()
        compose.setContent {
            Box(Modifier.width(320.dp).testTag("bar")) {
                HKIBottomBar(horizontalPadding = 0.dp, scrollable = true, selectedIndex = 0, onSwipe = { swipes += it }) {
                    repeat(10) { Box(Modifier.width(HKIBottomBarTabWidth).fillMaxHeight().testTag("tab$it").clickable {}) }
                }
            }
        }
        compose.waitForIdle()
        fun left() = compose.onNodeWithTag("tab0").getUnclippedBoundsInRoot().left
        val start = left()
        compose.onNodeWithTag("bar").performTouchInput {
            // Slow, so there is no fling: the bar should move about as far as the finger.
            swipe(center, center.copy(x = center.x - 100.dp.toPx()), durationMillis = 1500)
        }
        compose.waitForIdle()
        val moved = start - left()
        assertTrue("moved $moved for a 100 dp drag", moved > 60.dp && moved < 160.dp)
        assertEquals(emptyList<Boolean>(), swipes)

        repeat(6) { if (swipes.isEmpty()) compose.onNodeWithTag("bar").performTouchInput { swipeLeft() }; compose.waitForIdle() }
        assertEquals("at the end a swipe goes to the next tab", listOf(true), swipes)
    }
}
