package com.jimz011apps.hki7.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import java.util.Locale

/** Flows below this many watts are left out of the Sankey chart. */
internal const val SANKEY_MIN_WATTS = 5f

/** One box in the chart. [column] 0 = sources, 1 = where the power goes, 2 = home devices. */
internal data class SankeyNode(val id: String, val column: Int, val value: Float)

internal data class SankeyLink(val from: String, val to: String, val value: Float)

internal data class SankeyFlows(val nodes: List<SankeyNode>, val links: List<SankeyLink>) {
    val isEmpty: Boolean get() = links.isEmpty()
}

/**
 * Splits the live power readings into flows, the way the power actually moves: solar feeds the
 * home first, then the battery, then the grid; a discharging battery feeds the home and then the
 * grid; the grid covers whatever the home and battery still need. The home's share is then split
 * over [devices] (id to watts, largest first), with the remainder as "other".
 *
 * [batteryW] is positive while charging and negative while discharging, as on the Energy tiles.
 */
internal fun energySankeyFlows(
    solarW: Float,
    gridImportW: Float,
    gridExportW: Float,
    batteryW: Float,
    homeW: Float,
    devices: List<Pair<String, Float>> = emptyList(),
    maxDevices: Int = 6
): SankeyFlows {
    val supply = linkedMapOf(
        "solar" to solarW.coerceAtLeast(0f),
        "battery_out" to (-batteryW).coerceAtLeast(0f),
        "grid_in" to gridImportW.coerceAtLeast(0f)
    )
    val demand = linkedMapOf(
        "home" to homeW.coerceAtLeast(0f),
        "battery_in" to batteryW.coerceAtLeast(0f),
        "grid_out" to gridExportW.coerceAtLeast(0f)
    )
    // Which sources may feed which sink (power never goes from the grid back to the grid, and the
    // battery does not charge itself).
    val allowed = mapOf(
        "home" to listOf("solar", "battery_out", "grid_in"),
        "battery_in" to listOf("solar", "grid_in"),
        "grid_out" to listOf("solar", "battery_out")
    )
    val links = mutableListOf<SankeyLink>()
    demand.forEach { (sink, need0) ->
        var need = need0
        allowed.getValue(sink).forEach { source ->
            val take = minOf(need, supply.getValue(source))
            if (take > 0f) {
                links += SankeyLink(source, sink, take)
                supply[source] = supply.getValue(source) - take
                need -= take
            }
        }
    }
    val homeIn = links.filter { it.to == "home" }.sumOf { it.value.toDouble() }.toFloat()
    if (homeIn >= SANKEY_MIN_WATTS) {
        var left = homeIn
        devices.filter { it.second >= SANKEY_MIN_WATTS }.take(maxDevices).forEach { (id, w) ->
            val share = minOf(w, left)
            if (share >= SANKEY_MIN_WATTS) {
                links += SankeyLink("home", "device:$id", share)
                left -= share
            }
        }
        if (left >= SANKEY_MIN_WATTS && links.any { it.from == "home" }) links += SankeyLink("home", "other", left)
    }
    val kept = links.filter { it.value >= SANKEY_MIN_WATTS }
    fun column(id: String) = when {
        id in supply.keys -> 0
        id.startsWith("device:") || id == "other" -> 2
        else -> 1
    }
    val ids = (kept.map { it.from } + kept.map { it.to }).distinct()
    val nodes = ids.map { id ->
        val inflow = kept.filter { it.to == id }.sumOf { it.value.toDouble() }
        val outflow = kept.filter { it.from == id }.sumOf { it.value.toDouble() }
        SankeyNode(id, column(id), maxOf(inflow, outflow).toFloat())
    }.sortedWith(compareBy({ it.column }, { order.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { -it.value }))
    return SankeyFlows(nodes, kept)
}

private val order = listOf("solar", "battery_out", "grid_in", "home", "battery_in", "grid_out")

/**
 * The live energy Sankey: sources on the left, where the power goes in the middle and, when the
 * home is drawing, its biggest consumers on the right. Band widths are proportional to watts.
 */
@Composable
internal fun EnergySankeyChart(
    flows: SankeyFlows,
    deviceNames: Map<String, String>,
    colors: Map<String, Color>,
    modifier: Modifier = Modifier
) {
    val appColors = LocalHKIAppColors.current
    if (flows.isEmpty) {
        Text(
            stringResource(R.string.energy_sankey_empty),
            style = MaterialTheme.typography.bodySmall,
            color = appColors.onMuted,
            modifier = modifier.padding(16.dp)
        )
        return
    }
    val labels = mapOf(
        "solar" to stringResource(R.string.energy_extra_solar),
        "battery_out" to stringResource(R.string.energy_extra_battery),
        "grid_in" to stringResource(R.string.energy_sankey_grid),
        "home" to stringResource(R.string.energy_extra_home),
        "battery_in" to stringResource(R.string.energy_extra_battery),
        "grid_out" to stringResource(R.string.energy_extra_exporting),
        "other" to stringResource(R.string.energy_sankey_other)
    )
    val measurer = rememberTextMeasurer()
    val labelColor = appColors.onSurface
    val valueColor = appColors.onMuted
    val columns = flows.nodes.maxOf { it.column } + 1
    Box(modifier.fillMaxWidth().height(if (columns > 2) 280.dp else 220.dp).padding(12.dp)) {
        Canvas(Modifier.fillMaxWidth().height(if (columns > 2) 256.dp else 196.dp)) {
            val nodeWidth = 10.dp.toPx()
            val gap = 10.dp.toPx()
            val labelWidth = (size.width / columns) - nodeWidth - 8.dp.toPx()
            val xs = (0 until columns).map { c ->
                if (columns == 1) 0f else c * (size.width - nodeWidth) / (columns - 1)
            }
            val byColumn = flows.nodes.groupBy { it.column }
            // One scale for every column, so a watt is the same height everywhere.
            val scale = byColumn.values.minOf { nodes ->
                val totalGap = gap * (nodes.size - 1)
                (size.height - totalGap) / nodes.sumOf { it.value.toDouble() }.toFloat().coerceAtLeast(1f)
            }
            val top = mutableMapOf<String, Float>()
            byColumn.forEach { (_, nodes) ->
                val used = nodes.sumOf { it.value.toDouble() }.toFloat() * scale + gap * (nodes.size - 1)
                var y = (size.height - used) / 2f
                nodes.forEach { top[it.id] = y; y += it.value * scale + gap }
            }
            val outOffset = mutableMapOf<String, Float>()
            val inOffset = mutableMapOf<String, Float>()
            fun colorOf(id: String) = colors[id] ?: colors[if (id.startsWith("device:")) "device" else id] ?: Color.Gray
            val nodeById = flows.nodes.associateBy { it.id }
            flows.links.sortedWith(compareBy({ order.indexOf(it.from) }, { order.indexOf(it.to) })).forEach { link ->
                val from = nodeById.getValue(link.from)
                val to = nodeById.getValue(link.to)
                val h = link.value * scale
                val y0 = top.getValue(from.id) + outOffset.getOrDefault(from.id, 0f)
                val y1 = top.getValue(to.id) + inOffset.getOrDefault(to.id, 0f)
                outOffset[from.id] = outOffset.getOrDefault(from.id, 0f) + h
                inOffset[to.id] = inOffset.getOrDefault(to.id, 0f) + h
                val x0 = xs[from.column] + nodeWidth
                val x1 = xs[to.column]
                val mid = (x0 + x1) / 2f
                val path = Path().apply {
                    moveTo(x0, y0)
                    cubicTo(mid, y0, mid, y1, x1, y1)
                    lineTo(x1, y1 + h)
                    cubicTo(mid, y1 + h, mid, y0 + h, x0, y0 + h)
                    close()
                }
                drawPath(path, colorOf(link.from).copy(alpha = 0.35f))
            }
            flows.nodes.forEach { node ->
                val x = xs[node.column]
                val y = top.getValue(node.id)
                val h = (node.value * scale).coerceAtLeast(2f)
                drawRoundRect(colorOf(node.id), Offset(x, y), Size(nodeWidth, h), CornerRadius(3.dp.toPx()))
                val name = labels[node.id] ?: deviceNames[node.id.removePrefix("device:")] ?: node.id
                val text = "$name  ${formatSankeyWatts(node.value)}"
                val layout = measurer.measure(
                    text,
                    TextStyle(fontSize = 11.sp, color = labelColor),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    constraints = Constraints(maxWidth = labelWidth.toInt().coerceAtLeast(1))
                )
                val last = node.column == columns - 1
                val tx = if (last) x - 6.dp.toPx() - layout.size.width else x + nodeWidth + 6.dp.toPx()
                val ty = (y + h / 2f - layout.size.height / 2f).coerceIn(0f, size.height - layout.size.height)
                drawText(layout, topLeft = Offset(tx, ty))
            }
        }
    }
}

internal fun formatSankeyWatts(w: Float): String =
    if (w >= 1000f) String.format(Locale.getDefault(), "%.1f kW", w / 1000f)
    else String.format(Locale.getDefault(), "%.0f W", w)
