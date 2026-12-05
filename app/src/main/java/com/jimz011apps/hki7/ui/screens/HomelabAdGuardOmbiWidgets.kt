package com.jimz011apps.hki7.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.HAEntityRegistryEntry
import com.jimz011apps.hki7.data.HKIHomelabWidget
import com.jimz011apps.hki7.data.HomelabPlatform
import com.jimz011apps.hki7.data.findKey
import com.jimz011apps.hki7.data.isUnavailable
import com.jimz011apps.hki7.data.numberValue
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.text.NumberFormat
import java.util.Locale

private val ShieldGreen = Color(0xFF68BC71)
private val BlockRed = Color(0xFFFF453A)

/** Entities of one integration resolved by key, plus their live states. */
private class KeyedEntities(private val ids: Map<String, String>, private val states: Map<String, HAEntity>) {
    operator fun get(key: String): HAEntity? = ids[key]?.let(states::get)
    fun id(key: String): String? = ids[key]
    val isEmpty get() = ids.isEmpty()
}

@Composable
private fun rememberKeyed(
    widget: HKIHomelabWidget,
    viewModel: MainViewModel,
    extraKey: Any? = null,
    resolve: (List<HAEntityRegistryEntry>) -> Map<String, String>
): KeyedEntities {
    val registry = rememberHomelabRegistry(widget, viewModel)
    val ids = remember(registry, extraKey) { resolve(registry) }
    val flow = remember(viewModel, ids) { viewModel.entitiesFor(ids.values) }
    val entities by flow.collectAsState()
    return remember(entities, ids) { KeyedEntities(ids, entities.associateBy { it.entity_id }) }
}

private fun formatCount(value: Double?): String =
    value?.let { NumberFormat.getIntegerInstance(Locale.getDefault()).format(it.toLong()) } ?: "—"

// ─────────────────────────────────────────────────────────────────────────────
// AdGuard Home
// ─────────────────────────────────────────────────────────────────────────────

private val ADGUARD_SENSORS = listOf(
    "dns_queries", "dns_queries_blocked", "dns_queries_blocked_ratio", "parental_control_blocked",
    "safe_browsing_blocked", "safe_searches_enforced", "average_processing_speed", "rules_count"
)
private val ADGUARD_SWITCHES = listOf("protection", "filtering", "safe_browsing", "parental", "safe_search", "query_log")

private fun resolveAdGuard(registry: List<HAEntityRegistryEntry>): Map<String, String> {
    val entries = registry.filter { it.platform == HomelabPlatform.ADGUARD }
    return (ADGUARD_SENSORS.mapNotNull { k -> entries.findKey("sensor", k)?.let { k to it.entity_id } } +
        ADGUARD_SWITCHES.mapNotNull { k -> entries.findKey("switch", k)?.let { "switch_$k" to it.entity_id } } +
        listOfNotNull(entries.firstOrNull { it.entity_id.startsWith("update.") }?.let { "update" to it.entity_id })).toMap()
}

@Composable
internal fun AdGuardHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val appColors = LocalHKIAppColors.current
    val ag = rememberKeyed(widget, viewModel) { resolveAdGuard(it) }
    val actions = rememberHomelabActions(viewModel)
    var showDialog by remember(widget.id) { mutableStateOf(false) }
    val protection = ag["switch_protection"]
    val protectionOn = protection?.state == "on"
    val ratio = ag["dns_queries_blocked_ratio"]?.numberValue

    HomelabCardFrame(
        widget = widget,
        icon = "si:adguard",
        title = stringResource(R.string.homelab_adguard_title),
        status = when {
            ag.isEmpty -> stringResource(R.string.homelab_not_found)
            protection == null || protection.isUnavailable -> stringResource(R.string.homelab_status_offline)
            protectionOn -> stringResource(R.string.homelab_adguard_protected)
            else -> stringResource(R.string.homelab_adguard_unprotected)
        },
        statusColor = if (protectionOn) ShieldGreen else BlockRed,
        onClick = if (isEditMode) null else ({ showDialog = true })
    ) {
        if (ag.isEmpty) {
            HomelabEmptyState("mdi:shield-off", stringResource(R.string.homelab_adguard_none), Modifier.weight(1f))
            return@HomelabCardFrame
        }
        Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            BlockedRing(ratio, Modifier.fillMaxHeight().aspectRatio(1f))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row { HomelabStat(formatCount(ag["dns_queries"]?.numberValue), stringResource(R.string.homelab_adguard_queries), "mdi:dns", MaterialTheme.colorScheme.primary) }
                Row { HomelabStat(formatCount(ag["dns_queries_blocked"]?.numberValue), stringResource(R.string.homelab_adguard_blocked), "mdi:shield-remove", BlockRed) }
            }
            ag.id("switch_protection")?.let { id ->
                androidx.compose.material3.Switch(
                    checked = protectionOn,
                    onCheckedChange = { if (!isEditMode) actions.setSwitch(id, it) },
                    enabled = protection?.isUnavailable == false
                )
            }
        }
    }
    if (showDialog) AdGuardDialog(widget, ag, actions) { showDialog = false }
}

/** Donut of the share of DNS queries blocked, the number AdGuard leads with on its own dashboard. */
@Composable
private fun BlockedRing(ratio: Double?, modifier: Modifier = Modifier) {
    val appColors = LocalHKIAppColors.current
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(4.dp)) {
            val stroke = size.minDimension * 0.11f
            val arcSize = Size(size.minDimension - stroke, size.minDimension - stroke)
            val topLeft = Offset((size.width - arcSize.width) / 2, (size.height - arcSize.height) / 2)
            drawArc(ShieldGreen.copy(alpha = 0.22f), -90f, 360f, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            val sweep = ((ratio ?: 0.0) / 100.0 * 360.0).toFloat().coerceIn(0f, 360f)
            if (sweep > 0f) drawArc(BlockRed, -90f, sweep, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                ratio?.let { String.format(Locale.getDefault(), "%.1f%%", it) } ?: "—",
                color = appColors.onSurface, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold
            )
            Text(stringResource(R.string.homelab_adguard_blocked_short), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun AdGuardDialog(widget: HKIHomelabWidget, ag: KeyedEntities, actions: HomelabActions, onDismiss: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    var tab by remember { mutableStateOf("stats") }
    HomelabDialog(
        title = widget.title ?: stringResource(R.string.homelab_adguard_title),
        icon = "si:adguard",
        tabs = listOf("stats" to stringResource(R.string.homelab_adguard_tab_stats), "controls" to stringResource(R.string.homelab_adguard_tab_controls)),
        selected = tab, onSelect = { tab = it }, onDismiss = onDismiss
    ) {
        if (tab == "stats") {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                BlockedRing(ag["dns_queries_blocked_ratio"]?.numberValue, Modifier.width(150.dp).aspectRatio(1f))
            }
            HomelabRow {
                Row {
                    HomelabStat(formatCount(ag["dns_queries"]?.numberValue), stringResource(R.string.homelab_adguard_queries), "mdi:dns")
                    HomelabStat(formatCount(ag["dns_queries_blocked"]?.numberValue), stringResource(R.string.homelab_adguard_blocked), "mdi:shield-remove", BlockRed)
                }
                Row {
                    HomelabStat(formatCount(ag["safe_browsing_blocked"]?.numberValue), stringResource(R.string.homelab_adguard_safe_browsing_blocked), "mdi:web-cancel")
                    HomelabStat(formatCount(ag["parental_control_blocked"]?.numberValue), stringResource(R.string.homelab_adguard_parental_blocked), "mdi:human-male-child")
                }
                Row {
                    HomelabStat(formatCount(ag["safe_searches_enforced"]?.numberValue), stringResource(R.string.homelab_adguard_safe_search_enforced), "mdi:magnify-scan")
                    HomelabStat(formatCount(ag["rules_count"]?.numberValue), stringResource(R.string.homelab_adguard_rules), "mdi:format-list-checks")
                }
                Row {
                    HomelabStat(
                        ag["average_processing_speed"]?.numberValue?.let { String.format(Locale.getDefault(), "%.1f ms", it) } ?: "—",
                        stringResource(R.string.homelab_adguard_speed), "mdi:timer-outline"
                    )
                    val update = ag["update"]
                    HomelabStat(
                        when (update?.state) { "on" -> stringResource(R.string.homelab_update_available); "off" -> stringResource(R.string.homelab_up_to_date); else -> "—" },
                        stringResource(R.string.homelab_software), "mdi:update"
                    )
                }
            }
        } else {
            val labels = mapOf(
                "protection" to (R.string.homelab_adguard_protection to "mdi:shield-check"),
                "filtering" to (R.string.homelab_adguard_filtering to "mdi:filter"),
                "safe_browsing" to (R.string.homelab_adguard_safe_browsing to "mdi:web-check"),
                "parental" to (R.string.homelab_adguard_parental to "mdi:human-male-child"),
                "safe_search" to (R.string.homelab_adguard_safe_search to "mdi:magnify-scan"),
                "query_log" to (R.string.homelab_adguard_query_log to "mdi:text-box-search")
            )
            val protectionOn = ag["switch_protection"]?.state == "on"
            ADGUARD_SWITCHES.forEach { key ->
                val id = ag.id("switch_$key") ?: return@forEach
                val entity = ag["switch_$key"]
                val (label, icon) = labels.getValue(key)
                HomelabSwitchRow(
                    title = stringResource(label),
                    subtitle = if (key != "protection" && !protectionOn) stringResource(R.string.homelab_adguard_overridden) else null,
                    icon = icon,
                    checked = entity?.state == "on",
                    enabled = entity?.isUnavailable == false
                ) { actions.setSwitch(id, it) }
            }
            Text(stringResource(R.string.homelab_adguard_protection_hint), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Ombi
// ─────────────────────────────────────────────────────────────────────────────

private val OMBI_KEYS = listOf("pending", "approved", "available", "movies", "tv", "music", "declined", "total")

private val OMBI_ALIASES = mapOf(
    "movies" to listOf("movie"), "tv" to listOf("tv"), "music" to listOf("music", "album"),
    "pending" to listOf("pending"), "approved" to listOf("approved"), "available" to listOf("available"),
    "declined" to listOf("declined", "denied"), "total" to listOf("total")
)

/**
 * Ombi is a YAML integration whose sensors ("Movie requests", "Pending requests", …) have no
 * unique id, so they are usually not in the entity registry at all. Match on the entity ids the
 * integration generates, `sensor.ombi_<kind>_requests`, as well as registry entries.
 */
private fun resolveOmbi(registry: List<HAEntityRegistryEntry>, entityIds: List<String>): Map<String, String> {
    val candidates = (registry.filter { it.platform == HomelabPlatform.OMBI && it.entity_id.startsWith("sensor.") }
        .map { it.entity_id } + entityIds).distinct()
    return OMBI_KEYS.mapNotNull { k ->
        val aliases = OMBI_ALIASES[k].orEmpty()
        candidates.firstOrNull { id -> aliases.any { id.substringAfter('.').contains(it) } }?.let { k to it }
    }.toMap()
}

@Composable
internal fun OmbiHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val appColors = LocalHKIAppColors.current
    val ombiFlow = remember(viewModel) { viewModel.entitiesMatching("homelab:ombi") { it.entity_id.startsWith("sensor.ombi") } }
    val ombiStates by ombiFlow.collectAsState()
    val ombiIds = remember(ombiStates.size) { ombiStates.map { it.entity_id }.sorted() }
    val ombi = rememberKeyed(widget, viewModel, ombiIds) { registry -> resolveOmbi(registry, ombiIds) }
    var showDialog by remember(widget.id) { mutableStateOf(false) }
    val pending = ombi["pending"]?.numberValue?.toInt()

    HomelabCardFrame(
        widget = widget,
        icon = "mdi:ticket",
        title = stringResource(R.string.homelab_ombi_title),
        status = when {
            ombi.isEmpty -> stringResource(R.string.homelab_not_found)
            (pending ?: 0) > 0 -> stringResource(R.string.homelab_ombi_pending_count, pending ?: 0)
            else -> stringResource(R.string.homelab_ombi_all_handled)
        },
        statusColor = if ((pending ?: 0) > 0) Color(0xFFFF9F0A) else ShieldGreen,
        onClick = if (isEditMode) null else ({ showDialog = true })
    ) {
        if (ombi.isEmpty) {
            HomelabEmptyState("mdi:ticket-outline", stringResource(R.string.homelab_ombi_none), Modifier.weight(1f))
            return@HomelabCardFrame
        }
        Row(Modifier.fillMaxWidth()) {
            HomelabStat(formatCount(ombi["pending"]?.numberValue), stringResource(R.string.homelab_ombi_pending), "mdi:timer-sand", Color(0xFFFF9F0A), big = true)
            HomelabStat(formatCount(ombi["approved"]?.numberValue), stringResource(R.string.homelab_ombi_approved), "mdi:check-circle", ShieldGreen, big = true)
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth()) {
            HomelabStat(formatCount(ombi["movies"]?.numberValue), stringResource(R.string.homelab_ombi_movies), "mdi:movie-open")
            HomelabStat(formatCount(ombi["tv"]?.numberValue), stringResource(R.string.homelab_ombi_tv), "mdi:television-classic")
            HomelabStat(formatCount(ombi["available"]?.numberValue), stringResource(R.string.homelab_ombi_available), "mdi:play-circle")
        }
        Text(stringResource(R.string.homelab_ombi_tap_to_request), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
    }
    if (showDialog) OmbiDialog(widget, viewModel, ombi) { showDialog = false }
}

@Composable
private fun OmbiDialog(widget: HKIHomelabWidget, viewModel: MainViewModel, ombi: KeyedEntities, onDismiss: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf("request") }
    var type by remember { mutableStateOf("movie") }
    var name by remember { mutableStateOf("") }
    var season by remember { mutableStateOf("latest") }
    var sending by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val sentText = stringResource(R.string.homelab_ombi_sent)
    val failedText = stringResource(R.string.homelab_ombi_failed)

    HomelabDialog(
        title = widget.title ?: stringResource(R.string.homelab_ombi_title),
        icon = "mdi:ticket",
        tabs = listOf("request" to stringResource(R.string.homelab_ombi_tab_request), "stats" to stringResource(R.string.homelab_ombi_tab_stats)),
        selected = tab, onSelect = { tab = it }, onDismiss = onDismiss
    ) {
        if (tab == "stats") {
            HomelabRow {
                listOf(
                    Triple("pending", R.string.homelab_ombi_pending, "mdi:timer-sand"),
                    Triple("approved", R.string.homelab_ombi_approved, "mdi:check-circle"),
                    Triple("available", R.string.homelab_ombi_available, "mdi:play-circle"),
                    Triple("declined", R.string.homelab_ombi_declined, "mdi:close-circle"),
                    Triple("movies", R.string.homelab_ombi_movies, "mdi:movie-open"),
                    Triple("tv", R.string.homelab_ombi_tv, "mdi:television-classic"),
                    Triple("music", R.string.homelab_ombi_music, "mdi:music"),
                    Triple("total", R.string.homelab_ombi_total, "mdi:ticket")
                ).filter { ombi.id(it.first) != null }.chunked(2).forEach { pair ->
                    Row {
                        pair.forEach { (key, label, icon) -> HomelabStat(formatCount(ombi[key]?.numberValue), stringResource(label), icon) }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            return@HomelabDialog
        }
        Text(stringResource(R.string.homelab_ombi_request_intro), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("movie" to R.string.homelab_ombi_type_movie, "tv" to R.string.homelab_ombi_type_tv, "music" to R.string.homelab_ombi_type_music).forEach { (value, label) ->
                FilterChip(selected = type == value, onClick = { type = value; result = null }, label = { Text(stringResource(label)) })
            }
        }
        OutlinedTextField(
            value = name, onValueChange = { name = it; result = null },
            label = { Text(stringResource(if (type == "music") R.string.homelab_ombi_artist else R.string.homelab_ombi_name)) },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        if (type == "tv") {
            Text(stringResource(R.string.homelab_ombi_season), color = appColors.onSurface, style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("first" to R.string.homelab_ombi_season_first, "latest" to R.string.homelab_ombi_season_latest, "all" to R.string.homelab_ombi_season_all).forEach { (value, label) ->
                    FilterChip(selected = season == value, onClick = { season = value }, label = { Text(stringResource(label)) })
                }
            }
        }
        Button(
            onClick = {
                sending = true
                scope.launch {
                    val service = when (type) { "tv" -> "submit_tv_request"; "music" -> "submit_music_request"; else -> "submit_movie_request" }
                    val outcome = runCatching {
                        viewModel.callServiceRawAwait("ombi", service, buildJsonObject {
                            put("name", name.trim())
                            if (type == "tv") put("season", season)
                        })
                    }
                    result = outcome.fold({ true to sentText.format(name.trim()) }, { false to failedText.format(it.message ?: "") })
                    if (outcome.isSuccess) name = ""
                    sending = false
                }
            },
            enabled = name.isNotBlank() && !sending && !ombi.isEmpty,
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(if (sending) R.string.homelab_sending else R.string.homelab_ombi_submit)) }
        result?.let { (ok, message) ->
            Text(message, color = if (ok) ShieldGreen else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Text(stringResource(R.string.homelab_ombi_request_note), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
    }
}
