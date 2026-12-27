package com.jimz011apps.hki7.data

import kotlinx.serialization.json.Json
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
    fun theTopRowSurvivesSaving() {
        val button = HKIActionButton(id = "a", entityId = "light.a", position = HKIActionButton.POSITION_TOP)
        assertTrue(Json.decodeFromString<HKIActionButton>(Json.encodeToString(button)).isTop)
    }
}
