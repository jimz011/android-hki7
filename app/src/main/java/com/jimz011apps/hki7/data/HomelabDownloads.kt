package com.jimz011apps.hki7.data

import kotlinx.serialization.json.JsonObject
import java.time.OffsetDateTime

/**
 * One download client as Home Assistant sees it: one config entry of SABnzbd, NZBGet,
 * qBittorrent or Transmission, with the entities that integration created for it resolved by key.
 */
data class DownloadClient(
    val platform: String,
    val configEntryId: String?,
    val deviceId: String?,
    val name: String,
    val statusEntityId: String?,
    val downloadSpeedEntityId: String?,
    val uploadSpeedEntityId: String?,
    val queueSizeEntityId: String?,
    val remainingEntityId: String?,
    val itemCountEntityId: String?,
    val diskFreeEntityId: String?,
    val totalEntityId: String?,
    val warningsEntityId: String?,
    /** Buttons (SABnzbd) to pause and resume the whole queue. */
    val pauseButtonId: String?,
    val resumeButtonId: String?,
    /** A switch whose "on" means downloading: NZBGet's Download, Transmission's start/stop. */
    val runSwitchId: String?,
    /** Alternative speed / turtle mode. */
    val altSpeedSwitchId: String?,
    /** SABnzbd's speed limit, a number entity in percent of the configured maximum. */
    val speedLimitNumberId: String?,
    /** Torrent counts by kind ("active", "paused", …) → sensor id. */
    val torrentCountIds: Map<String, String>,
) {
    val isTorrent: Boolean get() = platform == HomelabPlatform.QBITTORRENT || platform == HomelabPlatform.TRANSMISSION
    val entityIds: List<String>
        get() = listOfNotNull(
            statusEntityId, downloadSpeedEntityId, uploadSpeedEntityId, queueSizeEntityId,
            remainingEntityId, itemCountEntityId, diskFreeEntityId, totalEntityId, warningsEntityId,
            pauseButtonId, resumeButtonId, runSwitchId, altSpeedSwitchId, speedLimitNumberId
        ) + torrentCountIds.values
}

/** Live readings for a [DownloadClient], resolved from current states. */
data class DownloadClientReading(
    val client: DownloadClient,
    val status: String?,
    val downloadBps: Double?,
    val uploadBps: Double?,
    val queueBytes: Double?,
    val remainingBytes: Double?,
    val itemCount: Int?,
    val diskFreeBytes: Double?,
    val totalBytes: Double?,
    val hasWarnings: Boolean,
    val isPaused: Boolean,
    val isAvailable: Boolean,
    val altSpeedOn: Boolean?,
    val speedLimitPercent: Double?,
    val torrentCounts: Map<String, Int>,
) {
    /** Seconds until the queue is done at the current speed, when both are known. */
    val etaSeconds: Long?
        get() {
            val left = remainingBytes ?: return null
            val speed = downloadBps ?: return null
            if (speed < 1 || left <= 0) return null
            return (left / speed).toLong()
        }

    val isActive: Boolean get() = !isPaused && (downloadBps ?: 0.0) > 1_000
}

/** One queued download or torrent, from a service response. */
data class DownloadItem(
    val name: String,
    val percent: Double?,
    val status: String?,
    val etaSeconds: Long?,
    val sizeBytes: Double?,
    val leftBytes: Double?,
    val ratio: Double?,
    val source: String,
    val extra: String? = null,
    val addedAt: OffsetDateTime? = null,
    /** What the client calls this item (SABnzbd's nzo_id, Transmission's torrent id), for per-item control. */
    val itemId: String? = null,
    /** The integration it came from, and its config entry, when it can be controlled. */
    val platform: String? = null,
    val configEntryId: String? = null,
) {
    /** SABnzbd (directly) and Transmission (through HA's services) can pause, resume and remove one item. */
    val isControllable: Boolean
        get() = itemId != null && (platform == HomelabPlatform.SABNZBD || (platform == HomelabPlatform.TRANSMISSION && configEntryId != null))
    val isPaused: Boolean
        get() = status?.let { it.contains("paus", ignoreCase = true) || it.contains("stop", ignoreCase = true) } == true

    /** A torrent that has downloaded completely; it belongs in the history, not the queue. */
    val isFinishedTorrent: Boolean
        get() = (platform == HomelabPlatform.QBITTORRENT || platform == HomelabPlatform.TRANSMISSION) && (percent ?: 0.0) >= 100.0
}

private val TORRENT_COUNT_KEYS = listOf("active", "paused", "inactive", "seeding", "started", "completed", "errored", "all", "total")

/** Every download client in [registry], one per config entry, in a stable order. */
fun discoverDownloadClients(
    registry: List<HAEntityRegistryEntry>,
    devices: List<HADeviceRegistryEntry>,
): List<DownloadClient> {
    val byEntry = registry
        .filter { it.platform in HomelabPlatform.DOWNLOADERS && it.disabled_by == null }
        .groupBy { it.platform to (it.config_entry_id ?: it.device_id ?: "") }
    return byEntry.map { (key, entries) ->
        val platform = key.first!!
        val deviceId = entries.firstNotNullOfOrNull { it.device_id }
        val device = devices.firstOrNull { it.id == deviceId }
        val name = device?.name_by_user ?: device?.name ?: homelabPlatformName(platform)
        fun s(vararg keys: String) = entries.findKey("sensor", *keys)?.entity_id
        when (platform) {
            HomelabPlatform.SABNZBD -> DownloadClient(
                platform, entries.firstNotNullOfOrNull { it.config_entry_id }, deviceId, name,
                statusEntityId = s("status", "current_status"),
                downloadSpeedEntityId = s("speed", "kbpersec"),
                uploadSpeedEntityId = null,
                queueSizeEntityId = s("queue", "mb"),
                remainingEntityId = s("left", "mbleft"),
                itemCountEntityId = s("queue_count", "noofslots_total"),
                diskFreeEntityId = s("free_disk_space", "disk_free", "diskspace1"),
                totalEntityId = s("overall_total", "total", "total_size"),
                warningsEntityId = entries.findKey("binary_sensor", "warnings")?.entity_id,
                pauseButtonId = entries.findKey("button", "pause")?.entity_id,
                resumeButtonId = entries.findKey("button", "resume")?.entity_id,
                runSwitchId = null,
                altSpeedSwitchId = null,
                speedLimitNumberId = entries.findKey("number", "speedlimit", "speed_limit")?.entity_id,
                torrentCountIds = emptyMap()
            )
            HomelabPlatform.NZBGET -> DownloadClient(
                platform, entries.firstNotNullOfOrNull { it.config_entry_id }, deviceId, name,
                statusEntityId = s("downloadpaused", "download_paused"),
                downloadSpeedEntityId = s("downloadrate", "speed"),
                uploadSpeedEntityId = null,
                queueSizeEntityId = null,
                remainingEntityId = s("remainingsizemb", "queue_size"),
                itemCountEntityId = s("postjobcount", "post_processing_jobs"),
                diskFreeEntityId = s("freediskspacemb", "disk_free"),
                totalEntityId = s("downloadedsizemb", "size"),
                warningsEntityId = null,
                pauseButtonId = entries.findKey("button", "pause")?.entity_id,
                resumeButtonId = entries.findKey("button", "resume")?.entity_id,
                runSwitchId = entries.findKey("switch", "download")?.entity_id,
                altSpeedSwitchId = null,
                speedLimitNumberId = null,
                torrentCountIds = emptyMap()
            )
            else -> DownloadClient(
                platform, entries.firstNotNullOfOrNull { it.config_entry_id }, deviceId, name,
                statusEntityId = s("current_status", "transmission_status", "status"),
                downloadSpeedEntityId = s("download_speed"),
                uploadSpeedEntityId = s("upload_speed"),
                queueSizeEntityId = null,
                remainingEntityId = null,
                itemCountEntityId = null,
                diskFreeEntityId = s("free_space", "download_directory_free_space"),
                totalEntityId = s("alltime_download", "cumulative_downloaded"),
                warningsEntityId = null,
                pauseButtonId = entries.findKey("button", "pause", "stop")?.entity_id,
                resumeButtonId = entries.findKey("button", "resume", "start")?.entity_id,
                runSwitchId = entries.findKey("switch", "on_off", "switch", "start_stop")?.entity_id,
                altSpeedSwitchId = entries.findKey("switch", "alternative_speed", "turtle_mode")?.entity_id,
                speedLimitNumberId = null,
                torrentCountIds = TORRENT_COUNT_KEYS.mapNotNull { k ->
                    s("${k}_torrents")?.let { k to it }
                }.toMap()
            )
        }
    }.sortedWith(compareBy({ HomelabPlatform.DOWNLOADERS.indexOf(it.platform) }, { it.name }))
}

fun DownloadClient.read(byId: (String) -> HAEntity?): DownloadClientReading {
    val status = statusEntityId?.let(byId)
    val statusText = status?.state?.takeUnless { status.isUnavailable }
    val run = runSwitchId?.let(byId)
    val paused = when (platform) {
        HomelabPlatform.SABNZBD -> statusText.equals("paused", ignoreCase = true)
        HomelabPlatform.NZBGET -> run?.state == "off" ||
            statusText?.lowercase() in setOf("on", "true", "paused")
        else -> run?.state == "off" || statusText.equals("paused", ignoreCase = true)
    }
    val anyAvailable = entityIds.mapNotNull(byId).any { !it.isUnavailable }
    return DownloadClientReading(
        client = this,
        status = when (platform) {
            HomelabPlatform.NZBGET -> if (paused) "paused" else null
            else -> statusText
        },
        downloadBps = downloadSpeedEntityId?.let(byId)?.takeUnless { it.isUnavailable }?.rateOrNull(),
        uploadBps = uploadSpeedEntityId?.let(byId)?.takeUnless { it.isUnavailable }?.rateOrNull(),
        queueBytes = queueSizeEntityId?.let(byId)?.sizeOrNull(if (platform == HomelabPlatform.NZBGET) "MB" else "GB"),
        remainingBytes = remainingEntityId?.let(byId)?.sizeOrNull(if (platform == HomelabPlatform.NZBGET) "MB" else "GB"),
        itemCount = itemCountEntityId?.let(byId)?.numberValue?.toInt(),
        diskFreeBytes = diskFreeEntityId?.let(byId)?.sizeOrNull(if (platform == HomelabPlatform.NZBGET) "MB" else "GB"),
        totalBytes = totalEntityId?.let(byId)?.sizeOrNull(if (platform == HomelabPlatform.NZBGET) "MB" else "GB"),
        hasWarnings = warningsEntityId?.let(byId)?.state == "on",
        isPaused = paused,
        isAvailable = anyAvailable,
        altSpeedOn = altSpeedSwitchId?.let(byId)?.state?.let { it == "on" },
        speedLimitPercent = speedLimitNumberId?.let(byId)?.numberValue,
        torrentCounts = torrentCountIds.mapNotNull { (k, id) -> byId(id)?.numberValue?.toInt()?.let { k to it } }.toMap()
    )
}

/** Torrents from `qbittorrent.get_torrents` / `transmission.get_torrents`, or a `torrent_info`
 *  attribute from older Transmission builds. */
fun parseTorrentItems(response: JsonObject?, source: String, platform: String? = null, configEntryId: String? = null): List<DownloadItem> =
    response.responseItems("torrents").map { (key, item) ->
        val percent = item["percent_done"].num() ?: item["progress"].num()?.let { if (it <= 1.0) it * 100 else it }
        DownloadItem(
            name = item["name"].str() ?: key,
            percent = percent,
            status = item["status"].str() ?: item["state"].str(),
            etaSeconds = item["eta"].str()?.let(::parseDurationSeconds) ?: item["eta"].num()?.toLong(),
            sizeBytes = item["size"].num() ?: item["total_size"].num(),
            leftBytes = item["amount_left"].num() ?: item["left_until_done"].num(),
            ratio = item["ratio"].num(),
            source = source,
            addedAt = item["added_date"].str()?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() },
            itemId = item["id"].str() ?: item["hash"].str(),
            platform = platform,
            configEntryId = configEntryId
        )
    }.sortedWith(compareBy({ (it.percent ?: 0.0) >= 100.0 }, { -(it.percent ?: 0.0) }))

/** Items from `sonarr.get_queue` / `radarr.get_queue`: what the *arr apps have sent to the
 *  download clients, which is the only per-item view SABnzbd and NZBGet expose through HA. */
fun parseArrQueue(response: JsonObject?, source: String): List<DownloadItem> =
    response.responseItems("shows", "movies", "queue").map { (key, item) ->
        val size = item["size"].num()
        val left = item["size_left"].num() ?: item["sizeleft"].num()
        val percent = item["progress"].num()
            ?: if (size != null && left != null && size > 0) (1 - left / size) * 100 else null
        val episode = item["episode_identifier"].str()
        DownloadItem(
            name = listOfNotNull(item["title"].str(), episode).joinToString(" ").ifBlank { key },
            percent = percent,
            status = item["status"].str(),
            etaSeconds = parseDurationSeconds(item["time_left"].str() ?: item["timeleft"].str()),
            sizeBytes = size,
            leftBytes = left,
            ratio = null,
            source = source,
            extra = item["download_client"].str() ?: item["quality"].str()
        )
    }
