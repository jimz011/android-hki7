package com.jimz011apps.hki7.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.animation.togetherWith
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jimz011apps.hki7.ui.components.LocalWidgetRowHeight
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.HAEntityRegistryEntry
import com.jimz011apps.hki7.data.HKIHomelabWidget
import com.jimz011apps.hki7.data.HOMELAB_KIND_ADGUARD
import com.jimz011apps.hki7.data.HOMELAB_KIND_DOWNLOADS
import com.jimz011apps.hki7.data.HOMELAB_KIND_MEDIA
import com.jimz011apps.hki7.data.HOMELAB_KIND_NZBHYDRA
import com.jimz011apps.hki7.data.HOMELAB_KIND_IMMICH
import com.jimz011apps.hki7.data.HOMELAB_KIND_OMBI
import com.jimz011apps.hki7.data.HOMELAB_KIND_PLEX_RECENT
import com.jimz011apps.hki7.data.HOMELAB_KIND_UNIFI
import com.jimz011apps.hki7.data.HOMELAB_KIND_UNRAID
import com.jimz011apps.hki7.data.HomelabPlatform
import com.jimz011apps.hki7.data.homelabPlatformIcon
import com.jimz011apps.hki7.data.homelabPlatformName
import com.jimz011apps.hki7.data.isWidgetVisibleNow
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.components.EditRemoveBadge
import com.jimz011apps.hki7.ui.components.EditSettingsButton
import com.jimz011apps.hki7.ui.components.WidgetBackground
import com.jimz011apps.hki7.ui.components.WidgetBackgroundSelector
import com.jimz011apps.hki7.ui.components.WidgetWidthSelector
import com.jimz011apps.hki7.ui.components.fadingEdges
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.components.standardWidgetShape
import com.jimz011apps.hki7.ui.components.surfaceGradient
import com.jimz011apps.hki7.ui.components.toVisibilitySpec
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import androidx.compose.runtime.rememberUpdatedState
import com.jimz011apps.hki7.ui.components.ModernAlertDialog as AlertDialog

// ─────────────────────────────────────────────────────────────────────────────
// Kinds
// ─────────────────────────────────────────────────────────────────────────────

fun newHomelabWidget(kind: String) = HKIHomelabWidget(id = java.util.UUID.randomUUID().toString(), width = "full", kind = kind)

/** Integrations each card kind reads, in the order its settings list them. */
fun homelabKindPlatforms(kind: String): List<String> = when (kind) {
    HOMELAB_KIND_DOWNLOADS -> HomelabPlatform.DOWNLOADERS
    HOMELAB_KIND_MEDIA -> listOf(HomelabPlatform.SONARR, HomelabPlatform.RADARR, HomelabPlatform.LIDARR)
    HOMELAB_KIND_ADGUARD -> listOf(HomelabPlatform.ADGUARD)
    HOMELAB_KIND_OMBI -> listOf(HomelabPlatform.OMBI)
    HOMELAB_KIND_PLEX_RECENT -> listOf(HomelabPlatform.PLEX_RECENTLY_ADDED, HomelabPlatform.PLEX)
    HOMELAB_KIND_UNIFI -> listOf(HomelabPlatform.UNIFI)
    HOMELAB_KIND_UNRAID -> HomelabPlatform.UNRAID.toList()
    com.jimz011apps.hki7.data.HOMELAB_KIND_GITHUB -> listOf(com.jimz011apps.hki7.data.IntegrationPlatform.GITHUB)
    com.jimz011apps.hki7.data.HOMELAB_KIND_UPTIME -> com.jimz011apps.hki7.data.IntegrationPlatform.UPTIME
    com.jimz011apps.hki7.data.HOMELAB_KIND_XBOX -> listOf(com.jimz011apps.hki7.data.IntegrationPlatform.XBOX)
    com.jimz011apps.hki7.data.HOMELAB_KIND_SPEEDTEST -> listOf(com.jimz011apps.hki7.data.IntegrationPlatform.SPEEDTEST)
    com.jimz011apps.hki7.data.HOMELAB_KIND_UPS -> com.jimz011apps.hki7.data.IntegrationPlatform.UPS
    else -> emptyList()
}

@Composable
fun homelabKindTitle(kind: String): String = stringResource(
    when (kind) {
        HOMELAB_KIND_MEDIA -> R.string.homelab_media_title
        HOMELAB_KIND_ADGUARD -> R.string.homelab_adguard_title
        HOMELAB_KIND_OMBI -> R.string.homelab_ombi_title
        HOMELAB_KIND_PLEX_RECENT -> R.string.homelab_plex_recent_title
        HOMELAB_KIND_UNIFI -> R.string.homelab_unifi_title
        HOMELAB_KIND_UNRAID -> R.string.homelab_unraid_title
        HOMELAB_KIND_NZBHYDRA -> R.string.homelab_nzbhydra_title
        HOMELAB_KIND_IMMICH -> R.string.homelab_immich_title
        com.jimz011apps.hki7.data.HOMELAB_KIND_METUBE -> R.string.homelab_metube_title
        com.jimz011apps.hki7.data.HOMELAB_KIND_TAUTULLI -> R.string.homelab_tautulli_title
        com.jimz011apps.hki7.data.HOMELAB_KIND_DUPLICACY -> R.string.homelab_duplicacy_title
        com.jimz011apps.hki7.data.HOMELAB_KIND_SPOTIFY -> R.string.homelab_spotify_title
        com.jimz011apps.hki7.data.HOMELAB_KIND_STASH -> R.string.homelab_stash_title
        com.jimz011apps.hki7.data.HOMELAB_KIND_OPENBOOKS -> R.string.homelab_openbooks_title
        com.jimz011apps.hki7.data.HOMELAB_KIND_CALIBRE_WEB -> R.string.homelab_calibre_web_title
        com.jimz011apps.hki7.data.HOMELAB_KIND_GITHUB -> R.string.iw_github_title
        com.jimz011apps.hki7.data.HOMELAB_KIND_UPTIME -> R.string.iw_uptime_title
        com.jimz011apps.hki7.data.HOMELAB_KIND_XBOX -> R.string.iw_xbox_title
        com.jimz011apps.hki7.data.HOMELAB_KIND_SPEEDTEST -> R.string.iw_speedtest_title
        com.jimz011apps.hki7.data.HOMELAB_KIND_UPS -> R.string.iw_ups_title
        com.jimz011apps.hki7.data.HOMELAB_KIND_RADIO_BROWSER -> R.string.iw_radio_title
        else -> R.string.homelab_downloads_title
    }
)

// ─────────────────────────────────────────────────────────────────────────────
// Entry point
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun HomelabWidgetItem(
    widget: HKIHomelabWidget,
    viewModel: MainViewModel,
    isEditMode: Boolean,
    onDelete: () -> Unit,
    onSettings: () -> Unit,
) {
    if (!isWidgetVisibleNow(widget) && !isEditMode) return
    LaunchedEffect(Unit) { viewModel.fetchRegistries() }
    val currentUrl by viewModel.currentUrl.collectAsState()
    androidx.compose.runtime.CompositionLocalProvider(LocalHomelabCurrentUrl provides currentUrl) {
    Box(Modifier.fillMaxWidth()) {
        when (widget.kind) {
            HOMELAB_KIND_MEDIA -> MediaHomelabCard(widget, viewModel, isEditMode)
            HOMELAB_KIND_ADGUARD -> AdGuardHomelabCard(widget, viewModel, isEditMode)
            HOMELAB_KIND_OMBI -> OmbiHomelabCard(widget, viewModel, isEditMode)
            HOMELAB_KIND_PLEX_RECENT -> PlexRecentHomelabCard(widget, viewModel, isEditMode)
            HOMELAB_KIND_UNIFI -> UnifiHomelabCard(widget, viewModel, isEditMode)
            HOMELAB_KIND_UNRAID -> UnraidHomelabCard(widget, viewModel, isEditMode)
            HOMELAB_KIND_NZBHYDRA -> NzbHydraHomelabCard(widget, viewModel, isEditMode)
            HOMELAB_KIND_IMMICH -> ImmichHomelabCard(widget, viewModel, isEditMode)
            com.jimz011apps.hki7.data.HOMELAB_KIND_METUBE -> MeTubeHomelabCard(widget, viewModel, isEditMode)
            com.jimz011apps.hki7.data.HOMELAB_KIND_TAUTULLI -> TautulliHomelabCard(widget, viewModel, isEditMode)
            com.jimz011apps.hki7.data.HOMELAB_KIND_DUPLICACY -> DuplicacyHomelabCard(widget, viewModel, isEditMode)
            com.jimz011apps.hki7.data.HOMELAB_KIND_SPOTIFY -> SpotifyHomelabCard(widget, viewModel, isEditMode)
            com.jimz011apps.hki7.data.HOMELAB_KIND_STASH -> StashHomelabCard(widget, viewModel, isEditMode)
            com.jimz011apps.hki7.data.HOMELAB_KIND_OPENBOOKS -> OpenBooksHomelabCard(widget, viewModel, isEditMode)
            com.jimz011apps.hki7.data.HOMELAB_KIND_CALIBRE_WEB -> CalibreWebHomelabCard(widget, viewModel, isEditMode)
            com.jimz011apps.hki7.data.HOMELAB_KIND_GITHUB -> GithubHomelabCard(widget, viewModel, isEditMode)
            com.jimz011apps.hki7.data.HOMELAB_KIND_UPTIME -> UptimeHomelabCard(widget, viewModel, isEditMode)
            com.jimz011apps.hki7.data.HOMELAB_KIND_XBOX -> XboxHomelabCard(widget, viewModel, isEditMode)
            com.jimz011apps.hki7.data.HOMELAB_KIND_SPEEDTEST -> SpeedtestHomelabCard(widget, viewModel, isEditMode)
            com.jimz011apps.hki7.data.HOMELAB_KIND_UPS -> UpsHomelabCard(widget, viewModel, isEditMode)
            com.jimz011apps.hki7.data.HOMELAB_KIND_RADIO_BROWSER -> RadioBrowserHomelabCard(widget, viewModel, isEditMode)
            else -> DownloadsHomelabCard(widget, viewModel, isEditMode)
        }
        if (isEditMode) {
            EditSettingsButton(onClick = onSettings, modifier = Modifier.align(Alignment.Center))
            EditRemoveBadge(onClick = onDelete, modifier = Modifier.align(Alignment.TopEnd))
        }
    }
    }
}

/** The registry entries of the platforms [widget] shows, minus those switched off in its settings. */
@Composable
internal fun rememberHomelabRegistry(widget: HKIHomelabWidget, viewModel: MainViewModel): List<HAEntityRegistryEntry> {
    val registry by viewModel.entityRegistry.collectAsState()
    val platforms = homelabKindPlatforms(widget.kind) - widget.hiddenSources.toSet()
    return remember(registry, platforms) { registry.filter { it.platform in platforms && it.disabled_by == null } }
}

// ─────────────────────────────────────────────────────────────────────────────
// Card scaffold
// ─────────────────────────────────────────────────────────────────────────────

/**
 * The frame every home-lab card shares: the dashboard's card surface at 16:9 (or square), the
 * title row with its icon and a status chip, and [content] below it. Unlike the camera-style
 * cards these show their numbers on the card itself — a download speed or a blocked count is
 * what people glance at, and hiding it behind a tap would make the card a button.
 */
@Composable
internal fun HomelabCardFrame(
    widget: HKIHomelabWidget,
    icon: String,
    title: String,
    status: String?,
    statusColor: Color,
    onClick: (() -> Unit)?,
    /** A picture for the half-width card (a poster), shown behind the label instead of [hero]. */
    heroImage: String? = null,
    /** What a half-width card shows instead of [content]: one centred visual over the label pill. */
    hero: (@Composable BoxScope.(square: Boolean) -> Unit)? = null,
    /** Use the picture-card layout at every width (a photo frame), not only at half width. */
    fullBleed: Boolean = false,
    /** The slides [heroImage] is one of: swiping the picture card moves between them. */
    slides: HomelabSlides? = null,
    /** [hero] fills the picture card to its edges (a grid) instead of sitting in the middle. */
    heroFills: Boolean = false,
    /**
     * Why a connected app's data could not be fetched (expired sign-in, wrong key, unreachable).
     * With [settingsRoute] the card says so, offers a Settings button and a tap opens that app's
     * settings instead of its dialog. Only set while the fetch is actually failing.
     */
    failure: String? = null,
    settingsRoute: String? = null,
    /**
     * The card's key figures, for the **Key figures** small-card layout: the first four fill a
     * 2 × 2 grid. Empty means the card has none and falls back to its picture or full layout.
     */
    compactStats: List<HomelabCompactStat> = emptyList(),
    content: @Composable ColumnScope.() -> Unit
) {
    if (failure != null && settingsRoute != null) {
        val openSettings = com.jimz011apps.hki7.ui.components.LocalOpenSettingsRoute.current
        val signIn = rememberServiceSignIn(settingsRoute, failure)
        val toSettings: () -> Unit = signIn?.open ?: ({ openSettings?.invoke(settingsRoute) })
        HomelabCardFrame(
            widget = widget, icon = icon, title = title,
            status = stringResource(if (signIn != null) R.string.homelab_service_signed_out else R.string.homelab_service_failed), statusColor = Color(0xFFFF453A),
            onClick = if (onClick == null) null else toSettings,
            hero = { square -> MdiIcon("mdi:alert-circle-outline", tint = Color(0xFFFF453A), size = if (square) 48.dp else 36.dp) },
            fullBleed = fullBleed,
        ) {
            Column(
                Modifier.fillMaxWidth().weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
            ) {
                MdiIcon("mdi:alert-circle-outline", tint = Color(0xFFFF453A), size = 28.dp)
                Text(failure, color = LocalHKIAppColors.current.onMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (onClick != null) androidx.compose.material3.FilledTonalButton(onClick = toSettings) {
                    MdiIcon(if (signIn != null) "mdi:login" else "mdi:cog", size = 16.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(if (signIn != null) R.string.homelab_service_sign_in else R.string.homelab_service_open_settings))
                }
            }
        }
        return
    }
    val small = widget.width != "full"
    val compact = widget.options[HOMELAB_OPTION_COMPACT] ?: HOMELAB_COMPACT_PICTURE
    if (small && !fullBleed && compact == HOMELAB_COMPACT_STATS && compactStats.isNotEmpty()) {
        HomelabStatsCard(widget, icon, title, status, statusColor, onClick, compactStats)
        return
    }
    if (hero != null && ((small && compact != HOMELAB_COMPACT_FULL) || fullBleed)) {
        HomelabHeroCard(widget, icon, title, status, statusColor, onClick, heroImage, slides, heroFills, hero)
        return
    }
    val appColors = LocalHKIAppColors.current
    val currentUrl = LocalHomelabCurrentUrl.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (widget.isSquare) Modifier.aspectRatio(1f) else Modifier.standardWidgetShape())
            .clip(RoundedCornerShape(widget.cornerRadius.dp))
            .background(surfaceGradient(appColors.elevated))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = RoundedCornerShape(widget.cornerRadius.dp),
        color = Color.Transparent
    ) {
        Box {
            if (!widget.backgroundUrl.isNullOrBlank()) {
                WidgetBackground(widget.backgroundUrl, currentUrl)
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(appColors.elevated.copy(alpha = 0.55f), appColors.elevated.copy(alpha = 0.9f)))
                    )
                )
            }
            // A card lowered to match its dashboard row spends less on gaps, so its lists keep their rows.
            val gap = if (!widget.isSquare && LocalWidgetRowHeight.current != null) 4.dp else 8.dp
            Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(gap)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HomelabIconBadge(icon, MaterialTheme.colorScheme.primary, 30.dp)
                    Text(
                        widget.title ?: title,
                        modifier = Modifier.weight(1f),
                        color = appColors.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    if (status != null) HomelabStatusChip(status, statusColor)
                }
                Column(Modifier.fillMaxWidth().weight(1f), content = content)
            }
        }
    }
}

/**
 * The half-width card: the same footprint, background handling and bottom-left label pill as the
 * camera, vacuum, Find my devices and F1 cards, with [hero] as the one thing it shows.
 */
@Composable
private fun HomelabHeroCard(
    widget: HKIHomelabWidget,
    icon: String,
    title: String,
    status: String?,
    statusColor: Color,
    onClick: (() -> Unit)?,
    heroImage: String?,
    slides: HomelabSlides?,
    heroFills: Boolean,
    hero: @Composable BoxScope.(square: Boolean) -> Unit
) {
    val appColors = LocalHKIAppColors.current
    val currentUrl = LocalHomelabCurrentUrl.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (widget.isSquare) Modifier.aspectRatio(1f) else Modifier.standardWidgetShape())
            .clip(RoundedCornerShape(widget.cornerRadius.dp))
            .background(surfaceGradient(appColors.elevated))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = RoundedCornerShape(widget.cornerRadius.dp),
        color = Color.Transparent
    ) {
        Box(Modifier.homelabSlideSwipe(slides)) {
            // A picture that fails to load (a console's art link that has gone stale, a poster the
            // server no longer has) must not leave an empty card: the hero shows instead.
            var pictureFailed by remember(heroImage) { mutableStateOf(false) }
            when {
                !widget.backgroundUrl.isNullOrBlank() -> WidgetBackground(widget.backgroundUrl, currentUrl)
                // A card that cycles through pictures slides the next one in from the end, and the
                // previous one, when swiped back to, from the start.
                heroImage != null -> androidx.compose.animation.AnimatedContent(
                    targetState = heroImage,
                    transitionSpec = {
                        val towards = if (slides?.backward == true) androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection.End
                        else androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection.Start
                        val spec = androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(400)
                        slideIntoContainer(towards, spec) togetherWith slideOutOfContainer(towards, spec)
                    },
                    label = "homelabHero"
                ) { url ->
                    coil3.compose.AsyncImage(
                        url, null, Modifier.fillMaxSize(),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        onError = { if (url == heroImage) pictureFailed = true },
                        onSuccess = { if (url == heroImage) pictureFailed = false }
                    )
                }
            }
            if (heroImage == null || pictureFailed || !widget.backgroundUrl.isNullOrBlank()) {
                // Centred on the whole card, like the other picture cards; the label pill may overlap it.
                Box(
                    Modifier.fillMaxSize().padding(if (heroFills) 0.dp else 10.dp),
                    contentAlignment = Alignment.Center
                ) { hero(widget.isSquare) }
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent, appColors.elevated.copy(alpha = 0.88f)))
                )
            )
            HomelabLabelPill(widget.title ?: title, status, statusColor, Modifier.align(Alignment.BottomStart).padding(10.dp))
            if (widget.isSquare || heroImage != null) {
                Box(Modifier.align(Alignment.TopEnd).padding(10.dp)) {
                    HomelabIconBadge(icon, if (heroImage != null) Color.White else MaterialTheme.colorScheme.primary, 26.dp)
                }
            }
        }
    }
}

/** Option key for what a half or third-width card shows: [HOMELAB_COMPACT_PICTURE] and friends. */
internal const val HOMELAB_OPTION_COMPACT = "compact"
/** One big picture or number with the label pill: the default small card. */
internal const val HOMELAB_COMPACT_PICTURE = "picture"
/** Up to four of the card's numbers in a grid. */
internal const val HOMELAB_COMPACT_STATS = "stats"
/** The wide card's own layout, squeezed into the small card, so its layout settings apply. */
internal const val HOMELAB_COMPACT_FULL = "full"

/** The kinds whose card supplies key figures, so the settings offer that small-card layout. */
internal val HOMELAB_KINDS_WITH_STATS = setOf(
    "downloads", "media", "adguard", "ombi", "plex_recent", "unifi", "unraid", "metube", "tautulli",
    "duplicacy", "github", "uptime", "xbox", "speedtest", "ups"
)

/** One figure for the key-figures card: a value, what it is, and an icon in an optional colour. */
internal data class HomelabCompactStat(val value: String, val label: String, val icon: String, val color: Color? = null)

/**
 * The key-figures small card: the title, up to four figures in a 2 × 2 grid (two stacked on a
 * third-width card), and the status line at the bottom. Same footprint as the other cards.
 */
@Composable
private fun HomelabStatsCard(
    widget: HKIHomelabWidget,
    icon: String,
    title: String,
    status: String?,
    statusColor: Color,
    onClick: (() -> Unit)?,
    stats: List<HomelabCompactStat>
) {
    val appColors = LocalHKIAppColors.current
    val currentUrl = LocalHomelabCurrentUrl.current
    val narrow = widget.width == "third"
    val shown = stats.take(if (narrow) 2 else 4)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (widget.isSquare) Modifier.aspectRatio(1f) else Modifier.standardWidgetShape())
            .clip(RoundedCornerShape(widget.cornerRadius.dp))
            .background(surfaceGradient(appColors.elevated))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = RoundedCornerShape(widget.cornerRadius.dp),
        color = Color.Transparent
    ) {
        Box {
            if (!widget.backgroundUrl.isNullOrBlank()) {
                WidgetBackground(widget.backgroundUrl, currentUrl)
                Box(Modifier.fillMaxSize().background(appColors.elevated.copy(alpha = 0.82f)))
            }
            Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HomelabIconBadge(icon, MaterialTheme.colorScheme.primary, 24.dp)
                    Text(
                        widget.title ?: title, modifier = Modifier.weight(1f), color = appColors.onSurface,
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                val rows = if (narrow) shown.map { listOf(it) } else shown.chunked(2)
                Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.SpaceEvenly) {
                    rows.forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { stat -> HomelabCompactStatCell(stat, Modifier.weight(1f)) }
                            if (row.size == 1 && !narrow) Spacer(Modifier.weight(1f))
                        }
                    }
                }
                if (status != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(Modifier.size(6.dp).background(statusColor, CircleShape))
                        Text(status, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun HomelabCompactStatCell(stat: HomelabCompactStat, modifier: Modifier) {
    val appColors = LocalHKIAppColors.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            MdiIcon(stat.icon, tint = stat.color ?: MaterialTheme.colorScheme.primary, size = 14.dp)
            Text(
                stat.value, color = appColors.onSurface, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis
            )
        }
        Text(stat.label, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The black label the dashboard's picture cards carry: title, then a status dot and line. */
@Composable
internal fun HomelabLabelPill(title: String, status: String?, statusColor: Color, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, color = Color.Black.copy(alpha = 0.55f), shape = itemCornerShape()) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(
                title, color = Color.White, style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (status != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(5.dp).background(statusColor, CircleShape))
                    Text(
                        status, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** A big number with a caption under it, for half-width heroes. */
@Composable
internal fun HomelabHeroValue(value: String, caption: String, icon: String? = null, color: Color? = null, square: Boolean = false) {
    val appColors = LocalHKIAppColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (icon != null && square) {
            Box(Modifier.size(52.dp).background((color ?: MaterialTheme.colorScheme.primary).copy(alpha = 0.16f), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                MdiIcon(icon, tint = color ?: MaterialTheme.colorScheme.primary, size = 28.dp)
            }
            Spacer(Modifier.height(6.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (icon != null && !square) MdiIcon(icon, tint = color ?: MaterialTheme.colorScheme.primary, size = 22.dp)
            Text(
                value, color = appColors.onSurface,
                style = if (square) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis
            )
        }
        Text(caption, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Card frames need the HA base URL for relative background paths; provided once per dashboard. */
internal val LocalHomelabCurrentUrl = androidx.compose.runtime.staticCompositionLocalOf { "" }

@Composable
internal fun HomelabIconBadge(icon: String, color: Color, size: Dp = 34.dp) {
    Box(
        Modifier.size(size).background(color.copy(alpha = 0.15f), RoundedCornerShape(size * 0.3f)),
        contentAlignment = Alignment.Center
    ) {
        MdiIcon(icon, tint = color, size = size * 0.55f)
    }
}

@Composable
internal fun HomelabStatusChip(text: String, color: Color) {
    Surface(color = color.copy(alpha = 0.16f), shape = RoundedCornerShape(50)) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(Modifier.size(6.dp).background(color, CircleShape))
            Text(
                text, color = LocalHKIAppColors.current.onSurface,
                style = MaterialTheme.typography.labelSmall, maxLines = 1
            )
        }
    }
}

/** A big value with a small label under it, for card and hero stats. */
@Composable
internal fun RowScope.HomelabStat(value: String, label: String, icon: String? = null, color: Color? = null, big: Boolean = false) {
    val appColors = LocalHKIAppColors.current
    Column(Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (icon != null) MdiIcon(icon, tint = color ?: appColors.onMuted, size = if (big) 18.dp else 14.dp)
            Text(
                value,
                color = appColors.onSurface,
                style = if (big) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis
            )
        }
        Text(label, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun HomelabProgressBar(fraction: Float?, color: Color, modifier: Modifier = Modifier, height: Dp = 6.dp) {
    Box(modifier.fillMaxWidth().height(height).background(color.copy(alpha = 0.14f), RoundedCornerShape(height))) {
        if (fraction != null) {
            Box(
                Modifier.fillMaxWidth(fraction.coerceIn(0.015f, 1f)).fillMaxHeight()
                    .background(color, RoundedCornerShape(height))
            )
        }
    }
}

@Composable
internal fun HomelabSectionLabel(text: String, trailing: String? = null) {
    val appColors = LocalHKIAppColors.current
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text.uppercase(), modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelSmall, color = appColors.onMuted,
            fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp
        )
        if (trailing != null) Text(trailing, style = MaterialTheme.typography.labelSmall, color = appColors.onMuted)
    }
}

@Composable
internal fun HomelabEmptyState(icon: String, message: String, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    val appColors = LocalHKIAppColors.current
    Column(
        modifier.fillMaxWidth().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MdiIcon(icon, tint = appColors.onMuted.copy(alpha = 0.45f), size = 36.dp)
        Text(message, color = appColors.onMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        if (onRetry != null) TextButton(onClick = onRetry) { Text(stringResource(R.string.ui_try_again_042c862)) }
    }
}

/** A rounded row container used for list items inside dialogs and views. */
@Composable
internal fun HomelabRow(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val appColors = LocalHKIAppColors.current
    Surface(
        modifier = modifier.fillMaxWidth().clip(itemCornerShape())
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = itemCornerShape(),
        color = appColors.subtleSurface
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

/** A labelled toggle bound to a switch entity. */
@Composable
internal fun HomelabSwitchRow(
    title: String,
    subtitle: String?,
    icon: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    val appColors = LocalHKIAppColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HomelabIconBadge(icon, if (checked) MaterialTheme.colorScheme.primary else appColors.onMuted, 30.dp)
        Column(Modifier.weight(1f)) {
            Text(title, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Service calls from cards
// ─────────────────────────────────────────────────────────────────────────────

/** Fire-and-report service call for card controls; failures land in a short toast. */
@Composable
internal fun rememberHomelabActions(viewModel: MainViewModel): HomelabActions {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val failed = stringResource(R.string.homelab_action_failed)
    return remember(viewModel, scope) {
        HomelabActions { domain, service, payload ->
            scope.launch {
                runCatching { viewModel.callServiceRawAwait(domain, service, payload) }
                    .onFailure {
                        android.widget.Toast.makeText(context, failed.format(it.message ?: ""), android.widget.Toast.LENGTH_SHORT).show()
                    }
            }
        }
    }
}

internal fun interface HomelabActions {
    fun call(domain: String, service: String, payload: JsonObject)

    fun press(entityId: String) = call("button", "press", buildJsonObject { put("entity_id", entityId) })
    fun setSwitch(entityId: String, on: Boolean) =
        call(entityId.substringBefore('.'), if (on) "turn_on" else "turn_off", buildJsonObject { put("entity_id", entityId) })
    fun setNumber(entityId: String, value: Double) =
        call("number", "set_value", buildJsonObject { put("entity_id", entityId); put("value", JsonPrimitive(value)) })
}

/**
 * The response of a data-returning service, refreshed every [every] while this is composed (and
 * once when [key] changes). Held in composition state rather than the view model, so nothing is
 * left running once the card or dialog leaves the screen.
 */
@Composable
internal fun <T> rememberServiceData(
    key: Any?,
    every: Duration?,
    initial: T,
    /**
     * Keeps the last good value for the life of the process under this name (plus [key]), so a
     * card that scrolls off and back starts from what it showed instead of from [initial] and a
     * fresh round of calls; one failed or cut-off reload then cannot blank its pictures.
     */
    cacheKey: String? = null,
    load: suspend () -> T
): ServiceData<T> {
    val fullKey = cacheKey?.let { "$it|$key" }
    val failures = LocalServiceFailures.current
    val failureId = remember { Any() }
    var data by remember(key) {
        @Suppress("UNCHECKED_CAST")
        val cached = fullKey?.takeIf(serviceDataCache::containsKey)?.let { serviceDataCache[it] as T }
        mutableStateOf(ServiceData(cached ?: initial, loading = cached == null, error = null))
    }
    var refreshTick by remember(key) { mutableIntStateOf(0) }
    // The latest lambda, so a client rebuilt from changed settings is the one that gets called.
    val latestLoad by rememberUpdatedState(load)
    // Closing a sign-in page reloads whatever was waiting for it.
    val signedIn by com.jimz011apps.hki7.data.SsoSignIn.signedIn.collectAsState()
    LaunchedEffect(key, refreshTick, signedIn) {
        // A one-shot load (every == null) that fails is retried a few times: pages are composed
        // in the background at app start, often before the network is up, and nothing else would
        // ever ask again.
        var retries = 0
        while (true) {
            data = data.copy(loading = true)
            data = try {
                val value = latestLoad()
                if (fullKey != null && value != null) serviceDataCache[fullKey] = value
                ServiceData(value, loading = false, error = null)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ServiceData(data.value, loading = false, error = e.message ?: e.toString())
            }
            if (every == null) {
                if (data.error == null || retries >= ONE_SHOT_RETRY_DELAYS.size) break
                delay(ONE_SHOT_RETRY_DELAYS[retries++])
                continue
            }
            // Signed out: asking again every few seconds cannot help until the user signs in.
            delay(if (isSignInError(data.error)) maxOf(every, 1.minutes) else every)
        }
    }
    if (failures != null) {
        val error = data.error
        LaunchedEffect(error) { if (error == null) failures.remove(failureId) else failures[failureId] = error }
        androidx.compose.runtime.DisposableEffect(failures) { onDispose { failures.remove(failureId) } }
    }
    return data.copy(refresh = { refreshTick++ })
}

/**
 * Errors of the service loads inside a dialog or page, so it can offer the way to the service's
 * settings once something fails to load (an expired sign-in, a changed address).
 */
internal val LocalServiceFailures = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.snapshots.SnapshotStateMap<Any, String>?> { null }

/** "Not connected" with the error and a button to the service's settings; nothing while all loads succeed. */
@Composable
internal fun ServiceFailureBanner(failures: Map<Any, String>, settingsRoute: String?, onBeforeOpen: () -> Unit = {}) {
    val error = failures.values.firstOrNull()
    val signIn = rememberServiceSignIn(settingsRoute, error)
    if (error == null) return
    val openSettings = com.jimz011apps.hki7.ui.components.LocalOpenSettingsRoute.current
    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = itemCornerShape(), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MdiIcon("mdi:alert-circle-outline", tint = MaterialTheme.colorScheme.onErrorContainer, size = 20.dp)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.homelab_service_failed), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.labelLarge)
                Text(error, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (signIn != null) {
                androidx.compose.material3.FilledTonalButton(onClick = signIn.open) {
                    Text(stringResource(R.string.homelab_service_sign_in))
                }
            } else if (settingsRoute != null && openSettings != null) {
                androidx.compose.material3.FilledTonalButton(onClick = { onBeforeOpen(); openSettings(settingsRoute) }) {
                    Text(stringResource(R.string.homelab_service_open_settings))
                }
            }
        }
    }
}

private val ONE_SHOT_RETRY_DELAYS = listOf(3.seconds, 10.seconds, 30.seconds, 60.seconds)

/** Last good [rememberServiceData] values by cache key; see its `cacheKey`. */
private val serviceDataCache = java.util.concurrent.ConcurrentHashMap<String, Any>()

internal data class ServiceData<T>(
    val value: T,
    val loading: Boolean,
    val error: String?,
    val refresh: () -> Unit = {}
)

// ─────────────────────────────────────────────────────────────────────────────
// Dialog scaffold
// ─────────────────────────────────────────────────────────────────────────────

@Composable
internal fun HomelabDialog(
    title: String,
    icon: String,
    tabs: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    headerTrailing: (@Composable () -> Unit)? = null,
    /** A button to the service's full page, for summary dialogs. */
    openLabel: String? = null,
    onOpen: (() -> Unit)? = null,
    /** The connected app's settings, offered when a load in the dialog fails. */
    settingsRoute: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val failures = remember { androidx.compose.runtime.mutableStateMapOf<Any, String>() }
    AlertDialog(
        onDismissRequest = onDismiss,
        stableHeight = true,
        dismissOnTapOutside = true,
        icon = { MdiIcon(icon, tint = MaterialTheme.colorScheme.primary, size = 24.dp) },
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                headerTrailing?.invoke()
            }
        },
        text = {
            Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (tabs.size > 1) {
                    // Intrinsic height: the strip's overflow chevron fills the height it is given, and
                    // this column has the dialog's whole fixed height to give.
                    com.jimz011apps.hki7.ui.components.SettingsTabRow(
                        tabs = tabs, selected = selected, onSelect = onSelect,
                        modifier = Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)
                    )
                }
                if (settingsRoute != null) ServiceFailureBanner(failures, settingsRoute, onBeforeOpen = onDismiss)
                val scroll = rememberScrollState()
                androidx.compose.runtime.CompositionLocalProvider(LocalServiceFailures provides failures.takeIf { settingsRoute != null }) {
                    Column(
                        Modifier.weight(1f).fadingEdges(scroll).verticalScroll(scroll),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        content = content
                    )
                }
            }
        },
        confirmButton = {
            if (onOpen != null) {
                Button(onClick = { onDismiss(); onOpen() }) { Text(openLabel ?: stringResource(R.string.homelab_open_page)) }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_close_bbfa773)) }
            }
        },
        dismissButton = if (onOpen != null) ({ TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_close_bbfa773)) } }) else null
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// Settings
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun HomelabWidgetSettingsDialog(
    widget: HKIHomelabWidget,
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    onSave: (HKIHomelabWidget) -> Unit
) {
    var title by remember(widget) { mutableStateOf(widget.title ?: "") }
    var width by remember(widget) { mutableStateOf(if (widget.width == "third") "half" else widget.width) }
    var isSquare by remember(widget) { mutableStateOf(widget.isSquare) }
    var backgroundUrl by remember(widget) { mutableStateOf(widget.backgroundUrl) }
    var hidden by remember(widget) { mutableStateOf(widget.hiddenSources.toSet()) }
    var displayMode by remember(widget) { mutableStateOf(widget.displayMode) }
    var displayTarget by remember(widget) { mutableStateOf(widget.displayTarget) }
    var options by remember(widget) { mutableStateOf(widget.options) }
    var page by remember(widget) { mutableStateOf("sources") }
    var visSpec by remember(widget) { mutableStateOf(widget.toVisibilitySpec()) }
    val registry by viewModel.entityRegistry.collectAsState()
    LaunchedEffect(Unit) { viewModel.fetchRegistries() }
    val appColors = LocalHKIAppColors.current

    val scroll = rememberScrollState()
    AlertDialog(
        stableHeight = true,
        onDismissRequest = onDismiss,
        title = {
            com.jimz011apps.hki7.ui.components.ModernSettingsDialogTitle(
                homelabKindTitle(widget.kind),
                stringResource(R.string.homelab_settings_subtitle)
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxHeight().fadingEdges(scroll).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                com.jimz011apps.hki7.ui.components.SettingsTabRow(
                    tabs = listOf(
                        "sources" to stringResource(R.string.widgets_tab_data_sources),
                        "appearance" to stringResource(R.string.widgets_tab_appearance),
                        "visibility" to stringResource(R.string.ui_visibility_7d9ff4f)
                    ),
                    selected = page,
                    onSelect = { page = it }
                )
                when (page) {
                    "sources" -> {
                        OutlinedTextField(
                            value = title, onValueChange = { title = it },
                            label = { Text(stringResource(R.string.ui_title_768e0c1)) },
                            placeholder = { Text(homelabKindTitle(widget.kind)) },
                            singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                        if (homelabKindPlatforms(widget.kind).isNotEmpty()) com.jimz011apps.hki7.ui.components.SettingsSubcategory(
                            stringResource(R.string.homelab_sources_title),
                            stringResource(R.string.homelab_sources_subtitle)
                        )
                        homelabKindPlatforms(widget.kind).forEach { platform ->
                            val count = registry.count { it.platform == platform && it.disabled_by == null }
                            HomelabSwitchRow(
                                title = homelabPlatformName(platform),
                                subtitle = if (count > 0) pluralStringResource(R.plurals.homelab_source_found, count, count)
                                else stringResource(R.string.homelab_source_missing),
                                icon = homelabPlatformIcon(platform),
                                checked = platform !in hidden,
                                enabled = count > 0
                            ) { on -> hidden = if (on) hidden - platform else hidden + platform }
                        }
                        if (homelabKindPlatforms(widget.kind).isNotEmpty()) Text(
                            stringResource(R.string.homelab_sources_help),
                            style = MaterialTheme.typography.bodySmall, color = appColors.onMuted
                        )
                        when (widget.kind) {
                            // Only the half-width cards show one title at a time; the wide ones are a shelf.
                            HOMELAB_KIND_MEDIA, HOMELAB_KIND_PLEX_RECENT -> if (width != "full") HomelabIntervalPicker(
                                stringResource(R.string.homelab_slide_interval_title), options, HOMELAB_DEFAULT_MEDIA_INTERVAL
                            ) { options = it }
                            HOMELAB_KIND_IMMICH -> ImmichWidgetOptions(displayMode, options, onDisplay = { displayMode = it }, onOptions = { options = it })
                            com.jimz011apps.hki7.data.HOMELAB_KIND_METUBE -> MeTubeWidgetOptions(displayMode, options, onDisplay = { displayMode = it }, onOptions = { options = it })
                            com.jimz011apps.hki7.data.HOMELAB_KIND_TAUTULLI -> TautulliWidgetOptions(displayMode, options, onDisplay = { displayMode = it }, onOptions = { options = it })
                            com.jimz011apps.hki7.data.HOMELAB_KIND_DUPLICACY -> DuplicacyWidgetOptions(displayMode, onDisplay = { displayMode = it })
                            com.jimz011apps.hki7.data.HOMELAB_KIND_SPOTIFY -> SpotifyWidgetOptions(displayMode, options, onDisplay = { displayMode = it }, onOptions = { options = it })
                            com.jimz011apps.hki7.data.HOMELAB_KIND_STASH -> StashWidgetOptions(displayMode, options, onDisplay = { displayMode = it }, onOptions = { options = it })
                            com.jimz011apps.hki7.data.HOMELAB_KIND_GITHUB -> GithubWidgetOptions(viewModel, options) { options = it }
                            com.jimz011apps.hki7.data.HOMELAB_KIND_UPTIME -> UptimeWidgetOptions(viewModel, options) { options = it }
                            com.jimz011apps.hki7.data.HOMELAB_KIND_XBOX -> XboxWidgetOptions(viewModel, options) { options = it }
                            com.jimz011apps.hki7.data.HOMELAB_KIND_SPEEDTEST -> SpeedtestWidgetOptions(options) { options = it }
                            com.jimz011apps.hki7.data.HOMELAB_KIND_UPS -> UpsWidgetOptions(viewModel, options) { options = it }
                            com.jimz011apps.hki7.data.HOMELAB_KIND_RADIO_BROWSER -> RadioBrowserWidgetOptions(viewModel, options) { options = it }
                        }
                        if (widget.kind == HOMELAB_KIND_UNIFI) {
                            UnifiDisplayPicker(viewModel, registry, displayMode, displayTarget) { mode, target ->
                                displayMode = mode; displayTarget = target
                            }
                        }
                    }
                    "appearance" -> {
                        WidgetWidthSelector(width = width, onWidthChange = { width = it })
                        Text(stringResource(R.string.ui_shape_ea5c1a2), style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = !isSquare, onClick = { isSquare = false }, label = { Text(stringResource(R.string.ui_standard_2dfa660)) })
                            FilterChip(selected = isSquare, onClick = { isSquare = true }, label = { Text(stringResource(R.string.ui_square_82810cb)) })
                        }
                        if (width != "full") {
                            Text(stringResource(R.string.homelab_compact_title), style = MaterialTheme.typography.labelLarge)
                            val compact = options[HOMELAB_OPTION_COMPACT] ?: HOMELAB_COMPACT_PICTURE
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    HOMELAB_COMPACT_PICTURE to R.string.homelab_compact_picture,
                                    HOMELAB_COMPACT_STATS to R.string.homelab_compact_stats,
                                    HOMELAB_COMPACT_FULL to R.string.homelab_compact_full
                                ).filter { (key, _) -> key != HOMELAB_COMPACT_STATS || widget.kind in HOMELAB_KINDS_WITH_STATS }.forEach { (key, label) ->
                                    FilterChip(
                                        selected = compact == key,
                                        onClick = { options = options + (HOMELAB_OPTION_COMPACT to key) },
                                        label = { Text(stringResource(label)) }
                                    )
                                }
                            }
                            Text(stringResource(R.string.homelab_compact_help), style = MaterialTheme.typography.bodySmall, color = appColors.onMuted)
                        }
                        WidgetBackgroundSelector(backgroundUrl) { backgroundUrl = it }
                    }
                    else -> {
                        com.jimz011apps.hki7.ui.components.SettingsSubcategory(
                            stringResource(R.string.ui_visibility_7d9ff4f),
                            stringResource(R.string.ui_hide_this_button_or_schedule_when_it_appears_a28bf66)
                        )
                        com.jimz011apps.hki7.ui.components.VisibilityEditor(visSpec) { visSpec = it }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    widget.copy(
                        title = title.ifBlank { null },
                        width = width,
                        isSquare = isSquare,
                        backgroundUrl = backgroundUrl,
                        hiddenSources = hidden.toList(),
                        displayMode = displayMode,
                        displayTarget = displayTarget,
                        options = options,
                        isHidden = visSpec.hidden,
                        visibilityStart = visSpec.start,
                        visibilityEnd = visSpec.end,
                        visibilityRangeMode = visSpec.rangeMode,
                        visibilityRecurrence = visSpec.recurrence,
                        visibilityConditionEntityId = visSpec.conditionEntityId,
                        visibilityConditionState = visSpec.conditionState,
                        visibilityConditionNegate = visSpec.conditionNegate,
                        visibilityConditions = visSpec.conditions,
                        visibilityMatch = visSpec.match
                    )
                )
            }) { Text(stringResource(R.string.ui_save_efc007a)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_cancel_77dfd21)) } }
    )
}

/**
 * A column that shows only the children that fit whole: a card's client or request list keeps
 * its 16:9 frame on every screen size and font scale instead of cutting the last row in half.
 * Rows sit at the bottom of the space.
 */
@Composable
internal fun HomelabFitColumn(
    modifier: Modifier = Modifier,
    spacing: Dp = 6.dp,
    content: @Composable () -> Unit
) {
    androidx.compose.ui.layout.Layout(content = content, modifier = modifier) { measurables, constraints ->
        val gap = spacing.roundToPx()
        val loose = constraints.copy(minHeight = 0)
        val placeables = ArrayList<androidx.compose.ui.layout.Placeable>()
        var used = 0
        for (m in measurables) {
            val p = m.measure(loose)
            val next = used + (if (placeables.isEmpty()) 0 else gap) + p.height
            if (constraints.hasBoundedHeight && next > constraints.maxHeight) break
            placeables += p
            used = next
        }
        val width = placeables.maxOfOrNull { it.width }?.coerceAtLeast(constraints.minWidth) ?: constraints.minWidth
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else used.coerceAtLeast(constraints.minHeight)
        layout(width, height) {
            // Rows sit at the foot, so whatever space is left stays between them and the stats.
            var y = height - used
            placeables.forEach { it.placeRelative(0, y); y += it.height + gap }
        }
    }
}
