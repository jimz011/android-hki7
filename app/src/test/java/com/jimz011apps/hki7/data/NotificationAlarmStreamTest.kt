package com.jimz011apps.hki7.data

import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class NotificationAlarmStreamTest {
    @Test
    fun `alarm stream channels are recognised as in the official app`() {
        assertEquals(AlarmStream.ALARM, alarmStreamOf("alarm_stream"))
        assertEquals(AlarmStream.ALARM_MAX, alarmStreamOf("alarm_stream_max"))
        assertEquals(AlarmStream.ALARM, alarmStreamOf(" Alarm_Stream "))
        assertEquals(AlarmStream.NONE, alarmStreamOf("alarm"))
        assertEquals(AlarmStream.NONE, alarmStreamOf("doorbell"))
        assertEquals(AlarmStream.NONE, alarmStreamOf(null))
    }

    @Test
    fun `ordinary channels keep the ha home channel scheme`() {
        assertEquals("ha_abc123_doorbell_rings", notificationChannelId("abc123", "Doorbell rings"))
        assertEquals("ha_abc123_general", notificationChannelId("abc123", null))
        assertEquals("ha_abc123_general", notificationChannelId("abc123", " "))
        assertEquals("ha_default_general", notificationChannelId(null, null))
        assertEquals("ha_0123456789ab_x", notificationChannelId("0123456789abcdef", "x"))
    }

    @Test
    fun `both alarm stream channels share a channel apart from the old alarm_stream id`() {
        val alarm = notificationChannelId("abc123", "alarm_stream")
        assertEquals("haalarm_abc123", alarm)
        assertEquals(alarm, notificationChannelId("abc123", "alarm_stream_max"))
        // A channel created before this support has the normal sound and can't be changed.
        assertNotEquals("ha_abc123_alarm_stream", alarm)
        assertNotEquals(alarm, notificationChannelId("other", "alarm_stream"))
    }

    @Test
    fun `importance maps the official values and defaults to high`() {
        assertEquals(NotificationManager.IMPORTANCE_MAX, notificationChannelImportance("max"))
        assertEquals(NotificationManager.IMPORTANCE_HIGH, notificationChannelImportance("high"))
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, notificationChannelImportance("default"))
        assertEquals(NotificationManager.IMPORTANCE_LOW, notificationChannelImportance("LOW"))
        assertEquals(NotificationManager.IMPORTANCE_MIN, notificationChannelImportance("min"))
        assertEquals(NotificationManager.IMPORTANCE_HIGH, notificationChannelImportance(null))
        assertEquals(NotificationManager.IMPORTANCE_HIGH, notificationChannelImportance("loud"))
    }

    @Test
    fun `priority maps the official values and defaults to high`() {
        assertEquals(NotificationCompat.PRIORITY_MAX, notificationPriority("max"))
        assertEquals(NotificationCompat.PRIORITY_HIGH, notificationPriority("high"))
        assertEquals(NotificationCompat.PRIORITY_DEFAULT, notificationPriority("default"))
        assertEquals(NotificationCompat.PRIORITY_LOW, notificationPriority(" low"))
        assertEquals(NotificationCompat.PRIORITY_MIN, notificationPriority("min"))
        assertEquals(NotificationCompat.PRIORITY_HIGH, notificationPriority(null))
    }
}
