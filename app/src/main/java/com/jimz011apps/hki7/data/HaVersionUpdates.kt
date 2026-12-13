package com.jimz011apps.hki7.data

import com.jimz011apps.hki7.BuildConfig
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Duration.Companion.seconds

/**
 * Whether a newer Home Assistant than the connected one is out, for the line at the bottom of
 * Settings and on the About page.
 *
 * The Version integration's sensors come first, because they follow the channel the user chose
 * for them. When none are installed, Home Assistant's own version files are read instead.
 */

/** Home Assistant's release channels, in the order their builds get newer. */
enum class HaReleaseChannel { STABLE, BETA, DEV }

private val HA_VERSION = Regex("""^(\d+)\.(\d+)(?:\.(\d+))?(?:(?:\.?dev(\d+))|(?:b(\d+)))?$""")

private data class ParsedHaVersion(val parts: List<Long>, val stage: Int, val build: Long)

private fun parseHaVersion(raw: String): ParsedHaVersion? {
    val match = HA_VERSION.matchEntire(raw.trim()) ?: return null
    val (major, minor, patch, dev, beta) = match.destructured
    val parts = listOf(major, minor, patch.ifEmpty { "0" }).map { it.toLongOrNull() ?: return null }
    return when {
        dev.isNotEmpty() -> ParsedHaVersion(parts, 0, dev.toLongOrNull() ?: 0)
        beta.isNotEmpty() -> ParsedHaVersion(parts, 1, beta.toLongOrNull() ?: 0)
        else -> ParsedHaVersion(parts, 2, 0)
    }
}

/** True for anything Home Assistant would call a version: 2026.12.2, 2026.12.0b3, 2027.1.0.dev2026121203. */
internal fun isHaVersion(raw: String): Boolean = parseHaVersion(raw) != null

/**
 * Orders two Home Assistant versions the way Home Assistant does: a dev build comes before the
 * betas of the same release, and the betas before the release itself. Null when either side is
 * not a version at all (a sensor reading "unavailable").
 */
internal fun compareHaVersions(a: String, b: String): Int? {
    val left = parseHaVersion(a) ?: return null
    val right = parseHaVersion(b) ?: return null
    for (i in left.parts.indices) {
        val diff = left.parts[i].compareTo(right.parts[i])
        if (diff != 0) return diff
    }
    if (left.stage != right.stage) return left.stage.compareTo(right.stage)
    return left.build.compareTo(right.build)
}

/** The channel a version was published on: dev builds and betas say so in the version itself. */
internal fun haReleaseChannelOf(version: String): HaReleaseChannel = when (parseHaVersion(version)?.stage) {
    0 -> HaReleaseChannel.DEV
    1 -> HaReleaseChannel.BETA
    else -> HaReleaseChannel.STABLE
}

/** One Version-integration sensor that reports a version published somewhere. */
internal data class HaVersionReading(
    val entityId: String,
    val version: String,
    val channel: HaReleaseChannel,
)

/**
 * Default entity ids of the Version integration's remote sources ("Home Assistant Versions",
 * "Home Assistant Website", "Docker Hub", "Python Package Index (PyPI)"), with a channel other than
 * stable appended ("Docker Hub Beta" → sensor.docker_hub_beta). Used only when the entity registry
 * is not available, which it is not for a user who is not an administrator.
 */
private val VERSION_SENSOR_PREFIXES = listOf(
    "home_assistant_versions",
    "home_assistant_website",
    "docker_hub",
    "python_package_index",
    "pypi",
)

private fun nameTokens(vararg names: String?): Set<String> =
    names.filterNotNull().flatMap { it.lowercase().split(Regex("[^a-z0-9]+")) }.toSet()

/**
 * The Version integration's sensors and the channel each one follows.
 *
 * The integration does not expose the channel as an attribute: it is only in the name it gives
 * the entry ("Home Assistant Versions Beta", "Docker Hub Dev") and so in the default entity id.
 * A value that is itself a beta or dev build settles it the other way round, which also covers a
 * sensor someone renamed. The local source ("Current Version") only repeats the installed version
 * and is left out.
 */
internal fun haVersionSensorReadings(
    entities: List<HAEntity>,
    registry: List<HAEntityRegistryEntry>,
): List<HaVersionReading> {
    val registryById = registry.associateBy(HAEntityRegistryEntry::entity_id)
    return entities.mapNotNull { entity ->
        if (!entity.entity_id.startsWith("sensor.")) return@mapNotNull null
        val objectId = entity.entity_id.removePrefix("sensor.")
        val entry = registryById[entity.entity_id]
        val isRemoteVersionSensor = if (registry.isNotEmpty()) {
            entry != null && entry.platform == "version" &&
                entry.unique_id?.endsWith("_local") != true && objectId != "current_version"
        } else {
            VERSION_SENSOR_PREFIXES.any { objectId.startsWith(it) }
        }
        if (!isRemoteVersionSensor) return@mapNotNull null
        val version = entity.state.trim()
        if (!isHaVersion(version)) return@mapNotNull null
        val tokens = nameTokens(objectId, entity.friendlyName)
        val named = when {
            "dev" in tokens -> HaReleaseChannel.DEV
            "beta" in tokens -> HaReleaseChannel.BETA
            else -> HaReleaseChannel.STABLE
        }
        HaVersionReading(entity.entity_id, version, maxOf(named, haReleaseChannelOf(version)))
    }
}

/**
 * The newest version Supervisor's own update entity offers, when there is one (HA OS and
 * Supervised installs). It follows the channel Supervisor is on, so a beta here says the user is
 * on the beta channel even while the installed version is a stable release between two betas.
 */
internal fun haCoreUpdateLatest(entities: List<HAEntity>): String? = entities
    .firstOrNull { it.entity_id.startsWith("update.home_assistant_core") }
    ?.attributes?.get("latest_version")
    ?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
    ?.takeIf(::isHaVersion)

/** The channel this home follows: the installed build's own, raised by Supervisor's when it knows better. */
internal fun haOwnChannel(installed: String, coreUpdateLatest: String?): HaReleaseChannel =
    maxOf(haReleaseChannelOf(installed), coreUpdateLatest?.let(::haReleaseChannelOf) ?: HaReleaseChannel.STABLE)

/**
 * The newest version the installed sensors report for this home's channel.
 *
 * Several sensors can be installed at once, on different channels. The ones on this home's own
 * channel decide; without those, the nearest channel does (a stable home with only beta sensors
 * most likely follows beta). Among sensors on one channel, the newest version wins, because
 * Docker Hub and the version file can be a few minutes apart.
 */
internal fun latestHaVersionFromSensors(
    readings: List<HaVersionReading>,
    channel: HaReleaseChannel,
): String? {
    if (readings.isEmpty()) return null
    val preference = when (channel) {
        HaReleaseChannel.STABLE -> listOf(HaReleaseChannel.STABLE, HaReleaseChannel.BETA, HaReleaseChannel.DEV)
        HaReleaseChannel.BETA -> listOf(HaReleaseChannel.BETA, HaReleaseChannel.STABLE, HaReleaseChannel.DEV)
        HaReleaseChannel.DEV -> listOf(HaReleaseChannel.DEV, HaReleaseChannel.BETA, HaReleaseChannel.STABLE)
    }
    val chosen = preference.firstOrNull { wanted -> readings.any { it.channel == wanted } } ?: return null
    return readings.filter { it.channel == chosen }
        .map(HaVersionReading::version)
        .maxWithOrNull { a, b -> compareHaVersions(a, b) ?: 0 }
}

/**
 * The newer Home Assistant to announce, or null when the installed one is current or nothing is
 * known. Sensors win over [webLatest] (versions read from home-assistant.io per channel).
 */
internal fun haUpdateVersion(
    installed: String,
    readings: List<HaVersionReading>,
    coreUpdateLatest: String?,
    webLatest: Map<HaReleaseChannel, String>,
): String? {
    val channel = haOwnChannel(installed, coreUpdateLatest)
    val latest = latestHaVersionFromSensors(readings, channel) ?: webLatest[channel] ?: return null
    return latest.takeIf { (compareHaVersions(it, installed) ?: 0) > 0 }
}

/**
 * Home Assistant's own published versions, for a home without Version sensors.
 *
 * Stable comes from home-assistant.io's version.json, as the Version integration's "Home
 * Assistant Website" source reads it. Beta and dev come from version.home-assistant.io, the file
 * Supervisor itself installs from: the release-candidate site (rc.home-assistant.io) also has a
 * version.json, but it is not kept current and can name a release older than stable.
 */
object HaPublishedVersions {
    private const val WEBSITE = "https://www.home-assistant.io/version.json"
    private const val CHANNEL_FILE = "https://version.home-assistant.io/%s.json"

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun latest(channel: HaReleaseChannel): String? = withContext(Dispatchers.IO) {
        val name = channel.name.lowercase()
        val fromWebsite = if (channel == HaReleaseChannel.STABLE) {
            fetch(WEBSITE)?.let { body ->
                runCatching { json.parseToJsonElement(body).jsonObject["current_version"]?.jsonPrimitive?.contentOrNull }
                    .getOrNull()
            }?.takeIf(::isHaVersion)
        } else null
        fromWebsite ?: fetch(CHANNEL_FILE.format(name))?.let { body ->
            runCatching {
                json.parseToJsonElement(body).jsonObject["homeassistant"]?.jsonObject
                    ?.get("default")?.jsonPrimitive?.contentOrNull
            }.getOrNull()
        }?.takeIf(::isHaVersion)
    }

    private suspend fun fetch(url: String): String? = withTimeoutOrNull(15.seconds) {
        runCatching {
            HttpClient(OkHttp).use { client ->
                val response = client.get(url) { header("User-Agent", "HKI7/${BuildConfig.VERSION_NAME}") }
                if (response.status.isSuccess()) response.bodyAsText() else null
            }
        }.getOrNull()
    }
}
