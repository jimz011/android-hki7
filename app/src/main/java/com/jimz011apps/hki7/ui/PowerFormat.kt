package com.jimz011apps.hki7.ui

import com.jimz011apps.hki7.data.HAEntity
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale

/**
 * A power sensor's reading in watts, or null when it is not a usable power reading (unavailable,
 * non-numeric, or a unit that is not power). kW and MW are converted so sources mix freely.
 */
internal fun HAEntity.powerWatts(): Double? {
    val value = state.trim().toDoubleOrNull()?.takeIf(Double::isFinite) ?: return null
    val unit = attributes?.get("unit_of_measurement")?.jsonPrimitive?.contentOrNull?.trim()
    return when (unit?.lowercase(Locale.ROOT)) {
        null, "", "w" -> value
        "kw" -> value * 1_000
        "mw" -> if (unit == "mW") value / 1_000 else value * 1_000_000
        else -> null
    }
}

/** Sum of every usable reading in [entities], or null when none of them reads. */
internal fun totalPowerWatts(entities: List<HAEntity>): Double? =
    entities.mapNotNull { it.powerWatts() }.takeIf { it.isNotEmpty() }?.sum()

/**
 * Compact power label with at most one decimal and no space: "440W", "12.5W", "1500W", "12.3kW".
 * Watts up to 10 kW, since a room or a single device rarely goes beyond that and "2350W" reads
 * better beside a temperature than "2.4kW" does.
 */
internal fun formatPowerWatts(watts: Double): String {
    val (value, unit) = if (kotlin.math.abs(watts) >= 10_000) watts / 1_000 to "kW" else watts to "W"
    val text = String.format(Locale.US, "%.1f", value).removeSuffix(".0")
    return if (text == "-0") "0$unit" else "$text$unit"
}

/** A sensor that reports power (not energy): device_class power, or a W/kW/MW unit. */
internal fun HAEntity.isPowerSensor(): Boolean {
    if (!entity_id.startsWith("sensor.")) return false
    if (deviceClass?.equals("power", ignoreCase = true) == true) return true
    val unit = attributes?.get("unit_of_measurement")?.jsonPrimitive?.contentOrNull?.trim()?.lowercase(Locale.ROOT)
    return unit == "w" || unit == "kw" || unit == "mw"
}

/** "300W" for the button's chosen power sensor, or null when none is set or it does not read. */
internal fun powerLabel(powerEntityId: String?, allEntities: List<HAEntity>): String? {
    val id = powerEntityId?.takeIf(String::isNotBlank) ?: return null
    return allEntities.firstOrNull { it.entity_id == id }?.powerWatts()?.let(::formatPowerWatts)
}

/**
 * The power sensor that most likely measures [entityId]: a PowerCalc sensor made for it (PowerCalc
 * names its source in the `source_entity` attribute, or shares the source's device), else a power
 * sensor on the same device, as a smart plug has. Null when nothing fits.
 */
internal fun guessPowerEntityId(
    entityId: String?,
    allEntities: List<HAEntity>,
    registry: List<com.jimz011apps.hki7.data.HAEntityRegistryEntry>
): String? = PowerSensorIndex.build(allEntities, registry).guessFor(entityId)

/**
 * The power sensors of a home, indexed so [guessPowerEntityId]'s answer is a map lookup. Buttons
 * whose power sensor was never chosen show this guess, the same one their settings offer, so they
 * must not scan every entity per button.
 *
 * Built from the entities' structure only (which sensors report power, their `source_entity`, and
 * the registry), so it can be kept and reused until one of those changes.
 */
internal class PowerSensorIndex private constructor(
    private val powerCalcBySource: Map<String, String>,
    private val otherBySource: Map<String, String>,
    private val powerCalcByDevice: Map<String, String>,
    private val otherByDevice: Map<String, String>,
    private val deviceByEntity: Map<String, String>,
) {
    /** A PowerCalc sensor made for [entityId], any sensor naming it as source, then the same for its device. */
    fun guessFor(entityId: String?): String? {
        if (entityId.isNullOrBlank() || entityId.startsWith("sensor.")) return null
        val deviceId = deviceByEntity[entityId]
        return powerCalcBySource[entityId]
            ?: otherBySource[entityId]
            ?: deviceId?.let(powerCalcByDevice::get)
            ?: deviceId?.let(otherByDevice::get)
    }

    companion object {
        val EMPTY = PowerSensorIndex(emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap())

        /** What the index depends on per power sensor; equal signatures build equal indexes. */
        fun signature(allEntities: List<HAEntity>): List<Pair<String, String?>> =
            allEntities.filter { it.isPowerSensor() }.map { it.entity_id to it.sourceEntity() }

        fun build(
            allEntities: List<HAEntity>,
            registry: List<com.jimz011apps.hki7.data.HAEntityRegistryEntry>,
        ): PowerSensorIndex = fromSignature(signature(allEntities), registry)

        fun fromSignature(
            powerSensors: List<Pair<String, String?>>,
            registry: List<com.jimz011apps.hki7.data.HAEntityRegistryEntry>,
        ): PowerSensorIndex {
            val byId = registry.associateBy { it.entity_id }
            val powerCalcBySource = mutableMapOf<String, String>()
            val otherBySource = mutableMapOf<String, String>()
            val powerCalcByDevice = mutableMapOf<String, String>()
            val otherByDevice = mutableMapOf<String, String>()
            // putIfAbsent keeps the first sensor in entity order, as the scan it replaces did.
            for ((sensorId, source) in powerSensors) {
                val entry = byId[sensorId]
                val powerCalc = entry?.platform == "powercalc"
                if (!source.isNullOrBlank()) {
                    (if (powerCalc) powerCalcBySource else otherBySource).putIfAbsent(source, sensorId)
                }
                val deviceId = entry?.device_id?.takeIf(String::isNotBlank) ?: continue
                (if (powerCalc) powerCalcByDevice else otherByDevice).putIfAbsent(deviceId, sensorId)
            }
            val deviceByEntity = registry.mapNotNull { e ->
                e.device_id?.takeIf(String::isNotBlank)?.let { e.entity_id to it }
            }.toMap()
            return PowerSensorIndex(powerCalcBySource, otherBySource, powerCalcByDevice, otherByDevice, deviceByEntity)
        }
    }
}

private fun HAEntity.sourceEntity(): String? =
    attributes?.get("source_entity")?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }

/**
 * The power sensor a button shows: the one chosen in its settings, none when that was cleared
 * (blank), and otherwise the guess its settings would offer. Cameras and vacuums have no power
 * line, so they never get a guess, as in their settings.
 */
internal fun effectivePowerEntityId(entityId: String, chosen: String?, index: PowerSensorIndex): String? = when {
    chosen != null -> chosen.takeIf(String::isNotBlank)
    entityId.startsWith("camera.") || entityId.startsWith("vacuum.") -> null
    else -> index.guessFor(entityId)
}
