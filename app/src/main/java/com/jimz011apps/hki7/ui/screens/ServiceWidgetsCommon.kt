package com.jimz011apps.hki7.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.ConnectedService
import com.jimz011apps.hki7.data.ConnectedServiceStore
import com.jimz011apps.hki7.data.HKIHomelabWidget
import com.jimz011apps.hki7.data.ServiceConfig
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.map
import com.jimz011apps.hki7.ui.components.LocalOpenSettingsRoute
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon

/** Settings deep link for a connected service's page. */
fun connectedServiceSettingsRoute(service: ConnectedService) = "connected_apps_${service.id}"

/** The service's settings for the active home; null until read. */
@Composable
internal fun rememberServiceConfig(service: ConnectedService): ServiceConfig? {
    val context = LocalContext.current
    val config by remember(context, service) { ConnectedServiceStore.configFlow(context, service) }.collectAsState(initial = null)
    return config
}

/** Whether [error] is a service's "a login page answered instead": its single sign-on ran out. */
internal fun isSignInError(error: String?): Boolean = error?.startsWith("A login page answered") == true

/** Opens the sign-in page of a connected app right where it is called from, and the page itself. */
internal class ServiceSignIn(val open: () -> Unit)

/**
 * The sign-in for the connected app behind [settingsRoute], or null when [error] isn't about one
 * (or its address isn't known), so the caller falls back to that app's settings.
 */
@Composable
internal fun rememberServiceSignIn(settingsRoute: String?, error: String?): ServiceSignIn? {
    val context = LocalContext.current
    var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (!open && !isSignInError(error)) return null
    val service = ConnectedService.entries.firstOrNull { connectedServiceSettingsRoute(it) == settingsRoute }
    val urlFlow = remember(context, settingsRoute) {
        when {
            service != null -> ConnectedServiceStore.configFlow(context, service).map { it.url }
            settingsRoute == com.jimz011apps.hki7.ui.components.SETTINGS_ROUTE_IMMICH -> com.jimz011apps.hki7.data.ImmichStore.configFlow(context).map { it.url }
            settingsRoute == com.jimz011apps.hki7.ui.components.SETTINGS_ROUTE_NZBHYDRA -> com.jimz011apps.hki7.data.NzbHydraStore.configFlow(context).map { it.url }
            else -> kotlinx.coroutines.flow.flowOf("")
        }
    }
    val url by urlFlow.collectAsState(initial = "")
    if (url.isBlank()) return null
    val title = when {
        service != null -> stringResource(R.string.service_sign_in, connectedServiceName(service))
        settingsRoute == com.jimz011apps.hki7.ui.components.SETTINGS_ROUTE_IMMICH -> stringResource(R.string.immich_sign_in)
        else -> stringResource(R.string.nzbhydra_sign_in)
    }
    if (open) ServiceSignInPage(url, title) { open = false }
    return ServiceSignIn { open = true }
}

/** The card a service widget shows until its connected app is set up; tapping opens its settings. */
@Composable
internal fun ServiceSetupCard(widget: HKIHomelabWidget, service: ConnectedService, title: String, isEditMode: Boolean) {
    val appColors = LocalHKIAppColors.current
    val openSettings = LocalOpenSettingsRoute.current
    val name = connectedServiceName(service)
    val message = stringResource(R.string.homelab_requires_service, name)
    HomelabCardFrame(
        widget = widget, icon = connectedServiceIcon(service), title = title,
        status = message, statusColor = appColors.onMuted,
        onClick = if (isEditMode) null else ({ openSettings?.invoke(connectedServiceSettingsRoute(service)) }),
        hero = { square -> MdiIcon(connectedServiceIcon(service), tint = appColors.onMuted, size = if (square) 48.dp else 36.dp) }
    ) {
        HomelabEmptyState(connectedServiceIcon(service), message, Modifier.weight(1f))
    }
}

/** A small square picture (poster, cover) with a fallback icon underneath. */
@Composable
internal fun ServiceThumb(url: String?, fallbackIcon: String, size: Dp, round: Boolean = false, aspect: Float = 1f) {
    val appColors = LocalHKIAppColors.current
    val shape = if (round) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(size * 0.15f)
    Box(
        Modifier.size(width = size, height = size / aspect).clip(shape).background(appColors.subtleSurface),
        contentAlignment = Alignment.Center
    ) {
        MdiIcon(fallbackIcon, tint = appColors.onMuted, size = size * 0.45f)
        if (url != null) AsyncImage(url, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    }
}

/** A filled line chart of [values] (nulls are skipped). */
@Composable
internal fun ServiceSparkline(values: List<Double?>, color: Color, modifier: Modifier) {
    val points = values.withIndex().filter { it.value != null }.map { it.index to it.value!! }
    if (points.size < 2) return
    Canvas(modifier) {
        val min = points.minOf { it.second }
        val max = points.maxOf { it.second }
        val span = (max - min).takeIf { it > 0 } ?: 1.0
        val lastIndex = (values.size - 1).coerceAtLeast(1)
        fun at(i: Int, v: Double) = Offset(size.width * i / lastIndex, (size.height * (1 - (v - min) / span * 0.85 - 0.05)).toFloat())
        val line = Path().apply {
            points.forEachIndexed { n, (i, v) -> val p = at(i, v); if (n == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(at(points.last().first, points.last().second).x, size.height)
            lineTo(at(points.first().first, points.first().second).x, size.height)
            close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.35f), Color.Transparent)))
        drawPath(line, color, style = Stroke(width = 2.dp.toPx()))
    }
}

/** One labelled row of single-choice chips for widget settings. */
@Composable
internal fun ServiceChoice(title: String, choices: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Text(title, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        choices.forEach { (key, label) ->
            FilterChip(selected = selected == key, onClick = { onSelect(key) }, label = { Text(label) })
        }
    }
}

/** The "Show" chips every service widget starts its settings with. */
@Composable
internal fun ServiceDisplayChoice(subtitle: String, choices: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    com.jimz011apps.hki7.ui.components.SettingsSubcategory(stringResource(R.string.homelab_display_title), subtitle)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        choices.forEach { (key, label) ->
            FilterChip(selected = selected == key, onClick = { onSelect(key) }, label = { Text(label) })
        }
    }
}

@Composable
internal fun ServiceStatusDot(color: Color) {
    Box(Modifier.size(8.dp).background(color, androidx.compose.foundation.shape.CircleShape))
}

internal val ServiceGreen = Color(0xFF34C759)
internal val ServiceAmber = Color(0xFFFF9F0A)
internal val ServiceRed = Color(0xFFFF453A)
