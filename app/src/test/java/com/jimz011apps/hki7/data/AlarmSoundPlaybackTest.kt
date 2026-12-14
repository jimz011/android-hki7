package com.jimz011apps.hki7.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The alarm stream sound's rules without Android audio: which sound is tried, when playback
 * stops, and that the alarm volume always comes back. That a real phone actually makes a sound is
 * checked on the device, not here.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AlarmSoundPlaybackTest {
    private val log = mutableListOf<String>()

    @Before
    fun captureDiagnostics() {
        PushDiagnostics.sink = { synchronized(log) { log += it } }
    }

    @After
    fun restoreDiagnostics() {
        PushDiagnostics.sink = {}
    }

    // ---- Sound selection ----

    @Test
    fun theNotificationSoundComesFirstThenTheAlarmSoundThenHki7sOwn() {
        assertEquals(
            listOf("notification sound", "alarm sound", "bundled"),
            alarmSoundCandidates("content://0@media/internal/audio/media/51", "content://0@media/internal/audio/media/9").map { it.label }
        )
    }

    @Test
    fun aSoundSetToNoneIsSkippedNotPlayedAsSilence() {
        assertEquals(listOf("alarm sound", "bundled"), alarmSoundCandidates(null, "content://media/9").map { it.label })
        assertEquals(listOf("alarm sound", "bundled"), alarmSoundCandidates("", "content://media/9").map { it.label })
        assertEquals(listOf("notification sound", "bundled"), alarmSoundCandidates("content://media/51", " ").map { it.label })
        // Both None: there is still something to hear.
        assertEquals(listOf(AlarmSoundSource.Bundled), alarmSoundCandidates(null, null))
    }

    @Test
    fun soundsAreOpenedThroughTheSettingsUrisNotTheStoredValue() {
        val sources = alarmSoundCandidates("content://0@media/internal/audio/media/51?title=Brightline", "x")
        assertEquals(DEFAULT_NOTIFICATION_SOUND_URI, (sources[0] as AlarmSoundSource.Content).uri)
        assertEquals(DEFAULT_ALARM_SOUND_URI, (sources[1] as AlarmSoundSource.Content).uri)
    }

    // ---- Volume ----

    private class FakeVolume(var level: Int, val maximum: Int = 15) : AlarmVolume {
        var failSet = false
        val history = mutableListOf<Int>()
        override fun current() = level
        override fun max() = maximum
        override fun set(volume: Int) {
            if (failSet) throw SecurityException("not allowed")
            level = volume
            history += volume
        }
    }

    @Test
    fun maxRaisesTheAlarmVolumeAndPutsItBack() = runTest {
        val volume = FakeVolume(1)
        val guard = AlarmVolumeGuard(volume)
        assertEquals(15, guard.raise())
        guard.restore()
        assertEquals(1, volume.level)
    }

    @Test
    fun maxFromZeroIsAudibleAndReturnsToZero() = runTest {
        val volume = FakeVolume(0)
        val guard = AlarmVolumeGuard(volume)
        assertEquals(15, guard.raise())
        guard.restore()
        assertEquals(0, volume.level)
    }

    @Test
    fun overlappingMaxAlertsRestoreTheVolumeFromBeforeTheFirst() = runTest {
        val volume = FakeVolume(4)
        val guard = AlarmVolumeGuard(volume)
        guard.raise()
        guard.raise()
        guard.restore()
        assertEquals("still raised while the second sounds", 15, volume.level)
        guard.restore()
        assertEquals(4, volume.level)
        // Not set back to 15 by the second raise reading the raised level as "before".
        assertEquals(listOf(15, 4), volume.history)
    }

    private class FakeSaved(var level: Int? = null) : SavedAlarmVolume {
        override fun get() = level
        override fun set(level: Int?) { this.level = level }
    }

    @Test
    fun theVolumeToRestoreIsSavedWhileRaisedAndClearedAfter() = runTest {
        val volume = FakeVolume(4)
        val saved = FakeSaved()
        val guard = AlarmVolumeGuard(volume, saved)
        guard.raise()
        assertEquals(4, saved.level)
        guard.restore()
        assertEquals(null, saved.level)
        assertEquals(4, volume.level)
    }

    @Test
    fun aVolumeLeftRaisedByADeadProcessIsPutBackBeforeTheNextRaise() = runTest {
        // The previous process raised 4 -> 15 and died before restoring.
        val volume = FakeVolume(15)
        val saved = FakeSaved(4)
        val guard = AlarmVolumeGuard(volume, saved)
        assertEquals(4, guard.recovered)
        assertEquals(4, volume.level)
        assertEquals(null, saved.level)
        // A replayed max alarm now saves 4, not the leftover 15.
        guard.raise()
        assertEquals(4, saved.level)
        guard.restore()
        assertEquals(4, volume.level)
    }

    @Test
    fun nothingIsRecoveredWhenNothingWasLeftRaised() = runTest {
        val volume = FakeVolume(7)
        val guard = AlarmVolumeGuard(volume, FakeSaved())
        assertEquals(null, guard.recovered)
        assertTrue(volume.history.isEmpty())
    }

    @Test
    fun aFailedRaiseSavesNothingToRecover() = runTest {
        val volume = FakeVolume(3).apply { failSet = true }
        val saved = FakeSaved()
        AlarmVolumeGuard(volume, saved).raise()
        assertEquals(null, saved.level)
    }

    @Test
    fun aRestoreWithoutARaiseChangesNothing() = runTest {
        val volume = FakeVolume(6)
        AlarmVolumeGuard(volume).restore()
        assertEquals(6, volume.level)
        assertTrue(volume.history.isEmpty())
    }

    @Test
    fun aFailedRaiseLeavesNothingToRestore() = runTest {
        val volume = FakeVolume(3).apply { failSet = true }
        val guard = AlarmVolumeGuard(volume)
        assertEquals(3, guard.raise())
        volume.failSet = false
        guard.restore()
        assertEquals(3, volume.level)
        assertTrue(volume.history.isEmpty())
        assertTrue(log.any { "raise failed SecurityException" in it })
    }

    @Test
    fun theVolumeComesBackWhenPlaybackFailsOrIsCancelled() = runTest {
        val volume = FakeVolume(2)
        val guard = AlarmVolumeGuard(volume)
        val session = launch {
            guard.raise()
            try {
                kotlinx.coroutines.awaitCancellation()
            } finally {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { guard.restore() }
            }
        }
        runCurrent()
        assertEquals(15, volume.level)
        session.cancelAndJoin()
        assertEquals(2, volume.level)

        val failing = async {
            runCatching {
                guard.raise()
                try {
                    error("player failed")
                } finally {
                    guard.restore()
                }
            }
        }
        assertTrue(failing.await().isFailure)
        assertEquals(2, volume.level)
    }

    // ---- Playback loop ----

    private class FakePlayer(var playing: Boolean = true) : AlarmPlayer {
        var stopped = 0
        override var failure: String? = null
        override val isPlaying get() = playing
        override fun stop() {
            stopped++
            playing = false
        }
    }

    @Test
    fun itKeepsSoundingUntilTheTimeLimit() = runTest {
        val player = FakePlayer()
        val reason = async { runAlarmPlayback(player, { true }, { true }, { false }, maxMs = 30_000, pollMs = 250) }
        advanceTimeBy(29_000)
        assertEquals(0, player.stopped)
        assertEquals(AlarmStopReason.TIMEOUT, reason.await())
        assertEquals(1, player.stopped)
    }

    @Test
    fun itStopsWhenTheNotificationIsOpenedOrSwipedAway() = runTest {
        val player = FakePlayer()
        var showing = true
        val reason = async { runAlarmPlayback(player, { true }, { showing }, { false }, 30_000, 250) }
        advanceTimeBy(2_000)
        showing = false
        assertEquals(AlarmStopReason.DISMISSED, reason.await())
        assertEquals(1, player.stopped)
    }

    @Test
    fun theShadeIsNotWatchedBeforeTheNotificationIsPosted() = runTest {
        val player = FakePlayer()
        var posted = false
        // Not in the shade yet, while its picture is being waited for: must keep playing.
        val reason = async { runAlarmPlayback(player, { posted }, { posted }, { false }, 30_000, 250) }
        advanceTimeBy(1_400)
        assertEquals(0, player.stopped)
        posted = true
        advanceTimeBy(1_000)
        assertEquals(0, player.stopped)
        reason.cancel()
    }

    @Test
    fun withTheAppOpenOnlyAStopRequestOrTheLimitEndsIt() = runTest {
        val player = FakePlayer()
        var stop = false
        val reason = async { runAlarmPlayback(player, { false }, null, { stop }, 30_000, 250) }
        advanceTimeBy(10_000)
        assertEquals(0, player.stopped)
        stop = true
        assertEquals(AlarmStopReason.STOPPED, reason.await())
    }

    @Test
    fun aPlayerErrorEndsItAndIsReported() = runTest {
        val player = FakePlayer()
        val reason = async { runAlarmPlayback(player, { true }, { true }, { false }, 30_000, 250) }
        advanceTimeBy(500)
        player.failure = "what=1 extra=-1004"
        assertEquals(AlarmStopReason.PLAYER_ERROR, reason.await())
    }

    @Test
    fun aPlayerThatEndsOnItsOwnIsReportedAsEnded() = runTest {
        val player = FakePlayer()
        val reason = async { runAlarmPlayback(player, { true }, { true }, { false }, 30_000, 250) }
        advanceTimeBy(600)
        player.playing = false
        assertEquals(AlarmStopReason.ENDED, reason.await())
    }

    @Test
    fun aNewerAlarmCancellingThisOneStopsThePlayer() = runTest {
        val player = FakePlayer()
        val session = launch { runAlarmPlayback(player, { true }, { true }, { false }, 30_000, 250) }
        advanceTimeBy(1_000)
        session.cancelAndJoin()
        assertEquals(1, player.stopped)
    }
}
