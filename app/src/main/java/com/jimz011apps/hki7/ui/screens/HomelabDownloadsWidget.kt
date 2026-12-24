package com.jimz011apps.hki7.ui.screens

import com.jimz011apps.hki7.ui.components.LocalWidgetRowHeight
import com.jimz011apps.hki7.ui.components.HKISecretTextField
import kotlin.time.Duration.Companion.milliseconds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import kotlinx.coroutines.launch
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

/** The clients' readings, plus SABnzbd's own queue when the app can reach SABnzbd directly. */
private class DownloadsLive(
    val readings: List<DownloadClientReading>,
    val hasSabnzbd: Boolean,
    val sabConfigured: Boolean,
    val sabQueue: com.jimz011apps.hki7.data.SabnzbdQueue?,
    val sabError: String?,
    val sabConfig: com.jimz011apps.hki7.data.SabnzbdDirectConfig = com.jimz011apps.hki7.data.SabnzbdDirectConfig(),
    /** Reload SABnzbd's queue now, after a control changed it. */
    val refreshSab: () -> Unit = {},
)

@Composable
private fun rememberDownloadClients(widget: HKIHomelabWidget, viewModel: MainViewModel): DownloadsLive {
    val registry = rememberHomelabRegistry(widget, viewModel)
    val devices by viewModel.deviceRegistry.collectAsState()
    val clients = remember(registry, devices) { discoverDownloadClients(registry, devices) }
    // HA's SABnzbd integration has totals only, refreshed every 30 s. With an address and API key
    // (its own, or the ones NZBHydra sends to) the queue comes straight from SABnzbd instead.
    val context = androidx.compose.ui.platform.LocalContext.current
    val sabConfig by remember(context) { com.jimz011apps.hki7.data.SabnzbdDirectStore.effectiveFlow(context) }
        .collectAsState(initial = com.jimz011apps.hki7.data.SabnzbdDirectConfig())
    val sabClient = clients.firstOrNull { it.platform == HomelabPlatform.SABNZBD }
    val directOn = sabClient != null && sabConfig.isConfigured && !viewModel.isDemoMode()
    val direct = rememberServiceData(
        sabConfig to directOn, every = if (directOn) 5.seconds else null,
        initial = null as com.jimz011apps.hki7.data.SabnzbdQueue?, cacheKey = "sabnzbd_direct"
    ) {
        if (!directOn) null
        else com.jimz011apps.hki7.data.SabnzbdDirectClient(sabConfig).queue(sabClient.name)
    }
    val ids = remember(clients) { clients.flatMap { it.entityIds } }
    // The download integrations poll their servers every 30 s (SABnzbd, NZBGet) or so, which makes
    // a speed look frozen. While a card is on screen, ask HA to poll now and then; the coordinator
    // refreshes every entity of that server at once, so one sensor per client is enough.
    val pollIds = remember(clients) { clients.mapNotNull { it.downloadSpeedEntityId } }
    androidx.compose.runtime.LaunchedEffect(pollIds) {
        if (pollIds.isEmpty()) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(10_000.milliseconds)
            viewModel.requestEntityUpdate(pollIds)
        }
    }
    val flow = remember(viewModel, ids) { viewModel.entitiesFor(ids) }
    val entities by flow.collectAsState()
    val sab = direct.value.takeIf { directOn }
    val readings = remember(entities, clients, sab) {
        val byId = entities.associateBy { it.entity_id }
        clients.map { client ->
            val reading = client.read(byId::get)
            if (client === sabClient && sab != null) reading.copy(
                status = sab.status ?: reading.status,
                downloadBps = sab.speedBps ?: reading.downloadBps,
                queueBytes = sab.sizeBytes ?: reading.queueBytes,
                remainingBytes = sab.leftBytes ?: reading.remainingBytes,
                itemCount = sab.count ?: reading.itemCount,
                isPaused = sab.paused,
                isAvailable = true
            ) else reading
        }
    }
    return DownloadsLive(readings, sabClient != null, sabConfig.isConfigured, sab, direct.error.takeIf { directOn }, sabConfig, direct.refresh)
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
    val live = rememberDownloadClients(widget, viewModel)
    val readings = live.readings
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
        },
        compactStats = if (readings.isEmpty()) emptyList() else listOf(
            HomelabCompactStat(formatRate(totalDown), stringResource(R.string.homelab_download_speed), "mdi:arrow-down-bold", DownloadGreen),
            HomelabCompactStat(formatRate(totalUp), stringResource(R.string.homelab_upload_speed), "mdi:arrow-up-bold", UploadBlue),
            HomelabCompactStat(
                formatBytes(readings.mapNotNull { it.remainingBytes }.takeIf { it.isNotEmpty() }?.sum()),
                stringResource(R.string.homelab_remaining), "mdi:tray-full"
            ),
            HomelabCompactStat(
                readings.mapNotNull { it.itemCount }.takeIf { it.isNotEmpty() }?.sum()?.toString() ?: "—",
                stringResource(R.string.homelab_items), "mdi:format-list-bulleted"
            )
        )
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
        if (LocalWidgetRowHeight.current == null) Spacer(Modifier.height(6.dp))
        HomelabFitColumn(Modifier.fillMaxWidth().weight(1f)) {
            readings.take(if (widget.isSquare) 4 else 2).forEach { reading ->
                DownloadClientMiniRow(reading, actions, compact = true)
            }
        }
    }

    if (showDialog) DownloadsDialog(widget, viewModel, live, actions) { showDialog = false }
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

private fun canResumeClient(client: DownloadClient) = client.resumeButtonId != null || client.runSwitchId != null || client.platform == HomelabPlatform.NZBGET
private fun canPauseClient(client: DownloadClient) = client.pauseButtonId != null || client.runSwitchId != null || client.platform == HomelabPlatform.NZBGET

/** [paused] is the state it is in now: true resumes it, false pauses it. */
private fun setClient(client: DownloadClient, paused: Boolean, actions: HomelabActions) = toggleClient(client, paused, actions)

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
    live: DownloadsLive,
    actions: HomelabActions,
    onDismiss: () -> Unit
) {
    val readings = live.readings
    val appColors = LocalHKIAppColors.current
    var tab by remember { mutableStateOf("clients") }
    var connectSab by remember { mutableStateOf(false) }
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
    val queueControl = rememberQueueControl()
    val listing = tab == "queue" || tab == "history"
    val queue = rememberServiceData(queueSources to listing, every = if (tab == "queue") 10.seconds else null, initial = emptyList()) {
        if (!listing) return@rememberServiceData emptyList()
        val (torrentClients, arrEntries) = queueSources
        val items = mutableListOf<DownloadItem>()
        torrentClients.forEach { client ->
            val _ = runCatching {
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
                items += parseTorrentItems(response, client.name, client.platform, client.configEntryId)
            }
        }
        arrEntries.forEach { (platform, entryId) ->
            val _ = runCatching {
                val response = viewModel.callServiceForResponse(platform, "get_queue", buildJsonObject { put("entry_id", entryId) })
                items += parseArrQueue(response, homelabPlatformName(platform))
            }
        }
        items
    }

    // SABnzbd's finished and failed NZBs, straight from its history (needs the direct connection).
    val sabSource = readings.firstOrNull { it.client.platform == HomelabPlatform.SABNZBD }?.client?.name ?: "SABnzbd"
    val demo = viewModel.isDemoMode()
    val sabHistory = rememberServiceData(live.sabConfig to (tab == "history" && (live.sabConfigured || demo)), every = null, initial = emptyList()) {
        if (tab != "history") return@rememberServiceData emptyList()
        if (demo) return@rememberServiceData demoSabHistory(sabSource)
        if (!live.sabConfigured) return@rememberServiceData emptyList()
        com.jimz011apps.hki7.data.SabnzbdDirectClient(live.sabConfig).history(sabSource)
    }
    // Torrents that have finished downloading move from the queue to the history.
    val finishedTorrents = queue.value.filter { it.isFinishedTorrent }

    HomelabDialog(
        title = widget.title ?: stringResource(R.string.homelab_downloads_title),
        icon = "mdi:download-network",
        tabs = listOf(
            "clients" to stringResource(R.string.homelab_tab_clients),
            "queue" to stringResource(R.string.homelab_tab_queue),
            "history" to stringResource(R.string.homelab_tab_history)
        ),
        selected = tab,
        onSelect = { tab = it },
        onDismiss = onDismiss
    ) {
        if (hydraConfigured && openRoute != null) {
            OutlinedButton(onClick = { onDismiss(); val _ = openRoute(com.jimz011apps.hki7.ui.Screen.NzbHydra.route) }, modifier = Modifier.fillMaxWidth()) {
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
            "history" -> {
                if (live.hasSabnzbd && !live.sabConfigured && !viewModel.isDemoMode()) {
                    Text(stringResource(R.string.homelab_history_sab_hint), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                }
                if (sabHistory.value.isNotEmpty() && live.sabConfigured) {
                    ClearHistoryButton(stringResource(if (finishedTorrents.isEmpty()) R.string.homelab_history_clear_sab else R.string.homelab_history_clear_sab_torrents)) {
                        queueControl.run(live, sabHistory.refresh) { sab(live).clearHistory() }
                    }
                }
                val items = (sabHistory.value + finishedTorrents).sortedByDescending { it.addedAt?.toInstant()?.toEpochMilli() ?: 0L }
                when {
                    (queue.loading || sabHistory.loading) && items.isEmpty() -> HomelabEmptyState("mdi:timer-sand", stringResource(R.string.homelab_loading))
                    items.isEmpty() -> HomelabEmptyState("mdi:history", stringResource(R.string.homelab_history_empty))
                    else -> items.forEach { DownloadItemRow(it) }
                }
                (sabHistory.error ?: queue.error)?.let { Text(it, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall) }
            }
            else -> {
                if (live.hasSabnzbd && !live.sabConfigured && !viewModel.isDemoMode()) {
                    HomelabRow {
                        Text(stringResource(R.string.homelab_sab_direct_title), color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.homelab_sab_direct_body), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                        OutlinedButton(onClick = { connectSab = true }, modifier = Modifier.fillMaxWidth()) {
                            MdiIcon("mdi:lan-connect", size = 16.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.homelab_sab_direct_connect))
                        }
                    }
                }
                live.sabError?.let { Text(it, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall) }
                // SABnzbd's own queue first; Sonarr/Radarr items it already holds would repeat it.
                val sabItems = live.sabQueue?.items.orEmpty()
                val sabNames = sabItems.map { it.name.lowercase() }.toSet()
                val allItems = sabItems + queue.value.filterNot { it.isFinishedTorrent || (live.sabQueue != null && it.name.lowercase() in sabNames) }
                when {
                    queue.loading && allItems.isEmpty() -> HomelabEmptyState("mdi:timer-sand", stringResource(R.string.homelab_loading))
                    allItems.isEmpty() -> HomelabEmptyState("mdi:playlist-check", stringResource(R.string.homelab_queue_empty))
                    else -> allItems.groupBy { it.source }.forEach { (source, items) ->
                        HomelabSectionLabel(source, items.size.toString())
                        // The provider's own pause and resume, for its whole queue.
                        val reading = readings.firstOrNull { it.client.name == source }
                        val sabDirect = items.any { it.platform == HomelabPlatform.SABNZBD } && live.sabConfig.isConfigured
                        if (reading != null || sabDirect) {
                            QueueGroupControls(
                                canPause = sabDirect || reading?.let { canPauseClient(it.client) } == true,
                                canResume = sabDirect || reading?.let { canResumeClient(it.client) } == true,
                                enabled = sabDirect || reading?.isAvailable == true,
                                onPause = { queueControl.run(live) { if (sabDirect) sab(live).setPaused(true) else setClient(reading!!.client, paused = false, actions) } },
                                onResume = { queueControl.run(live) { if (sabDirect) sab(live).setPaused(false) else setClient(reading!!.client, paused = true, actions) } },
                            )
                        }
                        items.forEach { item -> DownloadItemRow(item, if (item.isControllable) queueControl.forItem(item, live, actions, queue.refresh) else null) }
                    }
                }
                if (queue.error != null) {
                    Text(queue.error, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
    if (connectSab) SabnzbdConnectDialog { connectSab = false }
}

/** Empties a history list in one go, after asking; [body] says what that does and does not remove. */
@Composable
internal fun ClearHistoryButton(body: String, onClear: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) {
        MdiIcon("mdi:delete-sweep-outline", size = 18.dp)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.homelab_history_clear))
    }
    if (confirm) com.jimz011apps.hki7.ui.components.ModernAlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.homelab_history_clear)) },
        text = { Text(body) },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = { confirm = false; onClear() }) {
                Text(stringResource(R.string.homelab_history_clear), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { confirm = false }) { Text(stringResource(android.R.string.cancel)) } }
    )
}

/** SABnzbd's address and API key, for its own queue. Saved on this phone only. */
@Composable
private fun SabnzbdConnectDialog(onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val appColors = LocalHKIAppColors.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    val config = com.jimz011apps.hki7.data.SabnzbdDirectConfig(com.jimz011apps.hki7.data.normalizeServiceUrl(url), key.trim())
    val okText = stringResource(R.string.nzbhydra_settings_test_ok, "SABnzbd")
    com.jimz011apps.hki7.ui.components.ModernAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.homelab_sab_direct_connect)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.homelab_sab_direct_body), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
                androidx.compose.material3.OutlinedTextField(
                    value = url, onValueChange = { url = it; result = null },
                    label = { Text(stringResource(R.string.nzbhydra_settings_url)) },
                    placeholder = { Text("http://192.168.1.10:8080") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                HKISecretTextField(
                    value = key, onValueChange = { key = it; result = null },
                    label = { Text(stringResource(R.string.nzbhydra_settings_api_key)) },
                    supportingText = { Text(stringResource(R.string.homelab_sab_direct_key_hint)) },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    enabled = config.isConfigured && !testing,
                    onClick = {
                        testing = true
                        scope.launch {
                            result = runCatching { com.jimz011apps.hki7.data.SabnzbdDirectClient(config).queue("SABnzbd") }
                                .fold({ okText }, { it.message ?: it.javaClass.simpleName })
                            testing = false
                        }
                    }
                ) { Text(stringResource(R.string.nzbhydra_settings_test)) }
                result?.let { Text(it, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = config.isConfigured, onClick = {
                scope.launch { com.jimz011apps.hki7.data.SabnzbdDirectStore.save(context, config); onDismiss() }
            }) { Text(stringResource(R.string.nzbhydra_settings_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_cancel_77dfd21)) } }
    )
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

/** Runs queue controls off the main thread and reports failures, like [HomelabActions]. */
private class QueueControl(
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val context: android.content.Context,
    private val failed: String,
) {
    fun run(live: DownloadsLive, after: () -> Unit = {}, block: suspend () -> Unit) {
        scope.launch {
            runCatching { block() }
                .onSuccess { kotlinx.coroutines.delay(400.milliseconds); live.refreshSab(); after() }
                .onFailure { android.widget.Toast.makeText(context, failed.format(it.message ?: ""), android.widget.Toast.LENGTH_SHORT).show() }
        }
    }

    fun forItem(item: DownloadItem, live: DownloadsLive, actions: HomelabActions, refresh: () -> Unit) = ItemControls(
        paused = item.isPaused,
        onPause = { run(live, refresh) { itemCommand(item, live, actions, "pause") } },
        onResume = { run(live, refresh) { itemCommand(item, live, actions, "resume") } },
        onStop = { run(live, refresh) { itemCommand(item, live, actions, "remove") } },
    )

    private suspend fun itemCommand(item: DownloadItem, live: DownloadsLive, actions: HomelabActions, command: String) {
        val id = item.itemId ?: return
        when (item.platform) {
            HomelabPlatform.SABNZBD -> when (command) {
                "pause" -> sab(live).pauseItem(id)
                "resume" -> sab(live).resumeItem(id)
                else -> sab(live).deleteItem(id)
            }
            HomelabPlatform.TRANSMISSION -> {
                val service = when (command) { "pause" -> "stop_torrent"; "resume" -> "start_torrent"; else -> "remove_torrent" }
                actions.call("transmission", service, buildJsonObject {
                    put("entry_id", item.configEntryId)
                    put("id", id.toIntOrNull()?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonPrimitive(id))
                })
            }
        }
    }
}

private fun sab(live: DownloadsLive) = com.jimz011apps.hki7.data.SabnzbdDirectClient(live.sabConfig)

@Composable
private fun rememberQueueControl(): QueueControl {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val failed = stringResource(R.string.homelab_action_failed)
    return remember(scope) { QueueControl(scope, context, failed) }
}

/** Demo mode's finished NZBs, so the history tab has something to show without a SABnzbd. */
private fun demoSabHistory(source: String): List<DownloadItem> {
    val now = java.time.OffsetDateTime.now()
    return listOf(
        "Dune.Part.Two.2024.2160p" to 0L,
        "Severance.S02E04.1080p" to 2L,
        "Ubuntu.Server.24.04.iso" to 26L,
    ).map { (name, hoursAgo) ->
        DownloadItem(
            name = name, percent = 100.0, status = "Completed", etaSeconds = null,
            sizeBytes = 4.2e9, leftBytes = null, ratio = null, source = source,
            extra = "tv", addedAt = now.minusHours(hoursAgo),
        )
    }
}

private class ItemControls(val paused: Boolean, val onPause: () -> Unit, val onResume: () -> Unit, val onStop: () -> Unit)

@Composable
private fun QueueGroupControls(canPause: Boolean, canResume: Boolean, enabled: Boolean, onPause: () -> Unit, onResume: () -> Unit) {
    if (!canPause && !canResume) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (canPause) OutlinedButton(onClick = onPause, enabled = enabled, modifier = Modifier.weight(1f)) {
            MdiIcon("mdi:pause", size = 16.dp)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.homelab_pause_all), maxLines = 1)
        }
        if (canResume) OutlinedButton(onClick = onResume, enabled = enabled, modifier = Modifier.weight(1f)) {
            MdiIcon("mdi:play", size = 16.dp)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.homelab_resume_all), maxLines = 1)
        }
    }
}

@Composable
private fun DownloadItemRow(item: DownloadItem, controls: ItemControls? = null) {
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
            item.percent?.let { add(String.format(LocalConfiguration.current.locales[0], "%.1f%%", it)) }
            item.status?.let { add(it.replace('_', ' ').replaceFirstChar { c -> c.titlecase() }) }
            formatEta(item.etaSeconds)?.let { add(it) }
            item.leftBytes?.takeIf { it > 0 }?.let { add(stringResource(R.string.homelab_left_value, formatBytes(it))) }
                ?: item.sizeBytes?.let { add(formatBytes(it)) }
            item.ratio?.let { add(stringResource(R.string.homelab_ratio_value, String.format(LocalConfiguration.current.locales[0], "%.2f", it))) }
            item.extra?.let { add(it) }
        }.joinToString("  ·  ")
        Text(detail, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (controls != null) {
            var confirmStop by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                FilledTonalIconButton(onClick = if (controls.paused) controls.onResume else controls.onPause, modifier = Modifier.size(36.dp)) {
                    MdiIcon(if (controls.paused) "mdi:play" else "mdi:pause", size = 18.dp)
                }
                FilledTonalIconButton(onClick = { confirmStop = true }, modifier = Modifier.size(36.dp)) {
                    MdiIcon("mdi:delete-outline", size = 18.dp)
                }
            }
            if (confirmStop) {
                com.jimz011apps.hki7.ui.components.ModernAlertDialog(
                    onDismissRequest = { confirmStop = false },
                    title = { Text(stringResource(R.string.homelab_delete_item_title)) },
                    text = { Text(stringResource(R.string.homelab_delete_item_body, item.name)) },
                    confirmButton = { androidx.compose.material3.Button(onClick = { confirmStop = false; controls.onStop() }) { Text(stringResource(R.string.homelab_delete_item_confirm)) } },
                    dismissButton = { TextButton(onClick = { confirmStop = false }) { Text(stringResource(R.string.ui_cancel_77dfd21)) } }
                )
            }
        }
    }
}
