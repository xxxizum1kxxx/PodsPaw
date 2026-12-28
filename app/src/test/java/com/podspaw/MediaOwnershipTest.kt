package com.podspaw

import android.media.AudioManager
import com.podspaw.audio.engine.PlaybackActivity
import com.podspaw.data.BluetoothLinks
import com.podspaw.data.BudPosition
import com.podspaw.data.ConnectionState
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.EarDetectionState
import com.podspaw.service.ConversationVolumeRamp
import com.podspaw.service.EarDetectionTransitionEngine
import com.podspaw.service.EarMediaAction
import com.podspaw.service.MediaTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaOwnershipTest {
    private val both = EarDetectionState(leftInEar = true, rightInEar = true)
    private val one = EarDetectionState(leftInEar = true)
    private val none = EarDetectionState()
    private val state = PodsUiState(
        connectionState = ConnectionState.CONNECTED,
        aacpConnected = true,
        deviceAddress = "A",
        links = BluetoothLinks(music = true, routed = true, position = BudPosition.OUTSIDE, sessionId = 1),
    )
    private val owner = MediaTarget("A", 1)

    @Test fun aRouteThatPredatesTheReaderStillPausesOnTheFirstRealRemoval() {
        val engine = EarDetectionTransitionEngine()
        engine.establishBaseline(one.copy(rightKnown = false))
        assertFalse(engine.changesWear(both))
        engine.establishBaseline(both)
        assertFalse(engine.changesWear(both))
        assertTrue(engine.changesWear(one))
        engine.establishBaseline(one) // a playback callback racing the queued removal
        assertEquals(EarMediaAction.PAUSE, engine.onEarStateChanged(one, true, 1_000))
        engine.establishBaseline(both)
        assertEquals(EarMediaAction.RESUME, engine.onEarStateChanged(both, false, 2_000))
    }

    @Test fun aCallClearsAutoResumeAndSeedsTheCurrentWornCountWithoutReplayingIt() {
        val engine = EarDetectionTransitionEngine()
        engine.establishBaseline(both)
        assertEquals(EarMediaAction.PAUSE, engine.onEarStateChanged(one, true, 100))
        engine.reset()
        engine.establishBaseline(one)
        assertEquals(EarMediaAction.NONE, engine.onEarStateChanged(both, false, 500))
        assertEquals(EarMediaAction.PAUSE, engine.onEarStateChanged(one, true, 900))
    }

    @Test fun callModesAndVoiceStreamsBlockPlaybackActionsRegardlessOfMusic() {
        for (mode in listOf(AudioManager.MODE_IN_COMMUNICATION, AudioManager.MODE_IN_CALL,
            AudioManager.MODE_RINGTONE, AudioManager.MODE_CALL_SCREENING, AudioManager.MODE_CALL_REDIRECT,
            AudioManager.MODE_COMMUNICATION_REDIRECT, AudioManager.MODE_INVALID, 99)) {
            val activity = PlaybackActivity(playing = true, voice = false, mode)
            assertFalse(activity.automationAllowed)
            assertTrue(activity.yieldEq)
        }
        val music = PlaybackActivity(playing = true, voice = false, AudioManager.MODE_NORMAL)
        assertTrue(music.automationAllowed)
        assertFalse(music.yieldEq)
        assertFalse(music.copy(voice = true).automationAllowed)
        assertFalse(music.copy(voice = true).yieldEq)
        assertTrue(music.copy(voice = true, playing = false).yieldEq)
    }

    @Test fun observedStopAndManualPlayCancelResumeEvenInTheGraceWindow() {
        val engine = EarDetectionTransitionEngine()
        engine.onEarStateChanged(both, true, 0)
        assertEquals(EarMediaAction.PAUSE, engine.onEarStateChanged(one, true, 100))
        engine.onManualPlaybackChanged(false, 200)
        engine.onManualPlaybackChanged(true, 250)
        engine.onManualPlaybackChanged(false, 300)
        assertEquals(EarMediaAction.NONE, engine.onEarStateChanged(both, false, 450))
        assertEquals(EarMediaAction.PAUSE, engine.onEarStateChanged(one, true, 500))
        engine.onManualPlaybackChanged(true, 510)
        engine.onManualPlaybackChanged(false, 550)
        assertEquals(EarMediaAction.RESUME, engine.onEarStateChanged(both, false, 600))
    }

    @Test fun queuedActionsNeverCrossPlaybackSessionsOrFollowAnObsoleteWearCount() {
        val current = state.copy(earDetection = one)
        assertTrue(owner.accepts(current))
        assertTrue(owner.accepts(current, one))
        assertTrue(owner.accepts(current, EarDetectionState(rightInEar = true)))
        assertFalse(owner.accepts(current, both))
        assertFalse(owner.accepts(current, one.copy(rightKnown = false)))
        assertFalse(owner.accepts(current.copy(earDetection = one.copy(leftInCase = true)), one))
        assertFalse(owner.accepts(current.copy(deviceAddress = "B"), one))
        assertFalse(owner.accepts(current.copy(links = state.links.copy(sessionId = 2)), one))
        assertFalse(owner.accepts(current.copy(links = state.links.copy(routed = false))))
        assertFalse(owner.accepts(current.copy(previewDemoMode = true)))
    }

    @Test fun onlyAnEmptyWearReportCanPauseDuringTheFinalInCaseTransition() {
        val inside = none.copy(leftInCase = true, rightInCase = true)
        val final = state.copy(
            connectionState = ConnectionState.DISCONNECTED, earDetection = inside,
            links = state.links.copy(position = BudPosition.INSIDE),
        )
        assertFalse(owner.accepts(final))
        assertTrue(owner.accepts(final, inside))
        assertFalse(owner.accepts(final.copy(earDetection = one), one))
        assertFalse(owner.accepts(final.copy(aacpConnected = false), inside))
    }

    @Test fun anAlreadyPlayingInsertionConsumesThePreviousPause() {
        val engine = EarDetectionTransitionEngine()
        engine.onEarStateChanged(one, true, 0)
        assertEquals(EarMediaAction.PAUSE, engine.onEarStateChanged(none, true, 1000))
        assertEquals(EarMediaAction.NONE, engine.onEarStateChanged(one, true, 1050))
        assertEquals(EarMediaAction.NONE, engine.onEarStateChanged(both, false, 2000))
    }

    @Test fun skippedWearStepsDoNotLeaveAResumePending() {
        val engine = EarDetectionTransitionEngine()
        engine.onEarStateChanged(both, true, 0)
        assertEquals(EarMediaAction.PAUSE, engine.onEarStateChanged(none, true, 1000))
        assertEquals(EarMediaAction.NONE, engine.onEarStateChanged(both, false, 2000))
        engine.onEarStateChanged(one, false, 3000)
        assertEquals(EarMediaAction.NONE, engine.onEarStateChanged(both, false, 4000))
    }

    @Test fun uncertainReportsLeaveTheBaselineIntactAndManualPlaybackCancelsResume() {
        val engine = EarDetectionTransitionEngine()
        engine.onEarStateChanged(both, true, 0)
        assertEquals(EarMediaAction.NONE, engine.onEarStateChanged(one.copy(rightKnown = false), true, 500))
        assertEquals(EarMediaAction.NONE, engine.onEarStateChanged(one.copy(leftInCase = true), true, 600))
        assertEquals(EarMediaAction.PAUSE, engine.onEarStateChanged(one, true, 1000))
        engine.onManualPlaybackChanged(true, 1900)
        assertEquals(EarMediaAction.NONE, engine.onEarStateChanged(both, false, 2000))
    }

    @Test fun routingAndLiveSessionAreRequiredEvenForAFinalPause() {
        assertEquals(owner, MediaTarget.from(state))
        val final = state.copy(
            connectionState = ConnectionState.DISCONNECTED,
            links = state.links.copy(position = BudPosition.INSIDE),
        )
        assertNull(MediaTarget.from(final))
        assertEquals(owner, MediaTarget.from(final, finalPause = true))
        assertNull(MediaTarget.from(final.copy(previewDemoMode = true), finalPause = true))
        assertNull(MediaTarget.from(final.copy(links = final.links.copy(routed = false)), finalPause = true))
        assertNull(MediaTarget.from(state.copy(links = state.links.copy(sessionId = 0))))
    }

    @Test fun neverRestoreOrContinueAfterManualAdjustmentOrOutputChange() {
        val ramp = ConversationVolumeRamp(owner, original = 10, reduced = 5)
        assertEquals(9, ramp.next(owner, 10, restoring = false))
        assertNull(ramp.next(owner, 7, restoring = false))
        assertNull(ramp.next(owner, 7, restoring = true))
        assertNull(ramp.restoreOnReset(7, originalOutputSelected = true))
        assertNull(ramp.restoreOnReset(9, originalOutputSelected = false))
        assertNull(ramp.next(null, 9, restoring = true))
        assertNull(ramp.next(owner.copy(session = 2), 9, restoring = true))
        assertNull(ramp.next(owner.copy(address = "B"), 9, restoring = true))
    }

    @Test fun repeatedSpeechDuringRecoveryKeepsTheOriginalVolume() {
        val ramp = ConversationVolumeRamp(owner, original = 10, reduced = 8)
        assertEquals(9, ramp.next(owner, 10, restoring = false))
        assertEquals(8, ramp.next(owner, 9, restoring = false))
        assertNull(ramp.next(owner, 8, restoring = false))
        assertEquals(9, ramp.next(owner, 8, restoring = true))
        assertNull(ramp.next(owner, 7, restoring = true))
        assertEquals(8, ramp.next(owner, 9, restoring = false))
        assertEquals(10, ramp.restoreOnReset(8, originalOutputSelected = true))
        assertEquals(9, ramp.next(owner, 8, restoring = true))
        assertEquals(10, ramp.next(owner, 9, restoring = true))
        assertNull(ramp.next(owner, 10, restoring = true))
        assertNull(ramp.restoreOnReset(10, originalOutputSelected = true))
    }
}
