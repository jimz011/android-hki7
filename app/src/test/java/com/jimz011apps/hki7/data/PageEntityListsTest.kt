package com.jimz011apps.hki7.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageEntityListsTest {
    @Test
    fun `legacy hidden security entries leave the list and the hidden list empties`() {
        val config = HKISecurityConfig(
            manualOnly = true,
            extraEntityIds = mapOf("doors" to listOf("binary_sensor.front", "binary_sensor.back")),
            hiddenEntityIds = listOf("binary_sensor.back")
        ).normalizedRemovals()
        assertEquals(listOf("binary_sensor.front"), config.extraEntityIds["doors"])
        assertTrue(config.hiddenEntityIds.isEmpty())
        // Adding it again now simply shows it.
        val readded = config.copy(extraEntityIds = mapOf("doors" to listOf("binary_sensor.front", "binary_sensor.back")))
            .normalizedRemovals()
        assertEquals(2, readded.extraEntityIds["doors"]!!.size)
    }

    @Test
    fun `live discovery keeps its hidden list`() {
        val config = HKISecurityConfig(hiddenEntityIds = listOf("binary_sensor.back")).normalizedRemovals()
        assertEquals(listOf("binary_sensor.back"), config.hiddenEntityIds)
    }

    @Test
    fun `climate removal drops the entity from every list`() {
        val config = HKIClimateConfig(
            manualOnly = true,
            extraSensorIds = mapOf("temperature" to listOf("sensor.a", "sensor.b")),
            outsideTemperatureIds = listOf("sensor.a"),
            extraFanIds = listOf("fan.a")
        ).withoutEntity("sensor.a")
        assertEquals(listOf("sensor.b"), config.extraSensorIds["temperature"])
        assertTrue(config.outsideTemperatureIds.isEmpty())
        assertEquals(setOf("sensor.b", "fan.a"), config.listedEntityIds())
    }

    @Test
    fun `re-adding a battery or energy entity takes it off the hidden list`() {
        val before = HKIBatteryConfig(manualOnly = true, hiddenEntityIds = listOf("sensor.phone_battery"))
        val after = before.copy(extraEntityIds = listOf("sensor.phone_battery")).normalizedRemovals(before)
        assertEquals(listOf("sensor.phone_battery"), after.extraEntityIds)
        assertTrue(after.hiddenEntityIds.isEmpty())

        val energyBefore = HKIEnergyConfig(hiddenPowerDeviceEntityIds = listOf("sensor.tv_power"))
        val energyAfter = energyBefore.copy(deviceEntityIds = listOf("sensor.tv_power")).normalizedRemovals(energyBefore)
        assertTrue(energyAfter.hiddenPowerDeviceEntityIds.isEmpty())
    }

    @Test
    fun `a battery entity from a listed device stays hidden until re-added`() {
        val before = HKIBatteryConfig(manualOnly = true, extraDeviceIds = listOf("device1"), hiddenEntityIds = listOf("sensor.from_device"))
        assertEquals(listOf("sensor.from_device"), before.normalizedRemovals(before).hiddenEntityIds)
    }
}
