package com.jimz011apps.hki7.ui.screens

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.HaRawLogRecord
import com.jimz011apps.hki7.data.HaSystemLogEntry
import com.jimz011apps.hki7.data.logLevelBucket
import com.jimz011apps.hki7.data.parseRawHaLog
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.components.formatHistoryClock
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val LEVELS = listOf("ERROR", "WARNING", "INFO", "DEBUG")

private fun levelColor(level: String): Color = when (logLevelBucket(level)) {
    "ERROR" -> Color(0xFFEF5350)
    "WARNING" -> Color(0xFFFFA726)
    "DEBUG" -> Color(0xFF90A4AE)
    else -> Color(0xFF42A5F5)
}

/**
 * Home Assistant's own core log, under Settings › Connection: the grouped entries from
 * `system_log/list` (what Settings › System › Logs shows in Home Assistant) or the raw
 * `home-assistant.log` from `/api/error_log`, with refresh, level filtering and copy. Home
 * Assistant serves both to administrators only. Loaded when the panel is first shown and on
 * refresh, never in the background.
 */
@Composable
fun ColumnScope.HaLogsPanelContent(viewModel: MainViewModel) {
    val appColors = LocalHKIAppColors.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var raw by rememberSaveable { mutableStateOf(false) }
    var levels by rememberSaveable { mutableStateOf(setOf("ERROR", "WARNING", "INFO", "DEBUG")) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var grouped by remember { mutableStateOf<List<HaSystemLogEntry>?>(null) }
    var rawRecords by remember { mutableStateOf<List<HaRawLogRecord>?>(null) }
    var rawMissing by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    val adminOnly = stringResource(R.string.ha_logs_admin_only)

    LaunchedEffect(raw, refreshTick) {
        loading = true
        error = null
        try {
            if (raw) {
                val text = viewModel.loadHaRawLog()
                rawMissing = text == null
                rawRecords = text?.let { parseRawHaLog(it) }.orEmpty()
            } else {
                grouped = viewModel.loadHaSystemLog()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = e.message.orEmpty()
            error = if ("401" in message || "403" in message || "nauthorized" in message || "admin" in message.lowercase()) adminOnly else message
        } finally {
            loading = false
        }
    }

    // ── source + actions ──────────────────────────────────────────────────────
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !raw, onClick = { raw = false; expanded = false }, label = { Text(stringResource(R.string.ha_logs_condensed)) })
            FilterChip(selected = raw, onClick = { raw = true; expanded = false }, label = { Text(stringResource(R.string.ha_logs_full)) })
        }
        IconButton(onClick = { refreshTick++ }, enabled = !loading) {
            MdiIcon("mdi:refresh", tint = appColors.onMuted, size = 20.dp, contentDescription = stringResource(R.string.ha_logs_refresh))
        }
        val visibleText = if (raw) {
            rawRecords.orEmpty().filter { logLevelBucket(it.level) in levels }.joinToString("\n") { it.text }
        } else {
            grouped.orEmpty().filter { logLevelBucket(it.level) in levels }.joinToString("\n") { it.asText() }
        }
        IconButton(
            onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Home Assistant logs", visibleText))) } },
            enabled = visibleText.isNotEmpty()
        ) {
            MdiIcon("mdi:content-copy", tint = appColors.onMuted, size = 20.dp, contentDescription = stringResource(R.string.ha_logs_copy))
        }
    }

    // ── level filter ──────────────────────────────────────────────────────────
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LEVELS.forEach { level ->
            val label = when (level) {
                "ERROR" -> stringResource(R.string.ha_logs_level_error)
                "WARNING" -> stringResource(R.string.ha_logs_level_warning)
                "INFO" -> stringResource(R.string.ha_logs_level_info)
                else -> stringResource(R.string.ha_logs_level_debug)
            }
            FilterChip(
                selected = level in levels,
                onClick = { levels = if (level in levels) levels - level else levels + level },
                label = { Text(label) },
                leadingIcon = { Box(Modifier.size(8.dp).background(levelColor(level), RoundedCornerShape(4.dp))) }
            )
        }
    }

    when {
        loading && (if (raw) rawRecords == null else grouped == null) -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
        }
        error != null -> Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        raw && rawMissing -> Text(stringResource(R.string.ha_logs_raw_unavailable), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
        raw -> {
            // Newest first, like the condensed view; the log itself is oldest first.
            val records = rawRecords.orEmpty().filter { logLevelBucket(it.level) in levels }.asReversed()
            if (records.isEmpty()) {
                Text(stringResource(R.string.ha_logs_empty), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
            } else {
                val shown = if (expanded) records.take(500) else records.take(25)
                Surface(Modifier.fillMaxWidth(), shape = itemCornerShape(), color = appColors.subtleSurface) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        shown.forEach { record ->
                            Row {
                                Box(Modifier.padding(top = 4.dp, end = 6.dp).size(6.dp).background(levelColor(record.level), RoundedCornerShape(3.dp)))
                                Text(
                                    record.text,
                                    color = appColors.onSurface.copy(alpha = 0.85f),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = if (expanded) 40 else 6,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                ShowMoreToggle(expanded, records.size, limit = 25) { expanded = !expanded }
            }
        }
        else -> {
            val entries = grouped.orEmpty().filter { logLevelBucket(it.level) in levels }
            if (entries.isEmpty()) {
                Text(stringResource(R.string.ha_logs_empty), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
            } else {
                val shown = if (expanded) entries else entries.take(15)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    shown.forEach { entry -> SystemLogRow(entry) }
                }
                ShowMoreToggle(expanded, entries.size, limit = 15) { expanded = !expanded }
            }
        }
    }
}

@Composable
private fun ShowMoreToggle(expanded: Boolean, total: Int, limit: Int, onToggle: () -> Unit) {
    if (total <= limit) return
    TextButton(onClick = onToggle) {
        Text(if (expanded) stringResource(R.string.logs_show_less) else stringResource(R.string.logs_show_all, total))
    }
}

@Composable
private fun SystemLogRow(entry: HaSystemLogEntry) {
    val appColors = LocalHKIAppColors.current
    var open by remember(entry.name, entry.timestamp) { mutableStateOf(false) }
    Surface(
        Modifier.fillMaxWidth().clickable { open = !open },
        shape = itemCornerShape(),
        color = appColors.subtleSurface
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    entry.level,
                    color = levelColor(entry.level),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    entry.name,
                    color = appColors.onMuted,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (entry.count > 1) {
                    Text(
                        stringResource(R.string.ha_logs_occurrences, entry.count),
                        color = appColors.onMuted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
            Text(
                entry.messages.firstOrNull().orEmpty(),
                color = appColors.onSurface,
                style = MaterialTheme.typography.bodySmall,
                maxLines = if (open) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis
            )
            if (open) {
                entry.messages.drop(1).forEach {
                    Text(it, color = appColors.onSurface.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
                }
                entry.source?.let {
                    Text(it, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                }
                entry.exception?.let {
                    Text(
                        it.trimEnd(),
                        color = appColors.onSurface.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
            entry.timestamp?.let {
                Text(formatHistoryClock(it, withDate = true), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
