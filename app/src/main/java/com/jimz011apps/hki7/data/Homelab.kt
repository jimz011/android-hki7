package com.jimz011apps.hki7.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.util.Locale
import kotlin.math.abs

/**
 * Shared plumbing for the home-lab features: the download, media, AdGuard and Ombi cards and the
 * UniFi and Unraid views.
 *
 * Everything here finds entities through the entity registry by integration (`platform`) and by
 * the integration's own stable keys (`translation_key`, the tail of `unique_id`), never by entity
 * id: entity ids follow the language HA was set up in and whatever the user renamed them to.
 */
object HomelabPlatform {
    const val SABNZBD = "sabnzbd"
    const val NZBGET = "nzbget"
    const val QBITTORRENT = "qbittorrent"
    const val TRANSMISSION = "transmission"
    const val UNIFI = "unifi"
    const val UNIFI_PROTECT = "unifiprotect"
    const val UNIFI_ACCESS = "unifi_access"
    const val PLEX = "plex"
    const val SONARR = "sonarr"
    const val RADARR = "radarr"
    const val LIDARR = "lidarr"
    const val ADGUARD = "adguard"
    const val OMBI = "ombi"
    /** The upcoming-media-card companion: recently added titles with posters. */
    const val PLEX_RECENTLY_ADDED = "plex_recently_added"

    val DOWNLOADERS = listOf(SABNZBD, NZBGET, QBITTORRENT, TRANSMISSION)

    /** Every Unraid integration in circulation: domalab's ha-unraid, its management-agent
     *  successor, and chris-mc1's GraphQL `unraid_api`. They overlap in what they expose. */
    val UNRAID = setOf("unraid", "unraid_api", "unraid_management_agent", "unraid_connect")

    /** The integrations that fill the UniFi view. */
    val UNIFI_VIEW = setOf(UNIFI, UNIFI_PROTECT, UNIFI_ACCESS)

    /** Community UniFi add-ons whose rules, networks and VPN switches belong on the UniFi view. */
    val UNIFI_EXTRAS = setOf("unifi_network_rules", "unifi_insights", "unifi_network")
}

/** Display name of an integration, for headings and the settings source toggles. */
fun homelabPlatformName(platform: String): String = when (platform) {
    HomelabPlatform.SABNZBD -> "SABnzbd"
    HomelabPlatform.NZBGET -> "NZBGet"
    HomelabPlatform.QBITTORRENT -> "qBittorrent"
    HomelabPlatform.TRANSMISSION -> "Transmission"
    HomelabPlatform.UNIFI -> "UniFi Network"
    HomelabPlatform.PLEX -> "Plex"
    HomelabPlatform.PLEX_RECENTLY_ADDED -> "Plex Recently Added"
    HomelabPlatform.SONARR -> "Sonarr"
    HomelabPlatform.RADARR -> "Radarr"
    HomelabPlatform.LIDARR -> "Lidarr"
    HomelabPlatform.ADGUARD -> "AdGuard Home"
    HomelabPlatform.OMBI -> "Ombi"
    IntegrationPlatform.GITHUB -> "GitHub"
    IntegrationPlatform.UPTIME_KUMA -> "Uptime Kuma"
    IntegrationPlatform.UPTIMEROBOT -> "UptimeRobot"
    IntegrationPlatform.XBOX -> "Xbox"
    IntegrationPlatform.SPEEDTEST -> "Speedtest.net"
    IntegrationPlatform.APCUPSD -> "APC UPS Daemon"
    IntegrationPlatform.NUT -> "Network UPS Tools"
    IntegrationPlatform.RADIO_BROWSER -> "Radio Browser"
    else -> platform.replace('_', ' ').replaceFirstChar { it.titlecase(Locale.getDefault()) }
}

/** Icon for an integration: its brand mark where Simple Icons has one. */
fun homelabPlatformIcon(platform: String): String = when (platform) {
    HomelabPlatform.SABNZBD -> "mdi:download-network"
    HomelabPlatform.NZBGET -> "mdi:tray-arrow-down"
    HomelabPlatform.QBITTORRENT -> "si:qbittorrent"
    HomelabPlatform.TRANSMISSION -> "si:transmission"
    HomelabPlatform.UNIFI -> "si:ubiquiti"
    HomelabPlatform.PLEX, HomelabPlatform.PLEX_RECENTLY_ADDED -> "si:plex"
    HomelabPlatform.SONARR -> "si:sonarr"
    HomelabPlatform.RADARR -> "si:radarr"
    HomelabPlatform.LIDARR -> "mdi:music-box-multiple"
    HomelabPlatform.ADGUARD -> "si:adguard"
    HomelabPlatform.OMBI -> "mdi:ticket"
    in HomelabPlatform.UNRAID -> "si:unraid"
    IntegrationPlatform.GITHUB -> "si:github"
    IntegrationPlatform.UPTIME_KUMA -> "si:uptimekuma"
    IntegrationPlatform.UPTIMEROBOT -> "mdi:robot-outline"
    IntegrationPlatform.XBOX -> "mdi:microsoft-xbox"
    IntegrationPlatform.SPEEDTEST -> "si:speedtest"
    IntegrationPlatform.APCUPSD, IntegrationPlatform.NUT -> "mdi:power-plug-battery"
    IntegrationPlatform.RADIO_BROWSER -> "mdi:radio"
    else -> "mdi:server"
}

/** The registry's integration-defined keys for an entry, normalised for suffix matching. */
internal fun HAEntityRegistryEntry.keyCandidates(): List<String> = listOfNotNull(
    translation_key,
    unique_id,
    entity_id.substringAfter('.')
).map { it.lowercase(Locale.ROOT).replace('-', '_') }

/**
 * Whether [this] entry is the integration's [key]: an exact translation key, or a unique id or
 * object id that ends in `_key`. Suffix matching keeps "queue" from catching "queue_count".
 */
internal fun HAEntityRegistryEntry.isKey(key: String): Boolean {
    val k = key.lowercase(Locale.ROOT)
    if (translation_key?.lowercase(Locale.ROOT) == k) return true
    return keyCandidates().any { it == k || it.endsWith("_$k") }
}

internal fun List<HAEntityRegistryEntry>.findKey(domain: String, vararg keys: String): HAEntityRegistryEntry? {
    for (key in keys) {
        firstOrNull { it.entity_id.startsWith("$domain.") && it.disabled_by == null && it.isKey(key) }
            ?.let { return it }
    }
    return null
}

// ─────────────────────────────────────────────────────────────────────────────
// Values and units
// ─────────────────────────────────────────────────────────────────────────────

val HAEntity.numberValue: Double?
    get() = state.replace(',', '.').toDoubleOrNull()

val HAEntity.unit: String?
    get() = (attributes?.get("unit_of_measurement") as? JsonPrimitive)?.contentOrNull

val HAEntity.isUnavailable: Boolean
    get() = state == "unavailable" || state == "unknown"

fun HAEntity.attrString(name: String): String? =
    (attributes?.get(name) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

/** Bytes per second from a value in [unit] ("MB/s", "kB/s", "Mbit/s", …). Assumes MB/s when the
 *  integration gave no unit, which is what SABnzbd and NZBGet report by default. */
fun rateBytesPerSecond(value: Double, unit: String?): Double {
    val u = unit?.trim().orEmpty()
    val isBits = u.contains("bit", ignoreCase = true) || (u.contains("b/s") && !u.contains("B/s"))
    val base = when (u.firstOrNull()?.lowercaseChar()) {
        'k' -> if (u.contains("i")) 1024.0 else 1000.0
        'm' -> if (u.contains("iB")) 1024.0 * 1024 else 1_000_000.0
        'g' -> if (u.contains("iB")) 1024.0 * 1024 * 1024 else 1_000_000_000.0
        'b' -> 1.0
        null -> 1_000_000.0
        else -> 1.0
    }
    return value * base / if (isBits) 8.0 else 1.0
}

/** Bytes from a size in [unit] ("GB", "MiB", …). Assumes [defaultUnit] when none is given. */
fun sizeBytes(value: Double, unit: String?, defaultUnit: String = "GB"): Double {
    val u = (unit?.trim()?.takeIf { it.isNotEmpty() } ?: defaultUnit)
    val binary = u.contains("i")
    val step = if (binary) 1024.0 else 1000.0
    val power = when (u.firstOrNull()?.uppercaseChar()) {
        'K' -> 1; 'M' -> 2; 'G' -> 3; 'T' -> 4; 'P' -> 5
        else -> 0
    }
    var result = value
    repeat(power) { result *= step }
    return result
}

fun HAEntity.rateOrNull(): Double? = numberValue?.let { rateBytesPerSecond(it, unit) }
fun HAEntity.sizeOrNull(defaultUnit: String = "GB"): Double? = numberValue?.let { sizeBytes(it, unit, defaultUnit) }

fun formatBytes(bytes: Double?, locale: Locale = Locale.getDefault()): String {
    if (bytes == null || bytes.isNaN()) return "—"
    val units = listOf("B", "KB", "MB", "GB", "TB", "PB")
    var value = abs(bytes)
    var index = 0
    while (value >= 1000 && index < units.lastIndex) {
        value /= 1000
        index++
    }
    val pattern = if (value >= 100 || index == 0) "%.0f %s" else "%.1f %s"
    return String.format(locale, pattern, if (bytes < 0) -value else value, units[index])
}

fun formatRate(bytesPerSecond: Double?, locale: Locale = Locale.getDefault()): String =
    if (bytesPerSecond == null) "—" else formatBytes(bytesPerSecond, locale) + "/s"

/** "2 h 05 m" / "12 m" / "45 s" — compact, for ETAs. */
fun formatEta(seconds: Long?): String? {
    if (seconds == null || seconds <= 0) return null
    val days = seconds / 86_400
    val hours = (seconds % 86_400) / 3600
    val minutes = (seconds % 3600) / 60
    return when {
        days > 0 -> "${days}d ${hours}h"
        hours > 0 -> "${hours}h ${minutes.toString().padStart(2, '0')}m"
        minutes > 0 -> "${minutes}m"
        else -> "${seconds}s"
    }
}

/** "1:23:45", "0:05:00" or "3 days, 2:00:00" (Python timedelta) to seconds. */
fun parseDurationSeconds(text: String?): Long? {
    if (text.isNullOrBlank()) return null
    text.toLongOrNull()?.let { return it }
    val dayMatch = Regex("""(\d+)\s+days?,\s*""").find(text)
    val days = dayMatch?.groupValues?.get(1)?.toLongOrNull() ?: 0
    val rest = if (dayMatch != null) text.substring(dayMatch.range.last + 1) else text
    val parts = rest.trim().split(':').mapNotNull { it.substringBefore('.').toLongOrNull() }
    val clock = when (parts.size) {
        3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
        2 -> parts[0] * 60 + parts[1]
        else -> return if (days > 0) days * 86_400 else null
    }
    return days * 86_400 + clock
}

// ─────────────────────────────────────────────────────────────────────────────
// Lenient JSON access for service responses
// ─────────────────────────────────────────────────────────────────────────────

internal fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
internal fun JsonElement?.num(): Double? = (this as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.trim()?.removeSuffix("%")?.toDoubleOrNull() }
internal fun JsonElement?.bool(): Boolean? = (this as? JsonPrimitive)?.let { it.booleanOrNull ?: it.contentOrNull?.lowercase()?.let { s -> s == "true" || s == "1" } }
internal fun JsonElement?.obj(): JsonObject? = this as? JsonObject
internal fun JsonElement?.arr(): JsonArray? = this as? JsonArray

/**
 * The map of items in a service response, wherever the integration put it. HA's media services
 * answer `{"episodes": {title: {...}}}`, qBittorrent `{"torrents": {...}}`, and older builds the
 * bare map; a list is accepted too. Each item is paired with its key (usually the title).
 */
internal fun JsonObject?.responseItems(vararg wrapperKeys: String): List<Pair<String, JsonObject>> {
    if (this == null) return emptyList()
    for (key in wrapperKeys) {
        when (val wrapped = this[key]) {
            is JsonObject -> return wrapped.entries.mapNotNull { (k, v) -> (v as? JsonObject)?.let { k to it } }
            is JsonArray -> return wrapped.mapIndexedNotNull { i, v -> (v as? JsonObject)?.let { (it["title"].str() ?: it["name"].str() ?: "$i") to it } }
            else -> Unit
        }
    }
    // Unknown wrapper: descend through single-key objects (e.g. keyed by instance) to the items.
    val values = entries.mapNotNull { (k, v) -> (v as? JsonObject)?.let { k to it } }
    if (values.size == 1 && values[0].second.values.all { it is JsonObject }) {
        return values[0].second.responseItems(*wrapperKeys)
    }
    return values
}
