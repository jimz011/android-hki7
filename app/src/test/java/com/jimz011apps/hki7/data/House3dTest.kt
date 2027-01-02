package com.jimz011apps.hki7.data

import com.jimz011apps.hki7.ui.NavBarConfig
import com.jimz011apps.hki7.ui.Screen
import com.jimz011apps.hki7.ui.navRouteForTarget
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class House3dTest {
    private val origin = "http://ha.local:8123"

    @Test
    fun `every way of writing the script address reaches the www folder`() {
        listOf("/local/home.js", "local/home.js", "/config/www/home.js", "www/home.js", " home.js ").forEach {
            assertEquals(it, "$origin/local/home.js", house3dScriptUrl(origin, it))
        }
        assertEquals("$origin/hacsfiles/card/card.js", house3dScriptUrl(origin, "/hacsfiles/card/card.js"))
        assertEquals("$origin/local/3d/home.js", house3dScriptUrl("$origin/", "3d/home.js"))
        assertEquals("https://cdn.example/a.js", house3dScriptUrl(origin, "https://cdn.example/a.js"))
    }

    @Test
    fun `only web addresses are loaded`() {
        listOf("", "  ", "file:///sdcard/a.js", "javascript://x", "//elsewhere.example/a.js").forEach {
            assertNull(it, house3dScriptUrl(origin, it))
        }
        assertEquals("https://ha.example", webOriginOf("https://ha.example/lovelace/0?x=1"))
        assertNull(webOriginOf("not a url"))
    }

    @Test
    fun `cache key keeps an existing query`() {
        assertEquals("$origin/a.js?hki7=5", withCacheKey("$origin/a.js", 5))
        assertEquals("$origin/a.js?v=2&hki7=5", withCacheKey("$origin/a.js?v=2", 5))
    }

    @Test
    fun `options must be a json object`() {
        assertEquals(JsonObject(emptyMap()), house3dOptions(" "))
        assertEquals(JsonPrimitive("x"), house3dOptions("""{"model":"x"}""")?.get("model"))
        assertNull(house3dOptions("[1]"))
        assertNull(house3dOptions("{oops"))
    }

    @Test
    fun `states go over in full once and as differences after that`() {
        val lamp = HAEntity("light.a", "on")
        val fan = HAEntity("fan.b", "off")
        val first = mapOf("light.a" to lamp, "fan.b" to fan)
        val full = house3dStatesScript(null, first)!!
        assertTrue(full.startsWith("window.__hki7.states(true,{") && "light.a" in full && "fan.b" in full)
        assertNull(house3dStatesScript(first, first.toMap()))

        val diff = house3dStatesScript(first, mapOf("light.a" to lamp.copy(state = "off")))!!
        assertTrue(diff.startsWith("window.__hki7.states(false,{"))
        assertTrue("light.a" in diff && diff.endsWith("""["fan.b"])"""))
        // An empty home still counts as an answer, or the page waits forever.
        assertEquals("window.__hki7.states(true,{},[])", house3dStatesScript(null, emptyMap()))
    }

    @Test
    fun `service calls with anything but plain names are refused`() {
        fun message(domain: String, service: String) = buildJsonObject {
            put("id", JsonPrimitive(3)); put("domain", JsonPrimitive(domain)); put("service", JsonPrimitive(service))
            put("data", buildJsonObject { put("entity_id", JsonPrimitive("light.a")) })
        }
        val call = house3dServiceCall(message("light", "turn_on"))!!
        assertEquals(3, call.id)
        assertEquals(JsonPrimitive("light.a"), call.data["entity_id"])
        assertNull(house3dServiceCall(message("../config", "x")))
        assertNull(house3dServiceCall(message("light", "turn_on?x=1")))
    }

    @Test
    fun `options cannot break out of the page script`() {
        val html = house3dHtml(
            House3dPage(
                origin, "$origin/local/a.js", "custom:My-Card", buildJsonObject { put("t", JsonPrimitive("</script><b>")) },
                "nl-NL", true, "#000000", "#111111", "#ffffff", "#cccccc", "#3366ff", "n0nce"
            )
        )
        assertFalse("</script><b>" in html)
        assertFalse("\"CONFIG\"" in html || "/*CSS*/" in html)
        val config = Json.parseToJsonElement(html.substringAfter("const cfg = ").substringBefore(", host =")).jsonObject
        assertEquals(JsonPrimitive("my-card"), config["element"])
        assertEquals(JsonPrimitive("</script><b>"), config["options"]!!.jsonObject["t"])
    }

    @Test
    fun `the tab shows once a model is set and can be a navigation target`() {
        assertFalse(NavBarConfig.visibleTabs(emptyList(), emptyList()).contains(Screen.House3d))
        assertTrue(NavBarConfig.visibleTabs(emptyList(), emptyList(), availableGated = setOf(HOUSE_3D_PAGE_KEY)).contains(Screen.House3d))
        assertEquals(Screen.House3d.route, navRouteForTarget("house3d"))
    }

    @Test
    fun `the model is stored with the page and follows the owner of a shared dashboard`() {
        val page = HKIPageConfig(house3dConfig = HKIHouse3dConfig(script = "/local/a.js"))
        val restored = Json.decodeFromString<HKIPageConfig>(Json.encodeToString(page))
        assertEquals(page, restored)
        assertTrue(house3dConfigOf(mapOf(HOUSE_3D_PAGE_KEY to restored)).isConfigured)
        assertFalse(house3dConfigOf(emptyMap()).isConfigured)
        val local = HKIPageConfig(house3dConfig = HKIHouse3dConfig(script = "/local/mine.js"))
        assertEquals("/local/a.js", mergePageConfigAesthetics(page, local).house3dConfig?.script)
        assertNotNull(restored.house3dConfig)
    }
}
