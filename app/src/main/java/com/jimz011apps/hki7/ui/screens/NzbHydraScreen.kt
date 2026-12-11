package com.jimz011apps.hki7.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.NZB_DOWNLOADER_HYDRA
import com.jimz011apps.hki7.data.NZB_DOWNLOADER_NZBGET
import com.jimz011apps.hki7.data.NZB_DOWNLOADER_SABNZBD
import com.jimz011apps.hki7.data.NzbCategory
import com.jimz011apps.hki7.data.NzbHydraClient
import com.jimz011apps.hki7.data.NzbHydraConfig
import com.jimz011apps.hki7.data.NzbHydraStore
import com.jimz011apps.hki7.data.NzbSearchResult
import com.jimz011apps.hki7.data.formatBytes
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.components.HKIPage
import com.jimz011apps.hki7.ui.components.LocalMediaPlayerBarInset
import com.jimz011apps.hki7.ui.components.LocalOpenSettingsRoute
import com.jimz011apps.hki7.ui.components.SETTINGS_ROUTE_NZBHYDRA
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.components.surfaceGradient
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.ZonedDateTime
import com.jimz011apps.hki7.ui.components.ModernAlertDialog as AlertDialog

const val NZBHYDRA_PAGE_KEY = "nzbhydra"

private val SentGreen = Color(0xFF34C759)

/** Quality tags picked out of release names, offered as quick filters. */
private val QUALITY_TAGS = listOf("2160p", "1080p", "720p", "480p")

private enum class HydraSort { RELEVANCE, NEWEST, LARGEST, SMALLEST, GRABS }

@Composable
fun NzbHydraScreen(viewModel: MainViewModel, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val appColors = LocalHKIAppColors.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val config by remember(context) { NzbHydraStore.configFlow(context) }.collectAsState(initial = null)
    val recent by remember(context) { NzbHydraStore.recentSearchesFlow(context) }.collectAsState(initial = emptyList())
    val demo = viewModel.isDemoMode()
    val openSettings = LocalOpenSettingsRoute.current

    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf(NzbCategory.ALL) }
    var sort by rememberSaveable { mutableStateOf(HydraSort.RELEVANCE) }
    var quality by rememberSaveable { mutableStateOf<String?>(null) }
    var hidePassworded by rememberSaveable { mutableStateOf(true) }
    var results by remember { mutableStateOf<List<NzbSearchResult>>(emptyList()) }
    var total by remember { mutableStateOf<Int?>(null) }
    var searchedFor by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<NzbSearchResult?>(null) }
    var sent by remember { mutableStateOf(setOf<String>()) }
    var zoomed by remember { mutableStateOf<String?>(null) }

    val effectiveConfig = config?.let { if (demo && !it.isConfigured) it.copy(url = "http://demo.nzbhydra", apiKey = "demo", downloaderType = NZB_DOWNLOADER_SABNZBD, downloaderUrl = "http://demo.sabnzbd", downloaderApiKey = "demo") else it }
    val client = remember(effectiveConfig, demo) { effectiveConfig?.let { NzbHydraClient.forConfig(it, demo) } }

    fun runSearch(text: String = query, more: Boolean = false) {
        val c = client ?: return
        val q = text.trim()
        if (q.isEmpty()) return
        focus.clearFocus()
        if (more) loadingMore = true else { loading = true; results = emptyList(); total = null }
        error = null
        scope.launch {
            runCatching { c.search(q, category, offset = if (more) results.size else 0) }
                .onSuccess { page ->
                    results = if (more) (results + page.results).distinctBy { it.guid ?: it.link } else page.results
                    total = page.total
                    searchedFor = q
                    NzbHydraStore.rememberSearch(context, q)
                }
                .onFailure { error = it.message ?: it.toString() }
            loading = false
            loadingMore = false
        }
    }

    val shown = remember(results, sort, quality, hidePassworded) {
        val filtered = results
            .filter { !hidePassworded || !it.passworded }
            .filter { quality == null || it.title.contains(quality!!, ignoreCase = true) }
        when (sort) {
            HydraSort.RELEVANCE -> filtered
            HydraSort.NEWEST -> filtered.sortedByDescending { it.publishedAt?.toInstant() }
            HydraSort.LARGEST -> filtered.sortedByDescending { it.sizeBytes ?: 0 }
            HydraSort.SMALLEST -> filtered.sortedBy { it.sizeBytes ?: Long.MAX_VALUE }
            HydraSort.GRABS -> filtered.sortedByDescending { it.grabs ?: 0 }
        }
    }

    HKIPage(
        viewModel = viewModel,
        title = stringResource(R.string.nzbhydra_title),
        subtitle = when {
            searchedFor != null -> pluralStringResource(R.plurals.nzbhydra_results_for, results.size, results.size, searchedFor ?: "")
            else -> stringResource(R.string.nzbhydra_subtitle)
        },
        pageKey = NZBHYDRA_PAGE_KEY,
        onBack = onBack,
        pageSettingsTitle = stringResource(R.string.nzbhydra_page_settings),
        showBadgeBar = false,
        headerBar = if (effectiveConfig?.isConfigured != true) null else ({
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.nzbhydra_search_hint)) },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, stringResource(R.string.ui_clear_719ea39)) }
                    },
                    singleLine = true,
                    shape = itemCornerShape(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { runSearch() })
                )
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NzbCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = {
                                category = cat
                                if (searchedFor != null) runSearch(searchedFor!!)
                            },
                            label = { Text(categoryLabel(cat)) },
                            leadingIcon = { MdiIcon(categoryIcon(cat), size = 16.dp) }
                        )
                    }
                }
            }
        }),
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                config == null -> Unit
                effectiveConfig?.isConfigured != true -> HydraSetupPrompt { openSettings?.invoke(SETTINGS_ROUTE_NZBHYDRA) }
                else -> {
                    val listState = rememberLazyListState()
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp + LocalMediaPlayerBarInset.current),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (demo && config?.isConfigured != true) item {
                            Text(stringResource(R.string.nzbhydra_demo_note), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                        }
                        if (effectiveConfig.hasDownloader.not()) item {
                            HomelabRow(onClick = { openSettings?.invoke(SETTINGS_ROUTE_NZBHYDRA) }) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    MdiIcon("mdi:alert-circle-outline", tint = Color(0xFFFF9F0A), size = 20.dp)
                                    Text(stringResource(R.string.nzbhydra_no_downloader), color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                        when {
                            loading -> item { HydraLoading() }
                            error != null -> item {
                                val signIn = rememberServiceSignIn(SETTINGS_ROUTE_NZBHYDRA, error)
                                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                    HomelabEmptyState("mdi:alert-circle-outline", stringResource(R.string.nzbhydra_error, error ?: ""))
                                    if (signIn != null) androidx.compose.material3.FilledTonalButton(onClick = signIn.open) {
                                        Text(stringResource(R.string.homelab_service_sign_in))
                                    }
                                }
                            }
                            searchedFor == null -> item {
                                HydraStart(recent, onPick = { query = it; runSearch(it) }, onClear = { scope.launch { NzbHydraStore.clearRecentSearches(context) } })
                            }
                            else -> {
                                item {
                                    HydraResultTools(
                                        sort = sort, onSort = { sort = it },
                                        quality = quality, onQuality = { quality = it },
                                        hidePassworded = hidePassworded, onHidePassworded = { hidePassworded = it },
                                        shownCount = shown.size, total = total ?: results.size
                                    )
                                }
                                if (shown.isEmpty()) item {
                                    HomelabEmptyState("mdi:magnify-close", stringResource(R.string.nzbhydra_no_results))
                                }
                                items(shown, key = { it.guid ?: it.link }) { result ->
                                    HydraResultCard(
                                        result = result,
                                        isSent = (result.guid ?: result.link) in sent,
                                        canSend = effectiveConfig.hasDownloader,
                                        onClick = { selected = result },
                                        onImageClick = { zoomed = it }
                                    )
                                }
                                val more = (total ?: 0) > results.size
                                if (more) item {
                                    OutlinedButton(onClick = { runSearch(searchedFor!!, more = true) }, enabled = !loadingMore, modifier = Modifier.fillMaxWidth()) {
                                        if (loadingMore) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                        else Text(pluralStringResource(R.plurals.nzbhydra_load_more, (total ?: 0) - results.size, (total ?: 0) - results.size))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selected?.let { result ->
        HydraSendDialog(
            result = result,
            config = effectiveConfig ?: NzbHydraConfig(),
            client = client,
            alreadySent = (result.guid ?: result.link) in sent,
            onSent = { sent = sent + (result.guid ?: result.link) },
            onDismiss = { selected = null },
            onImageClick = { zoomed = it }
        )
    }
    zoomed?.let { HydraImagePopup(it) { zoomed = null } }
}

@Composable
private fun categoryLabel(cat: NzbCategory): String = stringResource(
    when (cat) {
        NzbCategory.ALL -> R.string.nzbhydra_cat_all
        NzbCategory.MOVIES -> R.string.nzbhydra_cat_movies
        NzbCategory.TV -> R.string.nzbhydra_cat_tv
        NzbCategory.AUDIO -> R.string.nzbhydra_cat_audio
        NzbCategory.BOOKS -> R.string.nzbhydra_cat_books
        NzbCategory.CONSOLE -> R.string.nzbhydra_cat_console
        NzbCategory.PC -> R.string.nzbhydra_cat_pc
        NzbCategory.OTHER -> R.string.nzbhydra_cat_other
    }
)

private fun categoryIcon(cat: NzbCategory) = when (cat) {
    NzbCategory.ALL -> "mdi:all-inclusive"
    NzbCategory.MOVIES -> "mdi:movie-open"
    NzbCategory.TV -> "mdi:television-classic"
    NzbCategory.AUDIO -> "mdi:music"
    NzbCategory.BOOKS -> "mdi:book-open-variant"
    NzbCategory.CONSOLE -> "mdi:gamepad-variant"
    NzbCategory.PC -> "mdi:laptop"
    NzbCategory.OTHER -> "mdi:dots-horizontal-circle"
}

/** Category of a result from its Newznab id, for the icon on its card. */
private fun categoryForId(id: String?): NzbCategory = when (id?.firstOrNull()) {
    '2' -> NzbCategory.MOVIES
    '5' -> NzbCategory.TV
    '3' -> NzbCategory.AUDIO
    '7' -> NzbCategory.BOOKS
    '1' -> NzbCategory.CONSOLE
    '4' -> NzbCategory.PC
    else -> NzbCategory.OTHER
}

@Composable
private fun ageLabel(at: ZonedDateTime?): String? {
    at ?: return null
    val d = Duration.between(at, ZonedDateTime.now())
    return when {
        d.toDays() >= 365 -> stringResource(R.string.nzbhydra_age_years, d.toDays() / 365)
        d.toDays() >= 1 -> stringResource(R.string.nzbhydra_age_days, d.toDays())
        d.toHours() >= 1 -> stringResource(R.string.nzbhydra_age_hours, d.toHours())
        else -> stringResource(R.string.nzbhydra_age_minutes, d.toMinutes().coerceAtLeast(1))
    }
}

@Composable
private fun HydraSetupPrompt(onOpenSettings: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        HomelabIconBadge("mdi:magnify-scan", MaterialTheme.colorScheme.primary, 64.dp)
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.nzbhydra_setup_title), color = appColors.onSurface, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.nzbhydra_setup_body), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onOpenSettings) { Text(stringResource(R.string.nzbhydra_open_settings)) }
    }
}

@Composable
private fun HydraLoading() {
    val appColors = LocalHKIAppColors.current
    Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.nzbhydra_searching), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun HydraStart(recent: List<String>, onPick: (String) -> Unit, onClear: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (recent.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.nzbhydra_recent), color = appColors.onMuted, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = onClear) { Text(stringResource(R.string.ui_clear_719ea39)) }
            }
            recent.forEach { q ->
                HomelabRow(onClick = { onPick(q) }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MdiIcon("mdi:history", tint = appColors.onMuted, size = 18.dp)
                        Text(q, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        MdiIcon("mdi:arrow-top-left", tint = appColors.onMuted, size = 16.dp)
                    }
                }
            }
        } else {
            HomelabEmptyState("mdi:magnify", stringResource(R.string.nzbhydra_start_hint))
        }
    }
}

@Composable
private fun HydraResultTools(
    sort: HydraSort, onSort: (HydraSort) -> Unit,
    quality: String?, onQuality: (String?) -> Unit,
    hidePassworded: Boolean, onHidePassworded: (Boolean) -> Unit,
    shownCount: Int, total: Int
) {
    val appColors = LocalHKIAppColors.current
    var sortMenu by remember { mutableStateOf(false) }
    val sortLabels = mapOf(
        HydraSort.RELEVANCE to stringResource(R.string.nzbhydra_sort_relevance),
        HydraSort.NEWEST to stringResource(R.string.nzbhydra_sort_newest),
        HydraSort.LARGEST to stringResource(R.string.nzbhydra_sort_largest),
        HydraSort.SMALLEST to stringResource(R.string.nzbhydra_sort_smallest),
        HydraSort.GRABS to stringResource(R.string.nzbhydra_sort_grabs)
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.nzbhydra_showing, shownCount, total),
                color = appColors.onMuted, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f)
            )
            Box {
                TextButton(onClick = { sortMenu = true }) {
                    MdiIcon("mdi:sort", size = 16.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(sortLabels.getValue(sort))
                }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    HydraSort.entries.forEach { option ->
                        DropdownMenuItem(text = { Text(sortLabels.getValue(option)) }, onClick = { onSort(option); sortMenu = false })
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            QUALITY_TAGS.forEach { tag ->
                FilterChip(selected = quality == tag, onClick = { onQuality(if (quality == tag) null else tag) }, label = { Text(tag) })
            }
            FilterChip(
                selected = hidePassworded,
                onClick = { onHidePassworded(!hidePassworded) },
                label = { Text(stringResource(R.string.nzbhydra_hide_passworded)) },
                leadingIcon = { MdiIcon("mdi:lock-off", size = 16.dp) }
            )
        }
    }
}

/** A result's cover art, small: tapping it opens [HydraImagePopup]. */
@Composable
internal fun HydraResultImage(url: String, width: androidx.compose.ui.unit.Dp, onClick: (String) -> Unit) {
    val appColors = LocalHKIAppColors.current
    coil3.compose.AsyncImage(
        url, null,
        Modifier.width(width).aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(8.dp))
            .background(appColors.subtleSurface)
            .clickable { onClick(url) },
        contentScale = androidx.compose.ui.layout.ContentScale.Crop
    )
}

/** The cover art full size, over everything; any tap closes it. */
@Composable
internal fun HydraImagePopup(url: String, onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.85f)).clickable(onClick = onDismiss).padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            coil3.compose.AsyncImage(
                url, null,
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)),
                contentScale = androidx.compose.ui.layout.ContentScale.FillWidth
            )
        }
    }
}

@Composable
internal fun HydraResultCard(result: NzbSearchResult, isSent: Boolean, canSend: Boolean, onClick: () -> Unit, onImageClick: (String) -> Unit = {}) {
    val appColors = LocalHKIAppColors.current
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = itemCornerShape(),
        color = Color.Transparent,
        shadowElevation = 2.dp
    ) {
        Row(
            Modifier.background(surfaceGradient(appColors.elevated)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (result.imageUrl != null) HydraResultImage(result.imageUrl, 44.dp, onImageClick)
            else HomelabIconBadge(categoryIcon(categoryForId(result.categoryId)), MaterialTheme.colorScheme.primary, 36.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    result.title.replace('.', ' ').replace('_', ' '),
                    color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    result.sizeBytes?.let { HydraMetaChip("mdi:harddisk", formatBytes(it.toDouble())) }
                    ageLabel(result.publishedAt)?.let { HydraMetaChip("mdi:clock-outline", it) }
                    result.grabs?.takeIf { it > 0 }?.let { HydraMetaChip("mdi:download", it.toString()) }
                }
                val footer = listOfNotNull(result.indexer, result.category).joinToString("  ·  ")
                if (footer.isNotEmpty() || result.passworded) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (result.passworded) MdiIcon("mdi:lock", tint = Color(0xFFFF9F0A), size = 12.dp)
                        Text(footer, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (isSent) {
                Box(Modifier.size(36.dp).background(SentGreen.copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) {
                    MdiIcon("mdi:check", tint = SentGreen, size = 20.dp)
                }
            } else if (canSend) {
                FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(36.dp)) { MdiIcon("mdi:send", size = 18.dp) }
            }
        }
    }
}

@Composable
private fun HydraMetaChip(icon: String, text: String) {
    val appColors = LocalHKIAppColors.current
    Surface(color = appColors.subtleSurface, shape = RoundedCornerShape(8.dp)) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            MdiIcon(icon, tint = appColors.onMuted, size = 12.dp)
            Text(text, color = appColors.onSurface, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

private enum class SendState { IDLE, SENDING, SENT, FAILED }

@Composable
internal fun HydraSendDialog(
    result: NzbSearchResult,
    config: NzbHydraConfig,
    client: NzbHydraClient?,
    alreadySent: Boolean,
    onSent: () -> Unit,
    onDismiss: () -> Unit,
    onImageClick: (String) -> Unit = {}
) {
    val appColors = LocalHKIAppColors.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(if (alreadySent) SendState.SENT else SendState.IDLE) }
    var message by remember { mutableStateOf<String?>(null) }
    var categories by remember { mutableStateOf<List<String>>(emptyList()) }
    var category by remember { mutableStateOf(config.defaultCategory) }
    val downloaderName = when (config.downloaderType) {
        NZB_DOWNLOADER_SABNZBD -> "SABnzbd"
        NZB_DOWNLOADER_NZBGET -> "NZBGet"
        NZB_DOWNLOADER_HYDRA -> "NZBHydra"
        else -> null
    }
    LaunchedEffect(client) {
        if (client != null && config.hasDownloader) {
            categories = client.downloaderCategories()
            // Pre-pick the category that matches the result, the way Hydra itself maps them.
            if (category.isBlank()) {
                val wanted = when (categoryForId(result.categoryId)) {
                    NzbCategory.MOVIES -> listOf("movie", "film")
                    NzbCategory.TV -> listOf("tv", "serie", "show")
                    NzbCategory.AUDIO -> listOf("music", "audio")
                    NzbCategory.BOOKS -> listOf("book", "ebook")
                    else -> emptyList()
                }
                categories.firstOrNull { c -> wanted.any { c.contains(it, ignoreCase = true) } }?.let { category = it }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        dismissOnTapOutside = true,
        icon = { MdiIcon(categoryIcon(categoryForId(result.categoryId)), tint = MaterialTheme.colorScheme.primary, size = 24.dp) },
        title = { Text(stringResource(R.string.nzbhydra_send_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    result.imageUrl?.let { HydraResultImage(it, 72.dp, onImageClick) }
                    Text(result.title, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                }
                HomelabRow {
                    Row {
                        HomelabStat(result.sizeBytes?.let { formatBytes(it.toDouble()) } ?: "—", stringResource(R.string.nzbhydra_size), "mdi:harddisk")
                        HomelabStat(ageLabel(result.publishedAt) ?: "—", stringResource(R.string.nzbhydra_age), "mdi:clock-outline")
                        HomelabStat(result.grabs?.toString() ?: "—", stringResource(R.string.nzbhydra_grabs), "mdi:download")
                    }
                    val extra = listOfNotNull(
                        result.indexer?.let { stringResource(R.string.nzbhydra_indexer_value, it) },
                        result.category,
                        result.files?.let { stringResource(R.string.nzbhydra_files_value, it) }
                    ).joinToString("  ·  ")
                    if (extra.isNotEmpty()) Text(extra, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                    if (result.passworded) Text(stringResource(R.string.nzbhydra_passworded), color = Color(0xFFFF9F0A), style = MaterialTheme.typography.labelSmall)
                }
                if (!config.hasDownloader) {
                    Text(stringResource(R.string.nzbhydra_no_downloader), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                } else {
                    if (categories.isNotEmpty()) {
                        Text(stringResource(R.string.nzbhydra_category), color = appColors.onSurface, style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = category.isBlank(), onClick = { category = "" }, label = { Text(stringResource(R.string.nzbhydra_category_default)) })
                            categories.forEach { c ->
                                FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c) })
                            }
                        }
                    }
                    Text(
                        stringResource(R.string.nzbhydra_send_note, downloaderName ?: ""),
                        color = appColors.onMuted, style = MaterialTheme.typography.labelSmall
                    )
                }
                AnimatedVisibility(state == SendState.SENT || state == SendState.FAILED) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MdiIcon(
                            if (state == SendState.SENT) "mdi:check-circle" else "mdi:alert-circle",
                            tint = if (state == SendState.SENT) SentGreen else MaterialTheme.colorScheme.error, size = 20.dp
                        )
                        Text(
                            if (state == SendState.SENT) stringResource(R.string.nzbhydra_sent, downloaderName ?: "")
                            else stringResource(R.string.nzbhydra_send_failed, message ?: ""),
                            color = appColors.onSurface, style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val c = client ?: return@Button
                    state = SendState.SENDING
                    scope.launch {
                        runCatching { c.send(result, category) }
                            .onSuccess { state = SendState.SENT; onSent() }
                            .onFailure { state = SendState.FAILED; message = it.message }
                    }
                },
                enabled = config.hasDownloader && client != null && state != SendState.SENDING
            ) {
                if (state == SendState.SENDING) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(8.dp))
                }
                MdiIcon(if (state == SendState.SENT) "mdi:send-check" else "mdi:send", size = 16.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    when (state) {
                        SendState.SENT -> stringResource(R.string.nzbhydra_send_again)
                        else -> stringResource(R.string.nzbhydra_send_to, downloaderName ?: stringResource(R.string.nzbhydra_downloader))
                    }
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_close_bbfa773)) } }
    )
}
