package com.jimz011apps.hki7.ui.screens

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.ConnectedService
import com.jimz011apps.hki7.data.HKIHomelabWidget
import com.jimz011apps.hki7.data.TautulliActivity
import com.jimz011apps.hki7.data.TautulliClient
import com.jimz011apps.hki7.data.TautulliHistoryItem
import com.jimz011apps.hki7.data.TautulliSession
import com.jimz011apps.hki7.data.TautulliStat
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

const val TAUTULLI_DISPLAY_ACTIVITY = "activity"
const val TAUTULLI_DISPLAY_HISTORY = "history"
const val TAUTULLI_DISPLAY_POPULAR = "popular"
const val TAUTULLI_OPT_DAYS = "days"

private val TAUTULLI_DAYS = listOf(7, 30, 90, 365)
private val tautulliTime: DateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)

private fun tautulliMediaIcon(type: String) = when (type) {
    "episode", "show", "season" -> "mdi:television-play"
    "track", "album", "artist" -> "mdi:music"
    else -> "mdi:movie-open"
}

@Composable
internal fun TautulliHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val config = rememberServiceConfig(ConnectedService.TAUTULLI)
    val title = stringResource(R.string.homelab_tautulli_title)
    if (config?.isConfigured(ConnectedService.TAUTULLI) != true) {
        ServiceSetupCard(widget, ConnectedService.TAUTULLI, title, isEditMode)
        return
    }
    val appColors = LocalHKIAppColors.current
    val primary = MaterialTheme.colorScheme.primary
    val client = remember(config) { TautulliClient(config) }
    val display = widget.displayMode ?: TAUTULLI_DISPLAY_ACTIVITY
    val days = widget.options[TAUTULLI_OPT_DAYS]?.toIntOrNull() ?: 30
    var dialog by remember(widget.id) { mutableStateOf(false) }

    val activity = rememberServiceData(key = config, every = 15.seconds, initial = null as TautulliActivity?, cacheKey = "tautulli-activity") { client.activity() }
    val history = rememberServiceData(key = config, every = 5.minutes, initial = emptyList(), cacheKey = "tautulli-history") {
        if (display == TAUTULLI_DISPLAY_POPULAR) emptyList() else client.history(20)
    }
    val stats = rememberServiceData(key = config to days, every = 30.minutes, initial = emptyList(), cacheKey = "tautulli-stats") {
        if (display == TAUTULLI_DISPLAY_POPULAR) client.homeStats(days, 10) else emptyList()
    }
    val sessions = activity.value?.sessions.orEmpty()
    val heroPoster = when (display) {
        TAUTULLI_DISPLAY_POPULAR -> stats.value.firstOrNull { it.id == "popular_movies" || it.id == "top_movies" }?.rows?.firstOrNull()?.thumb
        TAUTULLI_DISPLAY_HISTORY -> history.value.firstOrNull()?.thumb
        else -> sessions.firstOrNull()?.thumb ?: history.value.firstOrNull()?.thumb
    }

    HomelabCardFrame(
        widget = widget, icon = "mdi:chart-box-outline", title = title,
        failure = activity.error.takeIf { activity.value == null }, settingsRoute = connectedServiceSettingsRoute(ConnectedService.TAUTULLI),
        status = when {
            activity.value == null && activity.error != null -> activity.error
            sessions.isNotEmpty() -> pluralStringResource(R.plurals.tautulli_streams, sessions.size, sessions.size)
            else -> stringResource(R.string.tautulli_nothing_playing)
        },
        statusColor = if (sessions.isNotEmpty()) primary else appColors.onMuted,
        onClick = if (isEditMode) null else ({ dialog = true }),
        heroImage = client.imageUrl(heroPoster, 400, 600),
        compactStats = activity.value?.let { a ->
            listOf(
                HomelabCompactStat("${a.sessions.size}", stringResource(R.string.tautulli_tab_now), "mdi:play-circle", primary),
                HomelabCompactStat("${a.directPlay}", stringResource(R.string.tautulli_direct), "mdi:play"),
                HomelabCompactStat("${a.transcode}", stringResource(R.string.tautulli_transcode), "mdi:swap-horizontal"),
                HomelabCompactStat(a.bandwidth?.let { "%.1f".format(it / 1000.0) } ?: "—", stringResource(R.string.tautulli_mbps), "mdi:speedometer")
            )
        }.orEmpty()
    ) {
        when (display) {
            TAUTULLI_DISPLAY_POPULAR -> {
                val rows = stats.value.firstOrNull { it.id == "popular_movies" }?.rows.orEmpty() + stats.value.firstOrNull { it.id == "popular_tv" }?.rows.orEmpty()
                if (rows.isEmpty()) HomelabEmptyState("mdi:trophy", stats.error ?: stringResource(R.string.homelab_loading), Modifier.weight(1f))
                else Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                    rows.sortedByDescending { it.plays }.take(if (widget.isSquare) 3 else 5).forEach { row ->
                        Column(Modifier.weight(1f)) {
                            ServiceThumb(client.imageUrl(row.thumb), "mdi:movie-open", 64.dp, aspect = 2f / 3f)
                            Text(row.title, color = appColors.onSurface, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(pluralStringResource(R.plurals.tautulli_plays, row.plays, row.plays), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }
            TAUTULLI_DISPLAY_HISTORY -> TautulliHistoryList(client, history.value, Modifier.weight(1f), history.error)
            else -> if (sessions.isNotEmpty()) {
                HomelabFitColumn(Modifier.fillMaxWidth().weight(1f)) { sessions.forEach { TautulliSessionRow(client, it) } }
            } else {
                TautulliHistoryList(client, history.value.take(3), Modifier.weight(1f), history.error)
            }
        }
    }
    if (dialog) TautulliDialog(widget, client, days) { dialog = false }
}

@Composable
private fun TautulliHistoryList(client: TautulliClient, items: List<TautulliHistoryItem>, modifier: Modifier, error: String?) {
    if (items.isEmpty()) {
        HomelabEmptyState("mdi:history", error ?: stringResource(R.string.tautulli_nothing_playing), modifier)
        return
    }
    HomelabFitColumn(modifier.fillMaxWidth()) { items.forEach { TautulliHistoryRow(client, it) } }
}

@Composable
private fun TautulliSessionRow(client: TautulliClient, s: TautulliSession) {
    val appColors = LocalHKIAppColors.current
    val primary = MaterialTheme.colorScheme.primary
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ServiceThumb(client.imageUrl(s.thumb), tautulliMediaIcon(s.mediaType), 34.dp, aspect = 2f / 3f)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(s.title, color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(s.user, s.subtitle, s.player).joinToString(" · "),
                color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            HomelabProgressBar(s.progress?.let { it / 100f }, if (s.state == "paused") appColors.onMuted else primary, height = 3.dp)
        }
        MdiIcon(if (s.state == "paused") "mdi:pause" else "mdi:play", tint = appColors.onMuted, size = 16.dp)
    }
}

@Composable
private fun TautulliHistoryRow(client: TautulliClient, h: TautulliHistoryItem) {
    val appColors = LocalHKIAppColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ServiceThumb(client.imageUrl(h.thumb), tautulliMediaIcon(h.mediaType), 30.dp, aspect = 2f / 3f)
        Column(Modifier.weight(1f)) {
            Text(h.title, color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(h.user, h.subtitle, h.date?.let { tautulliTime.format(Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault())) }).joinToString(" · "),
                color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        if (h.watched) MdiIcon("mdi:check-circle", tint = ServiceGreen, size = 14.dp)
        else h.percent?.let { Text("$it%", color = appColors.onMuted, style = MaterialTheme.typography.labelSmall) }
    }
}

@Composable
private fun TautulliDialog(widget: HKIHomelabWidget, client: TautulliClient, defaultDays: Int, onDismiss: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    var tab by remember { mutableStateOf("now") }
    var days by remember { mutableIntStateOf(defaultDays) }
    HomelabDialog(
        settingsRoute = connectedServiceSettingsRoute(ConnectedService.TAUTULLI),
        title = widget.title ?: stringResource(R.string.homelab_tautulli_title),
        icon = "mdi:chart-box-outline",
        tabs = listOf(
            "now" to stringResource(R.string.tautulli_tab_now),
            "history" to stringResource(R.string.tautulli_tab_history),
            "popular" to stringResource(R.string.tautulli_tab_popular),
            "users" to stringResource(R.string.tautulli_tab_users),
        ),
        selected = tab, onSelect = { tab = it }, onDismiss = onDismiss
    ) {
        when (tab) {
            "now" -> {
                val data = rememberServiceData(key = "now", every = 10.seconds, initial = null as TautulliActivity?) { client.activity() }
                val a = data.value
                if (a == null || a.sessions.isEmpty()) {
                    HomelabEmptyState("mdi:play", data.error ?: stringResource(if (a == null) R.string.homelab_loading else R.string.tautulli_nothing_playing))
                } else {
                    Row(Modifier.fillMaxWidth()) {
                        HomelabStat(a.directPlay.toString(), stringResource(R.string.tautulli_direct))
                        HomelabStat(a.directStream.toString(), stringResource(R.string.tautulli_direct_stream))
                        HomelabStat(a.transcode.toString(), stringResource(R.string.tautulli_transcode))
                        a.bandwidth?.let { HomelabStat("%.1f".format(it / 1000.0), stringResource(R.string.tautulli_mbps)) }
                    }
                    a.sessions.forEach { s ->
                        HomelabRow {
                            TautulliSessionRow(client, s)
                            Text(
                                listOfNotNull(s.decision?.replaceFirstChar { it.titlecase() }, s.quality).joinToString(" · "),
                                color = appColors.onMuted, style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
            "history" -> {
                val data = rememberServiceData(key = "history", every = null, initial = emptyList()) { client.history(50) }
                if (data.value.isEmpty()) HomelabEmptyState("mdi:history", data.error ?: stringResource(R.string.homelab_loading))
                data.value.forEach { HomelabRow { TautulliHistoryRow(client, it) } }
            }
            else -> {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TAUTULLI_DAYS.forEach { d ->
                        androidx.compose.material3.FilterChip(selected = days == d, onClick = { days = d }, label = { Text(pluralStringResource(R.plurals.tautulli_last_days, d, d)) })
                    }
                }
                val data = rememberServiceData(key = days, every = null, initial = emptyList()) { client.homeStats(days, 10) }
                val wanted = if (tab == "users") listOf("top_users", "top_platforms") else listOf("popular_movies", "popular_tv", "popular_music", "top_movies", "top_tv", "top_music")
                val shown = data.value.filter { it.id in wanted && it.rows.isNotEmpty() }
                    // "popular_*" counts users, "top_*" plays; show one of each kind, popular first.
                    .distinctBy { it.id.substringAfter('_') }
                if (shown.isEmpty()) HomelabEmptyState("mdi:trophy", data.error ?: stringResource(if (data.loading) R.string.homelab_loading else R.string.tautulli_no_stats))
                shown.forEach { stat ->
                    HomelabSectionLabel(stat.title)
                    stat.rows.forEachIndexed { i, row ->
                        HomelabRow {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("${i + 1}", color = appColors.onMuted, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(18.dp))
                                if (tab != "users") ServiceThumb(client.imageUrl(row.thumb), "mdi:movie-open", 30.dp, aspect = 2f / 3f)
                                else MdiIcon(if (stat.id == "top_users") "mdi:account" else "mdi:television-play", tint = appColors.onMuted, size = 20.dp)
                                Text(row.title, color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(pluralStringResource(R.plurals.tautulli_plays, row.plays, row.plays), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TautulliWidgetOptions(display: String?, options: Map<String, String>, onDisplay: (String?) -> Unit, onOptions: (Map<String, String>) -> Unit) {
    val mode = display ?: TAUTULLI_DISPLAY_ACTIVITY
    ServiceDisplayChoice(
        stringResource(R.string.tautulli_display_subtitle),
        listOf(
            TAUTULLI_DISPLAY_ACTIVITY to stringResource(R.string.tautulli_tab_now),
            TAUTULLI_DISPLAY_HISTORY to stringResource(R.string.tautulli_display_history),
            TAUTULLI_DISPLAY_POPULAR to stringResource(R.string.tautulli_tab_popular),
        ),
        mode
    ) { onDisplay(it.takeUnless { k -> k == TAUTULLI_DISPLAY_ACTIVITY }) }
    if (mode == TAUTULLI_DISPLAY_POPULAR) {
        ServiceChoice(
            stringResource(R.string.service_period_title),
            TAUTULLI_DAYS.map { it.toString() to pluralStringResource(R.plurals.tautulli_last_days, it, it) },
            options[TAUTULLI_OPT_DAYS] ?: "30"
        ) { onOptions(options + (TAUTULLI_OPT_DAYS to it)) }
    }
}
