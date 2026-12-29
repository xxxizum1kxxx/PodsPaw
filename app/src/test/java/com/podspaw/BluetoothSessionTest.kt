package com.podspaw

import com.podspaw.protocol.BluetoothSession
import com.podspaw.protocol.AacpPacketCodec
import com.podspaw.data.BudPosition
import com.podspaw.data.PodsUiState
import com.podspaw.service.mayRequestAudio
import org.junit.Assert.*
import org.junit.Test

class BluetoothSessionTest {
    @Test fun openingTheAppDoesNotGrantAudioAndReturningBothBudsRevokesManualIntent() {
        val data = PodsUiState(deviceAddress = "A")
        val session = BluetoothSession()
        session.begin("A")
        assertFalse(session.mayRequestAudio(data, 10))
        session.begin("A", pressedAt = 0L)
        assertTrue(session.mayRequestAudio(data, 11))
        assertTrue(session.requestAudio(11, false))
        val beforeReturn = session.audioGeneration
        val inside = data.copy(links = data.links.copy(position = BudPosition.INSIDE))
        assertFalse(session.mayRequestAudio(inside, 12))
        session.onPosition(false, true)
        assertFalse(session.manual)
        assertNotEquals(beforeReturn, session.audioGeneration)
        assertFalse(session.mayRequestAudio(data, 13))
        assertFalse(session.requestAudio(4_011, false, retry = true))
    }

    @Test fun targetMustBeUnambiguousAndOldRepliesExpire() {
        val candidates = listOf("a", "b")
        assertNull(BluetoothSession.select(candidates, "c"))
        assertEquals("b", BluetoothSession.select(candidates, "B"))
        val s = BluetoothSession()
        s.begin("a")
        val old = s.generation
        s.begin("b")
        s.begin("a")
        assertFalse(s.current("a", old))
        s.invalidate(true)
        assertFalse(s.observeLid(true))
        s.begin("a", pressedAt = 0L)
        assertTrue(s.requestAudio(0, false))
    }

    @Test fun scansRequireASingleRealTargetOrAStillPairedPreference() {
        assertNull(BluetoothSession.select(emptyList(), "A"))
        assertNull(BluetoothSession.select(listOf("", " "), ""))
        assertNull(BluetoothSession.select(listOf("A", "B"), "lost"))
        assertEquals("A", BluetoothSession.select(listOf("A", "a", ""), null))
        assertEquals("B", BluetoothSession.select(listOf("A", "B"), "b"))
    }

    @Test fun aBatchSampledBeforeDisconnectCannotUndoTheTapEvenWithTheCurrentGeneration() {
        val s = BluetoothSession()
        s.begin("A")
        val before = s.generation
        s.suppressAutomatic(1_000)
        val after = s.generation
        fun lid(at: Long, open: Boolean) = s.isCurrentSample(after, at) && s.observeLid(open)
        assertFalse(s.isCurrentSample(before, 1_001))
        assertFalse(lid(950, false))
        assertFalse(lid(990, true))
        assertFalse(lid(1_000, false))
        assertFalse(lid(1_001, true))
        assertTrue(s.suppressed)
        assertFalse(s.acceptHint("A", after, 999, visible = true, connected = false))
        assertFalse(lid(1_002, false))
        assertTrue(lid(1_003, true))
        assertFalse(s.suppressed)
        assertFalse(s.isCurrentSample(after, 1_004))
    }

    @Test fun failedManualReadDoesNotSpendTheNextTakeOutAttempt() {
        // Pixel 10 Pro. A manual attempt failed before the case first advertised.
        val s = BluetoothSession()
        s.begin("A", pressedAt = 0L)
        assertTrue(s.requestAudio(0, false))
        assertTrue(s.requestAudio(4_007, false, retry = true))
        s.endReading(8_000)
        s.finishManual()
        assertFalse(s.requestAudio(11_670, false))
        // One unknown bud means there was no intervening confirmed in-case event.
        s.onPosition(out = false, bothInside = false)
        s.onPosition(out = true, bothInside = false)
        assertTrue(s.requestAudio(17_638, false))
        assertFalse(s.requestAudio(17_640, false))
        assertTrue(s.requestAudio(21_640, false, retry = true))
        assertFalse(s.requestAudio(25_640, false))
    }

    @Test fun finishingManualDoesNotRenewAttemptsForAnAlreadyOutsideBud() {
        val s = BluetoothSession()
        s.begin("A", pressedAt = 0L)
        s.onPosition(out = true, bothInside = false)
        assertTrue(s.requestAudio(0, false))
        s.finishManual()
        assertFalse(s.requestAudio(10_000, false))
        s.onPosition(out = false, bothInside = true)
        s.onPosition(out = true, bothInside = false)
        assertTrue(s.requestAudio(12_000, false))
    }

    @Test fun onlyConfirmedUseStartsABoundedAudioWindow() {
        val s = BluetoothSession()
        s.begin("a")
        assertTrue(s.observeLid(true))
        assertFalse(s.observeLid(true))
        assertFalse(s.requestAudio(0, false))
        s.onPosition(true, false)
        assertFalse(s.requestAudio(0, true))
        assertTrue(s.requestAudio(0, false))
        assertFalse(s.requestAudio(3999, false, retry = true))
        assertTrue(s.requestAudio(4000, false, retry = true))
        assertFalse(s.requestAudio(7000, false, retry = true))
        s.onPosition(false, true)
        assertFalse(s.requestAudio(9000, false, retry = true))
        s.onPosition(true, false)
        assertTrue(s.requestAudio(9010, false))
        assertFalse(s.requestAudio(17010, false, retry = true))
    }

    @Test fun idlePixelOpeningCanStartOneSilentReadAfterTheStartupProbeReleasedItsTarget() {
        val s = BluetoothSession()
        s.begin("A")
        assertTrue(s.releaseIdle(s.generation, false, false))
        val callback = s.generation
        assertNull(s.target)
        // Session 2, measured age 5016 ms, battery 100/100/83, no prior physical connection.
        val sample = 84_250L - 5_016L
        assertFalse(s.acceptHint("A", callback, sample, false, false))
        assertTrue(s.acceptHint("A", callback, sample, true, false))
        s.begin("A")
        assertFalse(s.retryFromHint("A", callback, true, false))
        assertTrue(s.retryFromHint("A", s.generation, true, false))
        assertFalse(s.requestAudio(84_250L, false))
        assertFalse(s.acceptHint("B", s.generation, sample + 1, true, false))
        assertFalse(s.acceptHint("A", callback, sample + 2, true, false))
        assertFalse(s.acceptHint("A", s.generation, sample + 3, true, true))
        assertTrue(s.acceptHint("A", s.generation, sample + 200, true, false))
        assertFalse(s.retryFromHint("A", s.generation, true, false))
        assertTrue(s.releaseIdle(s.generation, false, false))
        assertTrue(s.acceptHint("A", s.generation, sample + 11_000, true, false))
        s.begin("A")
        assertFalse(s.retryFromHint("A", s.generation, true, false))
        s.markDisconnected(sample + 17_000)
        s.invalidate()
        assertFalse(s.acceptHint("A", s.generation, sample + 16_999, true, false))
        assertTrue(s.acceptHint("A", s.generation, sample + 40_000, true, false))
        s.begin("A")
        assertTrue(s.retryFromHint("A", s.generation, true, false))
        s.invalidate(stopAutomatic = true)
        assertFalse(s.acceptHint("A", s.generation, sample + 55_000, true, false))
    }

    @Test fun losingPositionStopsPendingAudioRetryEvenIfSystemKeepsTheLink() {
        val session = BluetoothSession()
        session.begin("a")
        session.onPosition(true, false)
        assertTrue(session.requestAudio(10, false))
        session.endReading(4_000)
        assertFalse(session.requestAudio(4010, false, retry = true))
        assertFalse(session.requestAudio(4011, false))
        assertFalse(session.releaseIdle(session.generation, true, false))
        session.onPosition(true, false)
        assertTrue(session.requestAudio(4020, false))
    }

    @Test fun callsCanArriveFirstAndAudioDisconnectIsNotDataLoss() {
        val snapshots = mutableListOf<Set<Int>>()
        val coordinator = com.podspaw.protocol.BluetoothEventCoordinator(
            isAutoConnectEnabled = { true }, onConnectDevice = {}, onQueryActiveProfiles = {},
            onDisconnectDevice = { fail("Profile loss must not close a healthy data channel") },
            onProfilesChanged = { _, links -> snapshots.add(links) },
        )
        val target = com.podspaw.protocol.BluetoothDeviceCandidate("A", "AirPods", null)
        run {
            val call = android.bluetooth.BluetoothProfile.HEADSET
            val music = android.bluetooth.BluetoothProfile.A2DP
            for (i in listOf(call, music)) coordinator.onProfileConnectedDevices(listOf(target), i)
            for (i in listOf(call, music)) coordinator.onAudioProfileConnectionStateChanged(
                i, android.bluetooth.BluetoothProfile.STATE_DISCONNECTED, target, connectedAddress = "A",
            )
            assertEquals(listOf(setOf(call), setOf(call, music), setOf(music), emptySet()), snapshots)
        }
    }

    @Test fun manualDisconnectRequiresAnActualNewOpening() {
        val s = BluetoothSession()
        s.begin("a")
        s.observeLid(true)
        s.invalidate(true)
        assertFalse(s.observeLid(true))
        assertFalse(s.observeLid(false))
        assertTrue(s.observeLid(true))
        assertFalse(s.suppressed)
        assertFalse(s.observeLid(true))
    }

    @Test fun aLateDisconnectCannotSuppressEveryPairAfterTheTargetIsGone() {
        for (radio in listOf(false, true)) {
            val s = BluetoothSession()
            s.begin("A")
            if (radio) s.radioStopped(100) else assertTrue(s.releaseIdle(s.generation, false, false))
            assertNull(s.target)
            s.suppressAutomatic(110)
            // Without an owner the scanner cannot select a pair to observe the next opening.
            assertFalse(s.suppressed)
            assertFalse(s.isCurrentSample(s.generation, 109))
            assertTrue(s.acceptHint("B", s.generation, 111, visible = true, connected = false))
            s.begin("B")
            assertTrue(s.observeLid(true))
            assertFalse(s.requestAudio(112, false))
        }
    }

    @Test fun aRadioRestartCannotUndoManualSuppressionOrCarryOverAnEarlierClose() {
        val s = BluetoothSession()
        s.begin("A")
        s.suppressAutomatic(100)
        assertFalse(s.observeLid(false))
        s.radioStopped(120)
        s.radioStopped(140)
        assertEquals("A", s.target)
        assertTrue(s.suppressed)
        assertFalse(s.isCurrentSample(s.generation, 135))
        assertFalse(s.observeLid(true))
        assertFalse(s.requestAudio(180, false))
        assertFalse(s.observeLid(false))
        assertTrue(s.observeLid(true))
        assertFalse(s.suppressed)
        s.radioStopped(200)
        assertNull(s.target)
        assertFalse(s.suppressed)
    }

    @Test fun suppressionIsReleasedOnlyForADifferentPairAndConfirmedRemovalOrTheButton() {
        val s = BluetoothSession()
        s.begin("A")
        s.suppressAutomatic(0)
        s.radioStopped(1)
        s.reconcileSuppression(emptyList(), confirmedRemoval = true)
        s.reconcileSuppression(listOf("B"), confirmedRemoval = false)
        s.reconcileSuppression(listOf("a", "B"), confirmedRemoval = true)
        assertTrue(s.suppressed)
        s.reconcileSuppression(listOf("B"), confirmedRemoval = true)
        assertFalse(s.suppressed)
        assertNull(s.target)
        s.begin("B")
        s.suppressAutomatic(2)
        s.radioStopped(3)
        s.begin("B", pressedAt = 4L)
        assertTrue(s.requestAudio(4, false))
    }

    @Test fun preferenceChangesDoNotCountAsAConnectButtonOrARealOpening() {
        val s = BluetoothSession()
        s.begin("A")
        s.endAutomatic()
        assertNull(s.target)
        s.begin("A", pressedAt = 0L)
        s.endAutomatic()
        assertTrue(s.manual)
        s.suppressAutomatic(100)
        s.endAutomatic()
        assertTrue(s.suppressed)
        assertFalse(s.observeLid(true))
        assertFalse(s.observeLid(false))
        s.endAutomatic()
        assertTrue(s.observeLid(true))
    }

    @Test fun staleActionsCannotChangeAnotherDeviceOrReadOnlySession() {
        val ready = com.podspaw.data.PodsUiState(
            connectionState = com.podspaw.data.ConnectionState.CONNECTED,
            links = com.podspaw.data.BluetoothLinks(sessionId = 7, music = true),
            aacpConnected = true,
        )
        assertTrue(ready.acceptsControl(7))
        assertFalse(ready.acceptsControl(6))
        assertFalse(ready.copy(connectionState = com.podspaw.data.ConnectionState.DISCONNECTED).acceptsControl(7))
        assertFalse(ready.copy(previewDemoMode = true).acceptsControl(7))
    }

    @Test fun idleReleaseRearmsOpeningWithoutDefeatingManualDisconnectOrInUseAudio() {
        val s = BluetoothSession()
        s.begin("a")
        val ticket = s.generation
        assertTrue(s.observeLid(true))
        assertFalse(s.releaseIdle(ticket, false, true))
        assertFalse(s.releaseIdle(ticket, true, false))
        assertTrue(s.releaseIdle(ticket, false, false))
        s.begin("a")
        assertTrue(s.observeLid(true))
        assertFalse(s.releaseIdle(ticket, false, false))
        assertTrue(s.canReplaceProbe(true, false))
        assertFalse(s.canReplaceProbe(false, false))
        s.onPosition(true, false)
        assertFalse(s.releaseIdle(s.generation, false, false))
        assertFalse(s.canReplaceProbe(true, false))
        s.invalidate(stopAutomatic = true)
        assertFalse(s.releaseIdle(s.generation, false, false))
        assertFalse(s.observeLid(true))
    }

    @Test fun profileQueryRepairsOnlyTheMissingProfileOnce() {
        val snapshots = mutableListOf<Set<Int>>()
        val coordinator = com.podspaw.protocol.BluetoothEventCoordinator(
            isAutoConnectEnabled = { true }, onConnectDevice = {}, onQueryActiveProfiles = {},
            onDisconnectDevice = { fail("Data must survive") },
            onProfilesChanged = { _, links -> snapshots.add(links) },
        )
        val target = com.podspaw.protocol.BluetoothDeviceCandidate("A", "AirPods", null)
        coordinator.onProfileConnectedDevices(listOf(target), 1)
        coordinator.onProfileConnectedDevices(listOf(target), 2)
        coordinator.onProfileAbsent("B", 2)
        repeat(2) { coordinator.onProfileAbsent("A", 2) }
        assertEquals(listOf(setOf(1), setOf(1, 2), setOf(1)), snapshots)
    }

    @Test fun trustedOpeningCanArriveBeforeOrAfterReplyAndCanceledReadsNeverPublish() {
        val read = com.podspaw.protocol.ReadPublication()
        assertFalse(read.publish(false, true))
        read.answer()
        assertTrue(read.publish(false, true))
        assertFalse(read.publish(true, true))
        val pending = com.podspaw.protocol.ReadPublication()
        pending.answer()
        assertFalse(pending.publish(false, false))
        assertTrue(pending.publish(false, true))
        val next = com.podspaw.protocol.ReadPublication()
        assertFalse(next.publish(true, true))
    }

    @Test fun missingEarDoesNotMeanOutOfCase() {
        val payload = byteArrayOf(3, 2)
        val ear = requireNotNull(AacpPacketCodec.decodeEarDetection(payload))
        assertFalse(ear.leftKnown)
        assertFalse(AacpPacketCodec.hasBudOutOfCaseOrInEar(payload))
    }
}
