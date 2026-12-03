package com.jimz011apps.hki7.data

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import java.util.UUID

const val DEVICE_CAMERA_FRONT = "front"
const val DEVICE_CAMERA_BACK = "back"
const val DEFAULT_DEVICE_CAMERA_STREAM_PORT = 2971
const val MIN_DEVICE_CAMERA_STREAM_PORT = 1024
const val MAX_DEVICE_CAMERA_STREAM_PORT = 65535

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class DevicePanelSettings(
    /** Off on new installs since 1.4.0. Always written out, so a stored choice never depends on
     *  whatever the default happens to be; older stores are fixed up by migrateLegacyDevicePanelJson. */
    @EncodeDefault val extraSensorsEnabled: Boolean = false,
    val cameraStreamEnabled: Boolean = false,
    val cameraFacing: String = DEVICE_CAMERA_FRONT,
    val streamPort: Int = DEFAULT_DEVICE_CAMERA_STREAM_PORT,
    /** Required on every MJPEG request. Empty until the stream is turned on. */
    val streamToken: String = "",
)

@Serializable
data class DevicePanelStore(
    val byInstanceId: Map<String, DevicePanelSettings> = emptyMap(),
)

fun DevicePanelSettings.clampedStreamPort(): Int =
    streamPort.coerceIn(MIN_DEVICE_CAMERA_STREAM_PORT, MAX_DEVICE_CAMERA_STREAM_PORT)

fun DevicePanelSettings.isFrontCamera(): Boolean = cameraFacing != DEVICE_CAMERA_BACK

fun newCameraStreamToken(): String = UUID.randomUUID().toString().replace("-", "")

fun DevicePanelSettings.withStreamToken(): DevicePanelSettings =
    if (streamToken.isNotBlank()) this else copy(streamToken = newCameraStreamToken())

fun sanitizeSsid(raw: String?): String {
    val trimmed = raw?.trim()?.removeSurrounding("\"")?.trim().orEmpty()
    if (trimmed.isEmpty() ||
        trimmed.equals("<unknown ssid>", ignoreCase = true) ||
        trimmed.equals("unknown ssid", ignoreCase = true)
    ) {
        return "unknown"
    }
    return trimmed
}

fun cameraStreamUrl(ip: String, port: Int, token: String): String {
    val clamped = port.coerceIn(MIN_DEVICE_CAMERA_STREAM_PORT, MAX_DEVICE_CAMERA_STREAM_PORT)
    return "http://$ip:$clamped/camera?token=$token"
}

fun DevicePanelSettings.cameraStreamUrlOrEmpty(ip: String): String {
    if (ip.isBlank() || streamToken.isBlank()) return ""
    return cameraStreamUrl(ip, clampedStreamPort(), streamToken)
}

internal fun sensorsRegistrationMarker(
    webhookId: String,
    extraSensorsEnabled: Boolean,
    cameraStreamEnabled: Boolean,
    revision: Int,
): String {
    val extra = if (extraSensorsEnabled) "x" else ""
    val camera = if (cameraStreamEnabled) "c" else ""
    return "$webhookId@$revision$extra$camera"
}
