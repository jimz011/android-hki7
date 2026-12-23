package com.jimz011apps.hki7.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.launch

private const val MAX_ZOOM = 5f
private const val DOUBLE_TAP_ZOOM = 2.5f

/** Keeps the zoomed content covering its box: no panning past an edge. */
internal fun clampZoomOffset(offset: Offset, scale: Float, size: Size): Offset {
    val maxX = (size.width * (scale - 1f) / 2f).coerceAtLeast(0f)
    val maxY = (size.height * (scale - 1f) / 2f).coerceAtLeast(0f)
    return Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
}

/**
 * Pinch to zoom, pan while zoomed and double tap to zoom in (or back out) for [content], e.g. a
 * photo in a pager. At 1× a one-finger drag is left alone, so a surrounding pager still swipes;
 * once zoomed every drag pans and [onZoomedChange] reports it so the pager can stop swiping until
 * the photo is back at 1×. [resetKey] snaps it back (pass the page, so a photo opens unzoomed).
 */
@Composable
fun ZoomableBox(
    modifier: Modifier = Modifier,
    resetKey: Any? = null,
    onZoomedChange: (Boolean) -> Unit = {},
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(Size.Zero) }
    val animScale = remember { Animatable(1f) }
    val animOffset = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var animating by remember { mutableStateOf(false) }
    val currentOnZoomedChange by rememberUpdatedState(onZoomedChange)

    fun report() = currentOnZoomedChange(scale > 1.01f)

    fun animateTo(targetScale: Float, targetOffset: Offset) {
        scope.launch {
            animating = true
            animScale.snapTo(scale)
            animOffset.snapTo(offset)
            launch { animScale.animateTo(targetScale) }
            animOffset.animateTo(targetOffset)
            scale = targetScale
            offset = targetOffset
            animating = false
            report()
        }
    }

    LaunchedEffect(resetKey) {
        scale = 1f
        offset = Offset.Zero
        report()
    }

    Box(
        modifier
            .clipToBounds()
            .onSizeChanged { size = it.toSize() }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { tap ->
                    if (scale > 1.01f) {
                        animateTo(1f, Offset.Zero)
                    } else {
                        // Zoom in on the tapped point: it stays under the finger.
                        val fromCenter = tap - Offset(size.width / 2f, size.height / 2f)
                        animateTo(DOUBLE_TAP_ZOOM, clampZoomOffset(fromCenter * (1f - DOUBLE_TAP_ZOOM), DOUBLE_TAP_ZOOM, size))
                    }
                })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        // One finger at 1× belongs to whatever contains this (the pager).
                        if (!animating && (fingers >= 2 || scale > 1.01f)) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            val newScale = (scale * zoom).coerceIn(1f, MAX_ZOOM)
                            val c = if (centroid == Offset.Unspecified) Offset.Zero
                            else centroid - Offset(size.width / 2f, size.height / 2f)
                            // Keep the content under the fingers where it is while scaling.
                            val scaled = c - (c - offset) * (newScale / scale)
                            offset = clampZoomOffset(scaled + pan, newScale, size)
                            scale = newScale
                            if (scale <= 1.01f) {
                                scale = 1f
                                offset = Offset.Zero
                            }
                            report()
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = contentAlignment
    ) {
        Box(
            Modifier.matchParentSize().graphicsLayer {
                val s = if (animating) animScale.value else scale
                val o = if (animating) animOffset.value else offset
                scaleX = s
                scaleY = s
                translationX = o.x
                translationY = o.y
            },
            contentAlignment = contentAlignment,
            content = content
        )
    }
}
