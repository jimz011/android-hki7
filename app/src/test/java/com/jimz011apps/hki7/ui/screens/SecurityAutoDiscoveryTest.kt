package com.jimz011apps.hki7.ui.screens

import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.HKISecurityConfig
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityAutoDiscoveryTest {
    @Test
    fun `auto import includes every security group`() {
        val expected = setOf(
            "doors", "appliance_doors", "windows", "window_detection", "openings", "garage_doors",
            "gates", "shutters", "blinds", "shades", "curtains", "awnings", "dampers", "locks", "child_locks",
            "motion", "presence", "fire", "smoke", "gas", "co2", "moisture",
            "sound", "light", "alarms", "cameras"
        )

        assertTrue(AUTO_SECURITY_GROUP_KEYS.toSet() == expected)
    }

    @Test
    fun `new security categories match their Home Assistant device classes`() {
        val matches = listOf(
            Triple("openings", "binary_sensor.garage_contact", "garage_door"),
            Triple("garage_doors", "cover.garage", "garage_door"),
            Triple("shutters", "cover.shutter", "shutter"),
            Triple("gates", "cover.driveway", "gate"),
            Triple("curtains", "cover.living", "curtain"),
            Triple("awnings", "cover.terrace", "awning"),
            Triple("dampers", "cover.vent", "damper"),
            Triple("shades", "cover.study", "shade"),
            Triple("blinds", "cover.kitchen", "blind"),
            Triple("doors", "cover.front_door", "door"),
            Triple("windows", "cover.roof_window", "window"),
            Triple("fire", "binary_sensor.high_temperature", "heat"),
            Triple("fire", "binary_sensor.low_temperature", "cold"),
            Triple("fire", "binary_sensor.safety", "safety"),
            Triple("smoke", "binary_sensor.smoke", "smoke"),
            Triple("gas", "binary_sensor.gas", "gas"),
            Triple("co2", "binary_sensor.carbon_monoxide", "carbon_monoxide"),
            Triple("co2", "sensor.carbon_dioxide", "carbon_dioxide"),
            Triple("moisture", "binary_sensor.water_leak", "moisture"),
            Triple("sound", "binary_sensor.glass_break", "sound"),
            Triple("light", "binary_sensor.light_beam", "light")
        )

        matches.forEach { (group, entityId, deviceClass) ->
            assertTrue(
                "$entityId ($deviceClass) should be discovered in $group",
                entity(entityId, deviceClass).isAutoSecurityEntityFor(group)
            )
        }
    }

    @Test
    fun `covers without a device class are sorted by name`() {
        assertTrue(entity("cover.woonkamer_gordijn", null).isAutoSecurityEntityFor("curtains"))
        assertTrue(entity("cover.rolluik_slaapkamer", null).isAutoSecurityEntityFor("shutters"))
        assertTrue(entity("cover.oprit_poort", null).isAutoSecurityEntityFor("gates"))
        assertTrue(entity("cover.kitchen", null).isAutoSecurityEntityFor("blinds"))
        assertFalse(entity("cover.kitchen", null).isAutoSecurityEntityFor("shutters"))
    }

    @Test
    fun `device class matches remain domain specific`() {
        assertFalse(entity("sensor.smoke", "smoke").isAutoSecurityEntityFor("smoke"))
        assertFalse(entity("binary_sensor.carbon_dioxide", "carbon_dioxide").isAutoSecurityEntityFor("co2"))
        assertFalse(entity("switch.garage", "garage_door").isAutoSecurityEntityFor("garage_doors"))
    }

    @Test
    fun `manual category assignment is not removed by an automatic claim`() {
        val contact = entity("binary_sensor.patio", "door")

        val grouped = groupSecurityEntities(
            listOf(contact),
            HKISecurityConfig(extraEntityIds = mapOf("windows" to listOf(contact.entity_id)))
        )

        assertTrue(contact in grouped.getValue("doors"))
        assertTrue(contact in grouped.getValue("windows"))
    }

    private fun entity(entityId: String, deviceClass: String?) = HAEntity(
        entity_id = entityId,
        state = "off",
        attributes = buildJsonObject { if (deviceClass != null) put("device_class", deviceClass) }
    )
}
