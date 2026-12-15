package com.jimz011apps.hki7.ui.components

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.data.HKIBatteryCardWidget
import com.jimz011apps.hki7.data.HKICalendarWidget
import com.jimz011apps.hki7.data.HKIClimateCardWidget
import com.jimz011apps.hki7.data.HKIClockWidget
import com.jimz011apps.hki7.data.HKIF1Widget
import com.jimz011apps.hki7.data.HKIFindDevicesWidget
import com.jimz011apps.hki7.data.HKIHomelabWidget
import com.jimz011apps.hki7.data.HKIMarkdownWidget
import com.jimz011apps.hki7.data.HKIMediaPlayerWidget
import com.jimz011apps.hki7.data.HKIParcelsWidget
import com.jimz011apps.hki7.data.HKIRoomWidget
import com.jimz011apps.hki7.data.HKISensorGraphWidget
import com.jimz011apps.hki7.data.HKISingleEntityWidget
import com.jimz011apps.hki7.data.HKITodoWidget
import com.jimz011apps.hki7.data.HKIWasteCollectionWidget
import com.jimz011apps.hki7.data.resolvedButtonLayout

/** Width / height of the "standard" widget shape. */
const val STANDARD_WIDGET_RATIO = 16f / 9f

/** The narrowest and flattest a standard card may become to match its row. Past these the content
 *  no longer fits the card, so the widget keeps its own shape. */
private const val MIN_MATCHED_RATIO = 0.75f
private const val MAX_MATCHED_RATIO = 2.6f
private val MIN_MATCHED_HEIGHT = 140.dp

/** Height the dashboard gives the current widget so it lines up with its row, or null to keep the
 *  widget's own shape. */
val LocalWidgetRowHeight = compositionLocalOf<Dp?> { null }

/** The size of a standard (non-square) card: [ratio], unless its dashboard row sets the height. */
@Composable
fun Modifier.standardWidgetShape(ratio: Float = STANDARD_WIDGET_RATIO): Modifier {
    val rowHeight = LocalWidgetRowHeight.current
    return if (rowHeight != null) height(rowHeight) else aspectRatio(ratio)
}

/** One widget in the dashboard grid. [ratio] is null when its content decides its height. */
internal data class WidgetRowItem(val id: String, val span: Int, val ratio: Float?)

/**
 * The shape [widget] draws at, or null when its height does not follow from its width (stacks,
 * graphs, text, fixed-height buttons).
 */
private fun widgetRatio(widget: HKIRoomWidget): Float? {
    fun shaped(isSquare: Boolean) = if (isSquare) 1f else STANDARD_WIDGET_RATIO
    fun squareOnly(isSquare: Boolean) = if (isSquare) 1f else null
    return when (widget) {
        is HKISingleEntityWidget -> when (widget.kind) {
            "camera", "vacuum" -> if (widget.isSquare) 1f else widget.cameraAspectRatio
            else -> squareOnly(resolvedButtonLayout(widget).shape == "square")
        }
        is HKIMediaPlayerWidget -> shaped(widget.isSquare)
        is HKIClockWidget -> shaped(widget.isSquare)
        is HKICalendarWidget -> shaped(widget.isSquare)
        is HKIWasteCollectionWidget -> shaped(widget.isSquare)
        is HKIFindDevicesWidget -> shaped(widget.isSquare)
        is HKIF1Widget -> shaped(widget.isSquare)
        is HKIHomelabWidget -> shaped(widget.isSquare)
        is HKIBatteryCardWidget -> shaped(widget.isSquare)
        is HKIParcelsWidget -> shaped(widget.isSquare)
        is HKITodoWidget -> shaped(widget.isSquare)
        is HKISensorGraphWidget -> squareOnly(widget.isSquare)
        is HKIMarkdownWidget -> squareOnly(widget.isSquare)
        is HKIClimateCardWidget -> squareOnly(widget.isSquare && widget.cardKey == "dial")
        else -> null
    }
}

/**
 * Heights that make the standard cards of each dashboard row line up, by widget id.
 *
 * Only for layouts with more than one full-width column: there a full-width 16:9 card sits beside
 * half-width squares and is a little taller than they are. On a phone a full-width card has its
 * row to itself.
 */
fun dashboardRowHeights(
    widgets: List<HKIRoomWidget>,
    span: (HKIRoomWidget) -> Int,
    columnCount: Int,
    gridColumns: Int,
    gridWidth: Dp,
    spacing: Dp
): Map<String, Dp> {
    if (columnCount <= 1) return emptyMap()
    return matchedRowHeights(
        widgets.map { WidgetRowItem(it.id, span(it), widgetRatio(it)) },
        gridColumns, gridWidth, spacing
    )
}

/**
 * Squares always stay square and set the height of their row; without one, the tallest standard
 * card does. Rows are filled the way LazyVerticalGrid fills them.
 */
internal fun matchedRowHeights(
    items: List<WidgetRowItem>,
    gridColumns: Int,
    gridWidth: Dp,
    spacing: Dp
): Map<String, Dp> {
    val cell = (gridWidth - spacing * (gridColumns - 1)) / gridColumns
    fun width(item: WidgetRowItem): Dp = cell * item.span + spacing * (item.span - 1)

    val rows = mutableListOf<MutableList<WidgetRowItem>>()
    var used = gridColumns
    items.forEach { item ->
        if (used + item.span > gridColumns) {
            rows += mutableListOf<WidgetRowItem>()
            used = 0
        }
        rows.last() += item
        used += item.span
    }

    val heights = mutableMapOf<String, Dp>()
    rows.forEach { row ->
        val shaped = row.filter { it.ratio != null }
        if (shaped.size < 2) return@forEach
        val (squares, standards) = shaped.partition { it.ratio == 1f }
        val target = squares.maxOfOrNull { width(it) }
            ?: standards.maxOf { width(it) / it.ratio!! }
        standards.forEach { item ->
            val natural = width(item) / item.ratio!!
            val fits = width(item) / target in MIN_MATCHED_RATIO..MAX_MATCHED_RATIO
            if (fits && (target >= natural || target >= MIN_MATCHED_HEIGHT)) heights[item.id] = target
        }
    }
    return heights
}
