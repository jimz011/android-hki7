package com.jimz011apps.hki7.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * your_spotify (self-hosted Spotify listening statistics). It authenticates with the public
 * token its Settings page can generate ("Share" in your_spotify), the same token its own
 * share links use; it gives read-only access to one user's statistics.
 */
enum class SpotifyPeriod(val key: String) {
    TODAY("today"), WEEK("week"), MONTH("month"), YEAR("year"), ALL("all");

    /** Start of the period, in the device's time zone. */
    fun start(now: LocalDate = LocalDate.now()): Instant = when (this) {
        TODAY -> now
        WEEK -> now.minusDays(6)
        MONTH -> now.minusDays(29)
        YEAR -> now.minusDays(364)
        ALL -> LocalDate.of(2000, 1, 1)
    }.atStartOfDay(ZoneId.systemDefault()).toInstant()

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: MONTH
    }
}

enum class SpotifyTopKind(val path: String) { SONGS("songs"), ARTISTS("artists"), ALBUMS("albums") }

data class SpotifyTopItem(
    val name: String,
    val subtitle: String?,
    val image: String?,
    val count: Int,
    val durationMs: Long,
    /** Share of all plays in the period, 0–1. */
    val share: Double?,
)

data class SpotifyPlay(val track: String, val artist: String?, val album: String?, val image: String?, val playedAt: Instant?)

open class YourSpotifyClient(private val config: ServiceConfig) {
    /** The API root: "https://spotify.example.com/api" for the bundled image, or the server's own address. */
    private val base = normalizeServiceUrl(config.url)
    private fun headers() = serviceHeaders(ConnectedService.YOUR_SPOTIFY, base, config.apiKey)

    private fun get(path: String, params: Map<String, String> = emptyMap()): JsonElement? {
        val query = (params + ("token" to config.apiKey)).entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
        return parseJsonOrNull(serviceRequest("your_spotify", "$base$path?$query", headers = headers()))
    }

    suspend fun test(): String = withContext(Dispatchers.IO) {
        val me = get("/me").obj()
        if (me?.get("status").bool() != true) throw ServiceException("your_spotify did not accept the token. Generate a public token in its settings and paste it here.")
        val user = me?.get("user").obj()
        user?.get("username").str() ?: "your_spotify"
    }

    suspend fun top(kind: SpotifyTopKind, period: SpotifyPeriod, count: Int = 10): List<SpotifyTopItem> = withContext(Dispatchers.IO) {
        get(
            "/spotify/top/${kind.path}",
            mapOf("start" to period.start().toString(), "end" to Instant.now().toString(), "nb" to count.coerceIn(1, 30).toString(), "offset" to "0")
        ).arr().orEmpty().mapNotNull { it.obj() }.map { o ->
            val track = o["track"].obj()
            val album = o["album"].obj()
            val artist = o["artist"].obj()
            val totalCount = o["total_count"].num()
            val itemCount = o["count"].num()?.toInt() ?: 0
            when (kind) {
                SpotifyTopKind.SONGS -> SpotifyTopItem(track?.get("name").str() ?: "", artist?.get("name").str(), spotifyImage(album), itemCount, o["duration_ms"].num()?.toLong() ?: 0, totalCount?.let { itemCount / it })
                SpotifyTopKind.ARTISTS -> SpotifyTopItem(artist?.get("name").str() ?: "", null, spotifyImage(artist), itemCount, o["duration_ms"].num()?.toLong() ?: 0, totalCount?.let { itemCount / it })
                SpotifyTopKind.ALBUMS -> SpotifyTopItem(album?.get("name").str() ?: "", artist?.get("name").str(), spotifyImage(album), itemCount, o["duration_ms"].num()?.toLong() ?: 0, totalCount?.let { itemCount / it })
            }
        }
    }

    /** Most recent plays, newest first (your_spotify returns at most 20 per page). */
    suspend fun history(count: Int = 20): List<SpotifyPlay> = withContext(Dispatchers.IO) {
        get("/spotify/gethistory", mapOf("number" to count.coerceIn(1, 20).toString(), "offset" to "0"))
            .arr().orEmpty().mapNotNull { it.obj() }.map { o ->
                val track = o["track"].obj()
                SpotifyPlay(
                    track = track?.get("name").str() ?: "",
                    artist = track?.get("full_artists").arr()?.mapNotNull { it.obj()?.get("name").str() }?.joinToString(", ")?.ifBlank { null },
                    album = track?.get("full_album").obj()?.get("name").str(),
                    image = spotifyImage(track?.get("full_album").obj()),
                    playedAt = o["played_at"].str()?.let { runCatching { Instant.parse(it) }.getOrNull() }
                )
            }
    }

    /** Number of plays in [period]. */
    suspend fun plays(period: SpotifyPeriod): Int = withContext(Dispatchers.IO) {
        get("/spotify/listened_to", mapOf("start" to period.start().toString(), "end" to Instant.now().toString()))
            .obj()?.get("count").num()?.toInt() ?: 0
    }
}

/** A mid-sized Spotify image (about 300 px) from an album or artist object. */
internal fun spotifyImage(o: JsonObject?): String? {
    val images = o?.get("images").arr().orEmpty().mapNotNull { it.obj() }
        .mapNotNull { img -> img["url"].str()?.let { it to (img["width"].num() ?: 0.0) } }
    if (images.isEmpty()) return null
    return (images.filter { it.second in 200.0..700.0 }.minByOrNull { it.second } ?: images.first()).first
}

/** "3 h 12 min" / "12 min". */
fun formatListeningTime(ms: Long): String {
    val minutes = ms / 60_000
    return if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min"
}
