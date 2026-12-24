package com.jimz011apps.hki7.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.ConnectedService
import com.jimz011apps.hki7.data.DuplicacyBackup
import com.jimz011apps.hki7.data.DuplicacyClient
import com.jimz011apps.hki7.data.DuplicacyDashboard
import com.jimz011apps.hki7.data.HKIHomelabWidget
import com.jimz011apps.hki7.data.formatServiceBytes
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

const val DUPLICACY_DISPLAY_BACKUPS = "backups"
const val DUPLICACY_DISPLAY_STORAGE = "storage"

private fun backupColor(b: DuplicacyBackup, primary: androidx.compose.ui.graphics.Color) = when {
    b.running -> primary
    b.failed -> ServiceRed
    b.statusCode == null -> ServiceAmber
    else -> ServiceGreen
}

@Composable
private fun backupStatusText(b: DuplicacyBackup): String = when {
    b.running -> listOfNotNull(stringResource(R.string.duplicacy_running), b.percent?.let { "$it%" }, b.statusNote).joinToString(" · ")
    b.statusNote != null -> listOfNotNull(b.statusNote, b.lastRun).joinToString(" ")
    else -> stringResource(R.string.duplicacy_never_run)
}

@Composable
internal fun DuplicacyHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val config = rememberServiceConfig(ConnectedService.DUPLICACY)
    val title = stringResource(R.string.homelab_duplicacy_title)
    if (config?.isConfigured(ConnectedService.DUPLICACY) != true) {
        ServiceSetupCard(widget, ConnectedService.DUPLICACY, title, isEditMode)
        return
    }
    val appColors = LocalHKIAppColors.current
    val primary = MaterialTheme.colorScheme.primary
    val client = remember(config) { DuplicacyClient(config) }
    val display = widget.displayMode ?: DUPLICACY_DISPLAY_BACKUPS
    var dialog by remember(widget.id) { mutableStateOf(false) }
    val backups = rememberServiceData(key = config, every = 60.seconds, initial = null as List<DuplicacyBackup>?, cacheKey = "duplicacy-backups") { client.backups() }
    val dash = rememberServiceData(key = config, every = 30.minutes, initial = null as DuplicacyDashboard?, cacheKey = "duplicacy-dashboard") {
        if (display == DUPLICACY_DISPLAY_STORAGE) client.dashboard() else null
    }
    val list = backups.value.orEmpty()
    val failed = list.count { it.failed }
    val running = list.count { it.running }
    val status = when {
        backups.value == null && backups.error != null -> backups.error
        backups.value == null -> null
        running > 0 -> stringResource(R.string.duplicacy_running)
        failed > 0 -> pluralStringResource(R.plurals.duplicacy_failed, failed, failed)
        list.isEmpty() -> stringResource(R.string.duplicacy_no_backups)
        else -> stringResource(R.string.duplicacy_all_ok)
    }
    val statusColor = when {
        running > 0 -> primary
        failed > 0 -> ServiceRed
        backups.value == null -> appColors.onMuted
        else -> ServiceGreen
    }

    HomelabCardFrame(
        widget = widget, icon = "mdi:backup-restore", title = title,
        status = status, statusColor = statusColor,
        failure = backups.error.takeIf { backups.value == null }, settingsRoute = connectedServiceSettingsRoute(ConnectedService.DUPLICACY),
        onClick = if (isEditMode) null else ({ dialog = true }),
        hero = { square ->
            Box(
                Modifier.size(if (square) 88.dp else 64.dp).background(statusColor.copy(alpha = 0.15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                MdiIcon(
                    when { running > 0 -> "mdi:progress-download"; failed > 0 -> "mdi:cloud-alert"; else -> "mdi:cloud-check" },
                    tint = statusColor, size = if (square) 44.dp else 32.dp
                )
            }
        },
        compactStats = if (backups.value == null) emptyList() else listOf(
            HomelabCompactStat("${list.size}", stringResource(R.string.duplicacy_backups), "mdi:backup-restore"),
            HomelabCompactStat("${list.size - failed}", stringResource(R.string.duplicacy_all_ok), "mdi:cloud-check", ServiceGreen),
            HomelabCompactStat("$failed", stringResource(R.string.homelab_failed_short), "mdi:cloud-alert", if (failed > 0) ServiceRed else null),
            HomelabCompactStat("$running", stringResource(R.string.duplicacy_running), "mdi:progress-download", if (running > 0) primary else null)
        )
    ) {
        if (display == DUPLICACY_DISPLAY_STORAGE) {
            val d = dash.value
            if (d == null) {
                HomelabEmptyState("mdi:database", dash.error ?: stringResource(R.string.homelab_loading), Modifier.weight(1f))
                return@HomelabCardFrame
            }
            Row(Modifier.fillMaxWidth()) {
                HomelabStat(formatServiceBytes(d.latestStorageBytes) ?: "–", stringResource(R.string.duplicacy_storage_total), "mdi:database", big = true)
                HomelabStat(list.size.toString(), stringResource(R.string.duplicacy_backups), "mdi:backup-restore", big = true)
            }
            ServiceSparkline(d.storageSeries, primary, Modifier.fillMaxWidth().weight(1f))
        } else if (list.isEmpty()) {
            HomelabEmptyState("mdi:backup-restore", if (backups.loading) stringResource(R.string.homelab_loading) else stringResource(R.string.duplicacy_no_backups), Modifier.weight(1f))
        } else {
            HomelabFitColumn(Modifier.fillMaxWidth().weight(1f)) {
                list.sortedWith(compareByDescending<DuplicacyBackup> { it.running || it.failed }.thenBy { it.name.lowercase() }).forEach { b ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ServiceStatusDot(backupColor(b, primary))
                        Text(b.name, color = appColors.onSurface, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(backupStatusText(b), color = if (b.failed) ServiceRed else appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }
    }
    if (dialog) DuplicacyDialog(widget, client, backups.refresh) { dialog = false }
}

@Composable
private fun DuplicacyDialog(widget: HKIHomelabWidget, client: DuplicacyClient, refresh: () -> Unit, onDismiss: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    val primary = MaterialTheme.colorScheme.primary
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf("backups") }
    HomelabDialog(
        settingsRoute = connectedServiceSettingsRoute(ConnectedService.DUPLICACY),
        title = widget.title ?: stringResource(R.string.homelab_duplicacy_title),
        icon = "mdi:backup-restore",
        tabs = listOf("backups" to stringResource(R.string.duplicacy_backups), "storage" to stringResource(R.string.duplicacy_display_storage)),
        selected = tab, onSelect = { tab = it }, onDismiss = onDismiss
    ) {
        if (tab == "backups") {
            val data = rememberServiceData(key = "dialog", every = 5.seconds, initial = null as List<DuplicacyBackup>?) { client.backups() }
            val list = data.value
            if (list.isNullOrEmpty()) HomelabEmptyState("mdi:backup-restore", data.error ?: stringResource(if (list == null) R.string.homelab_loading else R.string.duplicacy_no_backups))
            list.orEmpty().forEach { b ->
                HomelabRow {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ServiceStatusDot(backupColor(b, primary))
                        Column(Modifier.weight(1f)) {
                            Text(b.name, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(b.path, b.storage?.let { "→ $it" }).joinToString(" "), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(backupStatusText(b), color = if (b.failed) ServiceRed else appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(onClick = {
                            scope.launch {
                                runCatching { client.startStop(b, start = !b.running) }
                                    .onFailure { android.widget.Toast.makeText(context, it.message ?: "", android.widget.Toast.LENGTH_SHORT).show() }
                                data.refresh(); refresh()
                            }
                        }) { Text(stringResource(if (b.running) R.string.duplicacy_stop else R.string.duplicacy_start)) }
                    }
                    if (b.running) HomelabProgressBar(b.percent?.let { it / 100f }, primary, height = 4.dp)
                }
            }
        } else {
            val data = rememberServiceData(key = "dash", every = null, initial = null as DuplicacyDashboard?) { client.dashboard() }
            val d = data.value
            if (d == null) {
                HomelabEmptyState("mdi:database", data.error ?: stringResource(R.string.homelab_loading))
            } else {
                Row(Modifier.fillMaxWidth()) {
                    HomelabStat(formatServiceBytes(d.latestStorageBytes) ?: "–", stringResource(R.string.duplicacy_storage_total), big = true)
                }
                ServiceSparkline(d.storageSeries, primary, Modifier.fillMaxWidth().height(120.dp))
                if (d.labels.size >= 2) Row(Modifier.fillMaxWidth()) {
                    Text(d.labels.first(), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.weight(1f))
                    Text(d.labels.last(), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
                }
                Row(Modifier.fillMaxWidth()) {
                    HomelabStat(d.storages?.toString() ?: "–", stringResource(R.string.duplicacy_storages))
                    HomelabStat(d.backups?.toString() ?: "–", stringResource(R.string.duplicacy_backups))
                    HomelabStat(d.schedules?.toString() ?: "–", stringResource(R.string.duplicacy_schedules))
                }
                d.notes.forEach { Text(it, color = appColors.onMuted, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
internal fun DuplicacyWidgetOptions(display: String?, onDisplay: (String?) -> Unit) {
    ServiceDisplayChoice(
        stringResource(R.string.duplicacy_display_subtitle),
        listOf(DUPLICACY_DISPLAY_BACKUPS to stringResource(R.string.duplicacy_backups), DUPLICACY_DISPLAY_STORAGE to stringResource(R.string.duplicacy_display_storage)),
        display ?: DUPLICACY_DISPLAY_BACKUPS
    ) { onDisplay(it.takeUnless { k -> k == DUPLICACY_DISPLAY_BACKUPS }) }
}
