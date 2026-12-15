package com.jimz011apps.hki7.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/*
 * The push notification pipeline, from Home Assistant's local push channel to the history and the
 * shade, in three stages that never wait on one another:
 *
 *  1. Intake (the websocket reader): each event is written to [PushInbox] (one small file, fsynced
 *     and renamed into place) and only then confirmed to Home Assistant. Nothing slower than that
 *     write happens before the next event is read, so a slow picture can no longer hold back the
 *     confirmation of the push behind it.
 *  2. Commit (one worker, in arrival order): the text goes into the history and the inbox file is
 *     removed. This is what makes a notification "received" as far as the app is concerned.
 *  3. Follow-up (bounded, concurrent): the Android notification, `data.icon_url`/`data.image`
 *     with a hard deadline, then the history entry and the shade are enriched. A picture that
 *     fails or times out leaves the text-only notification in place.
 *
 * Remaining loss windows, which Home Assistant's protocol does not let the app close:
 *  - The process dies after a frame arrived but before its inbox file is written. Nothing was
 *    confirmed, so Home Assistant times out (10 s) and sends it to the registration's `push_url`.
 *    That is the optional UnifiedPush backup ([UnifiedPushFallback]); without one, Home Assistant
 *    logs the failure and the notification is gone. The same applies to a subscription Home
 *    Assistant tears down itself (a second subscription for the same webhook replaces the first
 *    without telling it).
 *  - The process dies after the history commit but before the Android notification is posted
 *    (at most [FIRST_POST_GRACE]): the entry is in the history, the shade never shows it.
 *  - The process dies while a picture downloads: the entry stays text-only.
 * A file written but not yet committed when the process dies is committed on the next start.
 */

/** One push as accepted from Home Assistant: the unit the inbox stores and the worker commits. */
@Serializable
data class PushDelivery(
    /** Becomes the history entry's id, so a replay after a crash finds the entry it already made. */
    val id: String,
    val instanceId: String?,
    val instanceName: String?,
    /** `hass_confirm_id`: Home Assistant's identity for this one transmission. */
    val transportId: String?,
    val receivedAt: Long,
    val event: JsonObject
) {
    companion object {
        fun from(
            event: JsonObject,
            instanceId: String?,
            instanceName: String?,
            receivedAt: Long = System.currentTimeMillis(),
            id: String = UUID.randomUUID().toString()
        ): PushDelivery = PushDelivery(
            id = id,
            instanceId = instanceId,
            instanceName = instanceName,
            transportId = event["hass_confirm_id"]?.jsonPrimitive?.contentOrNull,
            receivedAt = receivedAt,
            event = JsonObject(event - "hass_confirm_id")
        )
    }
}

/**
 * Correlated, redacted push diagnostics. Lines carry a timestamp, the instance and event (the first
 * 8 characters of random ids only) and a stage; never a token, webhook id, URL, title or message.
 * Kept in a small ring for the in-app log and written to logcat under `HKI7Push`.
 */
object PushDiagnostics {
    private const val CAPACITY = 300
    private val ring = ArrayDeque<Pair<Long, String>>()
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<(Long, String) -> Unit>()

    @Volatile
    internal var sink: (String) -> Unit = { line -> val _ = runCatching { android.util.Log.i("HKI7Push", line) } }

    fun record(stage: String, instanceId: String? = null, eventId: String? = null, detail: String = "") {
        val now = System.currentTimeMillis()
        val body = buildString {
            append(stage)
            instanceId?.let { append(" inst=").append(it.take(8)) }
            eventId?.let { append(" ev=").append(it.take(8)) }
            if (detail.isNotEmpty()) append(' ').append(detail)
        }
        synchronized(ring) {
            if (ring.size >= CAPACITY) ring.removeFirst()
            ring.addLast(now to body)
        }
        sink("${Instant.ofEpochMilli(now)} $body")
        listeners.forEach { val _ = runCatching { it(now, body) } }
    }

    /** Oldest first, each with the time it was recorded. */
    fun recent(): List<Pair<Long, String>> = synchronized(ring) { ring.toList() }

    /**
     * Also sends every new line to [listener] (the connection log in Settings, while the app is
     * open). Returns the lines recorded before, so the listener can show those too.
     */
    fun addListener(listener: (Long, String) -> Unit): List<Pair<Long, String>> = synchronized(ring) {
        listeners += listener
        ring.toList()
    }

    fun removeListener(listener: (Long, String) -> Unit) {
        listeners -= listener
    }

    /** Exception class only: messages can carry URLs. */
    fun describe(error: Throwable): String = error::class.java.simpleName
}

/**
 * The durable intake queue: one JSON file per accepted push, written to a temp file, fsynced and
 * renamed, so a file is either whole or absent. Duplicate transmissions (the same
 * `hass_confirm_id`) are refused while the original is pending or recently seen, also after a
 * restart: the UnifiedPush backup can bring a copy of a push the app stored just before it died.
 */
class PushInbox(
    private val dir: File,
    private val json: Json = appJson,
    private val io: CoroutineDispatcher = Dispatchers.IO
) {
    sealed interface Accept {
        data class Stored(val depth: Int) : Accept
        data object Duplicate : Accept
    }

    data class Pending(val file: File, val delivery: PushDelivery)

    private val mutex = Mutex()
    private val sequence = AtomicLong()
    private val failedDir get() = File(dir, "failed")
    private val seenFile get() = File(dir, "seen")
    /** Transport ids seen lately, oldest first; seeded from the pending files on first use. */
    private var seen: LinkedHashSet<String>? = null

    suspend fun accept(delivery: PushDelivery): Accept = mutex.withLock {
        withContext(io) {
            val seen = seenLocked()
            val transport = delivery.transportId
            if (transport != null && transport in seen) return@withContext Accept.Duplicate
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("push inbox unavailable")
            val name = "%013d-%09d-%s.json".format(delivery.receivedAt, sequence.incrementAndGet(), delivery.id)
            val temp = File(dir, "$name.tmp")
            FileOutputStream(temp).use { output ->
                output.write(json.encodeToString(PushDelivery.serializer(), delivery).toByteArray())
                output.fd.sync()
            }
            if (!temp.renameTo(File(dir, name))) {
                val _ = temp.delete()
                throw IOException("push inbox rename failed")
            }
            if (transport != null) {
                seen += transport
                while (seen.size > SEEN_CAPACITY) seen.remove(seen.first())
                // Best effort: losing it can only show a notification twice.
                val _ = runCatching { seenFile.writeText(seen.toList().takeLast(SEEN_PERSISTED).joinToString("\n")) }
            }
            Accept.Stored(pendingFilesLocked().size)
        }
    }

    /** Everything accepted and not yet committed, oldest first. Unreadable files are set aside. */
    suspend fun pending(): List<Pending> = mutex.withLock {
        withContext(io) {
            pendingFilesLocked().mapNotNull { file ->
                runCatching { json.decodeFromString(PushDelivery.serializer(), file.readText()) }
                    .map { Pending(file, it) }
                    .getOrElse {
                        PushDiagnostics.record("inbox.unreadable", detail = "file set aside")
                        quarantineLocked(file)
                        null
                    }
            }
        }
    }

    suspend fun depth(): Int = mutex.withLock { withContext(io) { pendingFilesLocked().size } }

    suspend fun remove(pending: Pending) = mutex.withLock {
        withContext(io) { val _ = pending.file.delete() }
    }

    /** Moves an entry that keeps failing out of the queue, kept on disk for diagnosis. */
    suspend fun quarantine(pending: Pending) = mutex.withLock {
        withContext(io) { quarantineLocked(pending.file) }
    }

    private fun quarantineLocked(file: File) {
        failedDir.mkdirs()
        if (!file.renameTo(File(failedDir, file.name))) {
            val _ = file.delete()
        }
        // The set-aside folder is for diagnosis, not an archive: keep the newest few.
        failedDir.listFiles()?.sortedBy { it.name }?.dropLast(FAILED_CAPACITY)?.forEach { val _ = it.delete() }
    }

    private fun pendingFilesLocked(): List<File> =
        dir.listFiles { file -> file.isFile && file.name.endsWith(".json") }?.sortedBy { it.name } ?: emptyList()

    private fun seenLocked(): LinkedHashSet<String> = seen ?: LinkedHashSet<String>().also { set ->
        val _ = runCatching { if (seenFile.isFile) set += seenFile.readLines().filter { it.isNotBlank() } }
        pendingFilesLocked().forEach { file ->
            runCatching { json.decodeFromString(PushDelivery.serializer(), file.readText()) }
                .getOrNull()?.transportId?.let(set::add)
        }
        // Leftover temp files are writes a crash cut short; they were never confirmed.
        dir.listFiles { file -> file.name.endsWith(".tmp") }?.forEach { val _ = it.delete() }
        seen = set
    }

    companion object {
        private const val SEEN_CAPACITY = 512
        private const val SEEN_PERSISTED = 64
        private const val FAILED_CAPACITY = 20
    }
}

/** The work left once a notification is in the history: its Android notification and media. */
fun interface PushFollowUp {
    /** [mediaAllowed] is false when the pipeline is overloaded: text only, at once. */
    suspend fun run(mediaAllowed: Boolean)
}

fun interface PushProcessor {
    /**
     * Puts [delivery] in the history. Returns the rest of the work, or null when there is none
     * (`clear_notification`, an entry already committed before a crash). Throws to be retried.
     */
    suspend fun commit(delivery: PushDelivery): PushFollowUp?
}

/**
 * Drives the inbox: one worker commits in arrival order, follow-ups run beside it, at most
 * [maxFollowUps] at a time. Past that, a notification is shown text-only straight away rather
 * than queued behind the downloads: the overflow is logged, never dropped. A commit that throws
 * is retried [maxAttempts] times without holding up the entries behind it, then set aside.
 */
class PushPipeline(
    private val inbox: PushInbox,
    private val processor: PushProcessor,
    private val scope: CoroutineScope,
    private val maxFollowUps: Int = 16,
    private val maxAttempts: Int = 3,
    private val retryDelay: Duration = 2.seconds
) {
    private val wake = Channel<Unit>(Channel.CONFLATED)
    /** Deliveries the inbox could not store (disk full): kept in memory rather than lost. */
    private val memoryQueue = ConcurrentLinkedQueue<PushDelivery>()
    private val followUps = AtomicInteger()
    private val attempts = HashMap<String, Int>()
    private var worker: Job? = null

    val followUpsInFlight: Int get() = followUps.get()

    fun start() {
        synchronized(this) {
            if (worker?.isActive != true) worker = scope.launch { runWorker() }
        }
        val _ = wake.trySend(Unit)
    }

    /**
     * Stage 1: stores [delivery] and returns once it is safe to confirm to Home Assistant. Only
     * cancellation of the caller escapes: a push that can't be written is queued in memory.
     */
    suspend fun intake(delivery: PushDelivery) {
        PushDiagnostics.record("push.received", delivery.instanceId, delivery.id,
            "transport=${delivery.transportId?.take(8) ?: "none"}")
        try {
            when (val result = inbox.accept(delivery)) {
                is PushInbox.Accept.Stored ->
                    PushDiagnostics.record("intake.persisted", delivery.instanceId, delivery.id, "depth=${result.depth}")
                PushInbox.Accept.Duplicate -> {
                    PushDiagnostics.record("intake.duplicate", delivery.instanceId, delivery.id,
                        "transport=${delivery.transportId?.take(8)} skipped")
                    return
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            memoryQueue += delivery
            PushDiagnostics.record("intake.memory", delivery.instanceId, delivery.id,
                "inbox write failed (${PushDiagnostics.describe(e)}), queued in memory, depth=${memoryQueue.size}")
        }
        start()
    }

    /** Returns once nothing is waiting or being shown. Needs [start] to have been called. */
    suspend fun awaitIdle() {
        var quiet = 0
        // Twice in a row: between an entry leaving the inbox and its follow-up there is a gap.
        while (quiet < 2) {
            quiet = if (followUps.get() == 0 && memoryQueue.isEmpty() && inbox.depth() == 0) quiet + 1 else 0
            delay(250.milliseconds)
        }
    }

    private suspend fun runWorker() {
        while (true) {
            drain()
            wake.receive()
        }
    }

    /** Commits everything waiting. Visible for tests, which drive the pipeline step by step. */
    internal suspend fun drain() {
        // Failed once in this pass: skipped until the retry, so they never block the rest.
        val failed = HashSet<String>()
        while (true) {
            var committed = 0
            repeat(memoryQueue.size) {
                val delivery = memoryQueue.poll() ?: return@repeat
                when {
                    delivery.id in failed -> memoryQueue += delivery
                    process(delivery, pending = null) -> committed++
                    else -> {
                        failed += delivery.id
                        memoryQueue += delivery
                    }
                }
            }
            for (entry in inbox.pending()) {
                if (entry.delivery.id in failed) continue
                if (process(entry.delivery, entry)) committed++ else failed += entry.delivery.id
            }
            if (committed == 0) break
        }
        if (failed.isNotEmpty()) {
            scope.launch {
                delay(retryDelay)
                val _ = wake.trySend(Unit)
            }
        }
    }

    /** False when the commit failed and should be tried again later. */
    private suspend fun process(delivery: PushDelivery, pending: PushInbox.Pending?): Boolean {
        PushDiagnostics.record("process.start", delivery.instanceId, delivery.id,
            "depth=${pending?.let { inbox.depth() } ?: memoryQueue.size}")
        val followUp = try {
            processor.commit(delivery)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val attempt = (attempts[delivery.id] ?: 0) + 1
            attempts[delivery.id] = attempt
            PushDiagnostics.record("process.failed", delivery.instanceId, delivery.id,
                "attempt=$attempt ${PushDiagnostics.describe(e)}")
            if (attempt < maxAttempts) return false
            attempts -= delivery.id
            if (pending != null) inbox.quarantine(pending) else memoryQueue.remove(delivery)
            PushDiagnostics.record("process.setAside", delivery.instanceId, delivery.id, "after $attempt attempts")
            return true
        }
        attempts -= delivery.id
        if (pending != null) inbox.remove(pending)
        if (followUp != null) launchFollowUp(delivery, followUp)
        return true
    }

    private suspend fun launchFollowUp(delivery: PushDelivery, followUp: PushFollowUp) {
        if (followUps.incrementAndGet() > maxFollowUps) {
            followUps.decrementAndGet()
            PushDiagnostics.record("followup.overflow", delivery.instanceId, delivery.id,
                "inFlight=$maxFollowUps, showing text only")
            runFollowUp(delivery, followUp, mediaAllowed = false)
            return
        }
        scope.launch {
            try {
                runFollowUp(delivery, followUp, mediaAllowed = true)
            } finally {
                followUps.decrementAndGet()
            }
        }
    }

    private suspend fun runFollowUp(delivery: PushDelivery, followUp: PushFollowUp, mediaAllowed: Boolean) {
        try {
            followUp.run(mediaAllowed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PushDiagnostics.record("followup.failed", delivery.instanceId, delivery.id, PushDiagnostics.describe(e))
        }
    }

    companion object {
        @Volatile
        private var shared: PushPipeline? = null

        /** The process-wide pipeline. Starting it also commits anything a crash left in the inbox. */
        fun get(context: Context): PushPipeline = shared ?: synchronized(this) {
            shared ?: run {
                val app = context.applicationContext
                val prefs = PreferencesManager(app)
                PushPipeline(
                    inbox = PushInbox(File(app.filesDir, "push_inbox")),
                    processor = { delivery ->
                        PushNotificationHandler(app, prefs, delivery.instanceId, delivery.instanceName).commit(delivery)
                    },
                    scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                ).also {
                    shared = it
                    it.start()
                }
            }
        }
    }
}

/** How long the first Android notification waits for its pictures before going out as text. */
internal val FIRST_POST_GRACE = 1.5.seconds

/** The most a single picture download may take, connection and token renewal included. */
internal val NOTIFICATION_MEDIA_TIMEOUT = 20.seconds

/** The outcome of one attachment download, for the diagnostics and the caller. */
sealed interface AttachmentOutcome<out T> {
    data class Done<T>(val value: T) : AttachmentOutcome<T>
    data class Failed(val reason: String) : AttachmentOutcome<Nothing>
    data object TimedOut : AttachmentOutcome<Nothing>
}

/** Blocking downloads run here, so a timed-out one never holds up whoever gave up on it. */
private val attachmentScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * Runs blocking [work] with a hard [timeout]. HttpURLConnection's own timeouts bound each read,
 * not the whole transfer, and a blocking read doesn't notice coroutine cancellation; at the
 * deadline [abort] (disconnect) is called to break the read off and the caller moves on at once.
 */
internal suspend fun <T> withAttachmentDeadline(
    timeout: Duration,
    abort: () -> Unit,
    work: () -> AttachmentOutcome<T>
): AttachmentOutcome<T> {
    val download = attachmentScope.async {
        try {
            work()
        } catch (e: Exception) {
            AttachmentOutcome.Failed(PushDiagnostics.describe(e))
        }
    }
    return withTimeoutOrNull(timeout) { download.await() } ?: run {
        val _ = runCatching(abort)
        download.cancel()
        AttachmentOutcome.TimedOut
    }
}

/**
 * Which history entry each Android notification id belongs to right now, so a notification whose
 * first post waited for its pictures can't land on top of a newer one with the same tag, or bring
 * back one that `clear_notification` removed meanwhile.
 */
internal object NotificationPostGate {
    private const val CLEARED = ""
    private const val CAPACITY = 512
    private val owners = LinkedHashMap<Int, String>()

    @Synchronized
    fun claim(systemId: Int, historyId: String) {
        owners.remove(systemId)
        owners[systemId] = historyId
        while (owners.size > CAPACITY) owners.remove(owners.keys.first())
    }

    @Synchronized
    fun clear(systemId: Int) = claim(systemId, CLEARED)

    /** Whether [historyId] may still post under [systemId]. Unknown ids (after a restart) may. */
    @Synchronized
    fun mayPost(systemId: Int, historyId: String): Boolean = owners[systemId]?.let { it == historyId } ?: true
}

/**
 * Adds downloaded attachments to history entry [historyId], or null when the entry is gone
 * (deleted, cleared or purged while the media was on its way). Fields already set stay.
 */
internal fun List<HKINotification>.withAttachments(
    historyId: String,
    imagePath: String?,
    iconPath: String?
): List<HKINotification>? {
    if (none { it.id == historyId }) return null
    return map {
        if (it.id == historyId) it.copy(imagePath = it.imagePath ?: imagePath, iconPath = it.iconPath ?: iconPath) else it
    }
}
