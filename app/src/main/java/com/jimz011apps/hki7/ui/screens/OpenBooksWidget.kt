package com.jimz011apps.hki7.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalResources
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.ConnectedService
import com.jimz011apps.hki7.data.HKIHomelabWidget
import com.jimz011apps.hki7.data.OpenBook
import com.jimz011apps.hki7.data.OpenBooksEvent
import com.jimz011apps.hki7.data.OpenBooksSession
import com.jimz011apps.hki7.data.OpenBooksState
import com.jimz011apps.hki7.data.ServiceConfig
import com.jimz011apps.hki7.data.openBookMime
import com.jimz011apps.hki7.data.ConnectedServiceStore
import com.jimz011apps.hki7.data.OpenBooksFiles
import com.jimz011apps.hki7.data.SavedBook
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon

@Composable
internal fun OpenBooksHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val config = rememberServiceConfig(ConnectedService.OPENBOOKS)
    val title = stringResource(R.string.homelab_openbooks_title)
    if (config?.isConfigured(ConnectedService.OPENBOOKS) != true) {
        ServiceSetupCard(widget, ConnectedService.OPENBOOKS, title, isEditMode)
        return
    }
    val appColors = LocalHKIAppColors.current
    var dialog by remember(widget.id) { mutableStateOf(false) }
    HomelabCardFrame(
        widget = widget, icon = "mdi:book-open-page-variant", title = title,
        status = stringResource(R.string.openbooks_tap_to_search), statusColor = MaterialTheme.colorScheme.primary,
        onClick = if (isEditMode) null else ({ dialog = true }),
        hero = { square ->
            Box(
                Modifier.size(if (square) 88.dp else 64.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center
            ) { MdiIcon("mdi:book-search", tint = MaterialTheme.colorScheme.primary, size = if (square) 44.dp else 32.dp) }
        }
    ) {
        Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.Center) {
            Surface(
                color = appColors.subtleSurface, shape = itemCornerShape(),
                modifier = Modifier.fillMaxWidth().clip(itemCornerShape()).then(if (isEditMode) Modifier else Modifier.clickable { dialog = true })
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MdiIcon("mdi:magnify", tint = appColors.onMuted, size = 20.dp)
                    Text(stringResource(R.string.openbooks_search_hint), color = appColors.onMuted, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                }
            }
        }
    }
    if (dialog) OpenBooksDialog(config) { dialog = false }
}

private enum class BookState { REQUESTED, SAVED }

internal const val OPENBOOKS_OPT_FOLDER = "folder"

/**
 * Search and download. The websocket lives as long as the dialog: OpenBooks joins IRC on connect
 * (a few seconds), searches take a while to come back from the channel, and a requested book
 * arrives when the bot has sent it, then goes straight into Downloads/OpenBooks.
 */
@Composable
private fun OpenBooksDialog(config: ServiceConfig, onDismiss: () -> Unit) {
    val resources = LocalResources.current
    val context = LocalContext.current
    val appColors = LocalHKIAppColors.current
    val focus = LocalFocusManager.current
    val session = remember(config) { OpenBooksSession(context.applicationContext, config) }
    val state by session.state.collectAsState()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<OpenBook>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var books by remember { mutableStateOf(mapOf<String, BookState>()) }
    var formatFilter by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val folderValue by remember(context) {
        ConnectedServiceStore.optionFlow(context, ConnectedService.OPENBOOKS, OPENBOOKS_OPT_FOLDER)
    }.collectAsState(initial = null)
    val folder = folderValue?.let(Uri::parse)?.takeIf { OpenBooksFiles.hasAccess(context, it) }
    SideEffect { session.folder = folder }
    var filesTick by remember { mutableIntStateOf(0) }
    var saved by remember { mutableStateOf(listOf<SavedBook>()) }
    LaunchedEffect(folder, filesTick) {
        saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { OpenBooksFiles.list(context, folder) }
    }
    var folderName by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(folder) {
        folderName = folder?.let { f -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { OpenBooksFiles.folderName(context, f) } }
    }
    // A download asked for before any folder was chosen waits for the picker, then goes ahead.
    var pendingBook by remember { mutableStateOf<OpenBook?>(null) }
    var askedForFolder by remember { mutableStateOf(false) }
    fun requestDownload(book: OpenBook) {
        if (session.download(book)) {
            books = books + (book.full to BookState.REQUESTED)
            status = resources.getString(R.string.openbooks_requested, book.title) to false
        }
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val _ = runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            session.folder = uri
            scope.launch { ConnectedServiceStore.setOption(context, ConnectedService.OPENBOOKS, OPENBOOKS_OPT_FOLDER, uri.toString()) }
        }
        pendingBook?.let { requestDownload(it) }
        pendingBook = null
    }

    DisposableEffect(session) {
        session.connect()
        onDispose { session.close() }
    }
    LaunchedEffect(session) {
        session.events.collect { e ->
            when (e) {
                is OpenBooksEvent.Status -> {
                    status = listOfNotNull(e.title, e.detail?.takeIf { it.isNotBlank() }).joinToString(" · ") to e.danger
                    if (e.danger) searching = false
                }
                is OpenBooksEvent.Results -> { results = e.books; searching = false; status = null }
                is OpenBooksEvent.Saved -> {
                    filesTick++
                    books = books.filterValues { it != BookState.REQUESTED } // whichever was asked for has arrived
                    status = resources.getString(R.string.openbooks_saved_file, e.name) to false
                }
                is OpenBooksEvent.Failed -> { status = e.message to true; searching = false; books = books.filterValues { it != BookState.REQUESTED } }
            }
        }
    }
    fun runSearch() {
        val q = query.trim()
        if (q.isEmpty() || state != OpenBooksState.CONNECTED) return
        focus.clearFocus()
        if (session.search(q)) { searching = true; results = null; status = null }
    }

    HomelabDialog(
        title = stringResource(R.string.homelab_openbooks_title),
        icon = "mdi:book-open-page-variant",
        tabs = emptyList(), selected = "", onSelect = {}, onDismiss = onDismiss,
        headerTrailing = {
            val (label, color) = when (state) {
                OpenBooksState.CONNECTED -> stringResource(R.string.openbooks_connected) to ServiceGreen
                OpenBooksState.CONNECTING -> stringResource(R.string.openbooks_connecting) to ServiceAmber
                OpenBooksState.CLOSED -> stringResource(R.string.openbooks_disconnected) to ServiceRed
            }
            HomelabStatusChip(label, color)
        }
    ) {
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.openbooks_search_hint)) },
            leadingIcon = { MdiIcon("mdi:magnify", size = 20.dp) },
            singleLine = true, modifier = Modifier.fillMaxWidth(), shape = itemCornerShape(),
            enabled = state == OpenBooksState.CONNECTED,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { runSearch() })
        )
        if (state == OpenBooksState.CLOSED) {
            val openSettings = com.jimz011apps.hki7.ui.components.LocalOpenSettingsRoute.current
            val signIn = rememberServiceSignIn(connectedServiceSettingsRoute(ConnectedService.OPENBOOKS), status?.first)
            val signedIn by com.jimz011apps.hki7.data.SsoSignIn.signedIn.collectAsState()
            val signedInBefore = remember { signedIn }
            LaunchedEffect(signedIn) { if (signedIn != signedInBefore) session.connect() }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.OutlinedButton(onClick = { session.connect() }) { Text(stringResource(R.string.openbooks_reconnect)) }
                if (signIn != null) androidx.compose.material3.FilledTonalButton(onClick = signIn.open) {
                    Text(stringResource(R.string.homelab_service_sign_in))
                } else if (openSettings != null) androidx.compose.material3.FilledTonalButton(onClick = {
                    onDismiss(); openSettings(connectedServiceSettingsRoute(ConnectedService.OPENBOOKS))
                }) { Text(stringResource(R.string.homelab_service_open_settings)) }
            }
        }
        status?.let { (text, danger) ->
            Text(text, color = if (danger) MaterialTheme.colorScheme.error else appColors.onMuted, style = MaterialTheme.typography.bodySmall)
        }
        // Where books go, and the way to change it.
        HomelabRow(onClick = { pickFolder.launch(folder) }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MdiIcon("mdi:folder-download-outline", tint = appColors.onMuted, size = 20.dp)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.openbooks_save_to), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                    Text(
                        folderName ?: stringResource(R.string.openbooks_default_folder),
                        color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Text(stringResource(R.string.openbooks_change_folder), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
        }
        if (saved.isNotEmpty()) {
            HomelabSectionLabel(stringResource(R.string.openbooks_on_phone), saved.size.toString())
            saved.take(if (results == null) 40 else 5).forEach { book ->
                val name = book.name
                val uri = book.uri
                HomelabRow(onClick = { openSavedBook(context, name, uri) }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MdiIcon("mdi:check-circle", tint = ServiceGreen, size = 20.dp)
                        Text(name, color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        MdiIcon("mdi:open-in-new", tint = appColors.onMuted, size = 18.dp)
                    }
                }
            }
        }
        when {
            state == OpenBooksState.CONNECTING -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(stringResource(R.string.openbooks_joining), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
            }
            searching -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(stringResource(R.string.openbooks_searching), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
            }
            results?.isEmpty() == true -> HomelabEmptyState("mdi:book-off-outline", stringResource(R.string.openbooks_no_results))
            results != null -> {
                val list = results.orEmpty()
                val formats = list.map { it.format }.filter { it.isNotBlank() }.distinct().sorted()
                if (formats.size > 1) {
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        androidx.compose.material3.FilterChip(selected = formatFilter == null, onClick = { formatFilter = null }, label = { Text(stringResource(R.string.openbooks_all_formats)) })
                        formats.forEach { f ->
                            androidx.compose.material3.FilterChip(selected = formatFilter == f, onClick = { formatFilter = if (formatFilter == f) null else f }, label = { Text(f.uppercase()) })
                        }
                    }
                }
                val shown = list.filter { formatFilter == null || it.format == formatFilter }
                HomelabSectionLabel(stringResource(R.string.openbooks_results), shown.size.toString())
                shown.take(150).forEach { book ->
                    val bookState = books[book.full]
                    HomelabRow {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(book.title, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (book.author.isNotBlank()) Text(book.author, color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOf(book.format.uppercase(), book.size, book.server).filter { it.isNotBlank() }.joinToString(" · "),
                                    color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1
                                )
                            }
                            when (bookState) {
                                BookState.REQUESTED -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                                else -> FilledTonalIconButton(
                                    onClick = {
                                        if (folder == null && !askedForFolder) {
                                            askedForFolder = true
                                            pendingBook = book
                                            pickFolder.launch(null)
                                        } else {
                                            requestDownload(book)
                                        }
                                    },
                                    enabled = state == OpenBooksState.CONNECTED,
                                    modifier = Modifier.size(36.dp)
                                ) { MdiIcon("mdi:download", size = 18.dp) }
                            }
                        }
                    }
                }
            }
            else -> Text(stringResource(R.string.openbooks_intro_folder), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun openSavedBook(context: android.content.Context, name: String, uri: Uri) {
    val mime = openBookMime(name.substringAfterLast('.', "").lowercase())
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(Intent.createChooser(intent, name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { android.widget.Toast.makeText(context, context.getString(R.string.openbooks_no_reader), android.widget.Toast.LENGTH_LONG).show() }
}
