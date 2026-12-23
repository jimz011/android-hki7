package com.jimz011apps.hki7.ui.screens

import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.UnraidDisk
import com.jimz011apps.hki7.data.UnraidDiskRole
import com.jimz011apps.hki7.data.UnraidServer
import com.jimz011apps.hki7.data.UnraidWorkload
import com.jimz011apps.hki7.data.buildUnraidServer
import com.jimz011apps.hki7.data.attrString
import com.jimz011apps.hki7.data.formatBytes
import com.jimz011apps.hki7.data.formatEta
import com.jimz011apps.hki7.data.formatRate
import com.jimz011apps.hki7.data.isUnavailable
import com.jimz011apps.hki7.data.numberValue
import com.jimz011apps.hki7.data.rateOrNull
import com.jimz011apps.hki7.data.sizeOrNull
import com.jimz011apps.hki7.data.unit
import com.jimz011apps.hki7.data.unraidUsagePercent
import com.jimz011apps.hki7.data.HomelabPlatform
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.components.HKIPage
import com.jimz011apps.hki7.ui.components.LocalMediaPlayerBarInset
import com.jimz011apps.hki7.ui.components.ScrollToTopOnTabReselect
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.components.surfaceGradient
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import java.time.Duration
import java.time.OffsetDateTime
import java.util.Locale
import com.jimz011apps.hki7.ui.components.ModernAlertDialog as AlertDialog

const val UNRAID_PAGE_KEY = "unraid"

private val UnraidOrange = Color(0xFFF15A2C)
private val HealthyGreen = Color(0xFF34C759)
private val WarnAmber = Color(0xFFFF9F0A)
private val HotRed = Color(0xFFFF453A)

internal class UnraidStates(val byId: Map<String, HAEntity>) {
    operator fun get(id: String?): HAEntity? = id?.let(byId::get)
}

private fun usageColor(percent: Double?): Color = when {
    percent == null -> Color.Gray
    percent >= 90 -> HotRed
    percent >= 75 -> WarnAmber
    else -> HealthyGreen
}

private fun tempColor(celsius: Double?): Color = when {
    celsius == null -> Color.Gray
    celsius >= 55 -> HotRed
    celsius >= 45 -> WarnAmber
    else -> HealthyGreen
}

private fun pct(value: Double?) = value?.let { String.format(Locale.getDefault(), "%.0f%%", it) }
private fun temp(entity: HAEntity?) = entity?.numberValue?.let { String.format(Locale.getDefault(), "%.0f%s", it, entity.unit ?: "°C") }
private fun bytes(entity: HAEntity?) = entity?.sizeOrNull()?.let(::formatBytes)

/** Used / free / total space of a disk, share or the array. */
internal data class UnraidSpace(val used: String?, val free: String?, val total: String?) {
    /** "1.2 TB of 4 TB", or "800 GB free" when the total is unknown. */
    @Composable
    fun summary(): String? = when {
        used != null && total != null -> stringResource(R.string.unraid_used_of, used, total)
        free != null -> stringResource(R.string.unraid_free, free)
        else -> used
    }
}

/**
 * Space from the part's own used/free/size sensors where it has them, else from its usage
 * sensor's attributes: domalab's integration puts `used`, `free` and `total` there, already
 * formatted ("1.2 TB"), next to a percentage-only state.
 */
internal fun unraidSpace(metrics: Map<String, String>, states: UnraidStates): UnraidSpace {
    val usage = states[metrics["usage"]]
    fun attr(key: String) = usage?.attrString(key)?.trim()?.takeIf { it.isNotEmpty() }
        ?.let { v -> v.toDoubleOrNull()?.let(::formatBytes) ?: v }
    return UnraidSpace(
        used = bytes(states[metrics["used"]]) ?: attr("used"),
        free = bytes(states[metrics["free"]]) ?: attr("free"),
        total = bytes(states[metrics["size"]]) ?: attr("total") ?: attr("size")
    )
}

private fun uptime(entity: HAEntity?): String? {
    entity ?: return null
    val since = runCatching { OffsetDateTime.parse(entity.state) }.getOrNull()
    val seconds = since?.let { Duration.between(it, OffsetDateTime.now()).seconds }
        ?: entity.numberValue?.let { v -> if (entity.unit == "h") (v * 3600).toLong() else if (entity.unit == "d") (v * 86400).toLong() else v.toLong() }
    return formatEta(seconds)
}

/** A disk is healthy unless its health reading says otherwise (binary problem sensor on, or a non-"passed" text). */
/** An empty slot (see [unraidSlotIsEmpty]), e.g. a second parity slot with no disk in it. */
private fun diskEmptySlot(health: HAEntity?): Boolean = health != null && !health.isUnavailable &&
    com.jimz011apps.hki7.data.unraidSlotIsEmpty(health.state, health.attrString("device"), health.attrString("serial"))

private fun diskProblem(health: HAEntity?): Boolean = when {
    health == null || health.isUnavailable -> false
    diskEmptySlot(health) -> false
    health.entity_id.startsWith("binary_sensor.") -> health.state == "on" && health.attrString("device_class").let { it == null || it == "problem" }
    else -> health.state.lowercase() !in setOf("passed", "ok", "healthy", "good", "pass", "active", "dsk_ok", "disk_ok", "normal")
}

private fun diskSpunDown(spin: HAEntity?): Boolean = spin != null && when {
    spin.entity_id.startsWith("binary_sensor.") -> spin.state == "off"
    else -> spin.state.lowercase() in setOf("standby", "spun_down", "spun down", "idle", "sleeping")
}

@Composable
fun UnraidScreen(viewModel: MainViewModel, onBack: (() -> Unit)? = null) {
    val registry by viewModel.entityRegistry.collectAsState()
    val devices by viewModel.deviceRegistry.collectAsState()
    LaunchedEffect(Unit) { viewModel.fetchRegistries() }

    val namesSnapshot = remember(registry) {
        viewModel.entitiesForNow(registry.filter { it.platform in HomelabPlatform.UNRAID }.map { it.entity_id }).associateBy { it.entity_id }
    }
    val pageConfigs by viewModel.pageConfigsMapping.collectAsState()
    val hidden = pageConfigs[UNRAID_PAGE_KEY]?.hiddenSections.orEmpty()
    val server = remember(registry, devices, namesSnapshot, hidden) { buildUnraidServer(registry, devices, namesSnapshot, hidden) }
    val platforms = remember(registry) { com.jimz011apps.hki7.data.unraidPlatforms(registry) }
    val ids = remember(server) { server.entityIds }
    val flow = remember(viewModel, ids) { viewModel.entitiesFor(ids) }
    val entities by flow.collectAsState()
    val states = remember(entities) { UnraidStates(entities.associateBy { it.entity_id }) }
    val actions = rememberHomelabActions(viewModel)
    // Container and VM services the installed Unraid integration offers (restart, pause …), read
    // once from HA's service list; start/stop fall back to each container's switch.
    val workloadServices = rememberServiceData(key = "unraid-services", every = null, initial = emptyList(), cacheKey = "unraid_services") {
        viewModel.getAutomationActions().filter { it.key.substringBefore('.') in HomelabPlatform.UNRAID }
    }.value
    val entryBySwitch = remember(registry) { registry.filter { it.platform in HomelabPlatform.UNRAID }.associate { it.entity_id to it.config_entry_id } }

    var section by rememberSaveable { mutableStateOf("overview") }
    var openDisk by remember { mutableStateOf<UnraidDisk?>(null) }

    val arrayUsage = unraidUsagePercent(states[server.array["usage"]], states[server.array["used"]], states[server.array["size"]], states[server.array["free"]])
    val subtitle = when {
        server.isEmpty -> stringResource(R.string.unraid_subtitle_empty)
        else -> stringResource(R.string.unraid_subtitle, server.disks.count { it.role != UnraidDiskRole.FLASH }, server.containers.count { states[it.switchId]?.state == "on" })
    }

    HKIPage(
        viewModel = viewModel,
        title = stringResource(R.string.unraid_title),
        subtitle = subtitle,
        pageKey = UNRAID_PAGE_KEY,
        pageSettingsTitle = stringResource(R.string.unraid_page_settings),
        // With several Unraid integrations installed, which of them fill this page.
        visibilityGroups = if (platforms.size < 2) emptyList()
            else platforms.map { com.jimz011apps.hki7.data.unraidPlatformKey(it) to com.jimz011apps.hki7.data.unraidPlatformName(it) },
        showBadgeBar = false,
        onBack = onBack,
        headerBar = if (server.isEmpty) null else ({
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                buildList {
                    add("overview" to (R.string.unraid_section_overview to "mdi:view-dashboard"))
                    if (server.disks.isNotEmpty()) add("disks" to (R.string.unraid_section_disks to "mdi:harddisk"))
                    if (server.shares.isNotEmpty()) add("shares" to (R.string.unraid_section_shares to "mdi:folder-network"))
                    if (server.containers.isNotEmpty()) add("docker" to (R.string.unraid_section_docker to "mdi:docker"))
                    if (server.vms.isNotEmpty()) add("vms" to (R.string.unraid_section_vms to "mdi:monitor-multiple"))
                    add("system" to (R.string.unraid_section_system to "mdi:chip"))
                }.forEach { (key, value) ->
                    FilterChip(
                        selected = section == key,
                        onClick = { section = key },
                        label = { Text(stringResource(value.first)) },
                        leadingIcon = { MdiIcon(value.second, size = 16.dp) }
                    )
                }
            }
        })
    ) { padding ->
        if (server.isEmpty) {
            HomelabEmptyState("si:unraid", stringResource(R.string.unraid_empty), Modifier.fillMaxSize().padding(padding).padding(top = 80.dp))
            return@HKIPage
        }
        val listState = rememberLazyListState()
        ScrollToTopOnTabReselect("unraid") { listState.animateScrollToItem(0) }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp + LocalMediaPlayerBarInset.current),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (section == "overview") {
                item { UnraidHero(server, states, arrayUsage) }
                if (server.parity.isNotEmpty()) item { UnraidParityCard(server, states) }
            }
            if (section == "overview" || section == "disks") {
                server.disks.groupBy { it.role }.forEach { (role, disks) ->
                    item { HomelabSectionLabel(stringResource(roleLabel(role)), disks.size.toString()) }
                    disks.chunked(2).forEach { pair ->
                        item(key = "disks-" + pair.joinToString { it.key }) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { disk -> UnraidDiskTile(disk, states, Modifier.weight(1f)) { openDisk = disk } }
                                if (pair.size == 1) Box(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            if (section == "disks" && server.parity.isNotEmpty()) item { UnraidParityCard(server, states) }
            if ((section == "overview" || section == "shares") && server.shares.isNotEmpty()) {
                item { HomelabSectionLabel(stringResource(R.string.unraid_section_shares), server.shares.size.toString()) }
                item(key = "shares") {
                    HomelabRow {
                        val shown = if (section == "overview") server.shares.take(6) else server.shares
                        shown.forEach { share ->
                            val usage = unraidUsagePercent(states[share.metrics["usage"]], states[share.metrics["used"]], states[share.metrics["size"]], states[share.metrics["free"]])
                            UsageLine("mdi:folder", share.name, usage, unraidSpace(share.metrics, states).summary())
                        }
                        if (section == "overview" && server.shares.size > 6) {
                            TextButton(onClick = { section = "shares" }) { Text(stringResource(R.string.unraid_show_all, server.shares.size)) }
                        }
                    }
                }
            }
            if ((section == "overview" || section == "docker") && server.containers.isNotEmpty()) {
                item {
                    HomelabSectionLabel(
                        stringResource(R.string.unraid_section_docker),
                        pluralStringResource(R.plurals.unraid_running, server.containers.count { states[it.switchId]?.state == "on" }, server.containers.count { states[it.switchId]?.state == "on" }, server.containers.size)
                    )
                }
                item(key = "docker") { WorkloadList(server.containers, states, actions, "mdi:docker", if (section == "overview") 8 else Int.MAX_VALUE, WorkloadKind.CONTAINER, workloadServices, entryBySwitch) { section = "docker" } }
            }
            if ((section == "overview" || section == "vms") && server.vms.isNotEmpty()) {
                item {
                    HomelabSectionLabel(
                        stringResource(R.string.unraid_section_vms),
                        pluralStringResource(R.plurals.unraid_running, server.vms.count { states[it.switchId]?.state == "on" }, server.vms.count { states[it.switchId]?.state == "on" }, server.vms.size)
                    )
                }
                item(key = "vms") { WorkloadList(server.vms, states, actions, "mdi:monitor", Int.MAX_VALUE, WorkloadKind.VM, workloadServices, entryBySwitch) {} }
            }
            if (section == "system") {
                item { UnraidHero(server, states, arrayUsage) }
                if (server.temperatures.isNotEmpty() || server.fans.isNotEmpty()) {
                    item { HomelabSectionLabel(stringResource(R.string.unraid_temperatures)) }
                    item(key = "temps") {
                        HomelabRow {
                            server.temperatures.forEach { id ->
                                val e = states[id]
                                ReadingLine("mdi:thermometer", e?.friendlyName ?: id, temp(e) ?: "—", tempColor(e?.numberValue))
                            }
                            server.fans.forEach { id ->
                                val e = states[id]
                                ReadingLine("mdi:fan", e?.friendlyName ?: id, e?.let { "${it.state}${it.unit?.let { u -> " $u" } ?: ""}" } ?: "—", null)
                            }
                        }
                    }
                }
                if (server.ups.isNotEmpty()) {
                    item { HomelabSectionLabel(stringResource(R.string.unraid_ups)) }
                    item(key = "ups") { HomelabRow { server.ups.forEach { id -> GenericLine(states[id], id, "mdi:battery-charging") } } }
                }
                if (server.network.isNotEmpty()) {
                    item { HomelabSectionLabel(stringResource(R.string.unraid_network)) }
                    item(key = "net") {
                        HomelabRow {
                            server.network.forEach { id ->
                                val e = states[id]
                                val rate = e?.rateOrNull()
                                ReadingLine("mdi:ethernet", e?.friendlyName ?: id, rate?.let(::formatRate) ?: e?.let { "${it.state}${it.unit?.let { u -> " $u" } ?: ""}" } ?: "—", null)
                            }
                        }
                    }
                }
                if (server.buttons.isNotEmpty()) {
                    item { HomelabSectionLabel(stringResource(R.string.unraid_actions)) }
                    item(key = "buttons") {
                        var confirm by remember { mutableStateOf<String?>(null) }
                        HomelabRow {
                            server.buttons.forEach { id ->
                                val e = states[id]
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    HomelabIconBadge(buttonIcon(id), MaterialTheme.colorScheme.primary, 30.dp)
                                    Text(
                                        // "Unraid Check container updates" → "Check container updates": the page already says Unraid.
                                        (e?.friendlyName ?: id).removePrefix("Unraid ").replaceFirstChar { it.uppercase() },
                                        Modifier.weight(1f).padding(start = 10.dp),
                                        color = LocalHKIAppColors.current.onSurface,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                    TextButton(onClick = { confirm = id }, enabled = e?.isUnavailable != true) { Text(stringResource(R.string.unraid_press)) }
                                }
                            }
                        }
                        confirm?.let { id ->
                            AlertDialog(
                                onDismissRequest = { confirm = null },
                                title = { Text(states[id]?.friendlyName ?: id) },
                                text = { Text(stringResource(R.string.unraid_confirm_action)) },
                                confirmButton = { TextButton(onClick = { actions.press(id); confirm = null }) { Text(stringResource(R.string.unraid_press)) } },
                                dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(android.R.string.cancel)) } }
                            )
                        }
                    }
                }
                if (server.other.isNotEmpty()) {
                    item { HomelabSectionLabel(stringResource(R.string.unraid_other)) }
                    item(key = "other") { HomelabRow { server.other.forEach { id -> GenericLine(states[id], id, "mdi:information-outline") } } }
                }
            }
        }
    }

    openDisk?.let { disk -> UnraidDiskDialog(disk, states) { openDisk = null } }
}

private fun buttonIcon(id: String) = when {
    "reboot" in id || "restart" in id -> "mdi:restart"
    "shutdown" in id || "power" in id -> "mdi:power"
    "parity" in id -> "mdi:shield-check"
    "spin" in id -> "mdi:sleep"
    else -> "mdi:gesture-tap-button"
}

private fun roleLabel(role: UnraidDiskRole) = when (role) {
    UnraidDiskRole.PARITY -> R.string.unraid_role_parity
    UnraidDiskRole.DATA -> R.string.unraid_role_data
    UnraidDiskRole.CACHE -> R.string.unraid_role_cache
    UnraidDiskRole.POOL -> R.string.unraid_role_pool
    UnraidDiskRole.FLASH -> R.string.unraid_role_flash
    UnraidDiskRole.OTHER -> R.string.unraid_role_other
}

// ─────────────────────────────────────────────────────────────────────────────
// Hero: a server chassis with drive bays, plus the array ring and CPU/RAM
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun UnraidHero(server: UnraidServer, states: UnraidStates, arrayUsage: Double?) {
    val appColors = LocalHKIAppColors.current
    val status = states[server.system["status"]] ?: states[server.array["state"]]
    val arrayState = states[server.array["state"]]?.state
    val started = arrayState == null || arrayState.lowercase() in setOf("started", "on", "running", "normal")
    val problems = server.disks.count { diskProblem(states[it.metrics["health"]]) }
    val headline = when {
        problems > 0 -> stringResource(R.string.unraid_status_disk_problems, problems)
        !started -> stringResource(R.string.unraid_status_stopped)
        else -> stringResource(R.string.unraid_status_healthy)
    }
    val accent = when {
        problems > 0 -> HotRed
        !started -> WarnAmber
        else -> HealthyGreen
    }
    val cpu = states[server.system["cpu"]]?.numberValue
    val ram = states[server.system["ram"]]?.numberValue
    val cpuTemp = states[server.system["cpu_temp"]]
    Surface(Modifier.fillMaxWidth(), shape = itemCornerShape(), color = Color.Transparent, shadowElevation = 2.dp) {
        Column(Modifier.background(surfaceGradient(appColors.elevated)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                UnraidChassis(
                    bays = server.disks.filter { it.role != UnraidDiskRole.FLASH }.map { disk ->
                        when {
                            diskEmptySlot(states[disk.metrics["health"]]) -> appColors.onMuted.copy(alpha = 0.15f)
                            diskProblem(states[disk.metrics["health"]]) -> HotRed
                            diskSpunDown(states[disk.metrics["spin"]]) -> appColors.onMuted.copy(alpha = 0.5f)
                            else -> HealthyGreen
                        }
                    },
                    size = 92.dp
                )
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.unraid_server_health), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    Text(headline, color = appColors.onSurface, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2)
                    val detail = listOfNotNull(
                        states[server.system["version"]]?.state?.takeIf { it.isNotBlank() && it != "unknown" }?.let { "Unraid $it" },
                        uptime(states[server.system["uptime"]])?.let { stringResource(R.string.unraid_uptime, it) },
                        status?.state?.takeIf { server.system["status"] != null && it != "on" && it != "off" }
                    )
                    if (detail.isNotEmpty()) Text(detail.joinToString(" · "), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(Modifier.padding(top = 6.dp)) { HomelabStatusChip(if (started) stringResource(R.string.unraid_array_started) else stringResource(R.string.unraid_array_stopped), accent) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                UsageRing(arrayUsage, 84.dp, stringResource(R.string.unraid_array))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val space = unraidSpace(server.array, states)
                    val used = space.used
                    val size = space.total
                    val free = space.free
                    if (used != null || free != null) {
                        Text(
                            listOfNotNull(used?.let { u -> size?.let { "$u / $it" } ?: u }, free?.let { stringResource(R.string.unraid_free, it) }).joinToString(" · "),
                            color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (cpu != null) MeterLine(stringResource(R.string.unraid_cpu), cpu, cpuTemp?.let { temp(it) })
                    if (ram != null) MeterLine(stringResource(R.string.unraid_ram), ram, null)
                }
            }
        }
    }
}

@Composable
private fun MeterLine(label: String, percent: Double, trailing: String?) {
    val appColors = LocalHKIAppColors.current
    Column {
        Row {
            Text(label, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            Text(listOfNotNull(pct(percent), trailing).joinToString(" · "), color = appColors.onSurface, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
        }
        HomelabProgressBar((percent / 100).toFloat().coerceIn(0f, 1f), usageColor(percent), Modifier.padding(top = 3.dp))
    }
}

@Composable
private fun UsageRing(percent: Double?, size: Dp, label: String) {
    val appColors = LocalHKIAppColors.current
    val color = usageColor(percent)
    val track = appColors.onMuted.copy(alpha = 0.15f)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = this.size.minDimension * 0.11f
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(track, 135f, 270f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            if (percent != null) drawArc(color, 135f, 270f * (percent / 100).toFloat().coerceIn(0f, 1f), false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(pct(percent) ?: "—", color = appColors.onSurface, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(label, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** A 2U-ish server front: a row of drive bays, each lit by its disk's state. */
@Composable
private fun UnraidChassis(bays: List<Color>, size: Dp) {
    val appColors = LocalHKIAppColors.current
    val body = appColors.onSurface.copy(alpha = 0.12f)
    val bay = appColors.onSurface.copy(alpha = 0.22f)
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val top = h * 0.18f
        val bodyH = h * 0.64f
        drawRoundRect(body, Offset(0f, top), Size(w, bodyH), CornerRadius(w * 0.08f))
        drawRoundRect(UnraidOrange, Offset(w * 0.06f, top + bodyH * 0.1f), Size(w * 0.1f, bodyH * 0.8f), CornerRadius(w * 0.03f))
        val count = bays.size.coerceIn(4, 12)
        val cols = if (count > 6) (count + 1) / 2 else count
        val rows = if (count > 6) 2 else 1
        val areaX = w * 0.2f
        val areaW = w * 0.75f
        val gap = w * 0.02f
        val bayW = (areaW - gap * (cols - 1)) / cols
        val bayH = (bodyH * 0.8f - gap * (rows - 1)) / rows
        for (i in 0 until count) {
            val c = i % cols
            val r = i / cols
            val x = areaX + c * (bayW + gap)
            val y = top + bodyH * 0.1f + r * (bayH + gap)
            drawRoundRect(bay, Offset(x, y), Size(bayW, bayH), CornerRadius(bayW * 0.2f))
            val led = bays.getOrNull(i) ?: Color.Transparent
            drawCircle(led, radius = bayW * 0.18f, center = Offset(x + bayW / 2, y + bayH - bayW * 0.35f))
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Parity
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun UnraidParityCard(server: UnraidServer, states: UnraidStates) {
    val appColors = LocalHKIAppColors.current
    val progress = states[server.parity["progress"]]?.numberValue
    val running = states[server.parity["running"]]?.state == "on" ||
        (progress != null && progress in 0.01..99.99) ||
        states[server.parity["status"]]?.state?.lowercase()?.let { "running" in it || "progress" in it || "checking" in it } == true
    val errors = states[server.parity["errors"]]?.numberValue?.toInt()
    val last = states[server.parity["last"]]
    HomelabRow {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HomelabIconBadge("mdi:shield-check", if (errors != null && errors > 0) HotRed else if (running) MaterialTheme.colorScheme.primary else HealthyGreen)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.unraid_parity), color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                val line = when {
                    running -> stringResource(R.string.unraid_parity_running, pct(progress) ?: "…")
                    last != null && !last.isUnavailable -> stringResource(R.string.unraid_parity_last, lastCheckText(last))
                    else -> states[server.parity["status"]]?.state ?: stringResource(R.string.unraid_parity_idle)
                }
                Text(line, color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
            }
            if (errors != null) HomelabStatusChip(stringResource(R.string.unraid_parity_errors, errors), if (errors > 0) HotRed else HealthyGreen)
        }
        if (running) {
            HomelabProgressBar(progress?.let { (it / 100).toFloat() }, MaterialTheme.colorScheme.primary, Modifier.padding(top = 8.dp))
            val extra = listOfNotNull(
                states[server.parity["speed"]]?.let { it.rateOrNull()?.let(::formatRate) ?: "${it.state} ${it.unit.orEmpty()}".trim() },
                states[server.parity["eta"]]?.let { e -> e.state.takeIf { it.isNotBlank() } }
            )
            if (extra.isNotEmpty()) Text(extra.joinToString(" · "), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

private fun lastCheckText(entity: HAEntity): String {
    val parsed = runCatching { OffsetDateTime.parse(entity.state) }.getOrNull() ?: return entity.state
    val days = Duration.between(parsed, OffsetDateTime.now()).toDays()
    return parsed.toLocalDate().toString() + if (days >= 0) " ($days d)" else ""
}

// ─────────────────────────────────────────────────────────────────────────────
// Disks
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun UnraidDiskTile(disk: UnraidDisk, states: UnraidStates, modifier: Modifier, onClick: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    val usage = unraidUsagePercent(states[disk.metrics["usage"]], states[disk.metrics["used"]], states[disk.metrics["size"]], states[disk.metrics["free"]])
    val t = states[disk.metrics["temperature"]]
    val problem = diskProblem(states[disk.metrics["health"]])
    val empty = diskEmptySlot(states[disk.metrics["health"]])
    val asleep = diskSpunDown(states[disk.metrics["spin"]])
    HomelabRow(modifier, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HomelabIconBadge(
                when (disk.role) {
                    UnraidDiskRole.PARITY -> "mdi:shield-half-full"
                    UnraidDiskRole.CACHE, UnraidDiskRole.POOL -> "mdi:lightning-bolt"
                    UnraidDiskRole.FLASH -> "mdi:usb-flash-drive"
                    else -> "mdi:harddisk"
                },
                if (problem) HotRed else if (asleep || empty) appColors.onMuted else UnraidOrange,
                30.dp
            )
            Column(Modifier.weight(1f)) {
                Text(disk.name, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        problem -> stringResource(R.string.unraid_disk_problem)
                        empty -> stringResource(R.string.unraid_disk_empty_slot)
                        asleep -> stringResource(R.string.unraid_disk_spun_down)
                        else -> temp(t) ?: stringResource(R.string.unraid_disk_active)
                    },
                    color = if (problem) HotRed else if (!asleep && t != null) tempColor(t.numberValue) else appColors.onMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
        if (!empty && (disk.role != UnraidDiskRole.PARITY || usage != null)) {
            HomelabProgressBar(usage?.let { (it / 100).toFloat().coerceIn(0f, 1f) }, usageColor(usage), Modifier.padding(top = 8.dp))
            Text(
                listOfNotNull(pct(usage), unraidSpace(disk.metrics, states).summary()).joinToString(" · ").ifEmpty { "—" },
                color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 3.dp)
            )
        }
    }
}

@Composable
private fun UnraidDiskDialog(disk: UnraidDisk, states: UnraidStates, onDismiss: () -> Unit) {
    var tab by remember { mutableStateOf("info") }
    HomelabDialog(
        title = disk.name,
        icon = "mdi:harddisk",
        tabs = listOf("info" to stringResource(R.string.unraid_disk_details)),
        selected = tab,
        onSelect = { tab = it },
        onDismiss = onDismiss
    ) {
        val usage = unraidUsagePercent(states[disk.metrics["usage"]], states[disk.metrics["used"]], states[disk.metrics["size"]], states[disk.metrics["free"]])
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            UsageRing(usage, 96.dp, stringResource(roleLabel(disk.role)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val space = unraidSpace(disk.metrics, states)
                space.used?.let { ReadingLine("mdi:database", stringResource(R.string.unraid_used), it, null) }
                space.free?.let { ReadingLine("mdi:database-outline", stringResource(R.string.unraid_free_label), it, null) }
                space.total?.let { ReadingLine("mdi:harddisk", stringResource(R.string.unraid_size), it, null) }
            }
        }
        disk.metrics.filterKeys { it !in setOf("usage", "used", "free", "size") }.forEach { (metric, id) ->
            val e = states[id]
            when (metric) {
                "temperature" -> ReadingLine("mdi:thermometer", stringResource(R.string.unraid_temperature), temp(e) ?: "—", tempColor(e?.numberValue))
                "health" -> ReadingLine(
                    "mdi:heart-pulse", stringResource(R.string.unraid_health),
                    when {
                        diskProblem(e) -> stringResource(R.string.unraid_disk_problem)
                        diskEmptySlot(e) -> stringResource(R.string.unraid_disk_empty_slot)
                        else -> stringResource(R.string.unraid_disk_healthy)
                    },
                    when {
                        diskProblem(e) -> HotRed
                        diskEmptySlot(e) -> null
                        else -> HealthyGreen
                    }
                )
                "spin" -> ReadingLine("mdi:sleep", stringResource(R.string.unraid_spin), if (diskSpunDown(e)) stringResource(R.string.unraid_disk_spun_down) else stringResource(R.string.unraid_disk_active), null)
                else -> GenericLine(e, id, "mdi:information-outline")
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Lines
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun UsageLine(icon: String, name: String, percent: Double?, trailing: String?) {
    val appColors = LocalHKIAppColors.current
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MdiIcon(icon, size = 16.dp, tint = appColors.onMuted)
            Text(name, Modifier.weight(1f), color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(pct(percent), trailing).joinToString(" · "), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
        }
        HomelabProgressBar(percent?.let { (it / 100).toFloat().coerceIn(0f, 1f) }, usageColor(percent), Modifier.padding(top = 4.dp, start = 24.dp), height = 4.dp)
    }
}

@Composable
private fun ReadingLine(icon: String, label: String, value: String, color: Color?) {
    val appColors = LocalHKIAppColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MdiIcon(icon, size = 16.dp, tint = appColors.onMuted)
        Text(label, Modifier.weight(1f), color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, color = color ?: appColors.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun GenericLine(entity: HAEntity?, id: String, icon: String) {
    val value = entity?.let { e ->
        e.sizeOrNull()?.takeIf { e.unit?.endsWith("B") == true }?.let(::formatBytes)
            ?: "${e.state}${e.unit?.let { " $it" } ?: ""}"
    } ?: "—"
    ReadingLine(icon, entity?.friendlyName ?: id, value, null)
}

internal enum class WorkloadKind { CONTAINER, VM }

private enum class WorkloadVerb(val icon: String, val label: Int) {
    START("mdi:play", R.string.unraid_action_start),
    STOP("mdi:stop", R.string.unraid_action_stop),
    RESTART("mdi:restart", R.string.unraid_action_restart),
    PAUSE("mdi:pause", R.string.unraid_action_pause),
    RESUME("mdi:play-pause", R.string.unraid_action_resume),
}

/** Which verb an integration service performs on a container or VM, if any ("docker_restart" → RESTART). */
private fun workloadVerb(service: String, kind: WorkloadKind): WorkloadVerb? {
    val s = service.substringAfter('.').lowercase(Locale.ROOT)
    val forKind = when (kind) {
        WorkloadKind.CONTAINER -> "container" in s || "docker" in s
        WorkloadKind.VM -> "vm" in s.split('_') || "virtual" in s || s.startsWith("vm")
    }
    if (!forKind) return null
    return when {
        "restart" in s || "reboot" in s -> WorkloadVerb.RESTART
        "unpause" in s || "resume" in s -> WorkloadVerb.RESUME
        "pause" in s -> WorkloadVerb.PAUSE
        "start" in s -> WorkloadVerb.START
        "stop" in s || "shutdown" in s -> WorkloadVerb.STOP
        else -> null
    }
}

/** What the workload is doing: its own state/status reading when there is one, else its switch. */
private fun workloadState(w: UnraidWorkload, states: UnraidStates): String? {
    val reading = w.metrics.entries.firstOrNull { (k, id) -> (k == "state" || k == "status") && !id.startsWith("button.") }?.let { states[it.value] }
    reading?.state?.takeUnless { reading.isUnavailable }?.let { return it.lowercase(Locale.ROOT) }
    return when (states[w.switchId]?.state) { "on" -> "running"; "off" -> "stopped"; else -> null }
}

@Composable
private fun workloadStateLabel(state: String?): Pair<String, Color> = when {
    state == null -> stringResource(R.string.unraid_state_unknown) to Color(0xFF8E8E93)
    "pause" in state -> stringResource(R.string.unraid_state_paused) to Color(0xFFFF9F0A)
    state == "running" || state == "on" || state == "started" || state == "up" -> stringResource(R.string.unraid_state_running) to Color(0xFF34C759)
    state == "stopped" || state == "off" || state == "exited" || state == "shutoff" || state == "down" -> stringResource(R.string.unraid_state_stopped) to Color(0xFF8E8E93)
    else -> state.replaceFirstChar { it.titlecase(LocalConfiguration.current.locales[0]) } to Color(0xFF0A84FF)
}

@Composable
private fun WorkloadList(
    items: List<UnraidWorkload>,
    states: UnraidStates,
    actions: HomelabActions,
    icon: String,
    limit: Int,
    kind: WorkloadKind,
    services: List<com.jimz011apps.hki7.data.HAActionDefinition>,
    entryBySwitch: Map<String, String?>,
    onShowAll: () -> Unit
) {
    val sorted = items.sortedWith(compareBy({ states[it.switchId]?.state != "on" }, { it.name.lowercase() }))
    val verbServices = remember(services, kind) {
        services.mapNotNull { def -> workloadVerb(def.key, kind)?.let { it to def } }.distinctBy { it.first }.toMap()
    }
    HomelabRow {
        sorted.take(limit).forEach { w ->
            WorkloadRow(w, states, actions, icon, verbServices, entryBySwitch)
        }
        if (items.size > limit) TextButton(onClick = onShowAll) { Text(stringResource(R.string.unraid_show_all, items.size)) }
    }
}

/**
 * A container or VM: its state, readings and a menu of what can be done to it — start and stop
 * through its switch or the integration's services, restart and pause where the integration (or
 * a per-container button) offers them.
 */
@Composable
private fun WorkloadRow(
    w: UnraidWorkload,
    states: UnraidStates,
    actions: HomelabActions,
    icon: String,
    verbServices: Map<WorkloadVerb, com.jimz011apps.hki7.data.HAActionDefinition>,
    entryBySwitch: Map<String, String?>,
) {
    val appColors = LocalHKIAppColors.current
    val sw = states[w.switchId]
    val cpu = w.metrics.entries.firstOrNull { "cpu" in it.key }?.let { states[it.value]?.numberValue }
    val mem = w.metrics.entries.firstOrNull { "mem" in it.key }?.let { states[it.value] }
    val subtitle = listOfNotNull(
        cpu?.let { "CPU ${pct(it)}" },
        mem?.let { m -> m.sizeOrNull()?.takeIf { m.unit?.endsWith("B") == true }?.let(::formatBytes) ?: pct(m.numberValue) }
    ).joinToString(" · ").ifEmpty { null }
    val state = workloadState(w, states)
    val (stateText, stateColor) = workloadStateLabel(state)
    val running = state != null && workloadStateLabel(state).second == Color(0xFF34C759)
    val paused = state?.contains("pause") == true

    // Every verb with a way to do it: a per-container button, the integration's service, or the switch.
    val buttons = w.metrics.filter { it.value.startsWith("button.") }.mapKeys { it.key.removePrefix("button_") }
    val restartScope = rememberCoroutineScope()
    val latestSwitch by rememberUpdatedState(sw)
    fun run(verb: WorkloadVerb) {
        buttons[verb.name.lowercase(Locale.ROOT)]?.let { actions.press(it); return }
        val def = verbServices[verb]
        if (def != null) {
            val identity = sw?.attrString("container_name") ?: sw?.attrString("name") ?: sw?.attrString("vm_name") ?: w.name
            val id = sw?.attrString("container_id") ?: sw?.attrString("id") ?: sw?.attrString("uuid") ?: identity
            val payload = kotlinx.serialization.json.buildJsonObject {
                def.fields.forEach { f ->
                    val k = f.key.lowercase(Locale.ROOT)
                    when {
                        "entry" in k -> w.switchId?.let { entryBySwitch[it] }?.let { put(f.key, kotlinx.serialization.json.JsonPrimitive(it)) }
                        k.endsWith("_id") || k == "id" || "uuid" in k -> put(f.key, kotlinx.serialization.json.JsonPrimitive(id))
                        "container" in k || "vm" in k || k == "name" || "domain" in k -> put(f.key, kotlinx.serialization.json.JsonPrimitive(identity))
                    }
                }
                if (def.supportsTarget && w.switchId != null && def.fields.none { "container" in it.key || "vm" in it.key || it.key == "name" }) {
                    put("entity_id", kotlinx.serialization.json.JsonPrimitive(w.switchId))
                }
            }
            actions.call(def.key.substringBefore('.'), def.key.substringAfter('.'), payload)
            return
        }
        if (w.switchId != null) when (verb) {
            WorkloadVerb.START, WorkloadVerb.RESUME -> actions.setSwitch(w.switchId, true)
            WorkloadVerb.STOP, WorkloadVerb.PAUSE -> actions.setSwitch(w.switchId, false)
            // No restart button or service (the domalab integration only has the switch): turn it
            // off, wait until Unraid reports it stopped, then on again.
            WorkloadVerb.RESTART -> restartScope.launch {
                actions.setSwitch(w.switchId, false)
                kotlinx.coroutines.withTimeoutOrNull(90_000.milliseconds) {
                    while (latestSwitch?.state != "off") kotlinx.coroutines.delay(500.milliseconds)
                }
                kotlinx.coroutines.delay(1_000.milliseconds)
                actions.setSwitch(w.switchId, true)
            }
        }
    }
    val available = WorkloadVerb.entries.filter { verb ->
        val possible = buttons.containsKey(verb.name.lowercase(Locale.ROOT)) || verbServices.containsKey(verb) ||
            (w.switchId != null && (verb == WorkloadVerb.START || verb == WorkloadVerb.STOP || verb == WorkloadVerb.RESTART))
        possible && when (verb) {
            WorkloadVerb.START -> !running && !paused
            WorkloadVerb.STOP -> running || paused
            WorkloadVerb.RESTART -> running
            WorkloadVerb.PAUSE -> running
            WorkloadVerb.RESUME -> paused
        }
    }
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<WorkloadVerb?>(null) }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        HomelabIconBadge(icon, if (running) MaterialTheme.colorScheme.primary else appColors.onMuted, 30.dp)
        Column(Modifier.weight(1f)) {
            Text(w.name, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        HomelabStatusChip(stateText, stateColor)
        Box {
            androidx.compose.material3.IconButton(
                onClick = { menu = true },
                enabled = available.isNotEmpty() && sw?.isUnavailable != true,
                modifier = Modifier.size(32.dp)
            ) { MdiIcon("mdi:dots-vertical", tint = appColors.onMuted, size = 20.dp) }
            androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                available.forEach { verb ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(stringResource(verb.label)) },
                        leadingIcon = { MdiIcon(verb.icon, size = 18.dp) },
                        onClick = {
                            menu = false
                            if (verb == WorkloadVerb.STOP || verb == WorkloadVerb.RESTART) confirm = verb else run(verb)
                        }
                    )
                }
            }
        }
    }
    confirm?.let { verb ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.unraid_action_confirm, stringResource(verb.label), w.name)) },
            confirmButton = { androidx.compose.material3.Button(onClick = { confirm = null; run(verb) }) { Text(stringResource(verb.label)) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.ui_cancel_77dfd21)) } }
        )
    }
}
