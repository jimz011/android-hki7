package com.jimz011apps.hki7.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.util.concurrent.ConcurrentHashMap

/**
 * Immich as a connected app: the photo library straight from the Immich server with an API key.
 *
 * Home Assistant's Immich integration only exposes counts and a media source, so the widgets
 * (memories, albums, people, favourites, a photo frame) talk to Immich directly. Pictures load
 * through Coil like every other image; [ImmichImageInterceptor] adds the API key to requests for
 * the configured server only, so the key never ends up in a URL or goes to another host.
 */
data class ImmichConfig(
    val url: String = "",
    val apiKey: String = "",
) {
    val isConfigured: Boolean get() = url.isNotBlank() && apiKey.isNotBlank()
}

private val Context.immichStore: DataStore<Preferences> by preferencesDataStore(name = "immich")

/** Immich settings, per home and outside the main store, so the key is never exported or shared. */
object ImmichStore {
    private const val URL_KEY = "url"
    private const val API_KEY = "api_key"
    private val ALL = listOf(URL_KEY, API_KEY)

    private fun key(home: String, name: String) = stringPreferencesKey("$home/$name")
    private fun store(context: Context) = context.applicationContext.immichStore

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun configFlow(context: Context): Flow<ImmichConfig> = activeHome(context).flatMapLatest { home ->
        kotlinx.coroutines.flow.flow {
            emitAll(store(context).data.map { p ->
                ImmichConfig(url = p[key(home, URL_KEY)].orEmpty(), apiKey = p[key(home, API_KEY)].orEmpty())
                    .also(ImmichAuth::remember)
            })
        }
    }

    fun configuredFlow(context: Context): Flow<Boolean> = configFlow(context).map { it.isConfigured }

    suspend fun save(context: Context, config: ImmichConfig) {
        val home = activeHome(context).first()
        store(context).edit { p ->
            p[key(home, URL_KEY)] = normalizeServiceUrl(config.url)
            p[key(home, API_KEY)] = config.apiKey.trim()
        }
    }

    suspend fun clear(context: Context) {
        val home = activeHome(context).first()
        store(context).edit { p ->
            p[key(home, URL_KEY)]?.let(ImmichAuth::forget)
            ALL.forEach { p.remove(key(home, it)) }
        }
    }

    suspend fun current(context: Context): ImmichConfig = configFlow(context).first()
}

/**
 * The API keys the image loader may attach, by server origin and path. Filled from every config
 * the app reads (each home's), so a widget's pictures authenticate without the URL carrying the key.
 */
object ImmichAuth {
    private val keys = ConcurrentHashMap<String, String>()

    fun remember(config: ImmichConfig) {
        if (config.isConfigured) keys[normalizeServiceUrl(config.url)] = config.apiKey
    }

    fun forget(url: String) {
        keys.remove(normalizeServiceUrl(url))
    }

    /** The key for [url] when it is an Immich API call on a configured server. */
    internal fun keyFor(url: HttpUrl): Pair<String, String>? = keys.entries.firstNotNullOfOrNull { (base, key) ->
        val server = base.toHttpUrlOrNull() ?: return@firstNotNullOfOrNull null
        val root = server.encodedPath.trimEnd('/') + "/api/"
        if (url.scheme == server.scheme && url.host == server.host && url.port == server.port && url.encodedPath.startsWith(root)) base to key else null
    }
}

/** Adds `x-api-key` (and any single sign-on session) to Coil requests for a configured Immich. */
internal class ImmichImageInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val (base, key) = ImmichAuth.keyFor(request.url) ?: return chain.proceed(request)
        fun signed(): okhttp3.Request {
            val builder = request.newBuilder().header("x-api-key", key)
            val cookies = nzbHydraSignInCookies(base)
            if (cookies.isNotEmpty()) builder.header("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            return builder.build()
        }
        val first = chain.proceed(signed())
        if (!first.isSignOnAnswer() || !ssoSilentRefresh(request.url.toString())) return first
        first.close()
        return chain.proceed(signed())
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Models
// ─────────────────────────────────────────────────────────────────────────────

data class ImmichAsset(
    val id: String,
    val isVideo: Boolean,
    val fileName: String?,
    /** When it was taken, in the place it was taken. */
    val takenAt: LocalDateTime?,
    val isFavorite: Boolean,
    val city: String?,
    val country: String?,
    val camera: String?,
    val description: String?,
    /** "0:00:12.345" for videos. */
    val duration: String?,
) {
    val place: String? get() = listOfNotNull(city, country).distinct().joinToString(", ").ifBlank { null }
}

data class ImmichAlbum(val id: String, val name: String, val coverAssetId: String?, val assetCount: Int, val shared: Boolean)

data class ImmichPerson(val id: String, val name: String)

/** One "on this day" memory: the year it is from and its pictures. */
data class ImmichMemory(val id: String, val year: Int?, val assets: List<ImmichAsset>)

data class ImmichStats(
    val photos: Int,
    val videos: Int,
    val diskUsed: String?,
    val diskSize: String?,
    val diskPercent: Double?,
)

/** Where a widget's pictures come from. */
enum class ImmichSource(val key: String) {
    MEMORIES("memories"), RECENT("recent"), RANDOM("random"), FAVORITES("favorites"), ALBUM("album"), PERSON("person");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: MEMORIES
    }
}

class ImmichException(message: String) : Exception(message)

// ─────────────────────────────────────────────────────────────────────────────
// Client
// ─────────────────────────────────────────────────────────────────────────────

open class ImmichClient(private val config: ImmichConfig) {
    private val base = normalizeServiceUrl(config.url)

    fun thumbnailUrl(assetId: String) = "$base/api/assets/$assetId/thumbnail?size=thumbnail"
    fun previewUrl(assetId: String) = "$base/api/assets/$assetId/thumbnail?size=preview"
    fun videoUrl(assetId: String) = "$base/api/assets/$assetId/video/playback"
    fun personUrl(personId: String) = "$base/api/people/$personId/thumbnail"
    fun webUrl(assetId: String) = "$base/photos/$assetId"

    /** Headers for players that load outside Coil (the video view). */
    fun headers(): Map<String, String> = buildMap {
        put("x-api-key", config.apiKey)
        val cookies = nzbHydraSignInCookies(base)
        if (cookies.isNotEmpty()) put("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
    }

    /** "Jimmy (Immich v1.135.3)". */
    suspend fun test(): String = withContext(Dispatchers.IO) {
        val me = request("GET", "/api/users/me").obj() ?: throw ImmichException("Unexpected answer from Immich")
        val version = runCatching {
            val v = request("GET", "/api/server/version").obj()
            listOf(v?.get("major").num(), v?.get("minor").num(), v?.get("patch").num()).joinToString(".") { (it ?: 0.0).toInt().toString() }
        }.getOrNull()
        listOfNotNull(me["name"].str() ?: me["email"].str(), version?.let { "Immich v$it" }).joinToString(" · ")
    }

    suspend fun stats(): ImmichStats = withContext(Dispatchers.IO) {
        val counts = request("GET", "/api/assets/statistics").obj()
        val disk = runCatching { request("GET", "/api/server/storage").obj() }.getOrNull()
        ImmichStats(
            photos = counts?.get("images").num()?.toInt() ?: 0,
            videos = counts?.get("videos").num()?.toInt() ?: 0,
            diskUsed = disk?.get("diskUse").str(),
            diskSize = disk?.get("diskSize").str(),
            diskPercent = disk?.get("diskUsagePercentage").num()
        )
    }

    /** Today's "on this day" memories, newest year first. */
    suspend fun memories(today: LocalDate = LocalDate.now()): List<ImmichMemory> = withContext(Dispatchers.IO) {
        val modern = runCatching {
            // A plain date ("2026-12-08"); Immich 3 rejects a date-time here.
            request("GET", "/api/memories?for=$today").arr().orEmpty().mapNotNull { it.obj() }.mapNotNull { m ->
                val assets = m["assets"].arr().orEmpty().mapNotNull { parseImmichAsset(it) }
                if (assets.isEmpty()) null
                else ImmichMemory(m["id"].str() ?: return@mapNotNull null, m["data"].obj()?.get("year").num()?.toInt(), assets)
            }
        }
        modern.getOrNull()?.let { list -> return@withContext list.sortedByDescending { it.year ?: 0 } }
        // Before Immich 1.119: the memory lane endpoint.
        request("GET", "/api/assets/memory-lane?day=${today.dayOfMonth}&month=${today.monthValue}").arr().orEmpty()
            .mapNotNull { it.obj() }
            .mapNotNull { m ->
                val assets = m["assets"].arr().orEmpty().mapNotNull { parseImmichAsset(it) }
                val yearsAgo = m["yearsAgo"].num()?.toInt()
                if (assets.isEmpty()) null else ImmichMemory("lane-$yearsAgo", yearsAgo?.let { today.year - it }, assets)
            }
            .sortedByDescending { it.year ?: 0 }
    }

    suspend fun albums(): List<ImmichAlbum> = withContext(Dispatchers.IO) {
        request("GET", "/api/albums").arr().orEmpty().mapNotNull { it.obj() }.mapNotNull { a ->
            ImmichAlbum(
                id = a["id"].str() ?: return@mapNotNull null,
                name = a["albumName"].str() ?: "",
                coverAssetId = a["albumThumbnailAssetId"].str(),
                assetCount = a["assetCount"].num()?.toInt() ?: 0,
                shared = a["shared"].bool() == true
            )
        }.sortedBy { it.name.lowercase() }
    }

    suspend fun people(): List<ImmichPerson> = withContext(Dispatchers.IO) {
        request("GET", "/api/people?withHidden=false&size=500").obj()?.get("people").arr().orEmpty().mapNotNull { it.obj() }
            .filter { it["isHidden"].bool() != true }
            .mapNotNull { p -> ImmichPerson(p["id"].str() ?: return@mapNotNull null, p["name"].str() ?: return@mapNotNull null) }
    }

    /** Up to [count] pictures from [source]; [target] is the album or person id. */
    suspend fun assets(source: ImmichSource, target: String?, count: Int = 60): List<ImmichAsset> = withContext(Dispatchers.IO) {
        when (source) {
            ImmichSource.MEMORIES -> memories().flatMap { it.assets }.take(count)
            ImmichSource.RANDOM -> runCatching {
                request("POST", "/api/search/random", buildJsonObject { put("size", count); put("withExif", true) })
                    .arr().orEmpty().mapNotNull { parseImmichAsset(it) }
            }.getOrElse {
                request("GET", "/api/assets/random?count=$count").arr().orEmpty().mapNotNull { parseImmichAsset(it) }
            }
            ImmichSource.RECENT -> search(count) {}
            ImmichSource.FAVORITES -> search(count) { put("isFavorite", true) }
            ImmichSource.PERSON -> if (target == null) emptyList() else search(count) { put("personIds", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(target)) }) }
            ImmichSource.ALBUM -> if (target == null) emptyList() else runCatching {
                search(count) { put("albumIds", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(target)) }) }
                    .takeIf { it.isNotEmpty() } ?: throw ImmichException("empty")
            }.getOrElse {
                // Older servers cannot search by album; the album itself lists its pictures.
                request("GET", "/api/albums/$target").obj()?.get("assets").arr().orEmpty()
                    .mapNotNull { parseImmichAsset(it) }.sortedByDescending { it.takenAt }.take(count)
            }
        }
    }

    suspend fun setFavorite(assetId: String, favorite: Boolean) = withContext(Dispatchers.IO) {
        request("PUT", "/api/assets", buildJsonObject {
            put("ids", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(assetId)) })
            put("isFavorite", favorite)
        })
        Unit
    }

    private fun search(count: Int, filters: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): List<ImmichAsset> =
        request("POST", "/api/search/metadata", buildJsonObject {
            put("size", count)
            put("order", "desc")
            put("withExif", true)
            filters()
        }).obj()?.get("assets").obj()?.get("items").arr().orEmpty().mapNotNull { parseImmichAsset(it) }

    private fun request(method: String, path: String, body: JsonObject? = null, ssoRetried: Boolean = false): JsonElement? {
        val connection = (URL(base + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 30_000
            // A single sign-on proxy answers with a redirect to its login page; never follow it.
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "HKI7")
            headers().forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = connection.responseCode
            val html = connection.contentType?.contains("html", ignoreCase = true) == true
            if (code in 300..399 || (code in 200..299 && html)) {
                if (!ssoRetried && ssoSilentRefresh(base + path)) return request(method, path, body, ssoRetried = true)
                throw ImmichException("A login page answered instead of Immich. Sign in to Immich in its settings, then try again.")
            }
            val text = (if (code in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code == 401 || code == 403) throw ImmichException("Immich refused the API key ($code). Check the key and its permissions.")
            if (code == 404) throw ImmichException("Not found (404). Is this the Immich address?")
            if (code !in 200..299) {
                val message = runCatching { (Json.parseToJsonElement(text) as? JsonObject)?.get("message").str() }.getOrNull()
                throw ImmichException("Immich: HTTP $code" + (message?.let { ": $it" } ?: ""))
            }
            return if (text.isBlank()) null else Json.parseToJsonElement(text)
        } finally {
            connection.disconnect()
        }
    }

}

internal fun parseImmichAsset(element: JsonElement?): ImmichAsset? {
    val a = element.obj() ?: return null
    val exif = a["exifInfo"].obj()
    val taken = a["localDateTime"].str() ?: exif?.get("dateTimeOriginal").str() ?: a["fileCreatedAt"].str()
    return ImmichAsset(
        id = a["id"].str() ?: return null,
        isVideo = a["type"].str().equals("VIDEO", ignoreCase = true),
        fileName = a["originalFileName"].str(),
        // localDateTime is the wall-clock time where the picture was taken, sent as if it were UTC.
        takenAt = taken?.let { runCatching { OffsetDateTime.parse(it).toLocalDateTime() }.getOrNull() },
        isFavorite = a["isFavorite"].bool() == true,
        city = exif?.get("city").str(),
        country = exif?.get("country").str(),
        camera = listOfNotNull(exif?.get("make").str(), exif?.get("model").str()).distinct().joinToString(" ").ifBlank { null },
        description = exif?.get("description").str(),
        duration = a["duration"].str()?.takeIf { a["type"].str().equals("VIDEO", ignoreCase = true) && it != "0:00:00.00000" }
    )
}

/** "1:05" from Immich 3's milliseconds (65120) or the older "0:01:05.120". */
fun immichDurationLabel(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val totalSeconds = raw.toLongOrNull()?.let { it / 1000 } ?: run {
        val parts = raw.substringBefore('.').split(':').mapNotNull { it.toLongOrNull() }
        if (parts.size != 3) return null
        parts[0] * 3600 + parts[1] * 60 + parts[2]
    }
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val sec = totalSeconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
