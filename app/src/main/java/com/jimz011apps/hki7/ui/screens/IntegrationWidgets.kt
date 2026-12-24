package com.jimz011apps.hki7.ui.screens

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.HKIHomelabWidget
import com.jimz011apps.hki7.data.IntegrationDevice
import com.jimz011apps.hki7.data.UptimeStatus
import com.jimz011apps.hki7.data.UpsPowerState
import com.jimz011apps.hki7.data.attrString
import com.jimz011apps.hki7.data.formatRuntime
import com.jimz011apps.hki7.data.integrationDevices
import com.jimz011apps.hki7.data.isUnavailable
import com.jimz011apps.hki7.data.numberValue
import com.jimz011apps.hki7.data.runtimeMinutes
import com.jimz011apps.hki7.data.severity
import com.jimz011apps.hki7.data.unit
import com.jimz011apps.hki7.data.upsPowerState
import com.jimz011apps.hki7.data.uptimeStatusOf
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.components.SettingsSubcategory
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.text.NumberFormat
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale

internal val IwGreen = Color(0xFF34C759)
internal val IwRed = Color(0xFFFF453A)
internal val IwAmber = Color(0xFFFF9F0A)
internal val IwBlue = Color(0xFF0A84FF)
internal val IwGrey = Color(0xFF8E8E93)

// ─────────────────────────────────────────────────────────────────────────────
// Shared plumbing
// ─────────────────────────────────────────────────────────────────────────────

/** An integration's devices for a card plus their live states. */
internal class IntegrationData(val devices: List<IntegrationDevice>, private val states: Map<String, HAEntity>) {
    operator fun get(id: String?): HAEntity? = id?.let(states::get)
    fun value(id: String?): Double? = get(id)?.takeUnless { it.isUnavailable }?.numberValue
    val isEmpty get() = devices.isEmpty()
}

@Composable
internal fun rememberIntegrationData(widget: HKIHomelabWidget, viewModel: MainViewModel): IntegrationData {
    val registry = rememberHomelabRegistry(widget, viewModel)
    val deviceRegistry by viewModel.deviceRegistry.collectAsState()
    val platforms = homelabKindPlatforms(widget.kind)
    val devices = remember(registry, deviceRegistry, platforms) { integrationDevices(registry, deviceRegistry, platforms) }
    val ids = remember(devices) { devices.flatMap { it.entityIds } }
    val flow = remember(viewModel, ids) { viewModel.entitiesFor(ids) }
    val entities by flow.collectAsState()
    return remember(devices, entities) { IntegrationData(devices, entities.associateBy { it.entity_id }) }
}

internal fun Map<String, String>.flag(key: String, default: Boolean): Boolean = this[key]?.toBooleanStrictOrNull() ?: default
internal fun Map<String, String>.opt(key: String, default: String): String = this[key]?.takeIf { it.isNotBlank() } ?: default
internal fun Map<String, String>.idSet(key: String): Set<String> = this[key]?.split(',')?.filter { it.isNotBlank() }?.toSet().orEmpty()

internal fun formatNumber(value: Double?, decimals: Int = 0): String =
    value?.let {
        NumberFormat.getNumberInstance(Locale.getDefault()).apply {
            maximumFractionDigits = decimals
            minimumFractionDigits = 0
        }.format(it)
    } ?: "—"

/** Short "3 m", "5 h", "2 d" age of an ISO time, for "last checked" lines. */
internal fun ageOf(iso: String?): String? {
    val millis = iso?.let {
        runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
    } ?: return null
    val minutes = ((System.currentTimeMillis() - millis) / 60_000).coerceAtLeast(0)
    return when {
        minutes < 1 -> "<1 m"
        minutes < 60 -> "$minutes m"
        minutes < 48 * 60 -> "${minutes / 60} h"
        else -> "${minutes / 1440} d"
    }
}

internal fun openUrl(context: android.content.Context, url: String?) {
    if (url.isNullOrBlank()) return
    val _ = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** A row of single-choice chips for a widget option. */
@Composable
internal fun IwOptionChips(label: String, choices: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { (value, text) ->
            FilterChip(selected = selected == value, onClick = { onSelect(value) }, label = { Text(text, maxLines = 1) })
        }
    }
}

/** A switch for a boolean widget option. */
@Composable
internal fun IwOptionToggle(title: String, subtitle: String?, icon: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    HomelabSwitchRow(title = title, subtitle = subtitle, icon = icon, checked = checked, onCheckedChange = onChange)

/** Choose which devices (monitors, repositories) a card shows; none ticked means all. */
@Composable
internal fun IwDeviceSelection(
    title: String,
    devices: List<IntegrationDevice>,
    selected: Set<String>,
    onChange: (Set<String>) -> Unit
) {
    if (devices.size < 2) return
    SettingsSubcategory(title, stringResource(R.string.iw_selection_hint))
    devices.forEach { device ->
        HomelabSwitchRow(
            title = device.name,
            subtitle = com.jimz011apps.hki7.data.homelabPlatformName(device.platform),
            icon = com.jimz011apps.hki7.data.homelabPlatformIcon(device.platform),
            checked = selected.isEmpty() || device.id in selected,
            onCheckedChange = { on ->
                val current = if (selected.isEmpty()) devices.map { it.id }.toSet() else selected
                val next = if (on) current + device.id else current - device.id
                onChange(if (next.size == devices.size) emptySet() else next)
            }
        )
    }
}

/** One device out of several, for cards that show a single one (a repository, a UPS, a console). */
@Composable
internal fun IwDevicePicker(title: String, devices: List<IntegrationDevice>, selected: String?, onSelect: (String) -> Unit) {
    if (devices.size < 2) return
    IwOptionChips(title, devices.map { it.id to it.name }, selected ?: devices.first().id, onSelect)
}

@Composable
internal fun rememberDevicesForOptions(viewModel: MainViewModel, kind: String): List<IntegrationDevice> {
    val registry by viewModel.entityRegistry.collectAsState()
    val deviceRegistry by viewModel.deviceRegistry.collectAsState()
    val platforms = homelabKindPlatforms(kind)
    return remember(registry, deviceRegistry, platforms) { integrationDevices(registry, deviceRegistry, platforms) }
}

@Composable
internal fun IwInfoLine(icon: String, label: String, value: String?, color: Color? = null, onClick: (() -> Unit)? = null) {
    if (value.isNullOrBlank()) return
    val appColors = LocalHKIAppColors.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        MdiIcon(icon, tint = color ?: appColors.onMuted, size = 18.dp)
        Text(label, color = appColors.onMuted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1)
        Text(
            value, color = color ?: appColors.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.weight(1.4f, fill = false)
        )
        if (onClick != null) MdiIcon("mdi:open-in-new", tint = appColors.onMuted, size = 14.dp)
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// GitHub
// ─────────────────────────────────────────────────────────────────────────────

private object Gh {
    const val STARS = "stargazers_count"
    const val WATCHERS = "subscribers_count"
    const val FORKS = "forks_count"
    const val ISSUES = "issues_count"
    const val PULLS = "pulls_count"
    const val MERGED = "merged_pulls_count"
    const val DISCUSSIONS = "discussions_count"
    const val DOWNLOADS = "latest_release_downloads"
    const val RELEASE = "latest_release"
    const val COMMIT = "latest_commit"
    const val ISSUE = "latest_issue"
    const val PULL = "latest_pull_request"
    const val TAG = "latest_tag"
    const val DISCUSSION = "latest_discussion"
}

private fun IntegrationDevice.isGithubRepo() = find("sensor", Gh.STARS) != null || find("sensor", Gh.ISSUES) != null

@Composable
internal fun GithubHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val data = rememberIntegrationData(widget, viewModel)
    val selected = widget.options.idSet("repos")
    val repos = data.devices.filter { it.isGithubRepo() && (selected.isEmpty() || it.id in selected) }
    val layout = widget.options.opt("layout", if (repos.size > 1) "list" else "single")
    var dialog by remember(widget.id) { mutableStateOf<String?>(null) }
    val appColors = LocalHKIAppColors.current
    val totalStars = repos.mapNotNull { data.value(it.find("sensor", Gh.STARS)) }.takeIf { it.isNotEmpty() }?.sum()
    val totalIssues = repos.mapNotNull { data.value(it.find("sensor", Gh.ISSUES)) }.takeIf { it.isNotEmpty() }?.sum()
    val totalPulls = repos.mapNotNull { data.value(it.find("sensor", Gh.PULLS)) }.takeIf { it.isNotEmpty() }?.sum()
    val totalForks = repos.mapNotNull { data.value(it.find("sensor", Gh.FORKS)) }.takeIf { it.isNotEmpty() }?.sum()
    val opts = widget.options
    HomelabCardFrame(
        widget = widget,
        icon = "si:github",
        title = if (repos.size == 1) repos.first().name else stringResource(R.string.iw_github_title),
        status = if (repos.isEmpty()) stringResource(R.string.homelab_not_found) else totalIssues?.let { stringResource(R.string.iw_github_open_issues, formatNumber(it)) },
        statusColor = if ((totalIssues ?: 0.0) > 0) IwAmber else IwGreen,
        onClick = if (isEditMode || repos.isEmpty()) null else ({ dialog = repos.first().id }),
        hero = { square -> HomelabHeroValue(formatNumber(totalStars), stringResource(R.string.iw_github_stars), "mdi:star", IwAmber, square) },
        compactStats = if (repos.isEmpty()) emptyList() else listOfNotNull(
            HomelabCompactStat(formatNumber(totalStars), stringResource(R.string.iw_github_stars), "mdi:star", IwAmber),
            HomelabCompactStat(formatNumber(totalIssues), stringResource(R.string.iw_github_issues), "mdi:alert-circle-outline", IwGreen).takeIf { opts.flag("issues", true) },
            HomelabCompactStat(formatNumber(totalPulls), stringResource(R.string.iw_github_pulls), "mdi:source-pull", IwBlue).takeIf { opts.flag("pulls", true) },
            HomelabCompactStat(formatNumber(totalForks), stringResource(R.string.iw_github_forks), "mdi:source-fork").takeIf { opts.flag("forks", true) }
        )
    ) {
        if (repos.isEmpty()) {
            HomelabEmptyState("si:github", stringResource(R.string.iw_github_none), Modifier.weight(1f))
            return@HomelabCardFrame
        }
        if (layout == "list") {
            HomelabFitColumn(Modifier.fillMaxWidth().weight(1f), spacing = 4.dp) {
                repos.forEach { repo ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = !isEditMode) { dialog = repo.id }.padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MdiIcon("mdi:source-repository", tint = appColors.onMuted, size = 16.dp)
                        Text(repo.name, color = appColors.onSurface, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        GhMini("mdi:star", data.value(repo.find("sensor", Gh.STARS)), IwAmber)
                        if (opts.flag("issues", true)) GhMini("mdi:alert-circle-outline", data.value(repo.find("sensor", Gh.ISSUES)), IwGreen)
                        if (opts.flag("pulls", true)) GhMini("mdi:source-pull", data.value(repo.find("sensor", Gh.PULLS)), IwBlue)
                    }
                }
            }
        } else {
            val repo = repos.first()
            Row(Modifier.fillMaxWidth()) {
                HomelabStat(formatNumber(data.value(repo.find("sensor", Gh.STARS))), stringResource(R.string.iw_github_stars), "mdi:star", IwAmber, big = true)
                if (opts.flag("forks", true)) HomelabStat(formatNumber(data.value(repo.find("sensor", Gh.FORKS))), stringResource(R.string.iw_github_forks), "mdi:source-fork")
                if (opts.flag("issues", true)) HomelabStat(formatNumber(data.value(repo.find("sensor", Gh.ISSUES))), stringResource(R.string.iw_github_issues), "mdi:alert-circle-outline", IwGreen)
                if (opts.flag("pulls", true)) HomelabStat(formatNumber(data.value(repo.find("sensor", Gh.PULLS))), stringResource(R.string.iw_github_pulls), "mdi:source-pull", IwBlue)
                if (opts.flag("watchers", false)) HomelabStat(formatNumber(data.value(repo.find("sensor", Gh.WATCHERS))), stringResource(R.string.iw_github_watchers), "mdi:eye-outline")
            }
            Spacer(Modifier.weight(1f))
            HomelabFitColumn(Modifier.fillMaxWidth(), spacing = 2.dp) {
                if (opts.flag("release", true)) data[repo.find("sensor", Gh.RELEASE)]?.takeUnless { it.isUnavailable }?.let {
                    GhLine("mdi:tag-outline", stringResource(R.string.iw_github_latest_release), it.state)
                }
                if (opts.flag("commit", true)) data[repo.find("sensor", Gh.COMMIT)]?.takeUnless { it.isUnavailable }?.let {
                    GhLine("mdi:source-commit", stringResource(R.string.iw_github_latest_commit), it.state)
                }
            }
        }
    }
    dialog?.let { id -> GithubDialog(widget, repos, data, id) { dialog = null } }
}

@Composable
private fun GhMini(icon: String, value: Double?, color: Color) {
    val appColors = LocalHKIAppColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        MdiIcon(icon, tint = color, size = 13.dp)
        Text(formatNumber(value), color = appColors.onSurface, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun GhLine(icon: String, label: String, value: String) {
    val appColors = LocalHKIAppColors.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        MdiIcon(icon, tint = appColors.onMuted, size = 14.dp)
        Text(label, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
        Text(value, color = appColors.onSurface, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun GithubDialog(widget: HKIHomelabWidget, repos: List<IntegrationDevice>, data: IntegrationData, startId: String, onDismiss: () -> Unit) {
    var tab by remember { mutableStateOf("overview") }
    var repoId by remember { mutableStateOf(startId) }
    val context = LocalContext.current
    val repo = repos.firstOrNull { it.id == repoId } ?: repos.firstOrNull() ?: return
    HomelabDialog(
        title = repo.name,
        icon = "si:github",
        tabs = listOf("overview" to stringResource(R.string.iw_tab_overview), "activity" to stringResource(R.string.iw_tab_activity)),
        selected = tab, onSelect = { tab = it }, onDismiss = onDismiss,
        openLabel = stringResource(R.string.iw_github_open),
        onOpen = repo.configurationUrl?.let { url -> { openUrl(context, url) } }
    ) {
        if (repos.size > 1) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repos.forEach { r -> FilterChip(selected = r.id == repo.id, onClick = { repoId = r.id }, label = { Text(r.name, maxLines = 1) }) }
            }
        }
        if (tab == "overview") {
            HomelabRow {
                Row {
                    HomelabStat(formatNumber(data.value(repo.find("sensor", Gh.STARS))), stringResource(R.string.iw_github_stars), "mdi:star", IwAmber)
                    HomelabStat(formatNumber(data.value(repo.find("sensor", Gh.FORKS))), stringResource(R.string.iw_github_forks), "mdi:source-fork")
                    HomelabStat(formatNumber(data.value(repo.find("sensor", Gh.WATCHERS))), stringResource(R.string.iw_github_watchers), "mdi:eye-outline")
                }
                Row {
                    HomelabStat(formatNumber(data.value(repo.find("sensor", Gh.ISSUES))), stringResource(R.string.iw_github_issues), "mdi:alert-circle-outline", IwGreen)
                    HomelabStat(formatNumber(data.value(repo.find("sensor", Gh.PULLS))), stringResource(R.string.iw_github_pulls), "mdi:source-pull", IwBlue)
                    HomelabStat(formatNumber(data.value(repo.find("sensor", Gh.MERGED))), stringResource(R.string.iw_github_merged), "mdi:source-merge")
                }
                Row {
                    HomelabStat(formatNumber(data.value(repo.find("sensor", Gh.DISCUSSIONS))), stringResource(R.string.iw_github_discussions), "mdi:forum-outline")
                    HomelabStat(formatNumber(data.value(repo.find("sensor", Gh.DOWNLOADS))), stringResource(R.string.iw_github_downloads), "mdi:download")
                    Spacer(Modifier.weight(1f))
                }
            }
        } else {
            listOf(
                Triple(Gh.RELEASE, "mdi:tag-outline", R.string.iw_github_latest_release),
                Triple(Gh.TAG, "mdi:tag-multiple-outline", R.string.iw_github_latest_tag),
                Triple(Gh.COMMIT, "mdi:source-commit", R.string.iw_github_latest_commit),
                Triple(Gh.ISSUE, "mdi:alert-circle-outline", R.string.iw_github_latest_issue),
                Triple(Gh.PULL, "mdi:source-pull", R.string.iw_github_latest_pull),
                Triple(Gh.DISCUSSION, "mdi:forum-outline", R.string.iw_github_latest_discussion),
            ).forEach { (key, icon, label) ->
                val e = data[repo.find("sensor", key)]?.takeUnless { it.isUnavailable } ?: return@forEach
                HomelabRow(onClick = e.attrString("url")?.let { url -> { openUrl(context, url) } }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MdiIcon(icon, tint = MaterialTheme.colorScheme.primary, size = 18.dp)
                        Text(stringResource(label), color = LocalHKIAppColors.current.onMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                        e.attrString("number")?.let { Text("#$it", color = LocalHKIAppColors.current.onMuted, style = MaterialTheme.typography.labelSmall) }
                    }
                    Text(e.state, color = LocalHKIAppColors.current.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun GithubWidgetOptions(viewModel: MainViewModel, options: Map<String, String>, onOptions: (Map<String, String>) -> Unit) {
    val repos = rememberDevicesForOptions(viewModel, com.jimz011apps.hki7.data.HOMELAB_KIND_GITHUB).filter { it.isGithubRepo() }
    IwOptionChips(
        stringResource(R.string.iw_layout),
        listOf("single" to stringResource(R.string.iw_github_layout_single), "list" to stringResource(R.string.iw_github_layout_list)),
        options.opt("layout", if (repos.size > 1) "list" else "single")
    ) { onOptions(options + ("layout" to it)) }
    SettingsSubcategory(stringResource(R.string.iw_shown_title), null)
    listOf(
        Triple("forks", R.string.iw_github_forks, true), Triple("issues", R.string.iw_github_issues, true),
        Triple("pulls", R.string.iw_github_pulls, true), Triple("watchers", R.string.iw_github_watchers, false),
        Triple("release", R.string.iw_github_latest_release, true), Triple("commit", R.string.iw_github_latest_commit, true)
    ).forEach { (key, label, default) ->
        IwOptionToggle(stringResource(label), null, "mdi:check", options.flag(key, default)) { onOptions(options + (key to it.toString())) }
    }
    IwDeviceSelection(stringResource(R.string.iw_github_repos), repos, options.idSet("repos")) { onOptions(options + ("repos" to it.joinToString(","))) }
}

// ─────────────────────────────────────────────────────────────────────────────
// Uptime Kuma / UptimeRobot
// ─────────────────────────────────────────────────────────────────────────────

internal data class UptimeMonitor(
    val device: IntegrationDevice,
    val status: UptimeStatus,
    val responseMs: Double?,
    val certDays: Double?,
    val uptime1d: Double?,
    val uptime30d: Double?,
    val uptime365d: Double?,
    val avgResponse1d: Double?,
    val url: String?,
    val type: String?,
    val pauseSwitch: String?,
    val pauseOn: Boolean?,
    val lastChanged: String?,
) {
    fun uptime(period: String) = when (period) { "1d" -> uptime1d; "30d" -> uptime30d; "365d" -> uptime365d; else -> null }
}

internal fun uptimeMonitors(data: IntegrationData): List<UptimeMonitor> = data.devices.mapNotNull { d ->
    val statusId = d.find("sensor", "status", "monitor_status")
    val connectivity = d.first("binary_sensor")
    if (statusId == null && connectivity == null) return@mapNotNull null
    val statusEntity = data[statusId]
    val sw = d.first("switch")
    UptimeMonitor(
        device = d,
        status = uptimeStatusOf(statusEntity?.state, data[connectivity]?.state),
        responseMs = data.value(d.find("sensor", "response_time")),
        certDays = data.value(d.find("sensor", "cert_days_remaining")),
        uptime1d = data.value(d.find("sensor", "uptime_1d")),
        uptime30d = data.value(d.find("sensor", "uptime_30d")),
        uptime365d = data.value(d.find("sensor", "uptime_365d")),
        avgResponse1d = data.value(d.find("sensor", "avg_response_time_1d")),
        url = data[d.find("sensor", "url")]?.state?.takeIf { it.startsWith("http") } ?: data[d.find("sensor", "hostname")]?.state?.takeUnless { it == "unknown" || it == "unavailable" }
            ?: statusEntity?.attrString("url") ?: data[connectivity]?.attrString("url"),
        type = data[d.find("sensor", "type")]?.state?.takeUnless { it == "unknown" || it == "unavailable" } ?: data[connectivity]?.attrString("type"),
        pauseSwitch = sw,
        pauseOn = data[sw]?.state?.let { it == "on" },
        lastChanged = (statusEntity ?: data[connectivity])?.last_changed
    )
}

internal fun uptimeColor(status: UptimeStatus) = when (status) {
    UptimeStatus.UP -> IwGreen
    UptimeStatus.DOWN -> IwRed
    UptimeStatus.PENDING -> IwAmber
    UptimeStatus.MAINTENANCE -> IwBlue
    UptimeStatus.PAUSED, UptimeStatus.UNKNOWN -> IwGrey
}

@Composable
internal fun uptimeLabel(status: UptimeStatus) = stringResource(
    when (status) {
        UptimeStatus.UP -> R.string.iw_uptime_up
        UptimeStatus.DOWN -> R.string.iw_uptime_down
        UptimeStatus.PENDING -> R.string.iw_uptime_pending
        UptimeStatus.MAINTENANCE -> R.string.iw_uptime_maintenance
        UptimeStatus.PAUSED -> R.string.iw_uptime_paused
        UptimeStatus.UNKNOWN -> R.string.iw_uptime_unknown
    }
)

private fun List<UptimeMonitor>.sortedFor(sort: String) = when (sort) {
    "name" -> sortedBy { it.device.name.lowercase(Locale.ROOT) }
    "response" -> sortedByDescending { it.responseMs ?: -1.0 }
    else -> sortedWith(compareBy<UptimeMonitor> { it.status.severity() }.thenBy { it.device.name.lowercase(Locale.ROOT) })
}

@Composable
internal fun UptimeHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val data = rememberIntegrationData(widget, viewModel)
    val opts = widget.options
    val selected = opts.idSet("monitors")
    val all = remember(data, selected) { uptimeMonitors(data).filter { selected.isEmpty() || it.device.id in selected } }
    val shown = (if (opts.opt("filter", "all") == "problems") all.filter { it.status != UptimeStatus.UP && it.status != UptimeStatus.PAUSED } else all)
        .sortedFor(opts.opt("sort", "status"))
    val down = all.count { it.status == UptimeStatus.DOWN }
    val up = all.count { it.status == UptimeStatus.UP }
    val period = opts.opt("uptime", "30d")
    var dialog by remember(widget.id) { mutableStateOf(false) }
    val appColors = LocalHKIAppColors.current
    HomelabCardFrame(
        widget = widget,
        icon = if (all.any { it.device.platform == com.jimz011apps.hki7.data.IntegrationPlatform.UPTIME_KUMA }) "si:uptimekuma" else "mdi:robot-outline",
        title = stringResource(R.string.iw_uptime_title),
        status = when {
            all.isEmpty() -> stringResource(R.string.homelab_not_found)
            down > 0 -> stringResource(R.string.iw_uptime_n_down, down)
            else -> stringResource(R.string.iw_uptime_all_up)
        },
        statusColor = if (down > 0) IwRed else IwGreen,
        onClick = if (isEditMode || all.isEmpty()) null else ({ dialog = true }),
        hero = { square -> HomelabHeroValue("$up/${all.size}", stringResource(R.string.iw_uptime_up), if (down > 0) "mdi:alert-circle" else "mdi:check-circle", if (down > 0) IwRed else IwGreen, square) },
        compactStats = if (all.isEmpty()) emptyList() else listOf(
            HomelabCompactStat("$up", stringResource(R.string.iw_uptime_up), "mdi:check-circle", IwGreen),
            HomelabCompactStat("$down", stringResource(R.string.iw_uptime_down), "mdi:alert-circle", if (down > 0) IwRed else IwGrey),
            HomelabCompactStat(
                all.mapNotNull { it.responseMs }.takeIf { it.isNotEmpty() }?.average()?.let { "${formatNumber(it, 0)} ms" } ?: "—",
                stringResource(R.string.iw_uptime_avg_response), "mdi:timer-outline", IwBlue
            ),
            HomelabCompactStat(
                all.mapNotNull { if (period == "1d") it.uptime1d else if (period == "365d") it.uptime365d else it.uptime30d }
                    .takeIf { it.isNotEmpty() }?.average()?.let { "${formatNumber(it, 1)}%" } ?: "—",
                stringResource(R.string.iw_uptime_ratio), "mdi:chart-line", IwAmber
            )
        )
    ) {
        if (all.isEmpty()) {
            HomelabEmptyState("mdi:heart-pulse", stringResource(R.string.iw_uptime_none), Modifier.weight(1f))
            return@HomelabCardFrame
        }
        when (opts.opt("layout", "list")) {
            "summary" -> Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                HomelabStat(up.toString(), stringResource(R.string.iw_uptime_up), "mdi:check-circle", IwGreen, big = true)
                HomelabStat(down.toString(), stringResource(R.string.iw_uptime_down), "mdi:close-circle", IwRed, big = true)
                HomelabStat(all.count { it.status == UptimeStatus.PAUSED || it.status == UptimeStatus.MAINTENANCE }.toString(), stringResource(R.string.iw_uptime_paused), "mdi:pause-circle", IwGrey, big = true)
                val avg = all.mapNotNull { it.uptime(period) }.takeIf { it.isNotEmpty() }?.average()
                if (period != "off") HomelabStat(avg?.let { formatNumber(it, 2) + "%" } ?: "—", stringResource(R.string.iw_uptime_average, period), "mdi:chart-line", IwBlue, big = true)
            }
            "grid" -> {
                if (shown.isEmpty()) {
                    HomelabEmptyState("mdi:check-all", stringResource(R.string.iw_uptime_no_problems), Modifier.weight(1f))
                } else {
                    // Tiles fill the card in rows of four; extra monitors wait for the dialog.
                    val rows = shown.chunked(4)
                    HomelabFitColumn(Modifier.fillMaxWidth().weight(1f), spacing = 6.dp) {
                        rows.forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                row.forEach { m ->
                                    Box(
                                        Modifier.weight(1f).height(34.dp).clip(RoundedCornerShape(8.dp)).background(uptimeColor(m.status).copy(alpha = 0.22f)).padding(horizontal = 6.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Box(Modifier.size(7.dp).background(uptimeColor(m.status), CircleShape))
                                            Text(m.device.name, color = appColors.onSurface, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
            else -> {
                if (shown.isEmpty()) {
                    HomelabEmptyState("mdi:check-all", stringResource(R.string.iw_uptime_no_problems), Modifier.weight(1f))
                } else {
                    HomelabFitColumn(Modifier.fillMaxWidth().weight(1f), spacing = 3.dp) {
                        shown.forEach { m -> UptimeRow(m, opts, period) }
                    }
                }
            }
        }
    }
    if (dialog) UptimeDialog(widget, all, viewModel) { dialog = false }
}

@Composable
private fun UptimeRow(m: UptimeMonitor, opts: Map<String, String>, period: String) {
    val appColors = LocalHKIAppColors.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(8.dp).background(uptimeColor(m.status), CircleShape))
        Text(m.device.name, color = appColors.onSurface, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (opts.flag("cert", false)) m.certDays?.let {
            Text(stringResource(R.string.iw_uptime_cert_days, it.toInt()), color = if (it < 14) IwAmber else appColors.onMuted, style = MaterialTheme.typography.labelSmall)
        }
        if (opts.flag("response", true)) m.responseMs?.let {
            Text("${formatNumber(it)} ms", color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
        }
        if (period != "off") m.uptime(period)?.let {
            Text(formatNumber(it, 2) + "%", color = if (it < 99) IwAmber else appColors.onMuted, style = MaterialTheme.typography.labelSmall)
        }
        if (m.status != UptimeStatus.UP) Text(uptimeLabel(m.status), color = uptimeColor(m.status), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun UptimeDialog(widget: HKIHomelabWidget, monitors: List<UptimeMonitor>, viewModel: MainViewModel, onDismiss: () -> Unit) {
    var tab by remember { mutableStateOf("all") }
    var open by remember { mutableStateOf<String?>(null) }
    val actions = rememberHomelabActions(viewModel)
    val context = LocalContext.current
    val appColors = LocalHKIAppColors.current
    HomelabDialog(
        title = widget.title ?: stringResource(R.string.iw_uptime_title),
        icon = "mdi:heart-pulse",
        tabs = listOf("all" to stringResource(R.string.iw_uptime_tab_all), "problems" to stringResource(R.string.iw_uptime_tab_problems)),
        selected = tab, onSelect = { tab = it }, onDismiss = onDismiss
    ) {
        val list = (if (tab == "problems") monitors.filter { it.status != UptimeStatus.UP } else monitors).sortedFor("status")
        if (list.isEmpty()) HomelabEmptyState("mdi:check-all", stringResource(R.string.iw_uptime_no_problems))
        list.forEach { m ->
            HomelabRow(onClick = { open = if (open == m.device.id) null else m.device.id }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(10.dp).background(uptimeColor(m.status), CircleShape))
                    Column(Modifier.weight(1f)) {
                        Text(m.device.name, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(uptimeLabel(m.status), m.responseMs?.let { "${formatNumber(it)} ms" }, ageOf(m.lastChanged)?.let { stringResource(R.string.iw_since, it) }).joinToString(" · "),
                            color = appColors.onMuted, style = MaterialTheme.typography.labelSmall
                        )
                    }
                    m.uptime30d?.let { Text(formatNumber(it, 2) + "%", color = appColors.onSurface, style = MaterialTheme.typography.labelLarge) }
                }
                if (open == m.device.id) {
                    IwInfoLine("mdi:web", stringResource(R.string.iw_uptime_url), m.url, onClick = m.url?.takeIf { it.startsWith("http") }?.let { u -> { openUrl(context, u) } })
                    IwInfoLine("mdi:shape-outline", stringResource(R.string.iw_uptime_type), m.type)
                    IwInfoLine("mdi:timer-outline", stringResource(R.string.iw_uptime_avg_response), m.avgResponse1d?.let { "${formatNumber(it)} ms" })
                    IwInfoLine("mdi:calendar-today", stringResource(R.string.iw_uptime_ratio, "24 h"), m.uptime1d?.let { formatNumber(it, 2) + "%" })
                    IwInfoLine("mdi:calendar-month", stringResource(R.string.iw_uptime_ratio, "30 d"), m.uptime30d?.let { formatNumber(it, 2) + "%" })
                    IwInfoLine("mdi:calendar", stringResource(R.string.iw_uptime_ratio, "365 d"), m.uptime365d?.let { formatNumber(it, 2) + "%" })
                    IwInfoLine("mdi:certificate-outline", stringResource(R.string.iw_uptime_cert), m.certDays?.let { stringResource(R.string.iw_uptime_cert_days, it.toInt()) }, if ((m.certDays ?: 99.0) < 14) IwAmber else null)
                    if (m.pauseSwitch != null) {
                        HomelabSwitchRow(
                            title = stringResource(R.string.iw_uptime_monitoring),
                            subtitle = null,
                            icon = "mdi:pause-circle-outline",
                            checked = m.pauseOn == true
                        ) { actions.setSwitch(m.pauseSwitch, it) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun UptimeWidgetOptions(viewModel: MainViewModel, options: Map<String, String>, onOptions: (Map<String, String>) -> Unit) {
    val monitors = rememberDevicesForOptions(viewModel, com.jimz011apps.hki7.data.HOMELAB_KIND_UPTIME)
        .filter { it.find("sensor", "status", "monitor_status") != null || it.has("binary_sensor") }
    IwOptionChips(
        stringResource(R.string.iw_layout),
        listOf("list" to stringResource(R.string.iw_uptime_layout_list), "grid" to stringResource(R.string.iw_uptime_layout_grid), "summary" to stringResource(R.string.iw_uptime_layout_summary)),
        options.opt("layout", "list")
    ) { onOptions(options + ("layout" to it)) }
    IwOptionChips(
        stringResource(R.string.iw_uptime_show),
        listOf("all" to stringResource(R.string.iw_uptime_tab_all), "problems" to stringResource(R.string.iw_uptime_only_problems)),
        options.opt("filter", "all")
    ) { onOptions(options + ("filter" to it)) }
    IwOptionChips(
        stringResource(R.string.iw_sort),
        listOf("status" to stringResource(R.string.iw_uptime_sort_status), "name" to stringResource(R.string.iw_sort_name), "response" to stringResource(R.string.iw_uptime_sort_response)),
        options.opt("sort", "status")
    ) { onOptions(options + ("sort" to it)) }
    IwOptionChips(
        stringResource(R.string.iw_uptime_period),
        listOf("1d" to "24 h", "30d" to "30 d", "365d" to "365 d", "off" to stringResource(R.string.iw_off)),
        options.opt("uptime", "30d")
    ) { onOptions(options + ("uptime" to it)) }
    IwOptionToggle(stringResource(R.string.iw_uptime_show_response), null, "mdi:timer-outline", options.flag("response", true)) { onOptions(options + ("response" to it.toString())) }
    IwOptionToggle(stringResource(R.string.iw_uptime_show_cert), stringResource(R.string.iw_uptime_show_cert_hint), "mdi:certificate-outline", options.flag("cert", false)) { onOptions(options + ("cert" to it.toString())) }
    IwDeviceSelection(stringResource(R.string.iw_uptime_monitors), monitors, options.idSet("monitors")) { onOptions(options + ("monitors" to it.joinToString(","))) }
}

// ─────────────────────────────────────────────────────────────────────────────
// Speedtest.net
// ─────────────────────────────────────────────────────────────────────────────

@Composable
internal fun SpeedtestHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val data = rememberIntegrationData(widget, viewModel)
    val device = data.devices.firstOrNull { it.find("sensor", "download") != null }
    val downloadId = device?.find("sensor", "download")
    val uploadId = device?.find("sensor", "upload")
    val pingId = device?.find("sensor", "ping")
    val download = data[downloadId]
    val actions = rememberHomelabActions(viewModel)
    var dialog by remember(widget.id) { mutableStateOf(false) }
    val appColors = LocalHKIAppColors.current
    val maxScale = widget.options.opt("scale", "1000").toDoubleOrNull() ?: 1000.0
    val run = rememberSpeedtestRun(widget.id, viewModel, listOfNotNull(downloadId, uploadId, pingId), download?.last_updated)
    val runTest = { run.start() }
    HomelabCardFrame(
        widget = widget,
        icon = "si:speedtest",
        title = stringResource(R.string.iw_speedtest_title),
        status = when {
            device == null -> stringResource(R.string.homelab_not_found)
            run.running -> stringResource(R.string.iw_speedtest_testing_seconds, run.elapsed)
            download == null || download.isUnavailable -> stringResource(R.string.homelab_status_offline)
            else -> ageOf(download.last_updated)?.let { stringResource(R.string.iw_ago, it) }
        },
        statusColor = if (run.running) IwBlue else if (download == null || download.isUnavailable) IwGrey else IwGreen,
        onClick = if (isEditMode || device == null) null else ({ dialog = true }),
        hero = { square ->
            if (run.running) SpeedtestRunningHero(run.elapsed, square)
            else HomelabHeroValue(formatNumber(data.value(downloadId), 0), download?.unit ?: "Mbit/s", "mdi:download", IwBlue, square)
        },
        compactStats = if (device == null) emptyList() else listOf(
            HomelabCompactStat(if (run.running) "…" else "${formatNumber(data.value(downloadId), 0)} ${download?.unit.orEmpty()}", stringResource(R.string.iw_speedtest_download), "mdi:download", IwBlue),
            HomelabCompactStat(if (run.running) "…" else "${formatNumber(data.value(uploadId), 0)} ${data[uploadId]?.unit.orEmpty()}", stringResource(R.string.iw_speedtest_upload), "mdi:upload", Color(0xFFAF52DE)),
            HomelabCompactStat(if (run.running) "…" else "${formatNumber(data.value(pingId), 0)} ${data[pingId]?.unit ?: "ms"}", stringResource(R.string.iw_speedtest_ping), "mdi:pulse", IwAmber),
            HomelabCompactStat(
                if (run.running) stringResource(R.string.iw_speedtest_testing_seconds, run.elapsed) else ageOf(download?.last_updated) ?: "—",
                stringResource(R.string.iw_speedtest_last_run), "mdi:clock-outline"
            )
        )
    ) {
        if (device == null) {
            HomelabEmptyState("si:speedtest", stringResource(R.string.iw_speedtest_none), Modifier.weight(1f))
            return@HomelabCardFrame
        }
        Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SpeedGauge(data.value(downloadId), maxScale, IwBlue, Modifier.fillMaxHeight().aspectRatio(1f), stringResource(R.string.iw_speedtest_download), running = run.running, elapsed = run.elapsed)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row {
                    HomelabStat("${formatNumber(data.value(uploadId), 1)} ${data[uploadId]?.unit.orEmpty()}", stringResource(R.string.iw_speedtest_upload), "mdi:upload", Color(0xFFAF52DE))
                    HomelabStat("${formatNumber(data.value(pingId), 0)} ${data[pingId]?.unit ?: "ms"}", stringResource(R.string.iw_speedtest_ping), "mdi:pulse", IwAmber)
                }
                download?.attrString("server_name")?.let {
                    Text(
                        listOfNotNull(it, download.attrString("server_country")).joinToString(", "),
                        color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                if (widget.options.flag("run_button", true)) FilledTonalButton(onClick = { if (!isEditMode) runTest() }, enabled = !run.running, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    if (run.running) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    else MdiIcon("mdi:play", size = 16.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (run.running) stringResource(R.string.iw_speedtest_testing) else stringResource(R.string.iw_speedtest_run),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
    if (dialog && device != null) SpeedtestDialog(widget, viewModel, data, downloadId, uploadId, pingId, run) { dialog = false }
}

/**
 * A Speedtest.net run started from the app. Home Assistant's integration runs the whole test inside
 * one update and publishes download, upload and ping together at the end; it reports nothing while
 * the test is under way. So the card shows that a test is running and for how long, and the new
 * figures the moment Home Assistant has them, rather than numbers it does not have.
 */
internal class SpeedtestRun(private val begin: () -> Unit) {
    var running by mutableStateOf(false)
        internal set
    var elapsed by mutableIntStateOf(0)
        internal set
    fun start() { if (!running) begin() }
}

@Composable
private fun rememberSpeedtestRun(widgetId: String, viewModel: MainViewModel, ids: List<String>, lastUpdated: String?): SpeedtestRun {
    val scope = rememberCoroutineScope()
    val currentIds by rememberUpdatedState(ids)
    var startedAt by remember(widgetId) { mutableStateOf<Long?>(null) }
    var stampAtStart by remember(widgetId) { mutableStateOf<String?>(null) }
    val run = remember(widgetId) {
        SpeedtestRun {
            stampAtStart = lastUpdated
            startedAt = System.currentTimeMillis()
            scope.launch {
                // The call returns once Home Assistant has finished the test; a websocket timeout on
                // a slow test only means waiting for the new reading instead.
                val ok = runCatching {
                    viewModel.callServiceRawAwait(
                        "homeassistant", "update_entity",
                        buildJsonObject { put("entity_id", JsonArray(currentIds.map { JsonPrimitive(it) })) }
                    )
                }.isSuccess
                if (ok) startedAt = null
            }
        }
    }
    // The new figures arriving end the run too, whichever comes first.
    LaunchedEffect(lastUpdated) { if (startedAt != null && lastUpdated != stampAtStart) startedAt = null }
    LaunchedEffect(startedAt) {
        val start = startedAt
        run.running = start != null
        run.elapsed = 0
        if (start == null) return@LaunchedEffect
        while (true) {
            run.elapsed = ((System.currentTimeMillis() - start) / 1000).toInt()
            if (run.elapsed >= SPEEDTEST_RUN_GIVE_UP_SECONDS) { startedAt = null; break }
            delay(500)
        }
    }
    return run
}

/** Long past any real test: a run that never reported back stops showing as running. */
private const val SPEEDTEST_RUN_GIVE_UP_SECONDS = 150

@Composable
private fun SpeedtestRunningHero(elapsed: Int, square: Boolean) {
    Box(Modifier.size(if (square) 110.dp else 84.dp), contentAlignment = Alignment.Center) {
        SpeedGauge(null, 1.0, IwBlue, Modifier.fillMaxSize(), "", running = true, elapsed = elapsed)
    }
}

/** A 270° gauge with [value] against [max], like Speedtest's own dial. */
@Composable
private fun SpeedGauge(value: Double?, max: Double, color: Color, modifier: Modifier, caption: String, running: Boolean = false, elapsed: Int = 0) {
    val appColors = LocalHKIAppColors.current
    // While a test runs the needle sweeps back and forth: there is no live value to point at.
    val sweepPhase = if (running) {
        val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "speedtestRun")
        transition.animateFloat(
            0f, 1f,
            androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween<Float>(1400, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                androidx.compose.animation.core.RepeatMode.Reverse
            ),
            label = "speedtestSweep"
        ).value
    } else 0f
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(4.dp)) {
            val stroke = size.minDimension * 0.1f
            val arc = Size(size.minDimension - stroke, size.minDimension - stroke)
            val topLeft = Offset((size.width - arc.width) / 2, (size.height - arc.height) / 2)
            drawArc(color.copy(alpha = 0.18f), 135f, 270f, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Round))
            val sweep = if (running) 30f + 240f * sweepPhase else (((value ?: 0.0) / max).coerceIn(0.0, 1.0) * 270.0).toFloat()
            if (sweep > 0f) drawArc(color, 135f, sweep, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (running) {
                Text(stringResource(R.string.iw_speedtest_testing), color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(stringResource(R.string.iw_speedtest_seconds, elapsed), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            } else {
                Text(formatNumber(value, 0), color = appColors.onSurface, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(caption, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

@Composable
private fun SpeedtestDialog(
    widget: HKIHomelabWidget,
    viewModel: MainViewModel,
    data: IntegrationData,
    downloadId: String?,
    uploadId: String?,
    pingId: String?,
    run: SpeedtestRun,
    onDismiss: () -> Unit
) {
    var tab by remember { mutableStateOf("now") }
    val hours = widget.options.opt("history", "168").toLongOrNull() ?: 168L
    val appColors = LocalHKIAppColors.current
    HomelabDialog(
        title = widget.title ?: stringResource(R.string.iw_speedtest_title),
        icon = "si:speedtest",
        tabs = listOf("now" to stringResource(R.string.iw_tab_overview), "history" to stringResource(R.string.iw_tab_history)),
        selected = tab, onSelect = { tab = it }, onDismiss = onDismiss,
        openLabel = if (run.running) stringResource(R.string.iw_speedtest_testing_seconds, run.elapsed) else stringResource(R.string.iw_speedtest_run),
        onOpen = { run.start() }
    ) {
        if (tab == "now") {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                SpeedGauge(data.value(downloadId), widget.options.opt("scale", "1000").toDoubleOrNull() ?: 1000.0, IwBlue, Modifier.width(170.dp).aspectRatio(1f), data[downloadId]?.unit ?: "Mbit/s", running = run.running, elapsed = run.elapsed)
            }
            HomelabRow {
                Row {
                    HomelabStat("${formatNumber(data.value(downloadId), 1)} ${data[downloadId]?.unit.orEmpty()}", stringResource(R.string.iw_speedtest_download), "mdi:download", IwBlue)
                    HomelabStat("${formatNumber(data.value(uploadId), 1)} ${data[uploadId]?.unit.orEmpty()}", stringResource(R.string.iw_speedtest_upload), "mdi:upload", Color(0xFFAF52DE))
                    HomelabStat("${formatNumber(data.value(pingId), 0)} ${data[pingId]?.unit ?: "ms"}", stringResource(R.string.iw_speedtest_ping), "mdi:pulse", IwAmber)
                }
            }
            val d = data[downloadId]
            IwInfoLine("mdi:server", stringResource(R.string.iw_speedtest_server), listOfNotNull(d?.attrString("server_name"), d?.attrString("server_country")).joinToString(", ").ifBlank { null })
            IwInfoLine("mdi:clock-outline", stringResource(R.string.iw_speedtest_last_run), ageOf(d?.last_updated)?.let { stringResource(R.string.iw_ago, it) })
        } else {
            listOf(Triple(downloadId, R.string.iw_speedtest_download, IwBlue), Triple(uploadId, R.string.iw_speedtest_upload, Color(0xFFAF52DE)), Triple(pingId, R.string.iw_speedtest_ping, IwAmber)).forEach { (id, label, color) ->
                if (id == null) return@forEach
                var points by remember(id, hours) { mutableStateOf<List<Double>?>(null) }
                LaunchedEffect(id, hours) {
                    points = runCatching { viewModel.entityHistoryNow(id, hours) }.getOrNull().orEmpty()
                        .mapNotNull { it.state.replace(',', '.').toDoubleOrNull() }
                }
                HomelabSectionLabel(stringResource(label), points?.takeIf { it.isNotEmpty() }?.let { p ->
                    stringResource(R.string.iw_speedtest_min_avg_max, formatNumber(p.min(), 1), formatNumber(p.average(), 1), formatNumber(p.max(), 1))
                })
                val p = points
                if (p == null) {
                    Text("…", color = appColors.onMuted)
                } else if (p.isEmpty()) {
                    Text(stringResource(R.string.iw_no_history), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
                } else {
                    Canvas(Modifier.fillMaxWidth().height(70.dp)) {
                        val max = (p.maxOrNull() ?: 1.0).coerceAtLeast(0.001)
                        val n = p.size.coerceAtLeast(1)
                        val barW = size.width / n
                        p.forEachIndexed { i, v ->
                            val h = (v / max * size.height).toFloat().coerceAtLeast(2f)
                            drawRoundRect(color, Offset(i * barW + barW * 0.15f, size.height - h), Size(barW * 0.7f, h), CornerRadius(3f, 3f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SpeedtestWidgetOptions(options: Map<String, String>, onOptions: (Map<String, String>) -> Unit) {
    IwOptionChips(
        stringResource(R.string.iw_speedtest_scale),
        listOf("100" to "100", "300" to "300", "500" to "500", "1000" to "1000", "2500" to "2500", "10000" to "10000"),
        options.opt("scale", "1000")
    ) { onOptions(options + ("scale" to it)) }
    IwOptionChips(
        stringResource(R.string.iw_history_range),
        listOf("24" to "24 h", "72" to "3 d", "168" to "7 d", "720" to "30 d"),
        options.opt("history", "168")
    ) { onOptions(options + ("history" to it)) }
    IwOptionToggle(stringResource(R.string.iw_speedtest_run_button), stringResource(R.string.iw_speedtest_run_hint), "mdi:play", options.flag("run_button", true)) { onOptions(options + ("run_button" to it.toString())) }
}

// ─────────────────────────────────────────────────────────────────────────────
// UPS (APC UPS Daemon, Network UPS Tools)
// ─────────────────────────────────────────────────────────────────────────────

internal class UpsReading(val device: IntegrationDevice, private val data: IntegrationData) {
    private fun id(vararg keys: String) = device.find("sensor", *keys)
    val statusEntity = data[id("ups_status_display", "status", "ups_status")]
    val rawStatus = data[id("ups_status", "status")]?.state
    val state: UpsPowerState = upsPowerState(statusEntity?.state).let { s ->
        if (s == UpsPowerState.UNKNOWN) upsPowerState(rawStatus) else s
    }.let { s ->
        // APC's online-status flag only says online/offline; it fills in a missing status sensor.
        if (s == UpsPowerState.UNKNOWN) when (data[device.find("binary_sensor", "online_status", "statflag")]?.state) {
            "on" -> UpsPowerState.ONLINE
            "off" -> UpsPowerState.ON_BATTERY
            else -> s
        } else s
    }
    val charge = data.value(id("battery_charge", "bcharge"))
    private val runtimeEntity = data[id("battery_runtime", "time_left", "timeleft")]
    val runtimeMinutes = runtimeMinutes(runtimeEntity?.takeUnless { it.isUnavailable }?.numberValue, runtimeEntity?.unit)
    val load = data.value(id("ups_load", "load_capacity", "loadpct"))
    val inputVoltage = data.value(id("input_voltage", "line_voltage", "linev"))
    val outputVoltage = data.value(id("output_voltage", "outputv"))
    val batteryVoltage = data.value(id("battery_voltage", "battv"))
    val nominalPower = data.value(id("ups_realpower_nominal", "nominal_output_power", "nompower"))
    val realPower = data.value(id("ups_realpower", "ups_power")) ?: nominalPower?.let { n -> load?.let { n * it / 100.0 } }
    val temperature = data[id("ups_temperature", "internal_temperature", "itemp", "battery_temperature")]?.takeUnless { it.isUnavailable }
    val lastTransfer = data[id("last_transfer", "lastxfer", "ups_beeper_status")]?.state?.takeUnless { it == "unknown" || it == "unavailable" }
    val transfers = data.value(id("transfer_count", "numxfers"))
    val batteryDate = data[id("battery_replacement_date", "battdate", "battery_date")]?.state?.takeUnless { it == "unknown" || it == "unavailable" }
    val model = data[id("model", "ups_model")]?.state?.takeUnless { it == "unknown" || it == "unavailable" } ?: device.model
    val selfTest = data[id("last_self_test", "self_test_result", "ups_test_result")]?.state?.takeUnless { it == "unknown" || it == "unavailable" }
}

internal fun upsColor(state: UpsPowerState) = when (state) {
    UpsPowerState.ONLINE, UpsPowerState.CHARGING -> IwGreen
    UpsPowerState.ON_BATTERY -> IwAmber
    UpsPowerState.LOW_BATTERY, UpsPowerState.OFFLINE -> IwRed
    UpsPowerState.UNKNOWN -> IwGrey
}

@Composable
internal fun upsLabel(state: UpsPowerState) = stringResource(
    when (state) {
        UpsPowerState.ONLINE -> R.string.iw_ups_online
        UpsPowerState.CHARGING -> R.string.iw_ups_charging
        UpsPowerState.ON_BATTERY -> R.string.iw_ups_on_battery
        UpsPowerState.LOW_BATTERY -> R.string.iw_ups_low_battery
        UpsPowerState.OFFLINE -> R.string.iw_ups_offline
        UpsPowerState.UNKNOWN -> R.string.iw_uptime_unknown
    }
)

@Composable
internal fun UpsHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val data = rememberIntegrationData(widget, viewModel)
    val upses = remember(data) { data.devices.map { UpsReading(it, data) }.filter { it.statusEntity != null || it.charge != null } }
    val ups = upses.firstOrNull { it.device.id == widget.options["ups"] } ?: upses.firstOrNull()
    var dialog by remember(widget.id) { mutableStateOf(false) }
    val appColors = LocalHKIAppColors.current
    HomelabCardFrame(
        widget = widget,
        icon = "mdi:power-plug-battery",
        title = ups?.device?.name ?: stringResource(R.string.iw_ups_title),
        status = ups?.let { upsLabel(it.state) } ?: stringResource(R.string.homelab_not_found),
        statusColor = ups?.let { upsColor(it.state) } ?: IwGrey,
        onClick = if (isEditMode || ups == null) null else ({ dialog = true }),
        hero = { square -> HomelabHeroValue(ups?.charge?.let { "${formatNumber(it)}%" } ?: "—", formatRuntime(ups?.runtimeMinutes) ?: stringResource(R.string.iw_ups_battery), "mdi:battery-high", ups?.let { upsColor(it.state) }, square) },
        compactStats = if (ups == null) emptyList() else listOf(
            HomelabCompactStat(ups.charge?.let { "${formatNumber(it)}%" } ?: "—", stringResource(R.string.iw_ups_battery), "mdi:battery-high", upsColor(ups.state)),
            HomelabCompactStat(formatRuntime(ups.runtimeMinutes) ?: "—", stringResource(R.string.iw_ups_runtime), "mdi:timer-sand", IwBlue),
            HomelabCompactStat(ups.load?.let { "${formatNumber(it)}%" } ?: "—", stringResource(R.string.iw_ups_load), "mdi:gauge", IwAmber),
            HomelabCompactStat(ups.realPower?.let { "${formatNumber(it, 0)} W" } ?: "—", stringResource(R.string.iw_ups_power), "mdi:flash")
        )
    ) {
        if (ups == null) {
            HomelabEmptyState("mdi:power-plug-battery", stringResource(R.string.iw_ups_none), Modifier.weight(1f))
            return@HomelabCardFrame
        }
        Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            BatteryGlyph(ups.charge, upsColor(ups.state), ups.state == UpsPowerState.CHARGING, Modifier.fillMaxHeight(0.85f).aspectRatio(0.55f))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row {
                    HomelabStat(ups.charge?.let { "${formatNumber(it)}%" } ?: "—", stringResource(R.string.iw_ups_battery), "mdi:battery", upsColor(ups.state), big = true)
                    HomelabStat(formatRuntime(ups.runtimeMinutes) ?: "—", stringResource(R.string.iw_ups_runtime), "mdi:timer-sand")
                }
                Row {
                    HomelabStat(ups.load?.let { "${formatNumber(it)}%" } ?: "—", stringResource(R.string.iw_ups_load), "mdi:gauge")
                    if (widget.options.flag("power", true)) HomelabStat(ups.realPower?.let { "${formatNumber(it)} W" } ?: "—", stringResource(R.string.iw_ups_power), "mdi:lightning-bolt", IwAmber)
                    else if (widget.options.flag("voltage", true)) HomelabStat(ups.inputVoltage?.let { "${formatNumber(it)} V" } ?: "—", stringResource(R.string.iw_ups_input), "mdi:sine-wave")
                }
                if (widget.options.flag("voltage", true) && widget.options.flag("power", true)) {
                    Text(
                        listOfNotNull(
                            ups.inputVoltage?.let { "${stringResource(R.string.iw_ups_input)} ${formatNumber(it)} V" },
                            ups.outputVoltage?.let { "${stringResource(R.string.iw_ups_output)} ${formatNumber(it)} V" }
                        ).joinToString(" · "),
                        color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1
                    )
                }
            }
        }
    }
    if (dialog && ups != null) UpsDialog(widget, upses, ups.device.id) { dialog = false }
}

/** A battery outline filled to [charge] percent. */
@Composable
private fun BatteryGlyph(charge: Double?, color: Color, charging: Boolean, modifier: Modifier) {
    val appColors = LocalHKIAppColors.current
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val capH = size.height * 0.07f
            val stroke = size.width * 0.08f
            drawRoundRect(appColors.onMuted.copy(alpha = 0.6f), Offset(size.width * 0.3f, 0f), Size(size.width * 0.4f, capH), CornerRadius(4f, 4f))
            val body = Size(size.width - stroke, size.height - capH - stroke)
            val bodyTop = Offset(stroke / 2, capH + stroke / 2)
            drawRoundRect(appColors.onMuted.copy(alpha = 0.6f), bodyTop, body, CornerRadius(size.width * 0.15f), style = Stroke(stroke))
            val fraction = ((charge ?: 0.0) / 100.0).coerceIn(0.0, 1.0).toFloat()
            val inset = stroke * 1.4f
            val innerH = (body.height - inset * 2) * fraction
            if (innerH > 0f) drawRoundRect(color, Offset(bodyTop.x + inset, bodyTop.y + body.height - inset - innerH), Size(body.width - inset * 2, innerH), CornerRadius(size.width * 0.08f))
        }
        if (charging) MdiIcon("mdi:lightning-bolt", tint = Color.White, size = 18.dp)
    }
}

@Composable
private fun UpsDialog(widget: HKIHomelabWidget, upses: List<UpsReading>, startId: String, onDismiss: () -> Unit) {
    var id by remember { mutableStateOf(startId) }
    var tab by remember { mutableStateOf("status") }
    val ups = upses.firstOrNull { it.device.id == id } ?: upses.first()
    HomelabDialog(
        title = ups.device.name,
        icon = "mdi:power-plug-battery",
        tabs = listOf("status" to stringResource(R.string.iw_tab_overview), "details" to stringResource(R.string.iw_tab_details)),
        selected = tab, onSelect = { tab = it }, onDismiss = onDismiss,
        headerTrailing = { HomelabStatusChip(upsLabel(ups.state), upsColor(ups.state)) }
    ) {
        if (upses.size > 1) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                upses.forEach { u -> FilterChip(selected = u.device.id == ups.device.id, onClick = { id = u.device.id }, label = { Text(u.device.name, maxLines = 1) }) }
            }
        }
        if (tab == "status") {
            Row(Modifier.fillMaxWidth().height(150.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                BatteryGlyph(ups.charge, upsColor(ups.state), ups.state == UpsPowerState.CHARGING, Modifier.fillMaxHeight().aspectRatio(0.55f))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row {
                        HomelabStat(ups.charge?.let { "${formatNumber(it)}%" } ?: "—", stringResource(R.string.iw_ups_battery), "mdi:battery", upsColor(ups.state), big = true)
                    }
                    Row { HomelabStat(formatRuntime(ups.runtimeMinutes) ?: "—", stringResource(R.string.iw_ups_runtime), "mdi:timer-sand", big = true) }
                }
            }
            HomelabRow {
                Row {
                    HomelabStat(ups.load?.let { "${formatNumber(it)}%" } ?: "—", stringResource(R.string.iw_ups_load), "mdi:gauge")
                    HomelabStat(ups.realPower?.let { "${formatNumber(it)} W" } ?: "—", stringResource(R.string.iw_ups_power), "mdi:lightning-bolt", IwAmber)
                }
                HomelabProgressBar(ups.load?.let { (it / 100).toFloat() }, if ((ups.load ?: 0.0) > 80) IwRed else IwBlue)
            }
        } else {
            IwInfoLine("mdi:sine-wave", stringResource(R.string.iw_ups_input_voltage), ups.inputVoltage?.let { "${formatNumber(it, 1)} V" })
            IwInfoLine("mdi:power-socket", stringResource(R.string.iw_ups_output_voltage), ups.outputVoltage?.let { "${formatNumber(it, 1)} V" })
            IwInfoLine("mdi:car-battery", stringResource(R.string.iw_ups_battery_voltage), ups.batteryVoltage?.let { "${formatNumber(it, 1)} V" })
            IwInfoLine("mdi:flash-outline", stringResource(R.string.iw_ups_nominal_power), ups.nominalPower?.let { "${formatNumber(it)} W" })
            IwInfoLine("mdi:thermometer", stringResource(R.string.iw_ups_temperature), ups.temperature?.let { "${formatNumber(it.numberValue, 1)} ${it.unit.orEmpty()}" })
            IwInfoLine("mdi:swap-horizontal", stringResource(R.string.iw_ups_last_transfer), ups.lastTransfer)
            IwInfoLine("mdi:counter", stringResource(R.string.iw_ups_transfers), ups.transfers?.let { formatNumber(it) })
            IwInfoLine("mdi:clipboard-check-outline", stringResource(R.string.iw_ups_self_test), ups.selfTest)
            IwInfoLine("mdi:calendar-refresh", stringResource(R.string.iw_ups_battery_date), ups.batteryDate)
            IwInfoLine("mdi:information-outline", stringResource(R.string.iw_ups_model), ups.model)
            IwInfoLine("mdi:power-plug-battery", stringResource(R.string.iw_ups_source), com.jimz011apps.hki7.data.homelabPlatformName(ups.device.platform))
        }
    }
}

@Composable
internal fun UpsWidgetOptions(viewModel: MainViewModel, options: Map<String, String>, onOptions: (Map<String, String>) -> Unit) {
    val devices = rememberDevicesForOptions(viewModel, com.jimz011apps.hki7.data.HOMELAB_KIND_UPS)
    IwDevicePicker(stringResource(R.string.iw_ups_which), devices, options["ups"]) { onOptions(options + ("ups" to it)) }
    IwOptionToggle(stringResource(R.string.iw_ups_show_power), null, "mdi:lightning-bolt", options.flag("power", true)) { onOptions(options + ("power" to it.toString())) }
    IwOptionToggle(stringResource(R.string.iw_ups_show_voltage), null, "mdi:sine-wave", options.flag("voltage", true)) { onOptions(options + ("voltage" to it.toString())) }
    Text(stringResource(R.string.iw_ups_requirements), style = MaterialTheme.typography.bodySmall, color = LocalHKIAppColors.current.onMuted)
}
