package com.jimz011apps.hki7.ui.screens

import kotlin.time.Duration.Companion.milliseconds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.net.toUri
import android.content.Intent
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import androidx.compose.ui.graphics.asImageBitmap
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
import com.jimz011apps.hki7.data.unraidUsagePercent
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.Screen
import com.jimz011apps.hki7.ui.components.LocalOpenTopLevelRoute
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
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
    return remember(open, route) { { val _ = open?.invoke(route) } }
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
    val mode = widget.displayMode ?: UNIFI_DISPLAY_OVERVIEW
    if (mode != UNIFI_DISPLAY_OVERVIEW && !model.isEmpty) {
        androidx.compose.runtime.CompositionLocalProvider(LocalUnifiCatalog provides catalog) {
            UnifiFocusedCard(widget, viewModel, isEditMode, mode, model, states, gateway, online, clients, allUp, openPage)
        }
        return
    }

    androidx.compose.runtime.CompositionLocalProvider(LocalUnifiCatalog provides catalog) {
        HomelabCardFrame(
            widget = widget,
            icon = "si:ubiquiti",
            title = stringResource(R.string.homelab_unifi_title),
            status = when {
                model.isEmpty -> stringResource(R.string.homelab_not_found)
                else -> pluralStringResource(R.plurals.homelab_unifi_status, online, online, model.devices.size, clients)
            },
            statusColor = if (model.isEmpty) appColors.onMuted else if (allUp) GoodGreen else WarnAmber,
            onClick = if (isEditMode || model.isEmpty) null else ({ showDialog = true }),
            hero = { square ->
                if (gateway != null) UnifiDeviceVisual(gateway, unifiDeviceOnline(states[gateway.stateId], states[gateway.trackerId]), if (square) 104.dp else 76.dp)
                else MdiIcon("si:ubiquiti", tint = appColors.onMuted, size = 44.dp)
            },
            compactStats = if (model.isEmpty) emptyList() else listOf(
                HomelabCompactStat("$online/${model.devices.size}", stringResource(R.string.unifi_section_devices), "mdi:router-network", if (allUp) GoodGreen else WarnAmber),
                HomelabCompactStat("$clients", stringResource(R.string.unifi_section_clients), "mdi:devices"),
                HomelabCompactStat(formatRate(states[gateway?.rxId]?.rateOrNull()), stringResource(R.string.unifi_download), "mdi:arrow-down-bold", GoodGreen),
                HomelabCompactStat("$updates", stringResource(R.string.homelab_updates_short), "mdi:update", if (updates > 0) WarnAmber else null)
            )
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

internal const val UNIFI_DISPLAY_OVERVIEW = "overview"
internal const val UNIFI_DISPLAY_WIFI = "wifi"
internal const val UNIFI_DISPLAY_DEVICES = "devices"
internal const val UNIFI_DISPLAY_CLIENTS = "clients"
internal const val UNIFI_DISPLAY_TRAFFIC = "traffic"

/** The UniFi card when it is set to show one thing: a Wi-Fi network, devices, clients or traffic. */
@Composable
private fun UnifiFocusedCard(
    widget: HKIHomelabWidget,
    viewModel: MainViewModel,
    isEditMode: Boolean,
    mode: String,
    model: com.jimz011apps.hki7.data.UnifiModel,
    states: UnifiStates,
    gateway: UnifiDevice?,
    online: Int,
    clients: Int,
    allUp: Boolean,
    openPage: () -> Unit,
) {
    val appColors = LocalHKIAppColors.current
    val actions = rememberHomelabActions(viewModel)
    var showWlan by remember(widget.id) { mutableStateOf(false) }
    val wlan = model.wlans.firstOrNull { it.name == widget.displayTarget } ?: model.wlans.firstOrNull()
    val qrId = wlan?.qrImageId
    val qr by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, qrId, states[qrId]?.state, mode) {
        if (mode != UNIFI_DISPLAY_WIFI || qrId == null) return@produceState
        repeat(12) {
            val bytes = viewModel.fetchImageEntity(qrId)
            val bitmap = bytes?.let { runCatching { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
            if (bitmap != null) { value = bitmap.asImageBitmap(); return@produceState }
            kotlinx.coroutines.delay(5_000.milliseconds)
        }
    }
    val onlineClients = remember(model, states) {
        model.clients.filter { states[it.trackerId]?.state == "home" }.sortedBy { it.name.lowercase() }
    }
    val wlanOn = wlan?.switchId?.let { states[it]?.state == "on" }
    val wlanClients = states[wlan?.clientsId]?.numberValue?.toInt()
    val title = widget.title ?: when (mode) {
        UNIFI_DISPLAY_WIFI -> wlan?.name ?: stringResource(R.string.unifi_section_wifi)
        UNIFI_DISPLAY_DEVICES -> stringResource(R.string.unifi_display_devices)
        UNIFI_DISPLAY_CLIENTS -> stringResource(R.string.unifi_display_clients)
        else -> stringResource(R.string.unifi_display_traffic)
    }
    val status = when (mode) {
        UNIFI_DISPLAY_WIFI -> listOfNotNull(
            stringResource(if (wlanOn == false) R.string.unifi_wlan_disabled else R.string.unifi_wlan_enabled),
            wlanClients?.let { stringResource(R.string.unifi_wlan_clients, it) }
        ).joinToString(" · ")
        UNIFI_DISPLAY_DEVICES -> "$online/${model.devices.size}"
        UNIFI_DISPLAY_CLIENTS -> stringResource(R.string.unifi_wlan_clients, clients)
        else -> "↓ " + formatRate(states[gateway?.rxId]?.rateOrNull()) + "  ↑ " + formatRate(states[gateway?.txId]?.rateOrNull())
    }
    val icon = when (mode) {
        UNIFI_DISPLAY_WIFI -> "mdi:wifi"
        UNIFI_DISPLAY_DEVICES -> "mdi:router-network"
        UNIFI_DISPLAY_CLIENTS -> "mdi:devices"
        else -> "mdi:swap-vertical"
    }
    HomelabCardFrame(
        widget = widget,
        icon = icon,
        title = title,
        status = status,
        statusColor = when {
            mode == UNIFI_DISPLAY_WIFI && wlanOn == false -> appColors.onMuted
            mode == UNIFI_DISPLAY_DEVICES && !allUp -> WarnAmber
            else -> GoodGreen
        },
        onClick = if (isEditMode) null else ({ if (mode == UNIFI_DISPLAY_WIFI && wlan != null) showWlan = true else openPage() }),
        hero = { square ->
            when (mode) {
                UNIFI_DISPLAY_WIFI -> {
                    val bitmap = qr
                    if (bitmap != null) {
                        Surface(color = Color.White, shape = RoundedCornerShape(12.dp)) {
                            androidx.compose.foundation.Image(bitmap, null, Modifier.size(if (square) 120.dp else 84.dp).padding(6.dp))
                        }
                    } else MdiIcon(if (wlanOn == false) "mdi:wifi-off" else "mdi:wifi", tint = UnifiBlue, size = 48.dp)
                }
                UNIFI_DISPLAY_DEVICES -> HomelabHeroValue("$online/${model.devices.size}", stringResource(R.string.unifi_stat_devices), "mdi:router-network", if (allUp) GoodGreen else WarnAmber, square)
                UNIFI_DISPLAY_CLIENTS -> HomelabHeroValue(clients.toString(), stringResource(R.string.unifi_stat_clients), "mdi:devices", UnifiBlue, square)
                else -> HomelabHeroValue(formatRate(states[gateway?.rxId]?.rateOrNull()), stringResource(R.string.unifi_download), "mdi:arrow-down-bold", GoodGreen, square)
            }
        }
    ) {
        when (mode) {
            UNIFI_DISPLAY_WIFI -> Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                val bitmap = qr
                if (bitmap != null) {
                    Surface(color = Color.White, shape = RoundedCornerShape(12.dp)) {
                        androidx.compose.foundation.Image(bitmap, null, Modifier.fillMaxHeight().aspectRatio(1f).padding(6.dp))
                    }
                } else {
                    Box(Modifier.fillMaxHeight().aspectRatio(1f).background(UnifiBlue.copy(alpha = 0.12f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                        MdiIcon(if (wlanOn == false) "mdi:wifi-off" else "mdi:qrcode", tint = UnifiBlue, size = 36.dp)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(wlan?.name ?: "—", color = appColors.onSurface, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row { HomelabStat(wlanClients?.toString() ?: "—", stringResource(R.string.unifi_stat_clients), "mdi:devices") }
                    if (qrId == null) Text(stringResource(R.string.unifi_widget_qr_off), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                }
            }
            UNIFI_DISPLAY_DEVICES -> HomelabFitColumn(Modifier.fillMaxWidth().weight(1f)) {
                model.devices.forEach { device ->
                    val up = unifiDeviceOnline(states[device.stateId], states[device.trackerId])
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        UnifiDeviceVisual(device, up, 26.dp)
                        Text(device.name, Modifier.weight(1f), color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        states[device.clientsId]?.numberValue?.toInt()?.let { Text(it.toString(), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall) }
                        Box(Modifier.size(7.dp).background(if (up == false) BadRed else GoodGreen, CircleShape))
                    }
                }
            }
            UNIFI_DISPLAY_CLIENTS -> HomelabFitColumn(Modifier.fillMaxWidth().weight(1f)) {
                onlineClients.forEach { client ->
                    val tracker = states[client.trackerId]
                    val wireless = tracker?.attrString("essid") != null
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MdiIcon(if (wireless) "mdi:wifi" else "mdi:ethernet", tint = appColors.onMuted, size = 14.dp)
                        Text(client.name, Modifier.weight(1f), color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        tracker?.attrString("ip")?.let { Text(it, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall) }
                    }
                }
                if (onlineClients.isEmpty()) Text(stringResource(R.string.unifi_device_no_clients), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
            }
            else -> Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                HomelabStat(formatRate(states[gateway?.rxId]?.rateOrNull()), stringResource(R.string.unifi_download), "mdi:arrow-down-bold", GoodGreen, big = true)
                HomelabStat(formatRate(states[gateway?.txId]?.rateOrNull()), stringResource(R.string.unifi_upload), "mdi:arrow-up-bold", UnifiBlue, big = true)
            }
        }
    }
    if (showWlan && wlan != null) UnifiWlanDialog(wlan, states, viewModel, actions) { showWlan = false }
}

/** The UniFi card's "Show" choice in its settings, with the Wi-Fi network for the Wi-Fi view. */
@Composable
internal fun UnifiDisplayPicker(
    viewModel: MainViewModel,
    registry: List<com.jimz011apps.hki7.data.HAEntityRegistryEntry>,
    mode: String?,
    target: String?,
    onChange: (String?, String?) -> Unit,
) {
    val devices by viewModel.deviceRegistry.collectAsState()
    val wlans = remember(registry, devices) { buildUnifiModel(registry, devices, emptyMap()).wlans.map { it.name } }
    com.jimz011apps.hki7.ui.components.SettingsSubcategory(
        stringResource(R.string.homelab_display_title),
        stringResource(R.string.homelab_display_subtitle)
    )
    val current = mode ?: UNIFI_DISPLAY_OVERVIEW
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(
            UNIFI_DISPLAY_OVERVIEW to R.string.unifi_display_overview,
            UNIFI_DISPLAY_WIFI to R.string.unifi_display_wifi,
            UNIFI_DISPLAY_DEVICES to R.string.unifi_display_devices,
            UNIFI_DISPLAY_CLIENTS to R.string.unifi_display_clients,
            UNIFI_DISPLAY_TRAFFIC to R.string.unifi_display_traffic,
        ).forEach { (key, label) ->
            FilterChip(
                selected = current == key,
                onClick = { onChange(key.takeUnless { it == UNIFI_DISPLAY_OVERVIEW }, target) },
                label = { Text(stringResource(label)) }
            )
        }
    }
    if (current == UNIFI_DISPLAY_WIFI && wlans.isNotEmpty()) {
        Text(stringResource(R.string.unifi_display_network), style = MaterialTheme.typography.labelLarge)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val selected = target?.takeIf { it in wlans } ?: wlans.first()
            wlans.forEach { name ->
                FilterChip(selected = selected == name, onClick = { onChange(mode, name) }, label = { Text(name) })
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
    val pageConfigs by viewModel.pageConfigsMapping.collectAsState()
    val hidden = pageConfigs[UNRAID_PAGE_KEY]?.hiddenSections.orEmpty()
    val server = remember(registry, devices, namesSnapshot, hidden) { buildUnraidServer(registry, devices, namesSnapshot, hidden) }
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
            unhealthy > 0 -> pluralStringResource(R.plurals.homelab_unraid_disk_problems, unhealthy, unhealthy)
            else -> pluralStringResource(R.plurals.homelab_unraid_status, running, pct(usage), running)
        },
        statusColor = when {
            server.isEmpty -> appColors.onMuted
            unhealthy > 0 -> BadRed
            else -> usageColor(usage)
        },
        onClick = if (isEditMode || server.isEmpty) null else ({ showDialog = true }),
        hero = { square ->
            HomelabRing((usage ?: 0.0).toFloat() / 100f, usageColor(usage), pct(usage), stringResource(R.string.homelab_unraid_array), if (square) 112.dp else 84.dp)
        },
        compactStats = if (server.isEmpty) emptyList() else listOf(
            HomelabCompactStat(pct(usage), stringResource(R.string.homelab_unraid_array), "mdi:harddisk", usageColor(usage)),
            HomelabCompactStat(pct(cpu), "CPU", "mdi:chip", usageColor(cpu)),
            HomelabCompactStat(pct(ram), "RAM", "mdi:memory", usageColor(ram)),
            HomelabCompactStat("$running/${server.containers.size}", stringResource(R.string.homelab_unraid_containers), "mdi:docker")
        )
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
                                states[disk.metrics["temperature"]]?.numberValue?.let { String.format(LocalConfiguration.current.locales[0], "%.0f°", it) }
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
    // Sensors set up in YAML (`platform: plex_recently_added`) have no unique id and so no
    // registry entry: look for Plex-named sensors among the states too. Only the ids are watched,
    // so this recomposes when such a sensor appears, not on every state change.
    // A YAML sensor named by the user ("Recently Added Movies") has no "plex" in its id at all, so
    // also take any sensor carrying an upcoming-media-card list whose titles come from Plex.
    val stateIds by remember(viewModel) {
        viewModel.entitiesById
            .map { byId ->
                byId.values.filter { e ->
                    e.entity_id.startsWith("sensor.") && (
                        (e.entity_id.contains("plex", ignoreCase = true) && e.attributes?.containsKey("data") != false) ||
                            isPlexUpcomingMediaSensor(e)
                        )
                }.map { it.entity_id }.sorted()
            }
            .distinctUntilChanged()
    }.collectAsState(initial = emptyList())
    // The component makes one sensor per library type (`…_movie`, `…_show`) plus, in some setups,
    // an aggregate of them. The typed ones say what each title is, so when any exist the
    // aggregate is left out rather than guessed from.
    val candidates = remember(cardSensors, librarySensors, stateIds) {
        val all = (cardSensors + stateIds).distinct() - librarySensors.toSet()
        all.filter { plexRecentSensorKind(it) != null }.ifEmpty { all }
    }
    val flow = remember(viewModel, candidates, librarySensors) { viewModel.entitiesFor(candidates + librarySensors) }
    val entities by flow.collectAsState()
    val items = remember(entities, currentUrl) {
        val fromCards = entities.filter { it.entity_id in candidates }
            .flatMap { sensor ->
                val kind = plexRecentSensorKind(sensor.entity_id)
                parseUpcomingMediaCard(sensor, HomelabPlatform.PLEX, currentUrl).map { if (kind != null) it.copy(kind = kind) else it }
            }
        val list = fromCards.ifEmpty { plexRecentlyAdded(entities.filter { it.entity_id in librarySensors && it.attrString("last_added_item") != null }) }
        list.distinctBy { Triple(it.title.lowercase(), it.subtitle, it.at?.toLocalDate()) }
            .sortedByDescending { it.at?.toInstant() }
    }
    return items to (registry.isNotEmpty() || items.isNotEmpty())
}

/** What a typed Plex Recently Added sensor holds, from its entity id (`sensor.plex_recently_added_show`). */
internal fun plexRecentSensorKind(entityId: String): com.jimz011apps.hki7.data.MediaKind? {
    val tail = entityId.substringAfter('.').lowercase().substringAfterLast("recently_added").trim('_')
    return when {
        tail.isEmpty() -> null
        Regex("(^|_)(movie|movies|film|films)(_|$)").containsMatchIn(tail) -> com.jimz011apps.hki7.data.MediaKind.MOVIE
        Regex("(^|_)(show|shows|tv|series|episode|episodes)(_|$)").containsMatchIn(tail) -> com.jimz011apps.hki7.data.MediaKind.EPISODE
        Regex("(^|_)(music|album|albums|artist|artists)(_|$)").containsMatchIn(tail) -> com.jimz011apps.hki7.data.MediaKind.MUSIC
        else -> null
    }
}

/** An upcoming-media-card sensor (a `data` list headed by its `title_default` templates) fed by Plex. */
internal fun isPlexUpcomingMediaSensor(e: HAEntity): Boolean {
    val raw = e.attributes?.get("data") ?: return false
    val text = (raw as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
    val list = raw as? kotlinx.serialization.json.JsonArray
        ?: text?.let { runCatching { kotlinx.serialization.json.Json.parseToJsonElement(it) as? kotlinx.serialization.json.JsonArray }.getOrNull() }
        ?: return false
    val head = list.firstOrNull() as? kotlinx.serialization.json.JsonObject ?: return false
    if (!head.containsKey("title_default")) return false
    if (e.entity_id.contains("recently_added") || e.entity_id.contains("plex", ignoreCase = true)) return true
    val sample = list.drop(1).take(3).joinToString(" ").lowercase()
    return "plex" in sample
}

@Composable
internal fun PlexRecentHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val appColors = LocalHKIAppColors.current
    val (items, available) = rememberPlexRecent(widget, viewModel)
    var showDialog by remember(widget.id) { mutableStateOf(false) }
    // Half width shows one title at a time, the newest first.
    val slides = rememberHomelabSlides(
        widget.id, if (widget.width != "full") minOf(items.size, 15) else 0,
        homelabInterval(widget.options, HOMELAB_DEFAULT_MEDIA_INTERVAL), isEditMode
    )
    val latest = items.getOrNull(slides.index)
    val today = items.count { it.at?.let { at -> ChronoUnit.DAYS.between(at.toLocalDate(), LocalDate.now()) < 1 } == true }

    HomelabCardFrame(
        widget = widget,
        icon = "si:plex",
        title = stringResource(R.string.homelab_plex_recent_title),
        status = when {
            !available -> stringResource(R.string.homelab_not_found)
            latest == null -> stringResource(R.string.homelab_media_recent_none)
            widget.width != "full" -> listOfNotNull(latest.title, latest.subtitle?.takeIf { latest.kind == com.jimz011apps.hki7.data.MediaKind.EPISODE }).joinToString(" · ")
            today > 0 -> pluralStringResource(R.plurals.homelab_plex_recent_today, today, today)
            else -> latest.at?.let { recentAge(it) } ?: latest.title
        },
        statusColor = PlexGold,
        onClick = if (isEditMode || !available) null else ({ showDialog = true }),
        // Square cards take the poster; wide ones the backdrop, which is shot for that shape.
        slides = slides,
        heroImage = if (widget.isSquare) latest?.posterUrl ?: latest?.fanartUrl else latest?.fanartUrl ?: latest?.posterUrl,
        hero = { _ -> MdiIcon("si:plex", tint = PlexGold, size = 44.dp) },
        compactStats = if (!available) emptyList() else listOf(
            HomelabCompactStat("$today", stringResource(R.string.homelab_today), "mdi:calendar-today", PlexGold),
            HomelabCompactStat("${items.count { it.kind == com.jimz011apps.hki7.data.MediaKind.MOVIE }}", stringResource(R.string.homelab_plex_movies), "mdi:movie-open"),
            HomelabCompactStat("${items.count { it.kind == com.jimz011apps.hki7.data.MediaKind.EPISODE }}", stringResource(R.string.homelab_plex_episodes), "mdi:television-classic"),
            HomelabCompactStat("${items.size}", stringResource(R.string.homelab_plex_all), "mdi:plex")
        )
    ) {
        when {
            !available -> HomelabEmptyState("si:plex", stringResource(R.string.homelab_requires_plex), Modifier.weight(1f))
            items.isEmpty() -> HomelabEmptyState("si:plex", stringResource(R.string.homelab_media_recent_none), Modifier.weight(1f))
            else -> Row(
                Modifier.fillMaxWidth().weight(1f).horizontalScroll(rememberScrollState(), enabled = !LocalInSwipingStack.current),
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
        in 2..6 -> at.format(DateTimeFormatter.ofPattern("EEEE", LocalConfiguration.current.locales[0]))
        else -> at.format(DateTimeFormatter.ofPattern("d MMM", LocalConfiguration.current.locales[0]))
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
            HomelabRow(onClick = item.link?.let { link -> { val _ = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, link.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } }) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PlexPoster(item.copy(at = null), Modifier.width(56.dp), onClick = (item.posterUrl ?: item.fanartUrl)?.let { url -> { zoomed = url } })
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.title, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        item.subtitle?.let { Text(it, color = appColors.onSurface.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        val meta = listOfNotNull(
                            item.at?.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(LocalConfiguration.current.locales[0])),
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
