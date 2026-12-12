package com.jimz011apps.hki7.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotificationLinkTest {
    @Test
    fun `web links open the browser`() {
        assertEquals(NotificationLink.Web("https://example.com/a"), notificationLink("https://example.com/a"))
        assertEquals(NotificationLink.Web("http://example.com"), notificationLink(" http://example.com "))
    }

    @Test
    fun `entityId opens that entity`() {
        assertEquals(NotificationLink.Entity("light.kitchen"), notificationLink("entityId:light.kitchen"))
    }

    @Test
    fun `entityId prefix and id are read loosely`() {
        assertEquals(NotificationLink.Entity("light.kitchen"), notificationLink("entityid: Light.Kitchen "))
    }

    @Test
    fun `an entityId that is no entity id opens the app`() {
        assertEquals(NotificationLink.App, notificationLink("entityId:kitchen light"))
        assertEquals(NotificationLink.App, notificationLink("entityId:"))
    }

    @Test
    fun `Home Assistant paths and other schemes open the app`() {
        assertEquals(NotificationLink.App, notificationLink("/lovelace/cameras"))
        assertEquals(NotificationLink.App, notificationLink("app://com.example"))
        assertEquals(NotificationLink.App, notificationLink(null))
    }

    @Test
    fun `noAction does nothing`() {
        assertEquals(NotificationLink.None, notificationLink("noAction"))
        assertEquals(NotificationLink.None, notificationLink("NOACTION"))
    }

    @Test
    fun `video extension comes from the url`() {
        assertEquals("mp4", notificationVideoExtension("https://home.example/api/frigate/notifications/1/clip.mp4"))
        assertEquals("webm", notificationVideoExtension("https://cdn.example/a/b.WEBM?token=1#t=2"))
    }

    @Test
    fun `video without a known extension is stored as mp4`() {
        assertEquals("mp4", notificationVideoExtension("https://home.example/api/camera_clip/123"))
        assertEquals("mp4", notificationVideoExtension("https://home.example/clip.php"))
    }

    @Test
    fun `stream playlists are not stored`() {
        assertNull(notificationVideoExtension("https://home.example/api/frigate/notifications/1/master.m3u8"))
    }

    @Test
    fun `archived videos stay and only the newest others`() {
        fun entry(id: String, timestamp: Long, archived: Boolean = false) =
            HKINotification(id = id, message = id, timestamp = timestamp, archived = archived, videoPath = "/v/$id.mp4")
        val history = listOf(
            entry("old-archived", 1, archived = true),
            entry("a", 10),
            entry("b", 30),
            entry("c", 20),
            HKINotification(id = "no-video", message = "x", timestamp = 40),
        )
        assertEquals(
            setOf("/v/old-archived.mp4", "/v/b.mp4", "/v/c.mp4"),
            keptNotificationVideos(history, limit = 2)
        )
    }
}
