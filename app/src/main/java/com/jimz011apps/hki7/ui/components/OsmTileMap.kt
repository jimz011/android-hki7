package com.jimz011apps.hki7.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tan

private const val MIN_MAP_ZOOM = 3f
private const val MAX_MAP_ZOOM = 19f
/** Largest on-screen tile drawn; beyond this the layer is a level or more behind the camera. */
private const val MAX_TILE_PX = 8192f

/**
 * Where a [OsmTileMap] is looking: a centre and a *continuous* zoom level.
 *
 * The centre is kept in normalised Web-Mercator coordinates (0..1 across the whole world), so it
 * means the same place at every zoom and a pinch only has to change [zoom]. The maps used to hold
 * a pixel centre at a whole zoom level, which is what made pinching jump in doubling steps.
 */
@Stable
class MapCamera(x: Double, y: Double, zoom: Float) {
    var x by mutableDoubleStateOf(x)
        private set
    var y by mutableDoubleStateOf(y)
        private set
    var zoom by mutableFloatStateOf(zoom.coerceIn(MIN_MAP_ZOOM, MAX_MAP_ZOOM))
        private set

    internal var viewport by mutableStateOf(IntSize.Zero)
    internal var tileSizePx = 256f

    /** Width of the whole world in pixels at the current zoom. */
    internal fun worldSize(): Double = tileSizePx * 2.0.pow(zoom.toDouble())

    fun moveTo(lat: Double, lon: Double, zoom: Float = this.zoom) {
        val (nx, ny) = normalizedMercator(lat, lon)
        x = nx
        y = ny
        this.zoom = zoom.coerceIn(MIN_MAP_ZOOM, MAX_MAP_ZOOM)
    }

    /** Moves the map by a finger's movement in pixels. */
    fun panBy(dx: Float, dy: Float) {
        val world = worldSize()
        x = wrapUnit(x - dx / world)
        y = (y - dy / world).coerceIn(0.0, 1.0)
    }

    /**
     * Scales by [factor] keeping the point under [focal] (relative to the viewport's top-left)
     * where it is, the way a pinch should feel.
     */
    fun zoomBy(factor: Float, focal: Offset? = null) {
        val next = (zoom + log2(factor)).coerceIn(MIN_MAP_ZOOM, MAX_MAP_ZOOM)
        if (next == zoom) return
        val fromCentre = focal?.let {
            Offset(it.x - viewport.width / 2f, it.y - viewport.height / 2f)
        } ?: Offset.Zero
        val before = worldSize()
        val focalX = x + fromCentre.x / before
        val focalY = y + fromCentre.y / before
        zoom = next
        val after = worldSize()
        x = wrapUnit(focalX - fromCentre.x / after)
        y = (focalY - fromCentre.y / after).coerceIn(0.0, 1.0)
    }

    /** Animates the zoom by [levels] whole levels around [focal] — for buttons and double taps. */
    suspend fun animateZoomBy(levels: Float, focal: Offset? = null) {
        val target = (zoom + levels).coerceIn(MIN_MAP_ZOOM, MAX_MAP_ZOOM)
        var last = zoom
        animate(zoom, target, animationSpec = tween(220)) { value, _ ->
            zoomBy(2f.pow(value - last), focal)
            last = value
        }
    }

    /** Where [lat]/[lon] is on screen, in pixels from the viewport's top-left. */
    fun screenPoint(lat: Double, lon: Double): Offset {
        val (nx, ny) = normalizedMercator(lat, lon)
        val world = worldSize()
        var dx = nx - x
        // Take the short way round the antimeridian.
        if (dx > 0.5) dx -= 1.0 else if (dx < -0.5) dx += 1.0
        return Offset(
            (viewport.width / 2.0 + dx * world).toFloat(),
            (viewport.height / 2.0 + (ny - y) * world).toFloat(),
        )
    }
}

@Composable
fun rememberMapCamera(lat: Double = 0.0, lon: Double = 0.0, zoom: Float = 15f): MapCamera =
    remember { MapCamera(0.0, 0.0, zoom).also { it.moveTo(lat, lon, zoom) } }

/** Content drawn over the map, positioned by coordinates. */
@Stable
class OsmMapScope internal constructor(private val camera: MapCamera, boxScope: BoxScope) : BoxScope by boxScope {
    /**
     * Places this element at [lat]/[lon], with ([anchorX], [anchorY]) of it — fractions of its
     * own size — on that point. Read during placement only, so panning and zooming move markers
     * without recomposing them.
     */
    fun Modifier.atLocation(
        lat: Double,
        lon: Double,
        anchorX: Float = 0.5f,
        anchorY: Float = 0.5f,
    ): Modifier = layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(placeable.width, placeable.height) {
            val point = camera.screenPoint(lat, lon)
            placeable.place(
                (point.x - placeable.width * anchorX).roundToInt(),
                (point.y - placeable.height * anchorY).roundToInt(),
            )
        }
    }
}

/** A tile of one zoom level. */
private data class TileId(val z: Int, val x: Int, val y: Int)

/**
 * The OpenStreetMap raster map every map in the app draws: tiles, smooth pinch, pan and
 * double-tap zoom, with [content] drawn on top in map coordinates.
 *
 * Smoothness comes from three things the previous per-screen maps lacked:
 * - **Continuous zoom.** Tiles come from the nearest whole level and are scaled between levels,
 *   so a pinch follows the fingers instead of waiting for a threshold and then doubling.
 * - **Layout-phase positioning.** Panning or zooming only re-places tiles and markers. The tile
 *   set recomposes only when tiles scroll in or out, never on every touch event.
 * - **A fallback layer.** The previous level's tiles, when already cached, sit under the current
 *   level, so a new level fades in over a map instead of over a blank background.
 */
@Composable
fun OsmTileMap(
    camera: MapCamera,
    modifier: Modifier = Modifier,
    content: @Composable OsmMapScope.() -> Unit = {},
) {
    val density = LocalDensity.current
    val dark = MapTiles.useDarkTiles()
    val colorFilter = remember(dark) { MapTiles.colorFilter(dark) }
    camera.tileSizePx = with(density) { 256.dp.toPx() }
    val scope = rememberCoroutineScope()

    Box(
        modifier
            .onSizeChanged { camera.viewport = it }
            .pointerInput(camera) {
                detectTransformGestures { centroid, pan, gestureZoom, _ ->
                    camera.zoomBy(gestureZoom, centroid)
                    camera.panBy(pan.x, pan.y)
                }
            }
            .pointerInput(camera) {
                detectTapGestures(onDoubleTap = { scope.launch { camera.animateZoomBy(1f, it) } })
            }
    ) {
        if (camera.viewport != IntSize.Zero) {
            // The level to draw, and the one under it. Recomputed per frame, but only a change of
            // level or of which tiles are visible makes anything recompose.
            val level by remember { derivedStateOf { camera.zoom.roundToInt() } }
            TileLayer(camera, level - 1, colorFilter, fallbackOnly = true)
            TileLayer(camera, level, colorFilter, fallbackOnly = false)
        }
        OsmMapScope(camera, this).content()
    }
}

@Composable
private fun TileLayer(camera: MapCamera, level: Int, colorFilter: ColorFilter?, fallbackOnly: Boolean) {
    if (level < 0) return
    val context = LocalContext.current
    val dark = MapTiles.useDarkTiles()
    val tiles by remember(level) {
        derivedStateOf { visibleTiles(camera, level) }
    }
    tiles.forEach { tile ->
        key(tile) {
            val request = remember(tile, dark) {
                ImageRequest.Builder(context)
                    .data(MapTiles.url(tile.z, wrapTileX(tile.x, tile.z), tile.y, dark))
                    .httpHeaders(NetworkHeaders.Builder().add("User-Agent", "HKI7 Android").build())
                    // The fallback layer only shows what is already cached: it must never add
                    // downloads of its own to OpenStreetMap's servers.
                    .apply { if (fallbackOnly) networkCachePolicy(CachePolicy.DISABLED) }
                    .crossfade(!fallbackOnly)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                colorFilter = colorFilter,
                modifier = Modifier.layout { measurable, _ ->
                    // Size and position from the camera at placement time, so a pinch never
                    // recomposes the tile — and +1px so neighbours overlap instead of seaming.
                    val size = tileScreenSize(camera, level)
                    // A jump of many levels at once (Find my devices framing one device at 16
                    // from a world view) lays out a frame with the new zoom before this layer has
                    // recomposed for the new level: its tiles would be millions of pixels wide,
                    // which Constraints cannot hold and crashed the app. Skip that frame.
                    if (size !in 1f..MAX_TILE_PX) {
                        val empty = measurable.measure(Constraints.fixed(0, 0))
                        return@layout layout(0, 0) { empty.place(0, 0) }
                    }
                    val px = size.roundToInt() + 1
                    val placeable = measurable.measure(Constraints.fixed(px, px))
                    layout(px, px) {
                        val origin = tileOrigin(camera)
                        placeable.place(
                            (origin.x + tile.x * size).roundToInt(),
                            (origin.y + tile.y * size).roundToInt(),
                        )
                    }
                },
            )
        }
    }
}

/** On-screen size of one tile of [level] at the camera's current zoom. */
private fun tileScreenSize(camera: MapCamera, level: Int): Float =
    (camera.tileSizePx * 2.0.pow((camera.zoom - level).toDouble())).toFloat()

/** Screen position of the world's top-left corner: tile (x,y) of any level sits at origin + (x,y) × that level's tile size. */
private fun tileOrigin(camera: MapCamera): Offset {
    val world = camera.worldSize()
    return Offset(
        (camera.viewport.width / 2.0 - camera.x * world).toFloat(),
        (camera.viewport.height / 2.0 - camera.y * world).toFloat(),
    )
}

private fun visibleTiles(camera: MapCamera, level: Int): List<TileId> {
    val size = tileScreenSize(camera, level)
    // Same stale-level case from the other side: tiles a few pixels wide would be thousands.
    if (size !in 1f..MAX_TILE_PX) return emptyList()
    val origin = tileOrigin(camera)
    val firstX = floor(-origin.x / size).toInt()
    val lastX = floor((camera.viewport.width - origin.x) / size).toInt()
    val firstY = floor(-origin.y / size).toInt().coerceAtLeast(0)
    val lastY = floor((camera.viewport.height - origin.y) / size).toInt().coerceAtMost((1 shl level) - 1)
    val tiles = ArrayList<TileId>()
    for (ty in firstY..lastY) for (tx in firstX..lastX) tiles += TileId(level, tx, ty)
    return tiles
}

/** Web-Mercator position of [lat]/[lon] as fractions of the world (0..1 each way). */
internal fun normalizedMercator(lat: Double, lon: Double): Pair<Double, Double> {
    val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
    val latRad = Math.toRadians(clampedLat)
    val x = (lon + 180.0) / 360.0
    val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0
    return x to y.coerceIn(0.0, 1.0)
}

/** Inverse of [normalizedMercator]'s y: the latitude at a fraction [y] of the world's height. */
internal fun mercatorLat(y: Double): Double =
    Math.toDegrees(kotlin.math.atan(kotlin.math.sinh(PI * (1.0 - 2.0 * y))))

private fun wrapUnit(value: Double): Double = ((value % 1.0) + 1.0) % 1.0

private fun log2(value: Float): Float = (ln(value.toDouble()) / ln(2.0)).toFloat()
