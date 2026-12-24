package com.jimz011apps.hki7.ui.screens

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.HKIHomelabWidget
import com.jimz011apps.hki7.data.HomelabPlatform
import com.jimz011apps.hki7.data.MediaItem
import com.jimz011apps.hki7.data.MediaKind
import com.jimz011apps.hki7.data.calendarEventsToMedia
import com.jimz011apps.hki7.data.homelabPlatformIcon
import com.jimz011apps.hki7.data.homelabPlatformName
import com.jimz011apps.hki7.data.parseRadarrPosters
import com.jimz011apps.hki7.data.parseSonarrUpcoming
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import kotlin.time.Duration.Companion.minutes

private const val UPCOMING_DAYS = 14L

/** What Sonarr, Radarr and Lidarr have coming. Plex's recently added has its own widget. */
private class MediaBundle(
    val upcoming: List<MediaItem>,
    /** Which kinds have a source installed, so their tab shows even while it is empty. */
    val kinds: Set<MediaKind>,
    val available: Boolean,
    val loading: Boolean,
)

@Composable
private fun rememberMediaBundle(widget: HKIHomelabWidget, viewModel: MainViewModel): MediaBundle {
    val registry = rememberHomelabRegistry(widget, viewModel)
    val sonarrEntries = remember(registry) {
        registry.filter { it.platform == HomelabPlatform.SONARR }.mapNotNull { it.config_entry_id }.distinct()
    }
    val radarrEntries = remember(registry) {
        registry.filter { it.platform == HomelabPlatform.RADARR }.mapNotNull { it.config_entry_id }.distinct()
    }
    // Radarr's only dated view of what is coming is its calendar; Sonarr's is the fallback when
    // the get_upcoming action is missing (Home Assistant before it was added).
    val radarrCalendars = remember(registry) {
        registry.filter { it.platform == HomelabPlatform.RADARR && it.entity_id.startsWith("calendar.") }.map { it.entity_id }
    }
    val sonarrCalendars = remember(registry) {
        registry.filter { it.platform == HomelabPlatform.SONARR && it.entity_id.startsWith("calendar.") }.map { it.entity_id }
    }
    val lidarrCalendars = remember(registry) {
        registry.filter { it.platform == HomelabPlatform.LIDARR && it.entity_id.startsWith("calendar.") }.map { it.entity_id }
    }

    val sonarr = rememberServiceData(sonarrEntries, every = 30.minutes, initial = emptyList(), cacheKey = "sonarr_upcoming") {
        sonarrEntries.flatMap { entry ->
            parseSonarrUpcoming(
                viewModel.callServiceForResponse("sonarr", "get_upcoming", buildJsonObject {
                    put("entry_id", entry)
                    put("days", UPCOMING_DAYS)
                })
            )
        }
    }
    val posters = rememberServiceData(radarrEntries, every = null, initial = emptyMap<String, Pair<String?, String?>>(), cacheKey = "radarr_posters") {
        radarrEntries.fold(emptyMap()) { acc, entry ->
            acc + parseRadarrPosters(viewModel.callServiceForResponse("radarr", "get_movies", buildJsonObject { put("entry_id", entry) }))
        }
    }

    val window = remember {
        val start = LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault())
        start.toInstant().toEpochMilli() to start.plusDays(UPCOMING_DAYS + 30).toInstant().toEpochMilli()
    }
    val calendarIds = remember(radarrCalendars, sonarrCalendars, lidarrCalendars, sonarr.error) {
        radarrCalendars + lidarrCalendars + if (sonarr.error != null || sonarrEntries.isEmpty()) sonarrCalendars else emptyList()
    }
    LaunchedEffect(calendarIds) {
        if (calendarIds.isNotEmpty()) viewModel.fetchCalendarEvents(calendarIds, window.first, window.second)
    }
    val calendarFlow = remember(viewModel, calendarIds) {
        viewModel.calendarEventsFor(viewModel.calendarEventsCacheKey(calendarIds.filter { it.startsWith("calendar.") }, window.first, window.second))
    }
    val events by calendarFlow.collectAsState()

    return remember(sonarr.value, posters.value, events, sonarr.loading, registry) {
        val fromCalendars = events.groupBy { it.entityId }.flatMap { (entityId, list) ->
            val source = when (entityId) {
                in radarrCalendars -> HomelabPlatform.RADARR
                in lidarrCalendars -> HomelabPlatform.LIDARR
                else -> HomelabPlatform.SONARR
            }
            calendarEventsToMedia(list, source, posters.value)
        }
        val now = ZonedDateTime.now()
        val upcoming = (sonarr.value + fromCalendars)
            .filter { item -> item.at == null || !item.at.isBefore(now.truncatedTo(ChronoUnit.DAYS)) }
            .distinctBy { Triple(it.title.lowercase(), it.subtitle, it.at?.toLocalDate()) }
            .sortedBy { it.at?.toInstant() }
        val platforms = registry.mapNotNull { it.platform }.toSet()
        MediaBundle(
            upcoming = upcoming,
            kinds = buildSet {
                if (HomelabPlatform.SONARR in platforms) add(MediaKind.EPISODE)
                if (HomelabPlatform.RADARR in platforms) add(MediaKind.MOVIE)
                if (lidarrCalendars.isNotEmpty()) add(MediaKind.MUSIC)
                upcoming.forEach { add(it.kind) }
            },
            available = registry.isNotEmpty(),
            loading = sonarr.loading && upcoming.isEmpty()
        )
    }
}

@Composable
internal fun MediaHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val appColors = LocalHKIAppColors.current
    val bundle = rememberMediaBundle(widget, viewModel)
    var showDialog by remember(widget.id) { mutableStateOf(false) }
    val thisWeek = bundle.upcoming.count { it.at?.let { at -> ChronoUnit.DAYS.between(LocalDate.now(), at.toLocalDate()) < 7 } == true }

    val shelf = bundle.upcoming
    // Half-width: a poster fills the card and the label says what and when; it cycles through
    // what is coming (the first dozen) while the card is on screen, or goes by a swipe.
    val halfWidth = widget.width != "full"
    val cycle = minOf(shelf.size, 12)
    val slides = rememberHomelabSlides(
        widget.id, if (halfWidth) cycle else 0, homelabInterval(widget.options, HOMELAB_DEFAULT_MEDIA_INTERVAL), isEditMode
    )
    val next = shelf.getOrNull(slides.index)
    val nextWhen = next?.let { shortWhen(it) }.orEmpty()
    HomelabCardFrame(
        widget = widget,
        icon = "mdi:movie-open",
        title = stringResource(R.string.homelab_media_title),
        status = when {
            !bundle.available -> stringResource(R.string.homelab_not_found)
            widget.width != "full" && next != null -> listOf(next.title, nextWhen).filter { it.isNotEmpty() }.joinToString(" · ")
            else -> stringResource(R.string.homelab_media_this_week, thisWeek)
        },
        statusColor = MaterialTheme.colorScheme.primary,
        onClick = if (isEditMode) null else ({ showDialog = true }),
        heroImage = next?.posterUrl,
        slides = slides,
        hero = { _ ->
            MdiIcon(if (next != null) mediaKindIcon(next.kind) else "mdi:movie-off", tint = appColors.onMuted, size = 44.dp)
        },
        compactStats = if (!bundle.available) emptyList() else listOf(
            HomelabCompactStat("$thisWeek", stringResource(R.string.homelab_media_week_short), "mdi:calendar-week", MaterialTheme.colorScheme.primary),
            HomelabCompactStat("${shelf.count { it.kind == MediaKind.EPISODE }}", stringResource(R.string.homelab_media_tab_tv), mediaKindIcon(MediaKind.EPISODE)),
            HomelabCompactStat("${shelf.count { it.kind == MediaKind.MOVIE }}", stringResource(R.string.homelab_media_tab_movies), mediaKindIcon(MediaKind.MOVIE)),
            HomelabCompactStat("${shelf.count { it.kind == MediaKind.MUSIC }}", stringResource(R.string.homelab_media_tab_music), mediaKindIcon(MediaKind.MUSIC))
        )
    ) {
        when {
            !bundle.available -> HomelabEmptyState("mdi:movie-off", stringResource(R.string.homelab_media_none), Modifier.weight(1f))
            shelf.isEmpty() -> HomelabEmptyState(
                "mdi:calendar-blank",
                stringResource(if (bundle.loading) R.string.homelab_loading else R.string.homelab_media_nothing),
                Modifier.weight(1f)
            )
            else -> {
                // A shelf of posters: the card is about recognising what is coming, and cover art
                // does that faster than a list of titles.
                Row(
                    Modifier.fillMaxWidth().weight(1f).horizontalScroll(rememberScrollState(), enabled = !LocalInSwipingStack.current),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    shelf.take(12).forEach { item -> MediaPoster(item, Modifier.fillMaxHeight()) }
                }
            }
        }
    }

    if (showDialog) MediaDialog(widget, bundle) { showDialog = false }
}

@Composable
private fun MediaPoster(item: MediaItem, modifier: Modifier = Modifier, showTitle: Boolean = true) {
    val appColors = LocalHKIAppColors.current
    Box(modifier.aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(appColors.subtleSurface)) {
        if (item.posterUrl != null) {
            AsyncImage(item.posterUrl, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Column(
                Modifier.fillMaxSize().padding(6.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                MdiIcon(mediaKindIcon(item.kind), tint = appColors.onMuted, size = 22.dp)
                if (showTitle) Text(
                    item.title, color = appColors.onSurface, style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis, fontSize = 10.sp
                )
            }
        }
        // Date ribbon, so the shelf says *when* without opening the dialog.
        val ribbon = shortWhen(item)
        if (ribbon.isNotEmpty()) Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))))
                .padding(horizontal = 4.dp, vertical = 3.dp)
        ) {
            Text(
                ribbon, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, modifier = Modifier.align(Alignment.Center)
            )
        }
    }
}

private fun mediaKindIcon(kind: MediaKind) = when (kind) {
    MediaKind.EPISODE -> "mdi:television-classic"
    MediaKind.MOVIE -> "mdi:movie-open"
    MediaKind.MUSIC -> "mdi:music"
    MediaKind.OTHER -> "mdi:filmstrip"
}

@Composable
private fun shortWhen(item: MediaItem): String {
    val at = item.at ?: return item.subtitle ?: ""
    val days = ChronoUnit.DAYS.between(LocalDate.now(), at.toLocalDate())
    val locale = LocalConfiguration.current.locales[0]
    return when (days) {
        0L -> if (item.allDay) stringResource(R.string.homelab_today) else at.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
        1L -> stringResource(R.string.homelab_tomorrow)
        -1L -> stringResource(R.string.homelab_yesterday)
        in 2..6 -> at.format(DateTimeFormatter.ofPattern("EEE", locale))
        else -> at.format(DateTimeFormatter.ofPattern("d MMM", locale))
    }
}

@Composable
private fun MediaDialog(widget: HKIHomelabWidget, bundle: MediaBundle, onDismiss: () -> Unit) {
    // One tab per kind: TV (Sonarr), Movies (Radarr), Music (Lidarr).
    val order = listOf(
        MediaKind.EPISODE to R.string.homelab_media_tab_tv,
        MediaKind.MOVIE to R.string.homelab_media_tab_movies,
        MediaKind.MUSIC to R.string.homelab_media_tab_music,
    )
    val shown = order.filter { it.first in bundle.kinds }.ifEmpty { order.take(2) }
    val tabs = shown.map { (kind, label) -> kind.name to stringResource(label) }
    var tab by remember {
        mutableStateOf(shown.firstOrNull { (kind, _) -> bundle.upcoming.any { it.kind == kind } }?.first?.name ?: tabs.first().first)
    }
    HomelabDialog(
        title = widget.title ?: stringResource(R.string.homelab_media_title),
        icon = "mdi:movie-open",
        tabs = tabs, selected = tab, onSelect = { tab = it }, onDismiss = onDismiss
    ) {
        val kind = runCatching { MediaKind.valueOf(tab) }.getOrDefault(MediaKind.EPISODE)
        val items = bundle.upcoming.filter { it.kind == kind }
        if (items.isEmpty()) HomelabEmptyState(mediaKindIcon(kind), stringResource(R.string.homelab_media_nothing))
        items.groupBy { it.at?.toLocalDate() }.forEach { (day, dayItems) ->
            HomelabSectionLabel(dayLabel(day))
            dayItems.forEach { MediaRow(it) }
        }
    }
}

@Composable
private fun dayLabel(day: LocalDate?): String {
    if (day == null) return stringResource(R.string.homelab_date_unknown)
    val diff = ChronoUnit.DAYS.between(LocalDate.now(), day)
    return when (diff) {
        0L -> stringResource(R.string.homelab_today)
        1L -> stringResource(R.string.homelab_tomorrow)
        else -> day.format(DateTimeFormatter.ofPattern("EEEE d MMMM", LocalConfiguration.current.locales[0]))
    }
}

@Composable
private fun MediaRow(item: MediaItem, showAge: Boolean = false) {
    val appColors = LocalHKIAppColors.current
    HomelabRow {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(46.dp).height(69.dp)) { MediaPoster(item.copy(at = null, subtitle = null), Modifier.fillMaxSize(), showTitle = false) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.title, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                item.subtitle?.let { Text(it, color = appColors.onSurface.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                val meta = buildList {
                    item.at?.let { at ->
                        if (showAge) add(at.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(LocalConfiguration.current.locales[0])))
                        else if (!item.allDay) add(at.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(LocalConfiguration.current.locales[0])))
                    }
                    item.network?.let { add(it) }
                    if (item.hasFile == true) add(stringResource(R.string.homelab_media_downloaded))
                }.joinToString("  ·  ")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    MdiIcon(homelabPlatformIcon(item.source), tint = appColors.onMuted, size = 12.dp)
                    Text(
                        listOf(homelabPlatformName(item.source), meta).filter { it.isNotBlank() }.joinToString("  ·  "),
                        color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
