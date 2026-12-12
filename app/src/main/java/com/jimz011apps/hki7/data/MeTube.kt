package com.jimz011apps.hki7.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * MeTube (a web UI for yt-dlp): add a link, follow the queue, cancel or clear downloads.
 * MeTube has no login of its own; when a single sign-on proxy guards it, the in-app sign-in's
 * session is sent along.
 */
enum class MeTubeStatus { PENDING, PREPARING, DOWNLOADING, FINISHED, ERROR, OTHER }

data class MeTubeItem(
    /**
     * MeTube's key for the download, which /delete, /start and cancel take: its url. The `id` field
     * in /history is yt-dlp's video id, which MeTube's queues are not keyed by, so sending it made
     * every clear, delete and cancel a silent no-op.
     */
    val id: String,
    val title: String,
    val url: String?,
    val status: MeTubeStatus,
    /** 0–100 while downloading. */
    val percent: Double?,
    /** Bytes per second. */
    val speed: Double?,
    /** Seconds left. */
    val eta: Int?,
    val size: Double?,
    val isAudio: Boolean,
    val quality: String?,
    /** When it was added, epoch milliseconds. */
    val addedAt: Long?,
    val error: String?,
    /** Which list it is in: "queue", "pending" or "done". */
    val list: String,
)

data class MeTubeQueue(val queue: List<MeTubeItem>, val pending: List<MeTubeItem>, val done: List<MeTubeItem>) {
    val active get() = queue + pending
}

/** What to download: MeTube's download_type, quality and format ids. */
enum class MeTubePreset(val type: String, val quality: String, val format: String) {
    VIDEO_BEST("video", "best", "any"),
    VIDEO_1080("video", "1080", "any"),
    VIDEO_720("video", "720", "any"),
    AUDIO_MP3("audio", "best", "mp3"),
    AUDIO_M4A("audio", "best", "m4a"),
}

open class MeTubeClient(private val config: ServiceConfig) {
    private val base = normalizeServiceUrl(config.url)
    private fun headers() = serviceHeaders(ConnectedService.METUBE, base, config.apiKey)

    suspend fun version(): String = withContext(Dispatchers.IO) {
        val v = parseJsonOrNull(serviceRequest("MeTube", "$base/version", headers = headers())).obj()
        listOfNotNull(v?.get("version").str()?.let { "MeTube $it" }, v?.get("yt-dlp").str()?.let { "yt-dlp $it" })
            .joinToString(" · ").ifBlank { "MeTube" }
    }

    suspend fun queue(): MeTubeQueue = withContext(Dispatchers.IO) {
        val json = parseJsonOrNull(serviceRequest("MeTube", "$base/history", headers = headers())).obj()
            ?: throw ServiceException("Unexpected answer from MeTube")
        fun list(name: String) = json[name].arr().orEmpty().mapNotNull { parseMeTubeItem(it, name) }
        MeTubeQueue(list("queue"), list("pending"), list("done").sortedByDescending { it.addedAt ?: 0L })
    }

    /** Adds [url]; returns MeTube's error message when it refuses. */
    suspend fun add(url: String, preset: MeTubePreset): String? = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("url", url)
            put("download_type", preset.type)
            put("quality", preset.quality)
            put("format", preset.format)
            put("auto_start", true)
        }
        val answer = parseJsonOrNull(serviceRequest("MeTube", "$base/add", "POST", headers(), body.toString())).obj()
        if (answer?.get("status").str() == "error") answer?.get("msg").str() ?: "MeTube could not add the link" else null
    }

    /** Cancels queued downloads or removes finished ones from the list (files stay). */
    suspend fun delete(ids: List<String>, fromDone: Boolean) = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("ids", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } })
            put("where", if (fromDone) "done" else "queue")
        }
        serviceRequest("MeTube", "$base/delete", "POST", headers(), body.toString())
        Unit
    }

    suspend fun start(ids: List<String>) = withContext(Dispatchers.IO) {
        val body = buildJsonObject { put("ids", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } }) }
        serviceRequest("MeTube", "$base/start", "POST", headers(), body.toString())
        Unit
    }
}

internal fun parseMeTubeItem(element: JsonElement?, list: String): MeTubeItem? {
    val o = element.obj() ?: return null
    val status = when (o["status"].str()?.lowercase()) {
        "pending" -> MeTubeStatus.PENDING
        "preparing" -> MeTubeStatus.PREPARING
        "downloading" -> MeTubeStatus.DOWNLOADING
        "finished" -> MeTubeStatus.FINISHED
        "error" -> MeTubeStatus.ERROR
        null -> if (list == "pending") MeTubeStatus.PENDING else MeTubeStatus.OTHER
        else -> MeTubeStatus.OTHER
    }
    val ts = o["timestamp"].num()
    return MeTubeItem(
        id = o["url"].str() ?: o["id"].str() ?: return null,
        title = o["title"].str() ?: o["url"].str() ?: "",
        url = o["url"].str(),
        status = status,
        percent = o["percent"].num(),
        speed = o["speed"].num(),
        eta = o["eta"].num()?.toInt(),
        size = o["size"].num(),
        isAudio = o["download_type"].str() == "audio",
        quality = o["quality"].str(),
        // time.time_ns() in current MeTube; older versions used seconds.
        addedAt = ts?.let {
            when {
                it > 1e17 -> (it / 1_000_000).toLong()
                it > 1e14 -> (it / 1_000).toLong()
                it > 1e11 -> it.toLong()
                else -> (it * 1000).toLong()
            }
        },
        error = o["error"].str() ?: o["msg"].str()?.takeIf { status == MeTubeStatus.ERROR },
        list = list
    )
}

/** The first http(s) link in shared text ("Look at this https://youtu.be/x"). */
fun firstLinkIn(text: String?): String? =
    text?.let { Regex("""https?://\S+""").find(it)?.value?.trimEnd('.', ',', ')', ']', '"', '\'') }
