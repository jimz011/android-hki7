package com.jimz011apps.hki7.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/**
 * OpenBooks (github.com/evan-buss/openbooks): searches IRC ebook channels and fetches the file.
 * There is no HTTP API for searching; the web app talks over a websocket at `/ws` with
 * `{"type": n, "payload": {...}}` frames, and a received book is then served once at
 * `/library/<name>` (deleted after that unless the server runs with --persist). HKI 7 does the
 * same and saves the file in the phone's Downloads, so a book goes straight to the phone.
 *
 * The server accepts one websocket client at a time, so an open OpenBooks browser tab makes this
 * fail with HTTP 400 until it is closed.
 */
data class OpenBook(
    val server: String,
    val author: String,
    val title: String,
    val format: String,
    val size: String,
    /** The raw `!Server Author - Title.epub` line the download request sends back. */
    val full: String,
)

sealed interface OpenBooksEvent {
    data class Status(val title: String, val detail: String?, val danger: Boolean) : OpenBooksEvent
    data class Results(val books: List<OpenBook>, val errors: Int) : OpenBooksEvent
    data class Saved(val name: String, val uri: Uri) : OpenBooksEvent
    data class Failed(val message: String) : OpenBooksEvent
}

enum class OpenBooksState { CONNECTING, CONNECTED, CLOSED }

/** Handshake answers that mean a single sign-on proxy wants the user again. */
private val SIGN_ON_CODES = listOf(301, 302, 303, 307, 308, 401, 403)

private object OpenBooksType {
    const val CONNECT = 1
    const val SEARCH = 2
    const val DOWNLOAD = 3
    const val RATELIMIT = 4
}

class OpenBooksSession(private val context: Context, config: ServiceConfig) {
    private val base = normalizeServiceUrl(config.url).trimEnd('/')
    private val http = OkHttpClient.Builder().pingInterval(30, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).build()
    private var socket: WebSocket? = null
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    @Volatile private var cookie: String? = null

    private val _state = MutableStateFlow(OpenBooksState.CLOSED)
    val state: StateFlow<OpenBooksState> = _state
    private val _events = MutableSharedFlow<OpenBooksEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<OpenBooksEvent> = _events

    /** Folder the person picked (a document tree); null saves to Downloads/OpenBooks. */
    @Volatile var folder: Uri? = null

    /** IRC nickname once connected. */
    val nickname = MutableStateFlow<String?>(null)

    private fun ssoCookies(): String? = nzbHydraSignInCookies(base).takeIf { it.isNotEmpty() }
        ?.entries?.joinToString("; ") { "${it.key}=${it.value}" }

    private fun cookieHeader(): String? = listOfNotNull(cookie?.let { "OpenBooks=$it" }, ssoCookies()).joinToString("; ").ifEmpty { null }

    fun connect() {
        if (_state.value != OpenBooksState.CLOSED) return
        _state.value = OpenBooksState.CONNECTING
        if (demo) {
            nickname.value = "Demo"
            _state.value = OpenBooksState.CONNECTED
            return
        }
        openSocket(ssoRetried = false)
    }

    /**
     * Opens the socket. A single sign-on proxy whose session ran out answers the handshake with its
     * login page; its session is renewed silently and the handshake is tried once more, as the
     * other connected apps do.
     */
    private fun openSocket(ssoRetried: Boolean) {
        val wsUrl = base.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") + "/ws"
        val request = Request.Builder().url(wsUrl).header("User-Agent", "HKI7").apply { cookieHeader()?.let { header("Cookie", it) } }.build()
        socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                response.headers("Set-Cookie").firstOrNull { it.startsWith("OpenBooks=") }?.let {
                    cookie = it.substringAfter("OpenBooks=").substringBefore(';')
                }
                webSocket.send(frame(OpenBooksType.CONNECT) {})
            }

            override fun onMessage(webSocket: WebSocket, text: String) = handle(text)

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val code = response?.code
                if (!ssoRetried && code in SIGN_ON_CODES && ssoSilentRefresh("$base/")) {
                    openSocket(ssoRetried = true)
                    return
                }
                _state.value = OpenBooksState.CLOSED
                _events.tryEmit(
                    OpenBooksEvent.Failed(
                        when {
                            code == 400 -> "OpenBooks is already in use. Close its web page (it allows one connection) and try again."
                            code in SIGN_ON_CODES ->"A login page answered instead of OpenBooks. Sign in to OpenBooks in its settings, then try again."
                            else -> t.message ?: "Could not reach OpenBooks"
                        }
                    )
                )
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                _state.value = OpenBooksState.CLOSED
            }
        })
    }

    /** Closes the socket; a download already being saved still finishes. */
    fun close() {
        socket?.close(1000, null)
        socket = null
        _state.value = OpenBooksState.CLOSED
    }

    /** Frames are capped at 512 bytes by the server; a longer search is cut rather than dropping the socket. */
    fun search(query: String): Boolean {
        if (demo) {
            val q = query.trim().lowercase()
            _events.tryEmit(OpenBooksEvent.Results(DemoConnectedServices.openBooks.filter { q.isEmpty() || q in it.title.lowercase() || q in it.author.lowercase() }, 0))
            return true
        }
        return socket?.send(frame(OpenBooksType.SEARCH) { put("query", query.trim().take(300)) }) == true
    }

    fun download(book: OpenBook): Boolean {
        if (demo) {
            _events.tryEmit(OpenBooksEvent.Failed("Demo mode: books are not downloaded"))
            return true
        }
        return socket?.send(frame(OpenBooksType.DOWNLOAD) { put("book", book.full) }) == true
    }

    /** Demo mode talks to no socket: it answers from the sample library. */
    private val demo = DemoConnectedServices.isDemoUrl(base)

    private fun frame(type: Int, payload: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) =
        buildJsonObject { put("type", type); put("payload", buildJsonObject(payload)) }.toString()

    private fun handle(text: String) {
        val o = parseJsonOrNull(text).obj() ?: return
        val type = o["type"].num()?.toInt()
        val title = o["title"].str().orEmpty()
        val detail = o["detail"].str()
        val danger = o["appearance"].num()?.toInt() == 3
        when (type) {
            OpenBooksType.CONNECT -> {
                nickname.value = o["name"].str()
                _state.value = OpenBooksState.CONNECTED
                _events.tryEmit(OpenBooksEvent.Status(title, detail, false))
            }
            OpenBooksType.SEARCH -> {
                val books = o["books"].arr().orEmpty().mapNotNull(::parseOpenBook)
                _events.tryEmit(OpenBooksEvent.Results(books, o["errors"].arr()?.size ?: 0))
            }
            OpenBooksType.DOWNLOAD -> {
                val path = o["downloadPath"].str()
                val name = o["name"].str() ?: detail ?: "book"
                if (path == null) {
                    _events.tryEmit(OpenBooksEvent.Failed("OpenBooks kept the file on the server (browser downloads are disabled there): $detail"))
                } else {
                    scope.launch {
                        runCatching { save(name, path) }
                            .onSuccess { _events.emit(OpenBooksEvent.Saved(name, it)) }
                            .onFailure { _events.emit(OpenBooksEvent.Failed(it.message ?: "Download failed")) }
                    }
                }
            }
            OpenBooksType.RATELIMIT -> _events.tryEmit(OpenBooksEvent.Status(title, detail, true))
            else -> {
                if (title.isNotBlank()) _events.tryEmit(OpenBooksEvent.Status(title, detail, danger))
                if (danger && _state.value == OpenBooksState.CONNECTING) _state.value = OpenBooksState.CLOSED
            }
        }
    }

    /** Fetches `/library/<name>` once and writes it to Downloads/OpenBooks. */
    private suspend fun save(name: String, path: String): Uri = withContext(Dispatchers.IO) {
        val url = "$base/${path.trimStart('/')}"
        val request = Request.Builder().url(url).header("User-Agent", "HKI7").apply { cookieHeader()?.let { header("Cookie", it) } }.build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw ServiceException("OpenBooks: HTTP ${response.code} fetching $name")
            val body = response.body
            val ext = name.substringAfterLast('.', "").lowercase()
            val mime = openBookMime(ext)
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/OpenBooks")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val tree = folder?.takeIf { OpenBooksFiles.hasAccess(context, it) }
            if (tree != null) {
                val parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree))
                val doc = android.provider.DocumentsContract.createDocument(resolver, parent, mime, name)
                    ?: throw ServiceException("Could not create $name in the chosen folder")
                try {
                    resolver.openOutputStream(doc)?.use { out -> body.byteStream().use { it.copyTo(out) } } ?: throw ServiceException("Could not write to the chosen folder")
                } catch (e: Exception) {
                    val _ = runCatching { android.provider.DocumentsContract.deleteDocument(resolver, doc) }
                    throw e
                }
                return@withContext doc
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw ServiceException("Could not create the file in Downloads")
            try {
                resolver.openOutputStream(uri)?.use { out -> body.byteStream().use { it.copyTo(out) } } ?: throw ServiceException("Could not write to Downloads")
                resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            uri
        }
    }

    companion object {
        /** Connection test: the server answers `/stats` (connected clients) without a websocket. */
        suspend fun test(config: ServiceConfig): String = withContext(Dispatchers.IO) {
            val base = normalizeServiceUrl(config.url).trimEnd('/')
            val text = serviceRequest("OpenBooks", "$base/stats", headers = serviceHeaders(ConnectedService.OPENBOOKS, base, ""))
            val clients = parseJsonOrNull(text).arr()?.size ?: throw ServiceException("Unexpected answer from OpenBooks. Is this its address?")
            if (clients > 0) "OpenBooks · in use by another device right now" else "OpenBooks · ready"
        }
    }
}

internal fun openBookMime(ext: String): String = when (ext) {
    "epub" -> "application/epub+zip"
    "mobi" -> "application/x-mobipocket-ebook"
    "azw3", "azw" -> "application/vnd.amazon.ebook"
    "pdf" -> "application/pdf"
    "zip" -> "application/zip"
    "rar" -> "application/vnd.rar"
    "txt" -> "text/plain"
    else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
}

internal fun parseOpenBook(element: JsonElement?): OpenBook? {
    val o = element.obj() ?: return null
    val full = o["full"].str() ?: return null
    return OpenBook(
        server = o["server"].str().orEmpty(),
        author = o["author"].str().orEmpty(),
        title = o["title"].str() ?: full,
        format = o["format"].str().orEmpty().lowercase(),
        size = o["size"].str()?.takeUnless { it == "N/A" }.orEmpty(),
        full = full,
    )
}

data class SavedBook(val name: String, val uri: Uri, val modified: Long)

/** The books already on the phone: in the picked folder, or in Downloads/OpenBooks. */
object OpenBooksFiles {
    fun hasAccess(context: Context, tree: Uri): Boolean =
        context.contentResolver.persistedUriPermissions.any { it.uri == tree && it.isWritePermission }

    fun folderName(context: Context, tree: Uri): String? = runCatching {
        val doc = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree))
        context.contentResolver.query(doc, arrayOf(android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    fun list(context: Context, tree: Uri?, limit: Int = 40): List<SavedBook> = runCatching {
        val resolver = context.contentResolver
        val out = mutableListOf<SavedBook>()
        if (tree != null && hasAccess(context, tree)) {
            val children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree))
            resolver.query(
                children,
                arrayOf(
                    android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                    android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
                ),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    if (c.getString(3) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR) continue
                    out += SavedBook(c.getString(1) ?: continue, android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)), c.getLong(2))
                }
            }
        } else {
            resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME, MediaStore.Downloads.DATE_MODIFIED),
                "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?", arrayOf("Download/OpenBooks%"), null
            )?.use { c ->
                while (c.moveToNext()) {
                    out += SavedBook(
                        c.getString(1) ?: continue,
                        android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0)),
                        c.getLong(2) * 1000,
                    )
                }
            }
        }
        out.sortedByDescending { it.modified }.take(limit)
    }.getOrDefault(emptyList())
}
