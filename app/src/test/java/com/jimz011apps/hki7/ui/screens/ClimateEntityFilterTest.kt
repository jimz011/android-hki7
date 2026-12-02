package com.jimz011apps.hki7.ui.screens

import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.HAEntityRegistryEntry
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClimateEntityFilterTest {
    @Test
    fun `ordinary room temperature sensors are imported`() {
        assertTrue(temperature("sensor.living_room_temperature", "Living room temperature")
            .isAutoClimateSensorFor("temperature"))
    }

    @Test
    fun `hardware and diagnostic temperatures are excluded`() {
        assertFalse(temperature("sensor.server_disk_temperature", "Server disk temperature")
            .isAutoClimateSensorFor("temperature"))
        assertFalse(temperature("sensor.host_thermal_zone", "Host thermal zone")
            .isAutoClimateSensorFor(
                "temperature",
                HAEntityRegistryEntry("sensor.host_thermal_zone", entity_category = "diagnostic")
            ))
    }

    @Test
    fun `weather provider sensors are excluded from climate groups`() {
        val weather = temperature("sensor.outside_temperature", "Outside temperature")
        val registry = HAEntityRegistryEntry(weather.entity_id, platform = "openweathermap")

        assertFalse(weather.isAutoClimateSensorFor("temperature", registry))
        assertFalse(temperature("sensor.openweathermap_temperature", "Temperature")
            .isAutoClimateSensorFor("temperature"))
    }

    @Test
    fun `device and machine readings stay out of every climate group`() {
        listOf(
            temperature("sensor.nuc_cpu_temperature", "NUC CPU temperature"),
            temperature("sensor.esp32_internal_temperature", "ESP32 internal temperature"),
            temperature("sensor.fridge_temperature", "Fridge temperature"),
            temperature("sensor.boiler_flow_temperature", "Boiler flow temperature"),
            temperature("sensor.pixel_battery_temperature", "Pixel battery temperature"),
        ).forEach { assertFalse(it.entity_id, it.isAutoClimateSensorFor("temperature")) }

        val phonePressure = HAEntity(
            entity_id = "sensor.pixel_pressure",
            state = "1012",
            attributes = buildJsonObject { put("friendly_name", "Pixel pressure"); put("device_class", "pressure") }
        )
        assertFalse(phonePressure.isAutoClimateSensorFor(
            "pressure", HAEntityRegistryEntry(phonePressure.entity_id, platform = "mobile_app")
        ))
    }

    @Test
    fun `room temperatures are still imported`() {
        listOf(
            temperature("sensor.bedroom_temperature", "Bedroom temperature"),
            temperature("sensor.woonkamer_temperatuur", "Woonkamer temperatuur"),
        ).forEach { assertTrue(it.entity_id, it.isAutoClimateSensorFor("temperature")) }
    }

    @Test
    fun `outdoor readings go to Outside instead of Temperature`() {
        listOf(
            temperature("sensor.garden_temperature", "Garden temperature"),
            temperature("sensor.outside_temperature", "Outside temperature"),
            temperature("sensor.buitentemperatuur", "Buitentemperatuur"),
            temperature("sensor.aussentemperatur", "Außentemperatur"),
        ).forEach {
            assertFalse(it.entity_id, it.isAutoClimateSensorFor("temperature"))
            assertTrue(it.entity_id, it.isAutoClimateSensorFor("outside"))
        }
        assertFalse(temperature("sensor.bedroom_temperature", "Bedroom temperature").isAutoClimateSensorFor("outside"))
    }

    @Test
    fun `formula 1 race weather is never imported`() {
        assertFalse(temperature("sensor.f1_track_temperature", "F1 Track temperature").isAutoClimateSensorFor("temperature"))
        assertFalse(temperature("sensor.air_temperature", "Air temperature").isAutoClimateSensorFor(
            "temperature", HAEntityRegistryEntry("sensor.air_temperature", platform = "f1_sensor")
        ))
        assertFalse(temperature("sensor.race_weather_outside", "Race weather").isAutoClimateSensorFor("outside"))
    }

    @Test
    fun `air quality keeps the AQI scale of Home Assistant's country`() {
        val us = aqi("sensor.home_u_s_air_quality_index", "Home U.S. air quality index")
        val cn = aqi("sensor.home_chinese_air_quality_index", "Home Chinese air quality index")
        assertTrue(us.isAutoClimateSensorFor("air"))
        assertFalse(cn.isAutoClimateSensorFor("air"))
        HaLocationHints.country = "CN"
        try {
            assertFalse(us.isAutoClimateSensorFor("air"))
            assertTrue(cn.isAutoClimateSensorFor("air"))
        } finally {
            HaLocationHints.country = null
        }
        assertTrue(aqi("sensor.living_room_aqi", "Living room AQI").isAutoClimateSensorFor("air"))
    }

    private fun aqi(entityId: String, name: String) = HAEntity(
        entity_id = entityId,
        state = "42",
        attributes = buildJsonObject {
            put("friendly_name", name)
            put("device_class", "aqi")
        }
    )

    private fun temperature(entityId: String, name: String) = HAEntity(
        entity_id = entityId,
        state = "21.5",
        attributes = buildJsonObject {
            put("friendly_name", name)
            put("device_class", "temperature")
        }
    )
}
