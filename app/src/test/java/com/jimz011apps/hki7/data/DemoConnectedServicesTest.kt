package com.jimz011apps.hki7.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoConnectedServicesTest {
    private fun stash(query: String, variables: String = "{}"): JsonObject {
        val body = """{"query":"$query","variables":$variables}"""
        val reply = DemoConnectedServices.reply(DemoConnectedServices.serviceUrl(ConnectedService.STASH) + "/graphql", "POST", body)
        assertNotNull(reply)
        return Json.parseToJsonElement(String(reply!!.bytes)).jsonObject["data"]!!.jsonObject
    }

    @Test
    fun demoAddressesAreRecognisedAndOnlyThose() {
        assertTrue(DemoConnectedServices.isDemoUrl(DemoConnectedServices.serviceUrl(ConnectedService.METUBE)))
        assertFalse(DemoConnectedServices.isDemoUrl("https://nas.example.net:9999"))
    }

    @Test
    fun everyDemoConfigIsConfigured() {
        ConnectedService.entries.forEach { service ->
            assertTrue(service.name, DemoConnectedServices.config(service).isConfigured(service))
        }
    }

    @Test
    fun stashSceneSearchFiltersByTitle() {
        val all = stash("query { findScenes(filter: \$filter) { scenes { id } } }")["findScenes"]!!.jsonObject["scenes"]!!.jsonArray
        assertEquals(6, all.size)
        val some = stash(
            "query { findScenes(filter: \$filter) { scenes { id } } }",
            """{"filter":{"q":"harbour"}}"""
        )["findScenes"]!!.jsonObject["scenes"]!!.jsonArray
        assertEquals(1, some.size)
        assertEquals("Harbour lights", parseStashScene(some[0])?.title)
    }

    @Test
    fun stashStatsAndVersionAnswer() {
        val stats = stash("{ stats { scene_count scenes_size scenes_duration image_count performer_count studio_count tag_count total_play_count } }")
        assertEquals(6, stats["stats"]!!.jsonObject["scene_count"]!!.jsonPrimitive.content.toInt())
        val version = stash("{ version { version } stats { scene_count } }")
        assertTrue(version["version"]!!.jsonObject["version"]!!.jsonPrimitive.content.startsWith("v"))
    }

    @Test
    fun metubeHistoryHasAllThreeLists() {
        val reply = DemoConnectedServices.reply(DemoConnectedServices.serviceUrl(ConnectedService.METUBE) + "/history", "GET", null)!!
        val json = Json.parseToJsonElement(String(reply.bytes)).jsonObject
        assertEquals(1, json["queue"]!!.jsonArray.size)
        assertEquals(1, json["pending"]!!.jsonArray.size)
        assertEquals(3, json["done"]!!.jsonArray.size)
    }

    @Test
    fun calibreFeedParsesIntoBooks() {
        val reply = DemoConnectedServices.reply(DemoConnectedServices.serviceUrl(ConnectedService.CALIBRE_WEB) + "/opds/new", "GET", null)!!
        val books = parseOpdsFeed(String(reply.bytes), DemoConnectedServices.serviceUrl(ConnectedService.CALIBRE_WEB))
        assertEquals(5, books.size)
        assertTrue(books.all { it.coverUrl!!.startsWith(DemoConnectedServices.serviceUrl(ConnectedService.CALIBRE_WEB) + "/opds/cover/") })
        assertEquals("EPUB", books[0].downloads[0].first)
    }

    @Test
    fun realAddressesGetNoDemoAnswer() {
        assertEquals(null, DemoConnectedServices.reply("https://nas.example.net/graphql", "POST", "{}"))
    }
}
