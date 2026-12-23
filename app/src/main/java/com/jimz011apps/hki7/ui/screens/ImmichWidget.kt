package com.jimz011apps.hki7.ui.screens

import androidx.core.net.toUri
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.ColumnScope
import com.jimz011apps.hki7.ui.components.LocalOpenTopLevelRoute
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.HKIHomelabWidget
import com.jimz011apps.hki7.data.ImmichAlbum
import com.jimz011apps.hki7.data.ImmichAsset
import com.jimz011apps.hki7.data.ImmichClient
import com.jimz011apps.hki7.data.ImmichConfig
import com.jimz011apps.hki7.data.ImmichPerson
import com.jimz011apps.hki7.data.ImmichSource
import com.jimz011apps.hki7.data.ImmichStats
import com.jimz011apps.hki7.data.ImmichStore
import com.jimz011apps.hki7.data.immichDurationLabel
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.components.LocalOpenSettingsRoute
import com.jimz011apps.hki7.ui.components.SETTINGS_ROUTE_IMMICH
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.components.ZoomableBox
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.time.Duration.Companion.minutes
import com.jimz011apps.hki7.ui.components.ModernAlertDialog as AlertDialog

// Widget options (HKIHomelabWidget.displayMode / options).
const val IMMICH_DISPLAY_SLIDESHOW = "slideshow"
const val IMMICH_DISPLAY_GRID = "grid"
const val IMMICH_DISPLAY_STATS = "stats"
const val IMMICH_OPT_SOURCE = "source"
const val IMMICH_OPT_TARGET = "target"
const val IMMICH_OPT_TARGET_NAME = "target_name"

/** What a tap on the card opens: the photo it shows, its album (or other source), or the whole library. */
const val IMMICH_OPT_OPENS = "opens"
private const val IMMICH_OPENS_PHOTO = "photo"
private const val IMMICH_OPENS_SOURCE = "source"
private const val IMMICH_OPENS_LIBRARY = "library"
private const val IMMICH_DEFAULT_INTERVAL = 30

private val immichDateFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

@Composable
private fun rememberImmichConfig(): ImmichConfig? {
    val context = LocalContext.current
    val config by remember(context) { ImmichStore.configFlow(context) }.collectAsState(initial = null)
    return config
}

@Composable
private fun immichSourceLabel(source: ImmichSource, targetName: String?): String = when (source) {
    ImmichSource.MEMORIES -> stringResource(R.string.immich_source_memories)
    ImmichSource.RECENT -> stringResource(R.string.immich_source_recent)
    ImmichSource.RANDOM -> stringResource(R.string.immich_source_random)
    ImmichSource.FAVORITES -> stringResource(R.string.immich_source_favorites)
    ImmichSource.ALBUM -> targetName ?: stringResource(R.string.immich_source_album)
    ImmichSource.PERSON -> targetName ?: stringResource(R.string.immich_source_person)
}

private fun immichSourceIcon(source: ImmichSource) = when (source) {
    ImmichSource.MEMORIES -> "mdi:calendar-heart"
    ImmichSource.RECENT -> "mdi:clock-outline"
    ImmichSource.RANDOM -> "mdi:shuffle-variant"
    ImmichSource.FAVORITES -> "mdi:heart"
    ImmichSource.ALBUM -> "mdi:image-album"
    ImmichSource.PERSON -> "mdi:account-group"
}

/** "3 years ago · Paris" for memories, otherwise "8 Dec 2023 · Paris". */
@Composable
private fun immichCaption(asset: ImmichAsset, memory: Boolean): String {
    val date = asset.takenAt?.toLocalDate()
    val years = date?.let { LocalDate.now().year - it.year }
    val whenText = when {
        date == null -> null
        memory && years != null && years > 0 -> pluralStringResource(R.plurals.immich_years_ago, years, years)
        else -> immichDateFormat.format(date)
    }
    return listOfNotNull(whenText, asset.place).joinToString(" · ")
}

// ─────────────────────────────────────────────────────────────────────────────
// Card
// ─────────────────────────────────────────────────────────────────────────────

@Composable
internal fun ImmichHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val appColors = LocalHKIAppColors.current
    val config = rememberImmichConfig()
    val openSettings = LocalOpenSettingsRoute.current
    val configured = config?.isConfigured == true
    val display = widget.displayMode ?: IMMICH_DISPLAY_SLIDESHOW
    val source = ImmichSource.of(widget.options[IMMICH_OPT_SOURCE])
    val target = widget.options[IMMICH_OPT_TARGET]
    val targetName = widget.options[IMMICH_OPT_TARGET_NAME]
    val interval = homelabInterval(widget.options, IMMICH_DEFAULT_INTERVAL)
    val grid = display == IMMICH_DISPLAY_GRID
    var dialog by remember(widget.id) { mutableStateOf(false) }
    val title = stringResource(R.string.homelab_immich_title)

    if (!configured) {
        HomelabCardFrame(
            widget = widget, icon = "si:immich", title = title,
            status = stringResource(R.string.homelab_requires_immich), statusColor = appColors.onMuted,
            onClick = if (isEditMode) null else ({ openSettings?.invoke(SETTINGS_ROUTE_IMMICH) }),
            hero = { square -> MdiIcon("si:immich", tint = appColors.onMuted, size = if (square) 48.dp else 36.dp) }
        ) {
            HomelabEmptyState("si:immich", stringResource(R.string.homelab_requires_immich), Modifier.weight(1f))
        }
        return
    }
    val client = remember(config) { ImmichClient(config) }

    if (display == IMMICH_DISPLAY_STATS) {
        val stats = rememberServiceData(key = config, every = 30.minutes, initial = null as ImmichStats?, cacheKey = "immich-stats") { client.stats() }
        val s = stats.value
        HomelabCardFrame(
            widget = widget, icon = "si:immich", title = title,
            failure = stats.error.takeIf { s == null }, settingsRoute = SETTINGS_ROUTE_IMMICH,
            status = when {
                s != null -> pluralStringResource(R.plurals.immich_stat_items, s.photos + s.videos, s.photos + s.videos)
                stats.error != null -> stringResource(R.string.immich_unreachable)
                else -> null
            },
            statusColor = if (stats.error != null && s == null) appColors.onMuted else MaterialTheme.colorScheme.primary,
            onClick = if (isEditMode) null else ({ dialog = true }),
            hero = { square ->
                HomelabHeroValue("%,d".format(s?.photos ?: 0), stringResource(R.string.immich_stat_photos), "mdi:image-multiple", square = square)
            }
        ) {
            if (s == null) {
                HomelabEmptyState("si:immich", stats.error ?: stringResource(R.string.homelab_loading), Modifier.weight(1f))
                return@HomelabCardFrame
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth()) {
                HomelabStat("%,d".format(s.photos), stringResource(R.string.immich_stat_photos), "mdi:image-multiple", big = true)
                HomelabStat("%,d".format(s.videos), stringResource(R.string.immich_stat_videos), "mdi:play-circle", big = true)
            }
            if (s.diskPercent != null) {
                Spacer(Modifier.height(10.dp))
                HomelabProgressBar((s.diskPercent / 100.0).toFloat(), MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.immich_stat_storage, s.diskUsed ?: "?", s.diskSize ?: "?", "%.0f%%".format(s.diskPercent)),
                    color = appColors.onMuted, style = MaterialTheme.typography.labelSmall
                )
            }
        }
        if (dialog) ImmichBrowserDialog(widget, client, ImmichSource.MEMORIES, null, null) { dialog = false }
        return
    }

    val data = rememberServiceData(
        key = Triple(config, source, target), every = 30.minutes, initial = emptyList(), cacheKey = "immich-assets"
    ) { client.assets(source, target, if (grid) 24 else 60) }
    val assets = data.value
    val slides = rememberHomelabSlides(assets, if (grid) 0 else assets.size, interval, isEditMode)
    val current = assets.getOrNull(slides.index)
    val sourceLabel = immichSourceLabel(source, targetName)
    val memory = source == ImmichSource.MEMORIES
    val empty = when {
        data.error != null && assets.isEmpty() -> data.error
        data.loading && assets.isEmpty() -> stringResource(R.string.homelab_loading)
        assets.isEmpty() -> stringResource(if (memory) R.string.immich_no_memories else R.string.immich_no_photos)
        else -> null
    }

    if (grid) {
        HomelabCardFrame(
            widget = widget, icon = immichSourceIcon(source), title = sourceLabel,
            failure = data.error.takeIf { assets.isEmpty() }, settingsRoute = SETTINGS_ROUTE_IMMICH,
            status = if (assets.isNotEmpty()) assets.size.toString() else null,
            statusColor = MaterialTheme.colorScheme.primary,
            onClick = if (isEditMode) null else ({ dialog = true }),
            heroFills = empty == null,
            hero = { square ->
                if (empty != null) MdiIcon(immichSourceIcon(source), tint = appColors.onMuted, size = if (square) 48.dp else 36.dp)
                else ImmichCardGrid(client, assets, columns = 3, rows = if (square) 3 else 2, Modifier.fillMaxSize())
            }
        ) {
            if (empty != null) {
                HomelabEmptyState(immichSourceIcon(source), empty, Modifier.weight(1f))
                return@HomelabCardFrame
            }
            ImmichCardGrid(
                client, assets, columns = if (widget.isSquare) 3 else 5, rows = if (widget.isSquare) 3 else 2,
                Modifier.fillMaxWidth().weight(1f)
            )
        }
    } else {
        // The photo frame: one picture at a time across the whole card, label bottom left.
        HomelabCardFrame(
            widget = widget, icon = immichSourceIcon(source),
            title = widget.title ?: sourceLabel,
            failure = data.error.takeIf { assets.isEmpty() }, settingsRoute = SETTINGS_ROUTE_IMMICH,
            status = current?.let { immichCaption(it, memory) } ?: empty,
            statusColor = MaterialTheme.colorScheme.primary,
            onClick = if (isEditMode) null else ({ dialog = true }),
            heroImage = current?.let { client.previewUrl(it.id) },
            fullBleed = true,
            slides = slides,
            hero = { square ->
                MdiIcon(immichSourceIcon(source), tint = appColors.onMuted, size = if (square) 48.dp else 36.dp)
            }
        ) {}
    }
    if (dialog) {
        val opens = widget.options[IMMICH_OPT_OPENS] ?: if (grid) IMMICH_OPENS_SOURCE else IMMICH_OPENS_PHOTO
        if (opens == IMMICH_OPENS_LIBRARY) {
            ImmichBrowserDialog(widget, client, ImmichSource.MEMORIES, null, null) { dialog = false }
        } else if (opens == IMMICH_OPENS_SOURCE || assets.isEmpty()) {
            ImmichBrowserDialog(widget, client, source, target, targetName) { dialog = false }
        } else {
            // The photo frame opens the picture it is showing, swipeable through the same set,
            // and closing it goes straight back to the dashboard.
            ImmichViewerDialog(client, assets, slides.index, memory = memory) { dialog = false }
        }
    }
}

/** The card's thumbnails, sharing out whatever space it is given. */
@Composable
private fun ImmichCardGrid(client: ImmichClient, assets: List<ImmichAsset>, columns: Int, rows: Int, modifier: Modifier) {
    val appColors = LocalHKIAppColors.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        (0 until rows).forEach { r ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (0 until columns).forEach { c ->
                    val asset = assets.getOrNull(r * columns + c)
                    Box(Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(8.dp)).background(appColors.subtleSurface)) {
                        if (asset != null) {
                            AsyncImage(client.thumbnailUrl(asset.id), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (asset.isVideo) MdiIcon("mdi:play-circle", tint = Color.White, size = 16.dp, modifier = Modifier.align(Alignment.BottomEnd).padding(3.dp))
                        }
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Browser
// ─────────────────────────────────────────────────────────────────────────────

private const val TAB_MEMORIES = "memories"
private const val TAB_RECENT = "recent"
private const val TAB_FAVORITES = "favorites"
private const val TAB_ALBUMS = "albums"
private const val TAB_PEOPLE = "people"

/** Which tab the Immich library is on, and what is open inside it. Shared by the dialog and the page. */
internal class ImmichLibraryState(tab: String, album: Pair<String, String>?, person: Pair<String, String>?) {
    var tab by mutableStateOf(tab)
    var album by mutableStateOf(album)
    var person by mutableStateOf(person)
    var viewing by mutableStateOf<Pair<List<ImmichAsset>, Int>?>(null)
}

@Composable
internal fun rememberImmichLibraryState(source: ImmichSource = ImmichSource.MEMORIES, target: String? = null, targetName: String? = null) = remember {
    ImmichLibraryState(
        tab = when (source) {
            ImmichSource.MEMORIES -> TAB_MEMORIES
            ImmichSource.FAVORITES -> TAB_FAVORITES
            ImmichSource.ALBUM -> TAB_ALBUMS
            ImmichSource.PERSON -> TAB_PEOPLE
            else -> TAB_RECENT
        },
        album = if (source == ImmichSource.ALBUM && target != null) target to (targetName ?: "") else null,
        person = if (source == ImmichSource.PERSON && target != null) target to (targetName ?: "") else null,
    )
}

@Composable
internal fun immichLibraryTabs() = listOf(
    TAB_MEMORIES to stringResource(R.string.immich_source_memories),
    TAB_RECENT to stringResource(R.string.immich_source_recent),
    TAB_FAVORITES to stringResource(R.string.immich_source_favorites),
    TAB_ALBUMS to stringResource(R.string.immich_tab_albums),
    TAB_PEOPLE to stringResource(R.string.immich_tab_people),
)

/** Memories, recent pictures, favourites, albums and people, each a grid of thumbnails. */
@Composable
private fun ImmichBrowserDialog(
    widget: HKIHomelabWidget,
    client: ImmichClient,
    source: ImmichSource,
    target: String?,
    targetName: String?,
    onDismiss: () -> Unit,
) {
    val state = rememberImmichLibraryState(source, target, targetName)
    val openPage = LocalOpenTopLevelRoute.current
    HomelabDialog(
        settingsRoute = SETTINGS_ROUTE_IMMICH,
        title = widget.title ?: stringResource(R.string.homelab_immich_title),
        icon = "si:immich",
        tabs = immichLibraryTabs(),
        selected = state.tab, onSelect = { state.tab = it }, onDismiss = onDismiss,
        onOpen = openPage?.let { open -> { val _ = open(com.jimz011apps.hki7.ui.Screen.Immich.route) } }
    ) {
        ImmichLibraryBody(client, state)
    }
    ImmichLibraryViewer(client, state)
}

@Composable
internal fun ImmichLibraryViewer(client: ImmichClient, state: ImmichLibraryState) {
    state.viewing?.let { (list, start) -> ImmichViewerDialog(client, list, start, memory = state.tab == TAB_MEMORIES) { state.viewing = null } }
}

@Composable
internal fun ColumnScope.ImmichLibraryBody(client: ImmichClient, state: ImmichLibraryState) {
    // Back leaves an open album or person first, like the back row does. Composed only while one
    // is open (and the page is on screen), so it is the newest back callback and wins.
    val inAlbum = state.tab == TAB_ALBUMS && state.album != null
    val inPerson = state.tab == TAB_PEOPLE && state.person != null
    if ((inAlbum || inPerson) && com.jimz011apps.hki7.ui.components.LocalPageOnScreen.current) {
        androidx.activity.compose.BackHandler { if (inAlbum) state.album = null else state.person = null }
    }
    when (state.tab) {
        TAB_MEMORIES -> {
            val data = rememberServiceData(key = "memories", every = null, initial = emptyList(), cacheKey = "immich-memories-${client.webUrl("")}") { client.memories() }
            when {
                data.value.isEmpty() -> HomelabEmptyState("mdi:calendar-heart", data.error ?: stringResource(if (data.loading) R.string.homelab_loading else R.string.immich_no_memories))
                else -> data.value.forEach { memory ->
                    val years = memory.year?.let { LocalDate.now().year - it }
                    HomelabSectionLabel(
                        if (years != null && years > 0) pluralStringResource(R.plurals.immich_years_ago, years, years) else (memory.year?.toString() ?: ""),
                        memory.assets.size.toString()
                    )
                    ImmichThumbGrid(client, memory.assets) { state.viewing = memory.assets to it }
                }
            }
        }
        TAB_RECENT, TAB_FAVORITES -> {
            val s = if (state.tab == TAB_RECENT) ImmichSource.RECENT else ImmichSource.FAVORITES
            ImmichAssetSection(client, s, null) { list, i -> state.viewing = list to i }
        }
        TAB_ALBUMS -> {
            val open = state.album
            if (open != null) {
                ImmichBackRow(open.second) { state.album = null }
                ImmichAssetSection(client, ImmichSource.ALBUM, open.first, count = 200) { list, i -> state.viewing = list to i }
            } else {
                val data = rememberServiceData(key = "albums", every = null, initial = emptyList()) { client.albums() }
                if (data.value.isEmpty()) HomelabEmptyState("mdi:image-album", data.error ?: stringResource(if (data.loading) R.string.homelab_loading else R.string.immich_no_albums))
                ImmichTileGrid(
                    items = data.value,
                    image = { it.coverAssetId?.let(client::thumbnailUrl) },
                    label = { it.name },
                    caption = { pluralStringResource(R.plurals.immich_item_count, it.assetCount, it.assetCount) },
                    circle = false
                ) { state.album = it.id to it.name }
            }
        }
        else -> {
            val open = state.person
            if (open != null) {
                ImmichBackRow(open.second) { state.person = null }
                ImmichAssetSection(client, ImmichSource.PERSON, open.first, count = 200) { list, i -> state.viewing = list to i }
            } else {
                val data = rememberServiceData(key = "people", every = null, initial = emptyList()) { client.people() }
                if (data.value.isEmpty()) HomelabEmptyState("mdi:account-group", data.error ?: stringResource(if (data.loading) R.string.homelab_loading else R.string.immich_no_people))
                ImmichTileGrid(
                    items = data.value,
                    image = { client.personUrl(it.id) },
                    label = { it.name },
                    caption = { null },
                    circle = true
                ) { state.person = it.id to it.name }
            }
        }
    }
}

@Composable
private fun ImmichAssetSection(client: ImmichClient, source: ImmichSource, target: String?, count: Int = 120, onOpen: (List<ImmichAsset>, Int) -> Unit) {
    val data = rememberServiceData(key = source to target, every = null, initial = emptyList<ImmichAsset>()) { client.assets(source, target, count) }
    if (data.value.isEmpty()) {
        HomelabEmptyState(immichSourceIcon(source), data.error ?: stringResource(if (data.loading) R.string.homelab_loading else R.string.immich_no_photos))
        return
    }
    data.value.groupBy { it.takenAt?.toLocalDate() }.forEach { (day, items) ->
        HomelabSectionLabel(day?.let { immichDateFormat.format(it) } ?: "", items.size.toString())
        ImmichThumbGrid(client, items) { i -> onOpen(data.value, data.value.indexOf(items[i])) }
    }
}

@Composable
private fun ImmichBackRow(title: String, onBack: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    Row(
        Modifier.fillMaxWidth().clip(itemCornerShape()).clickable(onClick = onBack).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MdiIcon("mdi:arrow-left", tint = appColors.onSurface, size = 20.dp)
        Text(title, color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Four thumbnails per row. */
@Composable
private fun ImmichThumbGrid(client: ImmichClient, assets: List<ImmichAsset>, onOpen: (Int) -> Unit) {
    val appColors = LocalHKIAppColors.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        assets.chunked(4).forEachIndexed { row, chunk ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (0 until 4).forEach { c ->
                    val asset = chunk.getOrNull(c)
                    Box(Modifier.weight(1f).aspectRatio(1f)) {
                        if (asset != null) {
                            Box(
                                Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(appColors.subtleSurface)
                                    .clickable { onOpen(row * 4 + c) }
                            ) {
                                AsyncImage(client.thumbnailUrl(asset.id), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                if (asset.isVideo) {
                                    Row(
                                        Modifier.align(Alignment.BottomEnd).padding(3.dp).background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(6.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        MdiIcon("mdi:play", tint = Color.White, size = 10.dp)
                                        immichDurationLabel(asset.duration)?.let { Text(it, color = Color.White, style = MaterialTheme.typography.labelSmall) }
                                    }
                                }
                                if (asset.isFavorite) MdiIcon("mdi:heart", tint = Color.White, size = 12.dp, modifier = Modifier.align(Alignment.TopEnd).padding(3.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Albums or people: a picture with a name, three per row. */
@Composable
private fun <T> ImmichTileGrid(
    items: List<T>,
    image: (T) -> String?,
    label: (T) -> String,
    caption: @Composable (T) -> String?,
    circle: Boolean,
    onOpen: (T) -> Unit,
) {
    val appColors = LocalHKIAppColors.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.chunked(3).forEach { chunk ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (0 until 3).forEach { c ->
                    val item = chunk.getOrNull(c)
                    Column(Modifier.weight(1f).clip(itemCornerShape()).then(if (item != null) Modifier.clickable { onOpen(item) } else Modifier)) {
                        if (item != null) {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(1f)
                                    .clip(if (circle) CircleShape else RoundedCornerShape(10.dp))
                                    .background(appColors.subtleSurface),
                                contentAlignment = Alignment.Center
                            ) {
                                MdiIcon(if (circle) "mdi:account" else "mdi:image-album", tint = appColors.onMuted, size = 28.dp)
                                image(item)?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                label(item), color = appColors.onSurface, style = MaterialTheme.typography.labelMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = if (circle) androidx.compose.ui.text.style.TextAlign.Center else null
                            )
                            caption(item)?.let { Text(it, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
                        }
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Viewer
// ─────────────────────────────────────────────────────────────────────────────

/** Swipe through [assets] at preview size; videos play inline. Favourite and open in Immich. */
@Composable
private fun ImmichViewerDialog(client: ImmichClient, assets: List<ImmichAsset>, start: Int, memory: Boolean, onDismiss: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = start.coerceIn(0, (assets.size - 1).coerceAtLeast(0))) { assets.size }
    var favorites by remember(assets) { mutableStateOf(assets.associate { it.id to it.isFavorite }) }
    val asset = assets.getOrNull(pager.currentPage)
    AlertDialog(
        onDismissRequest = onDismiss,
        dismissOnTapOutside = true,
        title = {
            Text(
                asset?.let { immichCaption(it, memory) }?.ifBlank { null } ?: asset?.fileName ?: "",
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // While a photo is zoomed in, drags pan it instead of swiping to the next one; zoom
                // back out (pinch or double tap) to swipe again.
                var zoomed by remember { mutableStateOf(false) }
                HorizontalPager(
                    pager,
                    Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(RoundedCornerShape(12.dp)).background(Color.Black),
                    userScrollEnabled = !zoomed
                ) { page ->
                    val item = assets[page]
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (item.isVideo && page == pager.currentPage) {
                            ImmichVideo(client, item)
                        } else if (item.isVideo) {
                            AsyncImage(client.previewUrl(item.id), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                            MdiIcon("mdi:play-circle", tint = Color.White, size = 48.dp)
                        } else {
                            ZoomableBox(
                                Modifier.fillMaxSize(),
                                resetKey = pager.currentPage,
                                onZoomedChange = { if (page == pager.currentPage) zoomed = it }
                            ) {
                                AsyncImage(client.previewUrl(item.id), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                            }
                        }
                    }
                }
                if (asset != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            listOfNotNull(asset.description, asset.camera, asset.fileName).firstOrNull()?.let {
                                Text(it, color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            if (assets.size > 1) Text("${pager.currentPage + 1} / ${assets.size}", color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                        }
                        val fav = favorites[asset.id] == true
                        IconButton(onClick = {
                            favorites = favorites + (asset.id to !fav)
                            scope.launch {
                                runCatching { client.setFavorite(asset.id, !fav) }.onFailure {
                                    favorites = favorites + (asset.id to fav)
                                    android.widget.Toast.makeText(context, it.message ?: "", android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }
                        }) { MdiIcon(if (fav) "mdi:heart" else "mdi:heart-outline", tint = if (fav) Color(0xFFE5484D) else appColors.onSurface, size = 24.dp) }
                        IconButton(onClick = {
                            val _ = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, client.webUrl(asset.id).toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }) { MdiIcon("mdi:open-in-new", tint = appColors.onSurface, size = 22.dp) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_close_bbfa773)) } }
    )
}

@Composable
private fun ImmichVideo(client: ImmichClient, asset: ImmichAsset) {
    var failed by remember(asset.id) { mutableStateOf(false) }
    if (failed) {
        Text(stringResource(R.string.protect_clip_failed), color = Color.White, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp))
        return
    }
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { ctx ->
            android.widget.VideoView(ctx).apply {
                setOnErrorListener { _, _, _ -> failed = true; true }
                setOnPreparedListener { mp -> mp.isLooping = true; start() }
                setOnClickListener { if (isPlaying) pause() else start() }
                setVideoURI(client.videoUrl(asset.id).toUri(), client.headers())
            }
        },
        onRelease = { it.stopPlayback() },
        modifier = Modifier.fillMaxSize()
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// Widget settings
// ─────────────────────────────────────────────────────────────────────────────

/** Display, picture source (with the album or person) and slideshow interval for an Immich card. */
@Composable
internal fun ImmichWidgetOptions(
    display: String?,
    options: Map<String, String>,
    onDisplay: (String?) -> Unit,
    onOptions: (Map<String, String>) -> Unit,
) {
    val appColors = LocalHKIAppColors.current
    val config = rememberImmichConfig()
    val mode = display ?: IMMICH_DISPLAY_SLIDESHOW
    val source = ImmichSource.of(options[IMMICH_OPT_SOURCE])
    val target = options[IMMICH_OPT_TARGET]

    if (config?.isConfigured != true) {
        Text(stringResource(R.string.homelab_requires_immich), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
        return
    }
    val client = remember(config) { ImmichClient(config) }

    com.jimz011apps.hki7.ui.components.SettingsSubcategory(stringResource(R.string.homelab_display_title), stringResource(R.string.immich_display_subtitle))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(
            IMMICH_DISPLAY_SLIDESHOW to R.string.immich_display_slideshow,
            IMMICH_DISPLAY_GRID to R.string.immich_display_grid,
            IMMICH_DISPLAY_STATS to R.string.immich_display_stats,
        ).forEach { (key, label) ->
            FilterChip(selected = mode == key, onClick = { onDisplay(key.takeUnless { it == IMMICH_DISPLAY_SLIDESHOW }) }, label = { Text(stringResource(label)) })
        }
    }
    if (mode == IMMICH_DISPLAY_STATS) return

    Text(stringResource(R.string.immich_source_title), style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ImmichSource.entries.forEach { s ->
            FilterChip(
                selected = source == s,
                onClick = { onOptions(options + (IMMICH_OPT_SOURCE to s.key) - IMMICH_OPT_TARGET - IMMICH_OPT_TARGET_NAME) },
                label = { Text(immichSourceLabel(s, null)) },
                leadingIcon = { MdiIcon(immichSourceIcon(s), size = 16.dp) }
            )
        }
    }
    if (source == ImmichSource.ALBUM) {
        val albums = rememberServiceData(key = config, every = null, initial = emptyList()) { client.albums() }
        ImmichPickList(
            loading = albums.loading, error = albums.error,
            items = albums.value.map { Triple(it.id, it.name, it.coverAssetId?.let(client::thumbnailUrl)) },
            selected = target, circle = false
        ) { id, name -> onOptions(options + (IMMICH_OPT_TARGET to id) + (IMMICH_OPT_TARGET_NAME to name)) }
    }
    if (source == ImmichSource.PERSON) {
        val people = rememberServiceData(key = config, every = null, initial = emptyList()) { client.people() }
        ImmichPickList(
            loading = people.loading, error = people.error,
            items = people.value.map { Triple(it.id, it.name, client.personUrl(it.id)) },
            selected = target, circle = true
        ) { id, name -> onOptions(options + (IMMICH_OPT_TARGET to id) + (IMMICH_OPT_TARGET_NAME to name)) }
    }
    Text(stringResource(R.string.immich_opens_title), style = MaterialTheme.typography.labelLarge)
    val opens = options[IMMICH_OPT_OPENS] ?: if (mode == IMMICH_DISPLAY_GRID) IMMICH_OPENS_SOURCE else IMMICH_OPENS_PHOTO
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(
            IMMICH_OPENS_PHOTO to stringResource(R.string.immich_opens_photo),
            IMMICH_OPENS_SOURCE to immichSourceLabel(source, options[IMMICH_OPT_TARGET_NAME]),
            IMMICH_OPENS_LIBRARY to stringResource(R.string.immich_opens_library),
        ).forEach { (key, label) ->
            FilterChip(selected = opens == key, onClick = { onOptions(options + (IMMICH_OPT_OPENS to key)) }, label = { Text(label) })
        }
    }
    if (mode == IMMICH_DISPLAY_SLIDESHOW) {
        HomelabIntervalPicker(stringResource(R.string.immich_interval_title), options, IMMICH_DEFAULT_INTERVAL, onOptions)
    }
}

@Composable
private fun ImmichPickList(
    loading: Boolean,
    error: String?,
    items: List<Triple<String, String, String?>>,
    selected: String?,
    circle: Boolean,
    onPick: (String, String) -> Unit,
) {
    val appColors = LocalHKIAppColors.current
    when {
        items.isEmpty() && loading -> Text(stringResource(R.string.homelab_loading), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
        items.isEmpty() -> Text(error ?: stringResource(R.string.immich_nothing_to_pick), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { (id, name, image) ->
            val isSelected = id == selected
            Row(
                Modifier.fillMaxWidth().clip(itemCornerShape())
                    .background(if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent)
                    .clickable { onPick(id, name) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(Modifier.size(36.dp).clip(if (circle) CircleShape else RoundedCornerShape(8.dp)).background(appColors.subtleSurface)) {
                    image?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
                Text(name, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (isSelected) MdiIcon("mdi:check", tint = MaterialTheme.colorScheme.primary, size = 18.dp)
            }
        }
    }
}
