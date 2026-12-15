package com.jimz011apps.hki7.data

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UnifiedPushFallbackTest {
    @get:Rule
    val temp = TemporaryFolder()

    /** What Home Assistant's mobile_app posts to `push_url` (notify.py, `_send_message`). */
    private val posted = """{"message":"TEST alarm disarmed","title":"TEST","data":{"tag":"alarm",
        "icon_url":"/media/local/a.png","actions":[{"action":"A","title":"B"}]},"hass_confirm_id":"c1",
        "push_token":"secret","registration_info":{"app_id":"hki7","app_version":"1.4.2","webhook_id":"w"}}"""

    @Test
    fun `an ntfy address loses the mark that fails from the same network`() {
        assertEquals("https://ntfy.example/upAbc?firebase=no", homeAssistantPushUrl("https://ntfy.example/upAbc?up=1"))
        assertEquals("https://push.example/x?token=1", homeAssistantPushUrl("https://push.example/x?token=1"))
        assertEquals("https://push.example/x", homeAssistantPushUrl("https://push.example/x"))
    }

    @Test
    fun `the registration names the backup only when there is one`() {
        assertEquals(setOf("push_websocket_channel"), pushAppData(null, "secret").keys)
        val with = pushAppData("https://ntfy.example/upAbc?up=1", "secret")
        assertEquals("secret", with["push_token"]?.jsonPrimitive?.contentOrNull)
        assertEquals("https://ntfy.example/upAbc?firebase=no", with["push_url"]?.jsonPrimitive?.contentOrNull)
        assertTrue("push_websocket_channel" in with)
    }

    @Test
    fun `a backup push keeps the whole payload and drops the registration`() {
        val event = parseFallbackPush(posted.toByteArray(), "secret")!!
        assertEquals(setOf("message", "title", "data", "hass_confirm_id"), event.keys)
        assertEquals(setOf("tag", "icon_url", "actions"), event["data"]!!.jsonObject.keys)
    }

    @Test
    fun `a push from someone else or cut off is refused`() {
        assertNull(parseFallbackPush(posted.toByteArray(), "other"))
        assertNull(parseFallbackPush(posted.toByteArray(), null))
        assertNull(parseFallbackPush("""{"message":"hi"}""".toByteArray(), "secret"))
        assertNull(parseFallbackPush(posted.dropLast(20).toByteArray(), "secret"))
    }

    @Test
    fun `the backup copy of a push received locally is a duplicate, also after a restart`() = runTest {
        val dir = temp.newFolder()
        val io = StandardTestDispatcher(testScheduler)
        val local = buildJsonObject { put("message", "TEST alarm disarmed"); put("hass_confirm_id", "c1") }
        val inbox = PushInbox(dir, io = io)
        assertTrue(inbox.accept(PushDelivery.from(local, "home", "Home")) is PushInbox.Accept.Stored)
        inbox.remove(inbox.pending().single())

        val backup = PushDelivery.from(parseFallbackPush(posted.toByteArray(), "secret")!!, "home", "Home")
        assertEquals(PushInbox.Accept.Duplicate, inbox.accept(backup))
        assertEquals(PushInbox.Accept.Duplicate, PushInbox(dir, io = io).accept(backup))
    }

    private fun entry(id: String, time: Long, sentAt: Long? = time, tag: String? = "alarm", home: String = "home") =
        HKINotification(id = id, message = id, timestamp = time, tag = tag, instanceId = home, sentAt = sentAt)

    @Test
    fun `an older armed never replaces a newer disarmed`() {
        val history = listOf(entry("disarmed", 2_000))
        assertTrue(isSupersededByNewer(history, "home", "alarm", 1_000))
        assertFalse(isSupersededByNewer(history, "home", "alarm", 3_000))
        assertFalse(isSupersededByNewer(history, "home", "doorbell", 1_000))
        assertFalse(isSupersededByNewer(history, "other home", "alarm", 1_000))
        // Without a time from the sender nothing is known about the order.
        assertFalse(isSupersededByNewer(history, "home", "alarm", null))
        assertFalse(isSupersededByNewer(listOf(entry("x", 2_000, sentAt = null)), "home", "alarm", 1_000))
    }

    @Test
    fun `a late one is listed below what happened after it`() {
        val history = listOf(entry("disarmed", 2_000), entry("old", 500))
        assertEquals(listOf("disarmed", "armed", "old"), history.withEntry(entry("armed", 1_000)).map { it.id })
        assertEquals("plain", history.withEntry(entry("plain", 100, sentAt = null)).first().id)
    }

    @Test
    fun `when is read in seconds and milliseconds`() {
        fun at(value: String) = notificationSentAt(appJson.parseToJsonElement("""{"when":$value}""").jsonObject)
        assertEquals(1_797_344_358_000, at("1797344358"))
        assertEquals(1_797_344_358_000, at("\"1797344358\""))
        assertEquals(1_797_344_358_123, at("1797344358123"))
        assertNull(at("\"soon\""))
        assertNull(at("0"))
        assertNull(notificationSentAt(null))
        assertNotNull(at("1797344358.5"))
    }
}
