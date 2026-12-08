package com.jimz011apps.hki7.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Self-hosted apps HKI 7 talks to directly (no Home Assistant integration covers what they offer):
 * MeTube, Tautulli, Duplicacy, your_spotify, Stash and OpenBooks. Each has an address and, where the app uses one,
 * a key; both are kept per home in their own store, like NZBHydra and Immich.
 */
enum class ConnectedService(val id: String, val keyRequired: Boolean) {
    METUBE("metube", keyRequired = false),
    TAUTULLI("tautulli", keyRequired = true),
    DUPLICACY("duplicacy", keyRequired = false),
    YOUR_SPOTIFY("your_spotify", keyRequired = true),
    /** The API key is only needed once Stash has credentials set. */
    STASH("stash", keyRequired = false),
    OPENBOOKS("openbooks", keyRequired = false);

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id }
    }
}

data class ServiceConfig(val url: String = "", val apiKey: String = "") {
    fun isConfigured(service: ConnectedService) = url.isNotBlank() && (!service.keyRequired || apiKey.isNotBlank())
}

private val Context.connectedServicesStore: DataStore<Preferences> by preferencesDataStore(name = "connected_services")

object ConnectedServiceStore {
    private fun key(home: String, service: ConnectedService, name: String) = stringPreferencesKey("$home/${service.id}/$name")
    private fun store(context: Context) = context.applicationContext.connectedServicesStore

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun configFlow(context: Context, service: ConnectedService): Flow<ServiceConfig> = activeHome(context).flatMapLatest { home ->
        kotlinx.coroutines.flow.flow {
            emitAll(store(context).data.map { p ->
                ServiceConfig(p[key(home, service, "url")].orEmpty(), p[key(home, service, "key")].orEmpty())
                    .also { ServiceAuth.remember(service, it) }
            })
        }
    }

    fun configuredFlow(context: Context, service: ConnectedService): Flow<Boolean> =
        configFlow(context, service).map { it.isConfigured(service) }

    suspend fun save(context: Context, service: ConnectedService, config: ServiceConfig) {
        val home = activeHome(context).first()
        store(context).edit { p ->
            p[key(home, service, "url")] = normalizeServiceUrl(config.url)
            p[key(home, service, "key")] = config.apiKey.trim()
        }
    }

    suspend fun clear(context: Context, service: ConnectedService) {
        val home = activeHome(context).first()
        store(context).edit { p ->
            p[key(home, service, "url")]?.let { ServiceAuth.forget(it) }
            p.remove(key(home, service, "url"))
            p.remove(key(home, service, "key"))
        }
    }

    suspend fun current(context: Context, service: ConnectedService): ServiceConfig = configFlow(context, service).first()

    /** A small per-home setting of a service that is not part of its connection (e.g. Stash blur). */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun optionFlow(context: Context, service: ConnectedService, name: String): Flow<String?> = activeHome(context).flatMapLatest { home ->
        store(context).data.map { it[key(home, service, "opt_$name")] }
    }

    suspend fun setOption(context: Context, service: ConnectedService, name: String, value: String?) {
        val home = activeHome(context).first()
        store(context).edit { p -> if (value == null) p.remove(key(home, service, "opt_$name")) else p[key(home, service, "opt_$name")] = value }
    }
}

/**
 * Credentials the image loader may attach, by server address: Tautulli's poster proxy takes its
 * key as a header, so a cached image URL never contains it. Any single sign-on session for the
 * address rides along too.
 */
object ServiceAuth {
    private val servers = ConcurrentHashMap<String, Pair<ConnectedService, String>>()

    fun remember(service: ConnectedService, config: ServiceConfig) {
        if (config.url.isNotBlank()) servers[normalizeServiceUrl(config.url)] = service to config.apiKey
    }

    fun forget(url: String) {
        servers.remove(normalizeServiceUrl(url))
    }

    internal fun lookup(url: HttpUrl): Triple<String, ConnectedService, String>? = servers.entries.firstNotNullOfOrNull { (base, value) ->
        val server = base.toHttpUrlOrNull() ?: return@firstNotNullOfOrNull null
        val root = server.encodedPath.trimEnd('/') + "/"
        if (url.scheme == server.scheme && url.host == server.host && url.port == server.port && url.encodedPath.startsWith(root)) {
            Triple(base, value.first, value.second)
        } else null
    }
}

/** Headers a request to [service] needs: its key, and any single sign-on session for [base]. */
internal fun serviceHeaders(service: ConnectedService, base: String, key: String): Map<String, String> = buildMap {
    if (key.isNotBlank()) when (service) {
        ConnectedService.TAUTULLI -> put("X-Api-Key", key)
        ConnectedService.STASH -> put("ApiKey", key)
        else -> Unit
    }
    val cookies = nzbHydraSignInCookies(base)
    if (cookies.isNotEmpty()) put("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
}

internal class ServiceAuthInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val (base, service, key) = ServiceAuth.lookup(request.url) ?: return chain.proceed(request)
        val headers = serviceHeaders(service, base, key)
        if (headers.isEmpty()) return chain.proceed(request)
        val builder = request.newBuilder()
        headers.forEach { (k, v) -> builder.header(k, v) }
        return chain.proceed(builder.build())
    }
}

class ServiceException(message: String) : Exception(message)

/**
 * One JSON (or text) call to a connected service. A redirect or an HTML page where JSON was
 * expected means a single sign-on proxy answered instead of the app: that becomes a message
 * telling the user to sign in, rather than a parse error.
 */
internal fun serviceRequest(
    serviceName: String,
    url: String,
    method: String = "GET",
    headers: Map<String, String> = emptyMap(),
    body: String? = null,
    contentType: String = "application/json",
    expectHtml: Boolean = false,
    ssoRetried: Boolean = false,
): String {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = method
        connectTimeout = 10_000
        readTimeout = 30_000
        instanceFollowRedirects = false
        setRequestProperty("Accept", if (expectHtml) "text/html" else "application/json")
        setRequestProperty("User-Agent", "HKI7")
        headers.forEach { (k, v) -> setRequestProperty(k, v) }
        if (body != null) {
            doOutput = true
            setRequestProperty("Content-Type", contentType)
        }
    }
    try {
        if (body != null) connection.outputStream.use { it.write(body.toByteArray()) }
        val code = connection.responseCode
        val html = connection.contentType?.contains("html", ignoreCase = true) == true
        keepSsoCookies(url, connection)
        if (code in 300..399 || (code in 200..299 && html && !expectHtml)) {
            // The proxy's own session ran out. With the identity provider's session still alive
            // a browser gets a new one without asking; do the same once before giving up.
            if (!ssoRetried && ssoSilentRefresh(url)) {
                connection.disconnect()
                return serviceRequest(serviceName, url, method, headers.filterKeys { !it.equals("Cookie", true) } + ssoCookieHeader(url), body, contentType, expectHtml, ssoRetried = true)
            }
            throw ServiceException(
            "A login page answered instead of $serviceName. Sign in to $serviceName in its settings, then try again."
            )
        }
        val text = (if (code in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code == 401 || code == 403) throw ServiceException("$serviceName refused the request ($code). Check the key.")
        if (code == 404) throw ServiceException("Not found (404). Is this the $serviceName address?")
        if (code !in 200..299) {
            val message = runCatching { (Json.parseToJsonElement(text) as? JsonObject)?.let { it["message"].str() ?: it["error"].str() } }.getOrNull()
            throw ServiceException("$serviceName: HTTP $code" + (message?.let { ": $it" } ?: text.take(120).takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""))
        }
        return text
    } finally {
        connection.disconnect()
    }
}

internal fun parseJsonOrNull(text: String): JsonElement? = if (text.isBlank()) null else runCatching { Json.parseToJsonElement(text) }.getOrNull()

/** "1.5 GB" from a byte count. */
fun formatServiceBytes(bytes: Double?): String? {
    if (bytes == null || bytes < 0) return null
    val units = listOf("B", "KB", "MB", "GB", "TB", "PB")
    var value = bytes
    var i = 0
    while (value >= 1000 && i < units.lastIndex) { value /= 1000; i++ }
    return if (i == 0) "${value.toInt()} B" else "%.1f %s".format(value, units[i])
}

private fun ssoCookieHeader(url: String): Map<String, String> =
    nzbHydraSignInCookies(url).takeIf { it.isNotEmpty() }?.let { c -> mapOf("Cookie" to c.entries.joinToString("; ") { "${it.key}=${it.value}" }) }.orEmpty()

/**
 * Stores cookies a response sets for a service behind single sign-on, so a proxy that renews its
 * session on use (Authentik, Authelia, oauth2-proxy) keeps the renewed one instead of the original.
 */
private fun keepSsoCookies(url: String, connection: HttpURLConnection) {
    val set = connection.headerFields.entries.filter { it.key?.equals("Set-Cookie", true) == true }.flatMap { it.value }
    if (set.isEmpty()) return
    runCatching {
        val manager = android.webkit.CookieManager.getInstance()
        if (manager.getCookie(url).isNullOrBlank()) return
        set.forEach { manager.setCookie(url, it) }
        manager.flush()
    }
}

/**
 * Follows the sign-on redirects for [target] like a browser would — carrying and storing cookies
 * for every host on the way — without showing anything. It succeeds when the chain lands back on
 * the service, which happens when the identity provider still knows the user. When it ends on a
 * login page instead, the user has to sign in again in the service's settings.
 */
internal fun ssoSilentRefresh(target: String): Boolean = runCatching {
    val manager = android.webkit.CookieManager.getInstance()
    if (manager.getCookie(target).isNullOrBlank()) return@runCatching false // never signed in through the app
    val targetHost = URL(target).host
    var current = URL(target)
    repeat(12) {
        val connection = (current.openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) HKI7")
            setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*")
            manager.getCookie(current.toString())?.let { setRequestProperty("Cookie", it) }
        }
        try {
            val code = connection.responseCode
            connection.headerFields.entries.filter { it.key?.equals("Set-Cookie", true) == true }
                .flatMap { it.value }.forEach { manager.setCookie(current.toString(), it) }
            if (code in 300..399) {
                val location = connection.getHeaderField("Location") ?: return@runCatching false
                current = URL(current, location)
            } else {
                manager.flush()
                val path = current.path.orEmpty()
                return@runCatching current.host == targetHost &&
                    !path.contains("outpost.goauthentik.io") && !path.contains("/if/flow/") && !path.contains("/oauth2/")
            }
        } finally {
            connection.disconnect()
        }
    }
    false
}.getOrDefault(false)
