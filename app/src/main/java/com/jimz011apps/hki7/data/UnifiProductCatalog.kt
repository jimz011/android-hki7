package com.jimz011apps.hki7.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** A UniFi product as Ubiquiti's own apps know it: its marketing name and product shot. */
data class UnifiProduct(val name: String, val imageUrl: String?)

/**
 * Product photos and names for UniFi devices, from the public device catalogue Ubiquiti's own
 * apps load (`static.ui.com/fingerprint/ui/public.json`). HA's device registry only carries the
 * model code the controller reports ("US24PRO", "UAL6"); the catalogue maps those codes, which it
 * lists as "shortnames" and "sysid", to the product and its pictures.
 *
 * Only the public catalogue and public images are fetched; nothing about the user's network is
 * sent. The catalogue is cached for a week, and an outage just means the drawn device art.
 */
object UnifiProductCatalog {
    private const val CATALOG_URL = "https://static.ui.com/fingerprint/ui/public.json"
    private const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
    private val mutex = Mutex()
    @Volatile private var byModel: Map<String, UnifiProduct>? = null

    /** The product for a model code, or null when the catalogue has none (or is unreachable). */
    suspend fun lookup(context: Context, model: String?): UnifiProduct? {
        val key = model?.let(::normalize)?.takeIf { it.isNotEmpty() } ?: return null
        return load(context)[key]
    }

    suspend fun load(context: Context): Map<String, UnifiProduct> {
        byModel?.let { return it }
        return mutex.withLock {
            byModel ?: withContext(Dispatchers.IO) {
                val file = File(context.cacheDir, "unifi_public.json")
                val fresh = file.exists() && System.currentTimeMillis() - file.lastModified() < MAX_AGE_MS
                val text = if (fresh) file.readText() else runCatching { download() }
                    .onSuccess { file.writeText(it) }
                    .getOrElse { if (file.exists()) file.readText() else null }
                (text?.let { runCatching { parse(it) }.getOrNull() } ?: emptyMap()).also { if (text != null) byModel = it }
            }
        }
    }

    private fun download(): String {
        val connection = (URL(CATALOG_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "HKI7")
        }
        try {
            if (connection.responseCode !in 200..299) error("HTTP ${connection.responseCode}")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    internal fun normalize(code: String) = code.uppercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    internal fun parse(text: String): Map<String, UnifiProduct> {
        val root = Json.parseToJsonElement(text) as? JsonObject ?: return emptyMap()
        val devices = root["devices"] as? JsonArray ?: return emptyMap()
        val out = HashMap<String, UnifiProduct>()
        devices.forEach { element ->
            val device = element as? JsonObject ?: return@forEach
            val id = device["id"].str() ?: return@forEach
            val name = device["product"].obj()?.get("name").str() ?: return@forEach
            val image = device["images"].obj()?.get("default").str()
            val product = UnifiProduct(name, image?.let { imageUrl(id, it) })
            // The controller (and so HA's device registry) reports newer gear by the code under
            // unifi.network.model ("USWED37" for the Flex 2.5G 8 PoE), which is in none of the
            // other lists. Protect reports its own type names, matched by product name too.
            val networkModel = device["unifi"].obj()?.get("network").obj()?.get("model").str()
            val codes = (device["shortnames"].arr()?.mapNotNull { it.str() }.orEmpty()) +
                (device["sysids"].arr()?.mapNotNull { it.str() }.orEmpty()) +
                listOfNotNull(device["sysid"].str(), device["sku"].str(), networkModel, name, "UniFi $name")
            // Network gear first: Protect and Access share some short codes.
            val isNetwork = device["line"].obj()?.get("id").str() == "unifi-network"
            codes.map(::normalize).filter { it.isNotEmpty() }.forEach { code ->
                if (isNetwork || code !in out) out[code] = product
            }
        }
        return out
    }

    /** Ubiquiti's image service resizes the (multi-megabyte) originals; 256 px is plenty for a card. */
    private fun imageUrl(id: String, hash: String): String {
        val original = "https://static.ui.com/fingerprint/ui/images/$id/default/$hash.png"
        return "https://images.svc.ui.com/?u=" + URLEncoder.encode(original, "UTF-8") + "&w=256&q=75"
    }
}
