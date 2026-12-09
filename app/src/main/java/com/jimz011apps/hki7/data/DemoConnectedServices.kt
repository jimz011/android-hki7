package com.jimz011apps.hki7.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import java.io.ByteArrayOutputStream

/**
 * Sample answers for the connected apps in demo mode. Demo mode points each app at a host under
 * `.hki7.invalid` (an RFC-reserved name that never resolves), and the calls to that host are
 * answered here instead of the network: the same JSON or Atom an app would send, and generated
 * pictures for covers and screenshots. Nothing leaves the phone.
 */
const val DEMO_SERVICE_HOST_SUFFIX = ".hki7.invalid"

class DemoReply(val contentType: String, val bytes: ByteArray)

object DemoConnectedServices {
    /** The address a connected app gets in demo mode. */
    fun serviceUrl(service: ConnectedService) = "https://demo-${service.id.replace('_', '-')}$DEMO_SERVICE_HOST_SUFFIX"

    /** The connection a connected app is given in demo mode. */
    fun config(service: ConnectedService) = ServiceConfig(serviceUrl(service), if (service == ConnectedService.CALIBRE_WEB) "demo:demo" else "demo")

    fun isDemoUrl(url: String): Boolean = url.toHttpUrlOrNull()?.host?.endsWith(DEMO_SERVICE_HOST_SUFFIX) == true

    /** The canned answer for a call to a demo address, or null when [url] is not one. */
    fun reply(url: String, method: String, body: String?): DemoReply? {
        val parsed = url.toHttpUrlOrNull() ?: return null
        if (!parsed.host.endsWith(DEMO_SERVICE_HOST_SUFFIX)) return null
        val path = parsed.encodedPath
        val app = parsed.host.removeSuffix(DEMO_SERVICE_HOST_SUFFIX).removePrefix("demo-")
        if (path.contains("/screenshot") || path.contains("/image") || path.contains("/cover")) {
            return DemoReply("image/png", demoPicture(url))
        }
        return when (app) {
            "stash" -> stashReply(body)
            "metube" -> metubeReply(path)
            "calibre-web" -> DemoReply("application/atom+xml", calibreFeed().toByteArray())
            "openbooks" -> DemoReply("application/json", "[]".toByteArray())
            else -> null
        }
    }

    private fun json(value: JsonObject) = DemoReply("application/json", value.toString().toByteArray())

    // ── Stash ───────────────────────────────────────────────────────────────

    private class DemoScene(val id: Int, val title: String, val studio: String, val performers: List<String>, val tags: List<String>, val date: String, val minutes: Int, val plays: Int, val rating: Int)

    private val scenes = listOf(
        DemoScene(101, "Harbour lights", "Northwind Studio", listOf("Ava Lind", "Mika Torres"), listOf("outdoor", "night"), "2026-03-14", 42, 6, 80),
        DemoScene(102, "Glass house, part one", "Northwind Studio", listOf("Ava Lind"), listOf("indoor"), "2026-02-02", 28, 3, 70),
        DemoScene(103, "Summer route", "Pinecone Films", listOf("Jonas Hale"), listOf("outdoor", "day"), "2025-11-21", 55, 11, 90),
        DemoScene(104, "Workshop", "Pinecone Films", listOf("Mika Torres", "Jonas Hale"), listOf("indoor"), "2025-09-09", 33, 1, 60),
        DemoScene(105, "Quiet morning", "Lantern Co.", listOf("Ava Lind"), listOf("indoor", "day"), "2025-06-30", 19, 0, 0),
        DemoScene(106, "Ridge walk", "Lantern Co.", listOf("Jonas Hale"), listOf("outdoor"), "2025-04-12", 47, 4, 75),
    )

    private val performers = listOf("Ava Lind", "Mika Torres", "Jonas Hale")
    private val studios = listOf("Northwind Studio", "Pinecone Films", "Lantern Co.")

    private fun stashReply(body: String?): DemoReply {
        val request = body?.let { runCatching { kotlinx.serialization.json.Json.parseToJsonElement(it).jsonObject }.getOrNull() }
        val query = request?.get("query")?.let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        val filter = (request?.get("variables") as? JsonObject)?.get("filter") as? JsonObject
        val q = (filter?.get("q") as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase()
        val matching = scenes.filter { q.isNullOrEmpty() || it.title.lowercase().contains(q) }
        val data = when {
            "findScenes" in query -> buildJsonObject {
                put("findScenes", buildJsonObject {
                    put("scenes", buildJsonArray { matching.forEach { add(sceneJson(it)) } })
                })
            }
            "findPerformers" in query -> buildJsonObject {
                put("findPerformers", buildJsonObject {
                    put("performers", buildJsonArray {
                        performers.forEachIndexed { i, name -> add(buildJsonObject { put("id", "${i + 1}"); put("name", name); put("image_path", "https://demo-stash.hki7.invalid/performer/${i + 1}/image"); put("scene_count", scenes.count { name in it.performers }) }) }
                    })
                })
            }
            "findStudios" in query -> buildJsonObject {
                put("findStudios", buildJsonObject {
                    put("studios", buildJsonArray {
                        studios.forEachIndexed { i, name -> add(buildJsonObject { put("id", "${i + 1}"); put("name", name); put("image_path", "https://demo-stash.hki7.invalid/studio/${i + 1}/image"); put("scene_count", scenes.count { it.studio == name }) }) }
                    })
                })
            }
            "scenes_size" in query -> buildJsonObject { put("stats", stashStats()) }
            "version" in query -> buildJsonObject {
                put("version", buildJsonObject { put("version", "v0.29.0 (demo)") })
                put("stats", buildJsonObject { put("scene_count", scenes.size) })
            }
            else -> buildJsonObject {}
        }
        return json(buildJsonObject { put("data", data) })
    }

    private fun stashStats() = buildJsonObject {
        put("scene_count", scenes.size)
        put("scenes_size", 7.9e10)
        put("scenes_duration", scenes.sumOf { it.minutes * 60.0 })
        put("image_count", 212)
        put("performer_count", performers.size)
        put("studio_count", studios.size)
        put("tag_count", 9)
        put("total_play_count", scenes.sumOf { it.plays })
    }

    private fun sceneJson(scene: DemoScene) = buildJsonObject {
        put("id", "${scene.id}")
        put("title", scene.title)
        put("date", scene.date)
        put("rating100", scene.rating)
        put("play_count", scene.plays)
        put("files", buildJsonArray {
            add(buildJsonObject {
                put("basename", "${scene.title.lowercase().replace(' ', '.')}.mp4")
                put("duration", scene.minutes * 60.0)
                put("width", 1920); put("height", 1080)
                put("size", scene.minutes * 1.6e8)
            })
        })
        put("paths", buildJsonObject {
            put("screenshot", "https://demo-stash.hki7.invalid/scene/${scene.id}/screenshot")
            put("preview", "https://demo-stash.hki7.invalid/scene/${scene.id}/preview")
            put("stream", "https://demo-stash.hki7.invalid/scene/${scene.id}/stream")
        })
        put("performers", buildJsonArray { scene.performers.forEach { add(buildJsonObject { put("name", it) }) } })
        put("studio", buildJsonObject { put("name", scene.studio) })
        put("tags", buildJsonArray { scene.tags.forEach { add(buildJsonObject { put("name", it) }) } })
    }

    // ── MeTube ──────────────────────────────────────────────────────────────

    private fun metubeReply(path: String): DemoReply {
        val now = System.currentTimeMillis()
        fun item(id: String, title: String, status: String, extra: Map<String, Any> = emptyMap(), hoursAgo: Long = 0, audio: Boolean = false) = buildJsonObject {
            put("id", id)
            put("title", title)
            put("url", "https://www.youtube.com/watch?v=demo$id")
            put("status", status)
            put("download_type", if (audio) "audio" else "video")
            put("quality", if (audio) "best" else "1080")
            put("timestamp", (now - hoursAgo * 3_600_000L).toDouble())
            extra.forEach { (k, v) -> when (v) { is Double -> put(k, v); is Int -> put(k, v); else -> put(k, v.toString()) } }
        }
        return when {
            path.endsWith("/version") -> json(buildJsonObject { put("version", "2026.6.1"); put("yt-dlp", "2026.03.03") })
            path.endsWith("/history") -> json(buildJsonObject {
                put("queue", buildJsonArray {
                    add(item("q1", "Lo-fi study session", "downloading", mapOf("percent" to 42.0, "speed" to 2_100_000.0, "eta" to 73, "size" to 58_000_000.0), audio = true))
                })
                put("pending", buildJsonArray {
                    add(item("p1", "Harbour timelapse 4K", "pending"))
                })
                put("done", buildJsonArray {
                    add(item("d1", "Ridge walk in autumn", "finished", mapOf("size" to 412_000_000.0), hoursAgo = 2))
                    add(item("d2", "Tide tables explained", "finished", mapOf("size" to 31_000_000.0), hoursAgo = 26, audio = true))
                    add(item("d3", "Broken link", "error", mapOf("msg" to "Video unavailable"), hoursAgo = 50))
                })
            })
            else -> json(buildJsonObject { put("status", "ok") })
        }
    }

    // ── Calibre-Web (OPDS) ──────────────────────────────────────────────────

    private val books = listOf(
        Triple("The Overstory", "Richard Powers", "epub"),
        Triple("A Field Guide to Lichens", "Mara Quill", "epub"),
        Triple("Ninety Days of Rain", "Teo Vance", "pdf"),
        Triple("Notes on the Tide", "Ines Okafor", "epub"),
        Triple("The Long Survey", "Harald Brenn", "epub"),
    )

    private fun calibreFeed(): String {
        val base = serviceUrl(ConnectedService.CALIBRE_WEB)
        val entries = books.withIndex().joinToString("\n") { (i, b) ->
            val id = i + 1
            """<entry>
                <title>${b.first.xml()}</title>
                <author><name>${b.second.xml()}</name></author>
                <link rel="http://opds-spec.org/image/thumbnail" href="$base/opds/cover/$id" type="image/jpeg"/>
                <link rel="http://opds-spec.org/acquisition" href="$base/opds/download/$id/${b.third}/" type="application/${if (b.third == "pdf") "pdf" else "epub+zip"}"/>
              </entry>"""
        }
        return """<?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom"><title>Demo library</title>
            $entries
            </feed>"""
    }

    private fun String.xml() = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    // ── OpenBooks ───────────────────────────────────────────────────────────

    /** The books OpenBooks offers in demo mode, matched against a search by title or author. */
    val openBooks: List<OpenBook> = listOf(
        OpenBook("demo", "Teo Vance", "Ninety Days of Rain", "EPUB", "1.2 MB", "!demo Teo Vance - Ninety Days of Rain.epub"),
        OpenBook("demo", "Mara Quill", "A Field Guide to Lichens", "EPUB", "3.4 MB", "!demo Mara Quill - A Field Guide to Lichens.epub"),
        OpenBook("demo", "Ines Okafor", "Notes on the Tide", "PDF", "5.1 MB", "!demo Ines Okafor - Notes on the Tide.pdf"),
    )

    // ── Pictures ────────────────────────────────────────────────────────────

    /** A soft gradient picture, its colours chosen from the address so each one looks different. */
    private fun demoPicture(url: String): ByteArray {
        val bitmap = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        val hue = ((url.hashCode() and 0x7fffffff) % 360).toFloat()
        val paint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 320f, 180f,
                Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.5f)),
                Color.HSVToColor(floatArrayOf((hue + 50f) % 360f, 0.6f, 0.18f)),
                Shader.TileMode.CLAMP,
            )
        }
        Canvas(bitmap).drawRect(0f, 0f, 320f, 180f, paint)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }.toByteArray()
    }
}
