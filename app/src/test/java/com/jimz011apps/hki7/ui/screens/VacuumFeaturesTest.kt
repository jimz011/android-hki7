package com.jimz011apps.hki7.ui.screens

import com.jimz011apps.hki7.data.HAArea
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.HAEntityRegistryEntry
import com.jimz011apps.hki7.data.VacuumFeature
import com.jimz011apps.hki7.data.vacuumSupports
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VacuumFeaturesTest {
    private fun vacuum(features: Number?) = HAEntity(
        entity_id = "vacuum.robot",
        state = "docked",
        attributes = buildJsonObject { if (features != null) put("supported_features", features) }
    )

    @Test
    fun `controls follow supported_features`() {
        // STATE | START | RETURN_HOME | CLEAN_AREA: no pause, stop or locate.
        val robot = vacuum(VacuumFeature.STATE or VacuumFeature.START or VacuumFeature.RETURN_HOME or VacuumFeature.CLEAN_AREA)
        assertEquals(listOf("return_to_base", "start"), vacuumControlServices(robot))
        assertTrue(robot.vacuumSupports(VacuumFeature.CLEAN_AREA))
        assertFalse(robot.vacuumSupports(VacuumFeature.LOCATE))
    }

    @Test
    fun `float supported_features from a template vacuum still gate controls`() {
        val robot = vacuum((VacuumFeature.START or VacuumFeature.PAUSE or VacuumFeature.LOCATE).toDouble())
        assertEquals(listOf("start", "pause", "locate"), vacuumControlServices(robot))
    }

    @Test
    fun `a vacuum without supported_features keeps every control but not area cleaning`() {
        val legacy = vacuum(null)
        assertEquals(listOf("return_to_base", "start", "pause", "stop", "locate"), vacuumControlServices(legacy))
        assertFalse(legacy.vacuumSupports(VacuumFeature.CLEAN_AREA))
    }

    @Test
    fun `area options name mapped areas, sorted, and drop areas without segments`() {
        val options = vacuumAreaOptions(
            mapping = mapOf("kitchen" to listOf("2"), "gone_area" to listOf("9"), "living_room" to listOf("1"), "hall" to emptyList()),
            areas = listOf(HAArea("kitchen", "Kitchen"), HAArea("living_room", "Living Room"), HAArea("hall", "Hall"))
        )
        assertEquals(listOf("gone_area" to "gone_area", "kitchen" to "Kitchen", "living_room" to "Living Room"), options)
    }

    @Test
    fun `battery sensor of the vacuum's own device is found without a configured device`() {
        val entities = listOf(
            vacuum(VacuumFeature.STATE),
            HAEntity("binary_sensor.robot_battery_charging", "on", buildJsonObject { put("device_class", "battery_charging") }),
            HAEntity("sensor.robot_battery", "76.0", buildJsonObject { put("device_class", "battery") })
        )
        val registry = listOf(
            HAEntityRegistryEntry("vacuum.robot", device_id = "dev1"),
            HAEntityRegistryEntry("binary_sensor.robot_battery_charging", device_id = "dev1"),
            HAEntityRegistryEntry("sensor.robot_battery", device_id = "dev1")
        )
        val resolved = resolveVacuumEntities(null, entities, registry, "vacuum.robot")
        assertEquals("sensor.robot_battery", resolved.battery?.entity_id)
    }
}
