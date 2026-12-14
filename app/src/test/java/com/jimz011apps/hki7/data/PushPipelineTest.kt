package com.jimz011apps.hki7.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * The push pipeline in isolation: a fake processor stands in for the history and Android, so the
 * ordering, retry, overflow and crash-replay rules can be driven in virtual time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PushPipelineTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val log = mutableListOf<String>()

    @Before
    fun captureDiagnostics() {
        PushDiagnostics.sink = { synchronized(log) { log += it } }
    }

    @After
    fun restoreDiagnostics() {
        synchronized(log) { log.forEach(::println) }
        PushDiagnostics.sink = {}
    }

    /** Stands in for the history store and the shade. Commit is idempotent by id, like the real one. */
    private class FakeProcessor(
        private val followUpTime: (PushDelivery) -> kotlin.time.Duration = { 0.seconds },
        private val failCommit: (PushDelivery, attempt: Int) -> Boolean = { _, _ -> false }
    ) : PushProcessor {
        val history = mutableListOf<PushDelivery>()
        val shown = mutableListOf<Pair<String, Boolean>>()
        val attempts = mutableMapOf<String, Int>()

        override suspend fun commit(delivery: PushDelivery): PushFollowUp? {
            val attempt = (attempts[delivery.id] ?: 0) + 1
            attempts[delivery.id] = attempt
            if (failCommit(delivery, attempt)) throw IOException("store unavailable")
            if (history.any { it.id == delivery.id }) return null
            history += delivery
            return PushFollowUp { mediaAllowed ->
                if (mediaAllowed) delay(followUpTime(delivery))
                shown += delivery.id to mediaAllowed
            }
        }
    }

    private fun TestScope.pipeline(
        processor: PushProcessor,
        dir: File = temp.newFolder(),
        maxFollowUps: Int = 16
    ): Pair<PushPipeline, PushInbox> {
        val inbox = PushInbox(dir, io = StandardTestDispatcher(testScheduler))
        return PushPipeline(inbox, processor, workerScope(), maxFollowUps = maxFollowUps) to inbox
    }

    /**
     * The pipeline's own scope, on the test scheduler but not a child of the test: its worker
     * waits forever by design, and runTest's backgroundScope is skipped by advanceUntilIdle.
     */
    private fun TestScope.workerScope() = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())

    private fun alarmEvent(index: Int, message: String, state: String, confirmId: String): JsonObject =
        Json.parseToJsonElement(
            """
            {
              "title": "TEST — Alarm",
              "message": "$message",
              "hass_confirm_id": "$confirmId",
              "data": {
                "entity_id": "alarm_control_panel.home_alarm",
                "tag": "alarm-status-alarm-burst-retest-20261214-$index-1797204749113",
                "alarm_event_id": "alarm-burst-retest-20261214-$index-1797204749113",
                "alarm_state": "$state",
                "alarm_test": true,
                "notification_type": "alarm",
                "channel": "Alarm",
                "priority": "high",
                "ttl": 86400,
                "icon_url": "/media/local/notification-products-v2/home-alarm-transparent-v5.png",
                "device_model": "Schings Home Alarm"
              }
            }
            """.trimIndent()
        ).jsonObject

    private val armed get() = alarmEvent(0, "Het alarm is ingeschakeld: thuisbeveiliging.", "armed_home", "c0ffee000000000000000000000000a1")
    private val disarmed get() = alarmEvent(1, "Het alarm is uitgeschakeld.", "disarmed", "c0ffee000000000000000000000000b2")

    private fun PushDelivery.tag() = (event["data"] as JsonObject)["tag"]?.jsonPrimitive?.contentOrNull

    @Test
    fun theReportedAlarmPairBothArriveAtAnySpacing() {
        for (spacingMs in listOf(0L, 1L, 25L)) runTest {
            // The icon (`icon_url`) takes 12 s: longer than Home Assistant's confirmation timeout.
            val processor = FakeProcessor(followUpTime = { 12.seconds })
            val (pipeline, _) = pipeline(processor)
            val first = PushDelivery.from(armed, "home", "Home", receivedAt = 1_000)
            val second = PushDelivery.from(disarmed, "home", "Home", receivedAt = 1_000 + spacingMs)

            pipeline.intake(first)
            advanceTimeBy(spacingMs)
            pipeline.intake(second)
            runCurrent()

            // Both are in the history long before the first one's icon is done.
            assertEquals(listOf(first.id, second.id), processor.history.map { it.id })
            assertEquals(
                listOf(
                    "alarm-status-alarm-burst-retest-20261214-0-1797204749113",
                    "alarm-status-alarm-burst-retest-20261214-1-1797204749113"
                ),
                processor.history.map { it.tag() }
            )
            assertTrue(processor.shown.isEmpty())
            advanceUntilIdle()
            assertEquals(setOf(first.id, second.id), processor.shown.map { it.first }.toSet())
        }
    }

    @Test
    fun intakeReturnsBeforeAnyProcessing() = runTest {
        val gate = CompletableDeferred<Unit>()
        val processor = object : PushProcessor {
            val committed = mutableListOf<String>()
            override suspend fun commit(delivery: PushDelivery): PushFollowUp? {
                gate.await()
                committed += delivery.id
                return null
            }
        }
        val (pipeline, inbox) = pipeline(processor)
        // The worker is stuck on the first; intake of the next ones (what the confirmation waits
        // for) must not be.
        repeat(3) { pipeline.intake(PushDelivery.from(JsonObject(armed - "hass_confirm_id"), "home", null)) }
        runCurrent()
        assertEquals(3, inbox.depth())
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(3, processor.committed.size)
        assertEquals(0, inbox.depth())
    }

    @Test
    fun aBurstOfDistinctNotificationsIsKeptInOrder() = runTest {
        val processor = FakeProcessor(followUpTime = { 3.seconds })
        val (pipeline, inbox) = pipeline(processor)
        val deliveries = (0 until 15).map { i ->
            PushDelivery.from(alarmEvent(i, "Bericht $i", "disarmed", "confirm-$i"), "home", "Home", receivedAt = 5_000L + i)
        }
        deliveries.forEach { pipeline.intake(it) }
        advanceUntilIdle()
        assertEquals(deliveries.map { it.id }, processor.history.map { it.id })
        assertEquals(15, processor.shown.size)
        assertEquals(0, inbox.depth())
        assertEquals(0, pipeline.followUpsInFlight)
    }

    @Test
    fun untaggedAndSameTagNotificationsAreNeverMerged() = runTest {
        val processor = FakeProcessor()
        val (pipeline, _) = pipeline(processor)
        val untagged = Json.parseToJsonElement("""{"message":"Wasmachine klaar"}""").jsonObject
        // Identical text, entity and time: still two pushes, two entries.
        pipeline.intake(PushDelivery.from(untagged, "home", null, receivedAt = 7))
        pipeline.intake(PushDelivery.from(untagged, "home", null, receivedAt = 7))
        // Same tag twice: both reach the history; replacing in the shade is the tag's job.
        pipeline.intake(PushDelivery.from(JsonObject(armed - "hass_confirm_id"), "home", null))
        pipeline.intake(PushDelivery.from(JsonObject(armed - "hass_confirm_id"), "home", null))
        advanceUntilIdle()
        assertEquals(4, processor.history.map { it.id }.toSet().size)
    }

    @Test
    fun aDuplicateTransmissionIsDroppedButADistinctOneIsNot() = runTest {
        val processor = FakeProcessor()
        val (pipeline, _) = pipeline(processor)
        pipeline.intake(PushDelivery.from(armed, "home", null))
        // The same hass_confirm_id again: Home Assistant transmitted this one push twice.
        pipeline.intake(PushDelivery.from(armed, "home", null))
        pipeline.intake(PushDelivery.from(disarmed, "home", null))
        advanceUntilIdle()
        assertEquals(2, processor.history.size)
        assertTrue(log.any { "intake.duplicate" in it })
    }

    @Test
    fun aFailingNotificationDoesNotHoldUpTheNextOne() = runTest {
        val processor = FakeProcessor(failCommit = { delivery, attempt -> delivery.tag()?.endsWith("-0-1797204749113") == true && attempt <= 2 })
        val (pipeline, inbox) = pipeline(processor)
        val first = PushDelivery.from(armed, "home", null)
        val second = PushDelivery.from(disarmed, "home", null)
        pipeline.intake(first)
        pipeline.intake(second)
        runCurrent()
        // The second is in while the first waits for its retry.
        assertEquals(listOf(second.id), processor.history.map { it.id })
        assertEquals(1, inbox.depth())
        advanceUntilIdle()
        assertEquals(listOf(second.id, first.id), processor.history.map { it.id })
        assertEquals(0, inbox.depth())
    }

    @Test
    fun aNotificationThatKeepsFailingIsSetAsideNotLost() = runTest {
        val dir = temp.newFolder()
        val processor = FakeProcessor(failCommit = { delivery, _ -> delivery.tag()?.endsWith("-0-1797204749113") == true })
        val (pipeline, inbox) = pipeline(processor, dir)
        pipeline.intake(PushDelivery.from(armed, "home", null))
        pipeline.intake(PushDelivery.from(disarmed, "home", null))
        advanceUntilIdle()
        assertEquals(1, processor.history.size)
        assertEquals(0, inbox.depth())
        assertEquals(1, File(dir, "failed").listFiles()!!.size)
        assertTrue(log.any { "process.setAside" in it })
    }

    @Test
    fun aDeliveryStoredBeforeTheProcessDiedIsCommittedOnTheNextStart() = runTest {
        val dir = temp.newFolder()
        // First process: stored, then killed before the worker ran.
        val dead = CoroutineScope(Job()).apply { cancel() }
        val first = PushPipeline(PushInbox(dir, io = StandardTestDispatcher(testScheduler)), FakeProcessor(), dead)
        val delivery = PushDelivery.from(armed, "home", "Home")
        first.intake(delivery)

        // Next process.
        val processor = FakeProcessor()
        val (pipeline, inbox) = pipeline(processor, dir)
        pipeline.start()
        advanceUntilIdle()
        assertEquals(listOf(delivery.id), processor.history.map { it.id })
        assertEquals(0, inbox.depth())
    }

    @Test
    fun aReplayOfAnAlreadyCommittedDeliveryIsNotAddedTwice() = runTest {
        val dir = temp.newFolder()
        val processor = FakeProcessor()
        val delivery = PushDelivery.from(armed, "home", "Home")
        // Committed, then killed before the inbox file was removed.
        processor.commit(delivery)
        val inbox = PushInbox(dir, io = StandardTestDispatcher(testScheduler))
        inbox.accept(delivery)
        val pipeline = PushPipeline(inbox, processor, workerScope())
        pipeline.start()
        advanceUntilIdle()
        assertEquals(1, processor.history.size)
        assertEquals(0, inbox.depth())
    }

    @Test
    fun cancellingTheSubscriptionAfterIntakeLeavesTheNotificationQueued() = runTest {
        val processor = FakeProcessor()
        val (pipeline, inbox) = pipeline(processor)
        // A subscription that is cancelled straight after handing over its event (a foreground to
        // background handover, a preference change, a dropped socket).
        val subscription = launch {
            pipeline.intake(PushDelivery.from(armed, "home", null))
            awaitCancellation()
        }
        runCurrent()
        subscription.cancel()
        advanceUntilIdle()
        assertEquals(1, processor.history.size)
        assertEquals(0, inbox.depth())
    }

    @Test
    fun overflowShowsTextOnlyInsteadOfDropping() = runTest {
        val processor = FakeProcessor(followUpTime = { 60.seconds })
        val (pipeline, _) = pipeline(processor, maxFollowUps = 2)
        repeat(5) { i -> pipeline.intake(PushDelivery.from(alarmEvent(i, "m$i", "disarmed", "c$i"), "home", null)) }
        runCurrent()
        assertEquals(5, processor.history.size)
        // Two are downloading; the other three went out text-only right away.
        assertEquals(3, processor.shown.count { !it.second })
        advanceUntilIdle()
        assertEquals(5, processor.shown.size)
        assertTrue(log.any { "followup.overflow" in it })
    }

    @Test
    fun aFailedFollowUpIsReportedAndTheNextStillShows() = runTest {
        val processor = object : PushProcessor {
            val shown = mutableListOf<String>()
            override suspend fun commit(delivery: PushDelivery): PushFollowUp = PushFollowUp {
                if (delivery.transportId == "boom") throw IllegalStateException("render failed")
                shown += delivery.id
            }
        }
        val (pipeline, _) = pipeline(processor)
        pipeline.intake(PushDelivery("a", "home", null, "boom", 1, JsonObject(emptyMap())))
        pipeline.intake(PushDelivery("b", "home", null, "fine", 2, JsonObject(emptyMap())))
        advanceUntilIdle()
        assertEquals(listOf("b"), processor.shown)
        assertTrue(log.any { "followup.failed" in it && "IllegalStateException" in it })
    }

    @Test
    fun deliveryKeepsTheTransportIdentityApartFromTheEvent() {
        val delivery = PushDelivery.from(armed, "home", "Home", receivedAt = 42, id = "fixed")
        assertEquals("c0ffee000000000000000000000000a1", delivery.transportId)
        assertNull(delivery.event["hass_confirm_id"])
        assertEquals("Het alarm is ingeschakeld: thuisbeveiliging.", delivery.event["message"]?.jsonPrimitive?.contentOrNull)
        assertNull(PushDelivery.from(Json.parseToJsonElement("""{"message":"x"}""").jsonObject, null, null).transportId)
    }

    @Test
    fun diagnosticsNeverCarryTheMessageOrTheAttachmentUrl() = runTest {
        val (pipeline, _) = pipeline(FakeProcessor())
        pipeline.intake(PushDelivery.from(armed, "home-instance-id", "Home"))
        advanceUntilIdle()
        val all = log.joinToString("\n")
        assertFalse("ingeschakeld" in all)
        assertFalse("/media/local" in all)
        assertFalse("home-instance-id" in all)
        assertTrue(all.contains("inst=home-ins"))
    }

    @Test
    fun theInboxSetsAsideUnreadableFilesAndDropsHalfWrittenOnes() = runTest {
        val dir = temp.newFolder()
        File(dir, "0000000000001-000000001-broken.json").writeText("{not json")
        File(dir, "0000000000002-000000002-cut.json.tmp").writeText("{\"id\":")
        val inbox = PushInbox(dir, io = StandardTestDispatcher(testScheduler))
        inbox.accept(PushDelivery.from(armed, "home", null))
        val pending = inbox.pending()
        assertEquals(1, pending.size)
        assertFalse(File(dir, "0000000000002-000000002-cut.json.tmp").exists())
        assertTrue(File(dir, "failed/0000000000001-000000001-broken.json").exists())
    }

    @Test
    fun aSlowDownloadIsAbandonedAtItsDeadline() = runBlocking {
        val release = CountDownLatch(1)
        val aborted = AtomicBoolean(false)
        val started = System.nanoTime()
        val outcome = withAttachmentDeadline<String>(300.milliseconds, abort = { aborted.set(true); release.countDown() }) {
            release.await(30, TimeUnit.SECONDS)
            AttachmentOutcome.Done("late")
        }
        val tookMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(AttachmentOutcome.TimedOut, outcome)
        assertTrue(aborted.get())
        assertTrue("took $tookMs ms", tookMs < 5_000)
    }

    @Test
    fun downloadOutcomesAreReported() = runBlocking {
        assertEquals(AttachmentOutcome.Done("ok"), withAttachmentDeadline(5.seconds, abort = {}) { AttachmentOutcome.Done("ok") })
        assertEquals(AttachmentOutcome.Failed("http 404"), withAttachmentDeadline<String>(5.seconds, abort = {}) { AttachmentOutcome.Failed("http 404") })
        assertEquals(
            AttachmentOutcome.Failed("IOException"),
            withAttachmentDeadline<String>(5.seconds, abort = {}) { throw IOException("connection refused to http://secret") }
        )
    }

    @Test
    fun lateMediaNeverPostsOverANewerOrClearedNotification() {
        val tagged = systemNotificationId("home", "alarm", "first")
        NotificationPostGate.claim(tagged, "first")
        assertTrue(NotificationPostGate.mayPost(tagged, "first"))
        NotificationPostGate.claim(tagged, "second")
        assertFalse(NotificationPostGate.mayPost(tagged, "first"))
        assertTrue(NotificationPostGate.mayPost(tagged, "second"))
        NotificationPostGate.clear(tagged)
        assertFalse(NotificationPostGate.mayPost(tagged, "second"))
        // Never seen (another process posted it): allowed, the shade's own check decides.
        assertTrue(NotificationPostGate.mayPost(systemNotificationId("home", "other", "x"), "x"))
    }

    @Test
    fun notificationIdsFollowTheTagAndTheInstance() {
        val armedTag = "alarm-status-alarm-burst-retest-20261214-0-1797204749113"
        val disarmedTag = "alarm-status-alarm-burst-retest-20261214-1-1797204749113"
        assertNotEquals(systemNotificationId("home", armedTag, "a"), systemNotificationId("home", disarmedTag, "b"))
        assertEquals(systemNotificationId("home", armedTag, "a"), systemNotificationId("home", armedTag, "b"))
        assertNotEquals(systemNotificationId("home", armedTag, "a"), systemNotificationId("cabin", armedTag, "a"))
        assertNotEquals(systemNotificationId("home", null, "a"), systemNotificationId("home", null, "b"))
    }

    @Test
    fun attachmentsOnlyEnrichAnEntryThatIsStillThere() {
        val history = listOf(
            HKINotification(id = "a", message = "one", timestamp = 1),
            HKINotification(id = "b", message = "two", timestamp = 2, imagePath = "/kept.jpg")
        )
        assertNull(history.withAttachments("gone", "/x.jpg", "/x.png"))
        val enriched = history.withAttachments("b", "/new.jpg", "/icon.png")!!
        assertEquals("/kept.jpg", enriched[1].imagePath)
        assertEquals("/icon.png", enriched[1].iconPath)
        assertNull(enriched[0].iconPath)
    }
}
