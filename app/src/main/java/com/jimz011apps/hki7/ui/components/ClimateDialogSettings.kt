package com.jimz011apps.hki7.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.HKIClimateDialogSettings
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.screens.ClimateStepSizeChips
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon

/** Entity domains offered as radiator fans: anything that is simply on or off. */
private val RadiatorFanDomains = setOf("switch", "fan", "input_boolean")

/**
 * Editor for one thermostat's [HKIClimateDialogSettings], shared by every place a climate entity
 * can be set up (button, header pill, Climate view device), so they all offer the same options and
 * write to the same settings.
 *
 * [defaultDial] is what the control chips show while nothing is chosen: the surface's own default.
 */
@Composable
fun ClimateDialogSettingsEditor(
    settings: HKIClimateDialogSettings,
    allEntities: List<HAEntity>,
    onChange: (HKIClimateDialogSettings) -> Unit,
    defaultDial: Boolean = false
) {
    val appColors = LocalHKIAppColors.current
    var showTempPicker by remember { mutableStateOf(false) }
    var showHumidityPicker by remember { mutableStateOf(false) }
    var showFanPicker by remember { mutableStateOf(false) }
    fun nameOf(id: String) = allEntities.find { it.entity_id == id }?.friendlyName ?: id

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.cr_climate_dialog_settings_shared),
            style = MaterialTheme.typography.bodySmall,
            color = appColors.onMuted
        )
        Text(stringResource(R.string.ui_dialog_control_63e18cf), style = MaterialTheme.typography.labelLarge)
        val dial = (settings.dialogControl ?: if (defaultDial) "dial" else "slider") == "dial"
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !dial,
                onClick = { onChange(settings.copy(dialogControl = "slider")) },
                label = { Text(stringResource(R.string.ui_vertical_slider_e09cef1)) }
            )
            FilterChip(
                selected = dial,
                onClick = { onChange(settings.copy(dialogControl = "dial")) },
                label = { Text(stringResource(R.string.ui_thermostat_dial_e6af91b)) }
            )
        }
        Text(stringResource(R.string.cr_climate_step_size), style = MaterialTheme.typography.labelLarge)
        ClimateStepSizeChips(settings.stepSize) { onChange(settings.copy(stepSize = it)) }

        SensorRow(
            label = stringResource(R.string.ui_temperature_sensor_graphed_in_activity_1088c3d),
            entityName = settings.temperatureSensorEntityId?.takeIf { it.isNotBlank() }?.let(::nameOf),
            onChange = { showTempPicker = true },
            onClear = { onChange(settings.copy(temperatureSensorEntityId = null)) }
        )
        SensorRow(
            label = stringResource(R.string.ui_humidity_sensor_graphed_in_activity_5b792e1),
            entityName = settings.humiditySensorEntityId?.takeIf { it.isNotBlank() }?.let(::nameOf),
            onChange = { showHumidityPicker = true },
            onClear = { onChange(settings.copy(humiditySensorEntityId = null)) }
        )

        Text(stringResource(R.string.cr_climate_radiator_fans), style = MaterialTheme.typography.labelLarge)
        Text(
            stringResource(R.string.cr_climate_radiator_fans_hint),
            style = MaterialTheme.typography.bodySmall,
            color = appColors.onMuted
        )
        settings.radiatorFanEntityIds.forEach { id ->
            val name = nameOf(id)
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                MdiIcon("fan", tint = appColors.onMuted, size = 18.dp)
                Text(
                    name,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(onClick = { onChange(settings.copy(radiatorFanEntityIds = settings.radiatorFanEntityIds - id)) }) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cr_climate_remove_radiator_fan, name))
                }
            }
        }
        TextButton(onClick = { showFanPicker = true }) { Text(stringResource(R.string.cr_climate_add_radiator_fan)) }
    }

    if (showTempPicker) {
        val sensors = allEntities.filter { it.entity_id.startsWith("sensor.") }
        AdvancedEntitySearchDialog(
            allEntities = sensors.filter { it.deviceClass == "temperature" }.ifEmpty { sensors },
            title = stringResource(R.string.ui_select_temperature_sensor_821f54c),
            singleSelect = true,
            preselectedIds = setOfNotNull(settings.temperatureSensorEntityId?.takeIf { it.isNotBlank() }),
            onDismiss = { showTempPicker = false },
            onEntitiesSelected = { ids ->
                onChange(settings.copy(temperatureSensorEntityId = ids.firstOrNull()))
                showTempPicker = false
            }
        )
    }
    if (showHumidityPicker) {
        val sensors = allEntities.filter { it.entity_id.startsWith("sensor.") }
        AdvancedEntitySearchDialog(
            allEntities = sensors.filter { it.deviceClass == "humidity" }.ifEmpty { sensors },
            title = stringResource(R.string.ui_select_humidity_sensor_8192d0e),
            singleSelect = true,
            preselectedIds = setOfNotNull(settings.humiditySensorEntityId?.takeIf { it.isNotBlank() }),
            onDismiss = { showHumidityPicker = false },
            onEntitiesSelected = { ids ->
                onChange(settings.copy(humiditySensorEntityId = ids.firstOrNull()))
                showHumidityPicker = false
            }
        )
    }
    if (showFanPicker) {
        AdvancedEntitySearchDialog(
            allEntities = allEntities.filter { it.entity_id.substringBefore('.') in RadiatorFanDomains },
            title = stringResource(R.string.cr_climate_select_radiator_fans),
            singleSelect = false,
            preselectedIds = settings.radiatorFanEntityIds.toSet(),
            onDismiss = { showFanPicker = false },
            onEntitiesSelected = { ids ->
                onChange(settings.copy(radiatorFanEntityIds = ids.distinct()))
                showFanPicker = false
            }
        )
    }
}

@Composable
private fun SensorRow(label: String, entityName: String?, onChange: () -> Unit, onClear: () -> Unit) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            entityName ?: stringResource(R.string.ui_none_6eef664),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = if (entityName != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        TextButton(onClick = onChange) { Text(stringResource(R.string.ui_change_64fbd99)) }
        if (entityName != null) TextButton(onClick = onClear) { Text(stringResource(R.string.ui_clear_719ea39)) }
    }
}

/** On/off toggles for a thermostat's radiator fans, shown under its control in the dialog. */
@Composable
fun ClimateRadiatorFanToggles(fanEntityIds: List<String>, viewModel: MainViewModel, modifier: Modifier = Modifier) {
    if (fanEntityIds.isEmpty()) return
    val appColors = LocalHKIAppColors.current
    val fansFlow = remember(viewModel, fanEntityIds) { viewModel.entitiesFor(fanEntityIds) }
    val fans by fansFlow.collectAsState()
    // Keep the configured order; entitiesFor drops ids that don't exist (any more).
    val ordered = fanEntityIds.mapNotNull { id -> fans.find { it.entity_id == id } }
    if (ordered.isEmpty()) return
    FlowRow(
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ordered.forEach { fan ->
            val on = fan.state == "on"
            FilterChip(
                selected = on,
                enabled = fan.state != "unavailable",
                onClick = { viewModel.toggleEntity(fan.entity_id) },
                label = {
                    Text(
                        fan.friendlyName ?: fan.entity_id,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    MdiIcon(if (on) "fan" else "fan-off", tint = if (on) MaterialTheme.colorScheme.primary else appColors.onMuted, size = 18.dp)
                }
            )
        }
    }
}
