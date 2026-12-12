package com.jimz011apps.hki7.data

import kotlin.time.Duration.Companion.milliseconds
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * NZBHydra 2 as a connected app: search every indexer Hydra knows through its Newznab API, and
 * hand a result to SABnzbd or NZBGet.
 *
 * The phone never fetches an NZB. A result's link is Hydra's own `getnzb/api/…?apikey=` URL,
 * and that URL is what the downloader is given ("add by URL"), so the file travels from Hydra to
 * the downloader directly. Hydra's own "send to downloader" lives on its session-authenticated
 * internal API, which an API key cannot reach — hence the downloader is configured here too.
 */

const val NZB_DOWNLOADER_NONE = ""
const val NZB_DOWNLOADER_SABNZBD = "sabnzbd"
const val NZB_DOWNLOADER_NZBGET = "nzbget"
/** Hand results to whichever downloader NZBHydra itself has configured (its primary one). */
const val NZB_DOWNLOADER_HYDRA = "hydra"

data class NzbHydraConfig(
    val url: String = "",
    val apiKey: String = "",
    val downloaderType: String = NZB_DOWNLOADER_NONE,
    val downloaderUrl: String = "",
    /** SABnzbd API key. */
    val downloaderApiKey: String = "",
    /** NZBGet control username and password. */
    val downloaderUsername: String = "",
    val downloaderPassword: String = "",
    /** Downloader category to file sends under; blank uses the downloader's default. */
    val defaultCategory: String = "",
    /** NZBHydra's own login, only needed for [NZB_DOWNLOADER_HYDRA] when Hydra has auth turned on. */
    val hydraUsername: String = "",
    val hydraPassword: String = "",
) {
    val isConfigured: Boolean get() = url.isNotBlank() && apiKey.isNotBlank()
    val usesHydraDownloader: Boolean get() = downloaderType == NZB_DOWNLOADER_HYDRA
    val hasDownloader: Boolean
        get() = if (usesHydraDownloader) isConfigured else downloaderUrl.isNotBlank() && when (downloaderType) {
            NZB_DOWNLOADER_SABNZBD -> downloaderApiKey.isNotBlank()
            NZB_DOWNLOADER_NZBGET -> true
            else -> false
        }
}

private val Context.nzbHydraStore: DataStore<Preferences> by preferencesDataStore(name = "nzbhydra")

/**
 * Hydra's settings, in their own store rather than the main settings one so the API keys are
 * never part of a JSON settings export or a shared dashboard.
 */
object NzbHydraStore {
    // Every key is stored per home ("<home id>/url"): each home has its own NZBHydra. The bare
    // keys are the pre-1.4.0-code-51 single setup, moved to whichever home is active on first read.
    private const val URL = "url"
    private const val API_KEY = "api_key"
    private const val DL_TYPE = "downloader_type"
    private const val DL_URL = "downloader_url"
    private const val DL_API_KEY = "downloader_api_key"
    private const val DL_USER = "downloader_username"
    private const val DL_PASSWORD = "downloader_password"
    private const val CATEGORY = "default_category"
    private const val HYDRA_USER = "hydra_username"
    private const val HYDRA_PASSWORD = "hydra_password"
    private const val RECENT = "recent_searches"
    private val ALL = listOf(URL, API_KEY, DL_TYPE, DL_URL, DL_API_KEY, DL_USER, DL_PASSWORD, CATEGORY, HYDRA_USER, HYDRA_PASSWORD, RECENT)

    private fun key(home: String, name: String) = stringPreferencesKey("$home/$name")

    private fun store(context: Context) = context.applicationContext.nzbHydraStore

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun <T> perHome(context: Context, read: (Preferences, String) -> T): Flow<T> =
        activeHome(context).flatMapLatest { home ->
            kotlinx.coroutines.flow.flow {
                migrateLegacy(context, home)
                emitAll(store(context).data.map { read(it, home) })
            }
        }

    private suspend fun migrateLegacy(context: Context, home: String) {
        store(context).edit { p ->
            if (p[stringPreferencesKey(URL)] == null && p[stringPreferencesKey(RECENT)] == null) return@edit
            ALL.forEach { name ->
                val legacy = stringPreferencesKey(name)
                p[legacy]?.let { value -> if (p[key(home, name)] == null) p[key(home, name)] = value }
                p.remove(legacy)
            }
        }
    }

    fun configFlow(context: Context): Flow<NzbHydraConfig> = perHome(context) { p, home ->
        fun v(name: String) = p[key(home, name)].orEmpty()
        NzbHydraConfig(
            url = v(URL),
            apiKey = v(API_KEY),
            downloaderType = v(DL_TYPE),
            downloaderUrl = v(DL_URL),
            downloaderApiKey = v(DL_API_KEY),
            downloaderUsername = v(DL_USER),
            downloaderPassword = v(DL_PASSWORD),
            defaultCategory = v(CATEGORY),
            hydraUsername = v(HYDRA_USER),
            hydraPassword = v(HYDRA_PASSWORD)
        )
    }

    fun configuredFlow(context: Context): Flow<Boolean> = configFlow(context).map { it.isConfigured }

    suspend fun save(context: Context, config: NzbHydraConfig) {
        val home = activeHome(context).first()
        store(context).edit { p ->
            p[key(home, URL)] = normalizeServiceUrl(config.url)
            p[key(home, API_KEY)] = config.apiKey.trim()
            p[key(home, DL_TYPE)] = config.downloaderType
            p[key(home, DL_URL)] = normalizeServiceUrl(config.downloaderUrl)
            p[key(home, DL_API_KEY)] = config.downloaderApiKey.trim()
            p[key(home, DL_USER)] = config.downloaderUsername.trim()
            p[key(home, DL_PASSWORD)] = config.downloaderPassword
            p[key(home, CATEGORY)] = config.defaultCategory.trim()
            p[key(home, HYDRA_USER)] = config.hydraUsername.trim()
            p[key(home, HYDRA_PASSWORD)] = config.hydraPassword
        }
    }

    suspend fun clear(context: Context) {
        val home = activeHome(context).first()
        store(context).edit { p -> ALL.forEach { p.remove(key(home, it)) } }
    }

    fun recentSearchesFlow(context: Context): Flow<List<String>> = perHome(context) { p, home ->
        p[key(home, RECENT)]?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
    }

    suspend fun rememberSearch(context: Context, query: String) {
        val q = query.trim().takeIf { it.isNotEmpty() } ?: return
        val home = activeHome(context).first()
        store(context).edit { p ->
            val current = p[key(home, RECENT)]?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
            p[key(home, RECENT)] = (listOf(q) + current.filterNot { it.equals(q, ignoreCase = true) }).take(8).joinToString("\n")
        }
    }

    suspend fun clearRecentSearches(context: Context) {
        val home = activeHome(context).first()
        store(context).edit { it.remove(key(home, RECENT)) }
    }

    suspend fun current(context: Context): NzbHydraConfig = configFlow(context).first()
}

/** The active home's id, for settings kept per home outside the main store ("default" before any home exists). */
internal fun activeHome(context: Context): Flow<String> =
    PreferencesManager(context.applicationContext).activeHomeAssistantInstanceId
        .map { it?.takeIf { id -> id.isNotBlank() } ?: "default" }
        .distinctUntilChanged()

/** "nas:5076" → "http://nas:5076"; trailing slashes dropped. */
fun normalizeServiceUrl(raw: String): String {
    val trimmed = raw.trim().trimEnd('/')
    if (trimmed.isEmpty()) return ""
    return if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) trimmed else "http://$trimmed"
}

/** Newznab top-level categories, which every indexer and Hydra understand. */
enum class NzbCategory(val newznab: String?) {
    ALL(null), MOVIES("2000"), TV("5000"), AUDIO("3000"), BOOKS("7000"), CONSOLE("1000"), PC("4000"), OTHER("8000")
}

data class NzbSearchResult(
    val title: String,
    /** Hydra's NZB URL (with its API key). Handed to the downloader, never fetched here. */
    val link: String,
    val guid: String?,
    val sizeBytes: Long?,
    val publishedAt: ZonedDateTime?,
    val indexer: String?,
    val category: String?,
    val categoryId: String?,
    val grabs: Int?,
    val files: Int?,
    val comments: String?,
    val passworded: Boolean,
    /** Cover art the indexer attached (newznab `coverurl`), when there is any. */
    val imageUrl: String? = null,
)

data class NzbSearchPage(val results: List<NzbSearchResult>, val total: Int?, val offset: Int)

class NzbHydraException(message: String) : Exception(message)

/** Talks to Hydra and to the chosen downloader. Plain [HttpURLConnection], like the other
 *  connected apps: the Ktor client is wired to Home Assistant's auth. */
open class NzbHydraClient(private val config: NzbHydraConfig) {

    open suspend fun search(query: String, category: NzbCategory, offset: Int = 0, limit: Int = 100): NzbSearchPage =
        withContext(Dispatchers.IO) {
            val params = buildList {
                add("t" to "search")
                add("q" to query)
                category.newznab?.let { add("cat" to it) }
                add("offset" to offset.toString())
                add("limit" to limit.toString())
                add("extended" to "1")
                add("apikey" to config.apiKey)
            }
            val body = get("${config.url}/api?" + params.joinToString("&") { (k, v) -> "$k=${enc(v)}" })
            parseNewznab(body).copy(offset = offset)
        }

    /** Hydra's capabilities document: the cheapest call that proves URL and key are right. */
    open suspend fun testHydra(): String = withContext(Dispatchers.IO) {
        val body = get("${config.url}/api?t=caps&apikey=${enc(config.apiKey)}")
        parseNewznabError(body)?.let { throw NzbHydraException(it) }
        val doc = parseXml(body)
        val server = doc.documentElement.getElementsByTagName("server").item(0) as? Element
        server?.getAttribute("title")?.takeIf { it.isNotBlank() } ?: "NZBHydra"
    }

    /** Version string of the configured downloader. */
    open suspend fun testDownloader(): String = withContext(Dispatchers.IO) {
        when (config.downloaderType) {
            NZB_DOWNLOADER_HYDRA -> {
                val downloader = hydraDownloader() ?: throw NzbHydraException("NZBHydra has no downloader configured")
                "NZBHydra › " + downloader.name
            }
            NZB_DOWNLOADER_SABNZBD -> {
                val body = get("${config.downloaderUrl}/api?mode=version&output=json&apikey=${enc(config.downloaderApiKey)}")
                val json = Json.parseToJsonElement(body) as? JsonObject
                json?.get("error").str()?.let { throw NzbHydraException(it) }
                "SABnzbd " + (json?.get("version").str() ?: "")
            }
            NZB_DOWNLOADER_NZBGET -> "NZBGet " + (nzbGetRpc("version", buildJsonArray { }).str() ?: "")
            else -> throw NzbHydraException("No downloader configured")
        }
    }

    /** Categories the downloader offers, so a send can be filed correctly. */
    open suspend fun downloaderCategories(): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            when (config.downloaderType) {
                // Hydra maps categories itself, per its own downloader settings.
                NZB_DOWNLOADER_HYDRA -> emptyList()
                NZB_DOWNLOADER_SABNZBD -> {
                    val body = get("${config.downloaderUrl}/api?mode=get_cats&output=json&apikey=${enc(config.downloaderApiKey)}")
                    ((Json.parseToJsonElement(body) as? JsonObject)?.get("categories") as? JsonArray)
                        ?.mapNotNull { it.str() }?.filter { it != "*" }.orEmpty()
                }
                NZB_DOWNLOADER_NZBGET -> {
                    val cfg = nzbGetRpc("config", buildJsonArray { }) as? JsonArray
                    cfg?.mapNotNull { entry ->
                        val o = entry as? JsonObject ?: return@mapNotNull null
                        val name = o["Name"].str() ?: return@mapNotNull null
                        if (Regex("""Category\d+\.Name""", RegexOption.IGNORE_CASE).matches(name)) o["Value"].str() else null
                    }.orEmpty()
                }
                else -> emptyList()
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Queues [result] on the downloader by URL. Returns a short confirmation (the downloader's
     * job id where it gives one).
     */
    open suspend fun send(result: NzbSearchResult, category: String?): String = withContext(Dispatchers.IO) {
        if (!config.hasDownloader) throw NzbHydraException("No downloader configured")
        val cat = category?.takeIf { it.isNotBlank() } ?: config.defaultCategory.takeIf { it.isNotBlank() }
        when (config.downloaderType) {
            NZB_DOWNLOADER_HYDRA -> sendViaHydra(result, cat)
            NZB_DOWNLOADER_SABNZBD -> {
                val params = buildList {
                    add("mode" to "addurl")
                    add("name" to result.link)
                    add("nzbname" to result.title)
                    cat?.let { add("cat" to it) }
                    add("output" to "json")
                    add("apikey" to config.downloaderApiKey)
                }
                val body = get("${config.downloaderUrl}/api?" + params.joinToString("&") { (k, v) -> "$k=${enc(v)}" })
                val json = Json.parseToJsonElement(body) as? JsonObject
                if (json?.get("status").bool() != true) {
                    throw NzbHydraException(json?.get("error").str() ?: "SABnzbd did not accept the NZB")
                }
                (json?.get("nzo_ids") as? JsonArray)?.firstOrNull().str() ?: "ok"
            }
            else -> {
                // append(NZBFilename, Content, Category, Priority, AddToTop, AddPaused, DupeKey,
                //        DupeScore, DupeMode, PPParameters). A URL as Content makes NZBGet fetch it.
                val id = nzbGetRpc("append", buildJsonArray {
                    add(JsonPrimitive(result.title.let { if (it.endsWith(".nzb", true)) it else "$it.nzb" }))
                    add(JsonPrimitive(result.link))
                    add(JsonPrimitive(cat.orEmpty()))
                    add(JsonPrimitive(0))
                    add(JsonPrimitive(false))
                    add(JsonPrimitive(false))
                    add(JsonPrimitive(""))
                    add(JsonPrimitive(0))
                    add(JsonPrimitive("SCORE"))
                    add(JsonArray(emptyList()))
                }).num()?.toLong()
                if (id == null || id <= 0) throw NzbHydraException("NZBGet did not accept the NZB")
                id.toString()
            }
        }
    }

    // ── NZBHydra's own downloader ────────────────────────────────────────────
    // Hydra's web UI adds results through its internal API, the one place that knows which
    // downloader Hydra uses. Hydra then makes the downloader fetch the NZB from Hydra: the phone
    // only passes the result's id along and never touches the NZB itself.

    private class HydraDownloader(val name: String, val defaultCategory: String?)

    /** Session cookies (Hydra's CSRF token) collected from the first internal-API call. */
    private val hydraCookies = mutableMapOf<String, String>()

    private fun hydraOpen(path: String): HttpURLConnection = open(config.url + path).apply {
        // A single sign-on proxy (OIDC and the like) answers an unauthenticated call with a
        // redirect to its login page; following it would only hand back HTML.
        instanceFollowRedirects = false
        if (config.hydraUsername.isNotBlank()) {
            val token = Base64.getEncoder().encodeToString("${config.hydraUsername}:${config.hydraPassword}".toByteArray())
            setRequestProperty("Authorization", "Basic $token")
        }
        val cookies = nzbHydraSignInCookies(config.url) + hydraCookies
        if (cookies.isNotEmpty()) setRequestProperty("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
        cookies["XSRF-TOKEN"]?.let { setRequestProperty("X-XSRF-TOKEN", it) }
    }

    /** Turns a login page or refusal in front of Hydra's internal API into something to act on. */
    private fun checkHydraResponse(connection: HttpURLConnection, code: Int) {
        val html = connection.contentType?.contains("html", ignoreCase = true) == true
        if (code in 300..399 || (code in 200..299 && html)) throw NzbHydraException(
            "A login page answered instead of NZBHydra. Tap \"Sign in to NZBHydra\" in its settings, then try again."
        )
        if (code == 401 || code == 403) throw NzbHydraException(
            if (config.hydraUsername.isBlank()) "NZBHydra refused the request ($code). Sign in to NZBHydra, or add Hydra's username and password."
            else "NZBHydra refused the login ($code)."
        )
        if (code !in 200..299) throw NzbHydraException("NZBHydra: HTTP $code")
    }

    private fun collectCookies(connection: HttpURLConnection) {
        connection.headerFields?.entries?.filter { it.key.equals("Set-Cookie", ignoreCase = true) }?.flatMap { it.value }?.forEach { header ->
            val pair = header.substringBefore(';')
            val name = pair.substringBefore('=').trim()
            if (name.isNotEmpty()) hydraCookies[name] = pair.substringAfter('=', "").trim()
        }
    }

    private fun hydraDownloader(ssoRetried: Boolean = false): HydraDownloader? {
        val connection = hydraOpen("/internalapi/config/safe")
        val body = try {
            val code = connection.responseCode
            if (!ssoRetried && code in 300..399 && ssoSilentRefresh(config.url)) return hydraDownloader(ssoRetried = true)
            collectCookies(connection)
            checkHydraResponse(connection, code)
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
        val downloading = (Json.parseToJsonElement(body) as? JsonObject)?.get("downloading").obj() ?: return null
        val downloaders = (downloading["downloaders"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filter { it["enabled"].bool() != false }
        val primary = downloading["primaryDownloader"].str()
        val chosen = downloaders.firstOrNull { it["name"].str() == primary } ?: downloaders.firstOrNull() ?: return null
        return HydraDownloader(chosen["name"].str() ?: return null, chosen["defaultCategory"].str())
    }

    private fun sendViaHydra(result: NzbSearchResult, category: String?): String {
        val downloader = hydraDownloader() ?: throw NzbHydraException("NZBHydra has no downloader configured")
        val id = hydraResultId(result.link) ?: throw NzbHydraException("This result did not come from NZBHydra")
        val payload = buildJsonObject {
            put("downloaderName", downloader.name)
            put("searchResults", buildJsonArray {
                add(buildJsonObject {
                    id.toLongOrNull()?.let { put("searchResultId", it) } ?: put("searchResultId", id)
                    result.categoryId?.let { put("originalCategory", it) }
                })
            })
            (category ?: downloader.defaultCategory)?.let { put("category", it) }
        }
        val connection = hydraOpen("/internalapi/downloader/addNzbs").apply {
            requestMethod = "PUT"
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
        }
        connection.outputStream.use { it.write(payload.toString().toByteArray()) }
        val body = try {
            val code = connection.responseCode
            collectCookies(connection)
            checkHydraResponse(connection, code)
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
        val json = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        if (json != null && json["successful"].bool() == false) {
            throw NzbHydraException(json["message"].str() ?: "NZBHydra could not add the NZB")
        }
        return downloader.name
    }

    private fun nzbGetRpc(method: String, params: JsonArray): kotlinx.serialization.json.JsonElement? {
        val connection = open("${config.downloaderUrl}/jsonrpc").apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            if (config.downloaderUsername.isNotBlank() || config.downloaderPassword.isNotBlank()) {
                val token = Base64.getEncoder().encodeToString("${config.downloaderUsername}:${config.downloaderPassword}".toByteArray())
                setRequestProperty("Authorization", "Basic $token")
            }
        }
        val payload = buildJsonObject {
            put("version", "1.1")
            put("method", method)
            put("params", params)
            put("id", 1)
        }
        connection.outputStream.use { it.write(payload.toString().toByteArray()) }
        val body = readBody(connection)
        val json = Json.parseToJsonElement(body) as? JsonObject ?: throw NzbHydraException("Unexpected NZBGet response")
        json["error"].obj()?.let { throw NzbHydraException(it["message"].str() ?: "NZBGet error") }
        return json["result"]
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 60_000
            setRequestProperty("Accept", "application/json, application/xml, text/xml")
            setRequestProperty("User-Agent", "HKI7")
        }

    private fun get(url: String): String = readBody(open(url))

    private fun readBody(connection: HttpURLConnection): String {
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code == 401 || code == 403) throw NzbHydraException("Not authorised ($code). Check the API key or credentials.")
            if (code !in 200..299) throw NzbHydraException("HTTP $code" + (text.take(120).takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""))
            return text
        } finally {
            connection.disconnect()
        }
    }

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")

    companion object {
        fun forConfig(config: NzbHydraConfig, demo: Boolean): NzbHydraClient =
            if (demo) DemoNzbHydraClient(config) else NzbHydraClient(config)
    }
}

private fun parseXml(text: String): org.w3c.dom.Document {
    val factory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        // Hydra is a trusted, user-configured server, but never let a response pull in external
        // entities regardless.
        val _ = runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        val _ = runCatching { isExpandEntityReferences = false }
    }
    return factory.newDocumentBuilder().parse(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
}

/** `<error code="100" description="Incorrect user credentials"/>` → its description. */
internal fun parseNewznabError(text: String): String? {
    if (!text.contains("<error", ignoreCase = true)) return null
    return runCatching {
        val root = parseXml(text).documentElement
        if (root.tagName.equals("error", true)) root.getAttribute("description").ifBlank { "Error ${root.getAttribute("code")}" } else null
    }.getOrNull()
}

/** Parses a Newznab RSS search response (what Hydra's `/api?t=search` returns). */
private val LENIENT_RFC_1123: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm[:ss] Z", Locale.ENGLISH)

/** RFC 1123 dates, also when the indexer got the weekday wrong (strict parsing rejects those). */
internal fun parseNewznabDate(date: String): ZonedDateTime? =
    runCatching { ZonedDateTime.parse(date, DateTimeFormatter.RFC_1123_DATE_TIME) }.getOrNull()
        ?: runCatching { ZonedDateTime.parse(date.substringAfter(", ").trim(), LENIENT_RFC_1123) }.getOrNull()

fun parseNewznab(text: String): NzbSearchPage {
    parseNewznabError(text)?.let { throw NzbHydraException(it) }
    val doc = parseXml(text)
    val root = doc.documentElement
    val response = root.getElementsByTagNameNS("*", "response").item(0) as? Element
    val total = response?.getAttribute("total")?.toIntOrNull()
    val items = root.getElementsByTagName("item")
    val results = (0 until items.length).mapNotNull { index ->
        val item = items.item(index) as? Element ?: return@mapNotNull null
        fun child(name: String) = item.getElementsByTagName(name).item(0)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
        val attrs = mutableMapOf<String, String>()
        val attrNodes = item.getElementsByTagNameNS("*", "attr")
        for (i in 0 until attrNodes.length) {
            val a = attrNodes.item(i) as? Element ?: continue
            val name = a.getAttribute("name").lowercase(Locale.ROOT)
            if (name.isNotBlank() && name !in attrs) attrs[name] = a.getAttribute("value")
        }
        val enclosure = item.getElementsByTagName("enclosure").item(0) as? Element
        val link = enclosure?.getAttribute("url")?.takeIf { it.isNotBlank() } ?: child("link") ?: return@mapNotNull null
        NzbSearchResult(
            title = child("title") ?: return@mapNotNull null,
            link = link,
            guid = child("guid"),
            sizeBytes = attrs["size"]?.toLongOrNull() ?: enclosure?.getAttribute("length")?.toLongOrNull()?.takeIf { it > 0 } ?: child("size")?.toLongOrNull(),
            publishedAt = (attrs["usenetdate"] ?: child("pubDate"))?.let(::parseNewznabDate),
            indexer = attrs["hydraindexername"] ?: child("jackettindexer"),
            category = child("category"),
            categoryId = attrs["category"],
            grabs = attrs["grabs"]?.toIntOrNull(),
            files = attrs["files"]?.toIntOrNull(),
            comments = child("comments"),
            passworded = attrs["password"]?.let { it == "1" || it == "2" } == true,
            imageUrl = listOf("coverurl", "cover", "poster", "backdropcoverurl").firstNotNullOfOrNull { key ->
                attrs[key]?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            }
        )
    }
    return NzbSearchPage(results, total, 0)
}

/** Canned Hydra for demo mode, so the search and send flow can be tried without a server. */
private class DemoNzbHydraClient(config: NzbHydraConfig) : NzbHydraClient(config) {
    override suspend fun search(query: String, category: NzbCategory, offset: Int, limit: Int): NzbSearchPage {
        delay(450.milliseconds)
        val base = query.trim().ifBlank { "Demo" }.split(' ').joinToString(".") { it.replaceFirstChar(Char::uppercaseChar) }
        val now = ZonedDateTime.now()
        // Made-up indexers and groups: the demo must not look like it vouches for real ones.
        val indexers = listOf("Indexer One", "Northwind", "Bluefield", "Harbor")
        val variants = listOf(
            "2160p.WEB-DL.DDP5.1.HDR.H.265-DEMO" to 18_400_000_000L,
            "1080p.BluRay.x264-SAMPLE" to 9_800_000_000L,
            "1080p.WEB.H264-DEMO" to 4_200_000_000L,
            "720p.HDTV.x264-SAMPLE" to 1_300_000_000L,
            "2160p.REMUX.HEVC.DTS-HD.MA-DEMO" to 54_000_000_000L,
            "1080p.WEB-DL.DDP5.1.H.264-EXAMPLE" to 6_100_000_000L,
            "480p.DVDRip.XviD-SAMPLE" to 700_000_000L,
            "1080p.WEB-DL.DDP5.1.x264-EXAMPLE" to 5_400_000_000L
        )
        val results = variants.mapIndexed { i, (tag, size) ->
            NzbSearchResult(
                title = "$base.$tag",
                link = "http://demo.nzbhydra/getnzb/api/${1000 + i}?apikey=demo",
                guid = "demo-${1000 + i}",
                sizeBytes = size,
                publishedAt = now.minusHours((i * 17L + 3)),
                indexer = indexers[i % indexers.size],
                category = when (category) {
                    NzbCategory.TV -> "TV > HD"
                    NzbCategory.AUDIO -> "Audio > Lossless"
                    else -> if (tag.startsWith("2160")) "Movies > UHD" else "Movies > HD"
                },
                categoryId = category.newznab ?: "2040",
                grabs = (40 - i * 4).coerceAtLeast(0) * 7,
                files = 40 + i * 3,
                comments = null,
                passworded = i == 6
            )
        }
        return NzbSearchPage(results, results.size, offset)
    }

    override suspend fun testHydra(): String { delay(300.milliseconds); return "NZBHydra 2 (demo)" }
    override suspend fun testDownloader(): String { delay(300.milliseconds); return "SABnzbd 4.4.1 (demo)" }
    override suspend fun downloaderCategories(): List<String> = listOf("movies", "tv", "audio", "software")
    override suspend fun send(result: NzbSearchResult, category: String?): String { delay(600.milliseconds); return "SABnzbd_nzo_demo" }
}

/**
 * Cookies the in-app sign-in left for Hydra's address: the session of a single sign-on proxy
 * (OIDC and the like) in front of Hydra's web UI, which its internal API needs. Empty outside
 * Android (unit tests) or before anyone signed in.
 */
internal fun nzbHydraSignInCookies(url: String): Map<String, String> = runCatching {
    android.webkit.CookieManager.getInstance().getCookie(url)
}.getOrNull().orEmpty().split(';').mapNotNull { part ->
    val name = part.substringBefore('=').trim()
    if (name.isEmpty()) null else name to part.substringAfter('=', "").trim()
}.toMap()

/** Forgets the in-app sign-in for Hydra's address. */
internal fun clearNzbHydraSignIn(url: String) {
    val _ = runCatching {
        val manager = android.webkit.CookieManager.getInstance()
        nzbHydraSignInCookies(url).keys.forEach { manager.setCookie(url, "$it=; Max-Age=0; Path=/") }
        manager.flush()
    }
}

/** Hydra's id for a result, from its NZB link: `…/getnzb/api/<id>?apikey=…`. */
internal fun hydraResultId(link: String): String? =
    Regex("""/getnzb(?:/api)?/([^/?#]+)""").find(link)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
