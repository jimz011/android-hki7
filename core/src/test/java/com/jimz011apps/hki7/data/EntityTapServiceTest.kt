package com.jimz011apps.hki7.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EntityTapServiceTest {
    @Test
    fun `buttons press and scenes turn on because they have no toggle service`() {
        assertEquals("button.press", entityToggleService("button.resume_schedule"))
        assertEquals("input_button.press", entityToggleService("input_button.test"))
        assertEquals("scene.turn_on", entityToggleService("scene.movie"))
        assertEquals("toggle", dashboardDefaultTap("button.resume_schedule"))
    }

    @Test
    fun `what can be toggled still is`() {
        assertEquals("light.toggle", entityToggleService("light.a"))
        assertEquals("script.toggle", entityToggleService("script.a"))
        assertEquals("homeassistant.toggle", entityToggleService("group.a"))
        assertEquals("toggle", dashboardDefaultTap("switch.a"))
        assertEquals("more_info", dashboardDefaultTap("cover.a"))
    }

    @Test
    fun `a lock never toggles from a tap`() {
        assertNull(entityToggleService("lock.front_door"))
        assertEquals("more_info", dashboardDefaultTap("lock.front_door"))
    }

    @Test
    fun `types without a toggle open their dialog instead of failing silently`() {
        for (domain in listOf("number", "input_number", "select", "input_select", "text", "date", "time",
            "update", "timer", "counter", "lawn_mower", "water_heater", "event", "todo", "weather", "some_new_type")) {
            assertNull(domain, entityToggleService("$domain.a"))
            assertEquals(domain, "more_info", dashboardDefaultTap("$domain.a"))
        }
    }
}
