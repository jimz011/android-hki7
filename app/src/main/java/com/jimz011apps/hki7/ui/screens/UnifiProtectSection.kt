package com.jimz011apps.hki7.ui.screens

import com.jimz011apps.hki7.ui.components.HKIStandardSlider
import kotlin.time.Duration.Companion.milliseconds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.HAMediaBrowseItem
import com.jimz011apps.hki7.data.ProtectDevice
import com.jimz011apps.hki7.data.ProtectDeviceKind
import com.jimz011apps.hki7.data.ProtectEvent
import com.jimz011apps.hki7.data.UnifiProductCatalog
import com.jimz011apps.hki7.data.attrString
import com.jimz011apps.hki7.data.isUnavailable
import com.jimz011apps.hki7.data.numberValue
import com.jimz011apps.hki7.data.unit
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.localizedStateLabel
import com.jimz011apps.hki7.ui.components.buildCameraRefreshModel
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.components.resolveEntityCameraUrl
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import com.jimz011apps.hki7.ui.components.ModernAlertDialog as AlertDialog

private val DetectionRed = Color(0xFFFF453A)

internal fun protectKindIcon(kind: ProtectDeviceKind) = when (kind) {
    ProtectDeviceKind.CAMERA -> "mdi:cctv"
    ProtectDeviceKind.DOORBELL -> "mdi:doorbell-video"
    ProtectDeviceKind.LIGHT -> "mdi:outdoor-lamp"
    ProtectDeviceKind.SENSOR -> "mdi:motion-sensor"
    ProtectDeviceKind.CHIME -> "mdi:bell-ring"
    ProtectDeviceKind.VIEWER -> "mdi:monitor"
    ProtectDeviceKind.LOCK -> "mdi:lock"
    ProtectDeviceKind.NVR -> "mdi:nas"
    ProtectDeviceKind.OTHER -> "mdi:shield-home"
}

@Composable
private fun protectKindLabel(kind: ProtectDeviceKind) = stringResource(
    when (kind) {
        ProtectDeviceKind.CAMERA -> R.string.protect_kind_camera
        ProtectDeviceKind.DOORBELL -> R.string.protect_kind_doorbell
        ProtectDeviceKind.LIGHT -> R.string.protect_kind_light
        ProtectDeviceKind.SENSOR -> R.string.protect_kind_sensor
        ProtectDeviceKind.CHIME -> R.string.protect_kind_chime
        ProtectDeviceKind.VIEWER -> R.string.protect_kind_viewer
        ProtectDeviceKind.LOCK -> R.string.protect_kind_lock
        ProtectDeviceKind.NVR -> R.string.protect_kind_nvr
        ProtectDeviceKind.OTHER -> R.string.protect_kind_other
    }
)

/** Entity names repeat the device name ("Voordeur Person detected"); the device is already the heading. */
internal fun protectShortName(entity: HAEntity?, entityId: String, deviceName: String): String {
    val full = entity?.friendlyName ?: entityId.substringAfter('.').replace('_', ' ')
    val trimmed = if (full.startsWith(deviceName, ignoreCase = true)) full.substring(deviceName.length).trim() else full
    return trimmed.ifBlank { full }.replaceFirstChar { it.titlecase(Locale.getDefault()) }
}

@Composable
private fun protectProductImage(device: ProtectDevice): String? {
    val catalog = LocalUnifiCatalog.current
    val model = device.model ?: return null
    return (catalog[UnifiProductCatalog.normalize(model)] ?: catalog[UnifiProductCatalog.normalize("UVC $model")])?.imageUrl
}

/** A camera's snapshot, refreshed every [refreshSeconds] while shown. */
@Composable
private fun ProtectSnapshot(camera: HAEntity?, viewModel: MainViewModel, refreshSeconds: Int, modifier: Modifier) {
    val currentUrl by viewModel.currentUrl.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(camera?.entity_id, refreshSeconds) {
        while (true) { delay((refreshSeconds * 1000L).milliseconds); tick++ }
    }
    val url = buildCameraRefreshModel(resolveEntityCameraUrl(camera, currentUrl, preferLive = false), refreshSeconds, tick)
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        if (url != null && camera?.isUnavailable != true) {
            AsyncImage(url, camera?.friendlyName, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            MdiIcon("mdi:cctv-off", tint = Color.White.copy(alpha = 0.5f), size = 32.dp)
        }
    }
}

private fun detectionActive(device: ProtectDevice, states: UnifiStates) =
    device.detectionIds.filter { states[it]?.state == "on" }

/** Camera tile: the snapshot with the name over it and a red dot while something is detected. */
@Composable
internal fun ProtectCameraCard(device: ProtectDevice, states: UnifiStates, viewModel: MainViewModel, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val active = detectionActive(device, states)
    Surface(modifier = modifier.clip(itemCornerShape()).clickable(onClick = onClick), shape = itemCornerShape(), color = Color.Black) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            ProtectSnapshot(states[device.cameraId], viewModel, 15, Modifier.fillMaxSize())
            Row(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MdiIcon(protectKindIcon(device.kind), tint = Color.White, size = 14.dp)
                Text(device.name, color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (active.isNotEmpty()) Box(Modifier.size(8.dp).clip(CircleShape).background(DetectionRed))
            }
        }
    }
}

/** Non-camera Protect device (light, sensor, chime, NVR …) as a list row. */
@Composable
internal fun ProtectDeviceRow(device: ProtectDevice, states: UnifiStates, onClick: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    val image = protectProductImage(device)
    val active = detectionActive(device, states)
    HomelabRow(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (image != null) AsyncImage(image, device.name, Modifier.size(40.dp), contentScale = ContentScale.Fit)
            else HomelabIconBadge(protectKindIcon(device.kind), MaterialTheme.colorScheme.primary, 40.dp)
            Column(Modifier.weight(1f)) {
                Text(device.name, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(protectKindLabel(device.kind), device.model).joinToString(" · "),
                    color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            if (active.isNotEmpty()) HomelabStatusChip(stringResource(R.string.protect_detected), DetectionRed)
        }
    }
}

/**
 * A Protect device the way the phone app shows it: live view on top, then its controls, the
 * recent events (detections and doorbell rings from HA's history) and device details.
 */
@Composable
internal fun ProtectDeviceDialog(
    device: ProtectDevice,
    states: UnifiStates,
    viewModel: MainViewModel,
    actions: HomelabActions,
    /** The way to the neighbouring cameras, when it was opened from a stack of them. */
    onPrevious: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val appColors = LocalHKIAppColors.current
    val currentUrl by viewModel.currentUrl.collectAsState()
    val accessToken by viewModel.accessToken.collectAsState()
    val camera = states[device.cameraId]
    val liveUrl = resolveEntityCameraUrl(camera, currentUrl, preferLive = true)
    var tab by remember(device.deviceId) { mutableStateOf(if (device.isCamera) "live" else "controls") }
    val fullscreen = com.jimz011apps.hki7.ui.components.rememberCameraFullscreen(device.name, liveUrl, accessToken, onPrevious, onNext)
    val tabs = buildList {
        if (device.isCamera) add("live" to stringResource(R.string.protect_tab_live))
        add("controls" to stringResource(R.string.protect_tab_controls))
        if (device.detectionIds.isNotEmpty() || device.eventIds.isNotEmpty()) add("events" to stringResource(R.string.protect_tab_events))
        add("info" to stringResource(R.string.protect_tab_info))
    }
    // Never two streams of one camera: the dialog makes way while the picture is full screen.
    if (fullscreen.isOpen) return
    HomelabDialog(
        title = device.name,
        icon = protectKindIcon(device.kind),
        headerTrailing = if (onPrevious == null && onNext == null) null else ({
            Row {
                onPrevious?.let { IconButton(onClick = it) { MdiIcon("mdi:chevron-left", tint = appColors.onSurface, size = 24.dp) } }
                onNext?.let { IconButton(onClick = it) { MdiIcon("mdi:chevron-right", tint = appColors.onSurface, size = 24.dp) } }
            }
        }),
        tabs = tabs, selected = tab, onSelect = { tab = it }, onDismiss = onDismiss
    ) {
        when (tab) {
            "live" -> {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
                    if (camera != null && !camera.isUnavailable) {
                        com.jimz011apps.hki7.ui.components.LiveCameraView(device.name, liveUrl, accessToken, onFullscreen = fullscreen.open)
                    } else {
                        MdiIcon("mdi:cctv-off", tint = Color.White.copy(alpha = 0.5f), size = 32.dp, modifier = Modifier.align(Alignment.Center))
                    }
                    Surface(Modifier.align(Alignment.TopStart).padding(8.dp), shape = RoundedCornerShape(6.dp), color = DetectionRed) {
                        Text(stringResource(R.string.cr_live), color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
                val detections = device.detectionIds
                if (detections.isNotEmpty()) {
                    HomelabRow {
                        detections.forEach { id ->
                            val e = states[id]
                            val on = e?.state == "on"
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(if (on) DetectionRed else appColors.onMuted.copy(alpha = 0.4f)))
                                Text(protectShortName(e, id, device.name), color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                Text(stringResource(if (on) R.string.protect_detected else R.string.protect_clear), color = if (on) DetectionRed else appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                // Quick controls under the live view, like the Protect app's toolbar.
                val quick = device.controlIds.filter { it.startsWith("switch.") || it.startsWith("light.") || it.startsWith("siren.") }.take(4)
                if (quick.isNotEmpty()) HomelabRow { quick.forEach { ProtectControl(it, states[it], device.name, actions) } }
            }
            "controls" -> {
                if (device.controlIds.isEmpty()) HomelabEmptyState("mdi:tune-variant", stringResource(R.string.protect_controls_none))
                else HomelabRow { device.controlIds.forEach { ProtectControl(it, states[it], device.name, actions) } }
            }
            "events" -> ProtectEventList(device, states, viewModel)
            "info" -> {
                val image = protectProductImage(device)
                if (image != null) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        AsyncImage(image, device.name, Modifier.size(140.dp), contentScale = ContentScale.Fit)
                    }
                }
                Text(
                    listOfNotNull(protectKindLabel(device.kind), device.model, device.firmware?.let { "v$it" }).joinToString(" · "),
                    color = appColors.onMuted, style = MaterialTheme.typography.bodySmall
                )
                if (device.sensorIds.isNotEmpty()) {
                    HomelabRow {
                        device.sensorIds.forEach { id ->
                            val e = states[id]
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(protectShortName(e, id, device.name), color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(protectValue(e), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The Protect camera or doorbell [entity] belongs to, showing that entity's picture; null for any other camera. */
@Composable
internal fun rememberProtectCamera(entity: HAEntity?, viewModel: MainViewModel): ProtectDevice? {
    val registry by viewModel.entityRegistry.collectAsState()
    val devices by viewModel.deviceRegistry.collectAsState()
    val id = entity?.entity_id
    val entries = remember(registry, id) {
        val own = registry.firstOrNull { it.entity_id == id && it.platform == com.jimz011apps.hki7.data.HomelabPlatform.UNIFI_PROTECT }
        if (own?.device_id == null) emptyList() else registry.filter { it.device_id == own.device_id }
    }
    LaunchedEffect(entries.isEmpty(), devices.isEmpty()) { if (entries.isNotEmpty() && devices.isEmpty()) viewModel.fetchRegistries() }
    return remember(entries, devices) {
        if (entries.isEmpty()) return@remember null
        val states = viewModel.entitiesForNow(entries.map { it.entity_id }).associateBy { it.entity_id }
        com.jimz011apps.hki7.data.buildProtectModel(entries, devices, states).cameras.firstOrNull()?.copy(cameraId = id)
    }
}

/** [ProtectDeviceDialog] for use outside the UniFi page: a Protect camera looks the same wherever it is opened. */
@Composable
internal fun ProtectCameraDialog(device: ProtectDevice, viewModel: MainViewModel, onPrevious: (() -> Unit)?, onNext: (() -> Unit)?, onDismiss: () -> Unit) {
    val ids = device.entityIds
    val entities by remember(viewModel, ids) { viewModel.entitiesFor(ids) }.collectAsState()
    val states = remember(entities) { UnifiStates(entities.associateBy { it.entity_id }) }
    val actions = rememberHomelabActions(viewModel)
    androidx.compose.runtime.CompositionLocalProvider(LocalUnifiCatalog provides rememberUnifiCatalog()) {
        ProtectDeviceDialog(device, states, viewModel, actions, onPrevious, onNext, onDismiss)
    }
}

private fun protectValue(e: HAEntity?): String {
    if (e == null) return "—"
    val n = e.numberValue
    return if (n != null) String.format(Locale.getDefault(), if (n % 1.0 == 0.0) "%.0f" else "%.1f", n) + (e.unit?.let { " $it" } ?: "")
    else e.state.replace('_', ' ')
}

/** One Protect control, rendered by its domain. */
@Composable
internal fun ProtectControl(id: String, entity: HAEntity?, deviceName: String, actions: HomelabActions) {
    val appColors = LocalHKIAppColors.current
    val domain = id.substringBefore('.')
    val title = protectShortName(entity, id, deviceName)
    val enabled = entity != null && !entity.isUnavailable
    when (domain) {
        "switch", "light", "siren" -> HomelabSwitchRow(
            title = title, subtitle = null,
            icon = entity?.attrString("icon") ?: if (domain == "light") "mdi:lightbulb" else "mdi:toggle-switch",
            checked = entity?.state == "on", enabled = enabled
        ) { actions.setSwitch(id, it) }
        "lock" -> {
            val locked = entity?.state == "locked"
            HomelabSwitchRow(title = title, subtitle = entity?.state, icon = if (locked) "mdi:lock" else "mdi:lock-open-variant", checked = locked, enabled = enabled) {
                actions.call("lock", if (it) "lock" else "unlock", buildJsonObject { put("entity_id", id) })
            }
        }
        "select" -> {
            val options = (entity?.attributes?.get("options") as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
            var open by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().clickable(enabled = enabled && options.isNotEmpty()) { open = true }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomelabIconBadge("mdi:form-dropdown", appColors.onMuted, 30.dp)
                Column(Modifier.weight(1f)) {
                    Text(title, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(entity?.state ?: "—", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                }
                Box {
                    MdiIcon("mdi:chevron-down", tint = appColors.onMuted, size = 20.dp)
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        options.forEach { option ->
                            DropdownMenuItem(text = { Text(option) }, onClick = {
                                open = false
                                actions.call("select", "select_option", buildJsonObject { put("entity_id", id); put("option", option) })
                            })
                        }
                    }
                }
            }
        }
        "number" -> {
            val min = entity?.attributes?.get("min")?.jsonPrimitive?.doubleOrNull ?: 0.0
            val max = entity?.attributes?.get("max")?.jsonPrimitive?.doubleOrNull ?: 100.0
            val step = entity?.attributes?.get("step")?.jsonPrimitive?.doubleOrNull ?: 1.0
            val current = entity?.numberValue ?: min
            var value by remember(id, current) { mutableFloatStateOf(current.toFloat()) }
            Column(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(String.format(LocalConfiguration.current.locales[0], if (step % 1.0 == 0.0) "%.0f" else "%.1f", value) + (entity?.unit?.let { " $it" } ?: ""), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                }
                val steps = if (max > min && step > 0) (((max - min) / step).toInt() - 1).coerceIn(0, 200) else 0
                HKIStandardSlider(
                    value = value.coerceIn(min.toFloat(), max.toFloat()),
                    onValueChange = { value = it },
                    onValueChangeFinished = { actions.setNumber(id, value.toDouble()) },
                    valueRange = min.toFloat()..max.toFloat().coerceAtLeast(min.toFloat() + 0.001f),
                    steps = if (steps > 100) 0 else steps,
                    enabled = enabled
                )
            }
        }
        "button" -> {
            var confirm by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomelabIconBadge("mdi:gesture-tap-button", appColors.onMuted, 30.dp)
                Text(title, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                OutlinedButton(onClick = { confirm = true }, enabled = enabled) { Text(stringResource(R.string.protect_press)) }
            }
            if (confirm) {
                AlertDialog(
                    onDismissRequest = { confirm = false },
                    title = { Text(stringResource(R.string.protect_confirm_press, title)) },
                    confirmButton = { Button(onClick = { confirm = false; actions.press(id) }) { Text(stringResource(R.string.protect_press)) } },
                    dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.ui_cancel_77dfd21)) } }
                )
            }
        }
        else -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val firedAt = if (domain == "event") parseInstant(entity?.state) else null
            Text(
                when {
                    firedAt != null -> DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(firedAt))
                    domain == "binary_sensor" && entity != null -> entity.localizedStateLabel()
                    else -> protectValue(entity)
                }, color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun parseInstant(value: String?): Long? = value?.let {
    runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
}

/**
 * The last 24 hours of detections and rings, newest first: each time a detection sensor turned
 * on (with how long it lasted) and each time an event entity fired.
 */
/**
 * The camera's recent events from the Protect integration's media source, the same list HA's
 * Media panel shows: each with its snapshot and a playable clip. Null when the media source is
 * unavailable or has no folder for this camera, so the caller can fall back to history.
 *
 * Folders: root → (console, when there are several) → camera → event type → "Last 24 hours" → events.
 * The camera folder is found by its title, which is Protect's own camera name.
 */
private suspend fun loadProtectMediaEvents(viewModel: MainViewModel, names: List<String>): List<HAMediaBrowseItem>? {
    val wanted = names.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.toSet()
    val root = runCatching { viewModel.browseMediaSource("media-source://unifiprotect") }.getOrNull() ?: return null
    var level = listOf(root)
    var camera: HAMediaBrowseItem? = null
    for (depth in 0..2) {
        camera = level.flatMap { it.children }.firstOrNull { it.title?.trim()?.lowercase(Locale.ROOT) in wanted }
        if (camera != null) break
        // Descend into consoles; never into event folders of the "All cameras" entry.
        level = level.flatMap { it.children }.filter { it.can_expand && it.media_content_id != null }.take(6).mapNotNull { child ->
            runCatching { viewModel.browseMediaSource(child.media_content_id!!) }.getOrNull()
        }
        if (level.isEmpty()) break
    }
    val cameraId = camera?.media_content_id ?: return null
    fun events(item: HAMediaBrowseItem?) = item?.children?.filter { it.can_play && it.media_content_id != null }.orEmpty()
    // The integration's own id scheme: <camera>:all:recent:1 is every event of the last day.
    runCatching { viewModel.browseMediaSource("$cameraId:all:recent:1") }.getOrNull()?.let { listing ->
        events(listing).takeIf { it.isNotEmpty() }?.let { return it }
    }
    // Otherwise walk it: first event type ("All"), then its shortest "recent" folder.
    val types = runCatching { viewModel.browseMediaSource(cameraId) }.getOrNull() ?: return emptyList()
    val all = types.children.firstOrNull { it.can_expand }?.media_content_id ?: return emptyList()
    val ranges = runCatching { viewModel.browseMediaSource(all) }.getOrNull() ?: return emptyList()
    val recent = ranges.children.firstOrNull { it.media_content_id?.contains(":recent:") == true } ?: ranges.children.firstOrNull() ?: return emptyList()
    return events(runCatching { viewModel.browseMediaSource(recent.media_content_id ?: return emptyList()) }.getOrNull())
}

@Composable
private fun ProtectEventList(device: ProtectDevice, states: UnifiStates, viewModel: MainViewModel) {
    val media = rememberServiceData(
        key = "protect-media-" + device.deviceId,
        every = kotlin.time.Duration.parse("60s"),
        initial = null as List<HAMediaBrowseItem>?,
        cacheKey = "protect_media"
    ) { loadProtectMediaEvents(viewModel, listOfNotNull(device.protectName, device.name)) }
    val clips = media.value
    when {
        !clips.isNullOrEmpty() -> ProtectMediaEventList(clips, viewModel)
        // Still asking the media source: don't flash the history list first.
        clips == null && media.loading -> HomelabEmptyState("mdi:history", stringResource(R.string.protect_events_loading))
        else -> ProtectHistoryEventList(device, states, viewModel)
    }
}

@Composable
private fun ProtectMediaEventList(clips: List<HAMediaBrowseItem>, viewModel: MainViewModel) {
    val appColors = LocalHKIAppColors.current
    val currentUrl by viewModel.currentUrl.collectAsState()
    var playing by remember { mutableStateOf<HAMediaBrowseItem?>(null) }
    fun absolute(path: String?) = path?.let { if (it.startsWith("/")) currentUrl.trimEnd('/') + it else it }
    HomelabSectionLabel(stringResource(R.string.protect_events_last_day), clips.size.toString())
    clips.take(100).forEach { clip ->
        HomelabRow(onClick = { playing = clip }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.width(112.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
                    val thumb = absolute(clip.thumbnail)
                    if (thumb != null) AsyncImage(thumb, clip.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else MdiIcon(protectEventIcon(clip.title.orEmpty()), tint = Color.White.copy(alpha = 0.6f), size = 22.dp)
                    MdiIcon("mdi:play-circle", tint = Color.White.copy(alpha = 0.85f), size = 22.dp)
                }
                Column(Modifier.weight(1f)) {
                    Text(clip.title ?: "—", color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    clip.duration?.let { d ->
                        val seconds = d.toLong()
                        Text(if (seconds >= 60) "${seconds / 60}m ${seconds % 60}s" else "${seconds}s", color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                    }
                }
                MdiIcon(protectEventIcon(clip.title.orEmpty()), tint = MaterialTheme.colorScheme.primary, size = 18.dp)
            }
        }
    }
    playing?.let { clip -> ProtectClipDialog(clip, viewModel) { playing = null } }
}

/** Clip playback speeds offered under the player. */
private val CLIP_SPEEDS = listOf(0.5f, 1f, 1.5f, 2f, 4f)

private fun formatClipTime(ms: Int): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

/**
 * Plays one event's clip: the media source resolves it to a signed MP4 on Home Assistant, which is
 * downloaded first (see [com.jimz011apps.hki7.data.downloadClip]).
 * Own controls instead of MediaController (whose popup misplaces itself in dialogs): a timeline,
 * 10 s back and forward, play/pause and playback speed.
 */
@Composable
private fun ProtectClipDialog(clip: HAMediaBrowseItem, viewModel: MainViewModel, onDismiss: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    val currentUrl by viewModel.currentUrl.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    var file by remember(clip.media_content_id) { mutableStateOf<java.io.File?>(null) }
    var progress by remember(clip.media_content_id) { mutableStateOf<Float?>(null) }
    /** Why it can't be played, in the technical words worth passing on. */
    var failure by remember(clip.media_content_id) { mutableStateOf<String?>(null) }
    var player by remember { mutableStateOf<android.media.MediaPlayer?>(null) }
    var video by remember { mutableStateOf<android.widget.VideoView?>(null) }
    var playing by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1f) }
    var position by remember { mutableIntStateOf(0) }
    var duration by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(clip.media_content_id) {
        try {
            val resolved = viewModel.resolveMediaSource(clip.media_content_id!!) ?: throw java.io.IOException("No clip")
            val url = resolved.first.let { if (it.startsWith("/")) currentUrl.trimEnd('/') + it else it }
            file = com.jimz011apps.hki7.data.downloadClip(url, java.io.File(context.cacheDir, "protect-clip")) { progress = it }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e.message ?: e.javaClass.simpleName
        }
    }
    androidx.compose.runtime.DisposableEffect(clip.media_content_id) { onDispose { file?.delete() } }
    // Follow the playhead while the dialog is open.
    LaunchedEffect(video) {
        val v = video ?: return@LaunchedEffect
        while (true) {
            val _ = runCatching {
                if (dragging == null) position = v.currentPosition
                if (v.duration > 0) duration = v.duration
                playing = v.isPlaying
            }
            delay(250.milliseconds)
        }
    }
    fun applySpeed(mp: android.media.MediaPlayer?, value: Float) {
        // Setting a non-zero speed also starts a paused player, so only apply it while playing.
        if (mp == null || video?.isPlaying != true) return
        val _ = runCatching { mp.playbackParams = mp.playbackParams.setSpeed(value) }
    }
    fun seekBy(deltaMs: Int) {
        val v = video ?: return
        val target = (v.currentPosition + deltaMs).coerceIn(0, (v.duration.takeIf { it > 0 } ?: Int.MAX_VALUE))
        v.seekTo(target)
        position = target
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(clip.title ?: stringResource(R.string.protect_tab_events), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
                    val src = file
                    val problem = failure
                    when {
                        problem != null -> Text(stringResource(R.string.protect_clip_failed) + "\n($problem)", color = Color.White, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp))
                        src == null -> {
                            val known = progress
                            if (known == null) androidx.compose.material3.CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp))
                            else androidx.compose.material3.CircularProgressIndicator(progress = { known }, color = Color.White, modifier = Modifier.size(28.dp))
                        }
                        else -> androidx.compose.ui.viewinterop.AndroidView(
                            factory = { ctx ->
                                android.widget.VideoView(ctx).apply {
                                    setOnErrorListener { _, what, extra -> failure = "player $what/$extra"; true }
                                    setOnPreparedListener { mp ->
                                        player = mp
                                        duration = mp.duration
                                        start()
                                        applySpeed(mp, speed)
                                    }
                                    setOnCompletionListener { playing = false }
                                    setVideoURI(android.net.Uri.fromFile(src))
                                    video = this
                                }
                            },
                            onRelease = { it.stopPlayback(); video = null; player = null },
                            modifier = Modifier.fillMaxSize().clickable {
                                video?.let { v -> if (v.isPlaying) v.pause() else { v.start(); applySpeed(player, speed) } }
                            }
                        )
                    }
                }
                if (file != null && failure == null) {
                    HKIStandardSlider(
                        value = dragging ?: if (duration > 0) position.toFloat() / duration else 0f,
                        onValueChange = { dragging = it },
                        onValueChangeFinished = {
                            dragging?.let { f -> val target = (f * duration).toInt(); video?.seekTo(target); position = target }
                            dragging = null
                        },
                        enabled = duration > 0
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val shown = dragging?.let { (it * duration).toInt() } ?: position
                        Text(formatClipTime(shown), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.weight(1f))
                        Text(formatClipTime(duration), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.IconButton(onClick = { seekBy(-10_000) }) {
                            MdiIcon("mdi:rewind-10", tint = appColors.onSurface, size = 28.dp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Surface(
                            shape = CircleShape, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(52.dp).clip(CircleShape).clickable {
                                video?.let { v -> if (v.isPlaying) v.pause() else { v.start(); applySpeed(player, speed) } }
                            }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                MdiIcon(if (playing) "mdi:pause" else "mdi:play", tint = MaterialTheme.colorScheme.onPrimary, size = 30.dp)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        androidx.compose.material3.IconButton(onClick = { seekBy(10_000) }) {
                            MdiIcon("mdi:fast-forward-10", tint = appColors.onSurface, size = 28.dp)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                        CLIP_SPEEDS.forEach { value ->
                            val selected = speed == value
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (selected) MaterialTheme.colorScheme.primary else appColors.onSurface.copy(alpha = 0.08f),
                                modifier = Modifier.clip(RoundedCornerShape(50)).clickable { speed = value; applySpeed(player, value) }
                            ) {
                                Text(
                                    (if (value % 1f == 0f) value.toInt().toString() else value.toString()) + "×",
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else appColors.onSurface,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_close_bbfa773)) } }
    )
}

@Composable
private fun ProtectHistoryEventList(device: ProtectDevice, states: UnifiStates, viewModel: MainViewModel) {
    val appColors = LocalHKIAppColors.current
    val data = rememberServiceData(key = device.deviceId to (device.detectionIds + device.eventIds), every = kotlin.time.Duration.parse("60s"), initial = emptyList<ProtectEvent>()) {
        val out = mutableListOf<ProtectEvent>()
        device.detectionIds.forEach { id ->
            val label = protectShortName(states[id], id, device.name)
            // History arrives newest first.
            val history = viewModel.entityHistoryNow(id, 24).sortedBy { parseInstant(it.last_changed) ?: 0L }
            history.forEachIndexed { index, entry ->
                if (entry.state != "on") return@forEachIndexed
                val start = parseInstant(entry.last_changed) ?: return@forEachIndexed
                val end = history.getOrNull(index + 1)?.let { parseInstant(it.last_changed) }
                out += ProtectEvent(id, label, start, end)
            }
        }
        device.eventIds.forEach { id ->
            val base = protectShortName(states[id], id, device.name)
            viewModel.entityHistoryNow(id, 24).forEach { entry ->
                // An event entity's state is the time it last fired.
                val at = parseInstant(entry.state) ?: return@forEach
                val type = entry.attributes?.get("event_type")?.jsonPrimitive?.contentOrNull
                out += ProtectEvent(id, type?.replace('_', ' ')?.replaceFirstChar { it.titlecase(Locale.getDefault()) }?.let { "$base · $it" } ?: base, at, null)
            }
        }
        out.distinctBy { it.entityId to it.atMillis / 1000 }.sortedByDescending { it.atMillis }.take(100)
    }
    if (data.value.isEmpty()) {
        HomelabEmptyState("mdi:history", if (data.loading) stringResource(R.string.protect_events_loading) else stringResource(R.string.protect_events_none))
        return
    }
    val zone = ZoneId.systemDefault()
    val timeFormat = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT) }
    val dayFormat = remember { DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()) }
    data.value.groupBy { Instant.ofEpochMilli(it.atMillis).atZone(zone).toLocalDate() }.forEach { (day, events) ->
        HomelabSectionLabel(dayFormat.format(day), events.size.toString())
        HomelabRow {
            events.forEach { event ->
                val at = Instant.ofEpochMilli(event.atMillis).atZone(zone)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HomelabIconBadge(protectEventIcon(event.label), MaterialTheme.colorScheme.primary, 28.dp)
                    Column(Modifier.weight(1f)) {
                        Text(event.label, color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        event.endMillis?.let { end ->
                            val seconds = ((end - event.atMillis) / 1000).coerceAtLeast(0)
                            Text(if (seconds >= 60) "${seconds / 60}m ${seconds % 60}s" else "${seconds}s", color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Text(timeFormat.format(at), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

private fun protectEventIcon(label: String): String {
    val l = label.lowercase(Locale.ROOT)
    return when {
        "person" in l || "face" in l -> "mdi:account"
        "vehicle" in l || "license" in l -> "mdi:car"
        "animal" in l -> "mdi:paw"
        "package" in l -> "mdi:package-variant"
        "doorbell" in l || "ring" in l -> "mdi:doorbell"
        "audio" in l || "sound" in l || "alarm" in l -> "mdi:volume-high"
        else -> "mdi:motion-sensor"
    }
}
