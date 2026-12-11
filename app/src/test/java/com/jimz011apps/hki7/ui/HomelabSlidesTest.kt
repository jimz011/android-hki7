package com.jimz011apps.hki7.ui

import com.jimz011apps.hki7.ui.screens.homelabInterval
import com.jimz011apps.hki7.ui.screens.slideIndex
import org.junit.Assert.assertEquals
import org.junit.Test

class HomelabSlidesTest {
    @Test
    fun slidesWrapAtBothEnds() {
        assertEquals(0, slideIndex(2, 1, 3))
        assertEquals(2, slideIndex(0, -1, 3))
        assertEquals(0, slideIndex(0, 1, 0))
    }

    @Test
    fun intervalIsDefaultOffOrAtLeastFiveSeconds() {
        assertEquals(30, homelabInterval(emptyMap(), 30))
        assertEquals(0, homelabInterval(mapOf("interval" to "0"), 30))
        assertEquals(5, homelabInterval(mapOf("interval" to "1"), 30))
        assertEquals(300, homelabInterval(mapOf("interval" to "300"), 30))
    }
}
