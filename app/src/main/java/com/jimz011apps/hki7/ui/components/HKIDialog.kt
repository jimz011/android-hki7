@file:Suppress("KotlinConstantConditions", "SpellCheckingInspection")

package com.jimz011apps.hki7.ui.components

import com.jimz011apps.hki7.R
import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.HKIAction
import com.jimz011apps.hki7.data.HKIActionButton
import com.jimz011apps.hki7.data.HKIBadge
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.localizedCommonStateLabel
import com.jimz011apps.hki7.ui.screens.GenericEntityDialog
import com.jimz011apps.hki7.ui.screens.PagedRoleDialog
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import com.jimz011apps.hki7.ui.utils.handleActionOutcome
import androidx.compose.runtime.compositionLocalOf

/** Custom nav-bar buttons for the currently-open dialog. Provided at the dialog's open site so every
 *  HKIDialog wrapper (light, lock, person, …) inherits them without threading an extra parameter. */
val LocalDialogCustomButtons = compositionLocalOf { emptyList<HKIActionButton>() }

/** NavController for dialog custom-button "navigate" actions; null on surfaces without navigation. */
val LocalDialogNavController = compositionLocalOf<NavController?> { null }

@Composable
fun HKIDialog(
    entity: HAEntity,
    onDismiss: () -> Unit,
    viewModel: MainViewModel,
    icon: ImageVector = Icons.Default.Circle,
    iconTint: Color = Color(0xFFFFA500),
    titleOverride: String? = null,
    iconName: String? = null,
    headerImageUrl: String? = null,
    headerIconContent: (@Composable () -> Unit)? = null,
    statusText: String? = null,
    allowInEditMode: Boolean = false,
    showHistoryButton: Boolean = true,
    extraGraphEntityIds: List<String> = emptyList(),
    groupContent: (@Composable () -> Unit)? = null,
    /** Optional content pinned above the dialog's primary controls. */
    topContent: (@Composable ColumnScope.() -> Unit)? = null,
    tabs: List<Triple<String, ImageVector, () -> Unit>> = emptyList(),
    /** Localized display labels keyed by the stable tab ids in [tabs]. */
    tabLabels: Map<String, String> = emptyMap(),
    currentTab: String? = null,
    // User-added quick-access buttons rendered as pills, in a row under the header and/or one below
    // the default nav bar (see HKIActionButton.position). Defaults
    // to the value provided at the open site via LocalDialogCustomButtons.
    // A thermostat ignores it: its buttons belong to the entity, like its other dialog settings.
    customButtons: List<HKIActionButton> = LocalDialogCustomButtons.current,
    navController: NavController? = LocalDialogNavController.current,
    content: @Composable ColumnScope.(Boolean) -> Unit
) {
    @Suppress("NAME_SHADOWING")
    val customButtons = if (entity.entity_id.startsWith("climate.")) {
        val pageConfigs by viewModel.pageConfigsMapping.collectAsState()
        val areaWidgets by viewModel.areaWidgetsMapping.collectAsState()
        val areaConfigs by viewModel.areaConfigsMapping.collectAsState()
        remember(entity.entity_id, pageConfigs, areaWidgets, areaConfigs) { viewModel.climateDialogButtonsFor(entity.entity_id) }
    } else customButtons
    val editMode by viewModel.isEditMode.collectAsState()
    LaunchedEffect(editMode, allowInEditMode) { if (editMode && !allowInEditMode) onDismiss() }
    if (editMode && !allowInEditMode) return
    val appColors = LocalHKIAppColors.current
    val context = LocalContext.current
    val currentUrl by viewModel.currentUrl.collectAsState()
    // "Use entity picture" as the header icon resolves to the circular header-image path below.
    val resolvedHeaderImage = headerImageUrl
        ?: if (iconName == ENTITY_PICTURE_ICON) resolveEntityPictureUrl(entity, currentUrl) else null
    // Live entities for the custom buttons (icon/state); nested more-info host for their actions.
    val customButtonIds = remember(customButtons) { customButtons.map { it.entityId } }
    val customEntitiesFlow = remember(viewModel, customButtonIds) { viewModel.entitiesFor(customButtonIds) }
    val customEntities by customEntitiesFlow.collectAsState()
    var moreInfoEntityId by remember { mutableStateOf<String?>(null) }
    var showHistory by remember { mutableStateOf(false) }
    var showGroup by remember { mutableStateOf(false) }
    var showDevice by remember { mutableStateOf(false) }
    var dialogVisible by remember { mutableStateOf(false) }

    // Device-first dialogs: resolve the entity's HA device so we can offer the device view
    // (battery level, extra sensors, sibling controls). Registries are cached in the view model.
    LaunchedEffect(Unit) { viewModel.fetchRegistries() }
    val deviceId = rememberEntityDeviceId(entity, viewModel)

    LaunchedEffect(Unit) {
        dialogVisible = true
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        val dialogWindow = (androidx.compose.ui.platform.LocalView.current.parent as? DialogWindowProvider)?.window
        LaunchedEffect(dialogWindow) {
            dialogWindow?.let { window ->
                WindowCompat.setDecorFitsSystemWindows(window, false)
                window.setLayout(
                    android.view.WindowManager.LayoutParams.MATCH_PARENT,
                    android.view.WindowManager.LayoutParams.MATCH_PARENT
                )
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                window.setDimAmount(0.9f)
                window.setWindowAnimations(R.style.HKI7DialogBottomAnimation)
                // System-bar colors are deprecated no-ops under edge-to-edge (Android 15+). The
                // dialog already dims and blurs everything behind it via FLAG_DIM_BEHIND /
                // FLAG_BLUR_BEHIND below, so the bars read as darkened without setting their color.
                window.decorView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.setBackgroundBlurRadius(32)
                window.attributes = window.attributes.apply {
                    blurBehindRadius = 32
                }
            }
        }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Transparent)
                .combinedClickable(onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            val isPhone = maxWidth < 600.dp
            // Captured here (BoxWithConstraints receiver) so the header can read it from deeper scopes.
            val dialogMaxWidth = maxWidth
            AnimatedVisibility(
                visible = dialogVisible,
                enter = slideInVertically(animationSpec = tween(260), initialOffsetY = { it }) + fadeIn(tween(180))
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth(0.95f)
                        .fillMaxHeight(if (isPhone) 0.78f else 0.85f)
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .combinedClickable(onClick = {})
                        .swipeToAdjacentTab(
                            tabs = tabs.map { it.first },
                            selected = currentTab,
                            enabled = tabs.size > 1 && !showHistory && !showGroup && !showDevice,
                            onSelect = { selectedLabel ->
                                tabs.firstOrNull { it.first == selectedLabel }?.third?.invoke()
                            }
                        ),
                    shape = RoundedCornerShape(32.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = appColors.elevated,
                        contentColor = appColors.onSurface
                    )
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.11f),
                                        appColors.elevated,
                                        appColors.elevated
                                    )
                                )
                            )
                    ) {
                        val dialogBottomControlsLift = 7.dp
                        val (topButtons, bottomButtons) = remember(customButtons) { customButtons.partition { it.isTop } }
                        val customButtonRow: @Composable (List<HKIActionButton>) -> Unit = { rowButtons ->
                            CustomButtonPillRow(
                                buttons = rowButtons,
                                entities = customEntities,
                                currentUrl = currentUrl
                            ) { button, trigger ->
                                handleActionOutcome(
                                    viewModel.executeAction(button.actionFor(trigger), button.entityId, trigger),
                                    context, navController
                                ) { moreInfoEntityId = it }
                            }
                        }
                        // Bottom controls: the default nav bar (tabs), then the bottom row of custom button pills.
                        // Without tabs the pills need a gap of their own under the content.
                        val bottomControlsHeight = (if (tabs.isNotEmpty()) 78.dp else 0.dp) + when {
                            bottomButtons.isEmpty() -> 0.dp
                            tabs.isNotEmpty() -> CustomPillHeight + CustomPillRowBottomPadding
                            else -> 8.dp + CustomPillHeight + CustomPillRowBottomPadding
                        }
                        val showsMainContent = !showHistory && !showGroup && !showDevice
                        val showBottomControls = (tabs.isNotEmpty() || bottomButtons.isNotEmpty()) && showsMainContent
                        Column(modifier = Modifier.fillMaxSize()) {
                            val secondaryButtonCount = (if (deviceId != null) 1 else 0) +
                                (if (groupContent != null) 1 else 0) +
                                (if (showHistoryButton) 1 else 0)
                            // On a very narrow dialog (small/floating window, split screen) the icon +
                            // title + up-to-four action buttons can't share one row without crushing the
                            // title to an ellipsis and stacking the status text one glyph per line. There,
                            // split into two rows: icon/title/close on top, the secondary actions beneath.
                            val compactHeader = secondaryButtonCount > 0 &&
                                dialogMaxWidth < (230.dp + 56.dp * (secondaryButtonCount + 1))

                            val headerIcon: @Composable () -> Unit = {
                                if (resolvedHeaderImage != null) {
                                    Surface(
                                        modifier = Modifier.size(50.dp),
                                        shape = RoundedCornerShape(17.dp),
                                        color = appColors.subtleSurface
                                    ) {
                                        AsyncImage(
                                            model = resolvedHeaderImage,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                } else if (headerIconContent != null) {
                                    Surface(
                                        modifier = Modifier.size(50.dp),
                                        shape = RoundedCornerShape(17.dp),
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) { headerIconContent() }
                                    }
                                } else {
                                    // Drop the picture sentinel here (no picture available) so it falls back to the icon.
                                    val effectiveIconName = iconName?.takeUnless { it.isBlank() || it == ENTITY_PICTURE_ICON }
                                    val dialogEffect = iconEffectFor(entity, LocalIconAnimationsEnabled.current)
                                        .forIconSlug(effectiveIconName)
                                    Surface(
                                        modifier = Modifier.size(50.dp),
                                        shape = RoundedCornerShape(17.dp),
                                        color = iconTint.copy(alpha = 0.16f)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            WithIconEffect(entity, dialogEffect, glowColor = iconTint) { fx ->
                                                val iconModifier = Modifier.size(24.dp).then(fx)
                                                if (effectiveIconName != null) {
                                                    MdiIcon(effectiveIconName, contentDescription = null, tint = iconTint, size = 24.dp, modifier = iconModifier)
                                                } else {
                                                    Icon(icon, contentDescription = null, tint = iconTint, modifier = iconModifier)
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            val headerTitle: @Composable () -> Unit = {
                                Text(
                                    titleOverride?.takeUnless { it.isBlank() } ?: entity.friendlyName ?: entity.entity_id,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = appColors.onSurface,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val status = statusText ?: entity.state.uppercase()
                                if (status.isNotBlank()) Text(
                                    status,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = appColors.onMuted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                formatLastSeen(entity.last_changed)?.let { lastSeen ->
                                    Text(
                                        lastSeen,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = appColors.onMuted.copy(alpha = 0.7f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            val deviceButton: @Composable () -> Unit = {
                                IconButton(
                                    onClick = { showDevice = !showDevice; if (showDevice) { showHistory = false; showGroup = false } },
                                    modifier = Modifier
                                        .background(
                                            if (showDevice) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                            else appColors.subtleSurface,
                                            CircleShape
                                        )
                                        .size(48.dp)
                                ) {
                                    MdiIcon(
                                        "devices",
                                        contentDescription = stringResource(R.string.ui_device_details_39c277d),
                                        tint = appColors.onSurface,
                                        size = 24.dp
                                    )
                                }
                            }

                            val groupButton: @Composable () -> Unit = {
                                IconButton(
                                    onClick = { showGroup = !showGroup; if (showGroup) { showHistory = false; showDevice = false } },
                                    modifier = Modifier
                                        .background(
                                            if (showGroup) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                            else appColors.subtleSurface,
                                            CircleShape
                                        )
                                        .size(48.dp)
                                ) {
                                    MdiIcon(
                                        "view-list",
                                        contentDescription = stringResource(R.string.ui_show_group_380c43e),
                                        tint = appColors.onSurface,
                                        size = 24.dp
                                    )
                                }
                            }

                            val historyButton: @Composable () -> Unit = {
                                IconButton(
                                    onClick = { showHistory = !showHistory; if (showHistory) { showGroup = false; showDevice = false } },
                                    modifier = Modifier
                                        .background(
                                            if (showHistory) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                            else appColors.subtleSurface,
                                            CircleShape
                                        )
                                        .size(48.dp)
                                ) {
                                    Icon(
                                        Icons.Default.History,
                                        contentDescription = stringResource(R.string.ui_history_90ccd64),
                                        tint = appColors.onSurface,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }

                            val closeButton: @Composable () -> Unit = { DialogCloseButton(onClick = onDismiss) }

                            if (compactHeader) {
                                Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        headerIcon()
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) { headerTitle() }
                                        closeButton()
                                    }
                                    Spacer(Modifier.height(12.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                                    ) {
                                        if (deviceId != null) deviceButton()
                                        if (groupContent != null) groupButton()
                                        if (showHistoryButton) historyButton()
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.padding(24.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    headerIcon()
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) { headerTitle() }
                                    if (deviceId != null) { deviceButton(); Spacer(Modifier.width(8.dp)) }
                                    if (groupContent != null) { groupButton(); Spacer(Modifier.width(8.dp)) }
                                    if (showHistoryButton) { historyButton(); Spacer(Modifier.width(8.dp)) }
                                    closeButton()
                                }
                            }

                            if (topButtons.isNotEmpty() && showsMainContent) {
                                customButtonRow(topButtons)
                                Spacer(Modifier.height(4.dp))
                            } else {
                                Spacer(Modifier.height(16.dp))
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(bottom = if (showBottomControls) bottomControlsHeight + dialogBottomControlsLift else 0.dp)
                            ) {
                                if (showHistory) {
                                    HistoryView(entity = entity, viewModel = viewModel, extraGraphEntityIds = extraGraphEntityIds)
                                } else if (showDevice && deviceId != null) {
                                    DeviceEntitiesView(deviceId = deviceId, sourceEntity = entity, viewModel = viewModel)
                                } else if (showGroup && groupContent != null) {
                                    groupContent()
                                } else {
                                    Column(modifier = Modifier.fillMaxSize()) {
                                        topContent?.invoke(this)
                                        content(showHistory)
                                    }
                                }
                            }
                        }

                        if (showBottomControls) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = dialogBottomControlsLift),
                                verticalArrangement = Arrangement.spacedBy(0.dp)
                            ) {
                                if (tabs.isNotEmpty()) {
                                    val denseTabs = tabs.size > 5
                                    val tabsPadding = if (denseTabs) 16.dp else if (isPhone) 64.dp else 16.dp
                                    // Once each tab would get less than ~64dp the labels start
                                    // colliding, so switch to fixed-width scrolling tabs instead of
                                    // squeezing further — that also brings the edge chevrons in.
                                    val tabsScrollable =
                                        (dialogMaxWidth * 0.95f - tabsPadding * 2) < 64.dp * tabs.size
                                    HKIBottomBar(
                                        horizontalPadding = tabsPadding,
                                        scrollable = tabsScrollable
                                    ) {
                                        tabs.forEach { (label, tabIcon, action) ->
                                            val isSelected = currentTab == label
                                            Column(
                                                modifier = (if (tabsScrollable) Modifier.width(68.dp) else Modifier.weight(1f))
                                                    .fillMaxHeight()
                                                    .clip(itemCornerShape())
                                                    .background(if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.Transparent)
                                                    .combinedClickable(onClick = action)
                                                    .padding(vertical = if (denseTabs) 10.dp else 12.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                Icon(
                                                    tabIcon,
                                                    contentDescription = null,
                                                    tint = if (isSelected) MaterialTheme.colorScheme.primary else appColors.onMuted,
                                                    modifier = Modifier.size(if (denseTabs) 22.dp else 24.dp)
                                                )
                                                Text(
                                                    tabLabels[label] ?: label,
                                                    color = if (isSelected) appColors.onSurface else appColors.onMuted,
                                                    style = if (denseTabs) MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp) else MaterialTheme.typography.labelSmall,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                                if (bottomButtons.isNotEmpty()) customButtonRow(bottomButtons)
                            }
                        }
                    }
                }
            }
        }
    }

    // Nested more-info opened by a custom nav-bar button. Reset the custom-buttons local so the
    // nested dialog doesn't inherit (and repeat) this dialog's buttons.
    moreInfoEntityId?.let { id ->
        val target = customEntities.find { it.entity_id == id }
        if (target != null) {
            androidx.compose.runtime.CompositionLocalProvider(
                LocalDialogCustomButtons provides emptyList()
            ) {
                EntityMoreInfoDialog(entity = target, viewModel = viewModel, onDismiss = { moreInfoEntityId = null })
            }
        } else {
            moreInfoEntityId = null
        }
    }
}

/** Routes an entity opened from a dialog's custom nav button to its domain-specific more-info
 *  dialog (light/climate/lock/cover/fan/…), falling back to the generic dialog for plain domains. */
@Composable
fun EntityMoreInfoDialog(
    entity: HAEntity,
    viewModel: MainViewModel,
    onDismiss: () -> Unit
) {
    val currentUrl by viewModel.currentUrl.collectAsState()
    val id = entity.entity_id
    when {
        id.startsWith("light.") && entity.supportsBrightness ->
            HKILightDialog(entity = entity, onDismiss = onDismiss, viewModel = viewModel)
        id.startsWith("climate.") -> PagedRoleDialog("climate", listOf(entity), viewModel, onDismiss)
        id.startsWith("lock.")    -> PagedRoleDialog("lock", listOf(entity), viewModel, onDismiss)
        id.startsWith("cover.")   -> PagedRoleDialog("cover", listOf(entity), viewModel, onDismiss)
        id.startsWith("fan.")         -> HKIFanDialog(entity = entity, viewModel = viewModel, onDismiss = onDismiss)
        id.startsWith("humidifier.")  -> HKIHumidifierDialog(entity = entity, viewModel = viewModel, onDismiss = onDismiss)
        id.startsWith("alarm_control_panel.") -> HKIAlarmDialog(entity = entity, viewModel = viewModel, onDismiss = onDismiss)
        id.startsWith("person.")      -> PersonDetailDialog(person = entity, viewModel = viewModel, onDismiss = onDismiss)
        id.startsWith("media_player.") -> HKIMediaPlayerDialog(entity, viewModel, currentUrl, onDismiss)
        // The same dialog a camera card opens (Protect's own for a Protect camera), so a notification's
        // `entityId:camera.…` shows the picture rather than a bare state.
        id.startsWith("camera.") -> {
            val accessToken by viewModel.accessToken.collectAsState()
            val live = resolveEntityCameraUrl(entity, currentUrl, preferLive = true)
                ?: "${currentUrl.removeSuffix("/")}/api/camera_proxy_stream/$id"
            HKICameraDialog(
                title = entity.friendlyName ?: id,
                imageUrl = resolveCameraUrl(live, currentUrl),
                liveWebUrl = live,
                authToken = accessToken,
                statusText = stringResource(R.string.cr_live),
                entity = entity,
                viewModel = viewModel,
                onDismiss = onDismiss
            )
        }
        else -> GenericEntityDialog(entity = entity, viewModel = viewModel, onDismiss = onDismiss)
    }
}

private val CustomPillHeight = 40.dp
private val CustomPillRowBottomPadding = 12.dp

/** One row of the dialog's custom buttons as pills: centred while they fit, scrolling sideways with
 *  the usual edge chevrons once they don't. */
@Composable
private fun CustomButtonPillRow(
    buttons: List<HKIActionButton>,
    entities: List<HAEntity>,
    currentUrl: String,
    /** On a page rather than in a dialog: starts at the page's edge, on the page's background. */
    onPage: Boolean = false,
    onTrigger: (HKIActionButton, String) -> Unit
) {
    val scrollState = rememberScrollState()
    val appColors = LocalHKIAppColors.current
    val fadeColor = if (onPage) appColors.background else appColors.elevated
    Box(Modifier.fillMaxWidth().padding(bottom = CustomPillRowBottomPadding)) {
        Row(
            modifier = Modifier
                .align(if (onPage) Alignment.CenterStart else Alignment.Center)
                .horizontalScroll(scrollState)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            buttons.forEach { button ->
                CustomButtonPill(
                    button = button,
                    entity = entities.find { it.entity_id == button.entityId },
                    currentUrl = currentUrl,
                    // An inactive pill in a dialog keeps the surface colour: the badges' own fill is
                    // the dialog's background.
                    inactiveFill = if (onPage) appColors.elevated else appColors.surface.copy(alpha = 0.92f),
                    onTrigger = { trigger -> onTrigger(button, trigger) }
                )
            }
        }
        // Sized to the row: the chevrons fill their height, so they must not take part in measuring it.
        Box(Modifier.matchParentSize()) {
            ScrollEdgeChevron(
                visible = scrollState.canScrollBackward,
                fadeColor = fadeColor,
                fromStart = true,
                modifier = Modifier.align(Alignment.CenterStart)
            )
            ScrollEdgeChevron(
                visible = scrollState.canScrollForward,
                fadeColor = fadeColor,
                fromStart = false,
                modifier = Modifier.align(Alignment.CenterEnd)
            )
        }
    }
}

/** A page's own row of custom buttons, the same pills as in a dialog. While the page is being edited
 *  ([onEdit] set) a tap opens their editor instead of running the button's action. */
@Composable
internal fun PageCustomButtonRow(
    buttons: List<HKIActionButton>,
    viewModel: MainViewModel,
    onEdit: (() -> Unit)?
) {
    val context = LocalContext.current
    val navController = LocalDialogNavController.current
    val currentUrl by viewModel.currentUrl.collectAsState()
    val ids = remember(buttons) { buttons.map { it.entityId } }
    val entitiesFlow = remember(viewModel, ids) { viewModel.entitiesFor(ids) }
    val entities by entitiesFlow.collectAsState()
    var moreInfoEntityId by remember { mutableStateOf<String?>(null) }

    CustomButtonPillRow(buttons = buttons, entities = entities, currentUrl = currentUrl, onPage = true) { button, trigger ->
        if (onEdit != null) onEdit()
        else handleActionOutcome(
            viewModel.executeAction(button.actionFor(trigger), button.entityId, trigger),
            context, navController
        ) { moreInfoEntityId = it }
    }

    moreInfoEntityId?.let { id ->
        val target = entities.find { it.entity_id == id } ?: viewModel.entities.collectAsState().value.find { it.entity_id == id }
        if (target != null) EntityMoreInfoDialog(entity = target, viewModel = viewModel, onDismiss = { moreInfoEntityId = null })
        else moreInfoEntityId = null
    }
}

private fun HKIActionButton.actionFor(trigger: String): HKIAction = when (trigger) {
    "hold" -> holdAction
    "double" -> doubleTapAction
    else -> tapAction
}

@Composable
private fun CustomButtonPill(
    button: HKIActionButton,
    entity: HAEntity?,
    currentUrl: String,
    inactiveFill: Color,
    onTrigger: (String) -> Unit
) {
    val appColors = LocalHKIAppColors.current
    // The badge bar's own state colours, so on, open, unlocked, heating… light up the same way here.
    val entities = remember(entity) { listOfNotNull(entity) }
    val stateColors = badgeStateColors(HKIBadge(id = button.id, entityId = button.entityId), entities, entities)
    val isActive = stateColors.background == appColors.activeButton
    val background = if (isActive) stateColors.background else inactiveFill
    val textColor = if (isActive) stateColors.content else appColors.onSurface
    val tint = semanticColorForBackground(stateColors.icon, background)
    val label = button.name ?: entity?.friendlyName ?: button.entityId.substringAfter(".")
    val pictureUrl = if (button.icon == ENTITY_PICTURE_ICON && entity != null && currentUrl.isNotBlank())
        resolveEntityPictureUrl(entity, currentUrl) else null
    // Configured icon → the entity's own HA icon → the domain default (so a button always has an icon).
    val iconName = button.icon?.takeUnless { it.isBlank() || it == ENTITY_PICTURE_ICON }
        ?: entity?.icon?.substringAfter(":")?.takeUnless { it.isBlank() }
        ?: entity?.let { defaultEntityIconSlug(it) }
    val iconEffect = entity?.let {
        iconEffectFor(it, LocalIconAnimationsEnabled.current).forIconSlug(iconName)
    } ?: IconEffect.NONE
    // Same hairline and corner radius as the badges in the badge bar.
    val shape = itemCornerShape()
    Row(
        modifier = Modifier
            .height(CustomPillHeight)
            .clip(shape)
            .background(surfaceGradient(background))
            .border(1.dp, Color.Gray.copy(alpha = 0.25f), shape)
            .combinedClickable(
                role = Role.Button,
                onClick = { onTrigger("tap") },
                onDoubleClick = { onTrigger("double") },
                onLongClick = { onTrigger("hold") }
            )
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WithIconEffect(entity, iconEffect, glowColor = tint) { fx ->
            when {
                pictureUrl != null -> AsyncImage(model = pictureUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = fx.size(24.dp).clip(CircleShape))
                iconName != null -> MdiIcon(iconName, contentDescription = null, tint = tint, size = 18.dp, modifier = fx)
                else -> Icon(Icons.Default.Circle, contentDescription = null, tint = tint, modifier = fx.size(18.dp))
            }
        }
        Text(
            label,
            color = textColor,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 160.dp)
        )
    }
}

@Composable
fun HistoryView(entity: HAEntity, viewModel: MainViewModel, extraGraphEntityIds: List<String> = emptyList()) {
    val appColors = LocalHKIAppColors.current
    val historyMapping by viewModel.historyMapping.collectAsState()
    val historyEntityFlow = remember(viewModel, extraGraphEntityIds) {
        viewModel.entitiesMatching {
            it.entity_id.startsWith("person.") || it.entity_id in extraGraphEntityIds
        }
    }
    val allEntities by historyEntityFlow.collectAsState()
    val currentUrl by viewModel.currentUrl.collectAsState()
    val entries = historyMapping[entity.entity_id] ?: emptyList()
    var selectedHours by remember { mutableIntStateOf(24) }
    var loadedHours by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(entity.entity_id, selectedHours, extraGraphEntityIds) {
        loadedHours = null
        viewModel.fetchEntityHistory(entity.entity_id, selectedHours.toLong())
        extraGraphEntityIds.forEach { id -> viewModel.fetchEntityHistory(id, selectedHours.toLong()) }
        loadedHours = selectedHours
    }

    // Match logbook actors (HA user id) to a person.* entity so their picture can be shown.
    val personByUserId = remember(allEntities) {
        allEntities.filter { it.entity_id.startsWith("person.") }
            .mapNotNull { p -> p.userId?.let { uid -> uid to p } }
            .toMap()
    }
    fun avatarUrlFor(userId: String?): String? {
        val pic = userId?.let { personByUserId[it]?.entityPicture } ?: return null
        return if (pic.startsWith("http")) pic else "$currentUrl$pic"
    }

    val graphColors = listOf(Color(0xFFFF8C00), Color(0xFF1E90FF), Color(0xFF4A90E2), Color(0xFFBE73CC))
    val extraGraphEntities = remember(extraGraphEntityIds, allEntities) {
        extraGraphEntityIds.mapNotNull { id -> allEntities.find { it.entity_id == id } }
    }

    val windowEnd = remember(entries, selectedHours) { System.currentTimeMillis() }
    val windowStart = windowEnd - selectedHours.toLong() * 3_600_000L

    // One scrolling list for the whole view: the range chips, timeline, any extra graphs and the
    // activity entries. The graphs used to sit in a fixed Column above a LazyColumn of entries, so
    // with a couple of temperature/humidity graphs only the activity list scrolled and it was left
    // a single row of height. The graphs' own scrub gesture only claims mostly-horizontal drags
    // (awaitHistoryScrub), so vertical drags over them still scroll this list.
    androidx.compose.foundation.lazy.LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp)
    ) {
        item(key = "range") {
            HistoryRangeChips(
                selectedHours = selectedHours,
                onSelect = { selectedHours = it },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(20.dp))
        }
        item(key = "timeline") {
            Text(stringResource(R.string.ui_history_90ccd64), style = MaterialTheme.typography.titleMedium, color = appColors.onSurface)
            Spacer(Modifier.height(10.dp))
            StateTimelineBar(
                entries = entries,
                windowStartMillis = windowStart,
                windowEndMillis = windowEnd,
                modifier = Modifier.fillMaxWidth()
            )
        }
        extraGraphEntities.forEachIndexed { index, sensorEntity ->
            item(key = "graph:${sensorEntity.entity_id}") {
                Spacer(Modifier.height(20.dp))
                EntitySensorGraphCard(
                    sensorEntity = sensorEntity,
                    viewModel = viewModel,
                    lineColor = graphColors[index % graphColors.size]
                )
            }
        }
        item(key = "activity") {
            Spacer(Modifier.height(20.dp))
            Text(stringResource(R.string.ui_activity_81c0d91), style = MaterialTheme.typography.titleMedium, color = appColors.onSurface)
            Spacer(Modifier.height(12.dp))
        }
        if (entries.isEmpty()) {
            item(key = "empty") {
                Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                    if (loadedHours == selectedHours) {
                        Text(stringResource(R.string.ui_no_activity_in_this_period_5cb3978), color = appColors.onMuted, style = MaterialTheme.typography.bodyMedium)
                    } else {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        } else {
            items(entries.size) { index ->
                val entry = entries[index]
                Row(
                    modifier = Modifier.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ActorAvatar(actorName = entry.actorName, pictureUrl = avatarUrlFor(entry.actorId))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        val stateName = localizedCommonStateLabel(entry.state)
                        val who = entry.actorName?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.core_system)
                        Text(stateName, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium)
                        Text(text = who, color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    val timeLabel = parseHistoryMillis(entry.last_changed)?.let { formatHistoryClock(it) }
                        ?: entry.last_changed.substringAfter("T").take(8)
                    Text(timeLabel, color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
