package com.jimz011apps.hki7.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Duplicacy Web Edition. It has no public API: its pages render the backup list server-side and
 * poll `/get_backup_status` (and `/get_schedule_status`) with JSON posts. HKI 7 reads the same
 * two things — the Backup page's rows for names, the status call for results — plus the
 * dashboard's counts and storage-size chart. A Duplicacy password is handled by the in-app
 * sign-in, whose session cookie is sent along.
 */
data class DuplicacyBackup(
    /** "localhost-4": Duplicacy's own key, computer plus index. */
    val key: String,
    val computer: String,
    val index: Int,
    val name: String,
    val path: String?,
    val storage: String?,
    val running: Boolean,
    /** "success", "error", "warning" … */
    val statusCode: String?,
    val statusNote: String?,
    /** Duplicacy's own wording, such as "last hour" or "2 days ago". */
    val lastRun: String?,
    val percent: Int?,
) {
    val failed get() = statusCode != null && statusCode != "success" && !running
}

data class DuplicacyDashboard(
    val storages: Int?,
    val backups: Int?,
    val schedules: Int?,
    /** Footer lines under the counts ("All successfully checked", "0 active and 0 running"). */
    val notes: List<String>,
    /** Total storage size per day, oldest first, in bytes; null where nothing was recorded. */
    val storageSeries: List<Double?>,
    val labels: List<String>,
) {
    val latestStorageBytes get() = storageSeries.lastOrNull { it != null }
}

open class DuplicacyClient(private val config: ServiceConfig) {
    private val base = normalizeServiceUrl(config.url)
    private fun headers() = serviceHeaders(ConnectedService.DUPLICACY, base, config.apiKey)

    suspend fun test(): String = withContext(Dispatchers.IO) {
        val json = parseJsonOrNull(serviceRequest("Duplicacy", "$base/get_backup_status", "POST", headers(), "{}")).obj()
        if (json?.get("message").str() != "ok") throw ServiceException("Unexpected answer from Duplicacy")
        val count = json?.get("backup_status").obj()?.size ?: 0
        "Duplicacy Web · $count backups"
    }

    suspend fun backups(): List<DuplicacyBackup> = withContext(Dispatchers.IO) {
        val html = serviceRequest("Duplicacy", "$base/backup", headers = headers(), expectHtml = true)
        val rows = parseDuplicacyBackupRows(html)
        val status = parseJsonOrNull(serviceRequest("Duplicacy", "$base/get_backup_status", "POST", headers(), "{}")).obj()
            ?.get("backup_status").obj()
        val keys = (rows.keys + status?.keys.orEmpty()).distinct()
        keys.map { key ->
            val row = rows[key]
            val s = status?.get(key).obj()
            DuplicacyBackup(
                key = key,
                computer = key.substringBeforeLast('-'),
                index = key.substringAfterLast('-').toIntOrNull() ?: 0,
                name = row?.name ?: key,
                path = row?.path,
                storage = row?.storage,
                running = s?.get("is_running").bool() == true,
                statusCode = s?.get("status_code").str(),
                statusNote = s?.get("status_note").str(),
                lastRun = s?.get("last_time").str()?.takeIf { s?.get("log").str() != null },
                percent = s?.get("percentage").str()?.removeSuffix("%")?.toDoubleOrNull()?.toInt()
            )
        }.sortedBy { it.name.lowercase() }
    }

    suspend fun dashboard(): DuplicacyDashboard = withContext(Dispatchers.IO) {
        parseDuplicacyDashboard(serviceRequest("Duplicacy", "$base/dashboard", headers = headers(), expectHtml = true))
    }

    suspend fun startStop(backup: DuplicacyBackup, start: Boolean) = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("computer", backup.computer)
            put("index", backup.index)
            put("isStart", start)
        }
        val json = parseJsonOrNull(serviceRequest("Duplicacy", "$base/start_stop_backup", "POST", headers(), body.toString())).obj()
        val message = json?.get("message").str()
        if (message != "ok") throw ServiceException(message ?: "Duplicacy did not answer")
    }
}

internal data class DuplicacyRow(val name: String, val path: String?, val storage: String?)

private fun htmlText(raw: String): String =
    raw.replace(Regex("<[^>]+>"), " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&#39;", "'").replace("&quot;", "\"").replace(Regex("\\s+"), " ").trim()

/** The Backup page's rows: `id="localhost-4-row"`, then name, directory and storage columns. */
internal fun parseDuplicacyBackupRows(html: String): Map<String, DuplicacyRow> {
    val starts = Regex("""id="([A-Za-z0-9_.-]+-\d+)-row"""").findAll(html).toList()
    return starts.mapIndexed { i, match ->
        val end = starts.getOrNull(i + 1)?.range?.first ?: minOf(html.length, match.range.last + 6000)
        val chunk = html.substring(match.range.last, end)
        val columns = chunk.split(Regex("""<div class="col-sm-\d+"""")).drop(1)
        val name = columns.getOrNull(0)?.let(::htmlText)?.takeIf { it.isNotEmpty() } ?: match.groupValues[1]
        val path = columns.getOrNull(1)?.let(::htmlText)?.takeIf { it.isNotEmpty() }
        val storage = columns.getOrNull(2)?.let { col ->
            // "LocalBackup <br> <small>/backups</small>": the storage name is before the break.
            htmlText(col.substringBefore("<br")).ifEmpty { null }
        }
        match.groupValues[1] to DuplicacyRow(name.removePrefix(">").trim(), path?.removePrefix(">")?.trim(), storage?.removePrefix(">")?.trim())
    }.toMap()
}

internal fun parseDuplicacyDashboard(html: String): DuplicacyDashboard {
    fun count(label: String) = Regex("""<p>\s*$label\s*</p>\s*([\d,]+)""").find(html)?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull()
    val notes = Regex("""<div class="stats">\s*(?:<i[^>]*></i>)?\s*([^<]+?)\s*</div>""").findAll(html).map { it.groupValues[1].trim() }
        .filter { it.isNotEmpty() }.toList()
    val chart = html.substringAfter("#chartStorages", "")
    val labels = Regex("""labels:\s*\[(.*?)]""", RegexOption.DOT_MATCHES_ALL).find(chart)?.groupValues?.get(1)
        ?.split(',')?.map { it.trim().trim('"') }?.filter { it.isNotEmpty() }.orEmpty()
    val seriesBlock = chart.substringAfter("series:", "").substringBefore("]}", "")
    val series = Regex("""\[([^\[\]]*)]""").findAll(seriesBlock).map { m ->
        m.groupValues[1].split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { it.toDoubleOrNull() }
    }.toList()
    // One series per storage; the total per day is the sum of what each recorded.
    val days = series.maxOfOrNull { it.size } ?: 0
    val last = arrayOfNulls<Double>(series.size)
    val total = (0 until days).map { day ->
        var any = false
        series.forEachIndexed { s, values ->
            values.getOrNull(day)?.let { last[s] = it; any = true }
        }
        if (any) last.filterNotNull().sum().takeIf { it > 0 } else null
    }
    return DuplicacyDashboard(count("Storages"), count("Backups"), count("Schedules"), notes, total, labels)
}
