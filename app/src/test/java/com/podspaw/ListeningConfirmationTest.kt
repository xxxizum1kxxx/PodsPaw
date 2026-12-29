package com.podspaw

import com.podspaw.data.ListeningIssue
import com.podspaw.data.PodsRepository
import com.podspaw.data.ancRestriction
import com.podspaw.data.canRequestMode
import com.podspaw.data.dashboardMode
import com.podspaw.data.nextListeningMode
import com.podspaw.data.visibleMode
import com.podspaw.protocol.AacpPacketCodec
import com.podspaw.protocol.AacpPacketWriter
import com.podspaw.protocol.AirPodsDeviceInfo
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.ControlCommandId
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.ListeningMode.*
import com.podspaw.protocol.PacketWriteOutcome
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
class ListeningConfirmationTest {
    private val repo = PodsRepository
    private val state get() = repo.state.value
    private val sync get() = state.listeningSync
    private val both = EarDetectionState(leftInEar = true, rightInEar = true)
    private val single = EarDetectionState(leftInCase = true, rightInEar = true)
    private val failures = mutableListOf<() -> Unit>()
    private val completions = mutableListOf<(PacketWriteOutcome) -> Unit>()
    private val checks = mutableListOf<() -> Boolean>()
    private fun report(mode: ListeningMode) = repo.setListeningMode(mode, fromRemote = true)

    private fun trial(block: suspend TestScope.() -> Unit) = runTest {
        val scope = repo.listeningScope
        repo.listeningScope = this
        try {
            repo.selectTarget("A", "Pro")
            repo.updateLinks { it.copy(music = true, sessionId = 9) }
            repo.onConnected("Pro", "A", AirPodsModels.AirPodsPro3, confirmedData = true, initialEar = both, generation = 17)
            repo.onSettingWrite = { _, generation, done, valid ->
                assertEquals(17L, generation)
                failures += { done(PacketWriteOutcome.NOT_SENT) }
                completions += done
                checks += valid
                true
            }
            report(TRANSPARENCY)
            block()
        } finally {
            repo.onDisconnected()
            repo.onSettingWrite = null
            repo.listeningScope = scope
        }
    }

    @Test fun aLateProOneIdentificationRetiresAdaptiveWithoutShowingAnImpossibleMode() = trial {
        repo.setListeningMode(ADAPTIVE)
        assertEquals(ADAPTIVE, sync.pendingMode)
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(modelNumber = "A2083"))
        assertEquals(AirPodsModels.AirPodsPro1, state.model)
        assertFalse(checks.single()())
        assertNull(sync.pendingMode)
        failures.single()()
        report(ADAPTIVE)
        advanceTimeBy(2_001)
        assertEquals(ADAPTIVE, state.listeningMode) // Preserve the raw device report.
        assertNull(state.visibleMode)
        assertEquals(TRANSPARENCY, state.dashboardMode)
        assertNull(sync.modeIssue)
    }

    @Test fun aDifferentProductCannotKeepASingleBudWriteOrItsLateFailure() = trial {
        repo.updateControls { it.copy(ancWithOneBud = true) }
        assertTrue(checks.single()())
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(modelNumber = "A2096"))
        assertFalse(checks.single()())
        assertNull(sync.pendingOneBud)
        failures.single()()
        advanceTimeBy(2_001)
        assertNull(sync.oneBudIssue)
    }

    @Test fun droppingAllowOffFromTheQueueCannotSendOffOnItsOwn() = trial {
        repo.hydrateLocalControls(headGestures = true, allowOffListeningMode = true)
        for (capacity in 1..2) {
            val writer = AacpPacketWriter(backgroundScope, capacity)
            val output = ByteArrayOutputStream()
            writer.attach(output, 17)
            repo.onSettingWrite = writer::enqueueTracked
            repo.setListeningMode(OFF)
            runCurrent()
            if (capacity == 1) {
                assertEquals(0, output.size())
                assertEquals(ListeningIssue.FAILED, sync.modeIssue)
                assertNull(sync.pendingMode)
            } else {
                assertArrayEquals(
                    AacpPacketCodec.encodeAllowOffOption(true) + AacpPacketCodec.encodeListeningMode(OFF),
                    output.toByteArray(),
                )
                assertEquals(OFF, sync.pendingMode)
                assertEquals(TRANSPARENCY, state.listeningMode)
                report(OFF)
                advanceTimeBy(151)
                assertEquals(OFF, state.listeningMode)
                assertNull(sync.modeIssue)
            }
            writer.detach()
        }
    }

    @Test fun uncertainFinalWriteStillAcceptsAReplyWithinTheOriginalWindow() = trial {
        repo.setListeningMode(ADAPTIVE)
        completions.single()(PacketWriteOutcome.UNCERTAIN)
        runCurrent()
        assertEquals(ADAPTIVE, sync.pendingMode)
        assertNull(sync.modeIssue)
        assertEquals(TRANSPARENCY, state.visibleMode)
        advanceTimeBy(1_000)
        report(ADAPTIVE)
        advanceTimeBy(151)
        assertEquals(ADAPTIVE, state.visibleMode)
        assertNull(sync.modeIssue)
        assertNull(sync.pendingMode)
        assertEquals(1, checks.size)
    }

    @Test fun uncertainWritesGrantNoPermissionAndDoNotRestartTheReplyDeadline() = trial {
        repo.updateControls { it.copy(ancWithOneBud = true) }
        repo.setListeningMode(ANC)
        advanceTimeBy(1_750)
        completions.forEach { it(PacketWriteOutcome.UNCERTAIN) }
        runCurrent()
        assertEquals(true, sync.pendingOneBud)
        assertEquals(ANC, sync.pendingMode)
        advanceTimeBy(250)
        runCurrent()
        assertEquals(ListeningIssue.UNCONFIRMED, sync.oneBudIssue)
        assertEquals(ListeningIssue.UNCONFIRMED, sync.modeIssue)
        assertFalse(sync.oneBudKnown || state.controls.ancWithOneBud)
        assertEquals(TRANSPARENCY, state.visibleMode)
        assertEquals(2, checks.size)
        repo.updateEarDetection(single)
        assertFalse(state.canRequestMode(ANC))
    }

    @Test fun anUncertainPermissionWriteNeverReleasesTheQueuedOffCommand() = trial {
        repo.hydrateLocalControls(headGestures = true, allowOffListeningMode = true)
        repo.setListeningMode(OFF)
        assertTrue(checks.first()())
        assertFalse(checks.last()())
        completions.first()(PacketWriteOutcome.UNCERTAIN)
        assertFalse(checks.last()())
        runCurrent()
        assertEquals(ListeningIssue.FAILED, sync.modeIssue)
        assertNull(sync.pendingMode)
    }

    @Test fun offDisabledBeforeTheWriteCancelsBothPacketsEvenIfEnabledAgain() = trial {
        repo.hydrateLocalControls(headGestures = true, allowOffListeningMode = true)
        repo.setListeningMode(OFF)
        assertEquals(2, checks.size)
        repo.applyRemoteControlCommand(ControlCommandId.ALLOW_OFF_OPTION, byteArrayOf(2))
        assertNull(sync.pendingMode)
        repo.applyRemoteControlCommand(ControlCommandId.ALLOW_OFF_OPTION, byteArrayOf(1))
        assertTrue(checks.none { it() })
        failures.forEach { it() }
        advanceTimeBy(2_001)
        assertNull(sync.modeIssue)
    }

    @Test fun aRealOffReportRemainsVisibleWhenTheOptionOnlyBlocksNewRequests() = trial {
        report(OFF)
        advanceTimeBy(151)
        repo.applyRemoteControlCommand(ControlCommandId.ALLOW_OFF_OPTION, byteArrayOf(2))
        assertEquals(OFF, state.visibleMode)
        assertFalse(state.canRequestMode(OFF))
        repo.setListeningMode(OFF)
        assertTrue(checks.isEmpty())
        repo.applyRemoteControlCommand(ControlCommandId.ALLOW_OFF_OPTION, byteArrayOf(1))
    }

    @Test fun aQuickCaseReturnOrSessionRotationCannotRearmOldRequests() = trial {
        for (reason in listOf("case", "session")) {
            repo.setListeningMode(ADAPTIVE)
            repo.updateControls { it.copy(ancWithOneBud = true) }
            assertTrue(checks.last()())
            if (reason == "case") {
                repo.updateEarDetection(EarDetectionState(leftInCase = true, rightInCase = true))
                repo.updateEarDetection(both)
            } else repo.updateLinks { it.copy(sessionId = 21) }
            assertTrue(checks.none { it() })
            advanceTimeBy(2_001)
            assertNull(sync.modeIssue)
            assertNull(sync.oneBudIssue)
        }
    }

    @Test fun musicLossAndReturnCannotReauthorizePendingModeOrOneBudPackets() = trial {
        repo.setListeningMode(ADAPTIVE)
        repo.updateControls { it.copy(ancWithOneBud = true) }
        assertTrue(checks.all { it() })
        repo.updateLinks { it.copy(music = false) }
        repo.updateLinks { it.copy(music = true) }
        assertTrue(checks.none { it() })
        failures.forEach { it() }
        advanceTimeBy(2_001)
        assertNull(sync.pendingMode)
        assertNull(sync.pendingOneBud)
        assertNull(sync.modeIssue)
        assertNull(sync.oneBudIssue)
    }

    @Test fun pixelBurstDoesNotSettleOnTheIntermediateAncEcho() = trial {
        repo.setListeningMode(ANC)
        advanceTimeBy(1508)
        report(TRANSPARENCY)
        advanceTimeBy(5)
        report(ANC)
        advanceTimeBy(2)
        report(TRANSPARENCY)
        advanceTimeBy(200)
        assertEquals(TRANSPARENCY, state.listeningMode)
        advanceTimeBy(300)
        assertEquals(ListeningIssue.FAILED, sync.modeIssue)
        assertNull(sync.pendingMode)
        assertEquals(1, failures.size)
    }

    @Test fun pixelLidSequenceAcceptsFirmwareCorrectionWithoutWritingTransparency() = trial {
        repo.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(2))
        repo.setListeningMode(ANC)
        advanceTimeBy(705)
        report(ANC)
        advanceTimeBy(151)
        assertEquals(ANC, state.listeningMode)
        advanceTimeBy(9_889)
        repo.updateEarDetection(single)
        assertNull(sync.modeIssue)
        assertEquals(TRANSPARENCY, state.visibleMode)
        report(ANC)
        advanceTimeBy(5)
        report(ANC)
        advanceTimeBy(104)
        report(ANC)
        advanceTimeBy(206)
        assertEquals(ANC, state.listeningMode)
        assertEquals(TRANSPARENCY, state.visibleMode)
        report(TRANSPARENCY)
        advanceTimeBy(151)
        assertEquals(TRANSPARENCY, state.listeningMode)
        assertNull(sync.modeIssue)
        repo.updateEarDetection(both)
        assertEquals(1, failures.size)
    }

    @Test fun pixelSingleEarAdaptiveEchoCannotUnlockOrBounceTheControls() = trial {
        repo.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(2))
        repo.updateEarDetection(single.copy(leftKnown = false))
        repo.setListeningMode(ADAPTIVE)
        assertTrue(checks.isEmpty())
        report(ADAPTIVE)
        advanceTimeBy(151)
        assertEquals(ADAPTIVE, state.listeningMode)
        assertEquals(TRANSPARENCY, state.visibleMode)
        repo.cycleListeningMode()
        repo.setListeningMode(TRANSPARENCY)
        advanceTimeBy(4113)
        assertEquals(TRANSPARENCY, state.visibleMode)
        assertNull(sync.modeIssue)
        report(TRANSPARENCY)
        advanceTimeBy(151)
        assertEquals(TRANSPARENCY, state.listeningMode)
        assertTrue(checks.isEmpty())
        repo.updateEarDetection(both)
        repo.setListeningMode(ADAPTIVE)
        assertTrue(checks.single()())
    }

    @Test fun removingAnEarCancelsAdaptiveAndBothOffPacketsWithoutAnErrorOrRetry() = trial {
        repo.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(2))
        repo.hydrateLocalControls(headGestures = true, allowOffListeningMode = true)
        for (mode in listOf(ADAPTIVE, OFF)) {
            repo.updateEarDetection(both)
            val start = checks.size
            repo.setListeningMode(mode)
            val writes = checks.drop(start)
            assertEquals(if (mode == OFF) 2 else 1, writes.size)
            if (mode == OFF) {
                assertTrue(writes.first()())
                assertFalse(writes.last()())
                completions[start](PacketWriteOutcome.WRITTEN)
            }
            assertTrue(writes.all { it() })
            repo.updateEarDetection(single)
            assertTrue(writes.none { it() })
            failures.last()()
            advanceTimeBy(2100)
            assertNull(sync.pendingMode)
            assertNull(sync.modeIssue)
            assertEquals(TRANSPARENCY, state.visibleMode)
            assertEquals(start + writes.size, checks.size)
        }
    }

    @Test fun oneEarlyConflictIsRetainedAndNoReplyCannotClaimSuccess() = trial {
        repo.setListeningMode(ANC)
        report(ADAPTIVE)
        advanceTimeBy(2001)
        assertEquals(ADAPTIVE, state.listeningMode)
        assertEquals(ListeningIssue.FAILED, sync.modeIssue)
        repo.setListeningMode(ANC)
        advanceTimeBy(2001)
        assertEquals(ADAPTIVE, state.listeningMode)
        assertNull(sync.pendingMode)
        assertEquals(ListeningIssue.UNCONFIRMED, sync.modeIssue)
        assertEquals(2, failures.size)
    }

    @Test fun rapidSelectionAndReconnectFenceOffOldFailuresAndTimers() = trial {
        repo.setListeningMode(ANC)
        report(ANC)
        repo.setListeningMode(ADAPTIVE)
        assertFalse(checks.first()())
        failures.first()()
        runCurrent()
        assertEquals(ADAPTIVE, sync.pendingMode)
        report(ADAPTIVE)
        advanceTimeBy(151)
        assertEquals(ADAPTIVE, state.listeningMode)
        repo.setListeningMode(TRANSPARENCY)
        repo.finishReading("A", false)
        assertFalse(checks.last()())
        repo.onConnected("Pro", "A", AirPodsModels.AirPodsPro3, initialEar = both, generation = 18)
        assertFalse(sync.modeKnown)
        assertFalse(sync.oneBudKnown)
        report(ANC)
        failures.last()()
        advanceTimeBy(2200)
        assertNull(sync.modeIssue)
        assertEquals(ANC, state.listeningMode)
    }

    @Test fun removalInvalidatesAnUnwrittenRequestAndDoesNotForceAnother() = trial {
        repo.setListeningMode(ANC)
        repo.updateEarDetection(single)
        assertFalse(checks.single()())
        assertNull(sync.pendingMode)
        assertEquals(TRANSPARENCY, state.listeningMode)
    }

    @Test fun lostWearDuringARequestCancelsAdaptiveWithoutReplayingItOnRecovery() = trial {
        repo.setListeningMode(ADAPTIVE)
        repo.updateEarDetection(EarDetectionState(leftKnown = false, rightKnown = false))
        assertTrue(state.isConnected)
        assertFalse(checks.single()())
        assertNull(sync.pendingMode)
        report(ADAPTIVE)
        advanceTimeBy(151)
        assertEquals(TRANSPARENCY, state.dashboardMode)
        assertFalse(state.canRequestMode(OFF))
        assertFalse(state.canRequestMode(ADAPTIVE))
        assertNull(state.nextListeningMode(TRANSPARENCY))
        assertNull(state.nextListeningMode())
        repo.cycleListeningMode()
        assertEquals(1, checks.size)
        repo.updateEarDetection(both)
        assertFalse(checks.single()())
        assertEquals(ADAPTIVE, state.dashboardMode)
    }

    @Test fun losingTheOnlyWornSideDoesNotUnlockItsOldStereoEcho() = trial {
        repo.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(2))
        report(ADAPTIVE)
        advanceTimeBy(151)
        repo.updateEarDetection(single)
        for (lost in listOf(
            single.copy(rightKnown = false, rightInEar = false),
            EarDetectionState(leftKnown = false, rightKnown = false),
            single.copy(rightInCase = true),
        )) {
            repo.updateEarDetection(lost)
            assertFalse(state.canRequestMode(ADAPTIVE))
            assertFalse(state.canRequestMode(OFF))
            assertTrue(state.dashboardMode == null || state.dashboardMode == TRANSPARENCY)
        }
        repo.updateEarDetection(EarDetectionState())
        assertFalse(state.canRequestMode(ADAPTIVE))
        assertEquals(ADAPTIVE, state.dashboardMode)
        assertFalse(state.canRequestMode(ANC))
        assertTrue(checks.isEmpty())
    }

    @Test fun queueRejectionAndAsynchronousFailureEndTheRequest() = trial {
        repo.setListeningMode(ANC)
        failures.single()()
        runCurrent()
        assertEquals(ListeningIssue.FAILED, sync.modeIssue)
        repo.onSettingWrite = { _, _, _, _ -> false }
        repo.setListeningMode(ADAPTIVE)
        assertEquals(ListeningIssue.FAILED, sync.modeIssue)
        assertNull(sync.pendingMode)
        assertEquals(TRANSPARENCY, state.listeningMode)
    }

    @Test fun settledModeErrorsBelongToTheWearStateThatRequestedTheChange() = trial {
        repo.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(2))
        repo.setListeningMode(ADAPTIVE)
        report(TRANSPARENCY)
        advanceTimeBy(2_001)
        assertEquals(ListeningIssue.FAILED, sync.modeIssue)
        repo.updateEarDetection(both)
        repo.updateLinks { it.copy(routed = true) }
        assertEquals(ListeningIssue.FAILED, sync.modeIssue)
        repo.updateEarDetection(single)
        assertNull(sync.modeIssue)
        assertEquals(TRANSPARENCY, state.visibleMode)
        repo.updateEarDetection(both)
        assertNull(sync.modeIssue)
        assertEquals(1, checks.size)
    }

    @Test fun settledErrorsDoNotSurviveReturnAudioLossOrAChangeOfProduct() = trial {
        fun reject() {
            repo.setListeningMode(ADAPTIVE)
            repo.updateControls { it.copy(ancWithOneBud = true) }
            runCurrent()
            assertEquals(ListeningIssue.FAILED, sync.modeIssue)
            assertEquals(ListeningIssue.FAILED, sync.oneBudIssue)
        }
        fun fresh() {
            assertNull(sync.modeIssue)
            assertNull(sync.oneBudIssue)
            assertEquals(TRANSPARENCY, state.listeningMode)
            assertTrue(sync.modeKnown)
            assertFalse(sync.oneBudKnown || state.controls.ancWithOneBud)
        }
        repo.onSettingWrite = { _, _, _, _ -> false }
        reject()
        repo.updateEarDetection(EarDetectionState(leftInCase = true, rightInCase = true))
        repo.updateEarDetection(both)
        fresh()
        reject()
        repo.updateLinks { it.copy(music = false) }
        repo.updateLinks { it.copy(music = true) }
        fresh()
        reject()
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(modelNumber = "A2084"))
        fresh()
    }

    @Test fun aFreshSingleEarOffReportReflectsTheStemWithoutUnlockingCommands() = trial {
        repo.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(2))
        repo.updateEarDetection(single.copy(leftInCase = false))
        report(OFF)
        advanceTimeBy(151)
        assertEquals(OFF, state.dashboardMode)
        assertEquals(OFF, state.visibleMode)
        repo.updateEarDetection(single)
        assertEquals(OFF, state.visibleMode)
        for (mode in listOf(OFF, ANC, ADAPTIVE)) repo.setListeningMode(mode)
        repo.cycleListeningMode()
        assertTrue(checks.isEmpty())
        report(TRANSPARENCY)
        advanceTimeBy(151)
        assertEquals(TRANSPARENCY, state.visibleMode)
        assertFalse(sync.singleEarOffReported)
    }

    @Test fun offMustBeReportedAfterRemovalAndCannotFollowTheOtherListener() = trial {
        repo.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(2))
        report(OFF)
        repo.updateEarDetection(single)
        advanceTimeBy(151)
        assertEquals(TRANSPARENCY, state.visibleMode)
        report(OFF)
        advanceTimeBy(151)
        assertEquals(OFF, state.visibleMode)
        repo.updateEarDetection(EarDetectionState(leftInEar = true, rightInCase = true))
        assertEquals(TRANSPARENCY, state.visibleMode)
        report(OFF)
        repo.updateEarDetection(both)
        repo.updateEarDetection(single)
        advanceTimeBy(151)
        assertEquals(TRANSPARENCY, state.visibleMode)
        report(OFF)
        advanceTimeBy(151)
        repo.finishReading("A", false)
        assertFalse(sync.singleEarOffReported)
    }

    @Test fun permissionLossDisablesAncImmediatelyEvenBeforeTheToggleEcho() = trial {
        repo.updateEarDetection(single)
        repo.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(1))
        repo.setListeningMode(ANC)
        assertTrue(checks.first()())
        repo.updateControls { it.copy(ancWithOneBud = false) }
        assertFalse(checks.first()())
        assertNull(sync.pendingMode)
        assertTrue(checks.last()())
        repo.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(2))
        advanceTimeBy(151)
        assertFalse(state.controls.ancWithOneBud)
        assertTrue(sync.oneBudKnown)
        assertNull(sync.pendingOneBud)
    }

    @Test fun rejectedOneBudChangePreservesConfirmedPermissionButNotANewerContradiction() = trial {
        repo.updateEarDetection(single)
        repo.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(1))
        repo.updateControls { it.copy(ancWithOneBud = false) }
        failures.single()()
        runCurrent()
        assertEquals(ListeningIssue.FAILED, sync.oneBudIssue)
        assertTrue(sync.oneBudKnown && state.canRequestMode(ANC))
        repo.updateControls { it.copy(ancWithOneBud = false) }
        repo.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(2))
        failures.last()()
        runCurrent()
        assertTrue(sync.oneBudKnown)
        assertFalse(state.controls.ancWithOneBud || state.canRequestMode(ANC))
    }

    @Test fun anUnsentFollowUpCannotPromoteAPreviousSilentWrite() = trial {
        repo.updateEarDetection(single)
        repo.updateControls { it.copy(ancWithOneBud = true) }
        completions.single()(PacketWriteOutcome.WRITTEN)
        runCurrent()
        repo.onSettingWrite = { _, _, _, _ -> false }
        repo.updateControls { it.copy(ancWithOneBud = false) }
        assertEquals(ListeningIssue.FAILED, sync.oneBudIssue)
        assertTrue(sync.oneBudWritten && state.controls.ancWithOneBud)
        assertFalse(sync.oneBudKnown || state.canRequestMode(ANC))
    }

    @Test fun completedOneBudWritesKeepTheSelectionButNeverGrantUnreportedAccess() = trial {
        repo.updateEarDetection(single)
        repo.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(2))
        repo.updateControls { it.copy(ancWithOneBud = true) }
        completions.single()(PacketWriteOutcome.WRITTEN)
        advanceTimeBy(2_100)
        assertTrue(state.controls.ancWithOneBud)
        assertTrue(sync.oneBudWritten)
        assertNull(sync.oneBudIssue)
        assertNull(sync.pendingOneBud)
        assertFalse(sync.oneBudKnown || state.canRequestMode(ANC))
        repo.updateControls { it.copy(ancWithOneBud = false) }
        completions.last()(PacketWriteOutcome.WRITTEN)
        runCurrent()
        assertFalse(state.controls.ancWithOneBud || state.canRequestMode(ANC))
        assertTrue(sync.oneBudWritten)
        repo.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(1))
        assertTrue(sync.oneBudKnown && state.canRequestMode(ANC))
        assertFalse(sync.oneBudWritten)
        repo.finishReading("A", false)
        assertFalse(sync.oneBudKnown || sync.oneBudWritten)
    }

    @Test fun unwornBudsKeepLastModeOnScreenButCannotSendOrCycleModes() = trial {
        report(ADAPTIVE)
        advanceTimeBy(151)
        repo.updateEarDetection(EarDetectionState(leftInCase = false, rightInCase = false))
        assertEquals(ADAPTIVE, state.dashboardMode)
        for (mode in ListeningMode.entries) {
            assertFalse(state.canRequestMode(mode))
            repo.setListeningMode(mode)
        }
        repo.cycleListeningMode()
        assertTrue(checks.isEmpty())
        repo.updateEarDetection(both)
        assertTrue(state.canRequestMode(ANC))
    }

    @Test fun singleBudPermissionCannotBeGuessedOrSurviveAReadBoundary() = trial {
        repo.updateEarDetection(single)
        repo.updateControls { it.copy(ancWithOneBud = true) }
        assertNotNull(state.ancRestriction)
        assertEquals(true, sync.pendingOneBud)
        assertFalse(state.controls.ancWithOneBud)
        advanceTimeBy(2001)
        assertEquals(ListeningIssue.UNCONFIRMED, sync.oneBudIssue)
        assertFalse(sync.oneBudKnown)
        repo.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(1))
        assertNull(state.ancRestriction)
        repo.updateControls { it.copy(ancWithOneBud = false) }
        assertNotNull(state.ancRestriction)
        repo.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(1))
        advanceTimeBy(2001)
        assertEquals(ListeningIssue.FAILED, sync.oneBudIssue)
        assertTrue(state.controls.ancWithOneBud)
        repo.finishReading("A", false)
        assertFalse(sync.oneBudKnown)
    }
}
