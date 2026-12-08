package com.jimz011apps.hki7.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Stash (stashapp.cc), the self-hosted media organiser, through its GraphQL API at `/graphql`.
 * Authentication is optional in Stash: when credentials are set it wants the API key from
 * Settings › Security in an `ApiKey` header, which [ServiceAuthInterceptor] also adds to
 * screenshots and streams so no URL carries it.
 */
data class StashStats(
    val scenes: Int,
    val scenesSize: Double?,
    val scenesDuration: Double?,
    val images: Int?,
    val performers: Int?,
    val studios: Int?,
    val tags: Int?,
    val plays: Int?,
)

data class StashScene(
    val id: String,
    val title: String,
    val date: String?,
    val durationSeconds: Double?,
    val width: Int?,
    val height: Int?,
    val sizeBytes: Double?,
    val playCount: Int?,
    val rating100: Int?,
    val screenshot: String?,
    val preview: String?,
    val stream: String?,
    val performers: List<String>,
    val studio: String?,
    val tags: List<String>,
)

data class StashTile(val id: String, val name: String, val image: String?, val count: Int?)

enum class StashSort(val field: String) { RECENT("created_at"), PLAYED("play_count"), RANDOM("random"), DATE("date"), RATING("rating") }

class StashClient(private val config: ServiceConfig) {
    private val base = normalizeServiceUrl(config.url).trimEnd('/')
    internal fun headers() = serviceHeaders(ConnectedService.STASH, base, config.apiKey)

    /** The Stash web page for a scene. */
    fun webUrl(sceneId: String) = "$base/scenes/$sceneId"

    /**
     * Stash builds media links from the host it was reached on, which behind a proxy can be its
     * container address. Keep only the path and put it on the address HKI 7 was given.
     */
    internal fun local(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val parsed = url.toHttpUrlOrNull() ?: return "$base/${url.trimStart('/')}"
        val root = base.toHttpUrlOrNull()?.encodedPath?.trimEnd('/').orEmpty()
        val path = parsed.encodedPath.let { if (root.isNotEmpty() && it.startsWith(root)) it.removePrefix(root) else it }
        return base + path + (parsed.encodedQuery?.let { "?$it" } ?: "")
    }

    private fun gql(query: String, variables: JsonObject? = null): JsonObject {
        val body = buildJsonObject {
            put("query", query)
            if (variables != null) put("variables", variables)
        }.toString()
        val text = serviceRequest("Stash", "$base/graphql", "POST", headers(), body)
        val json = parseJsonOrNull(text).obj() ?: throw ServiceException("Unexpected answer from Stash")
        json["errors"].arr()?.firstOrNull()?.obj()?.get("message").str()?.let { throw ServiceException("Stash: $it") }
        return json["data"].obj() ?: throw ServiceException("Unexpected answer from Stash")
    }

    suspend fun test(): String = withContext(Dispatchers.IO) {
        val data = gql("{ version { version } stats { scene_count } }")
        val version = data["version"].obj()?.get("version").str()
        val scenes = data["stats"].obj()?.get("scene_count").num()?.toInt() ?: 0
        listOfNotNull("Stash", version, "$scenes scenes").joinToString(" · ")
    }

    suspend fun stats(): StashStats = withContext(Dispatchers.IO) {
        val s = gql("{ stats { scene_count scenes_size scenes_duration image_count performer_count studio_count tag_count total_play_count } }")["stats"].obj()
            ?: throw ServiceException("Unexpected answer from Stash")
        StashStats(
            scenes = s["scene_count"].num()?.toInt() ?: 0,
            scenesSize = s["scenes_size"].num(),
            scenesDuration = s["scenes_duration"].num(),
            images = s["image_count"].num()?.toInt(),
            performers = s["performer_count"].num()?.toInt(),
            studios = s["studio_count"].num()?.toInt(),
            tags = s["tag_count"].num()?.toInt(),
            plays = s["total_play_count"].num()?.toInt(),
        )
    }

    suspend fun scenes(sort: StashSort = StashSort.RECENT, count: Int = 24, query: String? = null, performerId: String? = null, studioId: String? = null): List<StashScene> =
        withContext(Dispatchers.IO) {
            val sceneFilter = buildJsonObject {
                if (performerId != null) put("performers", buildJsonObject {
                    put("value", kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive(performerId)))); put("modifier", "INCLUDES")
                })
                if (studioId != null) put("studios", buildJsonObject {
                    put("value", kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive(studioId)))); put("modifier", "INCLUDES")
                })
            }
            val vars = buildJsonObject {
                put("filter", buildJsonObject {
                    put("per_page", count)
                    put("sort", sort.field)
                    put("direction", "DESC")
                    if (!query.isNullOrBlank()) put("q", query)
                })
                put("scene_filter", sceneFilter)
            }
            val data = gql(
                """query(${'$'}filter: FindFilterType, ${'$'}scene_filter: SceneFilterType) {
                  findScenes(filter: ${'$'}filter, scene_filter: ${'$'}scene_filter) {
                    scenes { id title date rating100 play_count
                      files { basename duration width height size }
                      paths { screenshot preview stream }
                      performers { name } studio { name } tags { name } }
                  }
                }""",
                vars
            )
            data["findScenes"].obj()?.get("scenes").arr().orEmpty().mapNotNull { parseStashScene(it, ::local) }
        }

    suspend fun performers(count: Int = 30): List<StashTile> = withContext(Dispatchers.IO) {
        val vars = buildJsonObject { put("filter", buildJsonObject { put("per_page", count); put("sort", "scenes_count"); put("direction", "DESC") }) }
        gql("query(${'$'}filter: FindFilterType) { findPerformers(filter: ${'$'}filter) { performers { id name image_path scene_count } } }", vars)["findPerformers"]
            .obj()?.get("performers").arr().orEmpty().mapNotNull { e ->
                val o = e.obj() ?: return@mapNotNull null
                StashTile(o["id"].str() ?: return@mapNotNull null, o["name"].str().orEmpty(), local(o["image_path"].str()), o["scene_count"].num()?.toInt())
            }
    }

    suspend fun studios(count: Int = 30): List<StashTile> = withContext(Dispatchers.IO) {
        val vars = buildJsonObject { put("filter", buildJsonObject { put("per_page", count); put("sort", "scenes_count"); put("direction", "DESC") }) }
        gql("query(${'$'}filter: FindFilterType) { findStudios(filter: ${'$'}filter) { studios { id name image_path scene_count } } }", vars)["findStudios"]
            .obj()?.get("studios").arr().orEmpty().mapNotNull { e ->
                val o = e.obj() ?: return@mapNotNull null
                StashTile(o["id"].str() ?: return@mapNotNull null, o["name"].str().orEmpty(), local(o["image_path"].str()), o["scene_count"].num()?.toInt())
            }
    }
}

internal fun parseStashScene(element: JsonElement?, local: (String?) -> String? = { it }): StashScene? {
    val o = element.obj() ?: return null
    val id = o["id"].str() ?: return null
    val file = o["files"].arr()?.firstOrNull()?.obj()
    val paths = o["paths"].obj()
    return StashScene(
        id = id,
        title = o["title"].str()?.takeIf { it.isNotBlank() } ?: file?.get("basename").str() ?: "#$id",
        date = o["date"].str(),
        durationSeconds = file?.get("duration").num(),
        width = file?.get("width").num()?.toInt(),
        height = file?.get("height").num()?.toInt(),
        sizeBytes = file?.get("size").num(),
        playCount = o["play_count"].num()?.toInt(),
        rating100 = o["rating100"].num()?.toInt(),
        screenshot = local(paths?.get("screenshot").str()),
        preview = local(paths?.get("preview").str()),
        stream = local(paths?.get("stream").str()),
        performers = o["performers"].arr().orEmpty().mapNotNull { it.obj()?.get("name").str() },
        studio = o["studio"].obj()?.get("name").str(),
        tags = o["tags"].arr().orEmpty().mapNotNull { it.obj()?.get("name").str() },
    )
}

/** "1:23:45" or "12:34". */
fun formatStashDuration(seconds: Double?): String? {
    val s = seconds?.toLong()?.takeIf { it > 0 } ?: return null
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
