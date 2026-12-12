package com.jimz011apps.hki7.ui.components

import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.AppLockSession
import com.jimz011apps.hki7.data.AppLockStore
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.NotificationTarget
import com.jimz011apps.hki7.data.NotificationTargets
import com.jimz011apps.hki7.data.NotificationVideoDownloads
import com.jimz011apps.hki7.data.PreferencesManager
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Shows what a tapped notification asked for ([NotificationTargets]): an entity's dialog for
 * `entityId:…`, or the video that came with it. Hosted once at the app root, next to the custom
 * popups, because the taps come from the shade, the brief banner and the panel alike.
 */
@Composable
fun NotificationTargetHost(viewModel: MainViewModel) {
    val context = LocalContext.current
    val target by NotificationTargets.pending.collectAsState()
    // The app lock is a dialog as well, and a dialog opened after it would sit on top of it. So the
    // target waits until the app is unlocked; an unread lock setting counts as locked.
    val lock by remember(context) { AppLockStore.configFlow(context) }.collectAsState(initial = null)
    val unlocked by AppLockSession.appUnlocked.collectAsState()
    if (lock?.appLock != false && !unlocked) return
    when (val current = target) {
        is NotificationTarget.Entity -> NotificationEntityTarget(current, viewModel)
        is NotificationTarget.Video -> NotificationVideoTarget(current, viewModel)
        null -> {}
    }
}

@Composable
private fun NotificationEntityTarget(target: NotificationTarget.Entity, viewModel: MainViewModel) {
    val context = LocalContext.current
    val prefs = remember(context) { PreferencesManager(context.applicationContext) }
    val entitiesFlow = remember(viewModel, target.entityId) { viewModel.entitiesFor(listOf(target.entityId)) }
    val entities by entitiesFlow.collectAsState()
    var ready by remember(target) { mutableStateOf(false) }
    // The last state seen, so a reconnect doesn't blink the dialog away.
    var shown by remember(target) { mutableStateOf<HAEntity?>(null) }

    LaunchedEffect(target) {
        // The entity belongs to the home that sent the notification. A tap in the shade has switched
        // to it already; one in the panel, which lists every home's notifications, may not have.
        val home = target.instanceId
        if (home != null && prefs.activeHomeAssistantInstance.first()?.id != home) {
            val _ = prefs.switchHomeAssistantInstance(home)
        }
        // Its state arrives once that home is connected. An entity that never turns up (renamed,
        // removed) must not pop up minutes later, so this gives up after a while.
        val appeared = withTimeoutOrNull(ENTITY_WAIT) {
            if (home != null) prefs.activeHomeAssistantInstance.first { it?.id == home }
            entitiesFlow.first { list -> list.any { it.entity_id == target.entityId } }
        }
        if (appeared == null) NotificationTargets.done(target) else ready = true
    }

    val entity = entities.firstOrNull { it.entity_id == target.entityId }
    LaunchedEffect(entity) { if (entity != null) shown = entity }
    if (!ready) return
    val current = entity ?: shown ?: return
    EntityMoreInfoDialog(entity = current, viewModel = viewModel, onDismiss = { NotificationTargets.done(target) })
}

@Composable
private fun NotificationVideoTarget(target: NotificationTarget.Video, viewModel: MainViewModel) {
    val notifications by viewModel.notifications.collectAsState()
    val downloading by NotificationVideoDownloads.pending.collectAsState()
    val entry = notifications.firstOrNull { it.id == target.historyId }
    val file = remember(entry?.videoPath) { entry?.videoPath?.let(::File)?.takeIf { it.exists() } }
    val fetching = target.historyId in downloading
    LaunchedEffect(target) {
        // Just after a cold start the history may still be loading.
        val found = withTimeoutOrNull(HISTORY_WAIT) {
            viewModel.notifications.first { list -> list.any { it.id == target.historyId } }
        }
        if (found == null) NotificationTargets.done(target)
    }
    // Neither stored nor on its way: it could not be fetched, or has been pruned. The history
    // update lands a moment after the download ends, so that gets a moment to arrive.
    val gone = entry != null && file == null && !fetching
    LaunchedEffect(gone) {
        if (gone) {
            delay(2.seconds)
            NotificationTargets.done(target)
        }
    }
    if (entry == null || (file == null && !fetching)) return
    LaunchedEffect(entry.id) { if (!entry.read) viewModel.setNotificationRead(entry.id, true) }
    NotificationVideoDialog(file, entry.title ?: entry.message, onDismiss = { NotificationTargets.done(target) })
}

/**
 * Plays a notification's stored video, or waits for it while [file] is still null. Own controls
 * rather than MediaController, whose popup places itself wrongly in dialogs (see the Protect clip
 * player): tap the picture or the button to pause and resume, drag the timeline to seek.
 */
@Composable
private fun NotificationVideoDialog(file: File?, title: String?, onDismiss: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    var video by remember { mutableStateOf<VideoView?>(null) }
    var failed by remember(file) { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableIntStateOf(0) }
    var duration by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    var aspect by remember(file) { mutableFloatStateOf(16f / 9f) }

    LaunchedEffect(video) {
        val v = video ?: return@LaunchedEffect
        while (true) {
            val _ = runCatching {
                if (dragging == null) position = v.currentPosition
                if (v.duration > 0) duration = v.duration
                playing = v.isPlaying
            }
            delay(250.milliseconds)
        }
    }
    fun toggle() {
        val v = video ?: return
        if (v.isPlaying) v.pause() else v.start()
        playing = v.isPlaying
    }

    val heading = title?.takeIf { it.isNotBlank() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = heading?.let { text -> @Composable { Text(text, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Portrait clips are kept to a height that leaves room for the controls.
                Box(
                    Modifier
                        .heightIn(max = 420.dp)
                        .aspectRatio(aspect)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    if (failed) {
                        Text(
                            stringResource(R.string.protect_clip_failed),
                            color = Color.White,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(16.dp)
                        )
                    } else if (file == null) {
                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp))
                    } else {
                        AndroidView(
                            factory = { ctx ->
                                VideoView(ctx).apply {
                                    setOnErrorListener { _, _, _ -> failed = true; true }
                                    setOnPreparedListener { mp ->
                                        duration = mp.duration
                                        if (mp.videoWidth > 0 && mp.videoHeight > 0) {
                                            aspect = (mp.videoWidth.toFloat() / mp.videoHeight).coerceIn(0.4f, 2.5f)
                                        }
                                        start()
                                        playing = true
                                    }
                                    setOnCompletionListener { playing = false }
                                    setVideoURI(Uri.fromFile(file))
                                    video = this
                                }
                            },
                            onRelease = { it.stopPlayback(); video = null },
                            modifier = Modifier.fillMaxSize().clickable { toggle() }
                        )
                    }
                }
                if (!failed && file != null) {
                    HKIStandardSlider(
                        value = dragging ?: if (duration > 0) position.toFloat() / duration else 0f,
                        onValueChange = { dragging = it },
                        onValueChangeFinished = {
                            dragging?.let { f ->
                                val targetMs = (f * duration).toInt()
                                video?.seekTo(targetMs)
                                position = targetMs
                            }
                            dragging = null
                        },
                        enabled = duration > 0,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val at = dragging?.let { (it * duration).toInt() } ?: position
                        Text(formatVideoTime(at), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.weight(1f))
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp).clip(CircleShape).clickable { toggle() }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                MdiIcon(
                                    if (playing) "mdi:pause" else "mdi:play",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    size = 28.dp,
                                    contentDescription = stringResource(if (playing) R.string.universal_pause else R.string.uif_play)
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Text(formatVideoTime(duration), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_close_bbfa773)) }
        }
    )
}

/** "1:05" from milliseconds. */
internal fun formatVideoTime(ms: Int): String {
    val seconds = (ms.coerceAtLeast(0) / 1000)
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

private val ENTITY_WAIT = 20.seconds
private val HISTORY_WAIT = 5.seconds
