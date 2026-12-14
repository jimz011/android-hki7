package com.jimz011apps.hki7.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarNotificationsTest {
    private fun event(name: String) = HKINotificationAction(action = name, title = name)

    @Test
    fun `only event buttons reach the car, with their phone index`() {
        val actions = listOf(
            HKINotificationAction(action = "REPLY", title = "Reply"),
            HKINotificationAction(action = "URI", title = "Open", uri = "/lovelace/0"),
            event("ALARM_OFF"),
            HKINotificationAction(action = "SNOOZE", title = "Snooze", behavior = "textInput"),
            event("IGNORE")
        )

        val car = carNotificationActions(actions)

        assertEquals(listOf(2, 4), car.map { it.index })
        assertEquals(listOf("ALARM_OFF", "IGNORE"), car.map { it.value.action })
    }

    @Test
    fun `at most two buttons, the first ones sent`() {
        val car = carNotificationActions(listOf(event("A"), event("B"), event("C")))
        assertEquals(listOf("A", "B"), car.map { it.value.action })
    }

    @Test
    fun `a web link on any button opens the phone, a uri on an event button that is not a link does not`() {
        assertTrue(HKINotificationAction(action = "OPEN", title = "Open", uri = "https://example.com").opensLink())
        assertTrue(HKINotificationAction(action = "uri", title = "Open", uri = "entityId:light.kitchen").opensLink())
        assertFalse(HKINotificationAction(action = "OPEN", title = "Open", uri = "/lovelace/0").opensLink())
        assertFalse(HKINotificationAction(action = "URI", title = "Open", uri = " ").opensLink())
        assertFalse(event("OK").opensLink())
    }

    @Test
    fun `car title falls back like the phone's`() {
        assertEquals("Doorbell", carNotificationTitle("Doorbell", "Home"))
        assertEquals("Home", carNotificationTitle(null, "Home"))
        assertEquals("Home", carNotificationTitle(" ", "Home"))
        assertEquals("Home Assistant", carNotificationTitle(null, null))
    }
}
