package com.jimz011apps.hki7.ui.screens

import com.jimz011apps.hki7.data.HAEntity
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecuritySplitGroupsTest {
    @Test
    fun `appliance doors get their own group instead of Doors`() {
        listOf(
            named("binary_sensor.dishwasher_door", "Dishwasher Door", "door"),
            named("binary_sensor.wasmachine_deur", "Wasmachine deur", "door"),
            named("binary_sensor.kitchen_oven_door", "Oven door", "door"),
        ).forEach {
            assertFalse("${it.entity_id} is not an entry door", it.isAutoSecurityEntityFor("doors"))
            assertTrue("${it.entity_id} is an appliance door", it.isAutoSecurityEntityFor("appliance_doors"))
        }
    }

    @Test
    fun `a real door stays in Doors, including one upstairs in Dutch`() {
        listOf(
            named("binary_sensor.front_door", "Front door", "door"),
            named("binary_sensor.deur_boven", "Deur boven", "door"),
        ).forEach {
            assertTrue(it.isAutoSecurityEntityFor("doors"))
            assertFalse(it.isAutoSecurityEntityFor("appliance_doors"))
        }
    }

    @Test
    fun `tado open window detection is split from window contacts`() {
        val tado = named("binary_sensor.living_room_open_window", "Living room Open window", "window")
        val contact = named("binary_sensor.living_room_window", "Living room window", "window")

        assertFalse(tado.isAutoSecurityEntityFor("windows"))
        assertTrue(tado.isAutoSecurityEntityFor("window_detection"))
        assertTrue(contact.isAutoSecurityEntityFor("windows"))
        assertFalse(contact.isAutoSecurityEntityFor("window_detection"))
    }

    @Test
    fun `child locks are split from door locks`() {
        val childLock = named("lock.heater_child_lock", "Heater Child lock", null)
        val childLockSwitch = named("switch.thermostat_child_lock", "Thermostat Child lock", null)
        val frontDoor = named("lock.front_door", "Front door", null)

        assertFalse(childLock.isAutoSecurityEntityFor("locks"))
        assertTrue(childLock.isAutoSecurityEntityFor("child_locks"))
        assertTrue(childLockSwitch.isAutoSecurityEntityFor("child_locks"))
        assertTrue(frontDoor.isAutoSecurityEntityFor("locks"))
        assertFalse(frontDoor.isAutoSecurityEntityFor("child_locks"))
        assertFalse(named("switch.porch_light", "Porch light", null).isAutoSecurityEntityFor("child_locks"))
    }

    private fun named(entityId: String, name: String, deviceClass: String?) = HAEntity(
        entity_id = entityId,
        state = "off",
        attributes = buildJsonObject {
            put("friendly_name", name)
            if (deviceClass != null) put("device_class", deviceClass)
        }
    )
}
