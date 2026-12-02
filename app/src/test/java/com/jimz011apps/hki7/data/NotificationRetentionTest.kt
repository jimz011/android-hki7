package com.jimz011apps.hki7.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationRetentionTest {
    private val now = 1_000_000_000_000L
    private val hour = 60L * 60 * 1000

    @Test
    fun `entries older than the chosen hours are purged, archived ones are kept`() {
        val cutoff = notificationRetentionCutoff(12, now)
        assertTrue(entry(now - 11 * hour).survivesHistoryPurge(cutoff))
        assertFalse(entry(now - 13 * hour).survivesHistoryPurge(cutoff))
        assertTrue(entry(now - 13 * hour, archived = true).survivesHistoryPurge(cutoff))
    }

    @Test
    fun `zero hours keeps everything`() {
        assertTrue(entry(now - 10_000 * hour).survivesHistoryPurge(notificationRetentionCutoff(0, now)))
    }

    @Test
    fun `untagged notifications get a stable id per history entry`() {
        assertEquals(systemNotificationId("a", null, "id-1"), systemNotificationId("a", null, "id-1"))
        assertNotEquals(systemNotificationId("a", null, "id-1"), systemNotificationId("a", null, "id-2"))
        assertEquals(systemNotificationId("a", "door", "id-1"), systemNotificationId("a", "door", "id-2"))
    }

    private fun entry(timestamp: Long, archived: Boolean = false) =
        HKINotification(id = timestamp.toString(), message = "m", timestamp = timestamp, archived = archived)
}
