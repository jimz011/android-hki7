package com.jimz011apps.hki7.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.net.URLEncoder

/**
 * Tautulli (Plex statistics): what is playing now, watch history and the most watched titles
 * and users. The key goes in the X-Api-Key header, posters through Tautulli's own Plex image
 * proxy, so neither the key nor the Plex token ends up in a URL.
 */
data class TautulliSession(
    val user: String,
    val title: String,
    val subtitle: String?,
    val mediaType: String,
    val thumb: String?,
    val art: String?,
    val progress: Int?,
    /** "playing", "paused" or "buffering". */
    val state: String?,
    val player: String?,
    /** "direct play", "copy" or "transcode". */
    val decision: String?,
    val quality: String?,
)

data class TautulliActivity(
    val sessions: List<TautulliSession>,
    val directPlay: Int,
    val directStream: Int,
    val transcode: Int,
    /** kbps. */
    val bandwidth: Int?,
)

data class TautulliHistoryItem(
    val user: String,
    val title: String,
    val subtitle: String?,
    val mediaType: String,
    val thumb: String?,
    /** Epoch seconds. */
    val date: Long?,
    val percent: Int?,
    val watched: Boolean,
    val player: String?,
)

data class TautulliStatRow(val title: String, val plays: Int, val thumb: String?, val user: String?, val durationSeconds: Long?)

/** One home statistic ("top_movies", "top_tv", "top_music", "top_users", "top_platforms" …). */
data class TautulliStat(val id: String, val title: String, val rows: List<TautulliStatRow>)

open class TautulliClient(private val config: ServiceConfig) {
    private val base = normalizeServiceUrl(config.url)
    private fun headers() = serviceHeaders(ConnectedService.TAUTULLI, base, config.apiKey)

    private fun call(cmd: String, params: Map<String, String> = emptyMap()): JsonElement? {
        val query = (mapOf("cmd" to cmd) + params).entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
        val json = parseJsonOrNull(serviceRequest("Tautulli", "$base/api/v2?$query", headers = headers())).obj()
            ?.get("response").obj() ?: throw ServiceException("Unexpected answer from Tautulli")
        if (json["result"].str() != "success") throw ServiceException("Tautulli: " + (json["message"].str() ?: "error"))
        return json["data"]
    }

    /** A Plex image through Tautulli, sized for the card. */
    fun imageUrl(path: String?, width: Int = 300, height: Int = 450): String? =
        path?.takeIf { it.isNotBlank() }?.let {
            "$base/api/v2?cmd=pms_image_proxy&img=${URLEncoder.encode(it, "UTF-8")}&width=$width&height=$height&fallback=poster"
        }

    suspend fun test(): String = withContext(Dispatchers.IO) {
        val version = call("get_tautulli_info").obj()?.get("tautulli_version").str()
        val server = runCatching { call("get_server_friendly_name").str() }.getOrNull()
        listOfNotNull(server, version?.let { "Tautulli $it" }).joinToString(" · ").ifBlank { "Tautulli" }
    }

    suspend fun activity(): TautulliActivity = withContext(Dispatchers.IO) {
        val d = call("get_activity").obj() ?: throw ServiceException("Unexpected answer from Tautulli")
        TautulliActivity(
            sessions = d["sessions"].arr().orEmpty().mapNotNull { it.obj() }.map { s ->
                val (title, subtitle) = tautulliTitles(s)
                TautulliSession(
                    user = s["friendly_name"].str() ?: s["user"].str() ?: "",
                    title = title, subtitle = subtitle,
                    mediaType = s["media_type"].str() ?: "",
                    thumb = s["grandparent_thumb"].str()?.takeIf { s["media_type"].str() == "episode" } ?: s["thumb"].str(),
                    art = s["art"].str(),
                    progress = s["progress_percent"].num()?.toInt(),
                    state = s["state"].str(),
                    player = listOfNotNull(s["player"].str(), s["platform"].str()).distinct().joinToString(" · ").ifBlank { null },
                    decision = s["transcode_decision"].str(),
                    quality = s["quality_profile"].str()
                )
            },
            directPlay = d["stream_count_direct_play"].num()?.toInt() ?: 0,
            directStream = d["stream_count_direct_stream"].num()?.toInt() ?: 0,
            transcode = d["stream_count_transcode"].num()?.toInt() ?: 0,
            bandwidth = d["total_bandwidth"].num()?.toInt()
        )
    }

    suspend fun history(length: Int = 50): List<TautulliHistoryItem> = withContext(Dispatchers.IO) {
        call("get_history", mapOf("length" to length.toString(), "order_column" to "date", "order_dir" to "desc"))
            .obj()?.get("data").arr().orEmpty().mapNotNull { it.obj() }.map { h ->
                val (title, subtitle) = tautulliTitles(h)
                TautulliHistoryItem(
                    user = h["friendly_name"].str() ?: h["user"].str() ?: "",
                    title = title, subtitle = subtitle,
                    mediaType = h["media_type"].str() ?: "",
                    thumb = h["thumb"].str(),
                    date = h["date"].num()?.toLong() ?: h["started"].num()?.toLong(),
                    percent = h["percent_complete"].num()?.toInt(),
                    watched = (h["watched_status"].num() ?: 0.0) >= 1.0,
                    player = h["player"].str()
                )
            }
    }

    suspend fun homeStats(days: Int, count: Int = 10): List<TautulliStat> = withContext(Dispatchers.IO) {
        call("get_home_stats", mapOf("time_range" to days.toString(), "stats_count" to count.toString(), "stats_type" to "plays"))
            .arr().orEmpty().mapNotNull { it.obj() }.map { s ->
                TautulliStat(
                    id = s["stat_id"].str() ?: "",
                    title = s["stat_title"].str() ?: "",
                    rows = s["rows"].arr().orEmpty().mapNotNull { it.obj() }.map { r ->
                        TautulliStatRow(
                            title = r["title"].str() ?: r["friendly_name"].str() ?: r["platform"].str() ?: "",
                            plays = r["total_plays"].num()?.toInt() ?: 0,
                            thumb = r["grandparent_thumb"].str() ?: r["thumb"].str(),
                            user = r["friendly_name"].str(),
                            durationSeconds = r["total_duration"].num()?.toLong()
                        )
                    }
                )
            }
    }
}

/** Show and episode ("Show", "S2 · E5 · Title"), or the movie or track title. */
private fun tautulliTitles(o: JsonObject): Pair<String, String?> = when (o["media_type"].str()) {
    "episode" -> (o["grandparent_title"].str() ?: o["title"].str() ?: "") to listOfNotNull(
        o["parent_media_index"].num()?.toInt()?.let { "S$it" },
        o["media_index"].num()?.toInt()?.let { "E$it" },
        o["title"].str()
    ).joinToString(" · ").ifBlank { null }
    "track" -> (o["title"].str() ?: "") to listOfNotNull(o["grandparent_title"].str(), o["parent_title"].str()).joinToString(" · ").ifBlank { null }
    else -> (o["title"].str() ?: o["full_title"].str() ?: "") to o["year"].num()?.toInt()?.toString()
}
