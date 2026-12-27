@file:Suppress("KotlinConstantConditions", "UnusedBoxWithConstraintsScope")

package com.jimz011apps.hki7.ui.screens

import com.jimz011apps.hki7.ui.components.rememberItemClipboard
import com.jimz011apps.hki7.ui.components.PasteWidgetButton
import com.jimz011apps.hki7.ui.components.LocalItemClipboard
import com.jimz011apps.hki7.ui.components.CopyableWidget
import com.jimz011apps.hki7.R

import androidx.compose.ui.res.stringResource

import com.jimz011apps.hki7.ui.components.LocalWidgetRowHeight
import com.jimz011apps.hki7.ui.components.ModernAlertDialog as AlertDialog

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.newSpacerEntityId
import com.jimz011apps.hki7.data.newActionItemId
import com.jimz011apps.hki7.data.HKIButtonConfig
import com.jimz011apps.hki7.data.HKIButtonStack
import com.jimz011apps.hki7.data.HKIBatteryCardWidget
import com.jimz011apps.hki7.data.HKIHomelabWidget
import com.jimz011apps.hki7.data.HKICalendarWidget
import com.jimz011apps.hki7.data.HKIF1Widget
import com.jimz011apps.hki7.data.HKITodoWidget
import com.jimz011apps.hki7.data.HKIFindDevicesWidget
import com.jimz011apps.hki7.data.HKIWasteCollectionWidget
import com.jimz011apps.hki7.data.HKIParcelsWidget
import com.jimz011apps.hki7.data.HKIEmptyStack
import com.jimz011apps.hki7.data.HKIRoomWidget
import com.jimz011apps.hki7.data.HKIClimateCardWidget
import com.jimz011apps.hki7.data.HKIClimateStack
import com.jimz011apps.hki7.data.HKICustomPage
import com.jimz011apps.hki7.data.HKIEnergyCardWidget
import com.jimz011apps.hki7.data.HKIEnergyConfig
import com.jimz011apps.hki7.data.HKIEnergyStack
import com.jimz011apps.hki7.data.HKIClockWidget
import com.jimz011apps.hki7.data.HKIIframeWidget
import com.jimz011apps.hki7.data.HKIMarkdownWidget
import com.jimz011apps.hki7.data.HKIMediaPlayerWidget
import com.jimz011apps.hki7.data.HKISensorGraphStack
import com.jimz011apps.hki7.data.HKISensorGraphWidget
import com.jimz011apps.hki7.data.HKISingleEntityWidget
import com.jimz011apps.hki7.data.HKISwipingStack
import com.jimz011apps.hki7.data.HKISubtitleWidget
import com.jimz011apps.hki7.data.HKIUnknownWidget
import com.jimz011apps.hki7.data.HKIWeatherWidget
import com.jimz011apps.hki7.data.isWidgetVisibleNow
import com.jimz011apps.hki7.data.visibilityConditionEntityIds
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.components.dashboardRowHeights
import com.jimz011apps.hki7.ui.utils.handleActionOutcome
import com.jimz011apps.hki7.ui.components.LocalDialogCustomButtons
import com.jimz011apps.hki7.ui.components.LocalDialogNavController
import androidx.compose.runtime.CompositionLocalProvider
import com.jimz011apps.hki7.ui.components.AdvancedEntitySearchDialog
import com.jimz011apps.hki7.ui.components.VacuumWidgetSetupDialog
import com.jimz011apps.hki7.ui.components.HKIPage
import com.jimz011apps.hki7.ui.components.GradientActionButton
import com.jimz011apps.hki7.ui.components.LocalEditModeOverride
import com.jimz011apps.hki7.ui.components.LocalItemCornerRadius
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.components.withGlobalCornerRadius
import com.jimz011apps.hki7.ui.components.HKICameraDialog
import com.jimz011apps.hki7.ui.components.HKILightDialog
import com.jimz011apps.hki7.ui.components.HKIFanDialog
import com.jimz011apps.hki7.ui.components.HKIHumidifierDialog
import com.jimz011apps.hki7.ui.components.HKIAlarmDialog
import com.jimz011apps.hki7.ui.components.buildWebRtcApiUrl
import com.jimz011apps.hki7.ui.components.ReorderableGrid
import com.jimz011apps.hki7.ui.components.ReorderAxis
import com.jimz011apps.hki7.ui.components.PersonDetailDialog
import com.jimz011apps.hki7.ui.components.resolveEntityCameraUrl
import com.jimz011apps.hki7.ui.components.resolveCameraUrl
import com.jimz011apps.hki7.ui.components.responsiveDashboardColumnCount
import androidx.navigation.NavController
import java.util.UUID

private const val DEFAULT_HOME_WIDGET_AREA = "__home__"

/** The live entity list plus an `unavailable` placeholder for every registry entity that has no
 *  state yet, so pickers can still offer entities Home Assistant hasn't reported on. */
private fun mergeEntityCatalog(
    live: List<HAEntity>,
    registry: List<com.jimz011apps.hki7.data.HAEntityRegistryEntry>
): List<HAEntity> {
    val liveById = live.associateBy { it.entity_id }
    return (live + registry.asSequence()
        .filterNot { it.entity_id in liveById }
        .map { HAEntity(entity_id = it.entity_id, state = "unavailable") }
        .toList())
        .distinctBy { it.entity_id }
}

/**
 * The full entity catalog, subscribed **only where it is actually read**.
 *
 * Collecting the whole entity list at screen scope made every Home Assistant `state_changed` event
 * (a motion sensor, a power meter — several per second on a busy install) invalidate the entire
 * home screen, re-running this O(n) merge and recomposing every widget in the grid. Compose tracks
 * state reads per composition pass, so calling this from inside the dialog/picker blocks that need
 * it means no subscription exists at all while the dashboard is merely being scrolled.
 */
@Composable
private fun rememberEntityCatalog(
    viewModel: MainViewModel,
    registry: List<com.jimz011apps.hki7.data.HAEntityRegistryEntry>
): List<HAEntity> {
    val live by viewModel.entities.collectAsState()
    return remember(live, registry) { mergeEntityCatalog(live, registry) }
}

@Composable
fun HAHomeScreen(
    viewModel: MainViewModel,
    navController: NavController,
    widgetAreaId: String = DEFAULT_HOME_WIDGET_AREA,
    customPage: HKICustomPage? = null,
    /** Renders only the widget canvas, without the page header, badge bar, and pull-down menu, for
     *  hosts that bring their own chrome (the custom-popup dialog). */
    embedded: Boolean = false,
    /** Shows a Done button beside Add widget while editing. Embedded hosts supply it because they
     *  have no page header to leave edit mode from; null hides the button. */
    onEditDone: (() -> Unit)? = null
) {
    @Suppress("LocalVariableName")
    val HOME_WIDGET_AREA = widgetAreaId
    val context = LocalContext.current
    val allAreas by viewModel.areas.collectAsState()
    // Parental controls: hide rooms an admin has restricted for this user (UX-level, not security).
    val parentalHiddenRooms by viewModel.prefs.parentalHiddenRooms.collectAsState(initial = emptyList())
    val areas = remember(allAreas, parentalHiddenRooms) {
        if (parentalHiddenRooms.isEmpty()) allAreas
        else allAreas.filterNot { it.area_id in parentalHiddenRooms.toSet() }
    }
    var selectedPerson by remember { mutableStateOf<HAEntity?>(null) }
    val widgets by viewModel.areaWidgetsMapping.collectAsState()
    val currentUrl by viewModel.currentUrl.collectAsState()
    val accessToken by viewModel.accessToken.collectAsState()
    val entityRegistry by viewModel.entityRegistry.collectAsState()
    val deviceRegistry by viewModel.deviceRegistry.collectAsState()
    val globalEditMode by viewModel.isEditMode.collectAsState()
    // A popup edits its own canvas without putting the dashboard behind it into edit mode.
    val isEditMode = LocalEditModeOverride.current ?: globalEditMode
    // Aesthetics-only recipients (Family Sharing) keep visual edits but can't add/remove structure.
    val aestheticsOnly by viewModel.aestheticsOnlyEditing.collectAsState()
    val itemCornerRadius = LocalItemCornerRadius.current
    val homeWidgets = remember(widgets, itemCornerRadius) {
        widgets[HOME_WIDGET_AREA].orEmpty().map { it.withGlobalCornerRadius(itemCornerRadius) }
    }
    val homeVisibilityEntityIds = remember(homeWidgets) {
        homeWidgets.flatMap { it.visibilityConditionEntityIds() }.distinct()
    }
    val homeVisibilityFlow = remember(viewModel, homeVisibilityEntityIds, isEditMode) {
        if (isEditMode) viewModel.entitySnapshotFor(homeVisibilityEntityIds)
        else viewModel.entitiesFor(homeVisibilityEntityIds)
    }
    val homeVisibilityEntities by homeVisibilityFlow.collectAsState()
    val homeVisibilityStates = remember(homeVisibilityEntities) {
        homeVisibilityEntities.associate { it.entity_id to it.state }
    }
    // A composable that returns early still owns a LazyGrid slot. Filter top-level home widgets
    // before handing them to the grid so hidden/conditional widgets release their space entirely.
    val renderedHomeWidgets = remember(homeWidgets, homeVisibilityStates, isEditMode) {
        if (isEditMode) homeWidgets else homeWidgets.filter { widget ->
            widget !is HKIUnknownWidget &&
                isWidgetVisibleNow(widget) { entityId -> homeVisibilityStates[entityId] }
        }
    }
    val widgetGridState = rememberLazyGridState()
    com.jimz011apps.hki7.ui.components.ScrollToTopOnTabReselect("home") { widgetGridState.animateScrollToItem(0) }
    var showAddWidget by remember { mutableStateOf(false) }
    var addingToStackId by remember { mutableStateOf<String?>(null) }
    var cameraAddMode by remember { mutableStateOf<String?>(null) }
    var customCameraUrl by remember { mutableStateOf("") }
    var editingStack by remember { mutableStateOf<HKIButtonStack?>(null) }
    var editingSwipingStack by remember { mutableStateOf<HKISwipingStack?>(null) }
    var editingEmptyStack by remember { mutableStateOf<HKIEmptyStack?>(null) }
    var editingSubtitle by remember { mutableStateOf<HKISubtitleWidget?>(null) }
    var editingWeather by remember { mutableStateOf<HKIWeatherWidget?>(null) }
    var addingToSwipingStackId by remember { mutableStateOf<String?>(null) }
    var addingToNestedStack by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingSingleWidgetKind by remember { mutableStateOf<String?>(null) }
    var pendingSingleWidgetContainerId by remember { mutableStateOf<String?>(null) }
    var pendingWeatherWidgetContainerId by remember { mutableStateOf<String?>(null) }
    var pendingWeatherWidgetEntityId by remember { mutableStateOf<String?>(null) }
    var choosingWeatherWidgetStyle by remember { mutableStateOf(false) }
    var selectedButtonSettings by remember { mutableStateOf<Pair<HKIButtonStack, String>?>(null) }
    var selectedSingleWidgetSettings by remember { mutableStateOf<Pair<String?, HKISingleEntityWidget>?>(null) }
    var editingEnergyCard by remember { mutableStateOf<Pair<String?, HKIEnergyCardWidget>?>(null) }
    var editingEnergyStack by remember { mutableStateOf<Pair<String?, HKIEnergyStack>?>(null) }
    var editingCalendarWidget by remember { mutableStateOf<Pair<String?, HKICalendarWidget>?>(null) }
    var editingWasteWidget by remember { mutableStateOf<Pair<String?, HKIWasteCollectionWidget>?>(null) }
    var pendingWasteWidgetContainerId by remember { mutableStateOf<String?>(null) }
    var editingFindDevicesWidget by remember { mutableStateOf<Pair<String?, HKIFindDevicesWidget>?>(null) }
    var pendingFindDevicesWidgetContainerId by remember { mutableStateOf<String?>(null) }
    var editingF1Widget by remember { mutableStateOf<Pair<String?, HKIF1Widget>?>(null) }
    var editingTodoWidget by remember { mutableStateOf<Pair<String?, HKITodoWidget>?>(null) }
    var pendingParcelsWidgetContainerId by remember { mutableStateOf<String?>(null) }
    var editingBatteryWidget by remember { mutableStateOf<Pair<String?, HKIBatteryCardWidget>?>(null) }
    var editingHomelabWidget by remember { mutableStateOf<Pair<String?, HKIHomelabWidget>?>(null) }
    var editingParcelsWidget by remember { mutableStateOf<Pair<String?, HKIParcelsWidget>?>(null) }
    var editingClimateCard by remember { mutableStateOf<Pair<String?, HKIClimateCardWidget>?>(null) }
    var editingClimateStack by remember { mutableStateOf<Pair<String?, HKIClimateStack>?>(null) }
    // Newly added cards awaiting their entity selection; created only once configured.
    var configuringEnergyCards by remember { mutableStateOf<List<Pair<String?, HKIEnergyCardWidget>>>(emptyList()) }
    var configuringClimateCards by remember { mutableStateOf<List<Pair<String?, HKIClimateCardWidget>>>(emptyList()) }
    var editingMediaPlayerWidget by remember { mutableStateOf<Pair<String?, HKIMediaPlayerWidget>?>(null) }
    var editingMarkdownWidget by remember { mutableStateOf<Pair<String?, HKIMarkdownWidget>?>(null) }
    var editingIframeWidget by remember { mutableStateOf<Pair<String?, HKIIframeWidget>?>(null) }
    var editingClockWidget by remember { mutableStateOf<Pair<String?, HKIClockWidget>?>(null) }
    var editingSensorGraphWidget by remember { mutableStateOf<Pair<String?, HKISensorGraphWidget>?>(null) }
    var editingSensorGraphStack by remember { mutableStateOf<Pair<String?, HKISensorGraphStack>?>(null) }
    var pendingMediaPlayerWidgetContainerId by remember { mutableStateOf<String?>(null) }
    var pendingSensorGraphWidgetContainerId by remember { mutableStateOf<String?>(null) }
    var pendingSensorGraphStackContainerId by remember { mutableStateOf<String?>(null) }
    var pendingCalendarWidgetContainerId by remember { mutableStateOf<String?>(null) }
    var selectedChildStackSettings by remember { mutableStateOf<Pair<String, HKIButtonStack>?>(null) }
    var orderingStack by remember { mutableStateOf<Pair<String?, HKIButtonStack>?>(null) }
    var selectedChildButtonSettings by remember { mutableStateOf<Triple<String, HKIButtonStack, String>?>(null) }
    var editingChildEmptyStack by remember { mutableStateOf<Pair<String, HKIEmptyStack>?>(null) }
    var editingChildSubtitle by remember { mutableStateOf<Pair<String, HKISubtitleWidget>?>(null) }
    var editingChildWeather by remember { mutableStateOf<Pair<String, HKIWeatherWidget>?>(null) }
    var selectedGenericEntity by remember { mutableStateOf<HAEntity?>(null) }
    var selectedLightEntity by remember { mutableStateOf<HAEntity?>(null) }
    var selectedClimateEntity by remember { mutableStateOf<HAEntity?>(null) }
    var selectedLockEntity by remember { mutableStateOf<HAEntity?>(null) }
    var selectedCoverEntity by remember { mutableStateOf<HAEntity?>(null) }
    var selectedCameraId by remember { mutableStateOf<String?>(null) }
    var selectedCameraStack by remember { mutableStateOf<HKIButtonStack?>(null) }
    // Universal stack dialog state
    var selectedStackEntities by remember { mutableStateOf<List<HAEntity>>(emptyList()) }
    var selectedStackConfigs by remember { mutableStateOf<Map<String, HKIButtonConfig>>(emptyMap()) }
    var selectedStackStart by remember { mutableIntStateOf(0) }
    var selectedBadgeStack by remember { mutableStateOf<HKIButtonStack?>(null) }
    var selectedFanEntity by remember { mutableStateOf<HAEntity?>(null) }
    var selectedFanConfig by remember { mutableStateOf<HKIButtonConfig?>(null) }
    var selectedHumidifierEntity by remember { mutableStateOf<HAEntity?>(null) }
    var selectedHumidifierConfig by remember { mutableStateOf<HKIButtonConfig?>(null) }
    var selectedAlarmEntity by remember { mutableStateOf<HAEntity?>(null) }
    var selectedAlarmConfig by remember { mutableStateOf<HKIButtonConfig?>(null) }
    var selectedVacuumEntityId by remember { mutableStateOf<String?>(null) }
    var selectedMediaPlayerId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.fetchRegistries()
        if (viewModel.entities.value.isEmpty()) viewModel.refreshEntities(isSilent = true, includeDashboardRefresh = false)
    }
    // Read at tap time rather than captured during composition, so click handlers never make the
    // screen depend on the live entity list (see rememberEntityCatalog). Reading on invocation is
    // also strictly fresher than whatever the last recomposition happened to capture.
    fun entityCatalogNow(): List<HAEntity> = mergeEntityCatalog(viewModel.entities.value, entityRegistry)

    fun newButtonStack(title: String?, icon: String?) = HKIButtonStack(id = UUID.randomUUID().toString(), title = title, icon = icon, columns = 3, isSquare = true)
    fun newCameraStack(title: String?, icon: String?) = HKIButtonStack(id = UUID.randomUUID().toString(), title = title, icon = icon, columns = 2, isSquare = true, stackType = "camera")
    fun newVacuumStack(title: String?, icon: String?) = HKIButtonStack(id = UUID.randomUUID().toString(), title = title, icon = icon, columns = 2, isSquare = true, stackType = "vacuum")
    fun newWeatherStack(title: String?, icon: String?) = HKIButtonStack(id = UUID.randomUUID().toString(), title = title, icon = icon, columns = 1, isSquare = false, showBadge = false, cornerRadius = 24, stackType = "weather")
    val adaptiveLightingTitle = stringResource(R.string.ui_adaptive_lighting_e2cffbd)
    fun newAdaptiveLightingWidget() = HKIButtonStack(
        id = UUID.randomUUID().toString(),
        title = adaptiveLightingTitle,
        icon = "auto-awesome",
        isSquare = false,
        stackType = "adaptive_lighting",
        buttonStyle = "tile",
        collapsible = false
    )
    fun newEmptyStack() = HKIEmptyStack(id = UUID.randomUUID().toString())
    // Half width and square: the footprint of a normal button widget, which is what it stands in for.
    fun newSpacerWidget() = HKISingleEntityWidget(
        id = UUID.randomUUID().toString(),
        entityId = newSpacerEntityId(),
        kind = "button",
        width = "half",
        isSquare = true
    )
    // A button with no entity: everything it does comes from its configured actions.
    fun newActionWidget() = HKISingleEntityWidget(
        id = UUID.randomUUID().toString(),
        entityId = newActionItemId(),
        kind = "button",
        width = "half",
        isSquare = true
    )
    fun newSingleEntityWidget(kind: String, entityId: String, config: HKIButtonConfig = HKIButtonConfig()) =
        HKISingleEntityWidget(id = UUID.randomUUID().toString(), entityId = entityId, kind = kind, isSquare = kind != "camera", config = config)
    fun newCalendarWidget(entityIds: List<String>) = HKICalendarWidget(id = UUID.randomUUID().toString(), entityIds = entityIds, width = "full")
    fun newWasteWidget(entityIds: List<String>) = HKIWasteCollectionWidget(id = UUID.randomUUID().toString(), entityIds = entityIds, width = "full")
    fun newFindDevicesWidget(entityIds: List<String>) = HKIFindDevicesWidget(id = UUID.randomUUID().toString(), entityIds = entityIds, width = "full")
    fun newF1Widget() = HKIF1Widget(id = UUID.randomUUID().toString(), width = "full")
    fun newTodoWidget() = HKITodoWidget(id = UUID.randomUUID().toString(), width = "full")
    val defaultMarkdownContent = stringResource(R.string.home_default_markdown_content)
    val customCameraDefaultName = stringResource(R.string.custom_camera_default_name)
    fun newMarkdownWidget() = HKIMarkdownWidget(
        id = UUID.randomUUID().toString(),
        content = defaultMarkdownContent
    )
    fun newIframeWidget() = HKIIframeWidget(id = UUID.randomUUID().toString())
    fun newClockWidget() = HKIClockWidget(id = UUID.randomUUID().toString())
    fun addChildToSwipingStack(stackId: String, child: HKIRoomWidget) {
        val swipe = homeWidgets.filterIsInstance<HKISwipingStack>().find { it.id == stackId }
        val empty = homeWidgets.filterIsInstance<HKIEmptyStack>().find { it.id == stackId }
        when {
            swipe != null -> viewModel.updateWidget(HOME_WIDGET_AREA, swipe.copy(widgets = swipe.widgets + child))
            empty != null -> viewModel.updateWidget(HOME_WIDGET_AREA, empty.copy(widgets = empty.widgets + child))
        }
    }
    fun updateChildInSwipingStack(stackId: String, child: HKIRoomWidget) {
        val swipe = homeWidgets.filterIsInstance<HKISwipingStack>().find { it.id == stackId }
        val empty = homeWidgets.filterIsInstance<HKIEmptyStack>().find { it.id == stackId }
        when {
            swipe != null -> viewModel.updateWidget(HOME_WIDGET_AREA, swipe.copy(widgets = swipe.widgets.map { if (it.id == child.id) child else it }))
            empty != null -> viewModel.updateWidget(HOME_WIDGET_AREA, empty.copy(widgets = empty.widgets.map { if (it.id == child.id) child else it }))
        }
    }
    fun deleteChildFromSwipingStack(stackId: String, childId: String) {
        val swipe = homeWidgets.filterIsInstance<HKISwipingStack>().find { it.id == stackId }
        val empty = homeWidgets.filterIsInstance<HKIEmptyStack>().find { it.id == stackId }
        when {
            swipe != null -> viewModel.updateWidget(HOME_WIDGET_AREA, swipe.copy(widgets = swipe.widgets.filterNot { it.id == childId }))
            empty != null -> viewModel.updateWidget(HOME_WIDGET_AREA, empty.copy(widgets = empty.widgets.filterNot { it.id == childId }))
        }
    }

    fun openStackDialog(stack: HKIButtonStack, entityId: String) {
        // Stacks no longer aggregate: open just the tapped entity (aggregation lives in the badge bar).
        val entities = entityCatalogNow()
        val tapped = entities.find { it.entity_id == entityId } ?: return
        selectedStackEntities = listOf(tapped)
        selectedStackConfigs = stack.buttonConfigs
        selectedStackStart = 0
    }

    fun openEntityDialog(entityId: String, stack: HKIButtonStack? = null) {
        val entities = entityCatalogNow()
        if (entityId.startsWith("fan.")) {
            selectedFanEntity = entities.find { it.entity_id == entityId }
            selectedFanConfig = stack?.buttonConfigs?.get(entityId)
            return
        }
        if (entityId.startsWith("humidifier.")) {
            selectedHumidifierEntity = entities.find { it.entity_id == entityId }
            selectedHumidifierConfig = stack?.buttonConfigs?.get(entityId)
            return
        }
        if (entityId.startsWith("alarm_control_panel.")) {
            selectedAlarmEntity = entities.find { it.entity_id == entityId }
            selectedAlarmConfig = stack?.buttonConfigs?.get(entityId)
            return
        }
        if (entityId.startsWith("person.")) {
            selectedPerson = entities.find { it.entity_id == entityId }
            return
        }
        if (entityId.startsWith("vacuum.")) {
            selectedVacuumEntityId = entityId
            return
        }
        if (entityId.startsWith("media_player.")) {
            selectedMediaPlayerId = entityId
            return
        }
        if (stack != null && stack.stackType != "camera") {
            openStackDialog(stack, entityId)
            return
        }
        entities.find { it.entity_id == entityId }?.let { entity ->
            when {
                entity.entity_id.startsWith("camera.") -> { selectedCameraId = entityId; selectedCameraStack = null }
                // Route entities with a rich domain dialog to it, instead of the on/off generic one.
                entity.entity_id.startsWith("light.") && entity.supportsBrightness -> selectedLightEntity = entity
                entity.entity_id.startsWith("climate.") -> selectedClimateEntity = entity
                entity.entity_id.startsWith("lock.") -> selectedLockEntity = entity
                entity.entity_id.startsWith("cover.") -> selectedCoverEntity = entity
                else -> selectedGenericEntity = entity
            }
        }
    }

    // Runs a single-entity widget's configured tap/hold/double action (falls back to opening the
    // entity dialog for more_info / cameras).
    fun runSingleWidgetAction(widget: HKISingleEntityWidget, trigger: String) {
        if (widget.kind == "camera") { selectedCameraId = widget.entityId; return }
        val action = viewModel.resolveButtonAction(widget.config, widget.entityId, trigger)
        handleActionOutcome(
            viewModel.executeAction(action, widget.entityId, trigger), context, navController
        ) { openEntityDialog(it, null) }
    }

    val itemClipboard = rememberItemClipboard(viewModel, isEditMode && !aestheticsOnly)
    @Composable
    fun RenderSwipingChild(
        parent: HKISwipingStack,
        child: HKIRoomWidget,
        modifier: Modifier = Modifier,
        styleOverride: WidgetStyleOverride? = null
    ) {
        Box(modifier) {
        CopyableWidget(child) {
        when (child) {
            is HKIButtonStack -> ButtonStackItem(
                stack = styleOverride?.let { child.copy(isSquare = it.isSquare, cornerRadius = it.cornerRadius, width = "full") } ?: child,
                viewModel = viewModel,
                currentUrl = currentUrl,
                accessToken = accessToken,
                isEditMode = isEditMode,
                onEntityClick = { entityId ->
                    if (!isEditMode) handleActionOutcome(
                        viewModel.performButtonAction(HOME_WIDGET_AREA, child.id, entityId, "tap"), context, navController
                    ) { openEntityDialog(it, child) }
                },
                onEntityDoubleClick = { entityId ->
                    if (!isEditMode) handleActionOutcome(
                        viewModel.performButtonAction(HOME_WIDGET_AREA, child.id, entityId, "double"), context, navController
                    ) { openEntityDialog(it, child) }
                },
                onEntityLongClick = { entityId ->
                    if (!isEditMode) handleActionOutcome(
                        viewModel.performButtonAction(HOME_WIDGET_AREA, child.id, entityId, "hold"), context, navController
                    ) { openEntityDialog(it, child) }
                },
                onBadgeClick = {},
                onSettingsClick = { selectedChildStackSettings = parent.id to child },
                onToggleCollapsed = { updateChildInSwipingStack(parent.id, child.copy(isCollapsed = !(child.isCollapsed ?: child.defaultCollapsed))) },
                onDeleteClick = { deleteChildFromSwipingStack(parent.id, child.id) },
                onHideClick = { updateChildInSwipingStack(parent.id, child.copy(isHidden = !child.isHidden)) },
                onAddClick = { addingToNestedStack = parent.id to child.id },
                onManageOrder = { orderingStack = parent.id to child },
                onButtonSettings = { entityId -> selectedChildButtonSettings = Triple(parent.id, child, entityId) },
                onRemoveEntity = { entityId -> updateChildInSwipingStack(parent.id, child.copy(entityIds = child.entityIds - entityId)) },
                onCameraClick = { entityId -> selectedCameraId = entityId; selectedCameraStack = child },
                onReorderEntities = { from, to ->
                    updateChildInSwipingStack(parent.id, child.copy(entityIds = child.entityIds.toMutableList().apply { add(to, removeAt(from)) }))
                }
            )
            is HKISubtitleWidget -> SubtitleWidget(child.copy(width = "full"), isEditMode, onDelete = { deleteChildFromSwipingStack(parent.id, child.id) }, onSettings = { editingChildSubtitle = parent.id to child })
            is HKIWeatherWidget -> WeatherRoomWidget(
                widget = styleOverride?.let { child.copy(width = "full", cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                viewModel = viewModel,
                isEditMode = isEditMode,
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingChildWeather = parent.id to child }
            )
            is HKICalendarWidget -> CalendarWidgetItem(
                widget = styleOverride?.let { child.copy(width = "full", isSquare = it.isSquare, cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                viewModel = viewModel,
                isEditMode = isEditMode,
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingCalendarWidget = parent.id to child }
            )
            is HKIBatteryCardWidget -> BatteryCardWidgetItem(
                widget = styleOverride?.let { child.copy(width = "full", isSquare = it.isSquare, cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                viewModel = viewModel,
                registry = entityRegistry,
                devices = deviceRegistry,
                isEditMode = isEditMode,
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingBatteryWidget = parent.id to child }
            )
            is HKIHomelabWidget -> HomelabWidgetItem(
                widget = styleOverride?.let { child.copy(width = "full", isSquare = it.isSquare, cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                viewModel = viewModel,
                isEditMode = isEditMode,
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingHomelabWidget = parent.id to child }
            )
            is HKIWasteCollectionWidget -> WasteCollectionWidgetItem(
                widget = styleOverride?.let { child.copy(width = "full", isSquare = it.isSquare, cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                viewModel = viewModel,
                isEditMode = isEditMode,
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingWasteWidget = parent.id to child },
                onUpdate = { updateChildInSwipingStack(parent.id, it) }
            )
            is HKIF1Widget -> F1WidgetItem(
                widget = styleOverride?.let { child.copy(width = "full", isSquare = it.isSquare, cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                viewModel = viewModel,
                isEditMode = isEditMode,
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingF1Widget = parent.id to child },
                onUpdate = { updateChildInSwipingStack(parent.id, it) }
            )
            is HKITodoWidget -> TodoWidgetItem(
                widget = styleOverride?.let { child.copy(width = "full", isSquare = it.isSquare, cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                viewModel = viewModel,
                isEditMode = isEditMode,
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingTodoWidget = parent.id to child },
                onUpdate = { updateChildInSwipingStack(parent.id, it) }
            )
            is HKIFindDevicesWidget -> FindDevicesWidgetItem(
                widget = styleOverride?.let { child.copy(width = "full", isSquare = it.isSquare, cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                viewModel = viewModel,
                isEditMode = isEditMode,
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingFindDevicesWidget = parent.id to child },
                onUpdate = { updateChildInSwipingStack(parent.id, it) }
            )
            is HKIParcelsWidget -> ParcelsWidgetItem(
                widget = styleOverride?.let { child.copy(width = "full", isSquare = it.isSquare, cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                viewModel = viewModel, isEditMode = isEditMode,
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingParcelsWidget = parent.id to child }
            )
            is HKIClimateCardWidget -> ClimateCardWidgetItem(
                widget = styleOverride?.let { child.copy(width = "full", cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                viewModel = viewModel,
                isEditMode = isEditMode,
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingClimateCard = parent.id to child }
            )
            is HKIClimateStack -> ClimateStackWidgetItem(
                stack = styleOverride?.let { child.copy(width = "full", cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                viewModel = viewModel,
                isEditMode = isEditMode,
                onToggleCollapsed = { updateChildInSwipingStack(parent.id, child.copy(isCollapsed = !(child.isCollapsed ?: child.defaultCollapsed))) },
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingClimateStack = parent.id to child }
            )
            is HKIMediaPlayerWidget -> MediaPlayerWidgetItem(
                widget = styleOverride?.let { child.copy(width = "full", isSquare = it.isSquare, cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                viewModel = viewModel,
                isEditMode = isEditMode,
                onOpen = { entityId -> openEntityDialog(entityId, null) },
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingMediaPlayerWidget = parent.id to child }
            )
            is HKIMarkdownWidget -> MarkdownWidgetItem(
                widget = styleOverride?.let { child.copy(width = "full", isSquare = it.isSquare, cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                isEditMode = isEditMode,
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingMarkdownWidget = parent.id to child },
                currentUrl = currentUrl
            )
            is HKIIframeWidget -> IframeWidgetItem(
                widget = styleOverride?.let { child.copy(width = "full", cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                isEditMode = isEditMode,
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingIframeWidget = parent.id to child },
            )
            is HKIClockWidget -> ClockWidgetItem(
                widget = styleOverride?.let { child.copy(width = "full", isSquare = it.isSquare, cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                isEditMode = isEditMode,
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingClockWidget = parent.id to child },
            )
            is HKISensorGraphWidget -> SensorGraphWidgetItem(
                widget = styleOverride?.let { child.copy(width = "full", isSquare = it.isSquare, cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                viewModel = viewModel,
                isEditMode = isEditMode,
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingSensorGraphWidget = parent.id to child }
            )
            is HKISensorGraphStack -> SensorGraphStackWidgetItem(
                stack = styleOverride?.let { child.copy(width = "full", cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                viewModel = viewModel,
                isEditMode = isEditMode,
                onToggleCollapsed = { updateChildInSwipingStack(parent.id, child.copy(isCollapsed = !(child.isCollapsed ?: child.defaultCollapsed))) },
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingSensorGraphStack = parent.id to child }
            )
            is HKISingleEntityWidget -> SingleEntityWidgetItem(
                widget = styleOverride?.let { child.copy(width = "full", isSquare = it.isSquare, cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                viewModel = viewModel,
                currentUrl = currentUrl,
                accessToken = accessToken,
                isEditMode = isEditMode,
                onEntityClick = { runSingleWidgetAction(child, "tap") },
                onEntityDoubleClick = { runSingleWidgetAction(child, "double") },
                onEntityLongClick = { runSingleWidgetAction(child, "hold") },
                onDeleteClick = { deleteChildFromSwipingStack(parent.id, child.id) },
                onHideClick = { updateChildInSwipingStack(parent.id, child.copy(isHidden = !child.isHidden)) },
                onSettingsClick = { selectedSingleWidgetSettings = parent.id to child }
            )
            is HKISwipingStack -> EmptyStackHint()
            is HKIEnergyCardWidget -> EnergyCardWidgetItem(
                widget = child.copy(width = "full"),
                viewModel = viewModel,
                isEditMode = isEditMode,
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingEnergyCard = parent.id to child }
            )
            is HKIEnergyStack -> EnergyStackWidgetItem(
                stack = child.copy(width = "full"),
                viewModel = viewModel,
                isEditMode = isEditMode,
                onToggleCollapsed = { updateChildInSwipingStack(parent.id, child.copy(isCollapsed = !(child.isCollapsed ?: child.defaultCollapsed))) },
                onDelete = { deleteChildFromSwipingStack(parent.id, child.id) },
                onSettings = { editingEnergyStack = parent.id to child }
            )
            is HKIEmptyStack -> EmptyStackItem(
                stack = styleOverride?.let { child.copy(width = "full", isSquare = it.isSquare, cornerRadius = it.cornerRadius) } ?: child.copy(width = "full"),
                isEditMode = isEditMode,
                onSettingsClick = { editingChildEmptyStack = parent.id to child },
                onToggleCollapsed = { updateChildInSwipingStack(parent.id, child.copy(isCollapsed = !(child.isCollapsed ?: child.defaultCollapsed))) },
                onDeleteClick = { deleteChildFromSwipingStack(parent.id, child.id) },
                onHideClick = { updateChildInSwipingStack(parent.id, child.copy(isHidden = !child.isHidden)) },
                onAddClick = { addingToSwipingStackId = child.id },
                content = { grandChild, childModifier ->
                    RenderSwipingChild(
                        parent,
                        grandChild,
                        childModifier,
                        null
                    )
                }
            )
            // A widget type this app build doesn't recognize (yet) — e.g. from a family dashboard
            // shared by someone on a newer version. Skipped rather than crashing; it reappears once
            // the app updates.
            is HKIUnknownWidget -> {}
        }
        }
        }
    }

    // Inside a popup the canvas sits in a dialog that already handles insets, so the extra room the
    // page leaves for the nav bar, add-widget button, and media player would only waste space.
    val mediaPlayerInset = com.jimz011apps.hki7.ui.components.LocalMediaPlayerBarInset.current
    val gridBottomPadding = if (embedded) 16.dp else 96.dp + mediaPlayerInset
    val editGridBottomPadding = if (embedded) 76.dp else 156.dp + mediaPlayerInset
    val addWidgetVerticalPadding = if (embedded) 12.dp else 87.dp
    val addWidgetBottomPadding = if (embedded) 12.dp else 87.dp + mediaPlayerInset
    val pageBody: @Composable (PaddingValues) -> Unit = { padding ->
        BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(padding)) {
            // Number of full-width columns. Scales up on larger screens (fold/tablet)
            // so widgets tile into several columns instead of one wide stack.
            val widgetColumnCount = responsiveDashboardColumnCount(maxWidth)
            // Six grid cells per column so widgets can span a full column (6), half (3), or third (2).
            val widgetGridColumns = widgetColumnCount * 6
            fun widgetSpan(widget: HKIRoomWidget): Int = when (widget.width) {
                "third" -> 2
                "half" -> 3
                else -> 6
            }
            // Lines up the cards that share a row; see [dashboardRowHeights].
            val rowHeights = remember(homeWidgets, renderedHomeWidgets, isEditMode, widgetColumnCount, maxWidth) {
                dashboardRowHeights(
                    widgets = if (isEditMode) homeWidgets else renderedHomeWidgets,
                    span = ::widgetSpan,
                    columnCount = widgetColumnCount,
                    gridColumns = widgetGridColumns,
                    gridWidth = maxWidth - 32.dp,
                    spacing = 14.dp
                )
            }
            Column(modifier = Modifier.fillMaxSize()) {
                if (renderedHomeWidgets.isEmpty() && !isEditMode) {
                    EmptyEditHint(
                        Modifier.weight(1f),
                        when {
                            embedded -> stringResource(R.string.popup_empty)
                            customPage == null -> stringResource(R.string.home_empty)
                            else -> stringResource(R.string.custom_page_empty)
                        }
                    )
                } else if (!isEditMode) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(widgetGridColumns),
                        state = widgetGridState,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = gridBottomPadding),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(
                            count = renderedHomeWidgets.size,
                            key = { index -> renderedHomeWidgets[index].id },
                            contentType = { index -> renderedHomeWidgets[index]::class.simpleName ?: "widget" },
                            span = { index -> GridItemSpan(widgetSpan(renderedHomeWidgets[index])) }
                        ) { index ->
                            val widget = renderedHomeWidgets[index]
                            CompositionLocalProvider(LocalWidgetRowHeight provides rowHeights[widget.id]) {
                            when (widget) {
                                is HKIButtonStack -> ButtonStackItem(
                                stack = widget,
                                viewModel = viewModel,
                                currentUrl = currentUrl,
                                isEditMode = false,
                                onEntityClick = {
                                    if (widget.stackType == "vacuum") {
                                        openStackDialog(widget, it)
                                    } else handleActionOutcome(
                                        viewModel.performButtonAction(HOME_WIDGET_AREA, widget.id, it, "tap"), context, navController
                                    ) { eid ->
                                        if (widget.stackType == "camera") { selectedCameraId = eid; selectedCameraStack = widget }
                                        else openEntityDialog(eid, widget)
                                    }
                                },
                                onEntityDoubleClick = {
                                    handleActionOutcome(
                                        viewModel.performButtonAction(HOME_WIDGET_AREA, widget.id, it, "double"), context, navController
                                    ) { eid ->
                                        if (widget.stackType == "camera") { selectedCameraId = eid; selectedCameraStack = widget }
                                        else openEntityDialog(eid, widget)
                                    }
                                },
                                onEntityLongClick = {
                                    handleActionOutcome(
                                        viewModel.performButtonAction(HOME_WIDGET_AREA, widget.id, it, "hold"), context, navController
                                    ) { eid ->
                                        if (widget.stackType == "camera") { selectedCameraId = eid; selectedCameraStack = widget }
                                        else openEntityDialog(eid, widget)
                                    }
                                },
                                onBadgeClick = { selectedBadgeStack = widget },
                                onSettingsClick = {},
                                onToggleCollapsed = { viewModel.updateWidget(HOME_WIDGET_AREA, widget.copy(isCollapsed = !(widget.isCollapsed ?: widget.defaultCollapsed))) },
                                onDeleteClick = {},
                                onHideClick = {},
                                onAddClick = {},
                                onButtonSettings = {},
                                onRemoveEntity = {},
                                onCameraClick = { entityId -> selectedCameraId = entityId; selectedCameraStack = widget },
                                onReorderEntities = { _, _ -> }
                                )
                                is HKISubtitleWidget -> SubtitleWidget(widget, false, onDelete = {}, onSettings = {})
                                is HKIWeatherWidget -> WeatherRoomWidget(
                                    widget = widget,
                                    viewModel = viewModel,
                                    isEditMode = false,
                                    onDelete = {},
                                    onSettings = {}
                                )
                                is HKICalendarWidget -> CalendarWidgetItem(
                                    widget = widget,
                                    viewModel = viewModel,
                                    isEditMode = false,
                                    onDelete = {},
                                    onSettings = {}
                                )
                                is HKISingleEntityWidget -> SingleEntityWidgetItem(
                                    widget = widget,
                                    viewModel = viewModel,
                                    currentUrl = currentUrl,
                                    accessToken = accessToken,
                                    isEditMode = false,
                                    onEntityClick = { runSingleWidgetAction(widget, "tap") },
                                    onEntityDoubleClick = { runSingleWidgetAction(widget, "double") },
                                    onEntityLongClick = { runSingleWidgetAction(widget, "hold") },
                                    onDeleteClick = {},
                                    onHideClick = {},
                                    onSettingsClick = {}
                                )
                                is HKISwipingStack -> SwipingStackItem(
                                    stack = widget,
                                    isEditMode = false,
                                    onSettingsClick = {},
                                    onToggleCollapsed = { viewModel.updateWidget(HOME_WIDGET_AREA, widget.copy(isCollapsed = !(widget.isCollapsed ?: widget.defaultCollapsed))) },
                                    onDeleteClick = {},
                                    onHideClick = {},
                                    onAddClick = {},
                                    content = { child -> RenderSwipingChild(widget, child) }
                                )
                                is HKIEmptyStack -> EmptyStackItem(
                                    stack = widget,
                                    isEditMode = false,
                                    onSettingsClick = {},
                                    onToggleCollapsed = { viewModel.updateWidget(HOME_WIDGET_AREA, widget.copy(isCollapsed = !(widget.isCollapsed ?: widget.defaultCollapsed))) },
                                    onDeleteClick = {},
                                    onHideClick = {},
                                    onAddClick = {},
                                    content = { child, childModifier ->
                                        RenderSwipingChild(
                                            HKISwipingStack(id = widget.id, widgets = widget.widgets),
                                            child,
                                            childModifier,
                                            null
                                        )
                                    }
                                )
                                is HKIEnergyCardWidget -> EnergyCardWidgetItem(
                                    widget = widget, viewModel = viewModel, isEditMode = false,
                                    onDelete = {}, onSettings = {}
                                )
                                is HKIBatteryCardWidget -> BatteryCardWidgetItem(
                                    widget = widget,
                                    viewModel = viewModel,
                                    registry = entityRegistry,
                                    devices = deviceRegistry,
                                    isEditMode = false,
                                    onDelete = {},
                                    onSettings = {}
                                )
                                is HKIHomelabWidget -> HomelabWidgetItem(
                                    widget = widget, viewModel = viewModel, isEditMode = false,
                                    onDelete = {}, onSettings = {}
                                )
                                is HKIWasteCollectionWidget -> WasteCollectionWidgetItem(
                                    widget = widget, viewModel = viewModel, isEditMode = false,
                                    onDelete = {}, onSettings = {}, onUpdate = {}
                                )
                                is HKIF1Widget -> F1WidgetItem(
                                    widget = widget, viewModel = viewModel, isEditMode = false,
                                    onDelete = {}, onSettings = {}, onUpdate = {}
                                )
                                is HKITodoWidget -> TodoWidgetItem(
                                    widget = widget, viewModel = viewModel, isEditMode = false,
                                    onDelete = {}, onSettings = {},
                                    onUpdate = { viewModel.updateWidget(HOME_WIDGET_AREA, it) }
                                )
                                is HKIFindDevicesWidget -> FindDevicesWidgetItem(
                                    widget = widget, viewModel = viewModel, isEditMode = false,
                                    onDelete = {}, onSettings = {}, onUpdate = {}
                                )
                                is HKIParcelsWidget -> ParcelsWidgetItem(
                                    widget = widget, viewModel = viewModel, isEditMode = false,
                                    onDelete = {}, onSettings = {}
                                )
                                is HKIEnergyStack -> EnergyStackWidgetItem(
                                    stack = widget, viewModel = viewModel, isEditMode = false,
                                    onToggleCollapsed = { viewModel.updateWidget(HOME_WIDGET_AREA, widget.copy(isCollapsed = !(widget.isCollapsed ?: widget.defaultCollapsed))) },
                                    onDelete = {}, onSettings = {}
                                )
                                is HKIClimateCardWidget -> ClimateCardWidgetItem(
                                    widget = widget, viewModel = viewModel, isEditMode = false,
                                    onDelete = {}, onSettings = {}
                                )
                                is HKIClimateStack -> ClimateStackWidgetItem(
                                    stack = widget, viewModel = viewModel, isEditMode = false,
                                    onToggleCollapsed = { viewModel.updateWidget(HOME_WIDGET_AREA, widget.copy(isCollapsed = !(widget.isCollapsed ?: widget.defaultCollapsed))) },
                                    onDelete = {}, onSettings = {}
                                )
                                is HKIMediaPlayerWidget -> MediaPlayerWidgetItem(
                                    widget = widget, viewModel = viewModel, isEditMode = false,
                                    onOpen = { entityId -> openEntityDialog(entityId, null) },
                                    onDelete = {}, onSettings = {}
                                )
                                is HKIMarkdownWidget -> MarkdownWidgetItem(
                                    widget = widget, isEditMode = false,
                                    onDelete = {}, onSettings = {}, currentUrl = currentUrl
                                )
                                is HKIIframeWidget -> IframeWidgetItem(
                                    widget = widget, isEditMode = false, onDelete = {}, onSettings = {}
                                )
                                is HKIClockWidget -> ClockWidgetItem(
                                    widget = widget, isEditMode = false, onDelete = {}, onSettings = {}
                                )
                                is HKISensorGraphWidget -> SensorGraphWidgetItem(
                                    widget = widget, viewModel = viewModel, isEditMode = false,
                                    onDelete = {}, onSettings = {}
                                )
                                is HKISensorGraphStack -> SensorGraphStackWidgetItem(
                                    stack = widget, viewModel = viewModel, isEditMode = false,
                                    onToggleCollapsed = { viewModel.updateWidget(HOME_WIDGET_AREA, widget.copy(isCollapsed = !(widget.isCollapsed ?: widget.defaultCollapsed))) },
                                    onDelete = {}, onSettings = {}
                                )
                                // A widget type this app build doesn't recognize (yet) — e.g. from a
                                // family dashboard shared by someone on a newer version. Skipped
                                // rather than crashing; it reappears once the app updates.
                                is HKIUnknownWidget -> {}
                            }
                            }
                        }
                    }
                } else {
                    ReorderableGrid(
                        items = homeWidgets,
                        canReorder = true,
                        onReorder = { from, to -> viewModel.moveWidgetInArea(HOME_WIDGET_AREA, from, to) },
                        key = { it.id },
                        columns = GridCells.Fixed(widgetGridColumns),
                        span = { widgetSpan(it) },
                        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = editGridBottomPadding),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        axis = ReorderAxis.Vertical,
                        state = widgetGridState,
                        modifier = Modifier.weight(1f)
                    ) { widget, _ ->
                        CompositionLocalProvider(LocalWidgetRowHeight provides rowHeights[widget.id], LocalItemClipboard provides itemClipboard) {
                        CopyableWidget(widget) {
                        when (widget) {
                            is HKIButtonStack -> ButtonStackItem(
                            stack = widget,
                            viewModel = viewModel,
                            currentUrl = currentUrl,
                            isEditMode = isEditMode,
                            onEntityClick = {
                                if (widget.stackType == "vacuum") { openStackDialog(widget, it) }
                                else handleActionOutcome(
                                    viewModel.performButtonAction(HOME_WIDGET_AREA, widget.id, it, "tap"), context, navController
                                ) { eid ->
                                    if (widget.stackType == "camera") { selectedCameraId = eid; selectedCameraStack = widget }
                                    else openEntityDialog(eid, widget)
                                }
                            },
                            onEntityDoubleClick = {
                                handleActionOutcome(
                                    viewModel.performButtonAction(HOME_WIDGET_AREA, widget.id, it, "double"), context, navController
                                ) { eid ->
                                    if (widget.stackType == "camera") { selectedCameraId = eid; selectedCameraStack = widget }
                                    else openEntityDialog(eid, widget)
                                }
                            },
                            onEntityLongClick = {
                                handleActionOutcome(
                                    viewModel.performButtonAction(HOME_WIDGET_AREA, widget.id, it, "hold"), context, navController
                                ) { eid ->
                                    if (widget.stackType == "camera") { selectedCameraId = eid; selectedCameraStack = widget }
                                    else openEntityDialog(eid, widget)
                                }
                            },
                            onBadgeClick = { selectedBadgeStack = widget },
                            onSettingsClick = { editingStack = widget },
                            onToggleCollapsed = { viewModel.updateWidget(HOME_WIDGET_AREA, widget.copy(isCollapsed = !(widget.isCollapsed ?: widget.defaultCollapsed))) },
                            onDeleteClick = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                            onHideClick = { viewModel.updateWidget(HOME_WIDGET_AREA, widget.copy(isHidden = !widget.isHidden)) },
                            onAddClick = { addingToStackId = widget.id },
                            onManageOrder = { orderingStack = null to widget },
                            onButtonSettings = { entityId -> selectedButtonSettings = widget to entityId },
                            onRemoveEntity = { entityId -> viewModel.updateWidget(HOME_WIDGET_AREA, widget.copy(entityIds = widget.entityIds - entityId)) },
                            onCameraClick = { entityId ->
                                selectedCameraId = entityId
                                selectedCameraStack = widget
                            },
                            onReorderEntities = { from, to ->
                                viewModel.updateWidget(HOME_WIDGET_AREA, widget.copy(entityIds = widget.entityIds.toMutableList().apply { add(to, removeAt(from)) }))
                            }
                            )
                            is HKISubtitleWidget -> SubtitleWidget(
                                widget,
                                isEditMode,
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingSubtitle = widget }
                            )
                            is HKIWeatherWidget -> WeatherRoomWidget(
                                widget = widget,
                                viewModel = viewModel,
                                isEditMode = isEditMode,
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingWeather = widget }
                            )
                            is HKICalendarWidget -> CalendarWidgetItem(
                                widget = widget,
                                viewModel = viewModel,
                                isEditMode = isEditMode,
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingCalendarWidget = null to widget }
                            )
                            is HKISingleEntityWidget -> SingleEntityWidgetItem(
                                widget = widget,
                                viewModel = viewModel,
                                currentUrl = currentUrl,
                                accessToken = accessToken,
                                isEditMode = isEditMode,
                                onEntityClick = { runSingleWidgetAction(widget, "tap") },
                                onEntityDoubleClick = { runSingleWidgetAction(widget, "double") },
                                onEntityLongClick = { runSingleWidgetAction(widget, "hold") },
                                onDeleteClick = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onHideClick = { viewModel.updateWidget(HOME_WIDGET_AREA, widget.copy(isHidden = !widget.isHidden)) },
                                onSettingsClick = { selectedSingleWidgetSettings = null to widget }
                            )
                            is HKISwipingStack -> SwipingStackItem(
                                stack = widget,
                                isEditMode = isEditMode,
                                onSettingsClick = { editingSwipingStack = widget },
                                onToggleCollapsed = { viewModel.updateWidget(HOME_WIDGET_AREA, widget.copy(isCollapsed = !(widget.isCollapsed ?: widget.defaultCollapsed))) },
                                onDeleteClick = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onHideClick = { viewModel.updateWidget(HOME_WIDGET_AREA, widget.copy(isHidden = !widget.isHidden)) },
                                onAddClick = { addingToSwipingStackId = widget.id },
                                content = { child -> RenderSwipingChild(widget, child) }
                            )
                            is HKIEmptyStack -> EmptyStackItem(
                                stack = widget,
                                isEditMode = isEditMode,
                                onSettingsClick = { editingEmptyStack = widget },
                                onToggleCollapsed = { viewModel.updateWidget(HOME_WIDGET_AREA, widget.copy(isCollapsed = !(widget.isCollapsed ?: widget.defaultCollapsed))) },
                                onDeleteClick = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onHideClick = { viewModel.updateWidget(HOME_WIDGET_AREA, widget.copy(isHidden = !widget.isHidden)) },
                                onAddClick = { addingToSwipingStackId = widget.id },
                                content = { child, childModifier ->
                                    RenderSwipingChild(
                                        HKISwipingStack(id = widget.id, widgets = widget.widgets),
                                        child,
                                        childModifier,
                                        null
                                    )
                                }
                            )
                            is HKIEnergyCardWidget -> EnergyCardWidgetItem(
                                widget = widget, viewModel = viewModel, isEditMode = isEditMode,
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingEnergyCard = null to widget }
                            )
                            is HKIBatteryCardWidget -> BatteryCardWidgetItem(
                                widget = widget,
                                viewModel = viewModel,
                                registry = entityRegistry,
                                devices = deviceRegistry,
                                isEditMode = isEditMode,
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingBatteryWidget = null to widget }
                            )
                            is HKIHomelabWidget -> HomelabWidgetItem(
                                widget = widget,
                                viewModel = viewModel,
                                isEditMode = isEditMode,
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingHomelabWidget = null to widget }
                            )
                            is HKIWasteCollectionWidget -> WasteCollectionWidgetItem(
                                widget = widget,
                                viewModel = viewModel,
                                isEditMode = isEditMode,
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingWasteWidget = null to widget },
                                onUpdate = { viewModel.updateWidget(HOME_WIDGET_AREA, it) }
                            )
                            is HKIF1Widget -> F1WidgetItem(
                                widget = widget,
                                viewModel = viewModel,
                                isEditMode = isEditMode,
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingF1Widget = null to widget },
                                onUpdate = { viewModel.updateWidget(HOME_WIDGET_AREA, it) }
                            )
                            is HKITodoWidget -> TodoWidgetItem(
                                widget = widget,
                                viewModel = viewModel,
                                isEditMode = isEditMode,
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingTodoWidget = null to widget },
                                onUpdate = { viewModel.updateWidget(HOME_WIDGET_AREA, it) }
                            )
                            is HKIFindDevicesWidget -> FindDevicesWidgetItem(
                                widget = widget,
                                viewModel = viewModel,
                                isEditMode = isEditMode,
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingFindDevicesWidget = null to widget },
                                onUpdate = { viewModel.updateWidget(HOME_WIDGET_AREA, it) }
                            )
                            is HKIParcelsWidget -> ParcelsWidgetItem(
                                widget = widget, viewModel = viewModel, isEditMode = isEditMode,
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingParcelsWidget = null to widget }
                            )
                            is HKIEnergyStack -> EnergyStackWidgetItem(
                                stack = widget, viewModel = viewModel, isEditMode = isEditMode,
                                onToggleCollapsed = { viewModel.updateWidget(HOME_WIDGET_AREA, widget.copy(isCollapsed = !(widget.isCollapsed ?: widget.defaultCollapsed))) },
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingEnergyStack = null to widget }
                            )
                            is HKIClimateCardWidget -> ClimateCardWidgetItem(
                                widget = widget, viewModel = viewModel, isEditMode = isEditMode,
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingClimateCard = null to widget }
                            )
                            is HKIClimateStack -> ClimateStackWidgetItem(
                                stack = widget, viewModel = viewModel, isEditMode = isEditMode,
                                onToggleCollapsed = { viewModel.updateWidget(HOME_WIDGET_AREA, widget.copy(isCollapsed = !(widget.isCollapsed ?: widget.defaultCollapsed))) },
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingClimateStack = null to widget }
                            )
                            is HKIMediaPlayerWidget -> MediaPlayerWidgetItem(
                                widget = widget, viewModel = viewModel, isEditMode = isEditMode,
                                onOpen = { entityId -> openEntityDialog(entityId, null) },
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingMediaPlayerWidget = null to widget }
                            )
                            is HKIMarkdownWidget -> MarkdownWidgetItem(
                                widget = widget, isEditMode = isEditMode,
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingMarkdownWidget = null to widget },
                                currentUrl = currentUrl
                            )
                            is HKIIframeWidget -> IframeWidgetItem(
                                widget = widget, isEditMode = isEditMode,
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingIframeWidget = null to widget },
                            )
                            is HKIClockWidget -> ClockWidgetItem(
                                widget = widget, isEditMode = isEditMode,
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingClockWidget = null to widget },
                            )
                            is HKISensorGraphWidget -> SensorGraphWidgetItem(
                                widget = widget, viewModel = viewModel, isEditMode = isEditMode,
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingSensorGraphWidget = null to widget }
                            )
                            is HKISensorGraphStack -> SensorGraphStackWidgetItem(
                                stack = widget, viewModel = viewModel, isEditMode = isEditMode,
                                onToggleCollapsed = { viewModel.updateWidget(HOME_WIDGET_AREA, widget.copy(isCollapsed = !(widget.isCollapsed ?: widget.defaultCollapsed))) },
                                onDelete = { viewModel.deleteWidget(HOME_WIDGET_AREA, widget.id) },
                                onSettings = { editingSensorGraphStack = null to widget }
                            )
                            // A widget type this app build doesn't recognize (yet) — e.g. from a
                            // family dashboard shared by someone on a newer version. Skipped rather
                            // than crashing; it reappears once the app updates.
                            is HKIUnknownWidget -> {}
                        }
                        }
                        }
                    }
                }
            }
            // An embedded canvas has no page chrome to leave edit mode from, so it carries its own
            // Done button beside Add widget. Aesthetics-only editors get Done alone.
            val showDone = isEditMode && onEditDone != null
            if (isEditMode && (!aestheticsOnly || showDone)) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        // Lift clear of the system three-button nav bar (0 under gesture nav) so the
                        // button never overlaps it — matching the mini-media-player fix on the nav bar.
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            top = addWidgetVerticalPadding,
                            bottom = addWidgetBottomPadding
                        ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!aestheticsOnly) {
                        GradientActionButton(
                            onClick = { showAddWidget = true },
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .shadow(10.dp, itemCornerShape()),
                        ) {
                            Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.ui_add_widget_a9df350))
                        }
                    }
                    if (!aestheticsOnly) {
                        PasteWidgetButton(
                            viewModel = viewModel,
                            onPaste = { viewModel.pasteItemIntoArea(HOME_WIDGET_AREA) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (showDone) {
                        GradientActionButton(
                            onClick = { onEditDone() },
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .shadow(10.dp, itemCornerShape()),
                        ) {
                            Icon(Icons.Default.Check, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.dlg_done))
                        }
                    }
                }
            }
        }
    }

    if (embedded) {
        pageBody(PaddingValues(0.dp))
    } else {
        HKIPage(
            viewModel = viewModel,
            areaId = null,
            title = customPage?.name,
            subtitle = customPage?.subtitle,
            showPeople = customPage == null,
            onPeopleClick = { person -> selectedPerson = person },
            pageKey = customPage?.let { "custom_page_${it.id}" } ?: "home",
            pageSettingsTitle = customPage?.let {
                stringResource(R.string.custom_page_settings_title, it.name)
            } ?: stringResource(R.string.home_settings_title),
            customPage = customPage,
            onCustomPageSave = viewModel::updateCustomPage,
            showBadgeBar = customPage == null,
            showNotificationStatus = customPage == null,
            navController = navController,
            content = pageBody
        )
    }

    // Universal stack dialog
    if (selectedStackEntities.isNotEmpty()) {
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        val liveEntities = selectedStackEntities.map { e -> entities.find { it.entity_id == e.entity_id } ?: e }
        UniversalStackDialog(
            entities = liveEntities,
            startIndex = selectedStackStart,
            buttonConfigs = selectedStackConfigs,
            allEntities = entities,
            currentUrl = currentUrl,
            viewModel = viewModel,
            onDismiss = { selectedStackEntities = emptyList() }
        )
    }

    // Vacuum dialog: swipe between all vacuums in the same stack, with per-entity config.
    selectedVacuumEntityId?.let { vId ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        val nestedWidgets = homeWidgets.filterIsInstance<HKISwipingStack>().flatMap { it.widgets } +
            homeWidgets.filterIsInstance<HKIEmptyStack>().flatMap { it.widgets }
        val stack = (homeWidgets + nestedWidgets).filterIsInstance<HKIButtonStack>().find { it.entityIds.contains(vId) }
        val single = (homeWidgets + nestedWidgets).filterIsInstance<HKISingleEntityWidget>().find { it.entityId == vId }
        val vacEntities = (stack?.entityIds ?: listOf(vId))
            .filter { it.startsWith("vacuum.") }
            .mapNotNull { id -> entities.find { it.entity_id == id } }
        if (vacEntities.isNotEmpty()) {
            VacuumStackDialog(
                entities = vacEntities,
                startIndex = vacEntities.indexOfFirst { it.entity_id == vId }.coerceAtLeast(0),
                buttonConfigs = stack?.buttonConfigs ?: single?.let { mapOf(vId to it.config) } ?: emptyMap(),
                allEntities = entities,
                currentUrl = currentUrl,
                viewModel = viewModel,
                onDismiss = { selectedVacuumEntityId = null }
            )
        } else {
            selectedVacuumEntityId = null
        }
    }

    selectedMediaPlayerId?.let { id ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        val player = entities.find { it.entity_id == id }
        if (player != null) {
            com.jimz011apps.hki7.ui.components.HKIMediaPlayerDialog(player, viewModel, currentUrl) { selectedMediaPlayerId = null }
        } else {
            selectedMediaPlayerId = null
        }
    }

    // Badge list dialog
    selectedBadgeStack?.let { stack: HKIButtonStack ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        val live = stack.entityIds.mapNotNull { id -> entities.find { it.entity_id == id } }
        GroupEntityDialog(
            stack = stack,
            entities = live,
            viewModel = viewModel,
            onDismiss = { selectedBadgeStack = null }
        )
    }

    if (showAddWidget) {
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        AddRoomWidgetDialog(
            onDismiss = { showAddWidget = false },
            onAddStack = { title, icon -> viewModel.addStackToArea(HOME_WIDGET_AREA, title, icon); showAddWidget = false },
            onAddCameraStack = { (title, icon) -> viewModel.addCameraStackToArea(HOME_WIDGET_AREA, title, icon); showAddWidget = false },
            onAddVacuumStack = { (title, icon) -> viewModel.addVacuumStackToArea(HOME_WIDGET_AREA, title, icon); showAddWidget = false },
            onAddSubtitle = { text, icon -> viewModel.addSubtitleToArea(HOME_WIDGET_AREA, text, icon); showAddWidget = false },
            onAddWeatherStack = { (title, icon) -> viewModel.addWeatherStackToArea(HOME_WIDGET_AREA, title, icon); showAddWidget = false },
            onAddSwipingStack = { viewModel.addSwipingStackToArea(HOME_WIDGET_AREA); showAddWidget = false },
            onAddEmptyStack = { viewModel.addEmptyStackToArea(HOME_WIDGET_AREA); showAddWidget = false },
            onAddButtonWidget = { pendingSingleWidgetKind = "button"; pendingSingleWidgetContainerId = null; showAddWidget = false },
            onAddSpacerWidget = { viewModel.addWidgetToArea(HOME_WIDGET_AREA, newSpacerWidget()); showAddWidget = false },
            onAddActionWidget = {
                val widget = newActionWidget()
                viewModel.addWidgetToArea(HOME_WIDGET_AREA, widget)
                showAddWidget = false
                selectedSingleWidgetSettings = null to widget
            },
            onAddAdaptiveLightingWidget = if (entityRegistry.any { it.platform == "adaptive_lighting" }) {
                {
                    viewModel.addWidgetToArea(HOME_WIDGET_AREA, newAdaptiveLightingWidget())
                    showAddWidget = false
                }
            } else null,
            onAddCameraWidget = { pendingSingleWidgetKind = "camera"; pendingSingleWidgetContainerId = null; showAddWidget = false },
            onAddVacuumWidget = { pendingSingleWidgetKind = "vacuum"; pendingSingleWidgetContainerId = null; showAddWidget = false },
            onAddWeatherWidget = { pendingWeatherWidgetContainerId = "__top__"; showAddWidget = false },
            onAddCalendarWidget = { pendingCalendarWidgetContainerId = "__top__"; showAddWidget = false },
            onAddWasteWidget = { pendingWasteWidgetContainerId = "__top__"; showAddWidget = false },
            onAddFindDevicesWidget = { pendingFindDevicesWidgetContainerId = "__top__"; showAddWidget = false },
            onAddF1Widget = { viewModel.addWidgetToArea(HOME_WIDGET_AREA, newF1Widget()); showAddWidget = false },
            onAddTodoWidget = { viewModel.addWidgetToArea(HOME_WIDGET_AREA, newTodoWidget()); showAddWidget = false },
            onAddParcelsWidget = {
                pendingParcelsWidgetContainerId = "__top__"
                showAddWidget = false
            },
            onAddEnergyCard = { keys ->
                configuringEnergyCards = keys.map {
                    null to HKIEnergyCardWidget(id = UUID.randomUUID().toString(), cardKey = it, energyConfig = HKIEnergyConfig())
                }
            },
            onAddEnergyStack = { keys -> viewModel.addWidgetToArea(HOME_WIDGET_AREA, HKIEnergyStack(id = UUID.randomUUID().toString(), cardKeys = keys)) },
            onAddClimateCard = { keys ->
                configuringClimateCards = keys.map {
                    null to HKIClimateCardWidget(id = UUID.randomUUID().toString(), cardKey = it)
                }
            },
            onAddClimateStack = { keys -> viewModel.addWidgetToArea(HOME_WIDGET_AREA, HKIClimateStack(id = UUID.randomUUID().toString(), cardKeys = keys)) },
            onAddMediaPlayerWidget = {
                pendingMediaPlayerWidgetContainerId = "__top__"
                showAddWidget = false
            },
            onAddMarkdownWidget = {
                viewModel.addWidgetToArea(HOME_WIDGET_AREA, newMarkdownWidget())
                showAddWidget = false
            },
            onAddIframeWidget = {
                viewModel.addWidgetToArea(HOME_WIDGET_AREA, newIframeWidget())
                showAddWidget = false
            },
            onAddClockWidget = {
                viewModel.addWidgetToArea(HOME_WIDGET_AREA, newClockWidget())
                showAddWidget = false
            },
            onAddSensorGraphWidget = {
                pendingSensorGraphWidgetContainerId = "__top__"
                showAddWidget = false
            },
            onAddSensorGraphStack = {
                pendingSensorGraphStackContainerId = "__top__"
                showAddWidget = false
            },
            onAddBatteryCard = { useNotes ->
                viewModel.addWidgetToArea(HOME_WIDGET_AREA, HKIBatteryCardWidget(id = UUID.randomUUID().toString(), useBatteryNotes = useNotes))
                showAddWidget = false
            },
            homelabPlatforms = entityRegistry.mapNotNullTo(HashSet()) { e -> e.platform?.takeIf { e.disabled_by == null } }.apply { addAll(viewModel.configEntryDomains.value.ifEmpty { setOf(com.jimz011apps.hki7.data.IntegrationPlatform.RADIO_BROWSER) }); if (viewModel.isDemoMode()) add("nzbhydra") },
            onAddHomelabWidget = { kind ->
                viewModel.addWidgetToArea(HOME_WIDGET_AREA, newHomelabWidget(kind))
                showAddWidget = false
            },
            allEntities = entities
        )
    }

    addingToSwipingStackId?.let { stackId ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        AddRoomWidgetDialog(
            onDismiss = { addingToSwipingStackId = null },
            onAddStack = { title, icon -> addChildToSwipingStack(stackId, newButtonStack(title, icon)); addingToSwipingStackId = null },
            onAddCameraStack = { (title, icon) -> addChildToSwipingStack(stackId, newCameraStack(title, icon)); addingToSwipingStackId = null },
            onAddVacuumStack = { (title, icon) -> addChildToSwipingStack(stackId, newVacuumStack(title, icon)); addingToSwipingStackId = null },
            onAddSubtitle = { text, icon -> addChildToSwipingStack(stackId, HKISubtitleWidget(id = UUID.randomUUID().toString(), text = text, icon = icon)); addingToSwipingStackId = null },
            onAddWeatherStack = { (title, icon) -> addChildToSwipingStack(stackId, newWeatherStack(title, icon)); addingToSwipingStackId = null },
            onAddEmptyStack = { addChildToSwipingStack(stackId, newEmptyStack()); addingToSwipingStackId = null },
            onAddButtonWidget = { pendingSingleWidgetKind = "button"; pendingSingleWidgetContainerId = stackId; addingToSwipingStackId = null },
            onAddSpacerWidget = { addChildToSwipingStack(stackId, newSpacerWidget()); addingToSwipingStackId = null },
            onAddActionWidget = {
                val widget = newActionWidget()
                addChildToSwipingStack(stackId, widget)
                addingToSwipingStackId = null
                selectedSingleWidgetSettings = stackId to widget
            },
            onAddAdaptiveLightingWidget = if (entityRegistry.any { it.platform == "adaptive_lighting" }) {
                {
                    addChildToSwipingStack(stackId, newAdaptiveLightingWidget())
                    addingToSwipingStackId = null
                }
            } else null,
            onAddCameraWidget = { pendingSingleWidgetKind = "camera"; pendingSingleWidgetContainerId = stackId; addingToSwipingStackId = null },
            onAddVacuumWidget = { pendingSingleWidgetKind = "vacuum"; pendingSingleWidgetContainerId = stackId; addingToSwipingStackId = null },
            onAddWeatherWidget = { pendingWeatherWidgetContainerId = stackId; addingToSwipingStackId = null },
            onAddCalendarWidget = { pendingCalendarWidgetContainerId = stackId; addingToSwipingStackId = null },
            onAddWasteWidget = { pendingWasteWidgetContainerId = stackId; addingToSwipingStackId = null },
            onAddFindDevicesWidget = { pendingFindDevicesWidgetContainerId = stackId; addingToSwipingStackId = null },
            onAddF1Widget = { addChildToSwipingStack(stackId, newF1Widget()); addingToSwipingStackId = null },
            onAddTodoWidget = { addChildToSwipingStack(stackId, newTodoWidget()); addingToSwipingStackId = null },
            onAddParcelsWidget = {
                pendingParcelsWidgetContainerId = stackId
                addingToSwipingStackId = null
            },
            onAddEnergyCard = { keys ->
                configuringEnergyCards = keys.map {
                    stackId to HKIEnergyCardWidget(id = UUID.randomUUID().toString(), cardKey = it, energyConfig = HKIEnergyConfig())
                }
                addingToSwipingStackId = null
            },
            onAddEnergyStack = { keys -> addChildToSwipingStack(stackId, HKIEnergyStack(id = UUID.randomUUID().toString(), cardKeys = keys)) },
            onAddClimateCard = { keys ->
                configuringClimateCards = keys.map {
                    stackId to HKIClimateCardWidget(id = UUID.randomUUID().toString(), cardKey = it)
                }
                addingToSwipingStackId = null
            },
            onAddClimateStack = { keys -> addChildToSwipingStack(stackId, HKIClimateStack(id = UUID.randomUUID().toString(), cardKeys = keys)) },
            onAddMediaPlayerWidget = {
                pendingMediaPlayerWidgetContainerId = stackId
                addingToSwipingStackId = null
            },
            onAddMarkdownWidget = {
                addChildToSwipingStack(stackId, newMarkdownWidget())
                addingToSwipingStackId = null
            },
            onAddIframeWidget = {
                addChildToSwipingStack(stackId, newIframeWidget())
                addingToSwipingStackId = null
            },
            onAddClockWidget = {
                addChildToSwipingStack(stackId, newClockWidget())
                addingToSwipingStackId = null
            },
            onAddSensorGraphWidget = {
                pendingSensorGraphWidgetContainerId = stackId
                addingToSwipingStackId = null
            },
            onAddSensorGraphStack = {
                pendingSensorGraphStackContainerId = stackId
                addingToSwipingStackId = null
            },
            onAddBatteryCard = { useNotes ->
                addChildToSwipingStack(stackId, HKIBatteryCardWidget(id = UUID.randomUUID().toString(), useBatteryNotes = useNotes))
                addingToSwipingStackId = null
            },
            homelabPlatforms = entityRegistry.mapNotNullTo(HashSet()) { e -> e.platform?.takeIf { e.disabled_by == null } }.apply { addAll(viewModel.configEntryDomains.value.ifEmpty { setOf(com.jimz011apps.hki7.data.IntegrationPlatform.RADIO_BROWSER) }); if (viewModel.isDemoMode()) add("nzbhydra") },
            onAddHomelabWidget = { kind ->
                addChildToSwipingStack(stackId, newHomelabWidget(kind))
                addingToSwipingStackId = null
            },
            allEntities = entities
        )
    }

    pendingSingleWidgetKind?.let { kind ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        if (kind == "vacuum") {
            VacuumWidgetSetupDialog(
                allEntities = entities,
                entityRegistry = entityRegistry,
                deviceRegistry = deviceRegistry,
                onDismiss = {
                    val containerId = pendingSingleWidgetContainerId
                    pendingSingleWidgetKind = null
                    pendingSingleWidgetContainerId = null
                    if (containerId == null) showAddWidget = true else addingToSwipingStackId = containerId
                },
                onSelected = { entityId, config ->
                    val containerId = pendingSingleWidgetContainerId
                    if (containerId == null) {
                        viewModel.addSingleEntityWidgetToArea(HOME_WIDGET_AREA, kind, entityId, config)
                    } else {
                        addChildToSwipingStack(containerId, newSingleEntityWidget(kind, entityId, config))
                    }
                    pendingSingleWidgetKind = null
                    pendingSingleWidgetContainerId = null
                }
            )
            return@let
        }
        val candidates = when (kind) {
            "camera" -> entities.filter { it.entity_id.substringBefore(".").equals("camera", ignoreCase = true) }
            else -> entities
        }
        AdvancedEntitySearchDialog(
            allEntities = candidates,
            title = when (kind) {
                "camera" -> stringResource(R.string.select_camera_title)
                else -> stringResource(R.string.select_entity_title)
            },
            singleSelect = true,
            preselectedIds = emptySet(),
            onDismiss = {
                if (pendingSingleWidgetKind != null) {
                    val containerId = pendingSingleWidgetContainerId
                    pendingSingleWidgetKind = null
                    pendingSingleWidgetContainerId = null
                    if (containerId == null) showAddWidget = true else addingToSwipingStackId = containerId
                }
            },
            onEntitiesSelected = { entityIds ->
                val entityId = entityIds.firstOrNull()
                if (entityId != null) {
                    val containerId = pendingSingleWidgetContainerId
                    if (containerId == null) {
                        viewModel.addSingleEntityWidgetToArea(HOME_WIDGET_AREA, kind, entityId)
                    } else {
                        addChildToSwipingStack(containerId, newSingleEntityWidget(kind, entityId))
                    }
                }
                pendingSingleWidgetKind = null
                pendingSingleWidgetContainerId = null
            }
        )
    }

    if (pendingWeatherWidgetContainerId != null && pendingWeatherWidgetEntityId == null) {
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        val weatherEntities = entities.filter { it.entity_id.startsWith("weather.") }
        AdvancedEntitySearchDialog(
            allEntities = weatherEntities.ifEmpty { entities },
            title = stringResource(R.string.ui_select_weather_2357e9d),
            singleSelect = true,
            preselectedIds = emptySet(),
            onDismiss = {
                if (!choosingWeatherWidgetStyle) {
                    val containerId = pendingWeatherWidgetContainerId
                    pendingWeatherWidgetContainerId = null
                    pendingWeatherWidgetEntityId = null
                    if (containerId == "__top__") showAddWidget = true else if (containerId != null) addingToSwipingStackId = containerId
                }
            },
            onEntitiesSelected = { entityIds ->
                val entityId = entityIds.firstOrNull()
                if (entityId != null) {
                    pendingWeatherWidgetEntityId = entityId
                    choosingWeatherWidgetStyle = true
                }
            }
        )
    }

    if (choosingWeatherWidgetStyle && pendingWeatherWidgetContainerId != null && pendingWeatherWidgetEntityId != null) {
        AlertDialog(
            onDismissRequest = {
                choosingWeatherWidgetStyle = false
                pendingWeatherWidgetEntityId = null
            },
            title = { Text(stringResource(R.string.ui_weather_type_fe0b7cc)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    weatherWidgetStyleIds
                        .map { style -> style to weatherStyleLabel(style) }
                        .sortedBy { it.second }
                        .forEach { (style, label) ->
                        WidgetChoice(
                            icon = Icons.Default.WbSunny,
                            title = label,
                            subtitle = "",
                            onClick = {
                                val target = pendingWeatherWidgetContainerId
                                val entityId = pendingWeatherWidgetEntityId
                                if (target != null && entityId != null) {
                                    if (target == "__top__") {
                                        viewModel.addWeatherToArea(HOME_WIDGET_AREA, entityId, style)
                                    } else {
                                        addChildToSwipingStack(target, HKIWeatherWidget(id = UUID.randomUUID().toString(), entityId = entityId, style = style))
                                    }
                                }
                                choosingWeatherWidgetStyle = false
                                pendingWeatherWidgetContainerId = null
                                pendingWeatherWidgetEntityId = null
                            }
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                OutlinedButton(onClick = {
                    choosingWeatherWidgetStyle = false
                    pendingWeatherWidgetEntityId = null
                }) { Text(stringResource(R.string.ui_back_b52b36b)) }
            }
        )
    }

    addingToNestedStack?.let { (swipingStackId, childStackId) ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        val parentWidgets = homeWidgets.filterIsInstance<HKISwipingStack>().find { it.id == swipingStackId }?.widgets
            ?: homeWidgets.filterIsInstance<HKIEmptyStack>().find { it.id == swipingStackId }?.widgets
        val targetStack = parentWidgets?.filterIsInstance<HKIButtonStack>()?.find { it.id == childStackId }
        when (targetStack?.stackType) {
            "weather" -> WeatherItemDialog(
                initial = null,
                allEntities = entities,
                onDismiss = { addingToNestedStack = null },
                onSave = { config ->
                    val itemId = "weather_${System.currentTimeMillis()}"
                    updateChildInSwipingStack(
                        swipingStackId,
                        targetStack.copy(
                            entityIds = targetStack.entityIds + itemId,
                            buttonConfigs = targetStack.buttonConfigs + (itemId to config)
                        )
                    )
                    addingToNestedStack = null
                }
            )
            else -> AdvancedEntitySearchDialog(
                allEntities = when (targetStack?.stackType) {
                    "vacuum", "single_vacuum" -> entities.filter { it.entity_id.startsWith("vacuum.") }
                    "camera", "single_camera" -> entities.filter { it.entity_id.substringBefore(".").equals("camera", ignoreCase = true) }
                    else -> entities
                },
                preselectedIds = targetStack?.entityIds?.toSet().orEmpty(),
                onDismiss = { addingToNestedStack = null },
                onEntitiesSelected = { entityIds ->
                    targetStack?.let { stack ->
                        val updatedIds = if (stack.stackType in listOf("single_button", "single_camera", "single_vacuum")) entityIds.take(1) else (stack.entityIds + entityIds).distinct()
                        updateChildInSwipingStack(swipingStackId, stack.copy(entityIds = updatedIds))
                    }
                    addingToNestedStack = null
                }
            )
        }
    }

    if (addingToStackId != null && cameraAddMode == null) {
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        val targetStack = homeWidgets.find { it.id == addingToStackId } as? HKIButtonStack
        when (targetStack?.stackType) {
            "vacuum" -> AdvancedEntitySearchDialog(
                allEntities = entities.filter { it.entity_id.startsWith("vacuum.") },
                title = stringResource(R.string.ui_select_vacuums_7c2d22a),
                preselectedIds = targetStack.entityIds.toSet(),
                onDismiss = { addingToStackId = null },
                onEntitiesSelected = { ids ->
                    viewModel.updateWidget(HOME_WIDGET_AREA, targetStack.copy(entityIds = (targetStack.entityIds + ids).distinct()))
                    addingToStackId = null
                }
            )
            "single_vacuum" -> AdvancedEntitySearchDialog(
                allEntities = entities.filter { it.entity_id.startsWith("vacuum.") },
                title = stringResource(R.string.ui_select_vacuum_4663021),
                preselectedIds = targetStack.entityIds.take(1).toSet(),
                onDismiss = { addingToStackId = null },
                onEntitiesSelected = { ids ->
                    viewModel.updateWidget(HOME_WIDGET_AREA, targetStack.copy(entityIds = ids.take(1)))
                    addingToStackId = null
                }
            )
            "single_camera" -> AdvancedEntitySearchDialog(
                allEntities = entities.filter { it.entity_id.substringBefore(".").equals("camera", ignoreCase = true) },
                title = stringResource(R.string.ui_select_camera_70cf6fb),
                preselectedIds = targetStack.entityIds.take(1).toSet(),
                onDismiss = { addingToStackId = null },
                onEntitiesSelected = { ids ->
                    viewModel.updateWidget(HOME_WIDGET_AREA, targetStack.copy(entityIds = ids.take(1)))
                    addingToStackId = null
                }
            )
            "camera" -> AlertDialog(
                onDismissRequest = { addingToStackId = null },
                title = { Text(stringResource(R.string.ui_add_camera_cf03528)) },
                text = { Text(stringResource(R.string.ui_would_you_like_to_add_an_existing_camera_entity_00d5bc3)) },
                confirmButton = {
                    Button(onClick = { cameraAddMode = "entity" }) { Text(stringResource(R.string.ui_existing_camera_5fb3653)) }
                },
                dismissButton = {
                    TextButton(onClick = { cameraAddMode = "custom" }) { Text(stringResource(R.string.ui_custom_url_9c155e9)) }
                }
            )
            "weather" -> WeatherItemDialog(
                initial = null,
                allEntities = entities,
                onDismiss = { addingToStackId = null },
                onSave = { config ->
                    targetStack.let { stack ->
                        val itemId = "weather_${System.currentTimeMillis()}"
                        viewModel.updateWidget(
                            HOME_WIDGET_AREA,
                            stack.copy(
                                entityIds = stack.entityIds + itemId,
                                buttonConfigs = stack.buttonConfigs + (itemId to config)
                            )
                        )
                    }
                    addingToStackId = null
                }
            )
            else -> AdvancedEntitySearchDialog(
                allEntities = entities,
                preselectedIds = targetStack?.entityIds?.toSet().orEmpty(),
                onDismiss = { addingToStackId = null },
                onEntitiesSelected = { entityIds ->
                    targetStack?.let { stack ->
                        viewModel.updateWidget(
                            HOME_WIDGET_AREA,
                            stack.copy(entityIds = if (stack.stackType == "single_button") entityIds.take(1) else (stack.entityIds + entityIds).distinct())
                        )
                    }
                    addingToStackId = null
                },
                extraActions = if (targetStack != null && targetStack.stackType == "buttons") {
                    listOf(
                        stringResource(R.string.spacer_add_empty_button) to {
                            viewModel.updateWidget(
                                HOME_WIDGET_AREA,
                                targetStack.copy(entityIds = targetStack.entityIds + newSpacerEntityId())
                            )
                            addingToStackId = null
                        },
                        stringResource(R.string.action_button_add) to {
                            val actionId = newActionItemId()
                            val updated = targetStack.copy(entityIds = targetStack.entityIds + actionId)
                            viewModel.updateWidget(HOME_WIDGET_AREA, updated)
                            addingToStackId = null
                            // Straight into its settings: an action button does nothing until it is
                            // named and given an action.
                            selectedButtonSettings = updated to actionId
                        }
                    )
                } else emptyList()
            )
        }
    } else if (addingToStackId != null && cameraAddMode == "entity") {
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        val targetStack = homeWidgets.find { it.id == addingToStackId } as? HKIButtonStack
        val cameraEntities = entities.filter {
            it.entity_id.substringBefore(".").equals("camera", ignoreCase = true)
        }
        val fallbackStackCameraEntities = targetStack
            ?.entityIds
            ?.filter { it.startsWith("camera.") }
            ?.filterNot { id -> cameraEntities.any { it.entity_id == id } }
            ?.map { HAEntity(entity_id = it, state = "unavailable") }
            .orEmpty()
        AdvancedEntitySearchDialog(
            allEntities = (cameraEntities + fallbackStackCameraEntities).distinctBy { it.entity_id },
            preselectedIds = targetStack?.entityIds?.toSet().orEmpty(),
            onDismiss = { cameraAddMode = null },
            onEntitiesSelected = { entityIds ->
                targetStack?.let { stack ->
                    viewModel.updateWidget(
                        HOME_WIDGET_AREA,
                        stack.copy(entityIds = (stack.entityIds + entityIds).distinct())
                    )
                }
                addingToStackId = null
                cameraAddMode = null
            }
        )
    } else if (addingToStackId != null && cameraAddMode == "custom") {
        val targetStack = homeWidgets.find { it.id == addingToStackId } as? HKIButtonStack
        AlertDialog(
            onDismissRequest = { cameraAddMode = null; customCameraUrl = "" },
            title = { Text(stringResource(R.string.ui_add_custom_camera_url_aab29ef)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = customCameraUrl,
                        onValueChange = { customCameraUrl = it },
                        label = { Text(stringResource(R.string.ui_camera_url_0eebe87)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(stringResource(R.string.ui_enter_http_url_relative_path_or_webrtc_path_e_41da8c2), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (customCameraUrl.isNotBlank()) {
                        targetStack?.let { stack ->
                            val customId = "custom_camera_${System.currentTimeMillis()}"
                            viewModel.updateWidget(
                                HOME_WIDGET_AREA,
                                stack.copy(
                                    entityIds = stack.entityIds + customId,
                                    buttonConfigs = stack.buttonConfigs + (customId to HKIButtonConfig(
                                        name = customCameraDefaultName,
                                        cameraUrl = customCameraUrl,
                                        isCustomUrl = true,
                                        cameraRefreshInterval = 5
                                    ))
                                )
                            )
                        }
                    }
                    addingToStackId = null
                    cameraAddMode = null
                    customCameraUrl = ""
                }) { Text(stringResource(R.string.ui_add_61cc55a)) }
            },
            dismissButton = {
                OutlinedButton(onClick = { cameraAddMode = null; customCameraUrl = "" }) { Text(stringResource(R.string.ui_back_b52b36b)) }
            }
        )
    }

    editingStack?.let { stack ->
        StackSettingsDialog(
            stack = stack,
            viewModel = viewModel,
            onDismiss = { editingStack = null },
            onUpdate = {
                viewModel.updateWidget(HOME_WIDGET_AREA, it)
                editingStack = null
            }
        )
    }

    editingSwipingStack?.let { stack ->
        SwipingStackSettingsDialog(
            stack = stack,
            onDismiss = { editingSwipingStack = null },
            onUpdate = {
                viewModel.updateWidget(HOME_WIDGET_AREA, stack.withChangedChildStyle(it))
                editingSwipingStack = null
            }
        )
    }

    editingEmptyStack?.let { stack ->
        EmptyStackSettingsDialog(
            stack = stack,
            onDismiss = { editingEmptyStack = null },
            onUpdate = {
                viewModel.updateWidget(HOME_WIDGET_AREA, stack.withChangedChildStyle(it))
                editingEmptyStack = null
            }
        )
    }

    selectedChildStackSettings?.let { (containerId, stack) ->
        StackSettingsDialog(
            stack = stack,
            viewModel = viewModel,
            onDismiss = { selectedChildStackSettings = null },
            onUpdate = {
                updateChildInSwipingStack(containerId, it)
                selectedChildStackSettings = null
            }
        )
    }

    orderingStack?.let { (containerId, stack) ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        StackOrderDialog(
            stack = stack,
            allEntities = entities,
            onDismiss = { orderingStack = null },
            onSave = { orderedIds, updatedConfigs ->
                if (containerId == null) {
                    val latest = homeWidgets.filterIsInstance<HKIButtonStack>().find { it.id == stack.id } ?: stack
                    viewModel.updateWidget(HOME_WIDGET_AREA, latest.copy(entityIds = orderedIds, buttonConfigs = updatedConfigs))
                } else {
                    updateChildInSwipingStack(containerId, stack.copy(entityIds = orderedIds, buttonConfigs = updatedConfigs))
                }
                orderingStack = null
            }
        )
    }

    editingChildEmptyStack?.let { (containerId, stack) ->
        EmptyStackSettingsDialog(
            stack = stack,
            onDismiss = { editingChildEmptyStack = null },
            onUpdate = {
                updateChildInSwipingStack(containerId, stack.withChangedChildStyle(it))
                editingChildEmptyStack = null
            }
        )
    }

    editingChildSubtitle?.let { (containerId, widget) ->
        HeaderTextSettingsDialog(
            widget = widget,
            onDismiss = { editingChildSubtitle = null },
            onSave = {
                updateChildInSwipingStack(containerId, it)
                editingChildSubtitle = null
            }
        )
    }

    editingChildWeather?.let { (containerId, widget) ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        WeatherWidgetSettingsDialog(
            widget = widget,
            allEntities = entities,
            onDismiss = { editingChildWeather = null },
            onSave = {
                updateChildInSwipingStack(containerId, it)
                editingChildWeather = null
            }
        )
    }

    editingSubtitle?.let { widget ->
        HeaderTextSettingsDialog(
            widget = widget,
            onDismiss = { editingSubtitle = null },
            onSave = {
                viewModel.updateWidget(HOME_WIDGET_AREA, it)
                editingSubtitle = null
            }
        )
    }

    editingWeather?.let { widget ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        WeatherWidgetSettingsDialog(
            widget = widget,
            allEntities = entities,
            onDismiss = { editingWeather = null },
            onSave = {
                viewModel.updateWidget(HOME_WIDGET_AREA, it)
                editingWeather = null
            }
        )
    }

    selectedSingleWidgetSettings?.let { (containerId, widget) ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        ButtonConfigDialog(
            entity = entities.find { it.entity_id == widget.entityId },
            config = widget.config,
            viewModel = viewModel,
            isCameraItem = widget.kind == "camera",
            isVacuumItem = widget.kind == "vacuum" || widget.entityId.startsWith("vacuum."),
            allEntities = entities,
            areas = areas,
            entityRegistry = entityRegistry,
            deviceRegistry = deviceRegistry,
            onDismiss = { selectedSingleWidgetSettings = null },
            widgetAppearance = WidgetAppearance(widget.isSquare, widget.cornerRadius, widget.width, widget.buttonStyle),
            onSaveWithAppearance = { config, a ->
                if (containerId == null) {
                    val latest = homeWidgets.filterIsInstance<HKISingleEntityWidget>().find { it.id == widget.id } ?: widget
                    viewModel.updateWidget(
                        HOME_WIDGET_AREA,
                        latest.copy(config = config, isSquare = a.isSquare, cornerRadius = a.cornerRadius, width = a.width, buttonStyle = a.buttonStyle)
                    )
                } else {
                    updateChildInSwipingStack(
                        containerId,
                        widget.copy(config = config, isSquare = a.isSquare, cornerRadius = a.cornerRadius, width = a.width, buttonStyle = a.buttonStyle)
                    )
                }
                selectedSingleWidgetSettings = null
            },
            onSave = { config ->
                if (containerId == null) {
                    val latest = homeWidgets.filterIsInstance<HKISingleEntityWidget>().find { it.id == widget.id } ?: widget
                    viewModel.updateWidget(HOME_WIDGET_AREA, latest.copy(config = config))
                } else {
                    updateChildInSwipingStack(containerId, widget.copy(config = config))
                }
                selectedSingleWidgetSettings = null
            }
        )
    }

    selectedChildButtonSettings?.let { (containerId, stack, entityId) ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        if (stack.stackType == "weather") {
            WeatherItemDialog(
                initial = stack.buttonConfigs[entityId],
                allEntities = entities,
                onDismiss = { selectedChildButtonSettings = null },
                onSave = { config ->
                    updateChildInSwipingStack(containerId, stack.copy(buttonConfigs = stack.buttonConfigs + (entityId to config)))
                    selectedChildButtonSettings = null
                }
            )
        } else {
            ButtonConfigDialog(
                entity = entities.find { it.entity_id == entityId },
                config = stack.buttonConfigs[entityId] ?: HKIButtonConfig(),
                viewModel = viewModel,
                isCameraItem = stack.stackType == "camera",
                isVacuumItem = stack.stackType == "vacuum" || entityId.startsWith("vacuum."),
                allEntities = entities,
                areas = areas,
                entityRegistry = entityRegistry,
                deviceRegistry = deviceRegistry,
                onDismiss = { selectedChildButtonSettings = null },
                onSave = { config ->
                    updateChildInSwipingStack(containerId, stack.copy(buttonConfigs = stack.buttonConfigs + (entityId to config)))
                    selectedChildButtonSettings = null
                }
            )
        }
    }

    selectedButtonSettings?.let { (stack, entityId) ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        if (stack.stackType == "weather") {
            WeatherItemDialog(
                initial = stack.buttonConfigs[entityId],
                allEntities = entities,
                onDismiss = { selectedButtonSettings = null },
                onSave = { config ->
                    val latestStack = homeWidgets.find { it.id == stack.id } as? HKIButtonStack ?: stack
                    viewModel.updateWidget(
                        HOME_WIDGET_AREA,
                        latestStack.copy(buttonConfigs = latestStack.buttonConfigs + (entityId to config))
                    )
                    selectedButtonSettings = null
                }
            )
        } else {
            ButtonConfigDialog(
                entity = entities.find { it.entity_id == entityId },
                config = stack.buttonConfigs[entityId] ?: HKIButtonConfig(),
                viewModel = viewModel,
                isCameraItem = stack.stackType == "camera",
                isVacuumItem = stack.stackType == "vacuum" || entityId.startsWith("vacuum."),
                allEntities = entities,
                areas = areas,
                entityRegistry = entityRegistry,
                deviceRegistry = deviceRegistry,
                onDismiss = { selectedButtonSettings = null },
                onSave = { config ->
                    val latestStack = homeWidgets.find { it.id == stack.id } as? HKIButtonStack ?: stack
                    viewModel.updateWidget(
                        HOME_WIDGET_AREA,
                        latestStack.copy(buttonConfigs = latestStack.buttonConfigs + (entityId to config))
                    )
                    selectedButtonSettings = null
                }
            )
        }
    }

    // Custom nav-bar buttons + navigation for whichever config-based entity dialog is open.
    val activeHomeDialogButtons = (when {
        selectedFanEntity != null -> selectedFanConfig
        selectedHumidifierEntity != null -> selectedHumidifierConfig
        selectedAlarmEntity != null -> selectedAlarmConfig
        else -> null
    })?.customButtons ?: emptyList()
    CompositionLocalProvider(
        LocalDialogCustomButtons provides activeHomeDialogButtons,
        LocalDialogNavController provides navController
    ) {
    selectedGenericEntity?.let { entity ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        GenericEntityDialog(
            entity = entities.find { it.entity_id == entity.entity_id } ?: entity,
            viewModel = viewModel,
            onDismiss = { selectedGenericEntity = null }
        )
    }

    selectedLightEntity?.let { entity ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        HKILightDialog(
            entity = entities.find { it.entity_id == entity.entity_id } ?: entity,
            viewModel = viewModel,
            onDismiss = { selectedLightEntity = null }
        )
    }

    selectedClimateEntity?.let { entity ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        PagedRoleDialog(
            role = "climate",
            entities = listOf(entities.find { it.entity_id == entity.entity_id } ?: entity),
            viewModel = viewModel,
            onDismiss = { selectedClimateEntity = null }
        )
    }

    selectedLockEntity?.let { entity ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        PagedRoleDialog(
            role = "lock",
            entities = listOf(entities.find { it.entity_id == entity.entity_id } ?: entity),
            viewModel = viewModel,
            onDismiss = { selectedLockEntity = null }
        )
    }

    selectedCoverEntity?.let { entity ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        PagedRoleDialog(
            role = "cover",
            entities = listOf(entities.find { it.entity_id == entity.entity_id } ?: entity),
            viewModel = viewModel,
            onDismiss = { selectedCoverEntity = null }
        )
    }

    selectedFanEntity?.let { entity ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        HKIFanDialog(
            entity = entities.find { it.entity_id == entity.entity_id } ?: entity,
            viewModel = viewModel,
            titleOverride = selectedFanConfig?.name,
            iconName = selectedFanConfig?.icon,
            onDismiss = { selectedFanEntity = null; selectedFanConfig = null }
        )
    }

    selectedHumidifierEntity?.let { entity ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        HKIHumidifierDialog(
            entity = entities.find { it.entity_id == entity.entity_id } ?: entity,
            viewModel = viewModel,
            titleOverride = selectedHumidifierConfig?.name,
            iconName = selectedHumidifierConfig?.icon,
            fanEntity = selectedHumidifierConfig?.humidifierFanEntityId?.let { id -> entities.find { it.entity_id == id } },
            auxEntities = selectedHumidifierConfig?.humidifierAuxEntityIds.orEmpty().mapNotNull { (k, id) -> entities.find { it.entity_id == id }?.let { k to it } }.toMap(),
            onDismiss = { selectedHumidifierEntity = null; selectedHumidifierConfig = null }
        )
    }
    }

    editingEnergyCard?.let { (containerId, w) ->
        EnergyCardWidgetSettingsDialog(w, viewModel, onDismiss = { editingEnergyCard = null }) { updated ->
            if (containerId == null) viewModel.updateWidget(HOME_WIDGET_AREA, updated)
            else updateChildInSwipingStack(containerId, updated)
            editingEnergyCard = null
        }
    }
    editingEnergyStack?.let { (containerId, s) ->
        EnergyStackSettingsDialog(s, viewModel, onDismiss = { editingEnergyStack = null }) { updated ->
            if (containerId == null) viewModel.updateWidget(HOME_WIDGET_AREA, updated)
            else updateChildInSwipingStack(containerId, updated)
            editingEnergyStack = null
        }
    }
    editingCalendarWidget?.let { (containerId, widget) ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        CalendarWidgetSettingsDialog(
            widget = widget,
            allEntities = entities,
            onDismiss = { editingCalendarWidget = null },
            onSave = { updated ->
                if (containerId == null) viewModel.updateWidget(HOME_WIDGET_AREA, updated)
                else updateChildInSwipingStack(containerId, updated)
                editingCalendarWidget = null
            }
        )
    }
    editingBatteryWidget?.let { (containerId, widget) ->
        BatteryCardWidgetSettingsDialog(
            widget = widget,
            onDismiss = { editingBatteryWidget = null },
            onSave = { updated ->
                if (containerId == null) viewModel.updateWidget(HOME_WIDGET_AREA, updated)
                else updateChildInSwipingStack(containerId, updated)
                editingBatteryWidget = null
            }
        )
    }
    editingHomelabWidget?.let { (containerId, widget) ->
        HomelabWidgetSettingsDialog(
            widget = widget,
            viewModel = viewModel,
            onDismiss = { editingHomelabWidget = null },
            onSave = { updated ->
                if (containerId == null) viewModel.updateWidget(HOME_WIDGET_AREA, updated)
                else updateChildInSwipingStack(containerId, updated)
                editingHomelabWidget = null
            }
        )
    }
    pendingCalendarWidgetContainerId?.let { target ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        CalendarEntityPickerDialog(
            allEntities = entities,
            onDismiss = {
                if (pendingCalendarWidgetContainerId != null) {
                    pendingCalendarWidgetContainerId = null
                    if (target == "__top__") showAddWidget = true else addingToSwipingStackId = target
                }
            },
            onSelected = { ids ->
                val widget = newCalendarWidget(ids)
                if (target == "__top__") {
                    viewModel.addWidgetToArea(HOME_WIDGET_AREA, widget)
                } else {
                    addChildToSwipingStack(target, widget)
                }
                pendingCalendarWidgetContainerId = null
            }
        )
    }
    editingWasteWidget?.let { (containerId, widget) ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        WasteCollectionSettingsDialog(
            widget = widget,
            allEntities = entities,
            onDismiss = { editingWasteWidget = null },
            onSave = { updated ->
                if (containerId == null) viewModel.updateWidget(HOME_WIDGET_AREA, updated)
                else updateChildInSwipingStack(containerId, updated)
                editingWasteWidget = null
            }
        )
    }
    editingF1Widget?.let { (containerId, widget) ->
        F1WidgetSettingsDialog(
            widget = widget,
            viewModel = viewModel,
            onDismiss = { editingF1Widget = null },
            onSave = { updated ->
                if (containerId == null) viewModel.updateWidget(HOME_WIDGET_AREA, updated)
                else updateChildInSwipingStack(containerId, updated)
                editingF1Widget = null
            }
        )
    }
    editingTodoWidget?.let { (containerId, widget) ->
        TodoWidgetSettingsDialog(
            widget = widget,
            viewModel = viewModel,
            onDismiss = { editingTodoWidget = null },
            onSave = { updated ->
                if (containerId == null) viewModel.updateWidget(HOME_WIDGET_AREA, updated)
                else updateChildInSwipingStack(containerId, updated)
                editingTodoWidget = null
            }
        )
    }
    editingFindDevicesWidget?.let { (containerId, widget) ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        FindDevicesSettingsDialog(
            widget = widget,
            allEntities = entities,
            onDismiss = { editingFindDevicesWidget = null },
            onSave = { updated ->
                if (containerId == null) viewModel.updateWidget(HOME_WIDGET_AREA, updated)
                else updateChildInSwipingStack(containerId, updated)
                editingFindDevicesWidget = null
            }
        )
    }
    editingParcelsWidget?.let { (containerId, widget) ->
        ParcelsWidgetSettingsDialog(widget, viewModel, onDismiss = { editingParcelsWidget = null }) { updated ->
            if (containerId == null) viewModel.updateWidget(HOME_WIDGET_AREA, updated)
            else updateChildInSwipingStack(containerId, updated)
            editingParcelsWidget = null
        }
    }
    editingClimateCard?.let { (containerId, w) ->
        ClimateCardWidgetSettingsDialog(w, viewModel, onDismiss = { editingClimateCard = null }) { updated ->
            if (containerId == null) viewModel.updateWidget(HOME_WIDGET_AREA, updated)
            else updateChildInSwipingStack(containerId, updated)
            editingClimateCard = null
        }
    }
    editingClimateStack?.let { (containerId, s) ->
        ClimateStackSettingsDialog(s, viewModel, onDismiss = { editingClimateStack = null }) { updated ->
            if (containerId == null) viewModel.updateWidget(HOME_WIDGET_AREA, updated)
            else updateChildInSwipingStack(containerId, updated)
            editingClimateStack = null
        }
    }
    // Just-added energy cards: pick their entities first, the card is only created on save.
    configuringEnergyCards.firstOrNull()?.let { (containerId, widget) ->
        EnergyCardWidgetSettingsDialog(widget, viewModel, onDismiss = { configuringEnergyCards = configuringEnergyCards.drop(1) }) { configured ->
            if (containerId == null) viewModel.addWidgetToArea(HOME_WIDGET_AREA, configured)
            else addChildToSwipingStack(containerId, configured)
            configuringEnergyCards = configuringEnergyCards.drop(1)
        }
    }
    // Just-added climate cards: same, with the card-specific entity picker.
    configuringClimateCards.firstOrNull()?.let { (containerId, widget) ->
        ClimateCardEntityPickerDialog(
            cardKey = widget.cardKey,
            viewModel = viewModel,
            onDismiss = { configuringClimateCards = configuringClimateCards.drop(1) },
            onSelected = { ids ->
                val configured = widget.copy(entityIds = ids)
                if (containerId == null) viewModel.addWidgetToArea(HOME_WIDGET_AREA, configured)
                else addChildToSwipingStack(containerId, configured)
                configuringClimateCards = configuringClimateCards.drop(1)
            }
        )
    }
    editingMediaPlayerWidget?.let { (containerId, widget) ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        MediaPlayerWidgetSettingsDialog(widget, entities, onDismiss = { editingMediaPlayerWidget = null }) { updated ->
            if (containerId == null) viewModel.updateWidget(HOME_WIDGET_AREA, updated)
            else updateChildInSwipingStack(containerId, updated)
            editingMediaPlayerWidget = null
        }
    }
    editingMarkdownWidget?.let { (containerId, widget) ->
        MarkdownWidgetSettingsDialog(widget, onDismiss = { editingMarkdownWidget = null }) { updated ->
            if (containerId == null) viewModel.updateWidget(HOME_WIDGET_AREA, updated)
            else updateChildInSwipingStack(containerId, updated)
            editingMarkdownWidget = null
        }
    }
    editingIframeWidget?.let { (containerId, widget) ->
        IframeWidgetSettingsDialog(widget, onDismiss = { editingIframeWidget = null }) { updated ->
            if (containerId == null) viewModel.updateWidget(HOME_WIDGET_AREA, updated)
            else updateChildInSwipingStack(containerId, updated)
            editingIframeWidget = null
        }
    }
    editingClockWidget?.let { (containerId, widget) ->
        ClockWidgetSettingsDialog(widget, onDismiss = { editingClockWidget = null }) { updated ->
            if (containerId == null) viewModel.updateWidget(HOME_WIDGET_AREA, updated)
            else updateChildInSwipingStack(containerId, updated)
            editingClockWidget = null
        }
    }
    editingSensorGraphWidget?.let { (containerId, widget) ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        SensorGraphWidgetSettingsDialog(widget, entities, onDismiss = { editingSensorGraphWidget = null }) { updated ->
            if (containerId == null) viewModel.updateWidget(HOME_WIDGET_AREA, updated)
            else updateChildInSwipingStack(containerId, updated)
            editingSensorGraphWidget = null
        }
    }
    editingSensorGraphStack?.let { (containerId, stack) ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        SensorGraphStackSettingsDialog(stack, entities, onDismiss = { editingSensorGraphStack = null }) { updated ->
            if (containerId == null) viewModel.updateWidget(HOME_WIDGET_AREA, updated)
            else updateChildInSwipingStack(containerId, updated)
            editingSensorGraphStack = null
        }
    }
    pendingSensorGraphStackContainerId?.let { target ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        val sensors = entities.filter {
            it.entity_id.startsWith("sensor.") || it.entity_id.startsWith("number.") || it.entity_id.startsWith("input_number.")
        }
        AdvancedEntitySearchDialog(
            allEntities = sensors.ifEmpty { entities },
            title = stringResource(R.string.ui_select_sensors_5141d75),
            singleSelect = false,
            preselectedIds = emptySet(),
            onDismiss = {
                if (pendingSensorGraphStackContainerId != null) {
                    pendingSensorGraphStackContainerId = null
                    if (target == "__top__") showAddWidget = true else addingToSwipingStackId = target
                }
            },
            onEntitiesSelected = { ids ->
                if (ids.isNotEmpty()) {
                    val stack = HKISensorGraphStack(
                        id = UUID.randomUUID().toString(),
                        graphs = listOf(HKISensorGraphWidget(id = UUID.randomUUID().toString(), entityIds = ids))
                    )
                    if (target == "__top__") viewModel.addWidgetToArea(HOME_WIDGET_AREA, stack)
                    else addChildToSwipingStack(target, stack)
                }
                pendingSensorGraphStackContainerId = null
            }
        )
    }
    pendingSensorGraphWidgetContainerId?.let { target ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        val sensors = entities.filter {
            it.entity_id.startsWith("sensor.") || it.entity_id.startsWith("number.") || it.entity_id.startsWith("input_number.")
        }
        AdvancedEntitySearchDialog(
            allEntities = sensors.ifEmpty { entities },
            title = stringResource(R.string.ui_select_sensors_5141d75),
            singleSelect = false,
            preselectedIds = emptySet(),
            onDismiss = {
                if (pendingSensorGraphWidgetContainerId != null) {
                    pendingSensorGraphWidgetContainerId = null
                    if (target == "__top__") showAddWidget = true else addingToSwipingStackId = target
                }
            },
            onEntitiesSelected = { ids ->
                if (ids.isNotEmpty()) {
                    val widget = HKISensorGraphWidget(id = UUID.randomUUID().toString(), entityIds = ids)
                    if (target == "__top__") viewModel.addWidgetToArea(HOME_WIDGET_AREA, widget)
                    else addChildToSwipingStack(target, widget)
                }
                pendingSensorGraphWidgetContainerId = null
            }
        )
    }
    pendingMediaPlayerWidgetContainerId?.let { target ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        AdvancedEntitySearchDialog(
            allEntities = entities.filter { it.entity_id.startsWith("media_player.") },
            title = stringResource(R.string.ui_select_media_player_73f4f5b),
            singleSelect = true,
            preselectedIds = emptySet(),
            onDismiss = {
                if (pendingMediaPlayerWidgetContainerId != null) {
                    pendingMediaPlayerWidgetContainerId = null
                    if (target == "__top__") showAddWidget = true else addingToSwipingStackId = target
                }
            },
            onEntitiesSelected = { ids ->
                ids.firstOrNull()?.let { entityId ->
                    val widget = HKIMediaPlayerWidget(id = UUID.randomUUID().toString(), entityId = entityId)
                    if (target == "__top__") viewModel.addWidgetToArea(HOME_WIDGET_AREA, widget)
                    else addChildToSwipingStack(target, widget)
                }
                pendingMediaPlayerWidgetContainerId = null
            }
        )
    }
    pendingParcelsWidgetContainerId?.let { target ->
        ParcelDevicePickerDialog(viewModel, null, onDismiss = {
            pendingParcelsWidgetContainerId = null
            if (target == "__top__") showAddWidget = true else addingToSwipingStackId = target
        }) { deviceId ->
            if (deviceId != null) {
                val widget = HKIParcelsWidget(id = UUID.randomUUID().toString(), deviceIds = listOf(deviceId))
                if (target == "__top__") viewModel.addWidgetToArea(HOME_WIDGET_AREA, widget)
                else addChildToSwipingStack(target, widget)
            }
            pendingParcelsWidgetContainerId = null
        }
    }
    pendingFindDevicesWidgetContainerId?.let { target ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        FindDevicesEntityPickerDialog(
            allEntities = entities,
            onDismiss = {
                if (pendingFindDevicesWidgetContainerId != null) {
                    pendingFindDevicesWidgetContainerId = null
                    if (target == "__top__") showAddWidget = true else addingToSwipingStackId = target
                }
            },
            onSelected = { ids ->
                val widget = newFindDevicesWidget(ids)
                if (target == "__top__") {
                    viewModel.addWidgetToArea(HOME_WIDGET_AREA, widget)
                } else {
                    addChildToSwipingStack(target, widget)
                }
                pendingFindDevicesWidgetContainerId = null
            }
        )
    }
    pendingWasteWidgetContainerId?.let { target ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        WasteEntityPickerDialog(
            allEntities = entities,
            onDismiss = {
                if (pendingWasteWidgetContainerId != null) {
                    pendingWasteWidgetContainerId = null
                    if (target == "__top__") showAddWidget = true else addingToSwipingStackId = target
                }
            },
            onSelected = { ids ->
                val widget = newWasteWidget(ids)
                if (target == "__top__") {
                    viewModel.addWidgetToArea(HOME_WIDGET_AREA, widget)
                } else {
                    addChildToSwipingStack(target, widget)
                }
                pendingWasteWidgetContainerId = null
            }
        )
    }

    selectedAlarmEntity?.let { entity ->
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        CompositionLocalProvider(
            LocalDialogCustomButtons provides (selectedAlarmConfig?.customButtons ?: emptyList()),
            LocalDialogNavController provides navController
        ) {
            HKIAlarmDialog(
                entity = entities.find { it.entity_id == entity.entity_id } ?: entity,
                viewModel = viewModel,
                titleOverride = selectedAlarmConfig?.name,
                iconName = selectedAlarmConfig?.icon,
                onDismiss = { selectedAlarmEntity = null; selectedAlarmConfig = null }
            )
        }
    }

    if (selectedCameraId != null) {
        val entities = rememberEntityCatalog(viewModel, entityRegistry)
        val entity = entities.find { it.entity_id == selectedCameraId }
        val config = selectedCameraStack?.buttonConfigs?.get(selectedCameraId)
        val fallbackEntityUrl = if (selectedCameraId?.startsWith("camera.") == true) {
            "${currentUrl.removeSuffix("/")}/api/camera_proxy_stream/$selectedCameraId"
        } else {
            null
        }
        val streamUrl = config?.cameraUrl?.takeIf { it.isNotBlank() }
            ?: resolveEntityCameraUrl(entity, currentUrl, preferLive = true)
            ?: fallbackEntityUrl
        val label = config?.name ?: entity?.friendlyName ?: selectedCameraId ?: stringResource(R.string.ui_camera_4da9c9a)
        val liveWebUrl = when {
            entity != null -> resolveEntityCameraUrl(entity, currentUrl, preferLive = true)
            fallbackEntityUrl != null -> fallbackEntityUrl
            else -> buildWebRtcApiUrl(config?.cameraUrl, currentUrl)
        }
        val cameraIds = selectedCameraStack?.entityIds.orEmpty()
        val cameraIndex = cameraIds.indexOf(selectedCameraId)
        val hasCameraNavigation = cameraIds.size > 1 && cameraIndex >= 0

        HKICameraDialog(
            title = label,
            imageUrl = resolveCameraUrl(streamUrl, currentUrl),
            liveWebUrl = liveWebUrl,
            authToken = accessToken,
            statusText = stringResource(R.string.cr_live),
            entity = entity,
            viewModel = viewModel,
            onPrevious = if (hasCameraNavigation) {
                { selectedCameraId = cameraIds[(cameraIndex - 1 + cameraIds.size) % cameraIds.size] }
            } else null,
            onNext = if (hasCameraNavigation) {
                { selectedCameraId = cameraIds[(cameraIndex + 1) % cameraIds.size] }
            } else null,
            positionText = if (hasCameraNavigation) "${cameraIndex + 1} / ${cameraIds.size}" else null,
            onDismiss = {
                selectedCameraId = null
                selectedCameraStack = null
            }
        )
    }

    if (selectedPerson != null) {
        PersonDetailDialog(
            person = selectedPerson!!,
            viewModel = viewModel,
            onDismiss = { selectedPerson = null }
        )
    }
}
