package com.jimz011apps.hki7.ui.screens

import com.jimz011apps.hki7.ui.components.HKIStandardSlider
import kotlin.time.Duration.Companion.milliseconds
import androidx.core.net.toUri
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.ConnectedService
import com.jimz011apps.hki7.data.ConnectedServiceStore
import com.jimz011apps.hki7.data.HKIHomelabWidget
import com.jimz011apps.hki7.data.StashClient
import com.jimz011apps.hki7.data.StashScene
import com.jimz011apps.hki7.data.StashSort
import com.jimz011apps.hki7.data.StashStats
import com.jimz011apps.hki7.data.StashTile
import com.jimz011apps.hki7.data.formatServiceBytes
import com.jimz011apps.hki7.data.formatStashDuration
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.components.HKIPage
import com.jimz011apps.hki7.ui.components.LocalMediaPlayerBarInset
import com.jimz011apps.hki7.ui.components.LocalOpenSettingsRoute
import com.jimz011apps.hki7.ui.components.LocalOpenTopLevelRoute
import com.jimz011apps.hki7.ui.components.SettingsTabRow
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.minutes
import com.jimz011apps.hki7.ui.components.ModernAlertDialog as AlertDialog

const val STASH_PAGE_KEY = "stash"
const val STASH_DISPLAY_RECENT = "recent"
const val STASH_DISPLAY_RANDOM = "random"
const val STASH_DISPLAY_PLAYED = "played"
const val STASH_DISPLAY_STATS = "stats"
const val STASH_OPT_BLUR = "blur"

private const val STASH_TAB_RECENT = "recent"
private const val STASH_TAB_PLAYED = "played"
private const val STASH_TAB_RANDOM = "random"
private const val STASH_TAB_PERFORMERS = "performers"
private const val STASH_TAB_STUDIOS = "studios"

private fun displaySort(display: String?) = when (display) {
    STASH_DISPLAY_RANDOM -> StashSort.RANDOM
    STASH_DISPLAY_PLAYED -> StashSort.PLAYED
    else -> StashSort.RECENT
}

/** Whether Stash pictures are blurred until opened, per home; the page header toggles it. */
@Composable
private fun rememberStashBlur(): Pair<Boolean, (Boolean) -> Unit> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val blur by remember(context) { ConnectedServiceStore.optionFlow(context, ConnectedService.STASH, STASH_OPT_BLUR) }.collectAsState(initial = null)
    return (blur == "true") to { on -> scope.launch { ConnectedServiceStore.setOption(context, ConnectedService.STASH, STASH_OPT_BLUR, on.toString()) } }
}

private fun Modifier.stashBlur(on: Boolean) = if (on) this.blur(24.dp) else this

// ─────────────────────────────────────────────────────────────────────────────
// Widget
// ─────────────────────────────────────────────────────────────────────────────

@Composable
internal fun StashHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val config = rememberServiceConfig(ConnectedService.STASH)
    val title = stringResource(R.string.homelab_stash_title)
    if (config?.isConfigured(ConnectedService.STASH) != true) {
        ServiceSetupCard(widget, ConnectedService.STASH, title, isEditMode)
        return
    }
    val appColors = LocalHKIAppColors.current
    val client = remember(config) { StashClient(config) }
    val display = widget.displayMode ?: STASH_DISPLAY_RECENT
    val blur = widget.options[STASH_OPT_BLUR] == "true"
    val openPage = LocalOpenTopLevelRoute.current
    var dialog by remember(widget.id) { mutableStateOf<StashScene?>(null) }

    if (display == STASH_DISPLAY_STATS) {
        val stats = rememberServiceData(key = config, every = 30.minutes, initial = null as StashStats?, cacheKey = "stash-stats") { client.stats() }
        val s = stats.value
        HomelabCardFrame(
            widget = widget, icon = "mdi:filmstrip-box-multiple", title = title,
            failure = stats.error.takeIf { s == null }, settingsRoute = connectedServiceSettingsRoute(ConnectedService.STASH),
            status = s?.let { formatServiceBytes(it.scenesSize) }, statusColor = MaterialTheme.colorScheme.primary,
            onClick = if (isEditMode) null else ({ val _ = openPage?.invoke(com.jimz011apps.hki7.ui.Screen.Stash.route) }),
            hero = { square -> HomelabHeroValue("%,d".format(s?.scenes ?: 0), stringResource(R.string.stash_scenes), "mdi:filmstrip", square = square) }
        ) {
            if (s == null) {
                HomelabEmptyState("mdi:filmstrip-box-multiple", stats.error ?: stringResource(R.string.homelab_loading), Modifier.weight(1f))
                return@HomelabCardFrame
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth()) {
                HomelabStat("%,d".format(s.scenes), stringResource(R.string.stash_scenes), "mdi:filmstrip", big = true)
                HomelabStat(s.performers?.let { "%,d".format(it) } ?: "–", stringResource(R.string.stash_tab_performers), "mdi:account-star", big = true)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth()) {
                HomelabStat(formatStashHours(s.scenesDuration), stringResource(R.string.stash_duration), "mdi:clock-outline")
                HomelabStat(s.plays?.let { "%,d".format(it) } ?: "–", stringResource(R.string.stash_plays), "mdi:play")
                HomelabStat(s.studios?.let { "%,d".format(it) } ?: "–", stringResource(R.string.stash_tab_studios), "mdi:domain")
            }
        }
        return
    }

    val sort = displaySort(display)
    val data = rememberServiceData(key = config to sort, every = 30.minutes, initial = emptyList(), cacheKey = "stash-scenes") {
        client.scenes(sort, count = 12)
    }
    val scenes = data.value
    var index by remember(scenes) { mutableIntStateOf(0) }
    LaunchedEffect(scenes) {
        if (scenes.size < 2) return@LaunchedEffect
        while (true) { delay(8_000.milliseconds); index = (index + 1) % scenes.size }
    }
    val current = scenes.getOrNull(index)
    HomelabCardFrame(
        widget = widget, icon = "mdi:filmstrip-box-multiple", title = widget.title ?: stashDisplayLabel(display),
        failure = data.error.takeIf { scenes.isEmpty() }, settingsRoute = connectedServiceSettingsRoute(ConnectedService.STASH),
        status = current?.title ?: if (data.loading) stringResource(R.string.homelab_loading) else stringResource(R.string.stash_no_scenes),
        statusColor = MaterialTheme.colorScheme.primary,
        onClick = if (isEditMode) null else ({ dialog = current }),
        heroImage = current?.screenshot?.takeUnless { blur },
        fullBleed = true,
        hero = { square ->
            if (blur && current?.screenshot != null) {
                AsyncImage(current.screenshot, null, Modifier.fillMaxSize().stashBlur(true), contentScale = ContentScale.Crop)
            } else MdiIcon("mdi:filmstrip-box-multiple", tint = appColors.onMuted, size = if (square) 48.dp else 36.dp)
        }
    ) {}
    dialog?.let { scene -> StashSceneDialog(client, scene) { dialog = null } }
}

@Composable
private fun stashDisplayLabel(display: String?) = stringResource(
    when (display) {
        STASH_DISPLAY_RANDOM -> R.string.stash_tab_random
        STASH_DISPLAY_PLAYED -> R.string.stash_tab_played
        STASH_DISPLAY_STATS -> R.string.stash_display_stats
        else -> R.string.stash_tab_recent
    }
)

private fun formatStashHours(seconds: Double?): String = seconds?.let { "%,d h".format((it / 3600).toLong()) } ?: "–"

@Composable
internal fun StashWidgetOptions(display: String?, options: Map<String, String>, onDisplay: (String?) -> Unit, onOptions: (Map<String, String>) -> Unit) {
    val mode = display ?: STASH_DISPLAY_RECENT
    ServiceDisplayChoice(
        stringResource(R.string.stash_display_subtitle),
        listOf(STASH_DISPLAY_RECENT, STASH_DISPLAY_RANDOM, STASH_DISPLAY_PLAYED, STASH_DISPLAY_STATS).map { it to stashDisplayLabel(it) },
        mode
    ) { onDisplay(it.takeUnless { k -> k == STASH_DISPLAY_RECENT }) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.stash_blur), style = MaterialTheme.typography.labelLarge)
            Text(stringResource(R.string.stash_blur_hint), color = LocalHKIAppColors.current.onMuted, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = options[STASH_OPT_BLUR] == "true", onCheckedChange = { onOptions(options + (STASH_OPT_BLUR to it.toString())) })
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Page
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun StashScreen(viewModel: MainViewModel, onBack: (() -> Unit)? = null) {
    val config = rememberServiceConfig(ConnectedService.STASH)
    val openSettings = LocalOpenSettingsRoute.current
    val appColors = LocalHKIAppColors.current
    val focus = LocalFocusManager.current
    val client = remember(config) { config?.takeIf { it.isConfigured(ConnectedService.STASH) }?.let(::StashClient) }
    val (blur, setBlur) = rememberStashBlur()
    var tab by rememberSaveable { mutableStateOf(STASH_TAB_RECENT) }
    var query by rememberSaveable { mutableStateOf("") }
    var searched by rememberSaveable { mutableStateOf<String?>(null) }
    var performer by remember { mutableStateOf<StashTile?>(null) }
    var studio by remember { mutableStateOf<StashTile?>(null) }
    var open by remember { mutableStateOf<StashScene?>(null) }
    val stats = client?.let { c -> rememberServiceData(key = config, every = 30.minutes, initial = null as StashStats?, cacheKey = "stash-stats") { c.stats() } }

    HKIPage(
        viewModel = viewModel,
        title = stringResource(R.string.homelab_stash_title),
        subtitle = stats?.value?.let { s ->
            stringResource(R.string.stash_page_subtitle, "%,d".format(s.scenes), formatServiceBytes(s.scenesSize) ?: "–")
        } ?: stringResource(R.string.connected_apps_stash_subtitle),
        pageKey = STASH_PAGE_KEY,
        onBack = onBack,
        pageSettingsTitle = stringResource(R.string.stash_page_settings),
        showBadgeBar = false,
        headerBar = if (client == null) null else ({
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.stash_search_hint)) },
                        leadingIcon = { MdiIcon("mdi:magnify", size = 20.dp) },
                        trailingIcon = if (searched != null || query.isNotEmpty()) ({
                            androidx.compose.material3.IconButton(onClick = { query = ""; searched = null }) { MdiIcon("mdi:close", size = 18.dp) }
                        }) else null,
                        singleLine = true, modifier = Modifier.weight(1f), shape = itemCornerShape(),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { searched = query.trim().ifEmpty { null }; focus.clearFocus() })
                    )
                    androidx.compose.material3.IconButton(onClick = { setBlur(!blur) }) {
                        MdiIcon(if (blur) "mdi:eye-off" else "mdi:eye", tint = appColors.onMuted, size = 22.dp)
                    }
                }
                if (searched == null) SettingsTabRow(
                    tabs = listOf(
                        STASH_TAB_RECENT to stringResource(R.string.stash_tab_recent),
                        STASH_TAB_PLAYED to stringResource(R.string.stash_tab_played),
                        STASH_TAB_RANDOM to stringResource(R.string.stash_tab_random),
                        STASH_TAB_PERFORMERS to stringResource(R.string.stash_tab_performers),
                        STASH_TAB_STUDIOS to stringResource(R.string.stash_tab_studios),
                    ),
                    selected = tab, onSelect = { tab = it; performer = null; studio = null }
                )
            }
        })
    ) { padding ->
        if (client == null) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(top = 80.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HomelabEmptyState("mdi:filmstrip-box-multiple", stringResource(R.string.homelab_requires_service, "Stash"))
                if (config != null) Button(onClick = { openSettings?.invoke(connectedServiceSettingsRoute(ConnectedService.STASH)) }) {
                    Text(stringResource(R.string.homelab_service_open_settings))
                }
            }
            return@HKIPage
        }
        // Back steps out of a performer, a studio or a search before it leaves the page.
        if ((performer != null || studio != null || searched != null) && com.jimz011apps.hki7.ui.components.LocalPageOnScreen.current) {
            androidx.activity.compose.BackHandler {
                when {
                    performer != null -> performer = null
                    studio != null -> studio = null
                    else -> { searched = null; query = "" }
                }
            }
        }
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val p = performer
            val st = studio
            val failures = remember { androidx.compose.runtime.mutableStateMapOf<Any, String>() }
            ServiceFailureBanner(failures, connectedServiceSettingsRoute(ConnectedService.STASH))
            androidx.compose.runtime.CompositionLocalProvider(LocalServiceFailures provides failures) {
            when {
                searched != null -> StashSceneSection(client, StashSort.RECENT, blur, query = searched, onOpen = { open = it })
                p != null -> {
                    StashBack(p.name) { performer = null }
                    StashSceneSection(client, StashSort.DATE, blur, performerId = p.id, onOpen = { open = it })
                }
                st != null -> {
                    StashBack(st.name) { studio = null }
                    StashSceneSection(client, StashSort.DATE, blur, studioId = st.id, onOpen = { open = it })
                }
                tab == STASH_TAB_PERFORMERS -> {
                    val data = rememberServiceData(key = "performers", every = null, initial = emptyList()) { client.performers(60) }
                    StashTiles(data.value, data.error, data.loading, circle = true, blur = blur, onRetry = data.refresh) { performer = it }
                }
                tab == STASH_TAB_STUDIOS -> {
                    val data = rememberServiceData(key = "studios", every = null, initial = emptyList()) { client.studios(60) }
                    StashTiles(data.value, data.error, data.loading, circle = false, blur = blur, onRetry = data.refresh) { studio = it }
                }
                else -> StashSceneSection(
                    client,
                    when (tab) { STASH_TAB_PLAYED -> StashSort.PLAYED; STASH_TAB_RANDOM -> StashSort.RANDOM; else -> StashSort.RECENT },
                    blur, onOpen = { open = it }
                )
            }
            }
            Spacer(Modifier.fillMaxWidth().height(96.dp + LocalMediaPlayerBarInset.current))
        }
    }
    if (client != null) open?.let { StashSceneDialog(client, it) { open = null } }
}

@Composable
private fun StashBack(title: String, onBack: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    Row(
        Modifier.fillMaxWidth().clip(itemCornerShape()).clickable(onClick = onBack).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MdiIcon("mdi:arrow-left", tint = appColors.onSurface, size = 20.dp)
        Text(title, color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ColumnScope.StashSceneSection(
    client: StashClient,
    sort: StashSort,
    blur: Boolean,
    query: String? = null,
    performerId: String? = null,
    studioId: String? = null,
    onOpen: (StashScene) -> Unit,
) {
    // cacheKey: when the page is rebuilt (fold, unfold, cover screen) the last list shows at once
    // instead of an empty list that depends on one new load succeeding.
    val data = rememberServiceData(key = listOf(sort, query, performerId, studioId), every = null, initial = emptyList(), cacheKey = "stash_scenes") {
        client.scenes(sort, count = 60, query = query, performerId = performerId, studioId = studioId)
    }
    if (data.value.isEmpty()) {
        HomelabEmptyState(
            "mdi:filmstrip-box-multiple",
            data.error ?: stringResource(if (data.loading) R.string.homelab_loading else R.string.stash_no_scenes),
            onRetry = data.refresh.takeIf { !data.loading },
        )
        return
    }
    data.value.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEach { scene -> StashSceneTile(scene, blur, Modifier.weight(1f)) { onOpen(scene) } }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun StashSceneTile(scene: StashScene, blur: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    Column(modifier.clip(itemCornerShape()).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
            MdiIcon("mdi:filmstrip", tint = Color.White.copy(alpha = 0.4f), size = 28.dp)
            scene.screenshot?.let { AsyncImage(it, null, Modifier.fillMaxSize().stashBlur(blur), contentScale = ContentScale.Crop) }
            formatStashDuration(scene.durationSeconds)?.let {
                Text(
                    it, color = Color.White, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(scene.title, color = appColors.onSurface, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        listOfNotNull(scene.studio, scene.date).joinToString(" · ").ifEmpty { null }?.let {
            Text(it, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun StashTiles(items: List<StashTile>, error: String?, loading: Boolean, circle: Boolean, blur: Boolean, onRetry: () -> Unit = {}, onOpen: (StashTile) -> Unit) {
    val appColors = LocalHKIAppColors.current
    if (items.isEmpty()) {
        HomelabEmptyState(if (circle) "mdi:account-star" else "mdi:domain", error ?: stringResource(if (loading) R.string.homelab_loading else R.string.stash_no_scenes), onRetry = onRetry.takeIf { !loading })
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.chunked(3).forEach { chunk ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (0 until 3).forEach { c ->
                    val item = chunk.getOrNull(c)
                    Column(Modifier.weight(1f).clip(itemCornerShape()).then(if (item != null) Modifier.clickable { onOpen(item) } else Modifier)) {
                        if (item != null) {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(if (circle) 1f else 16f / 9f)
                                    .clip(if (circle) CircleShape else RoundedCornerShape(10.dp)).background(appColors.subtleSurface),
                                contentAlignment = Alignment.Center
                            ) {
                                MdiIcon(if (circle) "mdi:account" else "mdi:domain", tint = appColors.onMuted, size = 28.dp)
                                item.image?.let { AsyncImage(it, null, Modifier.fillMaxSize().stashBlur(blur && circle), contentScale = if (circle) ContentScale.Crop else ContentScale.Fit) }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(item.name, color = appColors.onSurface, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                            item.count?.let { Text(pluralStringResource(R.plurals.stash_scene_count, it, it), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) }
                        }
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Scene
// ─────────────────────────────────────────────────────────────────────────────

/** A scene: its preview looping (or the full video once Play is tapped), details and a link to Stash. */
@Composable
private fun StashSceneDialog(client: StashClient, scene: StashScene, onDismiss: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    val context = LocalContext.current
    var playing by remember(scene.id) { mutableStateOf(false) }
    // Where the inline player picks up again, and (while set) where the full-screen one starts.
    var resumeAt by remember(scene.id) { mutableIntStateOf(0) }
    var fullscreenAt by remember(scene.id) { mutableStateOf<Int?>(null) }
    fullscreenAt?.let { start ->
        StashFullscreenPlayer(client, scene, start) { pos ->
            resumeAt = pos
            fullscreenAt = null
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        dismissOnTapOutside = true,
        title = { Text(scene.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
                    val stream = scene.stream
                    when {
                        playing && stream != null && fullscreenAt == null -> StashPlayer(
                            client, stream, scene.screenshot, startAt = resumeAt, fullscreen = false,
                            onFullscreen = { pos -> fullscreenAt = pos },
                        )
                        else -> {
                            // The animated preview (or the still) with a Play button: nothing real
                            // plays until it is asked for.
                            val preview = scene.preview
                            if (preview != null && !playing) StashVideo(client, preview, loop = true, controls = false, poster = scene.screenshot)
                            else scene.screenshot?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                            if (stream != null && !playing) {
                                Surface(
                                    shape = CircleShape, color = Color.Black.copy(alpha = 0.55f),
                                    modifier = Modifier.size(64.dp).clip(CircleShape).clickable { playing = true }
                                ) { Box(contentAlignment = Alignment.Center) { MdiIcon("mdi:play", tint = Color.White, size = 40.dp) } }
                            }
                        }
                    }
                }
                val facts = listOfNotNull(
                    scene.studio, scene.date, formatStashDuration(scene.durationSeconds),
                    scene.height?.let { "${it}p" }, formatServiceBytes(scene.sizeBytes),
                    scene.playCount?.takeIf { it > 0 }?.let { stringResource(R.string.stash_played_times, it) },
                )
                if (facts.isNotEmpty()) Text(facts.joinToString(" · "), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
                if (scene.performers.isNotEmpty()) Text(scene.performers.joinToString(", "), color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium)
                if (scene.tags.isNotEmpty()) {
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        scene.tags.take(12).forEach { HomelabStatusChip(it, MaterialTheme.colorScheme.primary) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (scene.stream != null) Button(onClick = { if (playing) fullscreenAt = resumeAt else { playing = true } }) {
                        MdiIcon(if (playing) "mdi:fullscreen" else "mdi:play", size = 18.dp); Spacer(Modifier.width(6.dp))
                        Text(stringResource(if (playing) R.string.stash_fullscreen else R.string.stash_play))
                    }
                    OutlinedButton(onClick = {
                        val _ = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, client.webUrl(scene.id).toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }) { MdiIcon("mdi:open-in-new", size = 18.dp); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.stash_open_web)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_close_bbfa773)) } }
    )
}

@Composable
private fun StashVideo(client: StashClient, url: String, loop: Boolean, controls: Boolean, poster: String?) {
    var failed by remember(url) { mutableStateOf(false) }
    if (failed) {
        poster?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        return
    }
    androidx.compose.runtime.key(url) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { ctx ->
                android.widget.VideoView(ctx).apply {
                    setOnErrorListener { _, _, _ -> failed = true; true }
                    setOnPreparedListener { mp -> mp.isLooping = loop; if (loop) mp.setVolume(0f, 0f); start() }
                    if (controls) setMediaController(android.widget.MediaController(ctx).also { it.setAnchorView(this) })
                    else setOnClickListener { if (isPlaying) pause() else start() }
                    setVideoURI(url.toUri(), client.headers())
                }
            },
            onRelease = { it.stopPlayback() },
            modifier = Modifier.fillMaxSize()
        )
    }
}

private fun formatPlayerTime(ms: Int): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    return if (h > 0) "%d:%02d:%02d".format(h, (total % 3600) / 60, total % 60) else "%d:%02d".format(total / 60, total % 60)
}

/**
 * The scene itself, with its own controls over the picture (the platform MediaController places
 * its popup badly inside dialogs): timeline, 10 s back and forward, play/pause and full screen.
 * Tapping the picture shows or hides them; while playing they fade out after a few seconds.
 */
@Composable
private fun StashPlayer(
    client: StashClient,
    url: String,
    poster: String?,
    startAt: Int,
    fullscreen: Boolean,
    onFullscreen: (Int) -> Unit,
    onPosition: (Int) -> Unit = {},
) {
    var failed by remember(url) { mutableStateOf(false) }
    var video by remember { mutableStateOf<android.widget.VideoView?>(null) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableIntStateOf(startAt) }
    var duration by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    var controls by remember { mutableStateOf(true) }
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val latestPosition by androidx.compose.runtime.rememberUpdatedState(onPosition)
    LaunchedEffect(video) {
        val v = video ?: return@LaunchedEffect
        while (true) {
            val _ = runCatching {
                if (dragging == null) position = v.currentPosition
                if (v.duration > 0) duration = v.duration
                playing = v.isPlaying
                latestPosition(position)
            }
            if (playing && controls && dragging == null && System.currentTimeMillis() - lastTouch > 3500) controls = false
            delay(250.milliseconds)
        }
    }
    fun touch() { lastTouch = System.currentTimeMillis() }
    fun toggle() { video?.let { v -> if (v.isPlaying) v.pause() else v.start() }; touch() }
    fun seekBy(delta: Int) {
        val v = video ?: return
        val target = (v.currentPosition + delta).coerceIn(0, v.duration.takeIf { it > 0 } ?: Int.MAX_VALUE)
        v.seekTo(target); position = target; touch()
    }
    if (failed) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            poster?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            MdiIcon("mdi:alert-circle-outline", tint = Color.White, size = 36.dp)
        }
        return
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        androidx.compose.runtime.key(url) {
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { ctx ->
                    android.widget.VideoView(ctx).apply {
                        setOnErrorListener { _, _, _ -> failed = true; true }
                        setOnPreparedListener { mp ->
                            duration = mp.duration
                            if (startAt > 0) seekTo(startAt)
                            start()
                        }
                        setOnCompletionListener { playing = false; controls = true }
                        setVideoURI(url.toUri(), client.headers())
                        video = this
                    }
                },
                onRelease = { it.stopPlayback(); video = null },
                modifier = Modifier.align(Alignment.Center).fillMaxWidth().aspectRatio(16f / 9f, matchHeightConstraintsFirst = fullscreen)
            )
        }
        // Tap anywhere on the picture to show or hide the controls.
        Box(Modifier.fillMaxSize().clickable(
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null
        ) { controls = !controls; touch() })
        if (video != null && duration == 0) {
            androidx.compose.material3.CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center).size(32.dp))
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = controls, enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(Modifier.fillMaxSize()) {
                Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    StashRoundButton("mdi:rewind-10", 44.dp) { seekBy(-10_000) }
                    StashRoundButton(if (playing) "mdi:pause" else "mdi:play", 60.dp) { toggle() }
                    StashRoundButton("mdi:fast-forward-10", 44.dp) { seekBy(10_000) }
                }
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    HKIStandardSlider(
                        value = dragging ?: if (duration > 0) position.toFloat() / duration else 0f,
                        onValueChange = { dragging = it; touch() },
                        onValueChangeFinished = {
                            dragging?.let { f -> val target = (f * duration).toInt(); video?.seekTo(target); position = target }
                            dragging = null; touch()
                        },
                        enabled = duration > 0,
                        colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.3f)),
                        modifier = Modifier.height(28.dp)
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val shown = dragging?.let { (it * duration).toInt() } ?: position
                        Text("${formatPlayerTime(shown)} / ${formatPlayerTime(duration)}", color = Color.White, style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.weight(1f))
                        androidx.compose.material3.IconButton(onClick = { onFullscreen(video?.currentPosition ?: position) }, modifier = Modifier.size(32.dp)) {
                            MdiIcon(if (fullscreen) "mdi:fullscreen-exit" else "mdi:fullscreen", tint = Color.White, size = 24.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StashRoundButton(icon: String, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.5f), modifier = Modifier.size(size).clip(CircleShape).clickable(onClick = onClick)) {
        Box(contentAlignment = Alignment.Center) { MdiIcon(icon, tint = Color.White, size = size * 0.6f) }
    }
}

/** Full screen: black, landscape, system bars hidden; back or the exit button returns to the dialog where it left off. */
@Composable
private fun StashFullscreenPlayer(client: StashClient, scene: StashScene, startAt: Int, onExit: (Int) -> Unit) {
    val stream = scene.stream ?: return
    var position by remember { mutableIntStateOf(startAt) }
    val activity = LocalContext.current.findActivity()
    DisposableEffect(activity) {
        val previous = activity?.requestedOrientation
        activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { if (previous != null) activity.requestedOrientation = previous }
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = { onExit(position) },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val window = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        DisposableEffect(window) {
            window?.let { w ->
                w.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                androidx.core.view.WindowCompat.getInsetsController(w, w.decorView).apply {
                    hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                    systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            }
            onDispose { }
        }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            StashPlayer(
                client, stream, scene.screenshot, startAt = startAt, fullscreen = true,
                onFullscreen = { pos -> onExit(pos) },
                onPosition = { position = it },
            )
        }
    }
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}
