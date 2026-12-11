package com.jimz011apps.hki7.ui.screens

import kotlin.time.Duration.Companion.milliseconds
import android.app.DownloadManager
import android.content.Context
import android.os.Environment
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.CalibreWebBook
import com.jimz011apps.hki7.data.CalibreWebClient
import com.jimz011apps.hki7.data.ConnectedService
import com.jimz011apps.hki7.data.ConnectedServiceStore
import com.jimz011apps.hki7.data.HKIHomelabWidget
import com.jimz011apps.hki7.data.OpenBook
import com.jimz011apps.hki7.data.OpenBooksEvent
import com.jimz011apps.hki7.data.OpenBooksSession
import com.jimz011apps.hki7.data.OpenBooksState
import com.jimz011apps.hki7.data.ServiceConfig
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.Screen
import com.jimz011apps.hki7.ui.components.HKIPage
import com.jimz011apps.hki7.ui.components.LocalMediaPlayerBarInset
import com.jimz011apps.hki7.ui.components.LocalOpenSettingsRoute
import com.jimz011apps.hki7.ui.components.LocalOpenTopLevelRoute
import com.jimz011apps.hki7.ui.components.SettingsTabRow
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.minutes

const val CALIBRE_WEB_PAGE_KEY = "calibre_web"

private const val CW_TAB_NEW = "new"
private const val CW_TAB_RANDOM = "random"
private const val CW_TAB_TOP = "top"
private const val CW_TAB_POPULAR = "popular"
private const val CW_TAB_OPENBOOKS = "openbooks"

/** The OPDS feed behind each tab; a search goes to `search/<query>` instead. */
private fun calibreFeedPath(tab: String) = when (tab) {
    CW_TAB_RANDOM -> "discover"
    CW_TAB_TOP -> "rated"
    CW_TAB_POPULAR -> "hot"
    else -> "new"
}

// ─────────────────────────────────────────────────────────────────────────────
// Widget
// ─────────────────────────────────────────────────────────────────────────────

@Composable
internal fun CalibreWebHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val config = rememberServiceConfig(ConnectedService.CALIBRE_WEB)
    val title = stringResource(R.string.homelab_calibre_web_title)
    if (config?.isConfigured(ConnectedService.CALIBRE_WEB) != true) {
        ServiceSetupCard(widget, ConnectedService.CALIBRE_WEB, title, isEditMode)
        return
    }
    val appColors = LocalHKIAppColors.current
    val client = remember(config) { CalibreWebClient(config) }
    val openPage = LocalOpenTopLevelRoute.current
    val newest = rememberServiceData(key = config, every = 30.minutes, initial = null as List<CalibreWebBook>?, cacheKey = "calibre-web-new") {
        client.feed("new")
    }
    val books = newest.value
    HomelabCardFrame(
        widget = widget, icon = "mdi:bookshelf", title = title,
        failure = newest.error.takeIf { books == null }, settingsRoute = connectedServiceSettingsRoute(ConnectedService.CALIBRE_WEB),
        status = books?.let { "${it.size} ${stringResource(R.string.calibre_web_card_books)}" }, statusColor = MaterialTheme.colorScheme.primary,
        onClick = if (isEditMode) null else ({ val _ = openPage?.invoke(Screen.CalibreWeb.route) }),
        hero = { square -> HomelabHeroValue("%,d".format(books?.size ?: 0), stringResource(R.string.calibre_web_tab_new), "mdi:bookshelf", square = square) }
    ) {
        if (books == null) {
            HomelabEmptyState("mdi:bookshelf", newest.error ?: stringResource(R.string.homelab_loading), Modifier.weight(1f))
            return@HomelabCardFrame
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            books.take(3).forEach { book ->
                Text(book.title, color = appColors.onSurface, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Page
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun CalibreWebScreen(viewModel: MainViewModel, onBack: (() -> Unit)? = null) {
    val config = rememberServiceConfig(ConnectedService.CALIBRE_WEB)
    val openSettings = LocalOpenSettingsRoute.current
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val client = remember(config) { config?.takeIf { it.isConfigured(ConnectedService.CALIBRE_WEB) }?.let(::CalibreWebClient) }
    val openBooks by remember(context) { ConnectedServiceStore.configFlow(context, ConnectedService.OPENBOOKS) }.collectAsState(initial = ServiceConfig())
    var tab by rememberSaveable { mutableStateOf(CW_TAB_NEW) }
    var query by rememberSaveable { mutableStateOf("") }
    var searched by rememberSaveable { mutableStateOf<String?>(null) }
    val openBooksConnected = openBooks.isConfigured(ConnectedService.OPENBOOKS)
    // A remembered OpenBooks tab falls back once OpenBooks is disconnected.
    val shownTab = if (tab == CW_TAB_OPENBOOKS && !openBooksConnected) CW_TAB_NEW else tab

    HKIPage(
        viewModel = viewModel,
        title = stringResource(R.string.homelab_calibre_web_title),
        subtitle = stringResource(R.string.connected_apps_calibre_web_subtitle),
        pageKey = CALIBRE_WEB_PAGE_KEY,
        onBack = onBack,
        pageSettingsTitle = stringResource(R.string.calibre_web_page_settings),
        showBadgeBar = false,
        headerBar = if (client == null) null else ({
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.calibre_web_search_hint)) },
                    leadingIcon = { MdiIcon("mdi:magnify", size = 20.dp) },
                    trailingIcon = if (searched != null || query.isNotEmpty()) ({
                        androidx.compose.material3.IconButton(onClick = { query = ""; searched = null }) { MdiIcon("mdi:close", size = 18.dp) }
                    }) else null,
                    singleLine = true, modifier = Modifier.fillMaxWidth(), shape = itemCornerShape(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { searched = query.trim().ifEmpty { null }; focus.clearFocus() })
                )
                // The tabs stay during a search when OpenBooks is connected: switching between the
                // library and OpenBooks then keeps the words.
                if (searched == null || openBooksConnected) SettingsTabRow(
                    tabs = listOfNotNull(
                        CW_TAB_NEW to stringResource(R.string.calibre_web_tab_new),
                        CW_TAB_RANDOM to stringResource(R.string.calibre_web_tab_random),
                        CW_TAB_TOP to stringResource(R.string.calibre_web_tab_top),
                        CW_TAB_POPULAR to stringResource(R.string.calibre_web_tab_popular),
                        if (openBooksConnected) CW_TAB_OPENBOOKS to stringResource(R.string.homelab_openbooks_title) else null,
                    ),
                    selected = shownTab,
                    onSelect = {
                        // From one library list to another means that list, not the search again.
                        if (it != CW_TAB_OPENBOOKS && shownTab != CW_TAB_OPENBOOKS) { searched = null; query = "" }
                        tab = it
                    }
                )
            }
        })
    ) { padding ->
        val c = client
        if (c == null) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(top = 80.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HomelabEmptyState("mdi:bookshelf", stringResource(R.string.homelab_requires_calibre_web))
                if (config != null) Button(onClick = { openSettings?.invoke(connectedServiceSettingsRoute(ConnectedService.CALIBRE_WEB)) }) {
                    Text(stringResource(R.string.homelab_service_open_settings))
                }
            }
            return@HKIPage
        }
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (shownTab == CW_TAB_OPENBOOKS) {
                OpenBooksSearchSection(searched.orEmpty(), openBooks)
            } else {
            val failures = remember { androidx.compose.runtime.mutableStateMapOf<Any, String>() }
            ServiceFailureBanner(failures, connectedServiceSettingsRoute(ConnectedService.CALIBRE_WEB))
            androidx.compose.runtime.CompositionLocalProvider(LocalServiceFailures provides failures) {
                CalibreBookList(c, tab = shownTab, searched = searched)
            }
            }
            Spacer(Modifier.fillMaxWidth().height(96.dp + LocalMediaPlayerBarInset.current))
        }
    }
}

@Composable
private fun CalibreBookList(client: CalibreWebClient, tab: String, searched: String?) {
    val books = rememberServiceData(
        key = listOf(client.hashCode(), tab, searched), every = null, initial = emptyList()
    ) { if (searched != null) client.search(searched) else client.feed(calibreFeedPath(tab)) }
    val appColors = LocalHKIAppColors.current
    when {
        books.value.isEmpty() -> HomelabEmptyState(
            "mdi:bookshelf",
            books.error ?: stringResource(if (books.loading) R.string.homelab_loading else R.string.calibre_web_empty),
            onRetry = books.refresh.takeIf { !books.loading },
        )
        else -> books.value.forEach { book -> CalibreBookRow(client, book, appColors.onSurface, appColors.onMuted) }
    }
}

@Composable
private fun CalibreBookRow(client: CalibreWebClient, book: CalibreWebBook, onSurface: Color, muted: Color) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.width(60.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center
        ) {
            MdiIcon("mdi:book-open-page-variant", tint = muted, size = 22.dp)
            book.coverUrl?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(book.title, color = onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            book.author?.let { Text(it, color = muted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                book.downloads.forEach { (format, url) ->
                    OutlinedButton(onClick = { downloadCalibreBook(context, client, book, format, url) }) {
                        MdiIcon("mdi:download", size = 16.dp)
                        Spacer(Modifier.width(4.dp))
                        Text(format)
                    }
                }
            }
        }
    }
}

/** Hands the file to the system download manager, with the account's login for Calibre-Web. */
private fun downloadCalibreBook(context: Context, client: CalibreWebClient, book: CalibreWebBook, format: String, url: String) {
    if (com.jimz011apps.hki7.data.DemoConnectedServices.isDemoUrl(url)) {
        Toast.makeText(context, context.getString(R.string.calibre_web_demo_download), Toast.LENGTH_SHORT).show()
        return
    }
    val safeTitle = book.title.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120)
    val request = DownloadManager.Request(url.toUri())
        .setTitle(book.title)
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "$safeTitle.${format.lowercase()}")
    client.headers().filterKeys { !it.equals("Accept", ignoreCase = true) }.forEach { (k, v) -> request.addRequestHeader(k, v) }
    (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
    Toast.makeText(context, context.getString(R.string.calibre_web_download_started, book.title), Toast.LENGTH_SHORT).show()
}

/**
 * OpenBooks, for the same words as the library search, through its own session. Without a search
 * it only says what it is for; the session opens once there is something to look for.
 */
@Composable
private fun OpenBooksSearchSection(query: String, config: ServiceConfig) {
    val appColors = LocalHKIAppColors.current
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.homelab_openbooks_title), color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.calibre_web_openbooks_hint), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
        if (query.isNotBlank()) OpenBooksResults(query, config)
    }
}

@Composable
private fun OpenBooksResults(query: String, config: ServiceConfig) {
    val context = LocalContext.current
    val appColors = LocalHKIAppColors.current
    // Read here, in composition: the session coroutine below must not query resources itself.
    val connectingText = stringResource(R.string.calibre_web_openbooks_connecting)
    val savedFormat = stringResource(R.string.calibre_web_openbooks_saved)
    var results by remember(query) { mutableStateOf<List<OpenBook>?>(null) }
    var status by remember(query) { mutableStateOf<String?>(connectingText) }
    val session = remember(query, config) { OpenBooksSession(context.applicationContext, config) }
    DisposableEffect(session) { onDispose { session.close() } }
    LaunchedEffect(session) {
        launch {
            session.events.collect { event ->
                when (event) {
                    is OpenBooksEvent.Results -> { results = event.books; status = null }
                    is OpenBooksEvent.Saved -> status = savedFormat.format(event.name)
                    is OpenBooksEvent.Failed -> status = event.message
                    is OpenBooksEvent.Status -> status = listOfNotNull(event.title, event.detail).joinToString(" · ").ifEmpty { null }
                }
            }
        }
        session.connect()
        if (withTimeoutOrNull(15_000.milliseconds) { session.state.first { it == OpenBooksState.CONNECTED } } == null) {
            status = connectingText
            return@LaunchedEffect
        }
        session.search(query)
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        status?.let { Text(it, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall) }
        results?.forEach { book ->
            Row(Modifier.fillMaxWidth().clip(itemCornerShape()).clickable { session.download(book) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(book.title, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOf(book.author, book.format, book.size).filter { it.isNotBlank() }.joinToString(" · "), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                MdiIcon("mdi:download", tint = appColors.onMuted, size = 20.dp)
            }
        }
    }
}
