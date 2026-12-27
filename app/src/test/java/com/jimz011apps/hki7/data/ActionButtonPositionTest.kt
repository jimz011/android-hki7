package com.jimz011apps.hki7.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionButtonPositionTest {
    @Test
    fun buttonsSavedBeforeThereWereTwoRowsStayAtTheBottom() {
        val old = Json.decodeFromString<HKIActionButton>("""{"id":"a","entityId":"light.a"}""")
        assertFalse(old.isTop)
    }

    @Test
    fun reorderingOneRowLeavesTheOtherAlone() {
        fun button(id: String, position: String) = HKIActionButton(id = id, entityId = "light.$id", position = position)
        val top = HKIActionButton.POSITION_TOP
        val bottom = HKIActionButton.POSITION_BOTTOM
        val buttons = listOf(button("a", top), button("x", bottom), button("b", top), button("y", bottom))
        val reordered = buttons.withRowOrder(listOf("b", "a"))
        assertEquals(listOf("b", "a"), reordered.filter { it.isTop }.map { it.id })
        assertEquals(listOf("x", "y"), reordered.filterNot { it.isTop }.map { it.id })
        // An id that is gone by the time the order is saved is skipped, and nothing is lost.
        assertEquals(setOf("a", "b", "x", "y"), buttons.withRowOrder(listOf("y", "gone", "x")).map { it.id }.toSet())
    }

    @Test
    fun theTopRowSurvivesSaving() {
        val button = HKIActionButton(id = "a", entityId = "light.a", position = HKIActionButton.POSITION_TOP)
        assertTrue(Json.decodeFromString<HKIActionButton>(Json.encodeToString(button)).isTop)
    }
}
