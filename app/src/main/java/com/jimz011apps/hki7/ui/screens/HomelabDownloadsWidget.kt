package com.jimz011apps.hki7.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.DownloadClient
import com.jimz011apps.hki7.data.DownloadClientReading
import com.jimz011apps.hki7.data.DownloadItem
import com.jimz011apps.hki7.data.HKIHomelabWidget
import com.jimz011apps.hki7.data.HomelabPlatform
import com.jimz011apps.hki7.data.discoverDownloadClients
import com.jimz011apps.hki7.data.formatBytes
import com.jimz011apps.hki7.data.formatEta
import com.jimz011apps.hki7.data.formatRate
import com.jimz011apps.hki7.data.homelabPlatformIcon
import com.jimz011apps.hki7.data.homelabPlatformName
import com.jimz011apps.hki7.data.parseArrQueue
import com.jimz011apps.hki7.data.parseTorrentItems
import com.jimz011apps.hki7.data.read
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.components.LocalOpenTopLevelRoute
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Duration.Companion.seconds

private val DownloadGreen = Color(0xFF34C759)
private val PausedAmber = Color(0xFFFF9F0A)
private val UploadBlue = Color(0xFF0A84FF)

@Composable
private fun rememberDownloadClients(widget: HKIHomelabWidget, viewModel: MainViewModel): List<DownloadClientReading> {
    val registry = rememberHomelabRegistry(widget, viewModel)
    val devices by viewModel.deviceRegistry.collectAsState()
    val clients = remember(registry, devices) { discoverDownloadClients(registry, devices) }
    val ids = remember(clients) { clients.flatMap { it.entityIds } }
    // The download integrations poll their servers every 30 s (SABnzbd, NZBGet) or so, which makes
    // a speed look frozen. While a card is on screen, ask HA to poll now and then; the coordinator
    // refreshes every entity of that server at once, so one sensor per client is enough.
    val pollIds = remember(clients) { clients.mapNotNull { it.downloadSpeedEntityId } }
    androidx.compose.runtime.LaunchedEffect(pollIds) {
        if (pollIds.isEmpty()) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(10_000)
            viewModel.requestEntityUpdate(pollIds)
        }
    }
    val flow = remember(viewModel, ids) { viewModel.entitiesFor(ids) }
    val entities by flow.collectAsState()
    return remember(entities, clients) {
        val byId = entities.associateBy { it.entity_id }
        clients.map { it.read(byId::get) }
    }
}

@Composable
private fun DownloadClientReading.statusLabel(): String = when {
    !isAvailable -> stringResource(R.string.homelab_status_offline)
    isPaused -> stringResource(R.string.homelab_status_paused)
    isActive -> stringResource(R.string.homelab_status_downloading)
    (uploadBps ?: 0.0) > 1_000 -> stringResource(R.string.homelab_status_seeding)
    else -> status?.replace('_', ' ')?.replaceFirstChar { it.titlecase() } ?: stringResource(R.string.homelab_status_idle)
}

private fun DownloadClientReading.statusColor(muted: Color): Color = when {
    !isAvailable -> muted
    hasWarnings -> Color(0xFFFF453A)
    isPaused -> PausedAmber
    isActive -> DownloadGreen
    (uploadBps ?: 0.0) > 1_000 -> UploadBlue
    else -> muted
}

@Composable
internal fun DownloadsHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val appColors = LocalHKIAppColors.current
    val readings = rememberDownloadClients(widget, viewModel)
    var showDialog by remember(widget.id) { mutableStateOf(false) }
    val actions = rememberHomelabActions(viewModel)

    val totalDown = readings.sumOf { it.downloadBps ?: 0.0 }
    val totalUp = readings.sumOf { it.uploadBps ?: 0.0 }
    val anyActive = readings.any { it.isActive }
    val allPaused = readings.isNotEmpty() && readings.all { it.isPaused }
    val status = when {
        readings.isEmpty() -> stringResource(R.string.homelab_not_found)
        anyActive -> stringResource(R.string.homelab_status_downloading)
        allPaused -> stringResource(R.string.homelab_status_paused)
        else -> stringResource(R.string.homelab_status_idle)
    }
    val statusColor = when {
        anyActive -> DownloadGreen
        allPaused -> PausedAmber
        else -> appColors.onMuted
    }

    HomelabCardFrame(
        widget = widget,
        icon = "mdi:download-network",
        title = stringResource(R.string.homelab_downloads_title),
        status = status,
        statusColor = statusColor,
        onClick = if (isEditMode) null else ({ showDialog = true }),
        hero = { square ->
            if (readings.isEmpty()) MdiIcon("mdi:download-off", tint = appColors.onMuted, size = 40.dp)
            else HomelabHeroValue(formatRate(totalDown), stringResource(R.string.homelab_download_speed), "mdi:arrow-down-bold", DownloadGreen, square)
        }
    ) {
        if (readings.isEmpty()) {
            HomelabEmptyState("mdi:download-off", stringResource(R.string.homelab_downloads_none), Modifier.weight(1f))
            return@HomelabCardFrame
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HomelabStat(formatRate(totalDown), stringResource(R.string.homelab_download_speed), "mdi:arrow-down-bold", DownloadGreen, big = true)
            if (readings.any { it.client.isTorrent }) {
                HomelabStat(formatRate(totalUp), stringResource(R.string.homelab_upload_speed), "mdi:arrow-up-bold", UploadBlue, big = true)
            } else {
                val left = readings.mapNotNull { it.remainingBytes }.takeIf { it.isNotEmpty() }?.sum()
                HomelabStat(formatBytes(left), stringResource(R.string.homelab_remaining), "mdi:tray-full", appColors.onMuted, big = true)
            }
        }
        Spacer(Modifier.height(6.dp))
        HomelabFitColumn(Modifier.fillMaxWidth().weight(1f)) {
            readings.take(if (widget.isSquare) 4 else 2).forEach { reading ->
                DownloadClientMiniRow(reading, actions, compact = true)
            }
        }
    }

    if (showDialog) DownloadsDialog(widget, viewModel, readings, actions) { showDialog = false }
}

/** One client in a single line: brand, name, what it is doing, and its pause/resume control. */
@Composable
private fun DownloadClientMiniRow(reading: DownloadClientReading, actions: HomelabActions, compact: Boolean) {
    val appColors = LocalHKIAppColors.current
    val client = reading.client
    val color = reading.statusColor(appColors.onMuted)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MdiIcon(homelabPlatformIcon(client.platform), tint = appColors.onSurface, size = 16.dp)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    client.name, color = appColors.onSurface, style = MaterialTheme.typography.labelLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(6.dp))
                Box(Modifier.size(6.dp).background(color, CircleShape))
                Spacer(Modifier.width(4.dp))
                Text(reading.statusLabel(), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            val detail = buildList {
                reading.downloadBps?.takeIf { it > 0 }?.let { add("↓ " + formatRate(it)) }
                reading.uploadBps?.takeIf { it > 0 }?.let { add("↑ " + formatRate(it)) }
                reading.remainingBytes?.takeIf { it > 0 }?.let { add(stringResource(R.string.homelab_left_value, formatBytes(it))) }
                formatEta(reading.etaSeconds)?.let { add(it) }
                reading.torrentCounts["active"]?.let { add("$it ⇅") }
            }.joinToString("  ")
            if (!compact || detail.isNotEmpty()) {
                Text(detail.ifEmpty { " " }, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        PauseResumeButton(reading, actions)
    }
}

/** The control a client offers for its whole queue: SABnzbd's buttons, or a run switch. */
@Composable
private fun PauseResumeButton(reading: DownloadClientReading, actions: HomelabActions) {
    val client = reading.client
    val canResume = client.resumeButtonId != null || client.runSwitchId != null || client.platform == HomelabPlatform.NZBGET
    val canPause = client.pauseButtonId != null || client.runSwitchId != null || client.platform == HomelabPlatform.NZBGET
    if (!canResume && !canPause) return
    val paused = reading.isPaused
    FilledTonalIconButton(
        onClick = { toggleClient(client, paused, actions) },
        enabled = reading.isAvailable && (if (paused) canResume else canPause),
        modifier = Modifier.size(32.dp)
    ) {
        MdiIcon(if (paused) "mdi:play" else "mdi:pause", size = 18.dp)
    }
}

private fun toggleClient(client: DownloadClient, paused: Boolean, actions: HomelabActions) {
    when {
        paused && client.resumeButtonId != null -> actions.press(client.resumeButtonId)
        !paused && client.pauseButtonId != null -> actions.press(client.pauseButtonId)
        client.runSwitchId != null -> actions.setSwitch(client.runSwitchId, paused)
        client.platform == HomelabPlatform.NZBGET ->
            // Older NZBGet setups have no switch, only the integration's services.
            actions.call("nzbget", if (paused) "resume" else "pause", buildJsonObject { })
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Dialog
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun DownloadsDialog(
    widget: HKIHomelabWidget,
    viewModel: MainViewModel,
    readings: List<DownloadClientReading>,
    actions: HomelabActions,
    onDismiss: () -> Unit
) {
    val appColors = LocalHKIAppColors.current
    var tab by remember { mutableStateOf("clients") }
    val fullRegistry by viewModel.entityRegistry.collectAsState()
    val openRoute = LocalOpenTopLevelRoute.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val hydraConfigured by remember(context) { com.jimz011apps.hki7.data.NzbHydraStore.configuredFlow(context) }.collectAsState(initial = false)

    // Everything that can list individual items: torrents per client, and what Sonarr and Radarr
    // have handed to the download clients (the only per-item view SABnzbd and NZBGet give HA).
    val queueSources = remember(readings, fullRegistry) {
        val torrentClients = readings.map { it.client }.filter { it.isTorrent }
        val arrEntries = fullRegistry
            .filter { it.platform == HomelabPlatform.SONARR || it.platform == HomelabPlatform.RADARR }
            .mapNotNull { e -> e.config_entry_id?.let { e.platform!! to it } }
            .distinct()
        torrentClients to arrEntries
    }
    val queue = rememberServiceData(queueSources to (tab == "queue"), every = if (tab == "queue") 10.seconds else null, initial = emptyList<DownloadItem>()) {
        if (tab != "queue") return@rememberServiceData emptyList()
        val (torrentClients, arrEntries) = queueSources
        val items = mutableListOf<DownloadItem>()
        torrentClients.forEach { client ->
            runCatching {
                val response = if (client.platform == HomelabPlatform.QBITTORRENT) {
                    viewModel.callServiceForResponse("qbittorrent", "get_torrents", buildJsonObject {
                        client.deviceId?.let { put("device_id", it) }
                        put("torrent_filter", "all")
                    })
                } else {
                    viewModel.callServiceForResponse("transmission", "get_torrents", buildJsonObject {
                        client.configEntryId?.let { put("entry_id", it) }
                        put("torrent_filter", "all")
                    })
                }
                items += parseTorrentItems(response, client.name)
            }
        }
        arrEntries.forEach { (platform, entryId) ->
            runCatching {
                val response = viewModel.callServiceForResponse(platform, "get_queue", buildJsonObject { put("entry_id", entryId) })
                items += parseArrQueue(response, homelabPlatformName(platform))
            }
        }
        items
    }

    HomelabDialog(
        title = widget.title ?: stringResource(R.string.homelab_downloads_title),
        icon = "mdi:download-network",
        tabs = listOf(
            "clients" to stringResource(R.string.homelab_tab_clients),
            "queue" to stringResource(R.string.homelab_tab_queue)
        ),
        selected = tab,
        onSelect = { tab = it },
        onDismiss = onDismiss
    ) {
        if (hydraConfigured && openRoute != null) {
            OutlinedButton(onClick = { onDismiss(); openRoute(com.jimz011apps.hki7.ui.Screen.NzbHydra.route) }, modifier = Modifier.fillMaxWidth()) {
                MdiIcon("mdi:magnify", size = 18.dp)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.nzbhydra_search_open))
            }
        }
        when (tab) {
            "clients" -> {
                if (readings.isEmpty()) HomelabEmptyState("mdi:download-off", stringResource(R.string.homelab_downloads_none))
                readings.forEach { DownloadClientPanel(it, actions) }
            }
            else -> {
                when {
                    queue.loading && queue.value.isEmpty() -> HomelabEmptyState("mdi:timer-sand", stringResource(R.string.homelab_loading))
                    queue.value.isEmpty() -> HomelabEmptyState("mdi:playlist-check", stringResource(R.string.homelab_queue_empty))
                    else -> queue.value.groupBy { it.source }.forEach { (source, items) ->
                        HomelabSectionLabel(source, items.size.toString())
                        items.forEach { DownloadItemRow(it) }
                    }
                }
                if (queue.error != null) {
                    Text(queue.error, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun DownloadClientPanel(reading: DownloadClientReading, actions: HomelabActions) {
    val appColors = LocalHKIAppColors.current
    val client = reading.client
    HomelabRow {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HomelabIconBadge(homelabPlatformIcon(client.platform), reading.statusColor(MaterialTheme.colorScheme.primary), 34.dp)
            Column(Modifier.weight(1f)) {
                Text(client.name, color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    homelabPlatformName(client.platform) + " · " + reading.statusLabel(),
                    color = appColors.onMuted, style = MaterialTheme.typography.labelSmall
                )
            }
            PauseResumeButton(reading, actions)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HomelabStat(formatRate(reading.downloadBps), stringResource(R.string.homelab_download_speed), "mdi:arrow-down", DownloadGreen)
            if (client.isTorrent) {
                HomelabStat(formatRate(reading.uploadBps), stringResource(R.string.homelab_upload_speed), "mdi:arrow-up", UploadBlue)
            } else {
                HomelabStat(formatBytes(reading.remainingBytes), stringResource(R.string.homelab_remaining), "mdi:tray-full")
            }
            HomelabStat(
                formatEta(reading.etaSeconds) ?: reading.itemCount?.toString() ?: reading.torrentCounts["all"]?.toString() ?: reading.torrentCounts["total"]?.toString() ?: "—",
                when {
                    reading.etaSeconds != null -> stringResource(R.string.homelab_eta)
                    reading.itemCount != null -> stringResource(R.string.homelab_items)
                    else -> stringResource(R.string.homelab_torrents)
                },
                "mdi:clock-outline"
            )
        }
        // Queue progress where the client reports both sizes (SABnzbd).
        val queueBytes = reading.queueBytes
        val left = reading.remainingBytes
        if (queueBytes != null && left != null && queueBytes > 0) {
            HomelabProgressBar(((queueBytes - left) / queueBytes).toFloat(), DownloadGreen)
        }
        if (reading.torrentCounts.isNotEmpty()) {
            Text(
                reading.torrentCounts.filterKeys { it != "all" && it != "total" }.map { (k, v) -> "$v ${torrentCountLabel(k)}" }.joinToString("  ·  "),
                color = appColors.onMuted, style = MaterialTheme.typography.labelSmall
            )
        }
        val footer = buildList {
            reading.diskFreeBytes?.let { add(stringResource(R.string.homelab_disk_free, formatBytes(it))) }
            reading.totalBytes?.let { add(stringResource(R.string.homelab_total_downloaded, formatBytes(it))) }
        }.joinToString("  ·  ")
        if (footer.isNotEmpty()) Text(footer, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
        if (reading.hasWarnings) {
            Text(stringResource(R.string.homelab_sab_warnings), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
        }
        if (client.altSpeedSwitchId != null) {
            HomelabSwitchRow(
                title = stringResource(R.string.homelab_alt_speed),
                subtitle = stringResource(R.string.homelab_alt_speed_hint),
                icon = "mdi:speedometer-slow",
                checked = reading.altSpeedOn == true,
                enabled = reading.isAvailable
            ) { actions.setSwitch(client.altSpeedSwitchId, it) }
        }
        if (client.speedLimitNumberId != null) {
            Text(stringResource(R.string.homelab_speed_limit), color = appColors.onSurface, style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(25.0, 50.0, 75.0, 100.0).forEach { value ->
                    FilterChip(
                        selected = reading.speedLimitPercent?.let { kotlin.math.abs(it - value) < 1 } == true,
                        onClick = { actions.setNumber(client.speedLimitNumberId, value) },
                        label = { Text(stringResource(R.string.homelab_percent_value, value.toInt())) }
                    )
                }
            }
        }
    }
}

@Composable
private fun torrentCountLabel(key: String): String = stringResource(
    when (key) {
        "active" -> R.string.homelab_torrents_active
        "paused" -> R.string.homelab_torrents_paused
        "seeding" -> R.string.homelab_torrents_seeding
        "completed" -> R.string.homelab_torrents_completed
        "started" -> R.string.homelab_torrents_started
        "errored" -> R.string.homelab_torrents_errored
        else -> R.string.homelab_torrents_inactive
    }
)

@Composable
private fun DownloadItemRow(item: DownloadItem) {
    val appColors = LocalHKIAppColors.current
    val done = (item.percent ?: 0.0) >= 99.95
    val paused = item.status?.contains("paus", ignoreCase = true) == true || item.status?.contains("stop", ignoreCase = true) == true
    val color = when {
        done -> UploadBlue
        paused -> PausedAmber
        else -> DownloadGreen
    }
    HomelabRow {
        Text(item.name, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        HomelabProgressBar(item.percent?.let { (it / 100).toFloat() }, color)
        val detail = buildList {
            item.percent?.let { add(String.format(java.util.Locale.getDefault(), "%.1f%%", it)) }
            item.status?.let { add(it.replace('_', ' ').replaceFirstChar { c -> c.titlecase() }) }
            formatEta(item.etaSeconds)?.let { add(it) }
            item.leftBytes?.takeIf { it > 0 }?.let { add(stringResource(R.string.homelab_left_value, formatBytes(it))) }
                ?: item.sizeBytes?.let { add(formatBytes(it)) }
            item.ratio?.let { add(stringResource(R.string.homelab_ratio_value, String.format(java.util.Locale.getDefault(), "%.2f", it))) }
            item.extra?.let { add(it) }
        }.joinToString("  ·  ")
        Text(detail, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
