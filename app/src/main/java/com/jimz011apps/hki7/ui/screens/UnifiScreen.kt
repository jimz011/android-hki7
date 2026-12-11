package com.jimz011apps.hki7.ui.screens

import kotlin.time.Duration.Companion.milliseconds
import android.content.ClipData
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.UnifiClient
import com.jimz011apps.hki7.data.UnifiDevice
import com.jimz011apps.hki7.data.UnifiDeviceType
import com.jimz011apps.hki7.data.UnifiModel
import com.jimz011apps.hki7.data.UnifiRuleKind
import com.jimz011apps.hki7.data.UnifiWlan
import com.jimz011apps.hki7.data.attrString
import com.jimz011apps.hki7.data.HomelabPlatform
import com.jimz011apps.hki7.data.buildUnifiModel
import com.jimz011apps.hki7.data.formatRate
import com.jimz011apps.hki7.data.isUnavailable
import com.jimz011apps.hki7.data.numberValue
import com.jimz011apps.hki7.data.rateOrNull
import com.jimz011apps.hki7.data.unifiDeviceOnline
import com.jimz011apps.hki7.data.unit
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.components.HKIPage
import com.jimz011apps.hki7.ui.components.LocalMediaPlayerBarInset
import com.jimz011apps.hki7.ui.components.ScrollToTopOnTabReselect
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.components.surfaceGradient
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Duration
import java.time.OffsetDateTime
import java.util.Locale
import com.jimz011apps.hki7.ui.components.ModernAlertDialog as AlertDialog

const val UNIFI_PAGE_KEY = "unifi"

private val OnlineGreen = Color(0xFF34C759)
private val OfflineRed = Color(0xFFFF453A)
internal val UnifiBlue = Color(0xFF006FFF)
private val UpdateAmber = Color(0xFFFF9F0A)

/** Live state lookup shared by everything on the page. */
internal class UnifiStates(val byId: Map<String, HAEntity>) {
    operator fun get(id: String?): HAEntity? = id?.let(byId::get)
}

@Composable
fun UnifiScreen(viewModel: MainViewModel, onBack: (() -> Unit)? = null) {
    val appColors = LocalHKIAppColors.current
    val registry by viewModel.entityRegistry.collectAsState()
    val devices by viewModel.deviceRegistry.collectAsState()
    LaunchedEffect(Unit) { viewModel.fetchRegistries() }

    // Model from the registry; names need states, but only once — they are re-read live below.
    val namesSnapshot = remember(registry) { viewModel.entitiesForNow(registry.filter { it.platform == "unifi" }.map { it.entity_id }).associateBy { it.entity_id } }
    // Which of the installed UniFi integrations the page shows, from its settings.
    val pageConfigs by viewModel.pageConfigsMapping.collectAsState()
    val hidden = pageConfigs[UNIFI_PAGE_KEY]?.hiddenSections.orEmpty()
    val integrations = remember(registry) {
        val platforms = registry.mapTo(HashSet()) { it.platform }
        listOf(HomelabPlatform.UNIFI to "UniFi Network", HomelabPlatform.UNIFI_PROTECT to "UniFi Protect", HomelabPlatform.UNIFI_ACCESS to "UniFi Access")
            .filter { it.first in platforms }
    }
    fun shown(platform: String) = unifiIntegrationKey(platform) !in hidden
    val showNetwork = shown(HomelabPlatform.UNIFI)
    val showProtect = shown(HomelabPlatform.UNIFI_PROTECT)
    val showAccess = shown(HomelabPlatform.UNIFI_ACCESS)
    val model = remember(registry, devices, namesSnapshot, showNetwork) {
        if (showNetwork) buildUnifiModel(registry, devices, namesSnapshot) else buildUnifiModel(emptyList(), emptyList(), emptyMap())
    }
    val access = remember(registry, devices, showAccess) {
        if (showAccess) com.jimz011apps.hki7.data.buildAccessDevices(registry, devices) else emptyList()
    }
    // UniFi Protect, when that integration is installed too: cameras, doorbells and sensors.
    val protectSnapshot = remember(registry) { viewModel.entitiesForNow(registry.filter { it.platform == com.jimz011apps.hki7.data.HomelabPlatform.UNIFI_PROTECT }.map { it.entity_id }).associateBy { it.entity_id } }
    val protect = remember(registry, devices, protectSnapshot, showProtect) {
        com.jimz011apps.hki7.data.buildProtectModel(if (showProtect) registry else emptyList(), devices, protectSnapshot)
    }
    val ids = remember(model, protect, access) { model.entityIds + protect.entityIds + access.flatMap { it.entityIds } }
    val nothing = model.isEmpty && protect.isEmpty && access.isEmpty()
    val flow = remember(viewModel, ids) { viewModel.entitiesFor(ids) }
    val entities by flow.collectAsState()
    val states = remember(entities) { UnifiStates(entities.associateBy { it.entity_id }) }
    val actions = rememberHomelabActions(viewModel)
    val catalog = rememberUnifiCatalog()

    var chosenSection by rememberSaveable { mutableStateOf("overview") }
    val sections = buildSet {
        add("overview")
        if (!model.isEmpty) addAll(listOf("devices", "wifi", "clients", "rules"))
        if (!protect.isEmpty) add("protect")
        if (access.isNotEmpty()) add("access")
    }
    val section = chosenSection.takeIf { it in sections } ?: "overview"
    var query by rememberSaveable { mutableStateOf("") }
    var openDevice by remember { mutableStateOf<UnifiDevice?>(null) }
    var openWlan by remember { mutableStateOf<UnifiWlan?>(null) }
    var openProtect by remember { mutableStateOf<String?>(null) }

    val online = model.devices.count { unifiDeviceOnline(states[it.stateId], states[it.trackerId]) == true }
    val clientsOnline = unifiClientsOnline(model, states)
    val subtitle = if (model.isEmpty) stringResource(R.string.unifi_subtitle_empty)
    else stringResource(R.string.unifi_subtitle, online, model.devices.size, clientsOnline)

    androidx.compose.runtime.CompositionLocalProvider(LocalUnifiCatalog provides catalog) {
    HKIPage(
        viewModel = viewModel,
        title = stringResource(R.string.unifi_title),
        subtitle = subtitle,
        pageKey = UNIFI_PAGE_KEY,
        pageSettingsTitle = stringResource(R.string.unifi_page_settings),
        visibilityGroups = if (integrations.size < 2) emptyList() else integrations.map { (platform, name) -> unifiIntegrationKey(platform) to name },
        showBadgeBar = false,
        onBack = onBack,
        headerBar = if (nothing) null else ({
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "overview" to (R.string.unifi_section_overview to "mdi:view-dashboard"),
                    "devices" to (R.string.unifi_section_devices to "mdi:router-network"),
                    "wifi" to (R.string.unifi_section_wifi to "mdi:wifi"),
                    "clients" to (R.string.unifi_section_clients to "mdi:devices"),
                    "protect" to (R.string.unifi_section_protect to "mdi:cctv"),
                    "access" to (R.string.unifi_section_access to "mdi:door-closed-lock"),
                    "rules" to (R.string.unifi_section_rules to "mdi:shield-lock")
                ).filter { it.first in sections }.forEach { (key, value) ->
                    FilterChip(
                        selected = section == key,
                        onClick = { chosenSection = key },
                        label = { Text(stringResource(value.first)) },
                        leadingIcon = { MdiIcon(value.second, size = 16.dp) }
                    )
                }
            }
        })
    ) { padding ->
        if (nothing) {
            HomelabEmptyState("si:ubiquiti", stringResource(R.string.unifi_empty), Modifier.fillMaxSize().padding(padding).padding(top = 80.dp))
            return@HKIPage
        }
        val listState = rememberLazyListState()
        ScrollToTopOnTabReselect("unifi") { listState.animateScrollToItem(0) }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp + LocalMediaPlayerBarInset.current),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (section == "overview" && !model.isEmpty) item { UnifiHero(model, states) }
            if ((section == "overview" || section == "protect") && !protect.isEmpty) {
                val cameras = protect.cameras
                if (cameras.isNotEmpty()) {
                    item { HomelabSectionLabel(stringResource(R.string.protect_cameras), cameras.size.toString()) }
                    // Two per row, like the Protect app's camera grid.
                    cameras.chunked(2).forEach { pair ->
                        item(key = "cam-" + pair.first().deviceId) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { cam ->
                                    ProtectCameraCard(cam, states, viewModel, Modifier.weight(1f)) { openProtect = cam.deviceId }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
                val others = protect.devices.filter { !it.isCamera }
                if (section == "protect" && others.isNotEmpty()) {
                    item { HomelabSectionLabel(stringResource(R.string.protect_devices), others.size.toString()) }
                    others.forEach { d -> item(key = "pd-" + d.deviceId) { ProtectDeviceRow(d, states) { openProtect = d.deviceId } } }
                }
            }
            if (section == "overview" || section == "access") {
                access.forEach { device ->
                    item(key = "access-" + device.deviceId) {
                        // The system-wide device carries the integration's own name; don't say it twice.
                        HomelabSectionLabel(device.name, if (device.name.contains("access", ignoreCase = true)) null else stringResource(R.string.unifi_section_access))
                        HomelabRow {
                            (device.controlIds + device.readingIds).forEach { id -> AccessRow(id, states[id], device, actions) }
                        }
                    }
                }
            }
            if ((section == "overview" || section == "devices") && model.devices.isNotEmpty()) {
                item { HomelabSectionLabel(stringResource(R.string.unifi_section_devices), model.devices.size.toString()) }
                val disabledCounts = model.devices.filter { it.clientsId == null }.mapNotNull { it.disabledClientsId }
                if (section == "devices" && disabledCounts.isNotEmpty()) {
                    item(key = "dev-counts") {
                        UnifiEnableNote(
                            "mdi:access-point-network",
                            stringResource(R.string.unifi_device_clients_disabled_title),
                            stringResource(R.string.unifi_device_clients_disabled_body),
                            disabledCounts, viewModel
                        )
                    }
                }
                model.devices.forEach { device ->
                    item(key = "dev-" + device.deviceId) { UnifiDeviceCard(device, model, states) { openDevice = device } }
                }
            }
            if ((section == "overview" || section == "wifi") && model.wlans.isNotEmpty()) {
                item { HomelabSectionLabel(stringResource(R.string.unifi_section_wifi), model.wlans.size.toString()) }
                model.wlans.forEach { wlan ->
                    item(key = "wlan-" + wlan.name) { UnifiWlanCard(wlan, states, actions) { openWlan = wlan } }
                }
            }
            if (section == "clients") {
                item {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(stringResource(R.string.unifi_client_search)) },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        singleLine = true, shape = itemCornerShape()
                    )
                }
                val needle = query.trim().lowercase(Locale.getDefault())
                val filtered = model.clients
                    .filter { c ->
                        needle.isEmpty() || listOfNotNull(c.name, states[c.trackerId]?.attrString("ip"), states[c.trackerId]?.attrString("mac"), states[c.trackerId]?.attrString("host_name"), c.manufacturer)
                            .any { it.lowercase(Locale.getDefault()).contains(needle) }
                    }
                    .sortedWith(compareBy({ states[it.trackerId]?.state != "home" }, { it.name.lowercase() }))
                item { HomelabSectionLabel(stringResource(R.string.unifi_section_clients), if (model.clients.isEmpty()) clientsOnline.toString() else pluralStringResource(R.plurals.unifi_clients_online, clientsOnline, clientsOnline, model.clients.size)) }
                if (model.disabledClientTrackerIds.isNotEmpty() && model.clients.isEmpty()) {
                    item {
                        UnifiEnableNote(
                            "mdi:account-off",
                            pluralStringResource(R.plurals.unifi_trackers_disabled_title, model.disabledClientTrackerIds.size, model.disabledClientTrackerIds.size),
                            stringResource(R.string.unifi_trackers_disabled_body),
                            model.disabledClientTrackerIds, viewModel
                        )
                    }
                } else if (filtered.isEmpty()) item { HomelabEmptyState("mdi:devices", stringResource(R.string.unifi_clients_none)) }
                filtered.forEach { client -> item(key = "client-" + client.key) { UnifiClientRow(client, states, actions) } }
            }
            if (section == "overview" && model.clients.isNotEmpty()) {
                item {
                    OutlinedButton(onClick = { chosenSection = "clients" }, modifier = Modifier.fillMaxWidth()) {
                        MdiIcon("mdi:devices", size = 16.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(pluralStringResource(R.plurals.unifi_show_clients, model.clients.size, model.clients.size))
                    }
                }
            }
            if (section == "rules" || (section == "overview" && model.rules.any { it.kind == UnifiRuleKind.NETWORK || it.kind == UnifiRuleKind.VPN })) {
                val visible = if (section == "rules") model.rules else model.rules.filter { it.kind == UnifiRuleKind.NETWORK || it.kind == UnifiRuleKind.VPN }
                if (visible.isEmpty()) item { HomelabEmptyState("mdi:shield-lock", stringResource(R.string.unifi_rules_none)) }
                visible.groupBy { it.kind }.forEach { (kind, rules) ->
                    item { HomelabSectionLabel(unifiRuleKindLabel(kind), rules.size.toString()) }
                    item(key = "rules-$kind") {
                        HomelabRow {
                            rules.forEach { rule ->
                                val entity = states[rule.entityId]
                                if (rule.entityId.startsWith("switch.")) {
                                    HomelabSwitchRow(
                                        title = entity?.friendlyName ?: rule.name ?: rule.entityId,
                                        subtitle = null,
                                        icon = unifiRuleIcon(kind),
                                        checked = entity?.state == "on",
                                        enabled = entity?.isUnavailable == false
                                    ) { actions.setSwitch(rule.entityId, it) }
                                } else {
                                    Text("${entity?.friendlyName ?: rule.entityId}: ${entity?.state ?: "—"}", color = appColors.onSurface, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    openDevice?.let { device ->
        UnifiDeviceDialog(model.devices.firstOrNull { it.deviceId == device.deviceId } ?: device, model, states, actions) { openDevice = null }
    }
    openProtect?.let { id ->
        protect.devices.firstOrNull { it.deviceId == id }?.let { d ->
            ProtectDeviceDialog(d, states, viewModel, actions) { openProtect = null }
        } ?: run { openProtect = null }
    }
    openWlan?.let { wlan -> UnifiWlanDialog(model.wlans.firstOrNull { it.name == wlan.name } ?: wlan, states, viewModel, actions) { openWlan = null } }
    }
}

/** Page-settings visibility key that switches one UniFi integration off. */
private fun unifiIntegrationKey(platform: String) = "integration:$platform"

/** One control or reading of UniFi Access; the switches that act on every door ask first. */
@Composable
private fun AccessRow(id: String, entity: HAEntity?, device: com.jimz011apps.hki7.data.AccessDevice, actions: HomelabActions) {
    if (id !in device.emergencyIds) {
        ProtectControl(id, entity, device.name, actions)
        return
    }
    var confirm by remember { mutableStateOf<Boolean?>(null) }
    val title = protectShortName(entity, id, device.name)
    HomelabSwitchRow(
        title = title, subtitle = null,
        icon = if ("evacuation" in id) "mdi:exit-run" else "mdi:lock-alert",
        checked = entity?.state == "on", enabled = entity?.isUnavailable == false
    ) { confirm = it }
    confirm?.let { on ->
        com.jimz011apps.hki7.ui.components.ModernAlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(if (on) R.string.unifi_access_confirm_on else R.string.unifi_access_confirm_off, title)) },
            text = { Text(stringResource(R.string.unifi_access_confirm_body)) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { confirm = null; actions.setSwitch(id, on) }) {
                    Text(stringResource(android.R.string.ok), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { confirm = null }) { Text(stringResource(android.R.string.cancel)) } }
        )
    }
}

/** Product names and photos from Ubiquiti's catalogue, keyed by normalised model code. */
internal val LocalUnifiCatalog = androidx.compose.runtime.staticCompositionLocalOf<Map<String, com.jimz011apps.hki7.data.UnifiProduct>> { emptyMap() }

@Composable
internal fun rememberUnifiCatalog(): Map<String, com.jimz011apps.hki7.data.UnifiProduct> {
    val context = LocalContext.current
    val catalog by androidx.compose.runtime.produceState(emptyMap()) {
        value = com.jimz011apps.hki7.data.UnifiProductCatalog.load(context)
    }
    return catalog
}

@Composable
internal fun unifiProduct(device: UnifiDevice): com.jimz011apps.hki7.data.UnifiProduct? =
    device.model?.let { LocalUnifiCatalog.current[com.jimz011apps.hki7.data.UnifiProductCatalog.normalize(it)] }

/** The device's product photo when Ubiquiti's catalogue has one, otherwise the drawn art. */
@Composable
internal fun UnifiDeviceVisual(device: UnifiDevice, online: Boolean?, size: Dp, activePorts: Set<Int> = emptySet()) {
    val product = unifiProduct(device)
    if (product?.imageUrl != null) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            AsyncImage(product.imageUrl, product.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    } else {
        UnifiDeviceArt(device.type, online, device.ports.size, size, activePorts)
    }
}

/** Name of the device whose MAC an uplink sensor reports ("Switch Pro 24 PoE" rather than a MAC). */
private fun uplinkName(device: UnifiDevice, model: UnifiModel, states: UnifiStates): String? {
    val mac = states[device.uplinkMacId]?.state?.lowercase(Locale.ROOT)?.takeIf { it.count { c -> c == ':' } == 5 } ?: return null
    return model.devices.firstOrNull { it.mac?.lowercase(Locale.ROOT) == mac }?.name ?: mac.uppercase(Locale.ROOT)
}

/**
 * Clients on the network now. HA leaves UniFi's client trackers disabled unless someone enables
 * them, and then there are no trackers to count; each Wi-Fi network's client sensor still counts
 * its own, so their sum stands in (wired clients have no such sensor).
 */
internal fun unifiClientsOnline(model: UnifiModel, states: UnifiStates): Int {
    val tracked = model.clients.count { states[it.trackerId]?.state == "home" }
    if (model.clients.isNotEmpty()) return tracked
    return model.wlans.sumOf { states[it.clientsId]?.numberValue?.toInt() ?: 0 }
}

/**
 * Entities the UniFi integration creates disabled (client trackers, per-AP client counts), with a
 * button that enables them in HA's entity registry. HA reloads the integration about 30 s later.
 */
@Composable
private fun UnifiEnableNote(icon: String, title: String, body: String, entityIds: List<String>, viewModel: MainViewModel) {
    val appColors = LocalHKIAppColors.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var enabling by remember(entityIds) { mutableStateOf(false) }
    HomelabRow {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HomelabIconBadge(icon, UpdateAmber, 32.dp)
            Column(Modifier.weight(1f)) {
                Text(title, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(if (enabling) stringResource(R.string.unifi_wlan_enabling) else body, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
            }
        }
        OutlinedButton(
            enabled = !enabling,
            onClick = {
                enabling = true
                scope.launch {
                    viewModel.enableEntities(entityIds).onFailure {
                        enabling = false
                        android.widget.Toast.makeText(context, it.message ?: "", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.unifi_enable_in_ha)) }
    }
}

@Composable
private fun unifiRuleKindLabel(kind: UnifiRuleKind): String = stringResource(
    when (kind) {
        UnifiRuleKind.NETWORK -> R.string.unifi_rules_networks
        UnifiRuleKind.VPN -> R.string.unifi_rules_vpn
        UnifiRuleKind.WIFI -> R.string.unifi_section_wifi
        UnifiRuleKind.PORT_FORWARD -> R.string.unifi_rules_port_forwards
        UnifiRuleKind.TRAFFIC_RULE -> R.string.unifi_rules_traffic_rules
        UnifiRuleKind.TRAFFIC_ROUTE -> R.string.unifi_rules_traffic_routes
        UnifiRuleKind.FIREWALL -> R.string.unifi_rules_firewall
        UnifiRuleKind.DPI -> R.string.unifi_rules_dpi
        UnifiRuleKind.OTHER -> R.string.unifi_rules_other
    }
)

private fun unifiRuleIcon(kind: UnifiRuleKind) = when (kind) {
    UnifiRuleKind.NETWORK -> "mdi:lan"
    UnifiRuleKind.VPN -> "mdi:vpn"
    UnifiRuleKind.WIFI -> "mdi:wifi"
    UnifiRuleKind.PORT_FORWARD -> "mdi:arrow-decision"
    UnifiRuleKind.TRAFFIC_RULE -> "mdi:traffic-light"
    UnifiRuleKind.TRAFFIC_ROUTE -> "mdi:routes"
    UnifiRuleKind.FIREWALL -> "mdi:wall-fire"
    UnifiRuleKind.DPI -> "mdi:application-cog"
    UnifiRuleKind.OTHER -> "mdi:toggle-switch"
}

private fun unifiTypeLabelRes(type: UnifiDeviceType) = when (type) {
    UnifiDeviceType.GATEWAY -> R.string.unifi_type_gateway
    UnifiDeviceType.SWITCH -> R.string.unifi_type_switch
    UnifiDeviceType.ACCESS_POINT -> R.string.unifi_type_ap
    UnifiDeviceType.PDU -> R.string.unifi_type_pdu
    UnifiDeviceType.UPS -> R.string.unifi_type_ups
    UnifiDeviceType.CONSOLE -> R.string.unifi_type_console
    UnifiDeviceType.OTHER -> R.string.unifi_type_other
}

/** Time since a timestamp sensor's value ("up 3d 4h"). */
private fun uptimeText(entity: HAEntity?): String? {
    entity ?: return null
    val since = runCatching { OffsetDateTime.parse(entity.state) }.getOrNull()
    val seconds = since?.let { Duration.between(it, OffsetDateTime.now()).seconds } ?: entity.numberValue?.toLong()
    return com.jimz011apps.hki7.data.formatEta(seconds)
}

private fun percentText(entity: HAEntity?): String? = entity?.numberValue?.let { String.format(Locale.getDefault(), "%.0f%%", it) }
private fun tempText(entity: HAEntity?): String? = entity?.numberValue?.let { String.format(Locale.getDefault(), "%.0f%s", it, entity.unit ?: "°") }

// ─────────────────────────────────────────────────────────────────────────────
// Hero
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun UnifiHero(model: UnifiModel, states: UnifiStates) {
    val appColors = LocalHKIAppColors.current
    val gateway = model.devices.firstOrNull { it.type == UnifiDeviceType.GATEWAY }
    val offline = model.devices.filter { unifiDeviceOnline(states[it.stateId], states[it.trackerId]) == false }
    val updates = model.devices.count { states[it.updateId]?.state == "on" }
    val wireless = model.clients.count { states[it.trackerId]?.state == "home" && states[it.trackerId]?.attrString("essid") != null }
    val clientsOnline = unifiClientsOnline(model, states)
    val wlanClients = model.wlans.sumOf { states[it.clientsId]?.numberValue?.toInt() ?: 0 }
    val status = when {
        offline.isNotEmpty() -> stringResource(R.string.unifi_status_offline, offline.size)
        updates > 0 -> stringResource(R.string.unifi_status_updates, updates)
        else -> stringResource(R.string.unifi_status_healthy)
    }
    val accent = when {
        offline.isNotEmpty() -> OfflineRed
        updates > 0 -> UpdateAmber
        else -> OnlineGreen
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = itemCornerShape(),
        color = Color.Transparent,
        shadowElevation = 2.dp
    ) {
        Column(Modifier.background(surfaceGradient(appColors.elevated)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (gateway != null) UnifiDeviceVisual(gateway, offline.isEmpty(), 92.dp)
                else UnifiDeviceArt(UnifiDeviceType.GATEWAY, online = offline.isEmpty(), portCount = 4, size = 92.dp)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.unifi_network_health), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    Text(status, color = appColors.onSurface, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2)
                    gateway?.let { gw ->
                        Text(
                            listOfNotNull(gw.name, unifiProduct(gw)?.name ?: gw.model, gw.firmware?.let { "v$it" }).joinToString(" · "),
                            color = appColors.onMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box(Modifier.size(10.dp).background(accent, CircleShape))
            }
            Row(Modifier.fillMaxWidth()) {
                HomelabStat("${model.devices.size - offline.size}/${model.devices.size}", stringResource(R.string.unifi_stat_devices), "mdi:router-network", UnifiBlue)
                HomelabStat(clientsOnline.toString(), stringResource(R.string.unifi_stat_clients), "mdi:devices", UnifiBlue)
                HomelabStat((if (wlanClients > 0) wlanClients else wireless).toString(), stringResource(R.string.unifi_stat_wifi_clients), "mdi:wifi", UnifiBlue)
                HomelabStat(model.wlans.size.toString(), stringResource(R.string.unifi_stat_networks), "mdi:access-point-network", UnifiBlue)
            }
            // Gateway throughput, when its rx/tx sensors are enabled.
            if (gateway != null && (gateway.rxId != null || gateway.txId != null)) {
                Row(Modifier.fillMaxWidth()) {
                    HomelabStat(formatRate(states[gateway.rxId]?.rateOrNull()), stringResource(R.string.unifi_download), "mdi:arrow-down-bold", OnlineGreen)
                    HomelabStat(formatRate(states[gateway.txId]?.rateOrNull()), stringResource(R.string.unifi_upload), "mdi:arrow-up-bold", UnifiBlue)
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Device art
// ─────────────────────────────────────────────────────────────────────────────

/**
 * A drawing of the device, in UniFi's white-and-light-grey industrial style: the round AP puck
 * with its status ring, a rack switch with its port row, the gateway with its display. The
 * integration carries no product photos, and a drawing that reads as "that's the switch" is
 * what the image is for.
 */
@Composable
internal fun UnifiDeviceArt(type: UnifiDeviceType, online: Boolean?, portCount: Int, size: Dp, activePorts: Set<Int> = emptySet()) {
    val led = when (online) { true -> UnifiBlue; false -> OfflineRed; null -> Color.Gray }
    Canvas(Modifier.size(size)) {
        val body = Color(0xFFF2F3F5)
        val shade = Color(0xFFC9CDD3)
        val edge = Color(0xFFA9AEB6)
        when (type) {
            UnifiDeviceType.ACCESS_POINT -> {
                val r = this.size.minDimension * 0.42f
                val c = center
                drawCircle(Color.Black.copy(alpha = 0.18f), r, c + Offset(0f, r * 0.08f))
                drawCircle(Brush.radialGradient(listOf(Color.White, body, shade), c, r), r, c)
                drawCircle(edge, r, c, style = Stroke(r * 0.03f))
                // Status ring, the AP's signature light.
                drawCircle(led.copy(alpha = 0.25f), r * 0.62f, c, style = Stroke(r * 0.16f))
                drawCircle(led, r * 0.62f, c, style = Stroke(r * 0.06f))
                drawCircle(Color(0xFFE4E6EA), r * 0.24f, c)
            }
            UnifiDeviceType.SWITCH, UnifiDeviceType.PDU -> drawRack(body, shade, edge, led, portCount.coerceIn(5, 48), activePorts, outlets = type == UnifiDeviceType.PDU)
            UnifiDeviceType.UPS -> {
                val w = this.size.width * 0.55f
                val h = this.size.height * 0.85f
                val tl = Offset((this.size.width - w) / 2, (this.size.height - h) / 2)
                drawRoundRect(Color.Black.copy(alpha = 0.15f), tl + Offset(0f, 3f), Size(w, h), CornerRadius(8f))
                drawRoundRect(Brush.verticalGradient(listOf(Color.White, body, shade), tl.y, tl.y + h), tl, Size(w, h), CornerRadius(8f))
                drawRoundRect(Color(0xFF1E2228), tl + Offset(w * 0.18f, h * 0.12f), Size(w * 0.64f, h * 0.2f), CornerRadius(4f))
                drawCircle(led, w * 0.05f, Offset(tl.x + w / 2, tl.y + h * 0.82f))
            }
            else -> {
                // Gateway / console: a squat box with a front display and a light bar.
                val w = this.size.width * 0.9f
                val h = this.size.height * 0.52f
                val tl = Offset((this.size.width - w) / 2, (this.size.height - h) / 2)
                drawRoundRect(Color.Black.copy(alpha = 0.18f), tl + Offset(0f, h * 0.06f), Size(w, h), CornerRadius(h * 0.18f))
                drawRoundRect(Brush.verticalGradient(listOf(Color.White, body, shade), tl.y, tl.y + h), tl, Size(w, h), CornerRadius(h * 0.18f))
                drawRoundRect(edge, tl, Size(w, h), CornerRadius(h * 0.18f), style = Stroke(1.2f))
                drawRoundRect(Color(0xFF15181D), tl + Offset(w * 0.07f, h * 0.22f), Size(w * 0.3f, h * 0.56f), CornerRadius(h * 0.06f))
                drawRect(led.copy(alpha = 0.9f), tl + Offset(w * 0.1f, h * 0.38f), Size(w * 0.12f, h * 0.06f))
                val ports = portCount.coerceIn(3, 8)
                val pw = w * 0.5f / ports
                repeat(ports) { i ->
                    val x = tl.x + w * 0.44f + i * pw
                    drawRoundRect(Color(0xFF2A2E35), Offset(x, tl.y + h * 0.36f), Size(pw * 0.78f, h * 0.3f), CornerRadius(2f))
                }
                drawRect(led, tl + Offset(w * 0.2f, h - h * 0.08f), Size(w * 0.6f, h * 0.035f))
            }
        }
    }
}

private fun DrawScope.drawRack(body: Color, shade: Color, edge: Color, led: Color, ports: Int, active: Set<Int>, outlets: Boolean) {
    val w = size.width * 0.96f
    val h = size.height * 0.34f
    val tl = Offset((size.width - w) / 2, (size.height - h) / 2)
    drawRoundRect(Color.Black.copy(alpha = 0.16f), tl + Offset(0f, h * 0.08f), Size(w, h), CornerRadius(h * 0.12f))
    drawRoundRect(Brush.verticalGradient(listOf(Color.White, body, shade), tl.y, tl.y + h), tl, Size(w, h), CornerRadius(h * 0.12f))
    drawRoundRect(edge, tl, Size(w, h), CornerRadius(h * 0.12f), style = Stroke(1.2f))
    val rows = if (ports > 12) 2 else 1
    val perRow = (ports + rows - 1) / rows
    val area = w * 0.78f
    val pw = area / perRow
    val ph = h * (if (rows == 2) 0.3f else 0.46f)
    repeat(ports) { i ->
        val row = i % rows
        val col = i / rows
        val x = tl.x + w * 0.04f + col * pw
        val y = tl.y + h * 0.16f + row * (ph + h * 0.08f) + if (rows == 1) h * 0.1f else 0f
        if (outlets) {
            drawCircle(Color(0xFF2A2E35), minOf(pw, ph) * 0.38f, Offset(x + pw * 0.4f, y + ph / 2))
        } else {
            drawRoundRect(Color(0xFF2A2E35), Offset(x, y), Size(pw * 0.8f, ph), CornerRadius(1.5f))
            if ((i + 1) in active) drawRect(Color(0xFF34C759), Offset(x + pw * 0.1f, y + ph * 0.08f), Size(pw * 0.2f, ph * 0.18f))
        }
    }
    drawCircle(led, h * 0.08f, Offset(tl.x + w * 0.92f, tl.y + h * 0.5f))
}

// ─────────────────────────────────────────────────────────────────────────────
// Device cards
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun UnifiDeviceCard(device: UnifiDevice, model: UnifiModel, states: UnifiStates, onClick: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    val online = unifiDeviceOnline(states[device.stateId], states[device.trackerId])
    val poweredPorts = device.ports.count { states[it.poeSwitchId]?.state == "on" && (states[it.poePowerId]?.numberValue ?: 1.0) > 0.0 }
    val poePower = device.ports.mapNotNull { states[it.poePowerId]?.numberValue }.takeIf { it.isNotEmpty() }?.sum()
    val uplink = uplinkName(device, model, states)
    Surface(
        modifier = Modifier.fillMaxWidth().clip(itemCornerShape()).clickable(onClick = onClick),
        shape = itemCornerShape(),
        color = Color.Transparent,
        shadowElevation = 2.dp
    ) {
        Row(
            Modifier.background(surfaceGradient(appColors.elevated)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // The product, not its ports: which port is which belongs to the device's own dialog.
            UnifiDeviceVisual(device, online, 64.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(device.name, color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (states[device.updateId]?.state == "on") {
                        Spacer(Modifier.width(6.dp))
                        HomelabStatusChip(stringResource(R.string.homelab_update_available), UpdateAmber)
                    }
                }
                Text(
                    listOfNotNull(stringResource(unifiTypeLabelRes(device.type)), unifiProduct(device)?.name ?: device.model).joinToString(" · "),
                    color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                val links = listOfNotNull(
                    states[device.trackerId]?.attrString("ip"),
                    uplink?.let { stringResource(R.string.unifi_uplink_via, it) },
                    if (device.ports.any { it.poeSwitchId != null }) stringResource(R.string.unifi_poe_summary, poweredPorts, device.ports.count { it.poeSwitchId != null }) +
                        (poePower?.let { String.format(Locale.getDefault(), " · %.1f W", it) } ?: "") else null
                )
                if (links.isNotEmpty()) Text(links.joinToString("  ·  "), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val stats = buildList {
                    states[device.clientsId]?.numberValue?.let { add("mdi:devices" to it.toInt().toString()) }
                    percentText(states[device.cpuId])?.let { add("mdi:chip" to it) }
                    percentText(states[device.memoryId])?.let { add("mdi:memory" to it) }
                    tempText(states[device.temperatureId])?.let { add("mdi:thermometer" to it) }
                    uptimeText(states[device.uptimeId])?.let { add("mdi:timer-outline" to it) }
                }
                if (stats.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        stats.take(4).forEach { (icon, value) ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                MdiIcon(icon, tint = appColors.onMuted, size = 12.dp)
                                Text(value, color = appColors.onSurface, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    }
                }
            }
            Box(Modifier.size(8.dp).background(when (online) { true -> OnlineGreen; false -> OfflineRed; null -> appColors.onMuted }, CircleShape))
        }
    }
}

@Composable
private fun UnifiDeviceDialog(device: UnifiDevice, model: UnifiModel, states: UnifiStates, actions: HomelabActions, onDismiss: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    val online = unifiDeviceOnline(states[device.stateId], states[device.trackerId])
    val uplink = uplinkName(device, model, states)
    // Devices that hang off this one, by their uplink sensors: an AP's or switch's place in the network.
    val downlinks = model.devices.filter { other ->
        other.deviceId != device.deviceId && device.mac != null &&
            states[other.uplinkMacId]?.state?.equals(device.mac, ignoreCase = true) == true
    }
    var tab by remember { mutableStateOf("status") }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    val tabs = buildList {
        add("status" to stringResource(R.string.unifi_tab_status))
        if (device.type == UnifiDeviceType.ACCESS_POINT || device.type == UnifiDeviceType.SWITCH) add("clients" to stringResource(R.string.unifi_stat_clients))
        if (device.ports.isNotEmpty() || device.outlets.isNotEmpty()) add("ports" to stringResource(if (device.outlets.isNotEmpty() && device.ports.isEmpty()) R.string.unifi_tab_outlets else R.string.unifi_tab_ports))
        if (device.otherIds.isNotEmpty()) add("more" to stringResource(R.string.unifi_tab_more))
    }
    HomelabDialog(
        title = device.name,
        icon = "si:ubiquiti",
        tabs = tabs, selected = tab, onSelect = { tab = it }, onDismiss = onDismiss
    ) {
        when (tab) {
            "status" -> {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    UnifiDeviceVisual(device, online, 140.dp)
                }
                Text(
                    listOfNotNull(stringResource(unifiTypeLabelRes(device.type)), unifiProduct(device)?.name ?: device.model, device.firmware?.let { "v$it" }).joinToString(" · "),
                    color = appColors.onMuted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth()
                )
                if (uplink != null || downlinks.isNotEmpty()) {
                    HomelabRow {
                        uplink?.let {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MdiIcon("mdi:arrow-up-thin-circle-outline", tint = appColors.onMuted, size = 16.dp)
                                Text(stringResource(R.string.unifi_uplink_via, it), color = appColors.onSurface, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (downlinks.isNotEmpty()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MdiIcon("mdi:arrow-down-thin-circle-outline", tint = appColors.onMuted, size = 16.dp)
                                Text(
                                    stringResource(R.string.unifi_downlinks, downlinks.joinToString(", ") { it.name }),
                                    color = appColors.onSurface, style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
                HomelabRow {
                    Row {
                        HomelabStat(
                            states[device.stateId]?.state?.replaceFirstChar { it.titlecase() } ?: if (online == true) stringResource(R.string.unifi_online) else "—",
                            stringResource(R.string.unifi_state), "mdi:lan-connect", if (online == true) OnlineGreen else OfflineRed
                        )
                        HomelabStat(uptimeText(states[device.uptimeId]) ?: "—", stringResource(R.string.unifi_uptime), "mdi:timer-outline")
                    }
                    Row {
                        HomelabStat(percentText(states[device.cpuId]) ?: "—", stringResource(R.string.unifi_cpu), "mdi:chip")
                        HomelabStat(percentText(states[device.memoryId]) ?: "—", stringResource(R.string.unifi_memory), "mdi:memory")
                    }
                    Row {
                        HomelabStat(tempText(states[device.temperatureId]) ?: "—", stringResource(R.string.unifi_temperature), "mdi:thermometer")
                        HomelabStat(states[device.clientsId]?.numberValue?.toInt()?.toString() ?: "—", stringResource(R.string.unifi_stat_clients), "mdi:devices")
                    }
                    if (device.rxId != null || device.txId != null) Row {
                        HomelabStat(formatRate(states[device.rxId]?.rateOrNull()), stringResource(R.string.unifi_download), "mdi:arrow-down")
                        HomelabStat(formatRate(states[device.txId]?.rateOrNull()), stringResource(R.string.unifi_upload), "mdi:arrow-up")
                    }
                }
                device.ledLightId?.let { id ->
                    HomelabSwitchRow(stringResource(R.string.unifi_led), null, "mdi:led-on", states[id]?.state == "on", states[id]?.isUnavailable == false) { actions.setSwitch(id, it) }
                }
                val update = states[device.updateId]
                if (update?.state == "on") {
                    HomelabRow {
                        Text(
                            stringResource(R.string.unifi_firmware_available, update.attrString("latest_version") ?: "", update.attrString("installed_version") ?: device.firmware ?: ""),
                            color = appColors.onSurface, style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedButton(onClick = {
                            confirm = (device.name) to { actions.call("update", "install", buildJsonObject { put("entity_id", device.updateId) }) }
                        }) { Text(stringResource(R.string.unifi_install_update)) }
                    }
                }
                device.restartButtonId?.let { id ->
                    OutlinedButton(onClick = { confirm = device.name to { actions.press(id) } }, modifier = Modifier.fillMaxWidth()) {
                        MdiIcon("mdi:restart", size = 16.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.unifi_restart))
                    }
                }
            }
            "ports" -> {
                if (device.ports.isNotEmpty()) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        UnifiDeviceArt(device.type, online, device.ports.size, 180.dp,
                            device.ports.filter { states[it.poeSwitchId]?.state == "on" || (states[it.poePowerId]?.numberValue ?: 0.0) > 0 }.mapNotNull { it.index }.toSet())
                    }
                }
                device.ports.forEach { port ->
                    HomelabRow {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MdiIcon("mdi:ethernet", tint = appColors.onMuted, size = 18.dp)
                            Column(Modifier.weight(1f)) {
                                Text(port.index?.let { stringResource(R.string.unifi_port_n, it) } ?: port.label, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val details = listOfNotNull(
                                    states[port.poePowerId]?.numberValue?.let { String.format(LocalConfiguration.current.locales[0], "%.1f W", it) },
                                    states[port.linkSpeedId]?.numberValue?.let { "${it.toInt()} Mbps" },
                                    states[port.rxId]?.rateOrNull()?.let { "↓ " + formatRate(it) },
                                    states[port.txId]?.rateOrNull()?.let { "↑ " + formatRate(it) }
                                ).joinToString("  ·  ")
                                if (details.isNotEmpty()) Text(details, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                            }
                            port.powerCycleButtonId?.let { id ->
                                TextButton(onClick = { confirm = (states[port.poeSwitchId]?.friendlyName ?: device.name) to { actions.press(id) } }) {
                                    Text(stringResource(R.string.unifi_power_cycle))
                                }
                            }
                            (port.poeSwitchId ?: port.portSwitchId)?.let { id ->
                                Switch(checked = states[id]?.state == "on", onCheckedChange = { actions.setSwitch(id, it) }, enabled = states[id]?.isUnavailable == false)
                            }
                        }
                    }
                }
                device.outlets.forEach { (switchId, powerId) ->
                    val sw = states[switchId]
                    HomelabSwitchRow(
                        title = sw?.friendlyName ?: switchId,
                        subtitle = states[powerId]?.numberValue?.let { String.format(LocalConfiguration.current.locales[0], "%.1f W", it) },
                        icon = "mdi:power-socket-eu",
                        checked = sw?.state == "on",
                        enabled = sw?.isUnavailable == false
                    ) { actions.setSwitch(switchId, it) }
                }
            }
            "clients" -> {
                // Client trackers name the AP a wireless client is on (`ap_mac`), but not the switch
                // a wired one is plugged into: a switch can only show the wired clients overall.
                val wired = device.type != UnifiDeviceType.ACCESS_POINT
                val connected = model.clients.filter { client ->
                    val tracker = states[client.trackerId] ?: return@filter false
                    if (tracker.state != "home") return@filter false
                    val apMac = tracker.attrString("ap_mac")
                    if (wired) apMac.isNullOrBlank() && tracker.attrString("essid").isNullOrBlank()
                    else device.mac != null && apMac.equals(device.mac, ignoreCase = true)
                }.sortedBy { it.name.lowercase() }
                if (wired) Text(stringResource(R.string.unifi_switch_clients_note), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
                when {
                    connected.isNotEmpty() -> connected.forEach { UnifiClientRow(it, states, actions) }
                    model.clients.none { it.trackerId != null } && model.disabledClientTrackerIds.isNotEmpty() ->
                        Text(stringResource(R.string.unifi_device_clients_trackers_off), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
                    else -> Text(stringResource(R.string.unifi_device_no_clients), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
                }
            }
            else -> device.otherIds.forEach { id ->
                val e = states[id] ?: return@forEach
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(e.friendlyName ?: id, color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(e.state, e.unit).joinToString(" "), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    confirm?.let { (target, run) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.unifi_confirm_title)) },
            text = { Text(stringResource(R.string.unifi_confirm_body, target)) },
            confirmButton = { TextButton(onClick = { run(); confirm = null }) { Text(stringResource(R.string.unifi_confirm_ok)) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.ui_cancel_77dfd21)) } }
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Wi-Fi
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun UnifiWlanCard(wlan: UnifiWlan, states: UnifiStates, actions: HomelabActions, onClick: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    val enabled = wlan.switchId?.let { states[it]?.state == "on" }
    HomelabRow(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HomelabIconBadge(if (enabled == false) "mdi:wifi-off" else "mdi:wifi", if (enabled == false) appColors.onMuted else UnifiBlue, 36.dp)
            Column(Modifier.weight(1f)) {
                Text(wlan.name, color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    states[wlan.clientsId]?.numberValue?.toInt()?.let { stringResource(R.string.unifi_wlan_clients, it) }
                        ?: stringResource(if (enabled == false) R.string.unifi_wlan_disabled else R.string.unifi_wlan_enabled),
                    color = appColors.onMuted, style = MaterialTheme.typography.labelSmall
                )
            }
            if (wlan.qrImageId != null) MdiIcon("mdi:qrcode", tint = appColors.onMuted, size = 18.dp)
            wlan.switchId?.let { id ->
                Switch(checked = enabled == true, onCheckedChange = { actions.setSwitch(id, it) }, enabled = states[id]?.isUnavailable == false)
            }
        }
    }
}

@Composable
internal fun UnifiWlanDialog(wlan: UnifiWlan, states: UnifiStates, viewModel: MainViewModel, actions: HomelabActions, onDismiss: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    val currentUrl by viewModel.currentUrl.collectAsState()
    var confirmRegenerate by remember { mutableStateOf(false) }
    var enabling by remember(wlan.disabledQrImageId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    HomelabDialog(
        title = wlan.name, icon = "mdi:wifi", tabs = emptyList(), selected = "", onSelect = {}, onDismiss = onDismiss
    ) {
        val qrId = wlan.qrImageId
        if (qrId != null) {
            // Fetched with the session token: the token inside entity_picture rotates every few
            // minutes, and right after enabling HA needs ~30 s to reload UniFi before there is an
            // image at all, so keep trying for a while.
            val qrEntity = states[qrId]
            val qrBitmap by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, qrId, qrEntity?.state) {
                repeat(24) {
                    val bytes = viewModel.fetchImageEntity(qrId)
                    val bitmap = bytes?.let { runCatching { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
                    if (bitmap != null) { value = bitmap.asImageBitmap(); return@produceState }
                    kotlinx.coroutines.delay(5_000.milliseconds)
                }
            }
            val fallback = qrEntity?.entityPicture?.let { if (it.startsWith("http")) it else currentUrl.trimEnd('/') + it }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Surface(color = Color.White, shape = RoundedCornerShape(16.dp)) {
                    val bitmap = qrBitmap
                    when {
                        bitmap != null -> Image(bitmap, stringResource(R.string.unifi_wlan_qr), Modifier.size(220.dp).padding(12.dp), contentScale = ContentScale.Fit)
                        fallback != null && viewModel.isDemoMode() -> AsyncImage(fallback, stringResource(R.string.unifi_wlan_qr), Modifier.size(220.dp).padding(12.dp), contentScale = ContentScale.Fit)
                        else -> Box(Modifier.size(220.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                androidx.compose.material3.CircularProgressIndicator(color = UnifiBlue, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                                Text(stringResource(R.string.unifi_wlan_qr_loading), color = Color.DarkGray, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 16.dp))
                            }
                        }
                    }
                }
            }
            Text(stringResource(R.string.unifi_wlan_qr_hint), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.fillMaxWidth())
            var disabling by remember(qrId) { mutableStateOf(false) }
            TextButton(
                enabled = !disabling,
                onClick = {
                    disabling = true
                    scope.launch {
                        viewModel.disableEntities(listOfNotNull(qrId, wlan.regenerateButtonId)).onFailure {
                            disabling = false
                            android.widget.Toast.makeText(context, it.message ?: "", android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                MdiIcon("mdi:qrcode-remove", size = 16.dp)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.unifi_wlan_qr_disable))
            }
        } else if (wlan.disabledQrImageId != null) {
            // The integration ships the QR code entity disabled; enabling it reloads UniFi in HA (~30 s).
            HomelabRow {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HomelabIconBadge("mdi:qrcode", UnifiBlue, 36.dp)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.unifi_wlan_qr_enable_title), color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            stringResource(if (enabling) R.string.unifi_wlan_enabling else R.string.unifi_wlan_qr_enable_body),
                            color = appColors.onMuted, style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                OutlinedButton(
                    enabled = !enabling,
                    onClick = {
                        enabling = true
                        scope.launch {
                            viewModel.enableEntities(listOfNotNull(wlan.disabledQrImageId, wlan.disabledRegenerateButtonId)).onFailure {
                                enabling = false
                                android.widget.Toast.makeText(context, it.message ?: "", android.widget.Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    MdiIcon("mdi:qrcode-plus", size = 16.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.unifi_wlan_qr_enable))
                }
            }
        } else {
            Text(stringResource(R.string.unifi_wlan_qr_disabled), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
        }
        HomelabRow {
            Row {
                HomelabStat(states[wlan.clientsId]?.numberValue?.toInt()?.toString() ?: "—", stringResource(R.string.unifi_stat_clients), "mdi:devices")
                HomelabStat(
                    stringResource(if (wlan.switchId != null && states[wlan.switchId]?.state != "on") R.string.unifi_wlan_disabled else R.string.unifi_wlan_enabled),
                    stringResource(R.string.unifi_state), "mdi:wifi"
                )
            }
        }
        wlan.switchId?.let { id ->
            HomelabSwitchRow(stringResource(R.string.unifi_wlan_broadcast), null, "mdi:access-point", states[id]?.state == "on", states[id]?.isUnavailable == false) { actions.setSwitch(id, it) }
        }
        wlan.regenerateButtonId?.let {
            OutlinedButton(onClick = { confirmRegenerate = true }, modifier = Modifier.fillMaxWidth()) {
                MdiIcon("mdi:key-change", size = 16.dp)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.unifi_wlan_regenerate))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { scope.launch { clipboard.setClipEntry(ClipData.newPlainText(wlan.name, wlan.name).toClipEntry()) } }, modifier = Modifier.weight(1f)) {
                MdiIcon("mdi:content-copy", size = 16.dp)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.unifi_wlan_copy_name), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = { val _ = runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } },
                modifier = Modifier.weight(1f)
            ) {
                MdiIcon("mdi:wifi-cog", size = 16.dp)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.unifi_wlan_phone_settings), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (confirmRegenerate) {
        AlertDialog(
            onDismissRequest = { confirmRegenerate = false },
            title = { Text(stringResource(R.string.unifi_wlan_regenerate)) },
            text = { Text(stringResource(R.string.unifi_wlan_regenerate_body, wlan.name)) },
            confirmButton = { TextButton(onClick = { wlan.regenerateButtonId?.let(actions::press); confirmRegenerate = false }) { Text(stringResource(R.string.unifi_confirm_ok)) } },
            dismissButton = { TextButton(onClick = { confirmRegenerate = false }) { Text(stringResource(R.string.ui_cancel_77dfd21)) } }
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Clients
// ─────────────────────────────────────────────────────────────────────────────

@Composable
internal fun UnifiClientRow(client: UnifiClient, states: UnifiStates, actions: HomelabActions) {
    val appColors = LocalHKIAppColors.current
    val tracker = states[client.trackerId]
    val online = tracker?.state == "home"
    val ssid = tracker?.attrString("essid")
    val wired = tracker?.attrString("is_wired")?.toBoolean() ?: (ssid == null && client.linkSpeedId != null)
    HomelabRow {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HomelabIconBadge(if (wired) "mdi:ethernet" else if (ssid != null) "mdi:wifi" else "mdi:devices", if (online) UnifiBlue else appColors.onMuted, 32.dp)
            Column(Modifier.weight(1f)) {
                Text(client.name, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val detail = listOfNotNull(
                    tracker?.attrString("ip"),
                    ssid,
                    states[client.linkSpeedId]?.numberValue?.let { "${it.toInt()} Mbps" },
                    states[client.rxId]?.rateOrNull()?.let { "↓ " + formatRate(it) },
                    states[client.txId]?.rateOrNull()?.let { "↑ " + formatRate(it) },
                    client.manufacturer?.takeIf { it.isNotBlank() && !it.contains("ubiquiti", true) }
                ).joinToString("  ·  ")
                Text(
                    detail.ifEmpty { tracker?.attrString("mac") ?: if (online) stringResource(R.string.unifi_online) else stringResource(R.string.unifi_offline) },
                    color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Box(Modifier.size(8.dp).background(if (online) OnlineGreen else appColors.onMuted.copy(alpha = 0.5f), CircleShape))
            client.blockSwitchId?.let { id ->
                // The integration's block switch is "on" while the client is allowed on the network.
                Switch(checked = states[id]?.state == "on", onCheckedChange = { actions.setSwitch(id, it) }, enabled = states[id]?.isUnavailable == false)
            }
        }
    }
}

