package com.jimz011apps.hki7.ui.components

import com.jimz011apps.hki7.R

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

fun alarmStateColor(state: String): Color = when (state.lowercase()) {
    "disarmed" -> Color(0xFFE53935)
    "armed_home", "armed_away", "armed_night", "armed_vacation", "armed_custom_bypass" -> Color(0xFF4CAF50)
    "pending", "arming", "disarming" -> Color(0xFFFF8C00)
    "triggered" -> Color(0xFFE53935)
    else -> Color(0xFF9E9E9E)
}

@Composable
fun alarmStateLabel(state: String): String = when (state.lowercase()) {
    "disarmed" -> stringResource(R.string.dlg_alarm_disarmed)
    "armed_home" -> stringResource(R.string.dlg_alarm_armed_home)
    "armed_away" -> stringResource(R.string.dlg_alarm_armed_away)
    "armed_night" -> stringResource(R.string.dlg_alarm_armed_night)
    "armed_vacation" -> stringResource(R.string.dlg_alarm_armed_vacation)
    "armed_custom_bypass" -> stringResource(R.string.dlg_alarm_armed_custom)
    "pending" -> stringResource(R.string.dlg_alarm_pending)
    "arming" -> stringResource(R.string.dlg_alarm_arming)
    "disarming" -> stringResource(R.string.dlg_alarm_disarming)
    "triggered" -> stringResource(R.string.dlg_alarm_triggered)
    else -> state.replaceFirstChar(Char::uppercase)
}

@Composable
fun HKIAlarmDialog(
    entity: HAEntity,
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    titleOverride: String? = null,
    iconName: String? = null,
    /** When more than one alarm is given, the dialog becomes a pager to swipe between them. */
    entities: List<HAEntity> = emptyList()
) {
    // Live, whatever the caller passed: an alarm changes state while its dialog is open.
    val given = entities.ifEmpty { listOf(entity) }
    val alarmIds = given.map { it.entity_id }
    val liveAlarms by remember(viewModel, alarmIds) { viewModel.entitiesFor(alarmIds) }.collectAsState()
    val alarms = given.map { alarm -> liveAlarms.find { it.entity_id == alarm.entity_id }?.let { alarm.copy(state = it.state) } ?: alarm }
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(
        initialPage = alarms.indexOfFirst { it.entity_id == entity.entity_id }.coerceAtLeast(0),
        pageCount = { alarms.size }
    )
    val current = alarms.getOrElse(pagerState.currentPage) { entity }
    val accent = alarmStateColor(current.state)
    val resolvedIconName = iconName?.takeUnless { it.isBlank() } ?: defaultEntityIconSlug(current)
    HKIDialog(
        entity = current,
        onDismiss = onDismiss,
        viewModel = viewModel,
        icon = Icons.Default.Security,
        iconTint = accent,
        titleOverride = if (alarms.size > 1) null else titleOverride,
        iconName = resolvedIconName,
        statusText = alarmStateLabel(current.state)
    ) {
        if (alarms.size == 1) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                AlarmKeypadContent(current, viewModel)
            }
        } else {
            androidx.compose.foundation.pager.HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) { page ->
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AlarmKeypadContent(alarms[page], viewModel)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
            ) {
                alarms.forEachIndexed { i, a ->
                    Box(
                        Modifier
                            .size(if (i == pagerState.currentPage) 8.dp else 6.dp)
                            .clip(CircleShape)
                            .background(
                                if (i == pagerState.currentPage) alarmStateColor(a.state)
                                else LocalHKIAppColors.current.onMuted.copy(alpha = 0.4f)
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun AlarmKeypadContent(entity: HAEntity, viewModel: MainViewModel) {
    val appColors = LocalHKIAppColors.current
    val state = entity.state.lowercase()
    val accent = alarmStateColor(state)
    var codeBuffer by remember(entity.entity_id) { mutableStateOf("") }
    var errorMessage by remember(entity.entity_id) { mutableStateOf<String?>(null) }
    var successMessage by remember(entity.entity_id) { mutableStateOf<String?>(null) }
    var selectedAction by remember(entity.entity_id, entity.state) { mutableStateOf<Pair<String, String>?>(null) }
    var pendingRemainingSeconds by remember(entity.entity_id) { mutableIntStateOf(0) }
    var pendingCancelCode by remember(entity.entity_id) { mutableStateOf<String?>(null) }
    var shakeTrigger by remember { mutableIntStateOf(0) }
    val shakeOffset = remember { Animatable(0f) }
    val pendingSeconds by viewModel.alarmPendingSeconds.collectAsState()
    val alarmDisarmedMessage = stringResource(R.string.dlg_alarm_disarmed_message)
    val commandAccepted = stringResource(R.string.dlg_alarm_command_accepted)
    val alarmCommand = stringResource(R.string.dlg_alarm_command)
    val commandFailed = stringResource(R.string.dlg_alarm_command_failed)
    val armingCancelled = stringResource(R.string.dlg_alarm_arming_cancelled)
    val cancelFailed = stringResource(R.string.dlg_alarm_cancel_failed)
    LaunchedEffect(shakeTrigger) {
        if (shakeTrigger == 0) return@LaunchedEffect
        listOf(0f, -14f, 14f, -10f, 10f, -6f, 6f, 0f).forEach { target ->
            shakeOffset.animateTo(target, animationSpec = tween(45))
        }
    }
    LaunchedEffect(pendingRemainingSeconds) {
        if (pendingRemainingSeconds <= 0) return@LaunchedEffect
        delay(1.seconds)
        pendingRemainingSeconds = (pendingRemainingSeconds - 1).coerceAtLeast(0)
    }

    // Home Assistant says it is armed: there is nothing left to count down.
    LaunchedEffect(state) { if (state.startsWith("armed_")) pendingRemainingSeconds = 0 }

    val needsCode = entity.alarmCodeFormat != null
    val isPending = state in setOf("pending", "arming")
    val isBusy = state in setOf("pending", "arming", "disarming", "triggered")

    fun submit(service: String) {
        val submittedCode = codeBuffer.takeIf { needsCode }
        viewModel.setAlarmState(entity.entity_id, service, submittedCode) { success ->
            codeBuffer = ""
            if (success) {
                errorMessage = null
                successMessage = when (service) {
                    "alarm_disarm" -> alarmDisarmedMessage
                    else -> commandAccepted.format(selectedAction?.second ?: alarmCommand)
                }
                if (service == "alarm_disarm") {
                    pendingRemainingSeconds = 0
                    pendingCancelCode = null
                } else if (service.startsWith("alarm_arm_") && pendingSeconds > 0) {
                    pendingRemainingSeconds = pendingSeconds
                    pendingCancelCode = submittedCode
                }
                selectedAction = null
            } else {
                successMessage = null
                errorMessage = commandFailed
                shakeTrigger++
            }
        }
    }

    fun cancelPending() {
        viewModel.setAlarmState(entity.entity_id, "alarm_disarm", pendingCancelCode) { success ->
            if (success) {
                pendingRemainingSeconds = 0
                pendingCancelCode = null
                selectedAction = null
                errorMessage = null
                successMessage = armingCancelled
            } else {
                successMessage = null
                errorMessage = cancelFailed
                shakeTrigger++
            }
        }
    }

    val armModes = buildList {
        val f = entity.supportedFeatures
        if (f and 1 != 0) add("alarm_arm_home" to stringResource(R.string.dlg_alarm_arm_home))
        if (f and 2 != 0) add("alarm_arm_away" to stringResource(R.string.dlg_alarm_arm_away))
        if (f and 4 != 0) add("alarm_arm_night" to stringResource(R.string.dlg_alarm_arm_night))
        if (f and 16 != 0) add("alarm_arm_custom_bypass" to stringResource(R.string.dlg_alarm_arm_custom))
        if (f and 32 != 0) add("alarm_arm_vacation" to stringResource(R.string.dlg_alarm_arm_vacation))
    }
    val actions = buildList {
        if (state != "disarmed") add("alarm_disarm" to stringResource(R.string.dlg_alarm_disarm))
        if (state == "disarmed") addAll(armModes)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
    ) {
        Text(alarmStateLabel(state), color = accent, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Box(Modifier.height(20.dp), contentAlignment = Alignment.Center) {
            when {
                errorMessage != null -> Text(errorMessage!!, color = Color(0xFFEF5350), style = MaterialTheme.typography.bodyMedium)
                successMessage != null -> Text(successMessage!!, color = Color(0xFF4CAF50), style = MaterialTheme.typography.bodyMedium)
                isBusy -> Text(stringResource(R.string.dlg_please_wait), color = appColors.onMuted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(20.dp))

        if (isPending || pendingRemainingSeconds > 0) {
            AlarmPendingPanel(
                remainingSeconds = pendingRemainingSeconds.takeIf { it > 0 },
                onCancel = { cancelPending() }
            )
            return@Column
        }

        if (selectedAction == null) {
            AlarmModeList(
                actions = actions,
                onActionClick = { action ->
                    selectedAction = action
                    codeBuffer = ""
                    errorMessage = null
                    successMessage = null
                }
            )
            return@Column
        }

        Text(selectedAction!!.second, color = appColors.onSurface, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(14.dp))

        if (needsCode) {
            Box(Modifier.height(24.dp), contentAlignment = Alignment.Center) {
                if (codeBuffer.isEmpty()) {
                    Text(stringResource(R.string.dlg_enter_code), color = appColors.onMuted, style = MaterialTheme.typography.bodyMedium)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        repeat(codeBuffer.length) {
                            Box(Modifier.size(14.dp).clip(CircleShape).background(accent))
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            AlarmKeypad(
                modifier = Modifier.offset { IntOffset(shakeOffset.value.dp.roundToPx(), 0) },
                onDigit = { d -> if (codeBuffer.length < 8) codeBuffer += d },
                onClear = { codeBuffer = "" },
                onBackspace = { codeBuffer = codeBuffer.dropLast(1) }
            )
            Spacer(Modifier.height(24.dp))
        }

        if (selectedAction!!.first.startsWith("alarm_arm_")) {
            PendingTimerSelector(
                pendingSeconds = pendingSeconds,
                onPendingSecondsSelected = { viewModel.setAlarmPendingSeconds(it) }
            )
            Spacer(Modifier.height(18.dp))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { selectedAction = null; codeBuffer = ""; errorMessage = null }, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.dlg_back))
            }
            Button(
                onClick = { submit(selectedAction!!.first) },
                colors = ButtonDefaults.buttonColors(containerColor = accent),
                modifier = Modifier.weight(1f)
            ) {
                Text(if (needsCode) stringResource(R.string.dlg_confirm) else selectedAction!!.second)
            }
        }
    }
}

@Composable
private fun AlarmModeList(
    actions: List<Pair<String, String>>,
    onActionClick: (Pair<String, String>) -> Unit
) {
    val appColors = LocalHKIAppColors.current
    val scrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fadingEdges(scrollState)
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(stringResource(R.string.dlg_modes), color = appColors.onSurface, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.dlg_select_a_mode_to_continue), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(6.dp))

        if (actions.isEmpty()) {
            Text(stringResource(R.string.dlg_no_supported_alarm_modes_reported_by_this_entity), color = appColors.onMuted, style = MaterialTheme.typography.bodyMedium)
            return@Column
        }

        actions.forEach { action ->
            val actionColor = alarmStateColor(if (action.first == "alarm_disarm") "disarmed" else "armed_home")
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onActionClick(action) },
                shape = itemCornerShape(),
                color = appColors.surface,
                border = BorderStroke(1.dp, appColors.onMuted.copy(alpha = 0.16f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MdiIcon(
                        name = "shield-home",
                        contentDescription = null,
                        tint = actionColor,
                        size = 22.dp
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = action.second,
                        color = appColors.onSurface,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = appColors.onMuted)
                }
            }
        }
    }
}

@Composable
private fun PendingTimerSelector(
    pendingSeconds: Int,
    onPendingSecondsSelected: (Int) -> Unit
) {
    val appColors = LocalHKIAppColors.current
    val presetSeconds = listOf(0, 5, 10, 30)
    var showCustom by remember { mutableStateOf(false) }
    val customSelected = showCustom || pendingSeconds !in presetSeconds
    var customInput by remember(pendingSeconds) {
        mutableStateOf(if (pendingSeconds > 0 && pendingSeconds !in presetSeconds) pendingSeconds.toString() else "")
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            stringResource(R.string.dlg_pending_timer),
            color = appColors.onSurface,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            listOf(0, 5, 10, 30).forEach { seconds ->
                val label = if (seconds == 0) {
                    stringResource(R.string.dlg_none)
                } else {
                    pluralStringResource(R.plurals.dlg_seconds_short, seconds, seconds)
                }
                FilterChip(
                    selected = !customSelected && pendingSeconds == seconds,
                    onClick = {
                        showCustom = false
                        onPendingSecondsSelected(seconds)
                    },
                    label = { Text(label) },
                    shape = itemCornerShape()
                )
            }
            FilterChip(
                selected = customSelected,
                onClick = { showCustom = true },
                label = { Text(stringResource(R.string.dlg_custom)) },
                shape = itemCornerShape()
            )
        }
        if (customSelected) {
            OutlinedTextField(
                value = customInput,
                onValueChange = { value ->
                    val digits = value.filter(Char::isDigit).take(5)
                    customInput = digits
                    digits.toIntOrNull()?.takeIf { it > 0 }?.let(onPendingSecondsSelected)
                },
                label = { Text(stringResource(R.string.dlg_custom_seconds)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun AlarmPendingPanel(
    remainingSeconds: Int?,
    onCancel: () -> Unit
) {
    val appColors = LocalHKIAppColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = itemCornerShape(),
        color = appColors.surface,
        border = BorderStroke(1.dp, alarmStateColor("pending").copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            MdiIcon(
                name = "shield-home",
                contentDescription = null,
                tint = alarmStateColor("pending"),
                size = 32.dp
            )
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.dlg_alarm_pending), color = appColors.onSurface, style = MaterialTheme.typography.titleMedium)
            Text(
                remainingSeconds?.let {
                    pluralStringResource(R.plurals.dlg_arming_in_seconds, it, it)
                } ?: stringResource(R.string.dlg_waiting_for_home_assistant),
                color = appColors.onMuted,
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.dlg_cancel_arming))
            }
        }
    }
}

@Composable
private fun AlarmKeypad(
    modifier: Modifier = Modifier,
    onDigit: (Char) -> Unit,
    onClear: () -> Unit,
    onBackspace: () -> Unit
) {
    val rows = listOf(
        listOf('1', '2', '3'),
        listOf('4', '5', '6'),
        listOf('7', '8', '9'),
        listOf('C', '0', '⌫')
    )
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                row.forEach { key ->
                    AlarmKeypadButton(key) {
                        when (key) {
                            'C' -> onClear()
                            '⌫' -> onBackspace()
                            else -> onDigit(key)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlarmKeypadButton(label: Char, onClick: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    Surface(
        modifier = Modifier.size(64.dp).clip(CircleShape).clickable { onClick() },
        shape = CircleShape,
        color = appColors.subtleSurface
    ) {
        Box(contentAlignment = Alignment.Center) {
            when (label) {
                'C' -> Text(stringResource(R.string.dlg_clear), style = MaterialTheme.typography.labelSmall, color = appColors.onMuted)
                '⌫' -> Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = stringResource(R.string.dlg_backspace), tint = appColors.onMuted)
                else -> Text(label.toString(), style = MaterialTheme.typography.headlineSmall, color = appColors.onSurface)
            }
        }
    }
}
