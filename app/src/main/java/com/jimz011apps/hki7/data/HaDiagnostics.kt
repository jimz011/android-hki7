package com.jimz011apps.hki7.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.time.Instant
import java.time.OffsetDateTime

/** One of Home Assistant's persistent notifications (failed logins, integrations that need
 *  attention, `persistent_notification.create`): live HA state, not stored on the device. */
data class HaPersistentNotification(
    val id: String,
    val title: String?,
    val message: String,
    val createdAt: Long?
)

/** One `persistent_notification/subscribe` event: `current` (the full set on subscribe),
 *  `added`, `updated` or `removed`, each with the notifications it is about. */
data class HaPersistentNotificationEvent(val type: String, val notifications: List<HaPersistentNotification>)

/** Applies [event] to the notifications held so far, newest first. */
fun List<HaPersistentNotification>.applying(event: HaPersistentNotificationEvent): List<HaPersistentNotification> {
    val byId = when (event.type) {
        "current" -> event.notifications.associateBy { it.id }
        "removed" -> associateBy { it.id } - event.notifications.map { it.id }.toSet()
        else -> associateBy { it.id } + event.notifications.associateBy { it.id }
    }
    return byId.values.sortedByDescending { it.createdAt ?: 0L }
}

internal fun parsePersistentNotificationEvent(event: JsonObject): HaPersistentNotificationEvent? {
    val type = (event["type"] as? JsonPrimitive)?.contentOrNull ?: return null
    val map = event["notifications"] as? JsonObject ?: return HaPersistentNotificationEvent(type, emptyList())
    val list = map.mapNotNull { (key, value) ->
        val obj = value as? JsonObject ?: return@mapNotNull null
        HaPersistentNotification(
            id = obj.str("notification_id") ?: key,
            title = obj.str("title")?.takeIf { it.isNotBlank() },
            message = obj.str("message").orEmpty(),
            createdAt = obj.str("created_at")?.let(::parseIsoMillis)
        )
    }
    return HaPersistentNotificationEvent(type, list)
}

/** One grouped entry from Home Assistant's `system_log/list` (Settings > System > Logs). */
data class HaSystemLogEntry(
    val name: String,
    val level: String,
    val messages: List<String>,
    val source: String?,
    val timestamp: Long?,
    val firstOccurred: Long?,
    val count: Int,
    val exception: String?
) {
    /** Text for the clipboard, close to what Home Assistant's own log viewer copies. */
    fun asText(): String = buildString {
        append("Logger: ").append(name).append('\n')
        source?.let { append("Source: ").append(it).append('\n') }
        append("Level: ").append(level)
        if (count > 1) append(" (").append(count).append(" occurrences)")
        append('\n')
        messages.forEach { append(it).append('\n') }
        exception?.takeIf { it.isNotBlank() }?.let { append(it.trimEnd()).append('\n') }
    }
}

internal fun parseSystemLog(result: JsonArray): List<HaSystemLogEntry> = result.mapNotNull { element ->
    val obj = element as? JsonObject ?: return@mapNotNull null
    val messages = when (val m = obj["message"]) {
        is JsonArray -> m.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        is JsonPrimitive -> listOfNotNull(m.contentOrNull)
        else -> emptyList()
    }
    val source = (obj["source"] as? JsonArray)?.let { arr ->
        val file = (arr.getOrNull(0) as? JsonPrimitive)?.contentOrNull
        val line = (arr.getOrNull(1) as? JsonPrimitive)?.intOrNull
        file?.let { if (line != null) "$it:$line" else it }
    }
    HaSystemLogEntry(
        name = obj.str("name").orEmpty(),
        level = obj.str("level")?.uppercase() ?: "INFO",
        messages = messages,
        source = source,
        timestamp = obj.epochSeconds("timestamp"),
        firstOccurred = obj.epochSeconds("first_occurred"),
        count = (obj["count"] as? JsonPrimitive)?.intOrNull ?: 1,
        exception = obj.str("exception")?.takeIf { it.isNotBlank() }
    )
}.sortedByDescending { it.timestamp ?: 0L }

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.epochSeconds(key: String): Long? =
    (this[key] as? JsonPrimitive)?.doubleOrNull?.let { (it * 1000).toLong() }

internal fun parseIsoMillis(value: String): Long? =
    runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()

/** One record of the raw `home-assistant.log`: its first line plus any traceback lines under it. */
data class HaRawLogRecord(val level: String, val text: String)

private val rawLogLineStart = Regex("""^\d{4}-\d{2}-\d{2}[ T]\d{2}:\d{2}:\d{2}(?:[.,]\d+)?\s+(DEBUG|INFO|WARNING|ERROR|CRITICAL|FATAL)\b""")

/** Splits the raw log into records, keeping only the last [maxRecords] (the log can be large). */
fun parseRawHaLog(text: String, maxRecords: Int = 2000): List<HaRawLogRecord> {
    val records = ArrayDeque<HaRawLogRecord>()
    var level = "INFO"
    val current = StringBuilder()
    fun flush() {
        if (current.isNotEmpty()) {
            records.addLast(HaRawLogRecord(level, current.toString().trimEnd()))
            if (records.size > maxRecords) records.removeFirst()
            current.setLength(0)
        }
    }
    text.lineSequence().forEach { line ->
        val match = rawLogLineStart.find(line)
        if (match != null) {
            flush()
            level = match.groupValues[1].let { if (it == "FATAL") "CRITICAL" else it }
        }
        if (line.isNotEmpty() || current.isNotEmpty()) current.append(line).append('\n')
    }
    flush()
    return records.toList()
}

/** The level filter's buckets: CRITICAL counts as an error, as in Home Assistant's log viewer. */
fun logLevelBucket(level: String): String = when (level.uppercase()) {
    "CRITICAL", "FATAL", "ERROR" -> "ERROR"
    "WARNING", "WARN" -> "WARNING"
    "DEBUG" -> "DEBUG"
    else -> "INFO"
}
