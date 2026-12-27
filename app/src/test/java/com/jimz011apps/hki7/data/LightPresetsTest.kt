package com.jimz011apps.hki7.data

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LightPresetsTest {
    private fun light(vararg modes: String, min: Int? = null, max: Int? = null) = HAEntity(
        entity_id = "light.test",
        state = "off",
        attributes = buildJsonObject {
            put("supported_color_modes", buildJsonArray { modes.forEach { add(JsonPrimitive(it)) } })
            min?.let { put("min_color_temp_kelvin", it) }
            max?.let { put("max_color_temp_kelvin", it) }
        }
    )

    @Test
    fun defaultsFollowWhatTheLightSupports() {
        val both = defaultLightPresets(light("color_temp", "hs", min = 2000, max = 6500))
        assertEquals(listOf(2000, 3500, 5000, 6500), both.mapNotNull { it.kelvin })
        assertEquals(4, both.count { it.isColor })
        assertEquals(both.size, both.map { it.id }.distinct().size)

        assertTrue(defaultLightPresets(light("color_temp")).let { it.size == 4 && it.all(HKILightPreset::isTemperature) })
        assertTrue(defaultLightPresets(light("rgbw")).let { it.size == 4 && it.all(HKILightPreset::isColor) })
        assertTrue(defaultLightPresets(light("brightness")).isEmpty())
        assertTrue(defaultLightPresets(light("onoff")).isEmpty())
    }

    @Test
    fun temperaturesStayInTheLightsOwnRange() {
        assertEquals(listOf(2202, 2801, 3401, 4000), defaultLightPresets(light("color_temp", min = 2202, max = 4000)).map { it.kelvin })
        assertEquals(listOf(2700), defaultLightPresets(light("color_temp", min = 2700, max = 2700)).map { it.kelvin })
    }

    @Test
    fun savedListReplacesDefaultsEvenWhenEmpty() {
        val light = light("color_temp", "hs")
        val own = listOf(HKILightPreset(id = "a", kelvin = 3000))
        assertEquals(defaultLightPresets(light), emptyMap<String, List<HKILightPreset>>().presetsFor(light))
        assertEquals(own, mapOf(light.entity_id to own).presetsFor(light))
        assertTrue(mapOf(light.entity_id to emptyList<HKILightPreset>()).presetsFor(light).isEmpty())
    }

    @Test
    fun unsupportedSavedPresetsAreHidden() {
        val saved = listOf(HKILightPreset(id = "a", kelvin = 3000), HKILightPreset(id = "b", rgb = listOf(1, 2, 3)))
        assertEquals(listOf("a"), saved.supportedBy(light("color_temp")).map { it.id })
        assertEquals(listOf("b"), saved.supportedBy(light("hs")).map { it.id })
    }

    @Test
    fun swatchesMakeEvenRows() {
        assertEquals(4, lightPresetColumns(8, 6))
        assertEquals(4, lightPresetColumns(4, 6))
        assertEquals(5, lightPresetColumns(9, 6))
        assertEquals(6, lightPresetColumns(20, 6))
        assertEquals(1, lightPresetColumns(0, 6))
    }
}
