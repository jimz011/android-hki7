@file:Suppress("SpellCheckingInspection")

package com.jimz011apps.hki7.ui.screens

import com.jimz011apps.hki7.data.HKICopiedItem
import com.jimz011apps.hki7.data.stateIntOrNull
import com.jimz011apps.hki7.data.intAttribute
import com.jimz011apps.hki7.R

import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.vacuumSupports
import com.jimz011apps.hki7.data.VacuumFeature
import com.jimz011apps.hki7.data.HAArea
import com.jimz011apps.hki7.data.HKIButtonConfig
import com.jimz011apps.hki7.data.HKIButtonStack
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.components.*
import com.jimz011apps.hki7.ui.components.standardWidgetShape
import com.jimz011apps.hki7.ui.components.surfaceGradient
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import kotlinx.serialization.json.*
import java.util.Locale

@Composable
private fun vacuumStateLabel(state: String): String = when (state.lowercase(Locale.ROOT)) {
    "cleaning" -> stringResource(R.string.widgets_vacuum_state_cleaning)
    "docked" -> stringResource(R.string.widgets_vacuum_state_docked)
    "paused" -> stringResource(R.string.widgets_vacuum_state_paused)
    "error" -> stringResource(R.string.widgets_vacuum_state_error)
    "returning" -> stringResource(R.string.widgets_vacuum_state_returning)
    else -> state.replace('_', ' ')
}

private fun localizedTitlecase(value: String, locale: Locale): String =
    value.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }

// ─────────────────────────────────────────────────────────────────────────────
// Vacuum stack widget content (rendered inside ButtonStackItem)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun VacuumStackContent(
    stack: HKIButtonStack,
    entities: List<HAEntity>,
    allEntities: List<HAEntity>,
    currentUrl: String,
    isEditMode: Boolean,
    onEntityClick: (String) -> Unit,
    onButtonSettings: (String) -> Unit,
    onRemoveEntity: (String) -> Unit,
    onReorderEntities: (Int, Int) -> Unit,
    /** Passed through to the cards for the "valetudo" display mode only. */
    viewModel: MainViewModel? = null
) {
    if (!isEditMode && entities.isEmpty()) {
        EmptyStackHint()
        return
    }
    // 3 on a dashboard page, 6 inside a custom popup (see LocalMaxStackColumns).
    val columns = stack.columns.coerceIn(1, LocalMaxStackColumns.current)

    if (isEditMode) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            entities.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    row.forEach { entity ->
                        Box(modifier = Modifier.weight(1f)) {
                            VacuumEntityCard(
                                entity = entity,
                                config = stack.buttonConfigs[entity.entity_id],
                                allEntities = allEntities,
                                currentUrl = currentUrl,
                                isSquare = stack.isSquare,
                                cornerRadius = stack.cornerRadius,
                                aspectRatio = stack.cameraAspectRatio,
                                viewModel = viewModel,
                                onClick = {}
                            )
                            EditCopyBadge { HKICopiedItem.StackItem(stack, entity.entity_id) }
                            EditSettingsButton(
                                onClick = { onButtonSettings(entity.entity_id) },
                                modifier = Modifier.align(Alignment.Center)
                            )
                            EditRemoveBadge(
                                onClick = { onRemoveEntity(entity.entity_id) },
                                modifier = Modifier.align(Alignment.TopEnd)
                            )
                        }
                    }
                    repeat((columns - row.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            entities.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    row.forEach { entity ->
                        VacuumEntityCard(
                            entity = entity,
                            config = stack.buttonConfigs[entity.entity_id],
                            allEntities = allEntities,
                            currentUrl = currentUrl,
                            isSquare = stack.isSquare,
                            cornerRadius = stack.cornerRadius,
                            aspectRatio = stack.cameraAspectRatio,
                            viewModel = viewModel,
                            onClick = { onEntityClick(entity.entity_id) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat((columns - row.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Single vacuum entity card
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun VacuumEntityCard(
    entity: HAEntity,
    config: HKIButtonConfig?,
    allEntities: List<HAEntity>,
    currentUrl: String,
    isSquare: Boolean,
    cornerRadius: Int,
    modifier: Modifier = Modifier,
    aspectRatio: Float = 1f,
    /** Only needed for the "valetudo" display mode, which fetches and decodes the map itself.
     *  Callers without one fall back to the static robot graphic. */
    viewModel: MainViewModel? = null,
    onClick: () -> Unit,
) {
    val appColors = LocalHKIAppColors.current
    val displayMode = config?.vacuumDisplayMode ?: "static"
    val mapCameraEntity = config?.vacuumMapEntityId?.let { id -> allEntities.find { it.entity_id == id } }
    // Full URL or a path on the HA server (e.g. /local/vacuum.png), like the header wallpaper.
    val externalUrl = remember(config?.vacuumImageUrl, currentUrl) {
        resolveCameraUrl(config?.vacuumImageUrl, currentUrl)
    }

    // Map camera image URL
    val mapImageUrl = remember(mapCameraEntity, currentUrl) {
        mapCameraEntity?.let { resolveEntityCameraUrl(it, currentUrl, preferLive = false) }
    }

    // Without a picked battery entity, look for the vacuum device's battery sensor: Home
    // Assistant's vacuum entity no longer carries `battery_level` itself.
    val cardRegistry = viewModel?.entityRegistry?.collectAsState()?.value.orEmpty()
    val batteryLevel = run {
        val battId = config?.vacuumBatteryEntityId
        if (!battId.isNullOrBlank()) allEntities.find { it.entity_id == battId }?.stateIntOrNull ?: 0
        else resolveVacuumEntities(config, allEntities, cardRegistry, entity.entity_id).battery?.stateIntOrNull
            ?: entity.intAttribute("battery_level") ?: 0
    }
    val displayName = config?.name ?: entity.friendlyName ?: entity.entity_id
    val stateTxt = vacuumStateLabel(entity.state)
    val stateColor = when (entity.state) {
        "cleaning"  -> Color(0xFF66BB6A)
        "docked"    -> Color(0xFF42A5F5)
        "paused"    -> Color(0xFFFFB300)
        "error"     -> Color(0xFFEF5350)
        "returning" -> Color(0xFF42A5F5)
        else        -> appColors.onMuted
    }

    val sizeModifier = if (isSquare) Modifier.aspectRatio(1f) else Modifier.standardWidgetShape(aspectRatio)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(sizeModifier)
            .clip(RoundedCornerShape(cornerRadius.dp))
            .background(surfaceGradient(appColors.elevated))
            .clickable { onClick() },
        shape = RoundedCornerShape(cornerRadius.dp),
        color = Color.Transparent
    ) {
        Box {
            // Background image
            when (displayMode) {
                "valetudo" -> if (viewModel != null && mapCameraEntity != null) {
                    // Read-only preview: the tile is too small to aim a tap at a room, so cleaning
                    // stays in the dialog. Refreshes only while cleaning — a parked robot's map
                    // does not change, and each refresh is a full PNG fetch plus a re-raster.
                    val cardCleaning = entity.state == "cleaning"
                    val tick = rememberCameraRefreshTick(mapCameraEntity.entity_id, 10, cardCleaning)
                    val cardState = rememberValetudoMapState(
                        cameraEntityId = mapCameraEntity.entity_id,
                        vacuumEntityId = entity.entity_id,
                        viewModel = viewModel,
                        refreshTick = tick
                    )
                    if (cardState.render != null) {
                        ValetudoMapPane(
                            state = cardState,
                            onSegmentClick = {},
                            modifier = Modifier.fillMaxSize(),
                            interactive = false
                        )
                    } else {
                        StaticVacuumGraphic(modifier = Modifier.fillMaxSize(), state = entity.state, entity = entity, iconAnimation = config.iconAnimation)
                    }
                } else StaticVacuumGraphic(modifier = Modifier.fillMaxSize(), state = entity.state, entity = entity, iconAnimation = config?.iconAnimation ?: "auto")
                "camera" -> if (mapImageUrl != null)
                    AsyncImage(model = mapImageUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    else StaticVacuumGraphic(modifier = Modifier.fillMaxSize(), state = entity.state, entity = entity, iconAnimation = config?.iconAnimation ?: "auto")
                "external" -> if (!externalUrl.isNullOrBlank())
                    AsyncImage(model = externalUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    else StaticVacuumGraphic(modifier = Modifier.fillMaxSize(), state = entity.state, entity = entity, iconAnimation = config?.iconAnimation ?: "auto")
                else ->
                    StaticVacuumGraphic(modifier = Modifier.fillMaxSize(), state = entity.state, entity = entity, iconAnimation = config?.iconAnimation ?: "auto")
            }

            // Gradient overlay: dark at bottom (like camera stack)
            Box(modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent, appColors.elevated.copy(alpha = 0.88f)))
            ))

            // Name + state + battery at BOTTOM-LEFT (like camera stack)
            Surface(
                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
                color = Color.Black.copy(alpha = 0.55f),
                shape = itemCornerShape()
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Text(displayName, color = Color.White, style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.size(5.dp).background(stateColor, CircleShape))
                        Text(stateTxt, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall, fontSize = 10.sp)
                        Spacer(Modifier.weight(1f, fill = false))
                        Icon(Icons.Default.BatteryFull, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(11.dp))
                        Text(stringResource(R.string.ui_text_fc9db15, batteryLevel), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall, fontSize = 9.sp)
                    }
                }
            }
        }
    }
}

// Top-down robot vacuum drawn with Canvas for the "static" (Robot image) display mode:
// round body with lid seam, lidar turret, front bumper with notches, and debris-container latch.
//
// [entity] drives the same live motion the rest of the app uses for active devices (spin by default
// for the fans-and-vacuums group, honouring the button's own animation override and the global
// setting). The graphic is drawn top-down about its own centre, so a rotation reads as the robot
// turning on the spot rather than tumbling.
@Composable
private fun StaticVacuumGraphic(
    modifier: Modifier = Modifier,
    state: String,
    entity: HAEntity? = null,
    iconAnimation: String = "auto"
) {
    val effect = entity?.let {
        iconEffectFor(it, LocalIconAnimationsEnabled.current, iconAnimation)
    } ?: IconEffect.NONE
    WithIconEffect(entity = entity, effect = effect, glowColor = MaterialTheme.colorScheme.primary) { effectModifier ->
        StaticVacuumGraphicCanvas(modifier = modifier.then(effectModifier), state = state)
    }
}

@Composable
private fun StaticVacuumGraphicCanvas(modifier: Modifier = Modifier, state: String) {
    val primary = MaterialTheme.colorScheme.primary
    val isActive = state == "cleaning"

    Canvas(modifier = modifier) {
        val cx = center.x; val cy = center.y
        val r = minOf(size.width, size.height) * 0.36f
        val bodyColor = if (isActive) lerp(Color(0xFF52535A), primary, 0.30f) else Color(0xFF52535A)
        val turretColor = if (isActive) lerp(Color(0xFF5D5E66), primary, 0.25f) else Color(0xFF5D5E66)
        val outline = Color(0xFF2A2B30)
        val seamStroke = Stroke(r * 0.035f)

        // Glow while cleaning
        if (isActive) drawCircle(primary.copy(alpha = 0.16f), r * 1.3f, center = center)
        // Body with outline
        drawCircle(bodyColor, r, center = center, style = Fill)
        drawCircle(outline, r, center = center, style = Stroke(r * 0.06f))
        // Lid seam following the top rim
        drawArc(
            color = outline.copy(alpha = 0.75f),
            startAngle = 208f, sweepAngle = 124f, useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(cx - r * 0.82f, cy - r * 0.82f),
            size = androidx.compose.ui.geometry.Size(r * 1.64f, r * 1.64f),
            style = seamStroke
        )
        // Front bumper seam along the bottom rim…
        drawArc(
            color = outline,
            startAngle = 22f, sweepAngle = 136f, useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(cx - r * 0.88f, cy - r * 0.88f),
            size = androidx.compose.ui.geometry.Size(r * 1.76f, r * 1.76f),
            style = Stroke(r * 0.05f)
        )
        // …with a notch where the bumper meets the body on each side
        listOf(22f, 158f).forEach { deg ->
            val rad = Math.toRadians(deg.toDouble())
            val cos = kotlin.math.cos(rad).toFloat(); val sin = kotlin.math.sin(rad).toFloat()
            drawLine(
                color = outline,
                start = androidx.compose.ui.geometry.Offset(cx + r * 0.88f * cos, cy + r * 0.88f * sin),
                end = androidx.compose.ui.geometry.Offset(cx + r * cos, cy + r * sin),
                strokeWidth = r * 0.05f
            )
        }
        // Lidar turret
        val turretCenter = androidx.compose.ui.geometry.Offset(cx, cy - r * 0.45f)
        drawCircle(turretColor, r * 0.27f, center = turretCenter, style = Fill)
        drawCircle(outline, r * 0.27f, center = turretCenter, style = Stroke(r * 0.05f))
        // Debris-container latch at the front
        val latchW = r * 0.18f; val latchH = r * 0.34f
        drawRoundRect(
            color = outline,
            topLeft = androidx.compose.ui.geometry.Offset(cx - latchW / 2f, cy + r * 0.48f),
            size = androidx.compose.ui.geometry.Size(latchW, latchH),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(latchW / 2f),
            style = Stroke(r * 0.045f)
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Vacuum stack dialog — shown when tapping a vacuum entity button
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun VacuumStackDialog(
    entities: List<HAEntity>,
    startIndex: Int = 0,
    buttonConfigs: Map<String, HKIButtonConfig>,
    allEntities: List<HAEntity>,
    currentUrl: String,
    viewModel: MainViewModel,
    onDismiss: () -> Unit
) {
    var page         by remember(entities) { mutableIntStateOf(startIndex.coerceIn(0, (entities.size - 1).coerceAtLeast(0))) }
    var dragAmount   by remember { mutableFloatStateOf(0f) }

    val entity = entities.getOrElse(page) { entities.first() }
    val config = buttonConfigs[entity.entity_id]
    val entityRegistry by viewModel.entityRegistry.collectAsState()
    LaunchedEffect(Unit) { viewModel.fetchRegistries() }
    val resolved = remember(config, allEntities, entityRegistry) { resolveVacuumEntities(config, allEntities, entityRegistry, entity.entity_id) }
    val mapCameraEntity = resolved.map
    val isCleaning = entity.state == "cleaning"

    val refreshTick = rememberCameraRefreshTick(mapCameraEntity?.entity_id, if (isCleaning) 3 else 10)

    val rawMapUrl = mapCameraEntity?.let { resolveEntityCameraUrl(it, currentUrl, preferLive = false) }
    val mapUrl    = rawMapUrl?.let { buildCameraRefreshModel(it, 5, refreshTick) }

    val batteryLevel = resolved.battery?.stateIntOrNull
        ?: entity.intAttribute("battery_level")
    val fanSpeed     = entity.attributes?.get("fan_speed")?.jsonPrimitive?.contentOrNull ?: ""
    val fanSpeedList = (entity.attributes?.get("fan_speed_list") as? JsonArray)
        ?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
    val statusText   = entity.attributes?.get("status")?.jsonPrimitive?.contentOrNull
        ?: vacuumStateLabel(entity.state)
    val rooms        = parseVacuumRooms(entity)

    // State color
    val stateColor = when (entity.state) {
        "cleaning"  -> Color(0xFF66BB6A)
        "docked"    -> MaterialTheme.colorScheme.primary
        "returning" -> Color(0xFF42A5F5)
        "error"     -> Color(0xFFEF5350)
        "paused"    -> Color(0xFFFFB300)
        else        -> LocalHKIAppColors.current.onMuted
    }

    val dockLabel = stringResource(R.string.widgets_vacuum_dock)
    val startLabel = stringResource(R.string.widgets_vacuum_start)
    val pauseLabel = stringResource(R.string.widgets_vacuum_pause)
    val stopLabel = stringResource(R.string.widgets_vacuum_stop)
    val locateLabel = stringResource(R.string.widgets_vacuum_locate)

    // Map the raw vacuum state to the localized tab label used by HKIDialog.
    val currentTab = when (entity.state) {
        "cleaning"  -> startLabel
        "paused"    -> pauseLabel
        "docked"    -> dockLabel
        "returning" -> dockLabel
        else        -> null
    }

    // Control tabs shown in dialog bottom bar: only the actions this vacuum declares.
    val tabs = vacuumControlServices(entity).map { service ->
        val (label, icon) = when (service) {
            "return_to_base" -> dockLabel to Icons.Default.Home
            "start" -> startLabel to Icons.Default.PlayArrow
            "pause" -> pauseLabel to Icons.Default.Pause
            "stop" -> stopLabel to Icons.Default.Stop
            else -> locateLabel to Icons.Default.LocationSearching
        }
        Triple(label, icon) { viewModel.vacuumCommand(entity.entity_id, service) }
    }

    HKIDialog(
        entity = entity,
        onDismiss = onDismiss,
        viewModel = viewModel,
        icon = Icons.Default.CleaningServices,
        iconTint = stateColor,
        titleOverride = config?.name,
        iconName = config?.icon,
        statusText = if (entities.size > 1) {
            stringResource(R.string.widgets_vacuum_page_status, page + 1, entities.size, statusText)
        } else {
            statusText
        },
        tabs = tabs,
        currentTab = currentTab
    ) {
        val appColors = LocalHKIAppColors.current
        val waterOptions = resolved.water?.let { w ->
            (w.attributes?.get("options") as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        }.orEmpty()
        // Below this window height there isn't room for three stacked control rows plus a usable
        // map, so fan/water/empty collapse onto one compact dropdown row (see below).
        val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
        val compactControls = windowHeight < 680.dp &&
            (fanSpeedList.isNotEmpty() || waterOptions.isNotEmpty())

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(entities.size) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (dragAmount > 80f && page > 0) page--
                            if (dragAmount < -80f && page < entities.lastIndex) page++
                            dragAmount = 0f
                        },
                        onHorizontalDrag = { change, amount ->
                            change.consume(); dragAmount += amount
                        }
                    )
                },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Battery + status row
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(8.dp).background(stateColor, CircleShape))
                    Text(statusText, style = MaterialTheme.typography.labelMedium, color = stateColor, fontWeight = FontWeight.SemiBold)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Default.BatteryFull, null, tint = appColors.onMuted, modifier = Modifier.size(16.dp))
                    Text(batteryLevel?.let { "$it%" } ?: "--", style = MaterialTheme.typography.labelSmall, color = appColors.onMuted)
                }
            }

            // Map view
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFF1A1A2E))
            ) {
                // The dialog always renders a Valetudo map when the configured camera turns out to
                // carry one, whatever the button image is set to — the button image is about the
                // tile on the dashboard, not about what the dialog can show. Explicitly choosing
                // "Valetudo map" only changes the failure case: it reports that the camera has no
                // map data, instead of quietly falling back to the picture.
                val explicitValetudo = config?.vacuumDisplayMode == "valetudo"
                ValetudoMapSection(
                    cameraEntityId = mapCameraEntity?.entity_id,
                    vacuumEntityId = entity.entity_id,
                    viewModel = viewModel,
                    refreshTick = refreshTick,
                    reportNoMapData = explicitValetudo,
                    fallback = { VacuumMapView(mapUrl = mapUrl) }
                )
            }

            if (compactControls) {
                // Short window: fan + water/mop as compact dropdowns and an inline Empty button, all
                // on one row, so the map above keeps its height instead of being pushed small.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (fanSpeedList.isNotEmpty()) {
                        VacuumControlDropdown(
                            Icons.Default.Air,
                            stringResource(R.string.widgets_vacuum_fan_speed),
                            fanSpeed,
                            fanSpeedList
                        ) {
                            viewModel.vacuumSetFanSpeed(entity.entity_id, it)
                        }
                    }
                    resolved.water?.let { water ->
                        if (waterOptions.isNotEmpty()) {
                            VacuumControlDropdown(
                                Icons.Default.WaterDrop,
                                stringResource(R.string.widgets_vacuum_water_level),
                                water.state,
                                waterOptions
                            ) {
                                viewModel.callService(water.entity_id.substringBefore('.'), "select_option", com.jimz011apps.hki7.data.HAServiceCall(water.entity_id, option = it))
                            }
                        }
                    }
                    resolved.emptyBin?.let { empty ->
                        FilledTonalButton(
                            onClick = {
                                val domain = empty.entity_id.substringBefore('.')
                                viewModel.callService(domain, if (domain == "button") "press" else "turn_on", com.jimz011apps.hki7.data.HAServiceCall(empty.entity_id))
                            },
                            shape = itemCornerShape(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.DeleteSweep, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.ui_empty_3159fe4), fontSize = 11.sp)
                        }
                    }
                }

                if (entity.vacuumSupports(VacuumFeature.CLEAN_AREA)) {
                    VacuumAreaCleaningSection(entity, viewModel)
                } else if (rooms.isNotEmpty()) {
                    VacuumRoomsInDialog(rooms, entity, viewModel)
                }
            } else {
                // Fan speed
                if (fanSpeedList.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Default.Air,
                            stringResource(R.string.widgets_vacuum_fan_speed),
                            tint = appColors.onMuted,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        val locale = LocalConfiguration.current.locales[0]
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(fanSpeedList) { speed ->
                                FilterChip(
                                    selected = speed == fanSpeed,
                                    onClick = { viewModel.vacuumSetFanSpeed(entity.entity_id, speed) },
                                    label = { Text(localizedTitlecase(speed, locale), fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                }

                resolved.water?.let { water ->
                    if (waterOptions.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                Icons.Default.WaterDrop,
                                stringResource(R.string.widgets_vacuum_water_level),
                                tint = appColors.onMuted,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            val locale = LocalConfiguration.current.locales[0]
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(waterOptions) { option ->
                                    FilterChip(
                                        selected = water.state == option,
                                        onClick = { viewModel.callService(water.entity_id.substringBefore('.'), "select_option", com.jimz011apps.hki7.data.HAServiceCall(water.entity_id, option = option)) },
                                        label = { Text(localizedTitlecase(option, locale), fontSize = 11.sp) }
                                    )
                                }
                            }
                        }
                    }
                }

                // Rooms: Home Assistant areas (2026.3 clean_area) when the vacuum declares it,
                // otherwise the older integration-specific `rooms` attribute.
                if (entity.vacuumSupports(VacuumFeature.CLEAN_AREA)) {
                    VacuumAreaCleaningSection(entity, viewModel)
                } else if (rooms.isNotEmpty()) {
                    VacuumRoomsInDialog(rooms, entity, viewModel)
                }

                resolved.emptyBin?.let { empty ->
                    FilledTonalButton(
                        onClick = {
                            val domain = empty.entity_id.substringBefore('.')
                            viewModel.callService(domain, if (domain == "button") "press" else "turn_on", com.jimz011apps.hki7.data.HAServiceCall(empty.entity_id))
                        },
                        modifier = Modifier.padding(vertical = 4.dp),
                        shape = itemCornerShape()
                    ) {
                        Icon(Icons.Default.DeleteSweep, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.ui_empty_bin_0cbe2d7))
                    }
                }
            }

            // Page dots for multi-vacuum
            if (entities.size > 1) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(bottom = 8.dp)
                ) {
                    entities.indices.forEach { i ->
                        Box(
                            modifier = Modifier
                                .size(if (i == page) 8.dp else 6.dp)
                                .background(if (i == page) Color.White else Color.Gray, CircleShape)
                        )
                    }
                }
            }
        }
    }
}

/** Compact fan-speed / water-level selector: a chip that opens a dropdown, used when the vacuum
 *  dialog is too short to stack full chip rows. */
@Composable
private fun VacuumControlDropdown(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    selected: String,
    options: List<String>,
    onSelect: (String) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    Box {
        FilterChip(
            selected = false,
            onClick = { open = true },
            leadingIcon = { Icon(icon, contentDescription, modifier = Modifier.size(16.dp)) },
            label = {
                Text(
                    localizedTitlecase(selected.ifBlank { "—" }, locale),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, null, modifier = Modifier.size(16.dp)) }
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(localizedTitlecase(option, locale)) },
                    onClick = { open = false; onSelect(option) }
                )
            }
        }
    }
}

/**
 * Valetudo map with tap-a-room-to-clean.
 *
 * Cleaning goes through `vacuum.clean_area`, which targets Home Assistant areas rather than robot
 * segments — Valetudo's MQTT autodiscovery never declares `send_command`, so the older
 * `vacuum.send_command` route does not exist for these robots. Home Assistant owns the
 * segment-to-area mapping, so when it has not been set up a tap has nothing to call and the pane
 * says so rather than silently doing nothing.
 */
@Composable
private fun ValetudoMapSection(
    cameraEntityId: String?,
    vacuumEntityId: String,
    viewModel: MainViewModel,
    refreshTick: Int,
    /** True only when the user explicitly picked the Valetudo mode; see the call site. */
    reportNoMapData: Boolean,
    fallback: @Composable () -> Unit
) {
    val resources = LocalResources.current
    val state = rememberValetudoMapState(
        cameraEntityId = cameraEntityId,
        vacuumEntityId = vacuumEntityId,
        viewModel = viewModel,
        refreshTick = refreshTick
    )

    // Settled as an ordinary camera: show the picture, exactly as before this mode existed.
    if (state.render == null && state.isValetudo == false && !reportNoMapData) {
        fallback()
        return
    }

    val canClean = state.segmentAreas.isNotEmpty()
    var lastCleaned by remember { mutableStateOf<String?>(null) }

    val hintText = when {
        state.render == null -> null
        canClean -> lastCleaned?.let { stringResource(R.string.widgets_vacuum_valetudo_cleaning, it) }
            ?: stringResource(R.string.widgets_vacuum_valetudo_tap_hint)
        else -> stringResource(R.string.widgets_vacuum_valetudo_unmapped)
    }

    Box(Modifier.fillMaxSize()) {
        ValetudoMapPane(
            state = state,
            onSegmentClick = { segmentId ->
                val areaId = state.segmentAreas[segmentId] ?: return@ValetudoMapPane
                val info = state.render?.segments?.firstOrNull { it.segmentId == segmentId }
                lastCleaned = info?.name
                    ?: resources.getString(R.string.widgets_vacuum_room_label, segmentId)
                viewModel.vacuumCleanAreas(vacuumEntityId, listOf(areaId))
            },
            modifier = Modifier.fillMaxSize()
        )

        hintText?.let { hint ->
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp),
                color = Color.Black.copy(alpha = 0.55f),
                shape = itemCornerShape()
            ) {
                Text(
                    hint,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun VacuumMapView(mapUrl: String?) {
    var scale   by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    val appColors = LocalHKIAppColors.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale   = (scale * zoom).coerceIn(0.5f, 6f)
                    offsetX += pan.x; offsetY += pan.y
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (!mapUrl.isNullOrBlank()) {
            // Two persistent layers: the last good map frame stays visible underneath while a
            // refresh tick loads invisibly on top, so periodic refreshes swap without flashing.
            val stableKey = mapUrl.substringBefore("hki_refresh=").trimEnd('?', '&')
            var lastGoodMap by remember(stableKey) { mutableStateOf<String?>(null) }
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offsetX, translationY = offsetY)
            ) {
                lastGoodMap?.let { fallback ->
                    AsyncImage(
                        fallback,
                        stringResource(R.string.widgets_vacuum_map),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                SubcomposeAsyncImage(
                    model = mapUrl,
                    contentDescription = stringResource(R.string.ui_vacuum_map_8236541),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                    loading = {},
                    success = { lastGoodMap = mapUrl; SubcomposeAsyncImageContent() },
                    error = {
                        if (lastGoodMap == null) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.BrokenImage, null, tint = appColors.onMuted.copy(alpha = 0.4f), modifier = Modifier.size(40.dp))
                                Text(stringResource(R.string.ui_map_unavailable_0ccd149), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                )
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Map, null, tint = appColors.onMuted.copy(alpha = 0.3f), modifier = Modifier.size(48.dp))
                Text(stringResource(R.string.ui_no_map_camera_set_configure_in_button_settings_b54466c), color = appColors.onMuted,
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
        }
    }
}

/** The bottom-bar services a vacuum offers, in display order, following its `supported_features`
 *  ([vacuumSupports] keeps all of them for an entity that reports none). */
internal fun vacuumControlServices(entity: HAEntity): List<String> = listOfNotNull(
    "return_to_base".takeIf { entity.vacuumSupports(VacuumFeature.RETURN_HOME) },
    "start".takeIf { entity.vacuumSupports(VacuumFeature.START) },
    "pause".takeIf { entity.vacuumSupports(VacuumFeature.PAUSE) },
    "stop".takeIf { entity.vacuumSupports(VacuumFeature.STOP) },
    "locate".takeIf { entity.vacuumSupports(VacuumFeature.LOCATE) }
)

/** `(area_id, name)` for every Home Assistant area that has vacuum segments mapped to it, sorted
 *  by name. An area deleted in Home Assistant but still in the mapping shows its id. */
internal fun vacuumAreaOptions(mapping: Map<String, List<String>>, areas: List<HAArea>): List<Pair<String, String>> {
    val names = areas.associate { it.area_id to it.name }
    return mapping.filterValues { it.isNotEmpty() }.keys
        .map { it to (names[it] ?: it) }
        .sortedBy { it.second.lowercase(Locale.ROOT) }
}

/**
 * Room cleaning for any vacuum that declares `CLEAN_AREA` (Home Assistant 2026.3: Matter,
 * Roborock, Ecovacs, Valetudo over MQTT, …), with or without a map. The chips are the Home
 * Assistant areas the user mapped segments to; several can be picked and are sent together as
 * one `vacuum.clean_area` call. Before any mapping exists the section explains where to set it
 * up, since `clean_area` refuses to run without one.
 */
@Composable
internal fun VacuumAreaCleaningSection(entity: HAEntity, viewModel: MainViewModel, modifier: Modifier = Modifier) {
    val appColors = LocalHKIAppColors.current
    var mapping by remember(entity.entity_id) { mutableStateOf<Map<String, List<String>>?>(null) }
    LaunchedEffect(entity.entity_id) { mapping = viewModel.vacuumAreaMapping(entity.entity_id) }
    val areas by viewModel.areas.collectAsState()
    val selected = remember(entity.entity_id) { mutableStateListOf<String>() }
    var lastCleaned by remember(entity.entity_id) { mutableStateOf<String?>(null) }
    val loaded = mapping ?: return
    val options = vacuumAreaOptions(loaded, areas)
    if (options.isEmpty()) {
        Text(
            stringResource(R.string.widgets_vacuum_area_mapping_missing),
            modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = appColors.onMuted,
            textAlign = TextAlign.Center
        )
        return
    }
    Column(modifier = modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                lastCleaned?.let { stringResource(R.string.widgets_vacuum_valetudo_cleaning, it) }
                    ?: stringResource(R.string.ui_rooms_3a28d6f),
                style = MaterialTheme.typography.labelSmall,
                color = appColors.onMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (selected.isNotEmpty()) {
                TextButton(onClick = {
                    val picked = options.filter { it.first in selected }
                    lastCleaned = picked.joinToString(", ") { it.second }
                    viewModel.vacuumCleanAreas(entity.entity_id, picked.map { it.first })
                    selected.clear()
                }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                    Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(2.dp))
                    Text(stringResource(R.string.ui_clean_selected_43d8dd5), fontSize = 11.sp)
                }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(options) { (id, name) ->
                FilterChip(
                    selected = id in selected,
                    onClick = { if (id in selected) selected.remove(id) else selected.add(id) },
                    label = { Text(name, fontSize = 11.sp) }
                )
            }
        }
    }
}

@Composable
private fun VacuumRoomsInDialog(rooms: Map<Int, String>, entity: HAEntity, viewModel: MainViewModel) {
    val selectedRooms = remember { mutableStateListOf<Int>() }
    val appColors = LocalHKIAppColors.current
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(stringResource(R.string.ui_rooms_3a28d6f), style = MaterialTheme.typography.labelSmall, color = appColors.onMuted)
            if (selectedRooms.isNotEmpty()) {
                TextButton(onClick = {
                    viewModel.vacuumCleanSegments(entity.entity_id, selectedRooms.toList())
                    selectedRooms.clear()
                }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                    Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(2.dp))
                    Text(stringResource(R.string.ui_clean_selected_43d8dd5), fontSize = 11.sp)
                }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(rooms.entries.toList()) { (id, name) ->
                FilterChip(
                    selected = selectedRooms.contains(id),
                    onClick = { if (selectedRooms.contains(id)) selectedRooms.remove(id) else selectedRooms.add(id) },
                    label = { Text(name, fontSize = 11.sp) }
                )
            }
        }
    }
}

@Composable
private fun parseVacuumRooms(vacuum: HAEntity?): Map<Int, String> {
    if (vacuum == null) return emptyMap()
    val attr = vacuum.attributes?.get("rooms") as? JsonObject ?: return emptyMap()
    return attr.entries.mapNotNull { (k, v) ->
        k.toIntOrNull()?.let { id ->
            id to (v.jsonPrimitive.contentOrNull ?: stringResource(R.string.widgets_vacuum_room_number, id))
        }
    }.toMap()
}
