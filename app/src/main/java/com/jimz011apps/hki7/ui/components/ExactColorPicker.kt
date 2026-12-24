package com.jimz011apps.hki7.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlin.math.roundToInt

/** Hue 0–360, saturation and value 0–1. */
internal data class Hsv(val h: Float, val s: Float, val v: Float) {
    fun toRgb(): List<Int> {
        val c = Color.hsv(h.coerceIn(0f, 359.999f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f))
        return listOf((c.red * 255f).roundToInt(), (c.green * 255f).roundToInt(), (c.blue * 255f).roundToInt())
    }

    companion object {
        fun fromRgb(rgb: List<Int>?): Hsv {
            if (rgb == null || rgb.size < 3) return Hsv(0f, 0f, 1f)
            val out = FloatArray(3)
            android.graphics.Color.RGBToHSV(rgb[0].coerceIn(0, 255), rgb[1].coerceIn(0, 255), rgb[2].coerceIn(0, 255), out)
            return Hsv(out[0], out[1], out[2])
        }
    }
}

internal fun rgbToHexString(rgb: List<Int>): String =
    "#%02X%02X%02X".format(rgb[0].coerceIn(0, 255), rgb[1].coerceIn(0, 255), rgb[2].coerceIn(0, 255))

/** Parses `#RGB`, `#RRGGBB` (the `#` optional) into RGB, or null. */
internal fun parseHexRgb(text: String): List<Int>? {
    val raw = text.trim().removePrefix("#")
    val full = when (raw.length) {
        3 -> raw.map { "$it$it" }.joinToString("")
        6 -> raw
        else -> return null
    }
    val value = full.toIntOrNull(16) ?: return null
    return listOf((value shr 16) and 0xFF, (value shr 8) and 0xFF, value and 0xFF)
}

private enum class ColorFieldMode { Rgb, Hex, Hsv }

/**
 * The eyedropper button next to a colour wheel. It opens a popover like a browser's colour input:
 * a saturation/value square, a hue bar, a swatch and editable R/G/B fields (switchable to HEX and
 * HSV). [onColorChange] fires while dragging or typing, [onFinished] once a change is complete,
 * the same contract as [ColorWheel].
 */
@Composable
fun ExactColorPickerButton(
    rgb: List<Int>?,
    onColorChange: (List<Int>) -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val appColors = LocalHKIAppColors.current
    var open by remember { mutableStateOf(false) }
    val description = stringResource(R.string.color_picker_open)
    Box(modifier) {
        Surface(
            onClick = { open = !open },
            shape = CircleShape,
            color = appColors.onSurface.copy(alpha = 0.08f),
            border = BorderStroke(1.dp, appColors.onSurface.copy(alpha = 0.10f)),
            modifier = Modifier.size(44.dp).semantics { contentDescription = description }
        ) {
            Box(contentAlignment = Alignment.Center) {
                MdiIcon("mdi:eyedropper", tint = appColors.onSurface, size = 20.dp)
            }
        }
        if (open) {
            val marginPx = with(LocalDensity.current) { 8.dp.roundToPx() }
            Popup(
                popupPositionProvider = remember(marginPx) { BelowAnchorPositionProvider(marginPx) },
                onDismissRequest = { open = false },
                properties = PopupProperties(focusable = true)
            ) {
                ExactColorPickerPanel(initialRgb = rgb, onColorChange = onColorChange, onFinished = onFinished)
            }
        }
    }
}

/** Below the anchor, starting at its left edge, kept inside the window (above it when no room). */
private class BelowAnchorPositionProvider(private val marginPx: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
        val x = anchorBounds.left.coerceIn(marginPx, maxX)
        var y = anchorBounds.bottom + marginPx / 2
        if (y + popupContentSize.height > windowSize.height - marginPx) {
            y = (anchorBounds.top - popupContentSize.height - marginPx / 2)
                .coerceAtLeast(marginPx)
                .coerceAtMost((windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(0))
        }
        return IntOffset(x, y)
    }
}

@Composable
private fun ExactColorPickerPanel(
    initialRgb: List<Int>?,
    onColorChange: (List<Int>) -> Unit,
    onFinished: () -> Unit
) {
    val appColors = LocalHKIAppColors.current
    var hsv by remember { mutableStateOf(Hsv.fromRgb(initialRgb)) }
    var mode by remember { mutableStateOf(ColorFieldMode.Rgb) }
    // Bumped whenever the colour changes from the square or bar, so the text fields re-sync.
    var revision by remember { mutableIntStateOf(0) }
    val currentOnChange by rememberUpdatedState(onColorChange)
    val currentOnFinished by rememberUpdatedState(onFinished)

    fun emit(next: Hsv, finished: Boolean, fromField: Boolean = false) {
        hsv = next
        if (!fromField) revision++
        currentOnChange(next.toRgb())
        if (finished) currentOnFinished()
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = appColors.elevated,
        border = BorderStroke(1.dp, appColors.onMuted.copy(alpha = 0.25f)),
        shadowElevation = 8.dp,
        modifier = Modifier.width(272.dp)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SaturationValueSquare(
                hsv = hsv,
                onChange = { s, v, finished -> emit(hsv.copy(s = s, v = v), finished) },
                onFinished = { currentOnFinished() }
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.hsv(hsv.h.coerceIn(0f, 359.999f), hsv.s, hsv.v))
                        .border(1.dp, appColors.onMuted.copy(alpha = 0.3f), CircleShape)
                )
                HueBar(
                    hue = hsv.h,
                    onChange = { h, finished -> emit(hsv.copy(h = h), finished) },
                    onFinished = { currentOnFinished() },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    key(mode, revision) {
                        when (mode) {
                            ColorFieldMode.Rgb -> {
                                val rgb = hsv.toRgb()
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(R.string.color_picker_r, R.string.color_picker_g, R.string.color_picker_b).forEachIndexed { i, label ->
                                        NumberField(
                                            value = rgb[i],
                                            range = 0..255,
                                            label = stringResource(label),
                                            modifier = Modifier.weight(1f)
                                        ) { n ->
                                            val next = hsv.toRgb().toMutableList().also { it[i] = n }
                                            val parsed = Hsv.fromRgb(next)
                                            // Keep the hue when the colour turns grey, so the bar doesn't jump to red.
                                            emit(if (parsed.s == 0f) parsed.copy(h = hsv.h) else parsed, finished = true, fromField = true)
                                        }
                                    }
                                }
                            }
                            ColorFieldMode.Hex -> HexField(rgb = hsv.toRgb()) { parsed ->
                                val next = Hsv.fromRgb(parsed)
                                emit(if (next.s == 0f) next.copy(h = hsv.h) else next, finished = true, fromField = true)
                            }
                            ColorFieldMode.Hsv -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                NumberField(hsv.h.roundToInt().coerceIn(0, 360), 0..360, stringResource(R.string.color_picker_h), Modifier.weight(1f)) {
                                    emit(hsv.copy(h = (it % 360).toFloat()), finished = true, fromField = true)
                                }
                                NumberField((hsv.s * 100).roundToInt(), 0..100, stringResource(R.string.color_picker_s), Modifier.weight(1f)) {
                                    emit(hsv.copy(s = it / 100f), finished = true, fromField = true)
                                }
                                NumberField((hsv.v * 100).roundToInt(), 0..100, stringResource(R.string.color_picker_v), Modifier.weight(1f)) {
                                    emit(hsv.copy(v = it / 100f), finished = true, fromField = true)
                                }
                            }
                        }
                    }
                }
                val modeDescription = stringResource(R.string.color_picker_mode)
                Box(
                    Modifier
                        .size(width = 28.dp, height = 40.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            mode = ColorFieldMode.entries[(mode.ordinal + 1) % ColorFieldMode.entries.size]
                        }
                        .semantics { contentDescription = modeDescription },
                    contentAlignment = Alignment.Center
                ) {
                    MdiIcon("mdi:unfold-more-horizontal", tint = appColors.onMuted, size = 18.dp)
                }
            }
        }
    }
}

@Composable
private fun SaturationValueSquare(hsv: Hsv, onChange: (Float, Float, Boolean) -> Unit, onFinished: () -> Unit) {
    val currentOnChange by rememberUpdatedState(onChange)
    val currentOnFinished by rememberUpdatedState(onFinished)
    val hueColor = Color.hsv(hsv.h.coerceIn(0f, 359.999f), 1f, 1f)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(150.dp)
            .clip(RoundedCornerShape(6.dp))
            .pointerInput(Unit) {
                fun at(o: Offset) = (o.x / size.width).coerceIn(0f, 1f) to (1f - o.y / size.height).coerceIn(0f, 1f)
                detectDragGestures(
                    onDragStart = { o -> val (s, v) = at(o); currentOnChange(s, v, false) },
                    onDragEnd = { currentOnFinished() },
                ) { change, _ ->
                    change.consume()
                    val (s, v) = at(change.position)
                    currentOnChange(s, v, false)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { o ->
                    currentOnChange((o.x / size.width).coerceIn(0f, 1f), (1f - o.y / size.height).coerceIn(0f, 1f), true)
                }
            }
    ) {
        drawRect(hueColor)
        drawRect(Brush.horizontalGradient(listOf(Color.White, Color.White.copy(alpha = 0f))))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        val center = Offset(hsv.s * size.width, (1f - hsv.v) * size.height)
        drawCircle(Color.White, radius = 8.dp.toPx(), center = center, style = Stroke(2.5.dp.toPx()))
        drawCircle(Color.Black.copy(alpha = 0.35f), radius = 9.5.dp.toPx(), center = center, style = Stroke(1.dp.toPx()))
    }
}

@Composable
private fun HueBar(hue: Float, onChange: (Float, Boolean) -> Unit, onFinished: () -> Unit, modifier: Modifier = Modifier) {
    val currentOnChange by rememberUpdatedState(onChange)
    val currentOnFinished by rememberUpdatedState(onFinished)
    Canvas(
        modifier
            .height(16.dp)
            .pointerInput(Unit) {
                fun at(o: Offset) = (o.x / size.width).coerceIn(0f, 1f) * 359.9f
                detectDragGestures(
                    onDragStart = { o -> currentOnChange(at(o), false) },
                    onDragEnd = { currentOnFinished() },
                ) { change, _ ->
                    change.consume()
                    currentOnChange(at(change.position), false)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { o -> currentOnChange((o.x / size.width).coerceIn(0f, 1f) * 359.9f, true) }
            }
    ) {
        val r = size.height / 2
        drawRoundRect(
            Brush.horizontalGradient(List(13) { Color.hsv((it * 30f).coerceAtMost(359.9f), 1f, 1f) }),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r)
        )
        val x = (hue / 360f).coerceIn(0f, 1f) * size.width
        val cx = x.coerceIn(r, size.width - r)
        drawCircle(Color.hsv(hue.coerceIn(0f, 359.999f), 1f, 1f), radius = r + 2.dp.toPx(), center = Offset(cx, r))
        drawCircle(Color.White, radius = r + 2.dp.toPx(), center = Offset(cx, r), style = Stroke(2.5.dp.toPx()))
    }
}

@Composable
private fun pickerFieldModifier(): Modifier {
    val appColors = LocalHKIAppColors.current
    return Modifier
        .height(40.dp)
        .border(1.dp, appColors.onMuted.copy(alpha = 0.4f), RoundedCornerShape(4.dp))
        .padding(horizontal = 4.dp)
}

@Composable
private fun NumberField(
    value: Int,
    range: IntRange,
    label: String,
    modifier: Modifier = Modifier,
    onValue: (Int) -> Unit
) {
    val appColors = LocalHKIAppColors.current
    val focus = LocalFocusManager.current
    var text by remember { mutableStateOf(value.toString()) }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(pickerFieldModifier().fillMaxWidth(), contentAlignment = Alignment.Center) {
            BasicTextField(
                state = rememberSyncedTextFieldState(text) { raw ->
                    val digits = raw.filter(Char::isDigit).take(3)
                    text = digits
                    digits.toIntOrNull()?.takeIf { it in range }?.let(onValue)
                },
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = TextStyle(color = appColors.onSurface, fontSize = 14.sp, textAlign = TextAlign.Center),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                onKeyboardAction = { focus.clearFocus() },
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun HexField(rgb: List<Int>, onValue: (List<Int>) -> Unit) {
    val appColors = LocalHKIAppColors.current
    val focus = LocalFocusManager.current
    var text by remember { mutableStateOf(rgbToHexString(rgb)) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(pickerFieldModifier().fillMaxWidth(), contentAlignment = Alignment.Center) {
            BasicTextField(
                state = rememberSyncedTextFieldState(text) { raw ->
                    val cleaned = raw.uppercase().filter { it == '#' || it in '0'..'9' || it in 'A'..'F' }.take(7)
                    text = cleaned
                    if (cleaned.removePrefix("#").length == 6) parseHexRgb(cleaned)?.let(onValue)
                },
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = TextStyle(color = appColors.onSurface, fontSize = 14.sp, textAlign = TextAlign.Center),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    capitalization = KeyboardCapitalization.Characters,
                    imeAction = ImeAction.Done,
                    autoCorrectEnabled = false
                ),
                onKeyboardAction = {
                    parseHexRgb(text)?.let(onValue)
                    focus.clearFocus()
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.color_picker_hex), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
    }
}
