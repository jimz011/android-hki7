package com.jimz011apps.hki7.data

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** One upcoming or recently added title for the media card. */
data class MediaItem(
    val title: String,
    /** Episode line ("S02E05 · The Return") or year, or library name for Plex. */
    val subtitle: String?,
    val at: ZonedDateTime?,
    /** True when [at] is only a date (Radarr release days, Plex dates without time). */
    val allDay: Boolean,
    val posterUrl: String?,
    val fanartUrl: String?,
    val source: String,
    val kind: MediaKind,
    val overview: String? = null,
    val network: String? = null,
    val hasFile: Boolean? = null,
)

enum class MediaKind { EPISODE, MOVIE, MUSIC, OTHER }

/** Image URLs from an *arr `images` field: a type → URL map, or a list of {coverType, remoteUrl}. */
internal fun parseArrImages(element: JsonElement?): Map<String, String> = when (element) {
    is JsonObject -> element.entries.mapNotNull { (type, value) ->
        val url = value.str() ?: value.obj()?.let { it["remote_url"].str() ?: it["remoteUrl"].str() ?: it["url"].str() }
        url?.let { type.lowercase() to it }
    }.toMap()
    is kotlinx.serialization.json.JsonArray -> element.mapNotNull { item ->
        val o = item.obj() ?: return@mapNotNull null
        val type = (o["cover_type"].str() ?: o["coverType"].str())?.lowercase() ?: return@mapNotNull null
        val url = o["remote_url"].str() ?: o["remoteUrl"].str() ?: o["url"].str() ?: return@mapNotNull null
        type to url
    }.toMap()
    else -> emptyMap()
}

private fun parseInstant(text: String?, zone: ZoneId): ZonedDateTime? {
    if (text.isNullOrBlank()) return null
    runCatching { return OffsetDateTime.parse(text).atZoneSameInstant(zone) }
    runCatching { return Instant.parse(text).atZone(zone) }
    runCatching { return java.time.LocalDateTime.parse(text).atZone(zone) }
    runCatching { return LocalDate.parse(text.take(10)).atStartOfDay(zone) }
    return null
}

/** Episodes from `sonarr.get_upcoming`. */
fun parseSonarrUpcoming(response: JsonObject?, zone: ZoneId = ZoneId.systemDefault()): List<MediaItem> =
    response.responseItems("episodes").map { (key, ep) ->
        val images = parseArrImages(ep["images"])
        val identifier = ep["episode_identifier"].str()
        val episodeTitle = ep["title"].str()
        MediaItem(
            title = ep["series_title"].str() ?: key.substringBeforeLast(' '),
            subtitle = listOfNotNull(identifier, episodeTitle).joinToString(" · ").ifBlank { null },
            at = parseInstant(ep["air_date_utc"].str(), zone) ?: parseInstant(ep["air_date"].str(), zone),
            allDay = false,
            posterUrl = images["poster"],
            fanartUrl = images["fanart"] ?: images["banner"],
            source = HomelabPlatform.SONARR,
            kind = MediaKind.EPISODE,
            overview = ep["overview"].str(),
            network = ep["network"].str(),
            hasFile = ep["has_file"].bool()
        )
    }.sortedBy { it.at?.toInstant() ?: Instant.MAX }

/** Movie posters from `radarr.get_movies`, keyed by lower-cased title. */
fun parseRadarrPosters(response: JsonObject?): Map<String, Pair<String?, String?>> =
    response.responseItems("movies").associate { (key, movie) ->
        val images = parseArrImages(movie["images"])
        (movie["title"].str() ?: key).lowercase() to (images["poster"] to images["fanart"])
    }

/**
 * Upcoming items from a Sonarr or Radarr calendar entity. Radarr titles its events "Movie
 * (Cinemas)" / "Movie (Digital)"; the release type becomes the subtitle so it is not lost.
 */
fun calendarEventsToMedia(
    events: List<HACalendarEvent>,
    source: String,
    posters: Map<String, Pair<String?, String?>> = emptyMap(),
    zone: ZoneId = ZoneId.systemDefault()
): List<MediaItem> = events.mapNotNull { event ->
    val summary = event.summary?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
    val start = event.start
    val allDay = start?.dateTime == null && start?.date != null
    val at = parseInstant(start?.dateTime ?: start?.date, zone)
    if (source == HomelabPlatform.SONARR) {
        // "Series - S01E02 - Episode title"
        val parts = summary.split(" - ")
        MediaItem(
            title = parts.first(),
            subtitle = parts.drop(1).joinToString(" · ").ifBlank { null },
            at = at, allDay = allDay, posterUrl = null, fanartUrl = null,
            source = source, kind = MediaKind.EPISODE, overview = event.description
        )
    } else {
        val type = Regex("""\(([^()]*)\)\s*$""").find(summary)?.groupValues?.get(1)
        val title = if (type != null) summary.substringBeforeLast('(').trim() else summary
        val art = posters[title.lowercase()]
        MediaItem(
            title = title, subtitle = type, at = at, allDay = allDay,
            posterUrl = art?.first, fanartUrl = art?.second,
            source = source, kind = MediaKind.MOVIE, overview = event.description
        )
    }
}

/**
 * Plex library sensors: one per library, its state the item count, and `last_added_item` /
 * `last_added_timestamp` naming what arrived last. That is the most recent addition per library,
 * which across a few libraries makes a useful "recently added" shelf.
 */
fun plexRecentlyAdded(libraries: List<HAEntity>, zone: ZoneId = ZoneId.systemDefault()): List<MediaItem> =
    libraries.mapNotNull { library ->
        val item = library.attrString("last_added_item") ?: return@mapNotNull null
        val at = library.attrString("last_added_timestamp")?.let { parseInstant(it, zone) }
        val libraryName = library.friendlyName
            ?.replace(Regex("(?i)^plex( library)?\\s*[-:–]?\\s*"), "")
            ?.replace(Regex("(?i)\\s*library$"), "")
        val kind = when (library.attrString("library_type") ?: library.unit?.lowercase()) {
            "movie", "movies" -> MediaKind.MOVIE
            "show", "episodes", "shows" -> MediaKind.EPISODE
            "artist", "music", "tracks", "albums" -> MediaKind.MUSIC
            else -> when {
                libraryName?.contains("movie", true) == true || libraryName?.contains("film", true) == true -> MediaKind.MOVIE
                libraryName?.contains("tv", true) == true || libraryName?.contains("show", true) == true || libraryName?.contains("serie", true) == true -> MediaKind.EPISODE
                libraryName?.contains("music", true) == true -> MediaKind.MUSIC
                else -> MediaKind.OTHER
            }
        }
        // Episodes arrive as "Show - S01E02 - Title".
        val parts = item.split(" - ")
        MediaItem(
            title = parts.first(),
            subtitle = (parts.drop(1).joinToString(" · ").ifBlank { null }) ?: libraryName,
            at = at, allDay = false, posterUrl = null, fanartUrl = null,
            source = HomelabPlatform.PLEX, kind = kind,
            overview = libraryName
        )
    }.sortedByDescending { it.at?.toInstant() ?: Instant.MIN }

/** What is playing on Plex right now: the activity sensor's attributes map "user - player" to
 *  the title being watched. */
fun plexNowPlaying(activity: HAEntity?): List<Pair<String, String>> =
    activity?.attributes?.entries
        ?.filter { (key, _) -> key !in setOf("friendly_name", "icon", "unit_of_measurement", "state_class", "device_class", "attribution") }
        ?.mapNotNull { (key, value) -> value.str()?.let { key to it } }
        .orEmpty()
