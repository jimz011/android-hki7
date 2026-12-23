package com.jimz011apps.hki7.data

import kotlinx.serialization.Serializable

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

/** Moves the item at [from] to [to], leaving the list unchanged for an out-of-range index. */
fun <T> List<T>.moved(from: Int, to: Int): List<T> {
    if (from !in indices || to !in indices || from == to) return this
    val out = toMutableList()
    out.add(to, out.removeAt(from))
    return out
}
