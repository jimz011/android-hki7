package com.jimz011apps.hki7.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/*
 * A direct line to SABnzbd, next to Home Assistant's integration.
 *
 * HA's SABnzbd integration polls every 30 s and exposes only totals (speed, size left, item
 * count, status): there is no per-download queue anywhere in HA. With an address and API key the
 * Downloads widget reads SABnzbd's own `mode=queue` instead, every few seconds while it is on
 * screen. The key stays on this phone and only goes to that SABnzbd.
 */

data class SabnzbdDirectConfig(val url: String = "", val apiKey: String = "") {
    val isConfigured get() = url.isNotBlank() && apiKey.isNotBlank()
}

/** SABnzbd's queue: its totals and every download in it. */
data class SabnzbdQueue(
    val status: String?,
    val paused: Boolean,
    val speedBps: Double?,
    val sizeBytes: Double?,
    val leftBytes: Double?,
    val count: Int?,
    val items: List<DownloadItem>,
)

private val Context.sabnzbdDirectStore: DataStore<Preferences> by preferencesDataStore(name = "sabnzbd_direct")

object SabnzbdDirectStore {
    // Per home like NZBHydra ("<home id>/url"); the bare keys are the old single setup.
    private fun urlKey(home: String) = stringPreferencesKey("$home/url")
    private fun apiKey(home: String) = stringPreferencesKey("$home/api_key")
    private val LEGACY_URL = stringPreferencesKey("url")
    private val LEGACY_API_KEY = stringPreferencesKey("api_key")

    /** This screen's own settings. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun ownFlow(context: Context): Flow<SabnzbdDirectConfig> = activeHome(context).flatMapLatest { home ->
        kotlinx.coroutines.flow.flow {
            context.applicationContext.sabnzbdDirectStore.edit { p ->
                val url = p[LEGACY_URL]; val key = p[LEGACY_API_KEY]
                if (url != null || key != null) {
                    if (p[urlKey(home)] == null) { url?.let { p[urlKey(home)] = it }; key?.let { p[apiKey(home)] = it } }
                    p.remove(LEGACY_URL); p.remove(LEGACY_API_KEY)
                }
            }
            emitAll(context.applicationContext.sabnzbdDirectStore.data.map { p ->
                SabnzbdDirectConfig(p[urlKey(home)].orEmpty(), p[apiKey(home)].orEmpty())
            })
        }
    }

    /** What to use: these settings, else the SABnzbd that NZBHydra already sends to. */
    fun effectiveFlow(context: Context): Flow<SabnzbdDirectConfig> =
        ownFlow(context).combine(NzbHydraStore.configFlow(context)) { own, hydra ->
            when {
                own.isConfigured -> own
                hydra.downloaderType == NZB_DOWNLOADER_SABNZBD && hydra.downloaderUrl.isNotBlank() && hydra.downloaderApiKey.isNotBlank() ->
                    SabnzbdDirectConfig(hydra.downloaderUrl, hydra.downloaderApiKey)
                else -> SabnzbdDirectConfig()
            }
        }

    suspend fun save(context: Context, config: SabnzbdDirectConfig) {
        val home = activeHome(context).first()
        context.applicationContext.sabnzbdDirectStore.edit { p ->
            p[urlKey(home)] = normalizeServiceUrl(config.url)
            p[apiKey(home)] = config.apiKey.trim()
        }
    }

    suspend fun clear(context: Context) {
        val home = activeHome(context).first()
        context.applicationContext.sabnzbdDirectStore.edit { p -> p.remove(urlKey(home)); p.remove(apiKey(home)) }
    }
}

class SabnzbdDirectClient(private val config: SabnzbdDirectConfig) {
    /** Pause or resume the whole queue. */
    suspend fun setPaused(paused: Boolean) { call(if (paused) "mode=pause" else "mode=resume") }

    /** Pause, resume or remove (`delete`) one queue item by its nzo_id. */
    suspend fun pauseItem(nzoId: String) { call("mode=queue&name=pause&value=${enc(nzoId)}") }
    suspend fun resumeItem(nzoId: String) { call("mode=queue&name=resume&value=${enc(nzoId)}") }
    suspend fun deleteItem(nzoId: String) { call("mode=queue&name=delete&value=${enc(nzoId)}") }

    /** Finished and failed downloads, newest first. */
    suspend fun history(source: String, limit: Int = 60): List<DownloadItem> = parseSabnzbdHistory(call("mode=history&limit=$limit"), source)

    /** Empties the history list; what was downloaded stays on disk. */
    suspend fun clearHistory() { call("mode=history&name=delete&value=all&del_files=0") }

    private fun enc(v: String) = URLEncoder.encode(v, "UTF-8")

    private suspend fun call(query: String): JsonObject = withContext(Dispatchers.IO) {
        val url = "${config.url.trimEnd('/')}/api?$query&output=json&apikey=${enc(config.apiKey)}"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "HKI7")
        }
        val body = try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("SABnzbd: HTTP $code")
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
        val json = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: JsonObject(emptyMap())
        (json["error"] as? JsonPrimitive)?.contentOrNull?.let { throw IllegalStateException("SABnzbd: $it") }
        json
    }

    suspend fun queue(source: String): SabnzbdQueue = withContext(Dispatchers.IO) {
        val url = "${config.url.trimEnd('/')}/api?mode=queue&output=json&apikey=${URLEncoder.encode(config.apiKey, "UTF-8")}"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "HKI7")
        }
        val body = try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("SABnzbd: HTTP $code")
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
        val json = Json.parseToJsonElement(body) as? JsonObject ?: throw IllegalStateException("SABnzbd: unexpected answer")
        (json["error"] as? JsonPrimitive)?.contentOrNull?.let { throw IllegalStateException("SABnzbd: $it") }
        parseSabnzbdQueue(json, source)
    }
}

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
private fun JsonObject.num(key: String): Double? = text(key)?.replace(",", "")?.toDoubleOrNull()

/** "1:02:03" or "2:01:02:03" (days first) → seconds. */
internal fun sabnzbdTimeLeft(text: String?): Long? {
    val parts = text?.split(':')?.map { it.trim().toLongOrNull() ?: return null } ?: return null
    if (parts.isEmpty()) return null
    return parts.fold(0L) { acc, v -> acc * 60 + v }.let { total ->
        // A four-part value is d:h:m:s; the fold above treated days as hours×60.
        if (parts.size == 4) parts[0] * 86_400 + parts[1] * 3_600 + parts[2] * 60 + parts[3] else total
    }
}

/**
 * SABnzbd's `mode=history&output=json` answer. `addedAt` holds when the download finished. Items
 * carry no id, so they cannot be controlled from the app.
 */
internal fun parseSabnzbdHistory(json: JsonObject, source: String): List<DownloadItem> {
    val history = json["history"] as? JsonObject ?: json
    return (history["slots"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map { slot ->
        val status = slot.text("status")
        DownloadItem(
            name = slot.text("name") ?: slot.text("nzb_name") ?: "?",
            percent = if (status.equals("Failed", ignoreCase = true)) null else 100.0,
            status = status,
            etaSeconds = null,
            sizeBytes = slot.num("bytes"),
            leftBytes = null,
            ratio = null,
            source = source,
            extra = slot.text("category")?.takeUnless { it == "*" },
            addedAt = slot.num("completed")?.toLong()?.let {
                java.time.OffsetDateTime.ofInstant(java.time.Instant.ofEpochSecond(it), java.time.ZoneId.systemDefault())
            },
        )
    }
}

/** SABnzbd's `mode=queue&output=json` answer. Sizes are MB, speed KB/s, both as strings. */
internal fun parseSabnzbdQueue(json: JsonObject, source: String): SabnzbdQueue {
    val queue = json["queue"] as? JsonObject ?: json
    val mb = 1024.0 * 1024.0
    val slots = (queue["slots"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    val items = slots.map { slot ->
        val size = slot.num("mb")?.times(mb)
        val left = slot.num("mbleft")?.times(mb)
        DownloadItem(
            name = slot.text("filename") ?: slot.text("name") ?: "?",
            percent = slot.num("percentage") ?: if (size != null && left != null && size > 0) (1 - left / size) * 100 else null,
            status = slot.text("status"),
            etaSeconds = sabnzbdTimeLeft(slot.text("timeleft")),
            sizeBytes = size,
            leftBytes = left,
            ratio = null,
            source = source,
            extra = slot.text("cat")?.takeUnless { it == "*" },
            itemId = slot.text("nzo_id"),
            platform = HomelabPlatform.SABNZBD,
        )
    }
    val paused = (queue["paused"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() ?: (queue.text("status") == "Paused")
    return SabnzbdQueue(
        status = queue.text("status"),
        paused = paused,
        speedBps = queue.num("kbpersec")?.times(1024.0),
        sizeBytes = queue.num("mb")?.times(mb),
        leftBytes = queue.num("mbleft")?.times(mb),
        count = queue.num("noofslots_total")?.toInt() ?: items.size,
        items = items,
    )
}
