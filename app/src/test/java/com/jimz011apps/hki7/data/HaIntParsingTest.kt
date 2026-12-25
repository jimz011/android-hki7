package com.jimz011apps.hki7.data

import com.jimz011apps.hki7.ui.components.coverSupportsPosition
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HaIntParsingTest {
    @Test
    fun `integer, float and numeric string forms all parse`() {
        assertEquals(6, "6".toHaIntOrNull())
        assertEquals(6, "6.0".toHaIntOrNull())
        assertEquals(6, " 6.0 ".toHaIntOrNull())
        assertEquals(6, JsonPrimitive(6).haIntOrNull)
        assertEquals(6, JsonPrimitive(6.0).haIntOrNull)
        assertEquals(6, JsonPrimitive("6").haIntOrNull)
        assertEquals(6, JsonPrimitive("6.0").haIntOrNull)
        assertEquals(-3, JsonPrimitive(-3.0).haIntOrNull)
        assertEquals(100, "1e2".toHaIntOrNull())
    }

    @Test
    fun `fractions round half away from zero`() {
        assertEquals(6, "6.4".toHaIntOrNull())
        assertEquals(7, "6.5".toHaIntOrNull())
        assertEquals(7, JsonPrimitive(6.6).haIntOrNull)
        assertEquals(-7, "-6.5".toHaIntOrNull())
        assertEquals(0, "0.49".toHaIntOrNull())
    }

    @Test
    fun `non-numeric and non-finite values give null`() {
        assertNull("".toHaIntOrNull())
        assertNull("unavailable".toHaIntOrNull())
        assertNull("unknown".toHaIntOrNull())
        assertNull("NaN".toHaIntOrNull())
        assertNull("Infinity".toHaIntOrNull())
        assertNull(JsonPrimitive(true).haIntOrNull)
        assertNull(JsonNull.haIntOrNull)
        assertNull((null as JsonPrimitive?).haIntOrNull)
        assertNull(JsonArray(listOf(JsonPrimitive(1))).haIntOrNull)
        assertNull(JsonObject(emptyMap()).haIntOrNull)
    }

    @Test
    fun `values beyond the Int range clamp instead of overflowing`() {
        assertEquals(Int.MAX_VALUE, "1e12".toHaIntOrNull())
        assertEquals(Int.MIN_VALUE, "-1e12".toHaIntOrNull())
    }

    @Test
    fun `template cover reporting a float position reads as an integer`() {
        val cover = HAEntity(
            entity_id = "cover.template_blind",
            state = "open",
            attributes = buildJsonObject {
                put("current_position", 6.0)
                put("current_tilt_position", 49.5)
                put("supported_features", 15.0)
            }
        )

        assertEquals(6, cover.coverPosition)
        assertEquals(50, cover.tiltPosition)
        assertEquals(15, cover.supportedFeatures)
        assertTrue(cover.coverSupportsPosition)
    }

    @Test
    fun `other entity helpers accept float attributes and states`() {
        val light = HAEntity(
            entity_id = "light.template",
            state = "on",
            attributes = buildJsonObject {
                put("brightness", 127.0)
                put("color_temp_kelvin", "2700.0")
                put("min_color_temp_kelvin", 2000.0)
                put("max_color_temp_kelvin", 6500.0)
                put("rgb_color", JsonArray(listOf(JsonPrimitive(255.0), JsonPrimitive(128), JsonPrimitive("0.0"))))
            }
        )
        assertEquals(127, light.brightness)
        assertEquals(2700, light.colorTempKelvin)
        assertEquals(2000, light.minKelvin)
        assertEquals(6500, light.maxKelvin)
        assertEquals(listOf(255, 128, 0), light.rgbColor)

        val fan = HAEntity("fan.template", "on", buildJsonObject { put("percentage", 33.0) })
        assertEquals(33, fan.fanPercentage)

        val humidifier = HAEntity("humidifier.template", "on", buildJsonObject {
            put("min_humidity", 30.0)
            put("max_humidity", 80.0)
        })
        assertEquals(30, humidifier.minHumidity)
        assertEquals(80, humidifier.maxHumidity)

        val battery = HAEntity("sensor.vacuum_battery", "85.0")
        assertEquals(85, battery.stateIntOrNull)
        assertEquals(85, HAEntity("vacuum.robot", "docked", buildJsonObject { put("battery_level", 85.0) }).intAttribute("battery_level"))
        assertNull(HAEntity("sensor.vacuum_battery", "unavailable").stateIntOrNull)
    }

    @Test
    fun `whole float season and episode numbers drop the trailing zero`() {
        val player = HAEntity("media_player.tv", "playing", buildJsonObject {
            put("media_season", 2.0)
            put("media_episode", "7")
        })
        assertEquals("2", player.mediaSeason)
        assertEquals("7", player.mediaEpisode)
        assertEquals("Special", JsonPrimitive("Special").wholeNumberText)
        assertEquals("1.5", JsonPrimitive(1.5).wholeNumberText)
    }
}
