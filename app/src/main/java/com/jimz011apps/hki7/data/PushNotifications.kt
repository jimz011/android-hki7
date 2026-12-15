package com.jimz011apps.hki7.data

import androidx.core.net.toUri
import android.Manifest
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.car.CarNotificationContent
import com.jimz011apps.hki7.car.carNotificationIntent
import androidx.car.app.notification.CarAppExtender
import androidx.car.app.notification.CarNotificationManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale
import java.net.HttpURLConnection
import java.net.URL
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.nanoseconds

const val EXTRA_HA_INSTANCE_ID = "com.jimz011apps.hki7.extra.HA_INSTANCE_ID"

/** The entity whose dialog a tapped notification (`entityId:…`) opens. */
const val EXTRA_NOTIFICATION_ENTITY_ID = "com.jimz011apps.hki7.extra.NOTIFICATION_ENTITY_ID"

/** The history entry whose video a tapped notification plays. */
const val EXTRA_NOTIFICATION_VIDEO_ID = "com.jimz011apps.hki7.extra.NOTIFICATION_VIDEO_ID"

/** Where a notification's `clickAction`, or the `uri` of a `URI` action, leads. */
sealed interface NotificationLink {
    data class Web(val url: String) : NotificationLink
    /** `entityId:light.kitchen`, like the official app: that entity's dialog. */
    data class Entity(val entityId: String) : NotificationLink
    /** Anything else (HA's `/lovelace/…` paths, other schemes): HKI itself, on the sending home. */
    data object App : NotificationLink
    /** `noAction`: tapping does nothing. */
    data object None : NotificationLink
}

private val NOTIFICATION_ENTITY_ID = Regex("^[a-z0-9_]+\\.[a-z0-9_]+$")

internal fun notificationLink(uri: String?): NotificationLink {
    val value = uri?.trim().orEmpty()
    return when {
        value.equals("noAction", ignoreCase = true) -> NotificationLink.None
        isWebLink(value) -> NotificationLink.Web(value)
        value.startsWith("entityId:", ignoreCase = true) ->
            value.substringAfter(':').trim().lowercase(Locale.ROOT)
                .takeIf(NOTIFICATION_ENTITY_ID::matches)
                ?.let { NotificationLink.Entity(it) }
                ?: NotificationLink.App
        else -> NotificationLink.App
    }
}

internal fun isWebLink(uri: String?): Boolean =
    uri != null && (uri.startsWith("http://", ignoreCase = true) || uri.startsWith("https://", ignoreCase = true))

/** Something a notification asked HKI to show: an entity's dialog or the video it came with. */
sealed interface NotificationTarget {
    data class Entity(val instanceId: String?, val entityId: String) : NotificationTarget
    data class Video(val historyId: String) : NotificationTarget
}

/**
 * The target of the last tapped notification, link or in-app button. Shown by the host at the app
 * root rather than by whatever was tapped, since the in-app banner that offers it is gone seconds
 * later and a tap in the shade has no UI of its own at all.
 */
object NotificationTargets {
    private val _pending = MutableStateFlow<NotificationTarget?>(null)
    val pending: StateFlow<NotificationTarget?> = _pending.asStateFlow()

    fun open(target: NotificationTarget) {
        _pending.value = target
    }

    /** Shown and closed, or given up on; a newer target is left alone. */
    fun done(target: NotificationTarget) {
        val _ = _pending.compareAndSet(target, null)
    }

    /** Reads a target from an intent built by [PushNotificationHandler]. */
    fun openFrom(intent: Intent?) {
        if (intent == null) return
        intent.getStringExtra(EXTRA_NOTIFICATION_ENTITY_ID)?.let { entityId ->
            open(NotificationTarget.Entity(intent.getStringExtra(EXTRA_HA_INSTANCE_ID), entityId))
            return
        }
        intent.getStringExtra(EXTRA_NOTIFICATION_VIDEO_ID)?.let { open(NotificationTarget.Video(it)) }
    }
}

/** History entries whose `data.video` is still being fetched, so the player can wait for it. */
object NotificationVideoDownloads {
    private val _pending = MutableStateFlow<Set<String>>(emptySet())
    val pending: StateFlow<Set<String>> = _pending.asStateFlow()

    internal fun started(historyId: String) = _pending.update { it + historyId }

    internal fun finished(historyId: String) = _pending.update { it - historyId }
}

/** Videos are fetched apart from the push connection, so the next notification isn't kept waiting. */
private val notificationVideoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * Whether the app may post notifications. POST_NOTIFICATIONS only exists from API 33; below that
 * the platform grants notifications by default and the only "no" is the user switching them off in
 * system settings, which is what [NotificationManagerCompat.areNotificationsEnabled] reports.
 */
fun notificationsAllowed(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    } else {
        NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

/** Process-wide visibility shared by the UI websocket and optional push foreground service. */
object AppVisibilityTracker {
    @Volatile var isVisible: Boolean = false
}

/**
 * Turns a websocket push-channel event (a `notify.mobile_app_<device>` service call) into an
 * Android system notification plus an entry in the on-device history. Mirrors the official app's
 * behavior for the common payload fields: `title`, `message`, `data.tag` (replace/cancel),
 * `data.channel` (Android notification channel), `data.image` and `data.video` attachments,
 * `data.icon_url` (the subject icon, apart from the picture), `data.clickAction` and `URI` actions (web links and `entityId:…`), and the
 * `clear_notification` special message.
 * Shared by the in-app websocket (app open) and the persistent foreground service (app closed).
 */
class PushNotificationHandler(
    private val context: Context,
    private val prefs: PreferencesManager,
    private val sourceInstanceId: String? = null,
    private val sourceInstanceName: String? = null
) {
    /**
     * Stage 2 of the [PushPipeline]: puts [delivery] in the history as text, at once, and returns
     * the rest (the Android notification and the attachments) for the pipeline to run beside the
     * next push. Null for `clear_notification`, an event without a message, or an entry a replay
     * finds already committed.
     */
    suspend fun commit(delivery: PushDelivery): PushFollowUp? {
        val event = delivery.event
        val message = event["message"]?.jsonPrimitive?.contentOrNull ?: run {
            PushDiagnostics.record("process.ignored", delivery.instanceId, delivery.id, "no message")
            return null
        }
        val title = event["title"]?.jsonPrimitive?.contentOrNull
        val data = event["data"] as? JsonObject
        val tag = data?.get("tag")?.jsonPrimitive?.contentOrNull
        val activeSource = if (sourceInstanceId == null) prefs.activeHomeAssistantInstance.first() else null
        val instanceId = sourceInstanceId ?: activeSource?.id
        val instanceName = sourceInstanceName ?: activeSource?.name

        val sentAt = notificationSentAt(data)
        // A push can be held up (the phone was offline, a push server or an automation kept it).
        // If a newer one with the same tag is already here, this one must not replace it.
        val superseded = isSupersededByNewer(prefs.notificationHistory.first(), instanceId, tag, sentAt)

        if (message.trim().equals("clear_notification", ignoreCase = true)) {
            if (superseded) {
                PushDiagnostics.record("process.ignored", instanceId, delivery.id, "clear is older than what is shown")
                return null
            }
            if (tag != null) {
                val systemId = systemNotificationId(instanceId, tag, "")
                NotificationPostGate.clear(systemId)
                notificationManager().cancel(systemId)
            }
            PushDiagnostics.record("process.cleared", instanceId, delivery.id, if (tag != null) "tagged" else "no tag")
            return null
        }

        val actions = parseNotificationActions(data)
        val clickAction = data?.get("clickAction")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val historyId = delivery.id
        // When it happened, if the sender says so and it isn't in the future.
        val receivedAt = sentAt?.coerceAtMost(delivery.receivedAt) ?: delivery.receivedAt
        val video = (data?.get("video") as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val systemId = systemNotificationId(instanceId, tag, historyId)
        // Decided on arrival, like before: while HKI is visible the banner and panel carry it.
        val visibleOnArrival = AppVisibilityTracker.isVisible
        // Marked before anything can be tapped, so a tap that comes before the video waits for it.
        if (video != null && !superseded) NotificationVideoDownloads.started(historyId)

        val committed = appendHistoryIfAbsent(
            HKINotification(
                id = historyId,
                title = title,
                message = message,
                timestamp = receivedAt,
                tag = tag,
                instanceId = instanceId,
                instanceName = instanceName,
                actions = actions,
                clickAction = clickAction,
                sentAt = sentAt
            )
        )
        if (!committed) {
            if (video != null && !superseded) NotificationVideoDownloads.finished(historyId)
            PushDiagnostics.record("history.alreadyCommitted", instanceId, historyId, "replay skipped")
            return null
        }
        PushDiagnostics.record("history.committed", instanceId, historyId, if (tag != null) "tagged" else "untagged")
        if (superseded) {
            PushDiagnostics.record("android.suppressed", instanceId, historyId, "reason=a newer one with this tag is already here")
            return null
        }
        NotificationPostGate.claim(systemId, historyId)

        val alarmStream = alarmStreamOf((data?.get("channel") as? JsonPrimitive)?.contentOrNull)
        return PushFollowUp { mediaAllowed ->
            var icon: android.graphics.Bitmap? = null
            suspend fun post(picture: android.graphics.Bitmap?, update: Boolean) = postSystemNotification(
                title, message, data, tag, instanceId, instanceName, actions, clickAction, historyId, receivedAt,
                picture, icon, playsVideo = video != null, update = update
            )

            // An alarm stream push is heard at once, before any attachment is waited for, and only
            // here, never for the silent updates that follow. While the app is visible the banner
            // shows it and there is no notification to watch; otherwise the shade is watched from
            // the moment the notification is posted, so the sound stops when it is opened or
            // swiped away but can't be stopped before it is there.
            val postedToShade = java.util.concurrent.atomic.AtomicBoolean(false)
            if (alarmStream != AlarmStream.NONE) {
                when {
                    !notificationsAllowed(context) ->
                        PushDiagnostics.record("alarm.skipped", instanceId, historyId, "reason=notifications not allowed")
                    !NotificationPostGate.mayPost(systemId, historyId) ->
                        PushDiagnostics.record("alarm.skipped", instanceId, historyId, "reason=superseded or cleared")
                    else -> NotificationAlarmSound.play(
                        context, alarmStream, instanceId, historyId,
                        posted = { postedToShade.get() },
                        stillShowing = if (visibleOnArrival) null else ({
                            notificationManager().activeNotifications.any {
                                it.id == systemId && it.notification.extras.getString(EXTRA_NOTIFICATION_HISTORY_ID) == historyId
                            }
                        })
                    )
                }
            }

            val iconUrl = (data?.get("icon_url") as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            val imageUrl = (data?.get("image") as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            val media = coroutineScope {
                // The picture and the subject icon are separate attachments, fetched side by side.
                val download = if (mediaAllowed && (iconUrl != null || imageUrl != null)) async {
                    val iconFetch = async { downloadNotificationIcon(iconUrl, instanceId) }
                    val picture = downloadNotificationImage(imageUrl, instanceId)
                    NotificationMedia(picture, iconFetch.await())
                } else null
                // A quick picture goes out with the notification; a slow one follows it.
                val early = if (download == null) NotificationMedia.NONE else withTimeoutOrNull(FIRST_POST_GRACE) { download.await() }
                icon = early?.icon?.bitmap

                when {
                    visibleOnArrival ->
                        PushDiagnostics.record("android.suppressed", instanceId, historyId, "reason=app visible")
                    !notificationsAllowed(context) ->
                        PushDiagnostics.record("android.suppressed", instanceId, historyId, "reason=permission")
                    !NotificationPostGate.mayPost(systemId, historyId) -> {
                        PushDiagnostics.record("android.suppressed", instanceId, historyId, "reason=superseded or cleared")
                        NotificationAlarmSound.stop(historyId)
                    }
                    else -> {
                        post(early?.picture?.bitmap, update = false)
                        postedToShade.set(true)
                        PushDiagnostics.record("android.posted", instanceId, historyId,
                            if (early == NotificationMedia.NONE || early == null) "text" else "with media")
                    }
                }
                early ?: download?.await() ?: NotificationMedia.NONE
            }
            if (iconUrl != null || imageUrl != null) {
                PushDiagnostics.record("media.done", instanceId, historyId,
                    "icon=${media.icon?.outcome ?: if (iconUrl == null) "none" else "skipped"} " +
                        "image=${media.picture?.outcome ?: if (imageUrl == null) "none" else "skipped"}")
            }
            val picture = media.picture?.bitmap
            icon = media.icon?.bitmap
            if (picture != null || icon != null) {
                val imagePath = picture?.let { saveNotificationImage(context, historyId, it) }
                val iconPath = icon?.let { saveNotificationIcon(context, historyId, it) }
                val listed = editNotificationHistory(context, prefs) { it.withAttachments(historyId, imagePath, iconPath) } != null
                if (listed) {
                    // Only fills in a notification still showing as this entry: never one swiped
                    // away since, nor a newer one with the same tag (see postSystemNotification).
                    post(picture, update = true)
                } else {
                    PushDiagnostics.record("media.discarded", instanceId, historyId, "entry gone")
                    listOfNotNull(imagePath, iconPath).forEach { val _ = runCatching { java.io.File(it).delete() } }
                }
            }

            // `data.video` arrives after the alert rather than holding it back: Home Assistant may
            // have to cut the clip first (UniFi Protect's /api/unifiprotect/video does), which
            // takes longer than anyone should wait to hear about the doorbell.
            if (video != null) {
                if (!mediaAllowed) {
                    NotificationVideoDownloads.finished(historyId)
                } else {
                    notificationVideoScope.launch {
                        try {
                            attachNotificationVideo(video, instanceId, historyId, hasPicture = picture != null) { poster ->
                                post(poster, update = true)
                            }
                        } finally {
                            NotificationVideoDownloads.finished(historyId)
                        }
                    }
                }
            }
        }
    }

    /**
     * Fetches the video of history entry [historyId] and adds it to the entry. Without a picture of
     * its own, the entry and the notification in the shade (if still there) get a frame of it.
     */
    private suspend fun attachNotificationVideo(
        video: String,
        instanceId: String?,
        historyId: String,
        hasPicture: Boolean,
        repost: suspend (android.graphics.Bitmap) -> Unit
    ) {
        val file = downloadNotificationVideo(video, instanceId, historyId) ?: return
        val poster = if (hasPicture) null else videoPosterFrame(file)
        val posterPath = poster?.let { saveNotificationImage(context, historyId, it) }
        val listed = notificationHistoryMutex.withLock {
            val history = prefs.notificationHistory.first()
            if (history.none { it.id == historyId }) return@withLock false
            prefs.saveNotificationHistory(history.map {
                if (it.id == historyId) it.copy(videoPath = file.absolutePath, imagePath = it.imagePath ?: posterPath) else it
            })
            true
        }
        if (!listed) {
            // Deleted or cleared while the video was on its way.
            val _ = runCatching { file.delete() }
            posterPath?.let { val _ = runCatching { java.io.File(it).delete() } }
            return
        }
        if (poster != null) repost(poster)
    }

    private suspend fun postSystemNotification(
        title: String?,
        message: String,
        data: JsonObject?,
        tag: String?,
        instanceId: String?,
        instanceName: String?,
        actions: List<HKINotificationAction>,
        clickAction: String?,
        historyId: String,
        receivedAt: Long,
        picture: android.graphics.Bitmap?,
        icon: android.graphics.Bitmap?,
        playsVideo: Boolean,
        update: Boolean
    ) {
        if (!notificationsAllowed(context)) return
        val manager = notificationManager()
        val systemId = systemNotificationId(instanceId, tag, historyId)
        // An update only fills in a picture: not for a notification swiped away since, nor over a
        // newer one with the same tag.
        if (update && manager.activeNotifications.firstOrNull { it.id == systemId }
                ?.notification?.extras?.getString(EXTRA_NOTIFICATION_HISTORY_ID) != historyId
        ) return

        val requestedChannel = data?.get("channel")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val alarmStream = alarmStreamOf(requestedChannel)
        val channelName = when {
            alarmStream != AlarmStream.NONE -> context.getString(R.string.background_notification_channel_alarm_stream)
            else -> requestedChannel ?: context.getString(R.string.background_notification_channel_general)
        }
        val channelId = notificationChannelId(instanceId, requestedChannel)
        // Recreate to refresh the localized fallback name after an app-language change. Android
        // retains the user's importance and other channel preferences for an existing ID.
        manager.createNotificationChannel(
            NotificationChannel(
                channelId,
                listOfNotNull(instanceName, channelName).joinToString(" · "),
                notificationChannelImportance(data?.get("importance")?.jsonPrimitive?.contentOrNull)
            ).apply {
                if (alarmStream != AlarmStream.NONE) {
                    // Silent: NotificationAlarmSound plays the sound on the alarm stream itself.
                    // Android's own notification sound would not do: it stays quiet in vibrate
                    // mode even with alarm audio attributes (checked on a Galaxy Z Fold7). The
                    // description is what the channel's settings page shows, next to "Override
                    // Do Not Disturb", which only the user can turn on.
                    setSound(null, null)
                    enableVibration(true)
                    description = context.getString(R.string.background_notification_channel_alarm_stream_description)
                } else {
                    description = listOfNotNull("Home Assistant", instanceName, channelName).joinToString(" · ")
                }
            }
        )

        val sticky = data?.get("sticky")?.jsonPrimitive?.contentOrNull == "true"
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_hki)
            // The large icon is the subject's place (`data.icon_url`). The event's picture has the
            // big-picture style below and never stands in for it, so without one it's the app icon.
            .setLargeIcon(icon ?: appIconBitmap(context))
            .setContentTitle(title ?: instanceName ?: "Home Assistant")
            .setContentText(message)
            .setSubText(instanceName)
            .setContentIntent(bodyIntent(clickAction, instanceId, historyId, playsVideo))
            .setAutoCancel(!sticky)
            .setPriority(notificationPriority(data?.get("priority")?.jsonPrimitive?.contentOrNull))
            .setWhen(receivedAt)
            .setOnlyAlertOnce(update)
            .addExtras(android.os.Bundle().apply { putString(EXTRA_NOTIFICATION_HISTORY_ID, historyId) })
        if (alarmStream != AlarmStream.NONE) builder.setCategory(NotificationCompat.CATEGORY_ALARM)

        builder.setStyle(
            picture?.let { NotificationCompat.BigPictureStyle().bigPicture(it).setSummaryText(message) }
                ?: NotificationCompat.BigTextStyle().bigText(message)
        )

        val phoneActions = actions.mapIndexed { index, action -> buildAction(action, index, systemId, instanceId, historyId) }
        phoneActions.forEach(builder::addAction)

        // Like the official app: the same tag replaces the previous notification.
        if (prefs.androidAutoNotifications.first()) {
            // Android Auto shows only notifications extended for the car, and posted through
            // CarNotificationManager. Never otherwise: that manager extends every notification.
            builder.extend(carExtender(title, message, instanceName, historyId, actions, phoneActions))
            CarNotificationManager.from(context).notify(systemId, builder)
        } else {
            manager.notify(systemId, builder.build())
        }
    }

    /**
     * How the notification looks on the Android Auto screen: the same text, opening it in full on
     * the car screen when tapped, and only the buttons that just send Home Assistant an event.
     */
    private fun carExtender(
        title: String?,
        message: String,
        instanceName: String?,
        historyId: String,
        actions: List<HKINotificationAction>,
        phoneActions: List<NotificationCompat.Action>
    ): CarAppExtender {
        val extender = CarAppExtender.Builder()
            .setContentIntent(
                carNotificationIntent(context, historyId, CarNotificationContent(carNotificationTitle(title, instanceName), message))
            )
        carNotificationActions(actions).forEach { (index, action) ->
            phoneActions[index].actionIntent?.let { extender.addAction(R.drawable.ic_stat_hki, action.title, it) }
        }
        return extender.build()
    }

    /** Downloads HA's `data.image` attachment. Relative `/media` and `/api/image_proxy` URLs are
     * resolved against the sending server and authenticated, matching the official companion app. */
    private suspend fun downloadNotificationImage(image: String?, instanceId: String?): MediaFetch? =
        downloadNotificationBitmap(image, instanceId) { BitmapFactory.decodeStream(it) }

    /** Downloads HA's `data.icon_url` like [downloadNotificationImage], scaled down to icon size. */
    private suspend fun downloadNotificationIcon(icon: String?, instanceId: String?): MediaFetch? =
        downloadNotificationBitmap(icon, instanceId) { input ->
            input.readAtMost(MAX_NOTIFICATION_IMAGE_BYTES)?.let(::decodeNotificationIcon)
        }

    /**
     * Null without a URL. Otherwise the bitmap (null if it failed) and what happened, for the
     * diagnostics. [NOTIFICATION_MEDIA_TIMEOUT] bounds the whole download, token renewal included.
     */
    private suspend fun downloadNotificationBitmap(
        url: String?,
        instanceId: String?,
        decode: (java.io.InputStream) -> android.graphics.Bitmap?
    ): MediaFetch? {
        val path = url?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val started = System.nanoTime()
        val (serverUrl, token) = withTimeoutOrNull(NOTIFICATION_MEDIA_TIMEOUT) { attachmentSource(instanceId) }
            ?: return MediaFetch(null, "timeout (token)")
        val resolved = notificationImageUrl(path, serverUrl) ?: return MediaFetch(null, "no server")
        val connection = runCatching { openAttachment(resolved, serverUrl, token) }.getOrElse {
            return MediaFetch(null, "failed ${PushDiagnostics.describe(it)}")
        }
        val outcome = withAttachmentDeadline(
            NOTIFICATION_MEDIA_TIMEOUT - (System.nanoTime() - started).nanoseconds,
            abort = connection::disconnect
        ) {
            try {
                connection.connect()
                val code = connection.responseCode
                when {
                    code !in 200..299 -> AttachmentOutcome.Failed("http $code")
                    connection.contentLengthLong > MAX_NOTIFICATION_IMAGE_BYTES -> AttachmentOutcome.Failed("too large")
                    else -> connection.inputStream.use(decode)
                        ?.let { AttachmentOutcome.Done(it) }
                        ?: AttachmentOutcome.Failed("undecodable")
                }
            } finally {
                connection.disconnect()
            }
        }
        val ms = (System.nanoTime() - started) / 1_000_000
        return when (outcome) {
            is AttachmentOutcome.Done -> MediaFetch(outcome.value, "ok ${ms}ms")
            is AttachmentOutcome.Failed -> MediaFetch(null, "${outcome.reason} ${ms}ms")
            AttachmentOutcome.TimedOut -> MediaFetch(null, "timeout ${ms}ms")
        }
    }

    /**
     * Downloads HA's `data.video` attachment for the in-app player, resolved and authenticated like
     * [downloadNotificationImage]. A clip that HA is still cutting, or a failed connection, is
     * tried again a few times; one that is too large or takes too long is left out.
     */
    private suspend fun downloadNotificationVideo(video: String, instanceId: String?, historyId: String): java.io.File? {
        val deadline = System.nanoTime() + VIDEO_DOWNLOAD_NANOS
        repeat(VIDEO_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(VIDEO_RETRY_DELAY * attempt)
            // Again on every attempt: the token may have been renewed meanwhile.
            val (serverUrl, token) = attachmentSource(instanceId)
            val resolved = notificationImageUrl(video, serverUrl) ?: return null
            // A stream playlist has no video in it to keep.
            val extension = notificationVideoExtension(resolved) ?: return null
            val file = java.io.File(notificationVideoDir(context).apply { mkdirs() }, "$historyId.$extension")
            when (fetchNotificationVideo(resolved, serverUrl, token, file, deadline)) {
                VideoFetch.SAVED -> return file
                VideoFetch.REFUSED -> return null
                VideoFetch.FAILED -> if (System.nanoTime() > deadline) return null
            }
        }
        return null
    }

    private enum class VideoFetch { SAVED, REFUSED, FAILED }

    private suspend fun fetchNotificationVideo(
        url: String,
        serverUrl: String?,
        token: String?,
        file: java.io.File,
        deadline: Long
    ): VideoFetch = withContext(Dispatchers.IO) {
        val result = runCatching {
            // Nothing is sent until the clip is cut, which takes a while for a long one.
            val connection = openAttachment(url, serverUrl, token).apply { readTimeout = 60_000 }
            try {
                val code = connection.responseCode
                if (code == 401 || code == 403) return@runCatching VideoFetch.REFUSED
                if (code !in 200..299) return@runCatching VideoFetch.FAILED
                // An error page, not a video.
                val type = connection.contentType.orEmpty().lowercase(Locale.ROOT)
                if (type.startsWith("text/") || "json" in type) return@runCatching VideoFetch.REFUSED
                if (connection.contentLengthLong > MAX_NOTIFICATION_VIDEO_BYTES) return@runCatching VideoFetch.REFUSED
                var total = 0L
                connection.inputStream.use { input ->
                    file.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_NOTIFICATION_VIDEO_BYTES || System.nanoTime() > deadline) {
                                return@runCatching VideoFetch.REFUSED
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                }
                if (total > 0) VideoFetch.SAVED else VideoFetch.FAILED
            } finally {
                connection.disconnect()
            }
        }.getOrDefault(VideoFetch.FAILED)
        if (result != VideoFetch.SAVED) {
            val _ = runCatching { file.delete() }
        }
        result
    }

    /**
     * The sending server's URL and a current token for it, not the active home's: with several
     * homes connected the persistent service delivers for all of them, and a relative /media path
     * belongs to the sender. The token is renewed when due, because the connection that delivered
     * the notification may have been open for hours, far longer than an access token lasts.
     */
    private suspend fun attachmentSource(instanceId: String?): Pair<String?, String?> {
        val source = instanceId?.let { prefs.forInstance(it) } ?: prefs
        val serverUrl = source.serverUrl.first()
        val token = source.accessToken.first()
        if (serverUrl.isNullOrBlank() || !shouldRefreshBeforeAuthenticatedWork(
                source.refreshToken.first(), source.accessTokenExpiry.first(), System.currentTimeMillis()
            )
        ) return serverUrl to token
        val renewed = runCatching { HomeAssistantAuthRefreshCoordinator.refresh(serverUrl, source, token) }.getOrNull()
        return serverUrl to ((renewed as? CoordinatedTokenRefreshResult.Success)?.accessToken ?: token)
    }

    private fun openAttachment(url: String, serverUrl: String?, token: String?): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "HKI7 Android")
            if (!token.isNullOrBlank() && sameOrigin(url, serverUrl)) {
                setRequestProperty("Authorization", "Bearer $token")
            }
        }

    /**
     * What tapping the notification body does. `noAction` suppresses the tap entirely, a web URL
     * opens the browser and `entityId:…` that entity's dialog. Everything else (HA's `/lovelace/…`
     * paths) opens HKI on the sending server, since HKI's own dashboards don't share Lovelace's URL
     * space; with no `clickAction` at all, a notification with a video plays it.
     */
    private fun bodyIntent(clickAction: String?, instanceId: String?, historyId: String, playsVideo: Boolean): PendingIntent? {
        val intent = when (val link = notificationLink(clickAction)) {
            NotificationLink.None -> return null
            is NotificationLink.Web -> webIntent(link.url)
            is NotificationLink.Entity -> appIntent(instanceId, "body/$historyId") {
                putExtra(EXTRA_NOTIFICATION_ENTITY_ID, link.entityId)
            }
            NotificationLink.App -> appIntent(instanceId, "body/$historyId") {
                if (playsVideo && clickAction.isNullOrBlank()) putExtra(EXTRA_NOTIFICATION_VIDEO_ID, historyId)
            }
        }
        return PendingIntent.getActivity(
            context, historyId.hashCode(), intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    /**
     * Opens HKI on the sending home. Explicit and single-top, so an app already running gets it in
     * `onNewIntent`: a launcher intent would only bring its task forward and drop the extras.
     * [key] keeps the intents of different notifications and buttons apart, since PendingIntent
     * equality ignores extras.
     */
    private fun appIntent(instanceId: String?, key: String, extras: Intent.() -> Unit = {}): Intent =
        Intent(context, com.jimz011apps.hki7.MainActivity::class.java).apply {
            action = "com.jimz011apps.hki7.action.NOTIFICATION_OPEN/$key"
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            instanceId?.let { putExtra(EXTRA_HA_INSTANCE_ID, it) }
            extras()
        }

    private fun buildAction(
        action: HKINotificationAction,
        index: Int,
        systemId: Int,
        instanceId: String?,
        historyId: String
    ): NotificationCompat.Action {
        val requestCode = 31 * systemId + index
        // A URI action must go straight to an activity: since Android 12 a broadcast receiver may
        // not start one on the notification's behalf (the "notification trampoline" ban). Like the
        // official app it only navigates; HA gets no event for it.
        val uri = action.uri?.takeIf { action.isUri || isWebLink(it) }
        if (uri != null) {
            val intent = when (val link = notificationLink(uri)) {
                is NotificationLink.Web -> webIntent(link.url)
                is NotificationLink.Entity -> appIntent(instanceId, "action/$historyId/$index") {
                    putExtra(EXTRA_NOTIFICATION_ENTITY_ID, link.entityId)
                }
                NotificationLink.App, NotificationLink.None -> appIntent(instanceId, "action/$historyId/$index")
            }
            return NotificationCompat.Action.Builder(
                0, action.title,
                PendingIntent.getActivity(
                    context, requestCode, intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            ).build()
        }

        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            // PendingIntent equality ignores extras, so make the intent itself unique per action.
            this.action = "com.jimz011apps.hki7.action.NOTIFICATION_ACTION/$historyId/${action.action}"
            putExtra(EXTRA_NOTIFICATION_ACTION, action.action)
            putExtra(EXTRA_NOTIFICATION_ACTION_DATA, NotificationActions.encodeActionData(action.actionData))
            putExtra(EXTRA_NOTIFICATION_HISTORY_ID, historyId)
            putExtra(EXTRA_NOTIFICATION_SYSTEM_ID, systemId)
            instanceId?.let { putExtra(EXTRA_HA_INSTANCE_ID, it) }
        }
        // Mutable is required for reply actions: the system writes the typed text into the intent.
        val flags = if (action.isReply) {
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        }
        val builder = NotificationCompat.Action.Builder(
            0, action.title, PendingIntent.getBroadcast(context, requestCode, intent, flags)
        )
        if (action.isReply) {
            builder.addRemoteInput(
                RemoteInput.Builder(NotificationActions.REPLY_RESULT_KEY)
                    .setLabel(action.title)
                    .build()
            ).setAllowGeneratedReplies(true)
        }
        return builder.build()
    }

    /** An `ACTION_VIEW` intent for a web link. */
    private fun webIntent(url: String): Intent =
        Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)


    /** False when an entry with this id is already there: a replay of a committed delivery. */
    private suspend fun appendHistoryIfAbsent(entry: HKINotification): Boolean = notificationHistoryMutex.withLock {
        val cutoff = notificationRetentionCutoff(prefs.notificationRetentionHours.first())
        val stored = prefs.notificationHistory.first()
        if (stored.any { it.id == entry.id }) return@withLock false
        val kept = stored.filter { it.survivesHistoryPurge(cutoff) }.withEntry(entry).take(HISTORY_CAP)
        prefs.saveNotificationHistory(kept)
        pruneNotificationImages(context, kept)
        true
    }

    private fun notificationManager(): NotificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    companion object {
        internal const val HISTORY_CAP = 200
        private const val MAX_NOTIFICATION_IMAGE_BYTES = 10L * 1024 * 1024
        private const val MAX_NOTIFICATION_VIDEO_BYTES = 50L * 1024 * 1024
        /** How long a video may take altogether, retries included. */
        private const val VIDEO_DOWNLOAD_NANOS = 180_000_000_000L
        private const val VIDEO_ATTEMPTS = 3
        private val VIDEO_RETRY_DELAY = 10.seconds
    }
}

/**
 * A frame of [file] for the notification and the history, scaled down to notification size.
 * Half a second in where the clip is long enough, past the black frame cameras often start with.
 */
private suspend fun videoPosterFrame(file: java.io.File): android.graphics.Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val atUs = if (durationMs > 1_000) 500_000L else 0L
            retriever.getScaledFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, MAX_POSTER_SIZE, MAX_POSTER_SIZE)
        } finally {
            retriever.release()
        }
    }.getOrNull()
}

private const val MAX_POSTER_SIZE = 1024

/** Stored videos are far larger than pictures: of the ones not archived, only this many stay. */
internal const val MAX_STORED_NOTIFICATION_VIDEOS = 20

private val NOTIFICATION_VIDEO_EXTENSIONS = setOf("mp4", "m4v", "webm", "mkv", "mov", "3gp", "ts")

/**
 * The file extension to store a notification video under, from its URL; mp4 when the URL doesn't
 * say. Null for an HLS playlist (`.m3u8`, what Frigate sends iOS), which holds no video itself.
 */
internal fun notificationVideoExtension(url: String): String? {
    val name = url.substringBefore('#').substringBefore('?').substringAfterLast('/')
    val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return when {
        extension == "m3u8" -> null
        extension in NOTIFICATION_VIDEO_EXTENSIONS -> extension
        else -> "mp4"
    }
}

/** The stored videos to keep: every archived entry's, and of the rest the newest few. */
internal fun keptNotificationVideos(
    history: List<HKINotification>,
    limit: Int = MAX_STORED_NOTIFICATION_VIDEOS
): Set<String> {
    val withVideo = history.filter { it.videoPath != null }
    val archived = withVideo.filter { it.archived }.mapNotNull { it.videoPath }
    val newest = withVideo.filterNot { it.archived }.sortedByDescending { it.timestamp }.take(limit).mapNotNull { it.videoPath }
    return (archived + newest).toSet()
}

/**
 * The current app icon (the adaptive launcher icon, masked to the device's shape) as a bitmap, for
 * a notification's large icon. Drawn from the launcher resource itself so it can never drift from
 * the icon on the home screen again.
 */
internal fun appIconBitmap(context: Context): android.graphics.Bitmap? = runCatching {
    val size = context.resources.getDimensionPixelSize(android.R.dimen.notification_large_icon_width)
        .takeIf { it > 0 } ?: 192
    ContextCompat.getDrawable(context, R.mipmap.ic_launcher)?.toBitmap(size, size)
}.getOrNull()

private fun notificationImageDir(context: Context): java.io.File =
    java.io.File(context.filesDir, "notification_images")

private fun notificationVideoDir(context: Context): java.io.File =
    java.io.File(context.filesDir, "notification_videos")

private fun notificationIconDir(context: Context): java.io.File =
    java.io.File(context.filesDir, "notification_icons")

/** Longest side of a stored subject icon: the large icon is 64dp at most, the panel's smaller. */
private const val MAX_NOTIFICATION_ICON_SIZE = 256

/**
 * The power-of-two sample size that decodes a [width] × [height] picture no smaller than [max] on
 * its longest side, so a camera-sized photo used as an icon is never decoded whole.
 */
internal fun notificationIconSampleSize(width: Int, height: Int, max: Int = MAX_NOTIFICATION_ICON_SIZE): Int {
    val longest = maxOf(width, height)
    var sample = 1
    while (longest / (sample * 2) >= max) sample *= 2
    return sample
}

private fun decodeNotificationIcon(bytes: ByteArray): android.graphics.Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val decoded = BitmapFactory.decodeByteArray(
        bytes, 0, bytes.size,
        BitmapFactory.Options().apply { inSampleSize = notificationIconSampleSize(bounds.outWidth, bounds.outHeight) }
    ) ?: return null
    val scale = MAX_NOTIFICATION_ICON_SIZE.toFloat() / maxOf(decoded.width, decoded.height)
    if (scale >= 1f) return decoded
    return android.graphics.Bitmap.createScaledBitmap(
        decoded,
        (decoded.width * scale).toInt().coerceAtLeast(1),
        (decoded.height * scale).toInt().coerceAtLeast(1),
        true
    )
}

/** The whole stream, or null once it passes [limit] bytes. */
private fun java.io.InputStream.readAtMost(limit: Long): ByteArray? {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    var total = 0L
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        total += read
        if (total > limit) return null
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}

/** Stores a notification's subject icon for the in-app history, as PNG so a logo keeps its transparency. */
private suspend fun saveNotificationIcon(
    context: Context,
    historyId: String,
    bitmap: android.graphics.Bitmap
): String? = withContext(Dispatchers.IO) {
    runCatching {
        val dir = notificationIconDir(context).apply { mkdirs() }
        val file = java.io.File(dir, "$historyId.png")
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        file.absolutePath
    }.getOrNull()
}

/** Stores a notification's picture for the in-app history, returning its path. */
private suspend fun saveNotificationImage(
    context: Context,
    historyId: String,
    bitmap: android.graphics.Bitmap
): String? = withContext(Dispatchers.IO) {
    runCatching {
        val dir = notificationImageDir(context).apply { mkdirs() }
        val file = java.io.File(dir, "$historyId.jpg")
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }
        file.absolutePath
    }.getOrNull()
}

/**
 * Deletes stored pictures, subject icons and videos whose history entry is gone (purged, deleted or cleared), and
 * videos beyond [MAX_STORED_NOTIFICATION_VIDEOS]. Files younger than a minute are spared: a file is
 * written just before its entry is appended, so a prune racing that append would otherwise take
 * the attachment of a notification that is still arriving.
 */
internal suspend fun pruneNotificationImages(context: Context, history: List<HKINotification>) =
    withContext(Dispatchers.IO) {
        val graceCutoff = System.currentTimeMillis() - 60_000
        fun prune(dir: java.io.File, keep: Set<String>) = dir.listFiles()?.forEach { file ->
            if (file.absolutePath !in keep && file.lastModified() < graceCutoff) {
                val _ = runCatching { file.delete() }
            }
        }
        prune(notificationImageDir(context), history.mapNotNullTo(mutableSetOf()) { it.imagePath })
        prune(notificationIconDir(context), history.mapNotNullTo(mutableSetOf()) { it.iconPath })
        prune(notificationVideoDir(context), keptNotificationVideos(history))
    }

internal fun notificationImageUrl(image: String, serverUrl: String?): String? = when {
    image.startsWith("https://", ignoreCase = true) || image.startsWith("http://", ignoreCase = true) -> image
    serverUrl.isNullOrBlank() -> null
    else -> serverUrl.trimEnd('/') + "/" + image.trimStart('/')
}

private fun sameOrigin(url: String, serverUrl: String?): Boolean {
    return !serverUrl.isNullOrBlank() && runCatching {
        val left = URL(url)
        val right = URL(serverUrl)
        left.protocol.equals(right.protocol, ignoreCase = true) &&
            left.host.equals(right.host, ignoreCase = true) &&
            left.effectivePort() == right.effectivePort()
    }.getOrDefault(false)
}

private fun URL.effectivePort(): Int = if (port >= 0) port else defaultPort

// One writer at a time: the push pipeline, the in-app panel (read, archive, delete, clear) and
// notification-action taps all share the history store. A read/modify/write outside this lock
// could write back a list read before a push was appended, and lose that push.
private val notificationHistoryMutex = Mutex()

/**
 * Changes the stored history under the shared lock. [transform] returns the new list, or null to
 * leave it as it is. Returns what was saved, or null when nothing was.
 */
internal suspend fun editNotificationHistory(
    context: Context,
    prefs: PreferencesManager,
    transform: (List<HKINotification>) -> List<HKINotification>?
): List<HKINotification>? = notificationHistoryMutex.withLock {
    val updated = transform(prefs.notificationHistory.first()) ?: return@withLock null
    prefs.saveNotificationHistory(updated)
    pruneNotificationImages(context, updated)
    updated
}

/** A downloaded attachment, or why there is none. */
internal class MediaFetch(val bitmap: android.graphics.Bitmap?, val outcome: String)

/** The picture and subject icon of a notification, each null when it had none. */
internal data class NotificationMedia(val picture: MediaFetch?, val icon: MediaFetch?) {
    companion object {
        val NONE = NotificationMedia(null, null)
    }
}

/** Reads HA's `data.actions` into the model. Entries without an `action` key are unusable. */
internal fun parseNotificationActions(data: JsonObject?): List<HKINotificationAction> {
    val entries = data?.get("actions") as? JsonArray ?: return emptyList()
    return entries.mapNotNull { element ->
        val entry = element as? JsonObject ?: return@mapNotNull null
        val action = entry["action"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: return@mapNotNull null
        HKINotificationAction(
            action = action,
            title = entry["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: action,
            uri = entry["uri"]?.jsonPrimitive?.contentOrNull,
            actionData = entry["action_data"] as? JsonObject,
            behavior = entry["behavior"]?.jsonPrimitive?.contentOrNull
        )
    }.take(NotificationActions.MAX_ACTIONS)
}

/**
 * `data.when` as epoch milliseconds, or null. Seconds, like the official app; a value too large to
 * be seconds is taken as milliseconds, which is what Node-RED and JavaScript produce.
 */
internal fun notificationSentAt(data: JsonObject?): Long? {
    val value = (data?.get("when") as? JsonPrimitive)?.contentOrNull?.trim()?.toDoubleOrNull() ?: return null
    if (!value.isFinite() || value <= 0) return null
    return if (value >= 100_000_000_000.0) value.toLong() else (value * 1000).toLong()
}

/** Whether [history] has a notification from the same home with the same [tag] sent after [sentAt]. */
internal fun isSupersededByNewer(
    history: List<HKINotification>,
    instanceId: String?,
    tag: String?,
    sentAt: Long?
): Boolean = tag != null && sentAt != null && history.any {
    it.tag == tag && it.instanceId == instanceId && (it.sentAt ?: Long.MIN_VALUE) > sentAt
}

/** Adds [entry] at the top, or below newer ones when the sender dated it ([HKINotification.sentAt]). */
internal fun List<HKINotification>.withEntry(entry: HKINotification): List<HKINotification> {
    val index = if (entry.sentAt == null) 0 else takeWhile { it.timestamp > entry.timestamp }.size
    return take(index) + entry + drop(index)
}

/** Marks the panel entry announcing an available app update. At most one is ever stored. */
const val UPDATE_NOTIFICATION_TAG = "hki7_update"

/**
 * The Android notification id for a pushed message. The same tag replaces the previous
 * notification, like the official app; an untagged one is keyed by its history entry, so the
 * in-app panel can find and clear it after a button there was used.
 */
internal fun systemNotificationId(instanceId: String?, tag: String?, historyId: String): Int =
    tag?.let { "${instanceId.orEmpty()}:$it".hashCode() } ?: historyId.hashCode()

/**
 * The oldest timestamp a non-archived notification may have under the user's retention setting
 * (Settings › Notifications › Keep notifications for). 0 hours means keep them, so nothing is
 * old enough to go; the history cap still applies.
 */
internal fun notificationRetentionCutoff(hours: Int, now: Long = System.currentTimeMillis()): Long =
    if (hours <= 0) Long.MIN_VALUE else now - hours * 60L * 60 * 1000

/**
 * Whether an entry survives the history purge.
 *
 * Ordinary notices report something that already happened, so they age out after the retention
 * the user chose. An
 * update notice reports something still outstanding, and stays until the update is no longer
 * available — otherwise the one durable record of a pending update would quietly expire.
 */
internal fun HKINotification.survivesHistoryPurge(cutoff: Long): Boolean =
    archived || timestamp >= cutoff || tag == UPDATE_NOTIFICATION_TAG

/**
 * Stores the panel entry for an available update, keeping at most one.
 *
 * The panel is normally fed by the push channel alone, so this notice — raised locally — existed
 * only as a system notification and was gone for good once that was swiped away. This is the copy
 * that survives.
 *
 * If the same version is already listed it is **left exactly as the reader left it**: same
 * position, same read and archived state. The check runs daily and the update may sit there for
 * weeks, so re-adding it unread at the top each time would turn one piece of news into a daily
 * nag, and make "archive" impossible to make stick. [resurface] overrides that for a check the
 * reader asked for by hand, which is a request to see it again.
 *
 * Notices for any other version are dropped: only the newest release is worth showing.
 */
suspend fun recordUpdateNotification(
    context: Context,
    entry: HKINotification,
    resurface: Boolean = false
) = notificationHistoryMutex.withLock {
    val prefs = PreferencesManager(context.applicationContext)
    val cutoff = notificationRetentionCutoff(prefs.notificationRetentionHours.first())
    val current = prefs.notificationHistory.first().filter { it.survivesHistoryPurge(cutoff) }
    val alreadyListed = current.any { it.id == entry.id }
    val others = current.filter { it.tag != UPDATE_NOTIFICATION_TAG }
    val updated = when {
        alreadyListed && !resurface ->
            current.filter { it.tag != UPDATE_NOTIFICATION_TAG || it.id == entry.id }
        else -> listOf(entry) + others
    }
    prefs.saveNotificationHistory(updated.take(PushNotificationHandler.HISTORY_CAP))
}

/**
 * Removes the update notice once there is nothing left to update to — the reader installed it, or
 * the release was pulled. Without this the notice would outlive the update it announces, since it
 * is deliberately exempt from the ordinary purge.
 */
suspend fun clearUpdateNotifications(context: Context) = notificationHistoryMutex.withLock {
    val prefs = PreferencesManager(context.applicationContext)
    val current = prefs.notificationHistory.first()
    if (current.none { it.tag == UPDATE_NOTIFICATION_TAG }) return@withLock
    prefs.saveNotificationHistory(current.filter { it.tag != UPDATE_NOTIFICATION_TAG })
}

/** Records that an action was used so the in-app panel stops offering it. */
internal suspend fun markNotificationActionFired(
    context: Context,
    historyId: String,
    action: String
) = notificationHistoryMutex.withLock {
    val prefs = PreferencesManager(context.applicationContext)
    val history = prefs.notificationHistory.first()
    if (history.none { it.id == historyId }) return@withLock
    prefs.saveNotificationHistory(
        history.map { if (it.id == historyId) it.copy(firedAction = action) else it }
    )
}

/**
 * Opt-in persistent connection for push notifications while the app is closed — the official HA
 * app's "persistent connection" mode. Holds one websocket subscribed to the mobile_app push
 * channel and posts notifications via [PushNotificationHandler]. Runs ONLY while the user has the
 * background-notifications toggle on; the default path (app open) needs no service at all.
 */
class PushForegroundService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null
    private lateinit var prefs: PreferencesManager
    private lateinit var network: NetworkMonitor

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = PreferencesManager(applicationContext)
        network = NetworkMonitor(applicationContext)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            // remoteMessaging, like the official app's websocket. It was dataSync up to 1.4.1, which
            // Android 15+ ends after six hours a day in the background and won't start at boot:
            // from then on nobody was subscribed until the app was opened.
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, buildNotification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING else 0
            )
            if (!isRunning) PushDiagnostics.record("service.started", detail = lastExit())
            isRunning = true
        } catch (e: Exception) {
            PushDiagnostics.record("service.refused", detail = PushDiagnostics.describe(e))
            // Android can refuse a start from the background
            // (ForegroundServiceStartNotAllowedException). Rather than crash, bow out quietly and leave [isRunning] false: the in-app subscription checks
            // that flag and takes the channel over, so a refused start no longer means nobody is
            // subscribed at all.
            isRunning = false
            stopSelf()
            return START_NOT_STICKY
        }
        if (loopJob?.isActive != true) {
            loopJob = scope.launch {
                // Tear down immediately if the user turns the toggle off while we're running.
                launch {
                    prefs.shouldUsePushService.collect { enabled -> if (!enabled) stopSelf() }
                }
                runPushSupervisor()
            }
        }
        return START_STICKY
    }

    /** Why the app's previous process ended, for the log: it tells a system kill from a force stop. */
    private fun lastExit(): String = runCatching {
        val exit = getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(packageName, 0, 1).firstOrNull()
        if (exit == null) "" else "previous exit: reason=${exit.reason} at ${java.time.Instant.ofEpochMilli(exit.timestamp)}"
    }.getOrDefault("")

    /**
     * One push loop per home that wants notifications. Restarted only when that set of homes
     * changes: `homeAssistantInstances` re-emits on every DataStore write, including the history
     * write of each notification, and restarting on that closed the socket between the first
     * notification of a burst and the confirmation of the second, which Home Assistant then
     * dropped (1.4.1 and earlier).
     */
    private suspend fun runPushSupervisor() {
        prefs.homeAssistantInstances
            .map { instances -> instances.filter { it.notificationsEnabled && it.isAuthenticated }.map { it.id } }
            .distinctUntilChanged()
            .collectLatest { instanceIds ->
                PushDiagnostics.record("service.homes", detail = "count=${instanceIds.size}")
                supervisorScope {
                    instanceIds.forEach { instanceId -> launch { runInstancePushLoop(instanceId) } }
                }
            }
    }

    private suspend fun runInstancePushLoop(instanceId: String) {
        val scopedPrefs = prefs.forInstance(instanceId)
        var authenticationMustRefresh = false
        var refreshRetryDelay = 30.seconds
        while (currentCoroutineContext().isActive) {
            val profile = prefs.homeAssistantInstances.first().firstOrNull { it.id == instanceId }
                ?: return
            if (!profile.notificationsEnabled || !profile.isAuthenticated) return
            val webhookId = scopedPrefs.mobileAppWebhookId.first()
            val url = resolveHomeAssistantUrl(
                scopedPrefs.serverUrl.first(), scopedPrefs.internalUrl.first(),
                scopedPrefs.homeSsids.first(), currentWifiSsid(applicationContext)
            )
            var token = scopedPrefs.accessToken.first()
            val refreshToken = scopedPrefs.refreshToken.first()
            val tokenExpiry = scopedPrefs.accessTokenExpiry.first()
            if (webhookId.isNullOrBlank() || url.isNullOrBlank() || token.isNullOrBlank()) {
                delay(30.seconds)
                continue
            }

            if (isKnownExpiredWithoutRefreshToken(
                    token, refreshToken, tokenExpiry, System.currentTimeMillis()
                )
            ) {
                scopedPrefs.clearAuth()
                return
            }

            if (authenticationMustRefresh || shouldRefreshBeforeAuthenticatedWork(
                    refreshToken, tokenExpiry, System.currentTimeMillis()
                )
            ) {
                val refreshUrl = scopedPrefs.serverUrl.first()?.takeIf { it.isNotBlank() } ?: url
                when (val result = HomeAssistantAuthRefreshCoordinator.refresh(
                    refreshUrl, scopedPrefs, token
                )) {
                    is CoordinatedTokenRefreshResult.Success -> {
                        token = result.accessToken
                        authenticationMustRefresh = false
                        refreshRetryDelay = 30.seconds
                    }
                    is CoordinatedTokenRefreshResult.LoginRequired -> return
                    is CoordinatedTokenRefreshResult.AccessForbidden -> {
                        delay(FORBIDDEN_RETRY)
                        continue
                    }
                    is CoordinatedTokenRefreshResult.RetryableFailure -> {
                        // Do not reconnect with the access token Home Assistant just rejected.
                        delay(refreshRetryDelay)
                        refreshRetryDelay = (refreshRetryDelay * 2).coerceAtMost(5.minutes)
                        continue
                    }
                }
            }

            val client = HomeAssistantClient(url, token)
            val pipeline = PushPipeline.get(applicationContext)
            val generation = network.networkGeneration.value
            try {
                PushDiagnostics.record("service.subscribing", instanceId)
                coroutineScope {
                    // A socket stays bound to the network it was opened on. Without this it took
                    // missed pings (up to a minute) to notice the phone had left the Wi-Fi.
                    val watcher = launch {
                        val _ = network.networkGeneration.first { it != generation }
                        PushDiagnostics.record("service.networkChanged", instanceId)
                        client.closeSession()
                    }
                    try {
                        client.runPushChannel(
                            webhookId,
                            onEvent = { event ->
                                // The name as it is now: the loop isn't restarted for a rename.
                                val name = prefs.homeAssistantInstances.first().firstOrNull { it.id == instanceId }?.name
                                pipeline.intake(PushDelivery.from(event, instanceId, name ?: profile.name))
                            },
                            log = { stage, eventId, detail -> PushDiagnostics.record(stage, instanceId, eventId, detail) }
                        )
                    } finally {
                        watcher.cancel()
                    }
                }
            } catch (e: CancellationException) {
                PushDiagnostics.record("service.cancelled", instanceId, detail = "subscription cancelled")
                throw e
            } catch (e: Exception) {
                PushDiagnostics.record("service.disconnected", instanceId, detail = PushDiagnostics.describe(e))
                if (isHomeAssistantForbidden(e)) {
                    // An IP ban or a proxy rule. Giving up for good would leave this home without
                    // notifications while the app believes the service has the channel.
                    delay(FORBIDDEN_RETRY)
                } else if (e.message == "AUTH_EXPIRED") {
                    // The next iteration refreshes first and never reuses this rejected token.
                    authenticationMustRefresh = true
                }
            } finally {
                client.closeSession()
            }
            if (!authenticationMustRefresh) {
                // Backoff before reconnecting, cut short when the phone gets another network.
                delay(1.seconds)
                val _ = withTimeoutOrNull(9.seconds) { network.networkGeneration.first { it != generation } }
            }
        }
    }

    override fun onDestroy() {
        isRunning = false
        PushDiagnostics.record("service.stopped")
        network.close()
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.background_push_channel_name),
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = getString(R.string.background_push_channel_description)
            }
        )
    }

    private fun buildNotification(): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val contentIntent = launchIntent?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        // The escape hatch belongs on the notification itself. Settings has the same shortcut, but
        // someone bothered by this is looking at the shade, not hunting through Settings — and it
        // switches itself on for multi-home setups, so they may never have opted into it at all.
        // Straight to an activity: a broadcast receiver may not start one on a notification's
        // behalf since Android 12.
        val hideIntent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_ID)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val hidePendingIntent = PendingIntent.getActivity(
            this, 1, hideIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        // Android insists foreground services show a notification (and bumps MIN-importance
        // channels to LOW for them), so this is as quiet as it can legally be: silent, hidden on
        // the lock screen, no timestamp, and its appearance deferred. The user can hide it fully
        // by disabling this one channel (see the settings shortcut) — the service keeps running.
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.background_push_notification_title))
            .setContentText(getString(R.string.background_push_notification_text))
            .setSmallIcon(R.drawable.ic_stat_hki)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .setContentIntent(contentIntent)
            .addAction(0, getString(R.string.background_push_hide_action), hidePendingIntent)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "hki7_push_connection"
        private const val NOTIFICATION_ID = 4712
        private val FORBIDDEN_RETRY = 15.minutes

        /**
         * Whether the service currently holds the push subscription.
         *
         * The in-app subscription stands aside for this service, and used to do so purely because
         * the *settings* said the service should run. When Android refused to start it — a boot on
         * 15+, a killed service, a blocked start — nothing was subscribed at all, and Home
         * Assistant answered every notify with "not connected to local push notifications" even
         * with the app open on screen. Intent is not the same as reality, so this reports reality.
         */
        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            val _ = runCatching {
                ContextCompat.startForegroundService(context, Intent(context, PushForegroundService::class.java))
            }
        }

        fun stop(context: Context) {
            val _ = runCatching { context.stopService(Intent(context, PushForegroundService::class.java)) }
        }
    }
}
