package com.jimz011apps.hki7.data

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

/**
 * `data.channel: alarm_stream` / `alarm_stream_max`, as in the official Home Assistant companion
 * app: the notification's sound plays on the alarm stream, which silent and vibrate mode do not
 * mute and Do Not Disturb lets through when it allows alarms. `alarm_stream_max` raises the alarm
 * volume to its maximum for the sound and puts it back afterwards.
 */
internal enum class AlarmStream { NONE, ALARM, ALARM_MAX }

internal const val ALARM_STREAM_CHANNEL = "alarm_stream"
internal const val ALARM_STREAM_MAX_CHANNEL = "alarm_stream_max"

internal fun alarmStreamOf(channel: String?): AlarmStream = when (channel?.trim()?.lowercase(Locale.ROOT)) {
    ALARM_STREAM_CHANNEL -> AlarmStream.ALARM
    ALARM_STREAM_MAX_CHANNEL -> AlarmStream.ALARM_MAX
    else -> AlarmStream.NONE
}

/**
 * The Android channel id for a push from [instanceId] asking for [channel]: `ha_<home>_<channel>`.
 * Both alarm stream channels share `haalarm_<home>`, apart from that scheme: a channel's sound is
 * fixed when it is created, and `ha_<home>_alarm_stream` may already exist from before this
 * support, as an ordinary channel with the default notification sound.
 */
internal fun notificationChannelId(instanceId: String?, channel: String?): String {
    val home = instanceId?.take(12)?.replace(Regex("[^A-Za-z0-9]+"), "_") ?: "default"
    if (alarmStreamOf(channel) != AlarmStream.NONE) return "haalarm_$home"
    val part = channel?.takeIf { it.isNotBlank() } ?: "general"
    return "ha_${home}_" + part.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_")
}

/**
 * `data.importance`, used when the channel is created (Android keeps a channel's importance after
 * that, except that it may still be lowered while the user has not changed it). Values as in the
 * official app; without one, or with an unknown one, high, which HKI 7 has always used.
 */
internal fun notificationChannelImportance(value: String?): Int = when (value?.trim()?.lowercase(Locale.ROOT)) {
    "max" -> NotificationManager.IMPORTANCE_MAX
    "low" -> NotificationManager.IMPORTANCE_LOW
    "min" -> NotificationManager.IMPORTANCE_MIN
    "default" -> NotificationManager.IMPORTANCE_DEFAULT
    else -> NotificationManager.IMPORTANCE_HIGH
}

/** `data.priority`, as in the official app; without one, or with an unknown one, high. */
internal fun notificationPriority(value: String?): Int = when (value?.trim()?.lowercase(Locale.ROOT)) {
    "max" -> NotificationCompat.PRIORITY_MAX
    "low" -> NotificationCompat.PRIORITY_LOW
    "min" -> NotificationCompat.PRIORITY_MIN
    "default" -> NotificationCompat.PRIORITY_DEFAULT
    else -> NotificationCompat.PRIORITY_HIGH
}

/**
 * Plays the notification sound on the alarm stream. The alarm stream channel itself is silent, so
 * this is the only sound; it plays once per push (never for the silent picture and video updates
 * that follow) and stops early when the notification is tapped or swiped away.
 */
internal object NotificationAlarmSound {
    private const val TAG = "HKI7AlarmStream"
    private const val MAX_PLAY_MS = 30_000L
    private const val POLL_MS = 250L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val volumeLock = Mutex()
    private var raised = 0
    private var volumeBefore: Int? = null

    private val attributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    /** [stillShowing] null: nothing in the shade to watch (the app was open), so it plays out. */
    fun play(context: Context, stream: AlarmStream, stillShowing: (() -> Boolean)?) {
        if (stream == AlarmStream.NONE) return
        val app = context.applicationContext
        scope.launch {
            val audio = app.getSystemService(AudioManager::class.java) ?: return@launch
            val max = stream == AlarmStream.ALARM_MAX
            if (max) raiseVolume(audio)
            try {
                val ringtone = RingtoneManager.getRingtone(app, Settings.System.DEFAULT_NOTIFICATION_URI)
                    ?: RingtoneManager.getRingtone(app, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
                    ?: return@launch
                ringtone.audioAttributes = attributes
                ringtone.isLooping = false
                ringtone.play()
                var waited = 0L
                // Started asynchronously: give it a moment before isPlaying can mean "finished".
                delay(POLL_MS)
                while (waited < MAX_PLAY_MS && ringtone.isPlaying && stillShowing?.invoke() != false) {
                    delay(POLL_MS)
                    waited += POLL_MS
                }
                ringtone.stop()
            } catch (e: Exception) {
                Log.w(TAG, "alarm stream sound failed: ${e.javaClass.simpleName}")
            } finally {
                if (max) restoreVolume(audio)
            }
        }
    }

    // Overlapping alarm_stream_max pushes: the volume from before the first is restored after the last.
    private suspend fun raiseVolume(audio: AudioManager) = volumeLock.withLock {
        if (raised++ == 0) {
            volumeBefore = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            runCatching {
                audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            }.onFailure { volumeBefore = null; Log.w(TAG, "could not raise alarm volume: ${it.javaClass.simpleName}") }
        }
    }

    private suspend fun restoreVolume(audio: AudioManager) = volumeLock.withLock {
        if (--raised == 0) {
            volumeBefore?.let { before -> runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, before, 0) } }
            volumeBefore = null
        }
    }
}
