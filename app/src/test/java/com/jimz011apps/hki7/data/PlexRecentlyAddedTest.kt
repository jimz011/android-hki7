package com.jimz011apps.hki7.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneOffset

class PlexRecentlyAddedTest {
    // Shape of sensor.plex_recently_added_show from the custom component (trimmed).
    private val attributes = Json.parseToJsonElement(
        """
        {"data": [
          {"title_default": "${'$'}title", "line1_default": "${'$'}episode", "icon": "mdi:eye-off"},
          {"airdate": "2026-12-04T08:23:44Z", "aired": "2026-12-04", "release": "${'$'}day, ${'$'}date ${'$'}time", "flag": true,
           "title": "Tulsa King", "episode": "Storm Front", "season_num": "4", "episode_num": "8", "number": "S04E08",
           "runtime": 34, "studio": "", "rating": "★ 8.3", "genres": "Crime, Drama, Comedy", "tmdb_id": 153312,
           "summary": "Dwight braces for a storm.", "poster": "/plex_recently_added?metadata=1123&thumb=1&authSig=x",
           "fanart": "/plex_recently_added?metadata=1123&art=1&authSig=x", "deep_link": "https://plex.direct/x"}
        ], "friendly_name": "Plex Recently Added Show"}
        """
    ) as JsonObject

    @Test
    fun parsesShowSensor() {
        val entity = HAEntity("sensor.plex_recently_added_show", "1", attributes)
        val items = parseUpcomingMediaCard(entity, HomelabPlatform.PLEX, "http://ha:8123", ZoneOffset.UTC)
        assertEquals(1, items.size)
        assertEquals("Tulsa King", items[0].title)
        assertEquals(MediaKind.EPISODE, items[0].kind)
        assertEquals("http://ha:8123/plex_recently_added?metadata=1123&thumb=1&authSig=x", items[0].posterUrl)
    }
}
