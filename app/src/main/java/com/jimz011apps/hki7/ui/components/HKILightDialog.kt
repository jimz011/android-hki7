package com.jimz011apps.hki7.ui.components

import com.jimz011apps.hki7.R

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors

@Composable
fun HKILightDialog(
    entity: HAEntity,
    onDismiss: () -> Unit,
    viewModel: MainViewModel,
    groupContent: (@Composable () -> Unit)? = null,
    titleOverride: String? = null,
    iconName: String? = null
) {
    val topAppColors = LocalHKIAppColors.current
    val entityRegistry by viewModel.entityRegistry.collectAsState()
    val entitiesById by viewModel.entitiesById.collectAsState()
    val adaptiveOptionsForms by viewModel.adaptiveLightingOptionsForms.collectAsState()
    LaunchedEffect(viewModel) { viewModel.fetchRegistries() }
    val discoveredAdaptiveLightingProfiles = remember(entityRegistry, entitiesById) {
        resolveAdaptiveLightingProfiles(entityRegistry, entitiesById)
    }
    val adaptiveLightingProfiles = remember(
        entity,
        discoveredAdaptiveLightingProfiles,
        adaptiveOptionsForms,
        entitiesById
    ) {
        val profilesWithMembers = discoveredAdaptiveLightingProfiles.map { profile ->
            val configuredLights = adaptiveOptionsForms[profile.configEntryId]
                ?.let(::adaptiveLightingLightsFromOptionsForm)
                ?: profile.configuredLightIds
            profile.copy(configuredLightIds = configuredLights)
        }
        adaptiveLightingProfilesForLight(entity, profilesWithMembers, entitiesById)
    }
    val supportsBrightness = entity.supportsBrightness
    val supportsColorTemp = entity.supportsColorTemp
    val supportsColor = entity.supportsColor
    // Reflect the light's real color (RGB / color temperature) for the header icon and brightness slider.
    val lightAccent = lightStateColor(entity) ?: Color(0xFFFFA500)
    val effects = entity.effectList
    val supportsEffects = effects.isNotEmpty()
    var localEffect by remember(entity.entity_id) { mutableStateOf(entity.effect) }
    LaunchedEffect(entity.effect) { localEffect = entity.effect }

    fun defaultTab(): String = when {
        supportsBrightness -> "Bright"
        supportsEffects -> "Effects"
        supportsColorTemp -> "Temp"
        supportsColor -> "Color"
        else -> "Bright"
    }

    var currentTab by remember(entity.entity_id) { mutableStateOf(defaultTab()) }
    var showAdaptiveLighting by remember(entity.entity_id) { mutableStateOf(false) }
    LaunchedEffect(entity.state, supportsBrightness, supportsColorTemp, supportsColor, supportsEffects) {
        val availableTabs = buildSet {
            if (supportsBrightness) add("Bright")
            if (supportsColorTemp) add("Temp")
            if (supportsColor) add("Color")
            if (supportsEffects) add("Effects")
        }
        if (currentTab !in availableTabs) currentTab = defaultTab()
    }
    val brightnessPercent = ((entity.brightness ?: 0) / 255f * 100).toInt()
    val statusText = if (entity.state == "on") stringResource(R.string.ui_active_c7260b5, brightnessPercent) else stringResource(R.string.ui_off_ad50489)

    val tabs = mutableListOf<Triple<String, androidx.compose.ui.graphics.vector.ImageVector, () -> Unit>>()
    if (supportsBrightness) tabs.add(Triple("Bright", Icons.Default.LightMode) {
        currentTab = "Bright"
        showAdaptiveLighting = false
    })
    if (supportsColorTemp) tabs.add(Triple("Temp", Icons.Default.Thermostat) {
        currentTab = "Temp"
        showAdaptiveLighting = false
    })
    if (supportsColor) tabs.add(Triple("Color", Icons.Default.Palette) {
        currentTab = "Color"
        showAdaptiveLighting = false
    })
    if (supportsEffects) tabs.add(Triple("Effects", Icons.Default.AutoAwesome) {
        currentTab = "Effects"
        showAdaptiveLighting = false
    })

    val visibleTabs = tabs.ifEmpty { emptyList() }
    val tabLabels = mapOf(
        "Bright" to stringResource(R.string.cr_brightness),
        "Temp" to stringResource(R.string.cr_temperature),
        "Color" to stringResource(R.string.cr_color),
        "Effects" to stringResource(R.string.universal_effects)
    )

    HKIDialog(
        entity = entity,
        onDismiss = onDismiss,
        viewModel = viewModel,
        icon = Icons.Default.Lightbulb,
        iconTint = if (entity.state == "on") lightAccent else topAppColors.onMuted,
        titleOverride = titleOverride,
        iconName = iconName,
        statusText = statusText,
        groupContent = groupContent,
        tabs = visibleTabs,
        tabLabels = tabLabels,
        currentTab = currentTab
    ) {
        val appColors = LocalHKIAppColors.current
        val isOff = entity.state == "off"
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            // Shrink the vertical slider/switch to fit short screens so the value text, caption, and
            // adaptive-lighting chip can't overflow the centered column and overlap the tab bar.
            // ~200dp is reserved for those surrounding elements; the control never exceeds its
            // natural 300dp and never collapses below a usable 120dp.
            val allPresets by viewModel.lightPresets.collectAsState()
            val hasPresets = allPresets[entity.entity_id].orEmpty().isNotEmpty()
            // Favourite swatches take a row or two under the Brightness and Temp sliders.
            val controlHeight = (maxHeight - if (hasPresets) 290.dp else 200.dp).coerceIn(120.dp, VerticalControlHeight)
            var addRgb by remember(entity.entity_id) { mutableStateOf(entity.rgbColor) }
            var addKelvin by remember(entity.entity_id) { mutableStateOf(entity.colorTempKelvin) }
            if (showAdaptiveLighting) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    AdaptiveLightingSection(
                        light = entity,
                        profiles = adaptiveLightingProfiles,
                        viewModel = viewModel
                    )
                    AdaptiveLightingButton(
                        visible = true,
                        selected = true,
                        onClick = { showAdaptiveLighting = false }
                    )
                }
            } else if (isOff && visibleTabs.isEmpty()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(32.dp)
                ) {
                    Icon(Icons.Default.PowerSettingsNew, null, modifier = Modifier.size(64.dp), tint = appColors.onMuted.copy(alpha = 0.5f))
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.ui_light_is_turned_off_ebc0cf1), style = MaterialTheme.typography.titleMedium, color = appColors.onSurface)
                    Text(stringResource(R.string.ui_turn_the_light_on_to_access_controls_25f4ad6), style = MaterialTheme.typography.bodySmall, color = appColors.onMuted)
                    Spacer(Modifier.height(24.dp))
                    Button(onClick = {
                        currentTab = defaultTab()
                        viewModel.toggleEntity(entity.entity_id)
                    }) {
                        Text(stringResource(R.string.ui_turn_on_a5aa418))
                    }
                    AdaptiveLightingButton(
                        visible = adaptiveLightingProfiles.isNotEmpty(),
                        onClick = { showAdaptiveLighting = true }
                    )
                }
            } else if (currentTab == "Effects") {
                LightEffectsContent(
                    effects = effects,
                    activeEffect = localEffect,
                    onEffectClick = {
                        localEffect = it
                        viewModel.setLightEffect(entity.entity_id, it)
                    },
                    footer = {
                        AdaptiveLightingButton(
                            visible = adaptiveLightingProfiles.isNotEmpty(),
                            onClick = { showAdaptiveLighting = true }
                        )
                    }
                )
            } else if (!supportsBrightness && currentTab !in setOf("Temp", "Color")) {
                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (entity.state == "on") stringResource(R.string.ui_on_e0049a6) else stringResource(R.string.ui_off_e3de5ab),
                        color = appColors.onSurface,
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Normal
                    )
                    Spacer(Modifier.height(24.dp))
                    Box(Modifier.height(controlHeight).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        VerticalMasterSwitch(
                            isOn = entity.state == "on",
                            onToggle = { viewModel.toggleEntity(entity.entity_id) },
                            height = controlHeight
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.ui_switch_b02cbd9), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                    AdaptiveLightingButton(
                        visible = adaptiveLightingProfiles.isNotEmpty(),
                        onClick = { showAdaptiveLighting = true }
                    )
                }
            } else {
                when (currentTab) {
                    "Bright" -> {
                        var sliderValue by remember(entity.entity_id) { mutableFloatStateOf((entity.brightness ?: 0) / 255f) }
                        LaunchedEffect(entity.brightness) { sliderValue = (entity.brightness ?: 0) / 255f }
                        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stringResource(R.string.ui_text_fc9db15, (sliderValue * 100).toInt()), color = appColors.onSurface, style = MaterialTheme.typography.displayMedium)
                            Spacer(Modifier.height(24.dp))
                            Box(Modifier.height(controlHeight).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                VerticalSlider(
                                    value = sliderValue,
                                    onValueChange = {
                                        sliderValue = it
                                        viewModel.setOptimisticBrightness(entity.entity_id, it)
                                    },
                                    onValueChangeFinished = { viewModel.setBrightness(entity.entity_id, sliderValue) },
                                    activeColor = lightAccent,
                                    height = controlHeight
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            Text(stringResource(R.string.ui_brightness_8e06ad0), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                            LightPresetSwatches(entity, viewModel, Modifier.padding(top = 20.dp, start = 24.dp, end = 24.dp))
                            AdaptiveLightingButton(
                                visible = adaptiveLightingProfiles.isNotEmpty(),
                                onClick = { showAdaptiveLighting = true }
                            )
                        }
                    }
                    "Temp" -> {
                        val minK = entity.minKelvin ?: 2000
                        val maxK = entity.maxKelvin ?: 6500
                        var kelvinValue by remember(entity.entity_id) { mutableFloatStateOf(entity.colorTempKelvin?.toFloat() ?: 3000f) }
                        LaunchedEffect(entity.colorTempKelvin) { kelvinValue = entity.colorTempKelvin?.toFloat() ?: 3000f }
                        LaunchedEffect(kelvinValue) { addKelvin = kelvinValue.toInt() }
                        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stringResource(R.string.ui_k_df46805, kelvinValue.toInt()), color = appColors.onSurface, style = MaterialTheme.typography.displayMedium)
                            Spacer(Modifier.height(24.dp))
                            Box(Modifier.height(controlHeight).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                VerticalSlider(
                                    value = ((kelvinValue - minK) / (maxK - minK)).coerceIn(0f, 1f),
                                    onValueChange = { kelvinValue = minK + it * (maxK - minK) },
                                    onValueChangeFinished = { viewModel.setColorTemp(entity.entity_id, kelvinValue.toInt()) },
                                    gradient = Brush.verticalGradient(listOf(Color(0xFFCCE6FF), Color(0xFFFFCC33))),
                                    height = controlHeight
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            Text(stringResource(R.string.ui_temperature_cc6906a), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                            LightPresetSwatches(entity, viewModel, Modifier.padding(top = 20.dp, start = 24.dp, end = 24.dp))
                            AdaptiveLightingButton(
                                visible = adaptiveLightingProfiles.isNotEmpty(),
                                onClick = { showAdaptiveLighting = true }
                            )
                        }
                    }
                    "Color" -> {
                        var localRgb by remember(entity.entity_id) { mutableStateOf(entity.rgbColor) }
                        LaunchedEffect(entity.rgbColor) { localRgb = entity.rgbColor }
                        LaunchedEffect(localRgb) { addRgb = localRgb }
                        LightColorTabContent(
                            entity = entity,
                            viewModel = viewModel,
                            rgb = localRgb,
                            onRgbChange = { localRgb = it; viewModel.setRgbColor(entity.entity_id, it) }
                        ) {
                            AdaptiveLightingButton(
                                visible = adaptiveLightingProfiles.isNotEmpty(),
                                onClick = { showAdaptiveLighting = true }
                            )
                        }
                    }
                    "Effects" -> {
                        LightEffectsContent(
                            effects = effects,
                            activeEffect = localEffect,
                            onEffectClick = {
                                localEffect = it
                                viewModel.setLightEffect(entity.entity_id, it)
                            }
                        )
                    }
                }
                if (currentTab == "Temp" || currentTab == "Color") {
                    LightPresetAddButton(
                        entity = entity,
                        viewModel = viewModel,
                        rgb = if (currentTab == "Color") addRgb else null,
                        kelvin = if (currentTab == "Temp") addKelvin else null,
                        modifier = Modifier.align(Alignment.BottomEnd)
                    )
                }
            }
        }
    }
}

@Composable
private fun LightEffectsContent(
    effects: List<String>,
    activeEffect: String?,
    onEffectClick: (String) -> Unit,
    footer: (@Composable () -> Unit)? = null
) {
    val appColors = LocalHKIAppColors.current
    val scrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp)
            .fadingEdges(scrollState)
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(stringResource(R.string.ui_effects_8f25a85), color = appColors.onSurface, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.ui_select_an_effect_to_turn_it_on_75d9bec), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(6.dp))

        effects.forEach { effect ->
            val selected = effect == activeEffect
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onEffectClick(effect) },
                shape = itemCornerShape(),
                color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else appColors.surface,
                border = BorderStroke(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f) else appColors.onMuted.copy(alpha = 0.16f)
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = if (selected) MaterialTheme.colorScheme.primary else appColors.onMuted,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = effect,
                        color = if (selected) appColors.onSurface else appColors.onMuted,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    if (selected) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        footer?.invoke()
    }
}

@Composable
private fun AdaptiveLightingButton(
    visible: Boolean,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    if (!visible) return

    Spacer(Modifier.height(14.dp))
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        FilterChip(
            selected = selected,
            onClick = onClick,
            label = { Text(if (selected) stringResource(R.string.ui_back_b52b36b) else stringResource(R.string.ui_adaptive_lighting_7587880)) },
            leadingIcon = {
                Icon(
                    if (selected) Icons.AutoMirrored.Filled.ArrowBack else Icons.Default.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
        )
    }
}

@Composable
fun VerticalMasterSwitch(
    modifier: Modifier = Modifier,
    isOn: Boolean,
    onToggle: () -> Unit,
    accentColor: Color? = null,
    doorOpen: Boolean = false,
    height: androidx.compose.ui.unit.Dp = VerticalControlHeight
) {
    val accent = accentColor ?: MaterialTheme.colorScheme.primary
    val appColors = LocalHKIAppColors.current
    // Fill logic: door open → red top half; locked → colored bottom half; unlocked → no fill.
    val fillHeight   = if (doorOpen) 0.5f else if (isOn) 0.58f else 0.0f
    val fillAlign    = if (doorOpen) Alignment.TopCenter else Alignment.BottomCenter
    val fillGradient = if (doorOpen) {
        // Intensity increases downward from top when door is open
        Brush.verticalGradient(listOf(accent, accent.copy(alpha = 0.82f), accent.copy(alpha = 0.35f)))
    } else {
        Brush.verticalGradient(listOf(accent.copy(alpha = 0.35f), accent.copy(alpha = 0.82f), accent))
    }
    // Use surface as outer background so the switch contrasts with the dialog card (elevated).
    // Swap knob to elevated so it's distinguishable from the surface background in all modes.
    Box(
        modifier = modifier
            .height(height)
            .width(100.dp)
            .clip(itemCornerShape())
            .background(appColors.surface)
            .clickable { onToggle() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(fillHeight)
                .background(fillGradient)
                .align(fillAlign)
        )
        Box(
            modifier = Modifier
                .padding(8.dp)
                .fillMaxWidth()
                .height(height * (116f / 300f))
                .align(if (isOn) Alignment.TopCenter else Alignment.BottomCenter)
                .border(1.dp, appColors.onMuted.copy(alpha = 0.18f), itemCornerShape())
                .clip(itemCornerShape())
                .background(appColors.elevated)
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(Color.Transparent, itemCornerShape())
        ) {
            Surface(
                modifier = Modifier.matchParentSize(),
                shape = itemCornerShape(),
                color = Color.Transparent,
                border = BorderStroke(2.dp, accent.copy(alpha = if (isOn || doorOpen) 0.9f else 0.55f))
            ) {}
        }
    }
}
