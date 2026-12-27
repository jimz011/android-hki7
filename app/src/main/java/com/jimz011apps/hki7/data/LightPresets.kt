package com.jimz011apps.hki7.data

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/**
 * One saved light favourite: either a colour ([rgb]) or a colour temperature ([kelvin]). Presets
 * are kept per light entity (see [PreferencesManager.lightPresets]) in the user's order.
 */
@Serializable
data class HKILightPreset(
    val id: String,
    val rgb: List<Int>? = null,
    val kelvin: Int? = null
) {
    val isColor: Boolean get() = rgb != null && rgb.size >= 3
    val isTemperature: Boolean get() = !isColor && kelvin != null
}

private const val DEFAULT_TEMPERATURE_COUNT = 4

/** Blue, purple, pink and red, the colours Home Assistant's own light dialog starts with. */
private val DefaultPresetColors = listOf(
    listOf(127, 172, 255),
    listOf(215, 150, 255),
    listOf(255, 158, 243),
    listOf(255, 110, 84)
)

/**
 * The favourites a light shows until the user changes them, as in Home Assistant: four colour
 * temperatures spread over the light's own range and four colours, each only when the light
 * supports it. Ids are fixed, so a swatch keeps its identity once the list is edited and saved.
 */
fun defaultLightPresets(light: HAEntity): List<HKILightPreset> = buildList {
    if (light.supportsColorTemp) {
        val min = light.minKelvin ?: 2000
        val max = (light.maxKelvin ?: 6500).coerceAtLeast(min)
        val step = (max - min) / (DEFAULT_TEMPERATURE_COUNT - 1f)
        List(DEFAULT_TEMPERATURE_COUNT) { (min + step * it).roundToInt() }.distinct()
            .forEach { add(HKILightPreset(id = "default_k$it", kelvin = it)) }
    }
    if (light.supportsColor) {
        DefaultPresetColors.forEach { add(HKILightPreset(id = "default_" + it.joinToString("_"), rgb = it)) }
    }
}

/** The light's saved favourites, or the defaults while it has none of its own. A saved empty list
 *  means the user removed every swatch, so it stays empty. */
fun Map<String, List<HKILightPreset>>.presetsFor(light: HAEntity): List<HKILightPreset> =
    this[light.entity_id] ?: defaultLightPresets(light)

/** Only the presets the light can show: colours need colour support, temperatures need CT. */
fun List<HKILightPreset>.supportedBy(light: HAEntity): List<HKILightPreset> =
    filter { (it.isColor && light.supportsColor) || (it.isTemperature && light.supportsColorTemp) }

/** Swatches per row for [count] of them when [fit] fit side by side: two even rows rather than a
 *  full one with a few left over (the eight defaults make 4 + 4). */
fun lightPresetColumns(count: Int, fit: Int): Int {
    val max = fit.coerceAtLeast(1)
    return if (count <= max) count.coerceAtLeast(1) else ((count + 1) / 2).coerceAtMost(max)
}

/** Moves the item at [from] to [to], leaving the list unchanged for an out-of-range index. */
fun <T> List<T>.moved(from: Int, to: Int): List<T> {
    if (from !in indices || to !in indices || from == to) return this
    val out = toMutableList()
    out.add(to, out.removeAt(from))
    return out
}
