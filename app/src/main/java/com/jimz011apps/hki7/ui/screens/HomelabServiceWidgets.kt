package com.jimz011apps.hki7.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.HKIHomelabWidget
import com.jimz011apps.hki7.data.HomelabPlatform
import com.jimz011apps.hki7.data.MediaItem
import com.jimz011apps.hki7.data.NzbCategory
import com.jimz011apps.hki7.data.NzbHydraClient
import com.jimz011apps.hki7.data.NzbHydraConfig
import com.jimz011apps.hki7.data.NzbHydraStore
import com.jimz011apps.hki7.data.NzbSearchResult
import com.jimz011apps.hki7.data.NZB_DOWNLOADER_SABNZBD
import com.jimz011apps.hki7.data.UnifiDevice
import com.jimz011apps.hki7.data.UnifiDeviceType
import com.jimz011apps.hki7.data.UnraidDiskRole
import com.jimz011apps.hki7.data.attrString
import com.jimz011apps.hki7.data.buildUnifiModel
import com.jimz011apps.hki7.data.buildUnraidServer
import com.jimz011apps.hki7.data.formatRate
import com.jimz011apps.hki7.data.numberValue
import com.jimz011apps.hki7.data.parseUpcomingMediaCard
import com.jimz011apps.hki7.data.plexRecentlyAdded
import com.jimz011apps.hki7.data.rateOrNull
import com.jimz011apps.hki7.data.unifiDeviceOnline
import com.jimz011apps.hki7.data.unit
import com.jimz011apps.hki7.data.unraidUsagePercent
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.Screen
import com.jimz011apps.hki7.ui.components.LocalOpenTopLevelRoute
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

// The service cards that stand for a whole page (UniFi, Unraid, NZBHydra) and Plex's recently
// added shelf. Tapping one opens a summary with a button to the full page, never the page itself:
// the card is for glancing, the summary for checking, the page for doing.

private val GoodGreen = Color(0xFF34C759)
private val WarnAmber = Color(0xFFFF9F0A)
private val BadRed = Color(0xFFFF453A)
private val PlexGold = Color(0xFFE5A00D)

/** Opens a top-level page as the nav bar would, or its pushed copy when the tab is hidden. */
@Composable
private fun rememberOpenPage(route: String): () -> Unit {
    val open = LocalOpenTopLevelRoute.current
    return remember(open, route) { { open?.invoke(route); Unit } }
}

/** A ring gauge with its value in the middle, for half-width heroes. */
@Composable
internal fun HomelabRing(fraction: Float?, color: Color, value: String, caption: String?, size: Dp) {
    val appColors = LocalHKIAppColors.current
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(4.dp)) {
            val stroke = this.size.minDimension * 0.11f
            val arc = Size(this.size.minDimension - stroke, this.size.minDimension - stroke)
            val topLeft = Offset((this.size.width - arc.width) / 2, (this.size.height - arc.height) / 2)
            drawArc(color.copy(alpha = 0.18f), -90f, 360f, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Round))
            val sweep = ((fraction ?: 0f) * 360f).coerceIn(0f, 360f)
            if (sweep > 0f) drawArc(color, -90f, sweep, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = appColors.onSurface, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1)
            if (caption != null) Text(caption, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, fontSize = 10.sp, maxLines = 1)
        }
    }
}

private fun usageColor(percent: Double?): Color = when {
    percent == null -> Color.Gray
    percent >= 90 -> BadRed
    percent >= 75 -> WarnAmber
    else -> GoodGreen
}

private fun pct(value: Double?): String = value?.let { String.format(Locale.getDefault(), "%.0f%%", it) } ?: "—"

// ─────────────────────────────────────────────────────────────────────────────
// UniFi Network
// ─────────────────────────────────────────────────────────────────────────────

@Composable
internal fun UnifiHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val appColors = LocalHKIAppColors.current
    val registry by viewModel.entityRegistry.collectAsState()
    val devices by viewModel.deviceRegistry.collectAsState()
    val namesSnapshot = remember(registry) {
        viewModel.entitiesForNow(registry.filter { it.platform == HomelabPlatform.UNIFI }.map { it.entity_id }).associateBy { it.entity_id }
    }
    val model = remember(registry, devices, namesSnapshot) { buildUnifiModel(registry, devices, namesSnapshot) }
    // Devices and WLANs only: the card never lists clients, and there can be hundreds.
    val ids = remember(model) { model.devices.flatMap { it.entityIds } + model.wlans.flatMap { it.entityIds } + model.clients.mapNotNull { it.trackerId } }
    val flow = remember(viewModel, ids) { viewModel.entitiesFor(ids) }
    val entities by flow.collectAsState()
    val states = remember(entities) { UnifiStates(entities.associateBy { it.entity_id }) }
    val catalog = rememberUnifiCatalog()
    var showDialog by remember(widget.id) { mutableStateOf(false) }
    val openPage = rememberOpenPage(Screen.Unifi.route)

    val online = model.devices.count { unifiDeviceOnline(states[it.stateId], states[it.trackerId]) == true }
    val clients = unifiClientsOnline(model, states)
    val gateway = model.devices.firstOrNull { it.type == UnifiDeviceType.GATEWAY } ?: model.devices.firstOrNull()
    val updates = model.devices.count { states[it.updateId]?.state == "on" }
    val allUp = online == model.devices.size

    androidx.compose.runtime.CompositionLocalProvider(LocalUnifiCatalog provides catalog) {
        HomelabCardFrame(
            widget = widget,
            icon = "si:ubiquiti",
            title = stringResource(R.string.homelab_unifi_title),
            status = when {
                model.isEmpty -> stringResource(R.string.homelab_not_found)
                else -> stringResource(R.string.homelab_unifi_status, online, model.devices.size, clients)
            },
            statusColor = if (model.isEmpty) appColors.onMuted else if (allUp) GoodGreen else WarnAmber,
            onClick = if (isEditMode || model.isEmpty) null else ({ showDialog = true }),
            hero = { square ->
                if (gateway != null) UnifiDeviceVisual(gateway, unifiDeviceOnline(states[gateway.stateId], states[gateway.trackerId]), if (square) 104.dp else 76.dp)
                else MdiIcon("si:ubiquiti", tint = appColors.onMuted, size = 44.dp)
            }
        ) {
            if (model.isEmpty) {
                HomelabEmptyState("si:ubiquiti", stringResource(R.string.unifi_empty), Modifier.weight(1f))
                return@HomelabCardFrame
            }
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (gateway != null) UnifiDeviceVisual(gateway, unifiDeviceOnline(states[gateway.stateId], states[gateway.trackerId]), 72.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row {
                        HomelabStat("$online/${model.devices.size}", stringResource(R.string.unifi_stat_devices), "mdi:router-network", if (allUp) GoodGreen else WarnAmber)
                        HomelabStat(clients.toString(), stringResource(R.string.unifi_stat_clients), "mdi:devices")
                    }
                    if (gateway?.rxId != null || gateway?.txId != null) Row {
                        HomelabStat(formatRate(states[gateway.rxId]?.rateOrNull()), stringResource(R.string.unifi_download), "mdi:arrow-down")
                        HomelabStat(formatRate(states[gateway.txId]?.rateOrNull()), stringResource(R.string.unifi_upload), "mdi:arrow-up")
                    }
                }
            }
            // The rest of the network, as a strip of product shots with their state.
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                model.devices.filter { it != gateway }.forEach { device ->
                    val up = unifiDeviceOnline(states[device.stateId], states[device.trackerId])
                    Box {
                        UnifiDeviceVisual(device, up, 30.dp)
                        Box(Modifier.align(Alignment.BottomEnd).size(7.dp).background(if (up == false) BadRed else GoodGreen, CircleShape))
                    }
                }
                if (updates > 0) HomelabStatusChip(androidx.compose.ui.res.pluralStringResource(R.plurals.homelab_unifi_updates, updates, updates), WarnAmber)
            }
        }

        if (showDialog) {
            HomelabDialog(
                title = widget.title ?: stringResource(R.string.homelab_unifi_title),
                icon = "si:ubiquiti",
                tabs = emptyList(), selected = "", onSelect = {},
                onDismiss = { showDialog = false },
                openLabel = stringResource(R.string.homelab_open_unifi),
                onOpen = openPage
            ) {
                HomelabRow {
                    Row {
                        HomelabStat("$online/${model.devices.size}", stringResource(R.string.unifi_stat_devices), "mdi:router-network")
                        HomelabStat(clients.toString(), stringResource(R.string.unifi_stat_clients), "mdi:devices")
                        HomelabStat(model.wlans.size.toString(), stringResource(R.string.unifi_section_wifi), "mdi:wifi")
                    }
                }
                model.devices.forEach { device -> UnifiSummaryRow(device, states) }
            }
        }
    }
}

@Composable
private fun UnifiSummaryRow(device: UnifiDevice, states: UnifiStates) {
    val appColors = LocalHKIAppColors.current
    val up = unifiDeviceOnline(states[device.stateId], states[device.trackerId])
    HomelabRow {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            UnifiDeviceVisual(device, up, 40.dp)
            Column(Modifier.weight(1f)) {
                Text(device.name, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(
                        unifiProduct(device)?.name ?: device.model,
                        states[device.clientsId]?.numberValue?.toInt()?.let { stringResource(R.string.unifi_wlan_clients, it) },
                        states[device.cpuId]?.numberValue?.let { "CPU " + pct(it) }
                    ).joinToString("  ·  "),
                    color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            if (states[device.updateId]?.state == "on") MdiIcon("mdi:arrow-up-bold-circle", tint = WarnAmber, size = 18.dp)
            Box(Modifier.size(8.dp).background(if (up == false) BadRed else GoodGreen, CircleShape))
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Unraid
// ─────────────────────────────────────────────────────────────────────────────

@Composable
internal fun UnraidHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val appColors = LocalHKIAppColors.current
    val registry by viewModel.entityRegistry.collectAsState()
    val devices by viewModel.deviceRegistry.collectAsState()
    val namesSnapshot = remember(registry) {
        viewModel.entitiesForNow(registry.filter { it.platform in HomelabPlatform.UNRAID }.map { it.entity_id }).associateBy { it.entity_id }
    }
    val server = remember(registry, devices, namesSnapshot) { buildUnraidServer(registry, devices, namesSnapshot) }
    val ids = remember(server) { server.entityIds }
    val flow = remember(viewModel, ids) { viewModel.entitiesFor(ids) }
    val entities by flow.collectAsState()
    val states = remember(entities) { UnraidStates(entities.associateBy { it.entity_id }) }
    var showDialog by remember(widget.id) { mutableStateOf(false) }
    val openPage = rememberOpenPage(Screen.Unraid.route)

    val usage = unraidUsagePercent(states[server.array["usage"]], states[server.array["used"]], states[server.array["size"]], states[server.array["free"]])
    val cpu = states[server.system["cpu"]]?.numberValue
    val ram = states[server.system["ram"]]?.numberValue
    val running = server.containers.count { states[it.switchId]?.state == "on" }
    val dataDisks = server.disks.filter { it.role != UnraidDiskRole.FLASH }
    val hottest = dataDisks.mapNotNull { states[it.metrics["temperature"]]?.numberValue }.maxOrNull()
    val unhealthy = dataDisks.count { d -> states[d.metrics["health"]]?.state?.let { it == "on" || it.equals("problem", true) || it.equals("failed", true) } == true }

    HomelabCardFrame(
        widget = widget,
        icon = "si:unraid",
        title = stringResource(R.string.homelab_unraid_title),
        status = when {
            server.isEmpty -> stringResource(R.string.homelab_not_found)
            unhealthy > 0 -> stringResource(R.string.homelab_unraid_disk_problems, unhealthy)
            else -> stringResource(R.string.homelab_unraid_status, pct(usage), running)
        },
        statusColor = when {
            server.isEmpty -> appColors.onMuted
            unhealthy > 0 -> BadRed
            else -> usageColor(usage)
        },
        onClick = if (isEditMode || server.isEmpty) null else ({ showDialog = true }),
        hero = { square ->
            HomelabRing((usage ?: 0.0).toFloat() / 100f, usageColor(usage), pct(usage), stringResource(R.string.homelab_unraid_array), if (square) 112.dp else 84.dp)
        }
    ) {
        if (server.isEmpty) {
            HomelabEmptyState("si:unraid", stringResource(R.string.unraid_empty), Modifier.weight(1f))
            return@HomelabCardFrame
        }
        Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            HomelabRing((usage ?: 0.0).toFloat() / 100f, usageColor(usage), pct(usage), stringResource(R.string.homelab_unraid_array), 84.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row {
                    HomelabStat(pct(cpu), "CPU", "mdi:chip", usageColor(cpu))
                    HomelabStat(pct(ram), "RAM", "mdi:memory", usageColor(ram))
                }
                Row {
                    HomelabStat("$running/${server.containers.size}", stringResource(R.string.homelab_unraid_containers), "mdi:docker")
                    HomelabStat(hottest?.let { String.format(Locale.getDefault(), "%.0f°", it) } ?: "—", stringResource(R.string.homelab_unraid_hottest), "mdi:thermometer")
                }
            }
        }
    }

    if (showDialog) {
        HomelabDialog(
            title = widget.title ?: stringResource(R.string.homelab_unraid_title),
            icon = "si:unraid",
            tabs = emptyList(), selected = "", onSelect = {},
            onDismiss = { showDialog = false },
            openLabel = stringResource(R.string.homelab_open_unraid),
            onOpen = openPage
        ) {
            HomelabRow {
                Row {
                    HomelabStat(pct(usage), stringResource(R.string.homelab_unraid_array), "mdi:harddisk", usageColor(usage))
                    HomelabStat(pct(cpu), "CPU", "mdi:chip")
                    HomelabStat(pct(ram), "RAM", "mdi:memory")
                }
            }
            HomelabSectionLabel(stringResource(R.string.homelab_unraid_disks), dataDisks.size.toString())
            dataDisks.forEach { disk ->
                val diskUsage = unraidUsagePercent(states[disk.metrics["usage"]], states[disk.metrics["used"]], states[disk.metrics["size"]], states[disk.metrics["free"]])
                HomelabRow {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MdiIcon(if (disk.role == UnraidDiskRole.CACHE || disk.role == UnraidDiskRole.POOL) "mdi:flash" else "mdi:harddisk", tint = appColors.onMuted, size = 18.dp)
                        Text(disk.name, color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(96.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        HomelabProgressBar(diskUsage?.toFloat()?.div(100f), usageColor(diskUsage), Modifier.weight(1f))
                        Text(
                            listOfNotNull(
                                pct(diskUsage),
                                unraidSpace(disk.metrics, states).let { s -> s.used?.let { u -> s.total?.let { "$u / $it" } } ?: s.free?.let { stringResource(R.string.unraid_free, it) } },
                                states[disk.metrics["temperature"]]?.numberValue?.let { String.format(Locale.getDefault(), "%.0f°", it) }
                            ).joinToString(" · "),
                            color = appColors.onMuted, style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
            val active = server.containers.filter { states[it.switchId]?.state == "on" }
            if (active.isNotEmpty()) {
                HomelabSectionLabel(stringResource(R.string.homelab_unraid_containers), active.size.toString())
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    active.forEach { HomelabStatusChip(it.name, GoodGreen) }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Plex recently added
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun rememberPlexRecent(widget: HKIHomelabWidget, viewModel: MainViewModel): Pair<List<MediaItem>, Boolean> {
    val registry = rememberHomelabRegistry(widget, viewModel)
    val currentUrl by viewModel.currentUrl.collectAsState()
    // The upcoming-media-card sensors carry whole lists with artwork; Plex's own library sensors
    // only their latest title, without any. Those are the fallback.
    val cardSensors = remember(registry) {
        registry.filter { it.platform == HomelabPlatform.PLEX_RECENTLY_ADDED && it.entity_id.startsWith("sensor.") }.map { it.entity_id }
    }
    val librarySensors = remember(registry) {
        registry.filter { it.platform == HomelabPlatform.PLEX && it.entity_id.startsWith("sensor.") }.map { it.entity_id }
    }
    val flow = remember(viewModel, cardSensors, librarySensors) { viewModel.entitiesFor(cardSensors + librarySensors) }
    val entities by flow.collectAsState()
    val items = remember(entities, currentUrl) {
        val fromCards = entities.filter { it.entity_id in cardSensors }
            .flatMap { parseUpcomingMediaCard(it, HomelabPlatform.PLEX, currentUrl) }
        val list = fromCards.ifEmpty { plexRecentlyAdded(entities.filter { it.entity_id in librarySensors && it.attrString("last_added_item") != null }) }
        list.distinctBy { Triple(it.title.lowercase(), it.subtitle, it.at?.toLocalDate()) }
            .sortedByDescending { it.at?.toInstant() }
    }
    return items to registry.isNotEmpty()
}

@Composable
internal fun PlexRecentHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val appColors = LocalHKIAppColors.current
    val (items, available) = rememberPlexRecent(widget, viewModel)
    var showDialog by remember(widget.id) { mutableStateOf(false) }
    val latest = items.firstOrNull()
    val today = items.count { it.at?.let { at -> ChronoUnit.DAYS.between(at.toLocalDate(), LocalDate.now()) < 1 } == true }

    HomelabCardFrame(
        widget = widget,
        icon = "si:plex",
        title = stringResource(R.string.homelab_plex_recent_title),
        status = when {
            !available -> stringResource(R.string.homelab_not_found)
            latest == null -> stringResource(R.string.homelab_media_recent_none)
            widget.width != "full" -> listOfNotNull(latest.title, latest.subtitle?.takeIf { latest.kind == com.jimz011apps.hki7.data.MediaKind.EPISODE }).joinToString(" · ")
            today > 0 -> stringResource(R.string.homelab_plex_recent_today, today)
            else -> latest.at?.let { recentAge(it) } ?: latest.title
        },
        statusColor = PlexGold,
        onClick = if (isEditMode || !available) null else ({ showDialog = true }),
        // Square cards take the poster; wide ones the backdrop, which is shot for that shape.
        heroImage = if (widget.isSquare) latest?.posterUrl ?: latest?.fanartUrl else latest?.fanartUrl ?: latest?.posterUrl,
        hero = { _ -> MdiIcon("si:plex", tint = PlexGold, size = 44.dp) }
    ) {
        when {
            !available -> HomelabEmptyState("si:plex", stringResource(R.string.homelab_requires_plex), Modifier.weight(1f))
            items.isEmpty() -> HomelabEmptyState("si:plex", stringResource(R.string.homelab_media_recent_none), Modifier.weight(1f))
            else -> Row(
                Modifier.fillMaxWidth().weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items.take(15).forEach { PlexPoster(it, Modifier.fillMaxHeight()) }
            }
        }
    }

    if (showDialog) PlexRecentDialog(widget, items) { showDialog = false }
}

@Composable
private fun recentAge(at: ZonedDateTime): String {
    val days = ChronoUnit.DAYS.between(at.toLocalDate(), LocalDate.now())
    return when (days) {
        0L -> stringResource(R.string.homelab_today)
        1L -> stringResource(R.string.homelab_yesterday)
        in 2..6 -> at.format(DateTimeFormatter.ofPattern("EEEE", Locale.getDefault()))
        else -> at.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))
    }
}

@Composable
private fun PlexPoster(item: MediaItem, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val appColors = LocalHKIAppColors.current
    Box(
        modifier.aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(appColors.subtleSurface)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        if (item.posterUrl != null) {
            AsyncImage(item.posterUrl, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Column(Modifier.fillMaxSize().padding(6.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                MdiIcon("si:plex", tint = appColors.onMuted, size = 20.dp)
                Text(item.title, color = appColors.onSurface, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis, fontSize = 10.sp)
            }
        }
        item.at?.let { at ->
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))))
                    .padding(horizontal = 4.dp, vertical = 3.dp)
            ) {
                Text(recentAge(at), color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.align(Alignment.Center))
            }
        }
    }
}

@Composable
private fun PlexRecentDialog(widget: HKIHomelabWidget, items: List<MediaItem>, onDismiss: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    val context = LocalContext.current
    var zoomed by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf<com.jimz011apps.hki7.data.MediaKind?>(null) }
    val kinds = items.map { it.kind }.distinct()
    HomelabDialog(
        title = widget.title ?: stringResource(R.string.homelab_plex_recent_title),
        icon = "si:plex",
        tabs = emptyList(), selected = "", onSelect = {}, onDismiss = onDismiss
    ) {
        if (kinds.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text(stringResource(R.string.homelab_plex_all)) })
                kinds.forEach { kind ->
                    FilterChip(
                        selected = filter == kind, onClick = { filter = kind },
                        label = {
                            Text(stringResource(when (kind) {
                                com.jimz011apps.hki7.data.MediaKind.MOVIE -> R.string.homelab_plex_movies
                                com.jimz011apps.hki7.data.MediaKind.EPISODE -> R.string.homelab_plex_episodes
                                com.jimz011apps.hki7.data.MediaKind.MUSIC -> R.string.homelab_plex_music
                                else -> R.string.homelab_plex_other
                            }))
                        }
                    )
                }
            }
        }
        if (items.isEmpty()) HomelabEmptyState("si:plex", stringResource(R.string.homelab_media_recent_none))
        items.filter { filter == null || it.kind == filter }.forEach { item ->
            HomelabRow(onClick = item.link?.let { link -> { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } }) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PlexPoster(item.copy(at = null), Modifier.width(56.dp), onClick = (item.posterUrl ?: item.fanartUrl)?.let { url -> { zoomed = url } })
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.title, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        item.subtitle?.let { Text(it, color = appColors.onSurface.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        val meta = listOfNotNull(
                            item.at?.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(Locale.getDefault())),
                            item.rating,
                            item.genres
                        ).joinToString("  ·  ")
                        if (meta.isNotEmpty()) Text(meta, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        item.overview?.takeIf { it != item.subtitle }?.let {
                            Text(it, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
    zoomed?.let { HydraImagePopup(it) { zoomed = null } }
}

// ─────────────────────────────────────────────────────────────────────────────
// NZBHydra
// ─────────────────────────────────────────────────────────────────────────────

@Composable
internal fun NzbHydraHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val appColors = LocalHKIAppColors.current
    val context = LocalContext.current
    val config by remember(context) { NzbHydraStore.configFlow(context) }.collectAsState(initial = null)
    val recent by remember(context) { NzbHydraStore.recentSearchesFlow(context) }.collectAsState(initial = emptyList())
    val demo = viewModel.isDemoMode()
    val effective = config?.let {
        if (demo && !it.isConfigured) it.copy(url = "http://demo.nzbhydra", apiKey = "demo", downloaderType = NZB_DOWNLOADER_SABNZBD, downloaderUrl = "http://demo.sabnzbd", downloaderApiKey = "demo") else it
    }
    val configured = effective?.isConfigured == true
    var dialogQuery by remember(widget.id) { mutableStateOf<String?>(null) }

    HomelabCardFrame(
        widget = widget,
        icon = "mdi:magnify-scan",
        title = stringResource(R.string.homelab_nzbhydra_title),
        status = when {
            !configured -> stringResource(R.string.homelab_requires_nzbhydra)
            else -> stringResource(R.string.homelab_nzbhydra_tap_to_search)
        },
        statusColor = if (configured) MaterialTheme.colorScheme.primary else appColors.onMuted,
        onClick = if (isEditMode || !configured) null else ({ dialogQuery = "" }),
        hero = { square ->
            Box(
                Modifier.size(if (square) 88.dp else 64.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center
            ) { MdiIcon("mdi:magnify", tint = MaterialTheme.colorScheme.primary, size = if (square) 44.dp else 32.dp) }
        }
    ) {
        if (!configured) {
            HomelabEmptyState("mdi:magnify-scan", stringResource(R.string.homelab_requires_nzbhydra), Modifier.weight(1f))
            return@HomelabCardFrame
        }
        Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.Center) {
            // Looks like a field, opens the search: typing in a card on a scrolling dashboard is fiddly.
            Surface(
                color = appColors.subtleSurface, shape = itemCornerShape(),
                modifier = Modifier.fillMaxWidth().clip(itemCornerShape()).then(if (isEditMode) Modifier else Modifier.clickable { dialogQuery = "" })
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MdiIcon("mdi:magnify", tint = appColors.onMuted, size = 20.dp)
                    Text(stringResource(R.string.nzbhydra_search_hint), color = appColors.onMuted, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                }
            }
            if (recent.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    recent.take(6).forEach { q ->
                        FilterChip(selected = false, onClick = { if (!isEditMode) dialogQuery = q }, label = { Text(q, maxLines = 1) }, leadingIcon = { MdiIcon("mdi:history", size = 14.dp) })
                    }
                }
            }
        }
    }

    dialogQuery?.let { initial ->
        if (effective != null) NzbHydraQuickSearchDialog(widget, effective, demo, initial) { dialogQuery = null }
    }
}

@Composable
private fun NzbHydraQuickSearchDialog(widget: HKIHomelabWidget, config: NzbHydraConfig, demo: Boolean, initial: String, onDismiss: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val client = remember(config, demo) { NzbHydraClient.forConfig(config, demo) }
    val openPage = rememberOpenPage(Screen.NzbHydra.route)
    var query by remember { mutableStateOf(initial) }
    var category by remember { mutableStateOf(NzbCategory.ALL) }
    var results by remember { mutableStateOf<List<NzbSearchResult>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<NzbSearchResult?>(null) }
    var sent by remember { mutableStateOf(setOf<String>()) }
    var zoomed by remember { mutableStateOf<String?>(null) }

    fun search() {
        val q = query.trim().takeIf { it.isNotEmpty() } ?: return
        focus.clearFocus()
        loading = true; error = null
        scope.launch {
            NzbHydraStore.rememberSearch(context, q)
            runCatching { client.search(q, category, limit = 40) }
                .onSuccess { page -> results = page.results.filterNot { it.passworded } }
                .onFailure { error = it.message ?: it.javaClass.simpleName; results = null }
            loading = false
        }
    }
    LaunchedEffect(Unit) { if (initial.isNotBlank()) search() }

    HomelabDialog(
        title = widget.title ?: stringResource(R.string.homelab_nzbhydra_title),
        icon = "mdi:magnify-scan",
        tabs = emptyList(), selected = "", onSelect = {},
        onDismiss = onDismiss,
        openLabel = stringResource(R.string.homelab_open_nzbhydra),
        onOpen = openPage
    ) {
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.nzbhydra_search_hint)) },
            leadingIcon = { MdiIcon("mdi:magnify", size = 20.dp) },
            singleLine = true, shape = itemCornerShape(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() })
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(NzbCategory.ALL, NzbCategory.MOVIES, NzbCategory.TV, NzbCategory.AUDIO, NzbCategory.BOOKS).forEach { cat ->
                FilterChip(
                    selected = category == cat,
                    onClick = { category = cat; if (results != null) search() },
                    label = {
                        Text(stringResource(when (cat) {
                            NzbCategory.MOVIES -> R.string.nzbhydra_cat_movies
                            NzbCategory.TV -> R.string.nzbhydra_cat_tv
                            NzbCategory.AUDIO -> R.string.nzbhydra_cat_audio
                            NzbCategory.BOOKS -> R.string.nzbhydra_cat_books
                            else -> R.string.nzbhydra_cat_all
                        }))
                    }
                )
            }
        }
        when {
            loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            error != null -> HomelabEmptyState("mdi:alert-circle-outline", stringResource(R.string.nzbhydra_error, error ?: ""))
            results?.isEmpty() == true -> HomelabEmptyState("mdi:magnify-close", stringResource(R.string.nzbhydra_no_results))
            results == null -> HomelabEmptyState("mdi:magnify", stringResource(R.string.nzbhydra_start_hint))
            else -> results.orEmpty().take(25).forEach { result ->
                HydraResultCard(
                    result = result,
                    isSent = (result.guid ?: result.link) in sent,
                    canSend = config.hasDownloader,
                    onClick = { selected = result },
                    onImageClick = { zoomed = it }
                )
            }
        }
    }
    selected?.let { result ->
        HydraSendDialog(
            result = result, config = config, client = client,
            alreadySent = (result.guid ?: result.link) in sent,
            onSent = { sent = sent + (result.guid ?: result.link) },
            onDismiss = { selected = null },
            onImageClick = { zoomed = it }
        )
    }
    zoomed?.let { HydraImagePopup(it) { zoomed = null } }
}
