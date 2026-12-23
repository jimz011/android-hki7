package com.jimz011apps.hki7.data

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.util.Locale

/*
 * Entity resolution for the integration widgets added in 1.4.3: GitHub, Uptime Kuma / UptimeRobot,
 * Xbox, Speedtest.net, UPS (APC UPS Daemon / Network UPS Tools) and Radio Browser. Every one of
 * these reads Home Assistant's own integration entities (matched by translation key, which
 * survives renames, see [isKey]); Radio Browser has no entities and is browsed as a media source.
 */

object IntegrationPlatform {
    const val GITHUB = "github"
    const val UPTIME_KUMA = "uptime_kuma"
    const val UPTIMEROBOT = "uptimerobot"
    const val XBOX = "xbox"
    const val SPEEDTEST = "speedtestdotnet"
    const val APCUPSD = "apcupsd"
    const val NUT = "nut"
    const val RADIO_BROWSER = "radio_browser"

    val UPTIME = listOf(UPTIME_KUMA, UPTIMEROBOT)
    val UPS = listOf(APCUPSD, NUT)
}

/** One device of an integration (a repository, a monitor, a console, a person, a UPS) and its entities. */
data class IntegrationDevice(
    val id: String,
    val name: String,
    val platform: String,
    val entries: List<HAEntityRegistryEntry>,
    val configurationUrl: String? = null,
    val model: String? = null,
) {
    fun find(domain: String, vararg keys: String): String? = entries.findKey(domain, *keys)?.entity_id
    fun first(domain: String): String? = entries.firstOrNull { it.entity_id.startsWith("$domain.") && it.disabled_by == null }?.entity_id
    fun has(domain: String): Boolean = first(domain) != null
    val entityIds: List<String> get() = entries.filter { it.disabled_by == null }.map { it.entity_id }
}

/** The devices of [platforms] in [registry], each with a readable name, sorted by name. */
fun integrationDevices(
    registry: List<HAEntityRegistryEntry>,
    devices: List<HADeviceRegistryEntry>,
    platforms: Collection<String>,
): List<IntegrationDevice> {
    val byId = devices.associateBy { it.id }
    return registry
        .filter { it.platform in platforms && it.disabled_by == null }
        .groupBy { it.device_id ?: it.config_entry_id ?: it.platform.orEmpty() }
        .map { (key, entries) ->
            val device = byId[key]
            val platform = entries.first().platform.orEmpty()
            IntegrationDevice(
                id = key,
                name = device?.name_by_user?.takeIf { it.isNotBlank() } ?: device?.name?.takeIf { it.isNotBlank() }
                    ?: homelabPlatformName(platform),
                platform = platform,
                entries = entries,
                configurationUrl = device?.configuration_url,
                model = device?.model
            )
        }
        .sortedBy { it.name.lowercase(Locale.ROOT) }
}

// ─────────────────────────────────────────────────────────────────────────────
// Uptime monitors
// ─────────────────────────────────────────────────────────────────────────────

enum class UptimeStatus { UP, DOWN, PENDING, MAINTENANCE, PAUSED, UNKNOWN }

/**
 * A monitor's state from either integration. Uptime Kuma's status sensor is `up`, `down`,
 * `pending` or `maintenance`; UptimeRobot's is `up`, `down`, `seems_down`, `pause`, `started` or
 * `not_checked_yet`, with a connectivity binary sensor beside it.
 */
fun uptimeStatusOf(statusState: String?, connectivityState: String?): UptimeStatus {
    when (statusState?.lowercase(Locale.ROOT)) {
        "up", "started" -> return UptimeStatus.UP
        "down", "seems_down" -> return UptimeStatus.DOWN
        "pending", "not_checked_yet" -> return UptimeStatus.PENDING
        "maintenance" -> return UptimeStatus.MAINTENANCE
        "pause", "paused" -> return UptimeStatus.PAUSED
    }
    return when (connectivityState) {
        "on" -> UptimeStatus.UP
        "off" -> UptimeStatus.DOWN
        else -> UptimeStatus.UNKNOWN
    }
}

/** Worst first: what needs looking at comes to the top of a list sorted by status. */
fun UptimeStatus.severity(): Int = when (this) {
    UptimeStatus.DOWN -> 0
    UptimeStatus.PENDING -> 1
    UptimeStatus.UNKNOWN -> 2
    UptimeStatus.MAINTENANCE -> 3
    UptimeStatus.PAUSED -> 4
    UptimeStatus.UP -> 5
}

// ─────────────────────────────────────────────────────────────────────────────
// UPS
// ─────────────────────────────────────────────────────────────────────────────

enum class UpsPowerState { ONLINE, CHARGING, ON_BATTERY, LOW_BATTERY, OFFLINE, UNKNOWN }

/**
 * A UPS's power state from its status text: APC UPS Daemon says `ONLINE`, `ONBATT`, `LOWBATT`,
 * `COMMLOST`; NUT's raw status is flags like `OL CHRG`, `OB LB`, and its display sensor says
 * "Online", "On Battery", "Low Battery".
 */
fun upsPowerState(raw: String?): UpsPowerState {
    val text = raw?.trim()?.uppercase(Locale.ROOT).orEmpty()
    if (text.isEmpty() || text == "UNAVAILABLE" || text == "UNKNOWN") return UpsPowerState.UNKNOWN
    val tokens = text.split(' ', ',', '_').filter { it.isNotEmpty() }.toSet()
    return when {
        "LB" in tokens || "LOWBATT" in tokens || "LOW BATTERY" in text -> UpsPowerState.LOW_BATTERY
        "OB" in tokens || "ONBATT" in tokens || "ON BATTERY" in text || "DISCHRG" in tokens -> UpsPowerState.ON_BATTERY
        "COMMLOST" in tokens || "OFF" in tokens || "SHUTTING" in tokens || "OFFLINE" in tokens -> UpsPowerState.OFFLINE
        "CHRG" in tokens || "CHARGING" in text -> UpsPowerState.CHARGING
        "OL" in tokens || "ONLINE" in tokens || text.startsWith("ONLINE") -> UpsPowerState.ONLINE
        else -> UpsPowerState.UNKNOWN
    }
}

/** A runtime reading in minutes from its value and unit (APC reports minutes, NUT seconds). */
fun runtimeMinutes(value: Double?, unit: String?): Double? {
    value ?: return null
    return when (unit?.trim()?.lowercase(Locale.ROOT)) {
        "s", "sec", "seconds" -> value / 60.0
        "h", "hr", "hours" -> value * 60.0
        "d", "days" -> value * 1440.0
        else -> value
    }
}

/** "1 h 05 min" / "42 min" for a runtime in minutes. */
fun formatRuntime(minutes: Double?): String? {
    minutes ?: return null
    val total = minutes.toLong().coerceAtLeast(0)
    return if (total >= 60) "${total / 60} h ${"%02d".format(total % 60)} min" else "$total min"
}

// ─────────────────────────────────────────────────────────────────────────────
// Xbox
// ─────────────────────────────────────────────────────────────────────────────

/** A console has a media player or remote; anything else the integration makes is a person. */
fun IntegrationDevice.isXboxConsole(): Boolean = has("media_player") || has("remote")

/** The Xbox remote's button commands (pythonxbox's InputKeyType names). */
object XboxButtons {
    const val A = "A"
    const val B = "B"
    const val X = "X"
    const val Y = "Y"
    const val UP = "Up"
    const val DOWN = "Down"
    const val LEFT = "Left"
    const val RIGHT = "Right"
    const val MENU = "Menu"
    const val VIEW = "View"
    const val NEXUS = "Nexus"
}

// ─────────────────────────────────────────────────────────────────────────────
// Radio Browser
// ─────────────────────────────────────────────────────────────────────────────

const val RADIO_BROWSER_ROOT = "media-source://radio_browser"

/** A radio station saved on a Radio Browser widget. */
@kotlinx.serialization.Serializable
data class RadioStationRef(val id: String, val title: String, val thumbnail: String? = null)

fun decodeRadioStations(raw: String?): List<RadioStationRef> =
    raw?.let { runCatching { appJson.decodeFromString<List<RadioStationRef>>(it) }.getOrNull() }.orEmpty()

fun encodeRadioStations(list: List<RadioStationRef>): String = appJson.encodeToString(list)
