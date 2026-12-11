package com.jimz011apps.hki7.data

import java.util.Locale

/** A UniFi Access door or hub, or the system as a whole (its lockdown and evacuation switches). */
data class AccessDevice(
    val deviceId: String,
    val name: String,
    val model: String?,
    /** Door lock, unlock button, rules and other things to control. */
    val controlIds: List<String>,
    /** Door position, access and doorbell events, other readings. */
    val readingIds: List<String>,
    /** Switches that act on every door at once. */
    val emergencyIds: Set<String>,
) {
    val entityIds get() = controlIds + readingIds
}

private val ACCESS_CONTROL_DOMAINS = listOf("lock", "cover", "button", "switch", "select", "number")

/** Every door and hub of UniFi Access, doors first. */
fun buildAccessDevices(
    registry: List<HAEntityRegistryEntry>,
    devices: List<HADeviceRegistryEntry>,
): List<AccessDevice> {
    val devicesById = devices.associateBy { it.id }
    return registry
        .filter { it.platform == HomelabPlatform.UNIFI_ACCESS && it.disabled_by == null && it.device_id != null }
        .groupBy { it.device_id!! }
        .map { (id, entries) ->
            val device = devicesById[id]
            val (controls, readings) = entries.partition { it.entity_id.substringBefore('.') in ACCESS_CONTROL_DOMAINS }
            AccessDevice(
                deviceId = id,
                name = device?.name_by_user ?: device?.name ?: "UniFi Access",
                model = device?.model,
                controlIds = controls.sortedBy { ACCESS_CONTROL_DOMAINS.indexOf(it.entity_id.substringBefore('.')) }.map { it.entity_id },
                readingIds = readings.map { it.entity_id },
                emergencyIds = controls.filter { e ->
                    val key = (e.translation_key ?: e.unique_id ?: e.entity_id).lowercase(Locale.ROOT)
                    e.entity_id.startsWith("switch.") && ("lockdown" in key || "evacuation" in key)
                }.mapTo(mutableSetOf()) { it.entity_id },
            )
        }
        .sortedWith(compareBy({ it.emergencyIds.isNotEmpty() }, { it.name.lowercase(Locale.ROOT) }))
}
