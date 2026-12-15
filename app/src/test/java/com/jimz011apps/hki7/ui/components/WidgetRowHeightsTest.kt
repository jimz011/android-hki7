package com.jimz011apps.hki7.ui.components

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetRowHeightsTest {
    private fun square(id: String, span: Int) = WidgetRowItem(id, span, 1f)
    private fun standard(id: String, span: Int) = WidgetRowItem(id, span, STANDARD_WIDGET_RATIO)

    // Two columns of 400 dp: a half is 193 dp wide, a third 124 dp.
    private fun heights(vararg items: WidgetRowItem) =
        matchedRowHeights(items.toList(), gridColumns = 12, gridWidth = 814.dp, spacing = 14.dp)

    @Test
    fun fullWidthCardTakesTheHeightOfTheSquaresBesideIt() {
        val result = heights(square("a", 3), square("b", 3), standard("wide", 6))
        assertEquals(setOf("wide"), result.keys)
        assertEquals(193f, result.getValue("wide").value, 0.1f)
    }

    @Test
    fun eachRowIsMatchedOnItsOwn() {
        val result = heights(square("a", 3), square("b", 3), standard("w1", 6), standard("w2", 6))
        assertEquals(setOf("w1"), result.keys)
    }

    @Test
    fun aWidgetThatDoesNotFitStartsTheNextRow() {
        // 3 + 6 leaves room for 3, so the second full-width card wraps and stands alone.
        val result = heights(square("a", 3), standard("w1", 6), standard("w2", 6))
        assertEquals(setOf("w1"), result.keys)
    }

    @Test
    fun withoutSquaresTheTallestStandardCardSetsTheHeight() {
        val result = heights(standard("half", 3), standard("wide", 6))
        assertEquals(225f, result.getValue("half").value, 0.1f)
        assertEquals(225f, result.getValue("wide").value, 0.1f)
    }

    @Test
    fun cardsThatWouldBecomeTooFlatKeepTheirShape() {
        assertTrue(heights(square("third", 2), standard("wide", 6)).isEmpty())
    }

    @Test
    fun widgetsSizedByTheirContentAreLeftAlone() {
        assertTrue(heights(WidgetRowItem("stack", 6, null), standard("wide", 6)).isEmpty())
    }
}
