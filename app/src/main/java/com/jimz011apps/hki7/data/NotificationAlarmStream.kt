package com.jimz011apps.hki7.data

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.provider.Settings
import com.jimz011apps.hki7.R
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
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

/** Where an alarm stream sound comes from, in the order they are tried. */
internal sealed interface AlarmSoundSource {
    val label: String

    /** A content URI: the phone's notification sound, or its alarm sound. */
    data class Content(val uri: String, override val label: String) : AlarmSoundSource

    /** HKI 7's own tone, for when the phone has no usable sound set. */
    data object Bundled : AlarmSoundSource {
        override val label = "bundled"
    }
}

/** The settings URIs Android resolves to the phone's current notification and alarm sounds. */
internal const val DEFAULT_NOTIFICATION_SOUND_URI = "content://settings/system/notification_sound"
internal const val DEFAULT_ALARM_SOUND_URI = "content://settings/system/alarm_alert"

/**
 * The sounds to try, best first. [notificationSound] and [alarmSound] are the phone's settings
 * (`Settings.System.NOTIFICATION_SOUND` / `ALARM_ALERT`): null or blank means the user chose None,
 * and that one is skipped, never played as silence. The bundled tone always comes last, so there
 * is a sound even when both are None or can't be opened.
 */
internal fun alarmSoundCandidates(notificationSound: String?, alarmSound: String?): List<AlarmSoundSource> = buildList {
    if (!notificationSound.isNullOrBlank()) add(AlarmSoundSource.Content(DEFAULT_NOTIFICATION_SOUND_URI, "notification sound"))
    if (!alarmSound.isNullOrBlank()) add(AlarmSoundSource.Content(DEFAULT_ALARM_SOUND_URI, "alarm sound"))
    add(AlarmSoundSource.Bundled)
}

/** The alarm stream's volume, behind an interface so the raise/restore rules can be tested. */
internal interface AlarmVolume {
    fun current(): Int
    fun max(): Int
    fun set(volume: Int)
}

/**
 * Where the volume to restore is kept while it is raised, so that it is put back even when the
 * process dies mid-alarm: [AlarmVolumeGuard.recover] runs at the next start.
 */
internal interface SavedAlarmVolume {
    fun get(): Int?
    fun set(level: Int?)

    object None : SavedAlarmVolume {
        override fun get(): Int? = null
        override fun set(level: Int?) = Unit
    }
}

/**
 * `alarm_stream_max`: raises the alarm volume to its maximum and puts it back afterwards. With
 * overlapping alerts the volume from before the first is restored after the last. A failed raise
 * leaves nothing to restore. [restore] must run for every [raise], failures and cancellation
 * included, which is why callers use it from a `finally` under `NonCancellable`.
 */
internal class AlarmVolumeGuard(
    private val volume: AlarmVolume,
    private val saved: SavedAlarmVolume = SavedAlarmVolume.None
) {
    private val lock = Mutex()
    private var holders = 0
    private var before: Int? = null

    /**
     * A volume a process that died mid-alarm left raised, put back on construction, before any
     * [raise] could save the raised volume as the one to return to.
     */
    val recovered: Int? = runCatching { saved.get() }.getOrNull()?.also { putBack(it) }

    /** Returns the volume in force while the sound plays, for the diagnostics. */
    suspend fun raise(): Int = lock.withLock {
        if (holders++ == 0) {
            val current = volume.current()
            before = try {
                // Saved first: a crash between the two must still find something to restore.
                saved.set(current)
                volume.set(volume.max())
                current
            } catch (e: Exception) {
                PushDiagnostics.record("alarm.volume", detail = "raise failed ${PushDiagnostics.describe(e)}")
                try { saved.set(null) } catch (_: Exception) { }
                null
            }
        }
        volume.current()
    }

    suspend fun restore() = lock.withLock {
        if (holders == 0) return@withLock
        if (--holders == 0) {
            before?.let { level ->
                putBack(level)
                PushDiagnostics.record("alarm.volume", detail = "restored to $level")
            }
            before = null
        }
    }

    private fun putBack(level: Int) {
        try {
            volume.set(level)
            saved.set(null)
        } catch (e: Exception) {
            PushDiagnostics.record("alarm.volume", detail = "restore failed ${PushDiagnostics.describe(e)}")
        }
    }
}

/** A started sound, as far as the playback loop needs to know it. */
internal interface AlarmPlayer {
    val isPlaying: Boolean
    /** Set by the player's error callback. */
    val failure: String?
    fun stop()
}

internal enum class AlarmStopReason { DISMISSED, TIMEOUT, STOPPED, ENDED, PLAYER_ERROR, CANCELLED }

/**
 * Keeps [player] going until the notification leaves the shade (tapped or swiped away), [stop]
 * asks for it, the player fails or ends, or [maxMs] passes. [stillShowing] null means there is no
 * notification to watch (the app was open); [posted] false means it has not been posted yet, and
 * the shade isn't consulted until it has, so the sound can't be stopped before it starts.
 */
internal suspend fun runAlarmPlayback(
    player: AlarmPlayer,
    posted: () -> Boolean,
    stillShowing: (() -> Boolean)?,
    stop: () -> Boolean,
    maxMs: Long,
    pollMs: Long
): AlarmStopReason {
    var waited = 0L
    try {
        while (true) {
            delay(pollMs)
            waited += pollMs
            player.failure?.let { return AlarmStopReason.PLAYER_ERROR }
            if (stop()) return AlarmStopReason.STOPPED
            if (stillShowing != null && posted() && !stillShowing()) return AlarmStopReason.DISMISSED
            if (!player.isPlaying) return AlarmStopReason.ENDED
            if (waited >= maxMs) return AlarmStopReason.TIMEOUT
        }
    } catch (e: CancellationException) {
        throw e
    } finally {
        val _ = runCatching { player.stop() }
    }
}

/**
 * Plays an alarm stream push's sound with [MediaPlayer] on [AudioAttributes.USAGE_ALARM]: the
 * phone's notification sound, else its alarm sound, else HKI 7's own tone, looped until the
 * notification is opened or dismissed, or for at most [MAX_PLAY_MS]. The alarm stream channel is
 * silent itself, so this is the only sound, started once per push (picture and video updates
 * never start it again).
 *
 * The alarm stream is not muted by silent or vibrate mode, and Do Not Disturb lets it through
 * only when its settings allow alarms; nothing here changes the ringer mode or Do Not Disturb.
 * `alarm_stream` plays at the user's alarm volume (inaudible at 0, and quiet at the lowest steps);
 * `alarm_stream_max` raises it for the sound.
 *
 * One alarm at a time: a newer alarm stream push takes over from one still sounding.
 */
internal object NotificationAlarmSound {
    private const val MAX_PLAY_MS = 30_000L
    private const val POLL_MS = 250L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val attributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private var volumeGuard: AlarmVolumeGuard? = null
    private var current: Pair<String, Job>? = null
    private val stopRequests = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    /**
     * Starts the sound for history entry [historyId]. [stillShowing] null: nothing in the shade to
     * watch (the app was open), so it plays until [stop] or the time limit. [posted] tells when
     * the notification is in the shade, so the shade is only watched from then on.
     */
    fun play(
        context: Context,
        stream: AlarmStream,
        instanceId: String?,
        historyId: String,
        posted: () -> Boolean,
        stillShowing: (() -> Boolean)?
    ) {
        if (stream == AlarmStream.NONE) return
        val app = context.applicationContext
        PushDiagnostics.record("alarm.requested", instanceId, historyId,
            "stream=${if (stream == AlarmStream.ALARM_MAX) "alarm_stream_max" else "alarm_stream"} watch=${if (stillShowing == null) "app" else "shade"}")
        synchronized(this) {
            current?.let { (previous, job) ->
                PushDiagnostics.record("alarm.stopped", instanceId, previous, "reason=superseded by ${historyId.take(8)}")
                job.cancel()
            }
            val job = scope.launch { playSession(app, stream, instanceId, historyId, posted, stillShowing) }
            current = historyId to job
            job.invokeOnCompletion { synchronized(this) { if (current?.second === job) current = null } }
        }
    }

    /**
     * At app start: an `alarm_stream_max` alarm cut short by the process dying left the alarm
     * volume at its maximum; this puts back the user's own.
     */
    fun recoverVolume(context: Context) {
        val app = context.applicationContext
        scope.launch { val _ = guard(app) }
    }

    private fun guard(app: Context): AlarmVolumeGuard? = synchronized(this) {
        volumeGuard ?: run {
            val audio = app.getSystemService(AudioManager::class.java) ?: return null
            val volume = object : AlarmVolume {
                override fun current() = audio.getStreamVolume(AudioManager.STREAM_ALARM)
                override fun max() = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                override fun set(volume: Int) = audio.setStreamVolume(AudioManager.STREAM_ALARM, volume, 0)
            }
            val prefs = app.getSharedPreferences("hki7_alarm_volume", Context.MODE_PRIVATE)
            val saved = object : SavedAlarmVolume {
                override fun get(): Int? = prefs.getInt("restore_to", -1).takeIf { it >= 0 }
                override fun set(level: Int?) {
                    // commit, not apply: it must be on disk before the volume goes up.
                    val _ = prefs.edit().apply { if (level == null) remove("restore_to") else putInt("restore_to", level) }.commit()
                }
            }
            AlarmVolumeGuard(volume, saved).also { guard ->
                volumeGuard = guard
                guard.recovered?.let {
                    PushDiagnostics.record("alarm.volume", detail = "restored $it, left raised by an earlier process")
                }
            }
        }
    }

    /** Stops the sound of [historyId], if it is the one sounding: opened or dismissed in the app. */
    fun stop(historyId: String) {
        if (synchronized(this) { current?.first == historyId }) stopRequests += historyId
    }

    /** Stops whichever alarm is sounding (debug tooling). */
    internal fun stopCurrent() {
        synchronized(this) { current?.first }?.let { stopRequests += it }
    }

    private suspend fun playSession(
        app: Context,
        stream: AlarmStream,
        instanceId: String?,
        historyId: String,
        posted: () -> Boolean,
        stillShowing: (() -> Boolean)?
    ) {
        val audio = app.getSystemService(AudioManager::class.java) ?: run {
            PushDiagnostics.record("alarm.failed", instanceId, historyId, "no AudioManager")
            return
        }
        val guard = guard(app) ?: run {
            PushDiagnostics.record("alarm.failed", instanceId, historyId, "no AudioManager")
            return
        }
        PushDiagnostics.record("alarm.state", instanceId, historyId, audioState(app, audio))

        val raise = stream == AlarmStream.ALARM_MAX
        var player: MediaPlayer? = null
        try {
            if (raise) {
                val level = guard.raise()
                PushDiagnostics.record("alarm.volume", instanceId, historyId, "raised to $level/${audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)}")
            } else if (audio.getStreamVolume(AudioManager.STREAM_ALARM) == 0) {
                PushDiagnostics.record("alarm.volume", instanceId, historyId, "alarm volume 0: inaudible, left as set")
            }
            // No audio focus request: alarm stream playback needs none, and Android 16's audio
            // hardening refuses one from an app that isn't on screen anyway.

            val started = startFirstPlayable(app, instanceId, historyId) ?: run {
                PushDiagnostics.record("alarm.failed", instanceId, historyId, "no sound could be played")
                return
            }
            player = started.first
            val handle = started.second
            val reason = runAlarmPlayback(
                handle, posted, stillShowing,
                stop = { stopRequests.remove(historyId) },
                maxMs = MAX_PLAY_MS, pollMs = POLL_MS
            )
            PushDiagnostics.record("alarm.stopped", instanceId, historyId,
                "reason=${reason.name.lowercase(Locale.ROOT)}" + (handle.failure?.let { " error=$it" } ?: ""))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PushDiagnostics.record("alarm.failed", instanceId, historyId, PushDiagnostics.describe(e))
        } finally {
            withContext(NonCancellable) {
                stopRequests.remove(historyId)
                player?.let { val _ = runCatching { it.stop() }; it.release() }
                if (raise) guard.restore()
            }
        }
    }

    /** Tries each source until one plays, reporting which. */
    private fun startFirstPlayable(app: Context, instanceId: String?, historyId: String): Pair<MediaPlayer, AlarmPlayer>? {
        val resolver = app.contentResolver
        val candidates = alarmSoundCandidates(
            runCatching { Settings.System.getString(resolver, Settings.System.NOTIFICATION_SOUND) }.getOrNull(),
            runCatching { Settings.System.getString(resolver, Settings.System.ALARM_ALERT) }.getOrNull()
        )
        val skipped = mutableListOf<String>()
        for (source in candidates) {
            val player = MediaPlayer()
            var failure: String? = null
            try {
                player.setAudioAttributes(attributes)
                when (source) {
                    is AlarmSoundSource.Content -> player.setDataSource(app, Uri.parse(source.uri))
                    AlarmSoundSource.Bundled -> app.resources.openRawResourceFd(R.raw.hki_alarm_fallback).use {
                        player.setDataSource(it.fileDescriptor, it.startOffset, it.length)
                    }
                }
                player.isLooping = true
                player.setOnErrorListener { _, what, extra -> failure = "what=$what extra=$extra"; true }
                player.prepare()
                player.start()
                val device = player.routedDevice?.type
                PushDiagnostics.record("alarm.playing", instanceId, historyId,
                    "sound=${source.label}" + (if (skipped.isEmpty()) "" else " skipped=${skipped.joinToString(",")}") +
                        " playing=${player.isPlaying} device=${device ?: "unknown"}")
                val handle = object : AlarmPlayer {
                    override val isPlaying get() = runCatching { player.isPlaying }.getOrDefault(false)
                    override val failure get() = failure
                    override fun stop() = player.stop()
                }
                return player to handle
            } catch (e: Exception) {
                skipped += "${source.label}(${PushDiagnostics.describe(e)})"
                player.release()
            }
        }
        PushDiagnostics.record("alarm.sound", instanceId, historyId, "skipped=${skipped.joinToString(",")}")
        return null
    }

    /** Ringer mode, alarm volume and Do Not Disturb, for the diagnostics. */
    private fun audioState(app: Context, audio: AudioManager): String {
        val ringer = when (audio.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "silent"
            AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
            else -> "normal"
        }
        val manager = app.getSystemService(NotificationManager::class.java)
        val dnd = when (runCatching { manager?.currentInterruptionFilter }.getOrNull()) {
            NotificationManager.INTERRUPTION_FILTER_ALL -> "off"
            NotificationManager.INTERRUPTION_FILTER_PRIORITY -> {
                val alarms = runCatching {
                    manager!!.notificationPolicy.priorityCategories and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS != 0
                }.getOrNull()
                "priority(alarms=${alarms ?: "unknown"})"
            }
            NotificationManager.INTERRUPTION_FILTER_ALARMS -> "alarms only"
            NotificationManager.INTERRUPTION_FILTER_NONE -> "total silence (alarms blocked)"
            else -> "unknown"
        }
        // Android 15+ (and Samsung's "audio hardening") mutes playback from an app in the
        // background without a foreground service. A push through the UnifiedPush backup can arrive
        // that way. It may also mute a service that was started at boot or after an update, until
        // MainActivity.onStart starts it again; that case still says "foreground service" here.
        val info = android.app.ActivityManager.RunningAppProcessInfo()
        android.app.ActivityManager.getMyMemoryState(info)
        val process = when {
            info.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> "visible"
            info.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE -> "foreground service"
            else -> "background (may be muted)"
        }
        return "ringer=$ringer alarmVolume=${audio.getStreamVolume(AudioManager.STREAM_ALARM)}/" +
            "${audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)} dnd=$dnd process=$process"
    }
}
