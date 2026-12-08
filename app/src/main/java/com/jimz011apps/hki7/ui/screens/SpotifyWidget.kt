package com.jimz011apps.hki7.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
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
import com.jimz011apps.hki7.data.SpotifyPeriod
import com.jimz011apps.hki7.data.SpotifyPlay
import com.jimz011apps.hki7.data.SpotifyTopItem
import com.jimz011apps.hki7.data.SpotifyTopKind
import com.jimz011apps.hki7.data.YourSpotifyClient
import com.jimz011apps.hki7.data.formatListeningTime
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.time.Duration.Companion.minutes

const val SPOTIFY_DISPLAY_ARTISTS = "top_artists"
const val SPOTIFY_DISPLAY_SONGS = "top_songs"
const val SPOTIFY_DISPLAY_ALBUMS = "top_albums"
const val SPOTIFY_DISPLAY_RECENT = "recent"
const val SPOTIFY_OPT_PERIOD = "period"

private val spotifyTime: DateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)

@Composable
private fun spotifyPeriodLabel(p: SpotifyPeriod): String = stringResource(
    when (p) {
        SpotifyPeriod.TODAY -> R.string.spotify_period_today
        SpotifyPeriod.WEEK -> R.string.spotify_period_week
        SpotifyPeriod.MONTH -> R.string.spotify_period_month
        SpotifyPeriod.YEAR -> R.string.spotify_period_year
        SpotifyPeriod.ALL -> R.string.spotify_period_all
    }
)

private fun spotifyKind(display: String) = when (display) {
    SPOTIFY_DISPLAY_SONGS -> SpotifyTopKind.SONGS
    SPOTIFY_DISPLAY_ALBUMS -> SpotifyTopKind.ALBUMS
    else -> SpotifyTopKind.ARTISTS
}

private fun spotifyKindIcon(kind: SpotifyTopKind) = when (kind) {
    SpotifyTopKind.SONGS -> "mdi:music-note"
    SpotifyTopKind.ALBUMS -> "mdi:album"
    SpotifyTopKind.ARTISTS -> "mdi:account-music"
}

@Composable
internal fun SpotifyHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val config = rememberServiceConfig(ConnectedService.YOUR_SPOTIFY)
    val title = stringResource(R.string.homelab_spotify_title)
    if (config?.isConfigured(ConnectedService.YOUR_SPOTIFY) != true) {
        ServiceSetupCard(widget, ConnectedService.YOUR_SPOTIFY, title, isEditMode)
        return
    }
    val appColors = LocalHKIAppColors.current
    val client = remember(config) { YourSpotifyClient(config) }
    val display = widget.displayMode ?: SPOTIFY_DISPLAY_ARTISTS
    val period = SpotifyPeriod.of(widget.options[SPOTIFY_OPT_PERIOD])
    var dialog by remember(widget.id) { mutableStateOf(false) }

    val plays = rememberServiceData(key = config to period, every = 15.minutes, initial = null as Int?, cacheKey = "spotify-plays") { client.plays(period) }
    val top = rememberServiceData(key = Triple(config, period, display), every = 30.minutes, initial = emptyList<SpotifyTopItem>(), cacheKey = "spotify-top") {
        if (display == SPOTIFY_DISPLAY_RECENT) emptyList() else client.top(spotifyKind(display), period, 10)
    }
    val recent = rememberServiceData(key = config to display, every = 5.minutes, initial = emptyList<SpotifyPlay>(), cacheKey = "spotify-recent") {
        if (display == SPOTIFY_DISPLAY_RECENT) client.history(20) else emptyList()
    }
    val kindLabel = when (display) {
        SPOTIFY_DISPLAY_SONGS -> stringResource(R.string.spotify_tab_songs)
        SPOTIFY_DISPLAY_ALBUMS -> stringResource(R.string.spotify_tab_albums)
        SPOTIFY_DISPLAY_RECENT -> stringResource(R.string.spotify_tab_recent)
        else -> stringResource(R.string.spotify_tab_artists)
    }
    val heroImage = if (display == SPOTIFY_DISPLAY_RECENT) recent.value.firstOrNull()?.image else top.value.firstOrNull()?.image

    HomelabCardFrame(
        widget = widget, icon = "si:spotify", title = title,
        failure = plays.error.takeIf { plays.value == null }, settingsRoute = connectedServiceSettingsRoute(ConnectedService.YOUR_SPOTIFY),
        status = when {
            plays.value == null && plays.error != null -> plays.error
            plays.value != null -> stringResource(R.string.spotify_plays_period, plays.value!!, spotifyPeriodLabel(period))
            else -> null
        },
        statusColor = Color1DB954,
        onClick = if (isEditMode) null else ({ dialog = true }),
        heroImage = heroImage
    ) {
        HomelabSectionLabel(kindLabel, if (display != SPOTIFY_DISPLAY_RECENT) spotifyPeriodLabel(period) else null)
        if (display == SPOTIFY_DISPLAY_RECENT) {
            if (recent.value.isEmpty()) HomelabEmptyState("mdi:history", recent.error ?: stringResource(R.string.homelab_loading), Modifier.weight(1f))
            else HomelabFitColumn(Modifier.fillMaxWidth().weight(1f)) { recent.value.forEach { SpotifyPlayRow(it) } }
        } else if (top.value.isEmpty()) {
            HomelabEmptyState(spotifyKindIcon(spotifyKind(display)), top.error ?: if (top.loading) stringResource(R.string.homelab_loading) else stringResource(R.string.spotify_nothing), Modifier.weight(1f))
        } else if (widget.isSquare) {
            HomelabFitColumn(Modifier.fillMaxWidth().weight(1f)) {
                top.value.forEachIndexed { i, item -> SpotifyTopRow(i, item, spotifyKind(display)) }
            }
        } else {
            // A row of covers, the way music apps show a top list.
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                top.value.take(5).forEachIndexed { i, item ->
                    Column(Modifier.weight(1f)) {
                        ServiceThumb(item.image, spotifyKindIcon(spotifyKind(display)), 60.dp, round = spotifyKind(display) == SpotifyTopKind.ARTISTS)
                        Text("${i + 1}. ${item.name}", color = appColors.onSurface, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(pluralStringResource(R.plurals.spotify_plays, item.count, item.count), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }
    }
    if (dialog) SpotifyDialog(widget, client, period, display) { dialog = false }
}

/** Spotify green, for the status dot. */
private val Color1DB954 = androidx.compose.ui.graphics.Color(0xFF1DB954)

@Composable
private fun SpotifyTopRow(index: Int, item: SpotifyTopItem, kind: SpotifyTopKind) {
    val appColors = LocalHKIAppColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("${index + 1}", color = appColors.onMuted, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(18.dp))
        ServiceThumb(item.image, spotifyKindIcon(kind), 34.dp, round = kind == SpotifyTopKind.ARTISTS)
        Column(Modifier.weight(1f)) {
            Text(item.name, color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            item.subtitle?.let { Text(it, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(pluralStringResource(R.plurals.spotify_plays, item.count, item.count), color = appColors.onSurface, style = MaterialTheme.typography.labelSmall)
            Text(formatListeningTime(item.durationMs), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun SpotifyPlayRow(play: SpotifyPlay) {
    val appColors = LocalHKIAppColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ServiceThumb(play.image, "mdi:music-note", 32.dp)
        Column(Modifier.weight(1f)) {
            Text(play.track, color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(play.artist, play.playedAt?.let { spotifyTime.format(it.atZone(ZoneId.systemDefault())) }).joinToString(" · "),
                color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SpotifyDialog(widget: HKIHomelabWidget, client: YourSpotifyClient, initialPeriod: SpotifyPeriod, initialDisplay: String, onDismiss: () -> Unit) {
    var tab by remember { mutableStateOf(initialDisplay) }
    var period by remember { mutableStateOf(initialPeriod) }
    HomelabDialog(
        settingsRoute = connectedServiceSettingsRoute(com.jimz011apps.hki7.data.ConnectedService.YOUR_SPOTIFY),
        title = widget.title ?: stringResource(R.string.homelab_spotify_title),
        icon = "si:spotify",
        tabs = listOf(
            SPOTIFY_DISPLAY_ARTISTS to stringResource(R.string.spotify_tab_artists),
            SPOTIFY_DISPLAY_SONGS to stringResource(R.string.spotify_tab_songs),
            SPOTIFY_DISPLAY_ALBUMS to stringResource(R.string.spotify_tab_albums),
            SPOTIFY_DISPLAY_RECENT to stringResource(R.string.spotify_tab_recent),
        ),
        selected = tab, onSelect = { tab = it }, onDismiss = onDismiss
    ) {
        if (tab == SPOTIFY_DISPLAY_RECENT) {
            val data = rememberServiceData(key = "recent", every = null, initial = emptyList<SpotifyPlay>()) { client.history(20) }
            if (data.value.isEmpty()) HomelabEmptyState("mdi:history", data.error ?: stringResource(if (data.loading) R.string.homelab_loading else R.string.spotify_nothing))
            data.value.forEach { HomelabRow { SpotifyPlayRow(it) } }
        } else {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SpotifyPeriod.entries.forEach { p -> FilterChip(selected = period == p, onClick = { period = p }, label = { Text(spotifyPeriodLabel(p)) }) }
            }
            val plays = rememberServiceData(key = period, every = null, initial = null as Int?) { client.plays(period) }
            plays.value?.let {
                Text(stringResource(R.string.spotify_plays_period, it, spotifyPeriodLabel(period)), color = LocalHKIAppColors.current.onMuted, style = MaterialTheme.typography.bodySmall)
            }
            val kind = spotifyKind(tab)
            val data = rememberServiceData(key = kind to period, every = null, initial = emptyList<SpotifyTopItem>()) { client.top(kind, period, 30) }
            if (data.value.isEmpty()) HomelabEmptyState(spotifyKindIcon(kind), data.error ?: stringResource(if (data.loading) R.string.homelab_loading else R.string.spotify_nothing))
            data.value.forEachIndexed { i, item -> HomelabRow { SpotifyTopRow(i, item, kind) } }
        }
    }
}

@Composable
internal fun SpotifyWidgetOptions(display: String?, options: Map<String, String>, onDisplay: (String?) -> Unit, onOptions: (Map<String, String>) -> Unit) {
    val mode = display ?: SPOTIFY_DISPLAY_ARTISTS
    ServiceDisplayChoice(
        stringResource(R.string.spotify_display_subtitle),
        listOf(
            SPOTIFY_DISPLAY_ARTISTS to stringResource(R.string.spotify_tab_artists),
            SPOTIFY_DISPLAY_SONGS to stringResource(R.string.spotify_tab_songs),
            SPOTIFY_DISPLAY_ALBUMS to stringResource(R.string.spotify_tab_albums),
            SPOTIFY_DISPLAY_RECENT to stringResource(R.string.spotify_tab_recent),
        ),
        mode
    ) { onDisplay(it.takeUnless { k -> k == SPOTIFY_DISPLAY_ARTISTS }) }
    ServiceChoice(
        stringResource(R.string.service_period_title),
        SpotifyPeriod.entries.map { it.key to spotifyPeriodLabel(it) },
        SpotifyPeriod.of(options[SPOTIFY_OPT_PERIOD]).key
    ) { onOptions(options + (SPOTIFY_OPT_PERIOD to it)) }
}
