package com.jimz011apps.hki7.ui.components

import android.widget.Toast
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.HKILightPreset
import com.jimz011apps.hki7.data.lightPresetColumns
import com.jimz011apps.hki7.data.moved
import com.jimz011apps.hki7.data.presetsFor
import com.jimz011apps.hki7.data.supportedBy
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import com.jimz011apps.hki7.ui.utils.colorName
import com.jimz011apps.hki7.ui.utils.colorTemperatureNameRes
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** Approximate colour of black-body light at [kelvin] (Tanner Helland's fit), for swatches. */
fun kelvinSwatchColor(kelvin: Int): Color {
    val t = kelvin.coerceIn(1000, 40000) / 100.0
    val r = if (t <= 66) 255.0 else 329.698727446 * (t - 60).pow(-0.1332047592)
    val g = if (t <= 66) 99.4708025861 * ln(t) - 161.1195681661 else 288.1221695283 * (t - 60).pow(-0.0755148492)
    val b = when {
        t >= 66 -> 255.0
        t <= 19 -> 0.0
        else -> 138.5177312231 * ln(t - 10) - 305.0447927307
    }
    fun c(v: Double) = v.coerceIn(0.0, 255.0).roundToInt()
    return Color(c(r), c(g), c(b))
}

fun HKILightPreset.swatchColor(): Color = when {
    isColor -> Color(rgb!![0].coerceIn(0, 255), rgb[1].coerceIn(0, 255), rgb[2].coerceIn(0, 255))
    kelvin != null -> kelvinSwatchColor(kelvin)
    else -> Color.White
}

private fun HAEntity.colorMode(): String? = (attributes?.get("color_mode") as? JsonPrimitive)?.content

/** Whether the light is showing [preset] right now (to ring its swatch). */
private fun HAEntity.isShowing(preset: HKILightPreset): Boolean {
    if (state != "on") return false
    val mode = colorMode()
    return when {
        preset.isColor -> mode != "color_temp" && rgbColor?.take(3)?.zip(preset.rgb!!.take(3))?.all { (a, b) -> kotlin.math.abs(a - b) <= 3 } == true
        preset.kelvin != null -> (mode == null || mode == "color_temp") && colorTempKelvin?.let { kotlin.math.abs(it - preset.kelvin) <= 40 } == true
        else -> false
    }
}

private val SwatchSize = 40.dp
private val SwatchGap = 14.dp
private val SwatchesTopPadding = 20.dp

/** Where every light tab puts its [LightPresetSwatches]. */
private val SwatchesModifier = Modifier.padding(top = SwatchesTopPadding, start = 24.dp, end = 24.dp)

/** The height [LightPresetSwatches] takes for this light (0 without any), for tabs that size their
 *  slider or wheel to what is left. Counts on five swatches side by side, which a phone has. */
@Composable
fun lightPresetsHeight(entity: HAEntity, viewModel: MainViewModel): Dp {
    val all by viewModel.lightPresets.collectAsState()
    val count = all.presetsFor(entity).supportedBy(entity).size
    if (count == 0) return 0.dp
    val rows = ceil(count / lightPresetColumns(count, 5).toFloat())
    return SwatchesTopPadding + SwatchSize * rows + SwatchGap * (rows - 1)
}

/**
 * Home Assistant style favourite swatches for a light. Tap applies one; a long press switches to
 * edit mode, where a swatch is dragged to a new place and its × removes it. A light the user never
 * changed shows the defaults; the first change saves the list as the light's own, and edit mode can
 * go back. Draws nothing for a light without colour or colour temperature.
 */
@Composable
fun LightPresetSwatches(entity: HAEntity, viewModel: MainViewModel, modifier: Modifier = SwatchesModifier) {
    val all by viewModel.lightPresets.collectAsState()
    val isCustom = entity.entity_id in all
    val stored = all.presetsFor(entity)
    val shown = stored.supportedBy(entity)
    var editMode by remember(entity.entity_id) { mutableStateOf(false) }
    // Edit mode stays open after the last swatch is removed, so the defaults can still be restored.
    if (shown.isEmpty() && !editMode) return
    val currentShown by rememberUpdatedState(shown)
    val currentStored by rememberUpdatedState(stored)
    val appColors = LocalHKIAppColors.current
    val haptics = LocalHapticFeedback.current
    var order by remember(entity.entity_id) { mutableStateOf(shown) }
    var draggingId by remember(entity.entity_id) { mutableStateOf<String?>(null) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(shown) { if (draggingId == null) order = shown }

    fun persist(newShown: List<HKILightPreset>) {
        // Favourites this light can't show (say colour ones after its colour support went away)
        // are kept, after the visible ones.
        val hidden = currentStored.filter { s -> newShown.none { it.id == s.id } && currentShown.none { it.id == s.id } }
        viewModel.saveLightPresets(entity.entity_id, newShown + hidden)
    }

    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (order.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val swatch = SwatchSize
            val gap = SwatchGap
            val perRow = ((maxWidth + gap) / (swatch + gap)).toInt().coerceIn(1, 6)
            val cols = lightPresetColumns(order.size, perRow)
            val rows = ceil(order.size / cols.toFloat()).toInt().coerceAtLeast(1)
            val density = LocalDensity.current
            val stepPx = with(density) { (swatch + gap).toPx() }
            val swatchPx = with(density) { swatch.toPx() }
            fun cell(index: Int) = IntOffset(((index % cols) * stepPx).roundToInt(), ((index / cols) * stepPx).roundToInt())

            Box(
                Modifier
                    .width(swatch * cols + gap * (cols - 1))
                    .height(swatch * rows + gap * (rows - 1))
            ) {
                order.forEach { preset ->
                    key(preset.id) {
                        val index = order.indexOfFirst { it.id == preset.id }
                        val animated by animateIntOffsetAsState(cell(index), label = "presetCell")
                        val dragging = draggingId == preset.id
                        val showing = entity.isShowing(preset)
                        val description = if (preset.isColor) colorName(preset.rgb) else
                            stringResource(colorTemperatureNameRes(preset.kelvin ?: 0))
                        Box(
                            Modifier
                                .offset { if (dragging) IntOffset(dragPos.x.roundToInt(), dragPos.y.roundToInt()) else animated }
                                .size(swatch)
                                .zIndex(if (dragging) 1f else 0f)
                                .semantics { contentDescription = description }
                                .pointerInput(preset.id, editMode, cols) {
                                    if (!editMode) {
                                        detectTapGestures(
                                            onTap = { viewModel.applyLightPreset(entity.entity_id, preset) },
                                            onLongPress = {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                editMode = true
                                            }
                                        )
                                    } else {
                                        detectDragGestures(
                                            onDragStart = {
                                                draggingId = preset.id
                                                val start = cell(order.indexOfFirst { it.id == preset.id })
                                                dragPos = Offset(start.x.toFloat(), start.y.toFloat())
                                            },
                                            onDragEnd = {
                                                draggingId = null
                                                if (order.map { it.id } != currentShown.map { it.id }) persist(order)
                                            },
                                            onDragCancel = { draggingId = null; order = currentShown }
                                        ) { change, amount ->
                                            change.consume()
                                            dragPos += amount
                                            val col = ((dragPos.x + swatchPx / 2) / stepPx).toInt().coerceIn(0, cols - 1)
                                            val row = ((dragPos.y + swatchPx / 2) / stepPx).toInt().coerceIn(0, rows - 1)
                                            val target = (row * cols + col).coerceIn(0, order.lastIndex)
                                            val current = order.indexOfFirst { it.id == preset.id }
                                            if (target != current && current >= 0) order = order.moved(current, target)
                                        }
                                    }
                                }
                        ) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .then(
                                        if (showing) Modifier.border(2.dp, appColors.onSurface, CircleShape).padding(4.dp)
                                        else Modifier
                                    )
                                    .clip(CircleShape)
                                    .background(preset.swatchColor())
                                    .border(1.dp, Color.Black.copy(alpha = 0.12f), CircleShape)
                            )
                            if (editMode) {
                                val removeLabel = stringResource(R.string.light_preset_delete)
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 4.dp, y = (-4).dp)
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(appColors.elevated)
                                        .border(1.dp, appColors.onMuted.copy(alpha = 0.4f), CircleShape)
                                        .clickable {
                                            val remaining = order.filterNot { it.id == preset.id }
                                            order = remaining
                                            persist(remaining)
                                        }
                                        .semantics { contentDescription = removeLabel },
                                    contentAlignment = Alignment.Center
                                ) {
                                    MdiIcon("mdi:close", tint = appColors.onSurface, size = 12.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (editMode) {
            if (order.isNotEmpty()) Text(
                stringResource(R.string.light_preset_edit_hint),
                color = appColors.onMuted,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 10.dp)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isCustom) {
                    TextButton(onClick = { viewModel.saveLightPresets(entity.entity_id, null) }) {
                        Text(stringResource(R.string.light_preset_reset))
                    }
                }
                TextButton(onClick = { editMode = false }) {
                    Text(stringResource(R.string.light_preset_done), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** The star-plus button at the bottom right of the Color and Temp tabs (as in HKI Elements). */
@Composable
fun LightPresetAddButton(
    entity: HAEntity,
    viewModel: MainViewModel,
    rgb: List<Int>?,
    kelvin: Int?,
    modifier: Modifier = Modifier
) {
    val appColors = LocalHKIAppColors.current
    val context = LocalContext.current
    val added = stringResource(R.string.light_preset_added)
    val exists = stringResource(R.string.light_preset_exists)
    val description = stringResource(R.string.light_preset_add)
    Surface(
        onClick = {
            val ok = viewModel.addLightPreset(entity, rgb, kelvin)
            Toast.makeText(context, if (ok) added else exists, Toast.LENGTH_SHORT).show()
        },
        shape = CircleShape,
        color = appColors.onSurface.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, appColors.onSurface.copy(alpha = 0.10f)),
        modifier = modifier.padding(16.dp).size(44.dp).semantics { contentDescription = description }
    ) {
        Box(contentAlignment = Alignment.Center) {
            MdiIcon("mdi:star-plus", tint = appColors.onSurface, size = 20.dp)
        }
    }
}

/** The light dialog's Color tab: the colour's name, the wheel (with its exact picker) and favourites. */
@Composable
fun LightColorTabContent(
    entity: HAEntity,
    viewModel: MainViewModel,
    rgb: List<Int>?,
    onRgbChange: (List<Int>) -> Unit,
    footer: @Composable ColumnScope.() -> Unit = {}
) {
    val appColors = LocalHKIAppColors.current
    val presetsHeight = lightPresetsHeight(entity, viewModel)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The wheel gives way on a short screen: ~100dp is for the colour's name and the footer.
        val wheelSize = (maxHeight - presetsHeight - 100.dp).coerceIn(160.dp, 280.dp)
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                colorName(rgb),
                color = appColors.onSurface.copy(alpha = 0.85f),
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.height(16.dp))
            ColorWheel(
                selectedRgb = rgb,
                onColorSelected = onRgbChange,
                onValueChangeFinished = {},
                modifier = Modifier.size(wheelSize)
            )
            LightPresetSwatches(entity, viewModel)
            footer()
        }
    }
}
