package com.jimz011apps.hki7.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** A card's slides and whatever pages it sits in must never both move on one swipe. */
class HomelabSlideSwipeTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var slides: HomelabSlides
    private lateinit var pager: PagerState
    private var taps = 0

    private fun show(inStack: Boolean) {
        compose.setContent {
            pager = rememberPagerState { 3 }
            HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
                CompositionLocalProvider(LocalInSwipingStack provides inStack) {
                    if (page == 0) {
                        slides = rememberHomelabSlides("k", 3, 0, isEditMode = false)
                        Box(Modifier.size(300.dp).testTag("card").clickable { taps++ }) {
                            Box(Modifier.fillMaxSize().homelabSlideSwipe(slides))
                        }
                    } else Box(Modifier.fillMaxSize())
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun swipeMovesTheSlidesNotThePage() {
        show(inStack = false)
        compose.onNodeWithTag("card").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(1, slides.index)
        assertEquals(0, pager.currentPage)
        compose.onNodeWithTag("card").performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertEquals(0, slides.index)
        compose.onNodeWithTag("card").performTouchInput { click() }
        compose.waitForIdle()
        assertEquals("a swipe is not a tap, and a tap still works", 1, taps)
    }

    @Test
    fun inASwipingStackTheStackMoves() {
        show(inStack = true)
        compose.onNodeWithTag("card").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(0, slides.index)
        assertEquals(1, pager.currentPage)
    }
}
