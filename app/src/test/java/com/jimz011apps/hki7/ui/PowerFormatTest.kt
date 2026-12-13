package com.jimz011apps.hki7.ui

import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.HAEntityRegistryEntry
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PowerFormatTest {
    private fun sensor(state: String, unit: String?) = HAEntity(
        entity_id = "sensor.power",
        state = state,
        attributes = buildJsonObject { if (unit != null) put("unit_of_measurement", JsonPrimitive(unit)) }
    )

    @Test
    fun `labels keep at most one decimal`() {
        assertEquals("440W", formatPowerWatts(440.0))
        assertEquals("12.5W", formatPowerWatts(12.46))
        assertEquals("300W", formatPowerWatts(299.96))
        assertEquals("0W", formatPowerWatts(-0.01))
        assertEquals("2350W", formatPowerWatts(2350.0))
        assertEquals("12.3kW", formatPowerWatts(12_340.0))
    }

    @Test
    fun `readings convert to watts and skip non power`() {
        assertEquals(440.0, sensor("440", "W").powerWatts()!!, 0.0)
        assertEquals(1500.0, sensor("1.5", "kW").powerWatts()!!, 0.0)
        assertNull(sensor("unavailable", "W").powerWatts())
        assertNull(sensor("12", "kWh").powerWatts())
        assertEquals(740.0, totalPowerWatts(listOf(sensor("440", "W"), sensor("0.3", "kW"), sensor("x", "W")))!!, 0.0)
        assertNull(totalPowerWatts(listOf(sensor("unknown", "W"))))
    }

    private fun power(id: String, source: String? = null) = HAEntity(
        entity_id = id,
        state = "12",
        attributes = buildJsonObject {
            put("unit_of_measurement", JsonPrimitive("W"))
            if (source != null) put("source_entity", JsonPrimitive(source))
        }
    )

    private fun entry(id: String, device: String?, platform: String? = null) =
        HAEntityRegistryEntry(entity_id = id, device_id = device, platform = platform)

    private val entities = listOf(
        HAEntity("switch.washer", "on"),
        power("sensor.washer_plug_power"),
        power("sensor.washer_powercalc", source = "switch.washer"),
        HAEntity("light.desk", "off"),
        power("sensor.desk_plug_power"),
        HAEntity("light.hall", "on"),
    )
    private val registry = listOf(
        entry("switch.washer", "plug1"),
        entry("sensor.washer_plug_power", "plug1"),
        entry("sensor.washer_powercalc", null, platform = "powercalc"),
        entry("light.desk", "desk"),
        entry("sensor.desk_plug_power", "desk"),
    )

    @Test
    fun `the guess prefers powercalc for the entity, then the device's own sensor`() {
        val index = PowerSensorIndex.build(entities, registry)
        assertEquals("sensor.washer_powercalc", index.guessFor("switch.washer"))
        assertEquals("sensor.desk_plug_power", index.guessFor("light.desk"))
        assertNull(index.guessFor("light.hall"))
        assertNull(index.guessFor("sensor.washer_plug_power"))
        assertEquals("sensor.washer_powercalc", guessPowerEntityId("switch.washer", entities, registry))
    }

    @Test
    fun `a button shows its chosen sensor, none once cleared, else the guess`() {
        val index = PowerSensorIndex.build(entities, registry)
        assertEquals("sensor.desk_plug_power", effectivePowerEntityId("light.desk", null, index))
        assertEquals("sensor.other", effectivePowerEntityId("light.desk", "sensor.other", index))
        assertNull(effectivePowerEntityId("light.desk", "", index))
        assertNull(effectivePowerEntityId("camera.door", null, index))
    }

    @Test
    fun `the index only changes with the power sensors, not their readings`() {
        val later = entities.map { if (it.entity_id == "sensor.desk_plug_power") it.copy(state = "40") else it }
        assertEquals(PowerSensorIndex.signature(entities), PowerSensorIndex.signature(later))
    }
}
