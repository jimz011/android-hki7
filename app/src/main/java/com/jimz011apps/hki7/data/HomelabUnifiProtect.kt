package com.jimz011apps.hki7.data

import java.util.Locale

/**
 * The UniFi Protect integration (`unifiprotect`) organised per device: cameras and doorbells with
 * their stream, controls, detection sensors and event entities; plus lights, sensors, chimes,
 * viewers and the NVR itself. Shown on the UniFi page next to the network gear when installed.
 */
enum class ProtectDeviceKind { CAMERA, DOORBELL, LIGHT, SENSOR, CHIME, VIEWER, LOCK, NVR, OTHER }

data class ProtectDevice(
    val deviceId: String,
    val name: String,
    /** The name Protect itself uses (before any rename in HA), as its media source titles cameras. */
    val protectName: String? = null,
    val model: String?,
    val firmware: String?,
    val kind: ProtectDeviceKind,
    /** The camera entity to view, high-resolution channel first. */
    val cameraId: String?,
    /** Every camera entity of the device (channels and package camera). */
    val cameraIds: List<String>,
    /** Things the user can change: switches, selects, numbers, lights, buttons, sirens, locks. */
    val controlIds: List<String>,
    /** Detection binary sensors (motion, person, vehicle, animal, package, doorbell ring …). */
    val detectionIds: List<String>,
    /** `event.*` entities (doorbell ring, motion and smart detections on recent HA). */
    val eventIds: List<String>,
    /** Remaining readings (storage, uptime, temperature …). */
    val sensorIds: List<String>,
) {
    val entityIds: List<String> get() = cameraIds + controlIds + detectionIds + eventIds + sensorIds
    val isCamera get() = kind == ProtectDeviceKind.CAMERA || kind == ProtectDeviceKind.DOORBELL
}

data class ProtectModel(val devices: List<ProtectDevice>) {
    val cameras get() = devices.filter { it.isCamera }
    val entityIds get() = devices.flatMap { it.entityIds }
    val isEmpty get() = devices.isEmpty()
}

private val CONTROL_DOMAINS = setOf("switch", "select", "number", "light", "button", "siren", "lock", "text", "media_player")

private fun isDetection(entry: HAEntityRegistryEntry, state: HAEntity?): Boolean {
    if (!entry.entity_id.startsWith("binary_sensor.")) return false
    val cls = state?.deviceClass
    if (cls in setOf("motion", "occupancy", "occupied", "sound", "presence")) return true
    val key = (entry.translation_key.orEmpty() + " " + entry.unique_id.orEmpty() + " " + entry.entity_id).lowercase(Locale.ROOT)
    return listOf("detected", "motion", "doorbell", "ring", "person", "vehicle", "animal", "package", "smart_obj", "smart_audio", "license", "face").any(key::contains)
}

fun buildProtectModel(
    registry: List<HAEntityRegistryEntry>,
    devices: List<HADeviceRegistryEntry>,
    states: Map<String, HAEntity>,
): ProtectModel {
    val entries = registry.filter { it.platform == HomelabPlatform.UNIFI_PROTECT && it.disabled_by == null && it.device_id != null }
    if (entries.isEmpty()) return ProtectModel(emptyList())
    val devicesById = devices.associateBy { it.id }
    val out = entries.groupBy { it.device_id!! }.mapNotNull { (deviceId, list) ->
        val device = devicesById[deviceId]
        val name = device?.let { it.name_by_user ?: it.name } ?: return@mapNotNull null
        val cameras = list.filter { it.entity_id.startsWith("camera.") }
            .sortedBy { e ->
                val k = (e.unique_id.orEmpty() + e.entity_id).lowercase(Locale.ROOT)
                when {
                    "package" in k -> 3
                    "insecure" in k -> 2
                    "high" in k || k.endsWith("_0") -> 0
                    "medium" in k || k.endsWith("_1") -> 1
                    else -> 1
                }
            }
            .map { it.entity_id }
        val detections = list.filter { isDetection(it, states[it.entity_id]) }.map { it.entity_id }
        val events = list.filter { it.entity_id.startsWith("event.") }.map { it.entity_id }
        val controls = list.filter { it.entity_id.substringBefore('.') in CONTROL_DOMAINS }
            // The reboot / unadopt buttons and debug switches are real but dangerous; keep them last.
            .sortedBy { e ->
                when (e.entity_id.substringBefore('.')) {
                    "switch", "light", "siren", "lock" -> 0
                    "select" -> 1
                    "number", "text" -> 2
                    "media_player" -> 3
                    else -> 4
                }
            }
            .map { it.entity_id }
        val rest = list.map { it.entity_id }.filter { it !in cameras && it !in detections && it !in events && it !in controls }
        val model = device.model
        val m = (model.orEmpty() + " " + name).lowercase(Locale.ROOT)
        val kind = when {
            "doorbell" in m || list.any { "doorbell" in it.entity_id || it.translation_key == "doorbell" } -> ProtectDeviceKind.DOORBELL
            cameras.isNotEmpty() -> ProtectDeviceKind.CAMERA
            "nvr" in m || "cloud key" in m || "dream" in m || model?.uppercase(Locale.ROOT)?.let { it.startsWith("UNVR") || it.startsWith("UDM") || it.startsWith("UCK") } == true -> ProtectDeviceKind.NVR
            "chime" in m -> ProtectDeviceKind.CHIME
            "viewport" in m || "viewer" in m -> ProtectDeviceKind.VIEWER
            "lock" in m || list.any { it.entity_id.startsWith("lock.") } -> ProtectDeviceKind.LOCK
            "light" in m || "flood" in m -> ProtectDeviceKind.LIGHT
            "sensor" in m || "sense" in m -> ProtectDeviceKind.SENSOR
            else -> ProtectDeviceKind.OTHER
        }
        ProtectDevice(
            deviceId = deviceId,
            name = name,
            protectName = device.name,
            model = model,
            firmware = device.sw_version,
            kind = kind,
            cameraId = cameras.firstOrNull(),
            cameraIds = cameras,
            controlIds = controls,
            detectionIds = detections,
            eventIds = events,
            sensorIds = rest
        )
    }
    val order = listOf(ProtectDeviceKind.DOORBELL, ProtectDeviceKind.CAMERA, ProtectDeviceKind.LIGHT, ProtectDeviceKind.SENSOR,
        ProtectDeviceKind.LOCK, ProtectDeviceKind.CHIME, ProtectDeviceKind.VIEWER, ProtectDeviceKind.NVR, ProtectDeviceKind.OTHER)
    return ProtectModel(out.sortedWith(compareBy({ order.indexOf(it.kind) }, { it.name.lowercase(Locale.ROOT) })))
}

/** One entry of a camera's event list: a detection turning on or an event entity firing. */
data class ProtectEvent(val entityId: String, val label: String, val atMillis: Long, val endMillis: Long?)
