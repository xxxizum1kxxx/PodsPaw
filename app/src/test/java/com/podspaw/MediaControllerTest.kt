package com.podspaw

import android.view.KeyEvent.KEYCODE_MEDIA_PAUSE
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.BluetoothLinks
import com.podspaw.data.BudPosition
import com.podspaw.data.ConnectionState
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.BleProximityStatus
import com.podspaw.protocol.EarDetectionState
import com.podspaw.service.EarDetectionMediaController
import com.podspaw.service.MediaPlayback
import com.podspaw.service.MediaTarget
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Drive the actual controller with a virtual main queue and no Android playback or volume changes. */
class MediaControllerTest {
    private val originalPause = AppSettings.caPauseMusic.value
    private val originalDuck = AppSettings.caDuckMusic.value
    private val originalSingle = AppSettings.resumeSingleEar.value
    private val originalConnect = AppSettings.autoConnectEnabled.value
    private val originalAuto = AppSettings.earDetectionAutoPlayPause.value
    private val originalPercent = AppSettings.caTargetVolumePercent.value
    private val originalRelative = AppSettings.caRelativeVolume.value
    private val owner = MediaTarget("A", 1)
    private val both = EarDetectionState(leftInEar = true, rightInEar = true)
    private val one = EarDetectionState(leftInEar = true)
    private var state = PodsUiState(
        connectionState = ConnectionState.CONNECTED, aacpConnected = true, deviceAddress = "A",
        links = BluetoothLinks(music = true, routed = true, position = BudPosition.OUTSIDE, sessionId = 1),
        earDetection = both,
    )
    private var selected = true
    private var allowed = true
    private val audio = FakePlayback()
    private val controller = EarDetectionMediaController(audio, { state }, { allowed }) { selected && it == owner.address }

    @Before fun start() {
        AppSettings.set(AppSettings.caPauseMusic, false)
        AppSettings.set(AppSettings.caDuckMusic, true)
        AppSettings.set(AppSettings.resumeSingleEar, false)
        AppSettings.set(AppSettings.autoConnectEnabled, true)
        AppSettings.set(AppSettings.earDetectionAutoPlayPause, true)
        AppSettings.set(AppSettings.caTargetVolumePercent, 50)
        AppSettings.set(AppSettings.caRelativeVolume, true)
        controller.establishBaseline(owner, both)
    }

    @After fun stop() {
        AppSettings.set(AppSettings.caPauseMusic, originalPause)
        AppSettings.set(AppSettings.caDuckMusic, originalDuck)
        AppSettings.set(AppSettings.resumeSingleEar, originalSingle)
        AppSettings.set(AppSettings.autoConnectEnabled, originalConnect)
        AppSettings.set(AppSettings.earDetectionAutoPlayPause, originalAuto)
        AppSettings.set(AppSettings.caTargetVolumePercent, originalPercent)
        AppSettings.set(AppSettings.caRelativeVolume, originalRelative)
    }

    private class FakePlayback : MediaPlayback {
        var time = 100L
        var active = true
        var allowKey = true
        var onPlayingQuery: () -> Unit = {}
        var level = 10
        val keys = mutableListOf<Int>()
        val steps = mutableListOf<Int>()
        val queue = ArrayDeque<Pair<Runnable, Long>>()

        override fun now() = time
        override fun playing() = active.also { onPlayingQuery() }
        override fun dispatch(keyCode: Int): Boolean {
            if (!allowKey) return false
            keys += keyCode
            active = keyCode == KEYCODE_MEDIA_PLAY
            return true
        }
        override fun volume() = level
        override fun maxVolume() = 25
        override fun setVolume(level: Int): Boolean {
            steps += level
            this.level = level
            return true
        }
        override fun schedule(step: Runnable, delayMs: Long) { queue.addLast(step to delayMs) }
        override fun cancel(step: Runnable) { queue.removeAll { it.first === step } }
        fun next() {
            val (runnable, delay) = queue.removeFirst()
            time += delay
            runnable.run()
        }
        fun drain() {
            var remaining = 50
            while (queue.isNotEmpty()) {
                check(remaining-- > 0)
                next()
            }
        }
    }

    private fun wear(ear: EarDetectionState) {
        state = state.copy(earDetection = ear)
        controller.onEarStateChanged(owner, ear)
    }

    private fun speech(start: Boolean) {
        controller.onConversationAwarenessStatus(owner, if (start) 1 else 3)
    }

    private val docked = one.copy(rightInCase = true)

    private fun closed() = BleProximityStatus(
        address = owner.address, modelName = "AirPods", sampleMs = audio.time,
        leftBattery = 87, rightBattery = 85, caseBattery = 60,
        leftCharging = false, rightCharging = true, caseCharging = false,
        leftInEar = true, rightInEar = false, lidOpen = false, exactPrecision = true,
    )

    private fun pauseAndDock() {
        AppSettings.set(AppSettings.resumeSingleEar, true)
        wear(one)
        controller.onPlaybackChanged(false)
        audio.time += 500
        wear(docked)
        audio.time += 500
        controller.onCaseSample(closed())
    }

    @Test fun dockAndCloseCanResumeOnceAfterThreeSecondsWithTheSameListener() {
        pauseAndDock()
        assertEquals(2_500L, audio.queue.single().second)
        controller.onCaseSample(closed())
        wear(docked)
        audio.drain()
        controller.onCaseSample(closed())
        wear(both)
        audio.drain()
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE, KEYCODE_MEDIA_PLAY), audio.keys)
    }

    @Test fun closureAfterStableDockingCanResumeRightEarOnceThePlayerStopped() {
        AppSettings.set(AppSettings.resumeSingleEar, true)
        wear(EarDetectionState(leftInCase = true, rightInEar = true))
        controller.onPlaybackChanged(false)
        audio.time += 4_237
        controller.onCaseSample(closed().copy(
            leftCharging = true, rightCharging = false, leftInEar = false, rightInEar = true,
        ))
        assertEquals(0L, audio.queue.single().second)
        audio.drain()
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE, KEYCODE_MEDIA_PLAY), audio.keys)
    }

    @Test fun directDockingCanOvertakeTheRemovalCallbackForTheSameListener() {
        AppSettings.set(AppSettings.resumeSingleEar, true)
        state = state.copy(earDetection = docked)
        controller.onEarStateChanged(owner, one)
        controller.onPlaybackChanged(true) // Old player state before the pause acknowledgment.
        controller.onPlaybackChanged(false)
        wear(docked)
        controller.onCaseSample(closed())
        audio.drain()
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE, KEYCODE_MEDIA_PLAY), audio.keys)
    }

    @Test fun closedCaseCannotResumeWithoutOptInOrAnObservedStop() {
        wear(docked)
        controller.onPlaybackChanged(false)
        controller.onCaseSample(closed())
        audio.drain()
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE), audio.keys)
        wear(both)
        audio.keys.clear()
        AppSettings.set(AppSettings.resumeSingleEar, true)
        wear(docked)
        controller.onCaseSample(closed())
        audio.drain()
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE), audio.keys)
    }

    @Test fun aCloseBeforeDockingOrFromAnUnreliableScanCannotStartPlayback() {
        AppSettings.set(AppSettings.resumeSingleEar, true)
        wear(one)
        controller.onPlaybackChanged(false)
        val early = closed()
        controller.onCaseSample(early)
        audio.time += 100
        wear(docked)
        controller.onCaseSample(early)
        controller.onCaseSample(closed().copy(address = "B"))
        controller.onCaseSample(closed().copy(delayed = true))
        controller.onCaseSample(closed().copy(lidReliable = false))
        audio.time += 4_000
        controller.onCaseSample(closed().copy(sampleMs = audio.time - 3_501))
        controller.onCaseSample(closed().copy(sampleMs = audio.time + 1))
        assertTrue(audio.queue.isEmpty())
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE), audio.keys)
    }

    @Test fun singleEarPlayRechecksOwnershipAndCancelsOnInterruptionEvenAfterDequeue() {
        val original = state
        for (change in listOf("removed", "swap", "unknown", "open", "player", "playing", "call", "speech",
            "route", "session", "reader", "demo", "device", "sleep", "late", "disabled", "reset", "charging", "noScan")
        ) {
            controller.reset()
            state = original
            allowed = true
            selected = true
            audio.active = true
            audio.keys.clear()
            audio.onPlayingQuery = {}
            controller.establishBaseline(owner, both)
            pauseAndDock()
            val step = audio.queue.removeFirst()
            audio.time += step.second
            when (change) {
                "removed" -> wear(EarDetectionState(rightInCase = true))
                "swap" -> wear(EarDetectionState(leftInCase = true, rightInEar = true))
                "unknown" -> state = state.copy(earDetection = docked.copy(rightKnown = false))
                "open" -> controller.onCaseSample(closed().copy(lidOpen = true))
                "player" -> { controller.onPlaybackChanged(true); controller.onPlaybackChanged(false) }
                "playing" -> audio.active = true
                "call" -> { call(true); call(false) }
                "speech" -> { AppSettings.set(AppSettings.caDuckMusic, false); speech(true); speech(false) }
                "route" -> selected = false
                "session" -> state = state.copy(links = state.links.copy(controlId = 2))
                "reader" -> state = state.copy(links = state.links.copy(sessionId = 2))
                "demo" -> state = state.copy(previewDemoMode = true)
                "device" -> audio.onPlayingQuery = { state = state.copy(deviceAddress = "B") }
                "sleep" -> audio.time += 20_000
                "late" -> audio.time += 1_001
                "disabled" -> AppSettings.set(AppSettings.resumeSingleEar, false)
                "noScan" -> AppSettings.set(AppSettings.autoConnectEnabled, false)
                "reset" -> controller.resetEarDetection()
                "charging" -> controller.onCaseSample(closed().copy(leftCharging = true))
            }
            step.first.run()
            assertEquals(change, listOf(KEYCODE_MEDIA_PAUSE), audio.keys)
        }
    }

    @Test fun onePauseAndResumePerWearOrConversationTransition() {
        wear(one)
        wear(one)
        wear(both)
        AppSettings.set(AppSettings.caPauseMusic, true)
        speech(true)
        speech(true)
        speech(false)
        speech(false)
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE, KEYCODE_MEDIA_PLAY, KEYCODE_MEDIA_PAUSE, KEYCODE_MEDIA_PLAY), audio.keys)
    }

    @Test fun earbudsOnlyConversationLeavesAndroidVolumeAloneAndHonorsExplicitPause() {
        AppSettings.set(AppSettings.caDuckMusic, false)
        repeat(23) {
            speech(true)
            speech(false)
        }
        audio.drain()
        assertTrue(audio.keys.isEmpty())
        assertTrue(audio.steps.isEmpty())
        AppSettings.set(AppSettings.caPauseMusic, true)
        speech(true)
        speech(false)
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE, KEYCODE_MEDIA_PLAY), audio.keys)
        assertTrue(audio.steps.isEmpty())
    }

    @Test fun leavingSystemDuckingRestoresOnlyOurOwnLevelWithoutWaitingForSpeechEnd() {
        speech(true)
        audio.drain()
        assertEquals(5, audio.level)
        AppSettings.set(AppSettings.caDuckMusic, false)
        controller.stopConversationDuck()
        audio.drain()
        assertEquals(10, audio.level)
        speech(false)
        AppSettings.set(AppSettings.caDuckMusic, true)
        speech(true)
        audio.drain()
        audio.level = 7
        AppSettings.set(AppSettings.caDuckMusic, false)
        controller.stopConversationDuck()
        audio.drain()
        assertEquals(7, audio.level)
    }

    @Test fun volumeStepsAreReversibleAndHonorAUserAdjustmentOrRouteChange() {
        speech(true)
        audio.drain()
        assertEquals(listOf(9, 8, 7, 6, 5), audio.steps)
        speech(false)
        audio.drain()
        assertEquals(10, audio.level)
        speech(true)
        audio.next()
        audio.level = 6
        audio.drain()
        speech(false)
        audio.drain()
        assertEquals(6, audio.level)
        speech(true)
        audio.next()
        selected = false
        controller.reset()
        audio.drain()
        assertEquals(5, audio.level)
        assertTrue(audio.keys.isEmpty())
    }

    private fun call(active: Boolean) {
        allowed = !active
        if (active) controller.interruptForCall() else controller.onPlaybackChanged(audio.active)
    }

    @Test fun interruptedMusicLevelRecoversOnTheOriginalOutputEvenWhenModeBeatsItsCallback() {
        for (stage in listOf("lowering", "quiet", "restoring", "earlyMode")) {
            speech(true)
            if (stage == "quiet" || stage == "restoring") audio.drain() else audio.next()
            if (stage == "restoring") {
                speech(false)
                audio.next()
            }
            val level = audio.level
            assertTrue(level < 10)
            if (stage == "earlyMode") {
                allowed = false
                audio.next()
            }
            call(true)
            call(true)
            audio.drain()
            assertEquals(level, audio.level)
            call(false)
            audio.drain()
            assertEquals(stage, 10, audio.level)
            assertTrue(audio.keys.isEmpty())
            speech(false)
        }
    }

    @Test fun aCallDropsPlaybackOwnershipAndNeverRestoresAcrossManualChangesOrOtherOutputs() {
        for (change in listOf("volume", "route", "session", "target", "disconnect", "demo")) {
            val previous = state
            audio.level = 10
            speech(true)
            audio.drain()
            wear(one)
            assertEquals(5, audio.level)
            call(true)
            when (change) {
                "volume" -> audio.level = 3
                "route" -> selected = false
                "session" -> state = state.copy(links = state.links.copy(sessionId = 2))
                "target" -> state = state.copy(deviceAddress = "B")
                "disconnect" -> state = state.copy(aacpConnected = false)
                "demo" -> state = state.copy(previewDemoMode = true)
            }
            call(false)
            audio.drain()
            assertEquals(change, if (change == "volume") 3 else 5, audio.level)
            state = previous
            selected = true
            wear(both)
            speech(false)
            assertTrue(KEYCODE_MEDIA_PLAY !in audio.keys)
            audio.active = true
        }
    }

    @Test fun aNewConversationOrSecondCallCanInterruptTheRecoveryWithoutLosingTheOriginalLevel() {
        speech(true)
        audio.drain()
        call(true)
        call(false)
        audio.next()
        assertEquals(6, audio.level)
        call(true)
        call(false)
        speech(true)
        audio.drain()
        assertEquals(5, audio.level)
        speech(false)
        audio.drain()
        assertEquals(10, audio.level)
        assertTrue(audio.keys.isEmpty())
    }

    @Test fun aRouteLossDuringTheCallRetiresRestorationEvenIfTheOutputReturns() {
        speech(true)
        audio.drain()
        call(true)
        selected = false
        controller.reset(owner)
        selected = true
        call(false)
        audio.drain()
        assertEquals(5, audio.level)
        assertTrue(audio.keys.isEmpty())
    }

    @Test fun overlappingSpeechAndRemovalIssueOnePauseAndOnlyTheLastReleaseCanPlay() {
        AppSettings.set(AppSettings.caPauseMusic, true)
        for (speechFirst in listOf(true, false)) for (speechEndsFirst in listOf(true, false)) {
            audio.keys.clear()
            if (speechFirst) { speech(true); wear(one) } else { wear(one); speech(true) }
            assertEquals(listOf(KEYCODE_MEDIA_PAUSE), audio.keys)
            if (speechEndsFirst) speech(false) else wear(both)
            assertEquals("First release speech=$speechEndsFirst", listOf(KEYCODE_MEDIA_PAUSE), audio.keys)
            if (speechEndsFirst) wear(both) else speech(false)
            assertEquals(listOf(KEYCODE_MEDIA_PAUSE, KEYCODE_MEDIA_PLAY), audio.keys)
        }
    }

    @Test fun duplicatePlaybackCallbacksDoNotCancelThePauseButAManualRestartDoes() {
        AppSettings.set(AppSettings.caPauseMusic, true)
        speech(true)
        controller.onPlaybackChanged(true)
        controller.onPlaybackChanged(false)
        speech(false)
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE, KEYCODE_MEDIA_PLAY), audio.keys)
        speech(true)
        wear(one)
        controller.onPlaybackChanged(false)
        controller.onPlaybackChanged(true)
        controller.onPlaybackChanged(false)
        speech(false)
        wear(both)
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE, KEYCODE_MEDIA_PLAY, KEYCODE_MEDIA_PAUSE), audio.keys)
    }

    @Test fun anEarRemovalQueuedBehindTheConversationEndStillHoldsThePause() {
        AppSettings.set(AppSettings.caPauseMusic, true)
        speech(true)
        state = state.copy(earDetection = one)
        speech(false)
        wear(one)
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE), audio.keys)
        wear(both)
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE, KEYCODE_MEDIA_PLAY), audio.keys)
    }

    @Test fun removingBothBudsKeepsThePauseUntilAnActualSingleBudInsertion() {
        AppSettings.set(AppSettings.caPauseMusic, true)
        speech(true)
        wear(EarDetectionState())
        speech(false)
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE), audio.keys)
        wear(one)
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE, KEYCODE_MEDIA_PLAY), audio.keys)
    }

    @Test fun skippedReinsertionAndFailedPauseCannotRevivePlaybackAtSpeechEnd() {
        AppSettings.set(AppSettings.caPauseMusic, true)
        speech(true)
        wear(EarDetectionState())
        wear(both)
        speech(false)
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE), audio.keys)
        audio.keys.clear()
        audio.active = true
        audio.allowKey = false
        speech(true)
        audio.active = false
        audio.allowKey = true
        speech(false)
        assertTrue(audio.keys.isEmpty())
    }

    @Test fun manualPauseAndDisabledWearAutomationNeverGiveTheAppAnExtraResume() {
        AppSettings.set(AppSettings.caPauseMusic, true)
        audio.active = false
        wear(one)
        speech(true)
        wear(both)
        speech(false)
        assertTrue(audio.keys.isEmpty())
        audio.active = true
        AppSettings.set(AppSettings.earDetectionAutoPlayPause, false)
        controller.resetEarDetection()
        speech(true)
        wear(one)
        speech(false)
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE, KEYCODE_MEDIA_PLAY), audio.keys)
    }

    @Test fun conversationCommandsRevalidateTheListenerAfterReadingPlayback() {
        AppSettings.set(AppSettings.caPauseMusic, true)
        val original = state
        for (start in listOf(true, false)) {
            for (change in listOf("switch", "reconnect", "demo", "call", "output", "removed", "case", "unknown")) {
                controller.reset()
                audio.active = true
                state = original
                allowed = true
                selected = true
                audio.onPlayingQuery = {}
                if (!start) speech(true)
                audio.keys.clear()
                audio.onPlayingQuery = {
                    when (change) {
                        "switch" -> state = state.copy(deviceAddress = "B")
                        "reconnect" -> state = state.copy(links = state.links.copy(sessionId = 2))
                        "demo" -> state = state.copy(previewDemoMode = true)
                        "call" -> allowed = false
                        "output" -> selected = false
                        "removed" -> state = state.copy(earDetection = EarDetectionState())
                        "case" -> state = state.copy(earDetection = both.copy(leftInCase = true, rightInCase = true))
                        "unknown" -> state = state.copy(earDetection = both.copy(leftKnown = false, rightKnown = false))
                    }
                }
                speech(start)
                assertTrue("start=$start while $change", audio.keys.isEmpty())
            }
        }
    }

    @Test fun staleSpeechAndWearEventsCannotCrossAQuickRewearOnTheSameReader() {
        AppSettings.set(AppSettings.caPauseMusic, true)
        state = state.copy(earDetection = one, links = state.links.copy(controlId = 2))
        val current = requireNotNull(MediaTarget.from(state))
        controller.onConversationAwarenessStatus(owner, 1)
        controller.onEarStateChanged(owner, one)
        assertTrue(audio.keys.isEmpty())
        controller.establishBaseline(current, one)
        controller.onConversationAwarenessStatus(current, 1)
        controller.onConversationAwarenessStatus(owner, 3)
        controller.reset(owner)
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE), audio.keys)
        controller.onConversationAwarenessStatus(current, 3)
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE, KEYCODE_MEDIA_PLAY), audio.keys)
    }

    @Test fun aQuickRewearAllowsOnlyVolumeCleanupFromTheOldUse() {
        speech(true)
        audio.next()
        state = state.copy(earDetection = one, links = state.links.copy(controlId = 2))
        audio.next()
        assertEquals(9, audio.level)
        controller.reset(owner)
        audio.drain()
        assertEquals(10, audio.level)
        assertTrue(audio.keys.isEmpty())
    }

    @Test fun losingOneReportAtSpeechEndCannotPlayImmediatelyBeforeAConfirmedRemoval() {
        AppSettings.set(AppSettings.caPauseMusic, true)
        speech(true)
        state = state.copy(earDetection = one.copy(rightKnown = false))
        speech(false)
        wear(one.copy(rightInCase = true))
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE), audio.keys)
    }

    @Test fun anAlreadySingleListenerCanStillResumeWhenTheUnusedSideIsMissing() {
        AppSettings.set(AppSettings.caPauseMusic, true)
        controller.resetEarDetection()
        wear(one)
        speech(true)
        state = state.copy(earDetection = one.copy(rightKnown = false))
        speech(false)
        assertEquals(listOf(KEYCODE_MEDIA_PAUSE, KEYCODE_MEDIA_PLAY), audio.keys)
    }

    @Test fun staleSpeechCannotDuckAfterRemovalEvenWhileAudioIsStillRouted() {
        val removed = EarDetectionState()
        state = state.copy(earDetection = removed)
        speech(true)
        audio.drain()
        assertEquals(10, audio.level)
        speech(false)
        state = state.copy(earDetection = both)
        speech(true)
        state = state.copy(earDetection = removed)
        audio.drain()
        assertTrue(audio.steps.isEmpty())
        speech(false)
        state = state.copy(earDetection = both)
        speech(true)
        audio.next()
        assertEquals(9, audio.level)
        state = state.copy(earDetection = removed)
        audio.drain()
        assertEquals(listOf(9, 10), audio.steps)
    }

    @Test fun completeRemovalRestoresAnAlreadyQuietStreamWithoutWaitingForAnotherSpeechPacket() {
        AppSettings.set(AppSettings.earDetectionAutoPlayPause, false)
        speech(true)
        audio.drain()
        assertEquals(5, audio.level)
        wear(EarDetectionState())
        audio.drain()
        assertEquals(10, audio.level)
        assertTrue(audio.keys.isEmpty())
    }

    @Test fun aQueuedVolumeStepJustBeforeTheInCasePauseLeavesRestorationForCleanup() {
        val original = state
        for (change in listOf("same", "volume", "session", "route")) {
            state = original
            audio.level = 10
            audio.keys.clear()
            audio.active = true
            selected = true
            controller.establishBaseline(owner, both)
            speech(true)
            audio.next()
            assertEquals(9, audio.level)
            val inside = EarDetectionState(leftInCase = true, rightInCase = true)
            state = state.copy(
                earDetection = inside, connectionState = ConnectionState.DISCONNECTED,
                links = state.links.copy(position = BudPosition.INSIDE, controlId = 2),
            )
            // The next volume step was already due when the reader posted ear and cleanup work.
            audio.next()
            assertTrue(audio.queue.isEmpty())
            controller.onEarStateChanged(requireNotNull(MediaTarget.from(state, finalPause = true)), inside)
            assertEquals(listOf(KEYCODE_MEDIA_PAUSE), audio.keys)
            when (change) {
                "volume" -> audio.level = 7
                "session" -> state = state.copy(links = state.links.copy(sessionId = 8))
                "route" -> selected = false
            }
            controller.reset(owner)
            audio.drain()
            val expected = when (change) {
                "same" -> 10
                "volume" -> 7
                else -> 9
            }
            assertEquals(change, expected, audio.level)
        }
    }

    @Test fun aCanceledStepAlreadyTakenByTheMainQueueCannotContinueDucking() {
        speech(true)
        audio.next()
        val old = audio.queue.removeFirst().first
        speech(false)
        old.run()
        audio.drain()
        assertEquals(listOf(9, 10), audio.steps)
    }
}
