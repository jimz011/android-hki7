package com.jimz011apps.hki7.ui.screens

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.ConnectedService
import com.jimz011apps.hki7.data.HKIHomelabWidget
import com.jimz011apps.hki7.data.MeTubeClient
import com.jimz011apps.hki7.data.MeTubeItem
import com.jimz011apps.hki7.data.MeTubePreset
import com.jimz011apps.hki7.data.MeTubeQueue
import com.jimz011apps.hki7.data.MeTubeStatus
import com.jimz011apps.hki7.data.ServiceConfig
import com.jimz011apps.hki7.data.firstLinkIn
import com.jimz011apps.hki7.data.formatServiceBytes
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

const val METUBE_DISPLAY_QUEUE = "queue"
const val METUBE_DISPLAY_RECENT = "recent"
const val METUBE_OPT_PRESET = "preset"

@Composable
internal fun meTubePresetLabel(preset: MeTubePreset): String = stringResource(
    when (preset) {
        MeTubePreset.VIDEO_BEST -> R.string.metube_preset_video_best
        MeTubePreset.VIDEO_1080 -> R.string.metube_preset_1080
        MeTubePreset.VIDEO_720 -> R.string.metube_preset_720
        MeTubePreset.AUDIO_MP3 -> R.string.metube_preset_mp3
        MeTubePreset.AUDIO_M4A -> R.string.metube_preset_m4a
    }
)

private fun meTubePreset(key: String?) = MeTubePreset.entries.firstOrNull { it.name == key } ?: MeTubePreset.VIDEO_BEST

@Composable
private fun meTubeStatusText(item: MeTubeItem): String = when (item.status) {
    MeTubeStatus.DOWNLOADING -> listOfNotNull(
        item.percent?.let { "%.0f%%".format(it) },
        item.speed?.let { formatServiceBytes(it)?.plus("/s") },
        item.eta?.let { if (it >= 60) "${it / 60}m ${it % 60}s" else "${it}s" }
    ).joinToString(" · ").ifBlank { stringResource(R.string.metube_status_preparing) }
    MeTubeStatus.PENDING -> stringResource(R.string.metube_status_pending)
    MeTubeStatus.PREPARING -> stringResource(R.string.metube_status_preparing)
    MeTubeStatus.FINISHED -> listOfNotNull(stringResource(R.string.metube_status_finished), formatServiceBytes(item.size)).joinToString(" · ")
    MeTubeStatus.ERROR -> item.error ?: stringResource(R.string.metube_status_error)
    MeTubeStatus.OTHER -> ""
}

private fun meTubeStatusColor(status: MeTubeStatus, primary: Color) = when (status) {
    MeTubeStatus.FINISHED -> ServiceGreen
    MeTubeStatus.ERROR -> ServiceRed
    MeTubeStatus.PENDING -> ServiceAmber
    else -> primary
}

@Composable
internal fun MeTubeHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val config = rememberServiceConfig(ConnectedService.METUBE)
    val title = stringResource(R.string.homelab_metube_title)
    if (config?.isConfigured(ConnectedService.METUBE) != true) {
        ServiceSetupCard(widget, ConnectedService.METUBE, title, isEditMode)
        return
    }
    val appColors = LocalHKIAppColors.current
    val client = remember(config) { MeTubeClient(config) }
    val data = rememberServiceData(key = config, every = 5.seconds, initial = null as MeTubeQueue?, cacheKey = "metube") { client.queue() }
    val queue = data.value
    val active = queue?.active.orEmpty()
    val showRecent = widget.displayMode == METUBE_DISPLAY_RECENT
    var dialog by remember(widget.id) { mutableStateOf<String?>(null) }
    val primary = MaterialTheme.colorScheme.primary

    HomelabCardFrame(
        widget = widget, icon = "mdi:youtube", title = title,
        failure = data.error.takeIf { queue == null }, settingsRoute = connectedServiceSettingsRoute(ConnectedService.METUBE),
        status = when {
            queue == null && data.error != null -> data.error
            active.isNotEmpty() -> pluralStringResource(R.plurals.metube_downloading, active.size, active.size)
            else -> stringResource(R.string.metube_nothing_queued)
        },
        statusColor = if (active.isNotEmpty()) primary else appColors.onMuted,
        onClick = if (isEditMode) null else ({ dialog = if (active.isNotEmpty()) "queue" else "add" }),
        hero = { square ->
            val first = active.firstOrNull()
            if (first?.percent != null) {
                HomelabRing((first.percent / 100).toFloat(), primary, "%.0f%%".format(first.percent), pluralStringResource(R.plurals.metube_downloading, active.size, active.size), if (square) 110.dp else 84.dp)
            } else {
                HomelabHeroValue(active.size.toString(), stringResource(R.string.metube_downloading_caption), "mdi:download-circle", square = square)
            }
        },
        compactStats = if (queue == null) emptyList() else listOf(
            HomelabCompactStat("${queue.queue.size}", stringResource(R.string.metube_tab_queue), "mdi:download-circle", primary),
            HomelabCompactStat("${queue.pending.size}", stringResource(R.string.metube_status_pending), "mdi:timer-sand"),
            HomelabCompactStat("${queue.done.count { it.status != com.jimz011apps.hki7.data.MeTubeStatus.ERROR }}", stringResource(R.string.metube_tab_done), "mdi:check-circle", ServiceGreen),
            HomelabCompactStat("${queue.done.count { it.status == com.jimz011apps.hki7.data.MeTubeStatus.ERROR }}", stringResource(R.string.metube_status_error), "mdi:alert-circle")
        )
    ) {
        val rows = when {
            showRecent -> queue?.done.orEmpty()
            active.isNotEmpty() -> active
            else -> queue?.done.orEmpty()
        }
        if (rows.isEmpty()) {
            HomelabEmptyState("mdi:youtube", if (queue == null && data.loading) stringResource(R.string.homelab_loading) else stringResource(R.string.metube_nothing_queued), Modifier.weight(1f))
        } else {
            HomelabFitColumn(Modifier.fillMaxWidth().weight(1f)) {
                rows.take(6).forEach { MeTubeRow(it, compact = true) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Surface(
            color = appColors.subtleSurface, shape = itemCornerShape(),
            modifier = Modifier.fillMaxWidth().clip(itemCornerShape()).then(if (isEditMode) Modifier else Modifier.clickable { dialog = "add" })
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MdiIcon("mdi:link-variant", tint = appColors.onMuted, size = 18.dp)
                Text(stringResource(R.string.metube_add_link), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    dialog?.let { tab ->
        MeTubeDialog(widget, client, config, meTubePreset(widget.options[METUBE_OPT_PRESET]), tab, data.refresh) { dialog = null }
    }
}

@Composable
private fun MeTubeRow(item: MeTubeItem, compact: Boolean, actions: (@Composable () -> Unit)? = null) {
    val appColors = LocalHKIAppColors.current
    val primary = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MdiIcon(if (item.isAudio) "mdi:music-note" else "mdi:video", tint = meTubeStatusColor(item.status, primary), size = 16.dp)
            Column(Modifier.weight(1f)) {
                Text(item.title, color = appColors.onSurface, style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(meTubeStatusText(item), color = if (item.status == MeTubeStatus.ERROR) ServiceRed else appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            actions?.invoke()
        }
        if (item.status == MeTubeStatus.DOWNLOADING) HomelabProgressBar(item.percent?.let { (it / 100).toFloat() }, primary, height = 4.dp)
    }
}

@Composable
private fun MeTubeDialog(
    widget: HKIHomelabWidget,
    client: MeTubeClient,
    config: ServiceConfig,
    defaultPreset: MeTubePreset,
    initialTab: String,
    refresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(initialTab) }
    val data = rememberServiceData(key = config to "dialog", every = 2.seconds, initial = null as MeTubeQueue?) { client.queue() }
    fun act(block: suspend () -> Unit) {
        scope.launch {
            runCatching { block() }.onFailure { android.widget.Toast.makeText(context, it.message ?: "", android.widget.Toast.LENGTH_SHORT).show() }
            data.refresh(); refresh()
        }
    }
    HomelabDialog(
        settingsRoute = connectedServiceSettingsRoute(ConnectedService.METUBE),
        title = widget.title ?: stringResource(R.string.homelab_metube_title),
        icon = "mdi:youtube",
        tabs = listOf(
            "add" to stringResource(R.string.metube_tab_add),
            "queue" to stringResource(R.string.metube_tab_queue),
            "done" to stringResource(R.string.metube_tab_done),
        ),
        selected = tab, onSelect = { tab = it }, onDismiss = onDismiss
    ) {
        val q = data.value
        when (tab) {
            "add" -> MeTubeAddForm(client, defaultPreset) { data.refresh(); refresh(); tab = "queue" }
            "queue" -> {
                val items = q?.active.orEmpty()
                if (items.isEmpty()) HomelabEmptyState("mdi:download-circle", data.error ?: stringResource(R.string.metube_nothing_queued))
                items.forEach { item ->
                    HomelabRow {
                        MeTubeRow(item, compact = false) {
                            if (item.list == "pending") TextButton(onClick = { act { client.start(listOf(item.id)) } }) { Text(stringResource(R.string.metube_start)) }
                            IconButton(onClick = { act { client.delete(listOf(item.id), fromDone = false) } }) { MdiIcon("mdi:cancel", size = 20.dp) }
                        }
                    }
                }
            }
            else -> {
                val items = q?.done.orEmpty()
                if (items.isEmpty()) HomelabEmptyState("mdi:check-circle", data.error ?: stringResource(R.string.metube_nothing_done))
                else ClearHistoryButton(stringResource(R.string.metube_clear_done_body)) {
                    act { client.delete(items.map { it.id }, fromDone = true) }
                }
                items.forEach { item ->
                    HomelabRow {
                        MeTubeRow(item, compact = false) {
                            IconButton(onClick = { act { client.delete(listOf(item.id), fromDone = true) } }) { MdiIcon("mdi:delete-outline", size = 20.dp) }
                        }
                    }
                }
            }
        }
    }
}

/** Link field (prefilled from the clipboard when it holds one) and the download presets. */
@Composable
internal fun MeTubeAddForm(client: MeTubeClient, defaultPreset: MeTubePreset, initialLink: String? = null, onAdded: () -> Unit) {
    val context = LocalContext.current
    val appColors = LocalHKIAppColors.current
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf(initialLink.orEmpty()) }
    var preset by remember { mutableStateOf(defaultPreset) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (link.isEmpty()) {
            val clip = runCatching {
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
            }.getOrNull()
            firstLinkIn(clip)?.let { link = it }
        }
    }
    val added = stringResource(R.string.metube_added)
    OutlinedTextField(
        value = link, onValueChange = { link = it; error = null },
        label = { Text(stringResource(R.string.metube_link_hint)) },
        singleLine = true, modifier = Modifier.fillMaxWidth(), shape = itemCornerShape(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        MeTubePreset.entries.forEach { p ->
            FilterChip(selected = preset == p, onClick = { preset = p }, label = { Text(meTubePresetLabel(p)) })
        }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    Button(
        onClick = {
            val url = firstLinkIn(link) ?: link.trim()
            sending = true; error = null
            scope.launch {
                val result = runCatching { client.add(url, preset) }
                sending = false
                result.fold(
                    { refused ->
                        if (refused != null) error = refused
                        else { android.widget.Toast.makeText(context, added, android.widget.Toast.LENGTH_SHORT).show(); link = ""; onAdded() }
                    },
                    { error = it.message ?: it.javaClass.simpleName }
                )
            }
        },
        enabled = link.isNotBlank() && !sending,
        modifier = Modifier.fillMaxWidth()
    ) {
        if (sending) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
        Text(stringResource(R.string.metube_send), fontWeight = FontWeight.SemiBold)
    }
    Text(stringResource(R.string.metube_share_hint), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun MeTubeWidgetOptions(display: String?, options: Map<String, String>, onDisplay: (String?) -> Unit, onOptions: (Map<String, String>) -> Unit) {
    ServiceDisplayChoice(
        stringResource(R.string.metube_display_subtitle),
        listOf(METUBE_DISPLAY_QUEUE to stringResource(R.string.metube_display_queue), METUBE_DISPLAY_RECENT to stringResource(R.string.metube_display_recent)),
        display ?: METUBE_DISPLAY_QUEUE
    ) { onDisplay(it.takeUnless { k -> k == METUBE_DISPLAY_QUEUE }) }
    ServiceChoice(
        stringResource(R.string.metube_default_preset),
        MeTubePreset.entries.map { it.name to meTubePresetLabel(it) },
        meTubePreset(options[METUBE_OPT_PRESET]).name
    ) { onOptions(options + (METUBE_OPT_PRESET to it)) }
}
