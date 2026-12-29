package com.podspaw

import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DisconnectReason
import com.podspaw.data.PodsRepository
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.AirPodsDeviceInfo
import com.podspaw.protocol.ControlCommandId
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.HardwareCustomEq
import com.podspaw.protocol.PacketWriteOutcome
import com.podspaw.protocol.PacketWriteOutcome.*
import com.podspaw.protocol.AacpPacketWriter
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HardwareWriteLifecycleTest {
    private class Attempt(
        val generation: Long,
        val complete: (PacketWriteOutcome) -> Unit,
        val valid: () -> Boolean,
    )

    private val repo = PodsRepository
    private val writes = mutableListOf<Attempt>()
    private val controls get() = repo.state.value.controls
    private val aliases = mutableListOf<String>()
    private val address = "00:11:22:33:44:55"

    private fun session(test: suspend TestScope.() -> Unit) = runTest {
        val oldNames = AppSettings.deviceNamesByAddress.value
        AppSettings.set(AppSettings.deviceNamesByAddress, "")
        val previousScope = repo.listeningScope
        repo.listeningScope = this
        repo.onDisconnected(DisconnectReason.NO_PAIRED_DEVICE)
        repo.onConnected("A", address, AirPodsModels.AirPodsPro3, generation = 11L)
        repo.onRenameAlias = { aliases.add(it) }
        repo.onSettingWrite = { _, generation, done, valid ->
            writes += Attempt(generation, done, valid)
            true
        }
        try {
            test()
        } finally {
            repo.onSettingWrite = null
            repo.onRenameAlias = null
            repo.stopObservingPairings()
            repo.onDisconnected(DisconnectReason.NO_PAIRED_DEVICE)
            repo.listeningScope = previousScope
            AppSettings.set(AppSettings.deviceNamesByAddress, oldNames)
        }
    }

    @Test fun staleSurfaceActionsCannotReturnWithTheSameReaderAfterACaseOrAudioGap() = session {
        val worn = EarDetectionState(leftInEar = true, rightInEar = true)
        repo.updateEarDetection(worn)
        repo.updateLinks { it.copy(music = true, sessionId = 19L) }
        for (event in listOf("return", "music")) {
            val button = requireNotNull(repo.state.value.controlTarget)
            assertTrue(repo.state.value.acceptsControl(button.session))
            if (event == "return") {
                repo.updateEarDetection(EarDetectionState(leftInCase = true, rightInCase = true))
                repo.updateEarDetection(worn)
            } else {
                repo.updateLinks { it.copy(music = false) }
                repo.updateLinks { it.copy(music = true) }
            }
            assertTrue(repo.state.value.isConnected)
            assertFalse(repo.state.value.acceptsControl(button.session))
            assertFalse(repo.editIfCurrent(button) { repo.setChimeVolume(12) })
            assertTrue(writes.isEmpty())
        }
        assertTrue(repo.editIfCurrent(repo.state.value.controlTarget) { repo.setChimeVolume(60) })
        assertTrue(writes.single().valid())
    }

    @Test fun aRouteOnlyChangeKeepsTheControlsAndALateFlushCannotRenameAnUnrelatedSession() = session {
        val worn = EarDetectionState(leftInEar = true, rightInEar = true)
        repo.updateEarDetection(worn)
        repo.updateLinks { it.copy(music = true, sessionId = 8L) }
        val original = requireNotNull(repo.state.value.controlTarget)
        repo.updateLinks { it.copy(routed = true) }
        repo.updateLinks { it.copy(routed = false) }
        assertEquals(original, repo.state.value.controlTarget)
        repo.renameDevice("Delayed")
        val inFlight = writes.single()
        assertTrue(inFlight.valid())
        repo.updateLinks { it.copy(music = false) }
        repo.updateLinks { it.copy(music = true) }
        inFlight.complete(WRITTEN)
        runCurrent()
        assertEquals("Delayed", repo.state.value.deviceName)
        assertTrue(aliases.isEmpty())
        repo.updateLinks { it.copy(sessionId = 11L) }
        assertTrue(repo.state.value.acceptsControl(11L))
    }

    @Test fun allowOffFollowsOnlyItsOwnPairAcrossUnrelatedConnectionsAndUnpairing() = session {
        val other = "00:11:22:33:44:66"
        val legacy = AppSettings.allowOffListeningMode.value
        try {
            repo.updateControls { it.copy(allowOffListeningMode = false) }
            val edit = writes.single()
            assertTrue(edit.valid())
            edit.complete(WRITTEN)
            runCurrent()
            assertFalse(controls.allowOffListeningMode)
            repo.selectTarget(other, "B")
            assertTrue(controls.allowOffListeningMode)
            repo.selectTarget(address.lowercase(), "A")
            assertFalse(controls.allowOffListeningMode)
            repo.forgetDevice(address)
            repo.selectTarget(address, "A")
            assertTrue(controls.allowOffListeningMode)
            assertEquals(1, writes.size)
        } finally {
            repo.forgetDevice(address)
            repo.forgetDevice(other)
            AppSettings.set(AppSettings.allowOffListeningMode, legacy)
        }
    }

    @Test fun aDeviceCorrectionOfAllowOffSurvivesReselectionEvenIfALaterEditWasNotSent() = session {
        val other = "00:11:22:33:44:66"
        try {
            repo.applyRemoteControlCommand(ControlCommandId.ALLOW_OFF_OPTION, byteArrayOf(2))
            assertFalse(controls.allowOffListeningMode)
            repo.updateControls { it.copy(allowOffListeningMode = true) }
            val queued = writes.single()
            repo.selectTarget(other, "B")
            assertTrue(controls.allowOffListeningMode)
            assertFalse(queued.valid())
            queued.complete(NOT_SENT)
            runCurrent()
            repo.selectTarget(address, "A")
            assertFalse(controls.allowOffListeningMode)
            assertEquals(1, writes.size)
        } finally {
            repo.forgetDevice(address)
            repo.forgetDevice(other)
        }
    }

    @Test fun anUnstartedOrdinaryWriteCannotSurviveAReturnAndInstantReopen() = session {
        val worn = EarDetectionState(leftInEar = true, rightInEar = true)
        repo.updateEarDetection(worn)
        repo.updateLinks { it.copy(music = true, sessionId = 7L) }
        repo.setChimeVolume(64)
        val sent = writes.single()
        assertTrue(sent.valid())
        sent.complete(WRITTEN)
        runCurrent()
        repo.setChimeVolume(29)
        val queued = writes.last()
        assertEquals(29, controls.chimeVolume)
        repo.updateEarDetection(EarDetectionState(leftInCase = true, rightInCase = true))
        repo.updateEarDetection(worn)
        assertFalse(queued.valid())
        assertEquals(64, controls.chimeVolume)
        queued.complete(NOT_SENT)
        runCurrent()
        assertEquals(64, controls.chimeVolume)
    }

    @Test fun cycleEditsRequireTwoSupportedModesAndLeaveRawReportsAlone() = session {
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(modelNumber = AirPodsModels.AirPodsPro1.modelNumbers.first()))
        repo.applyRemoteControlCommand(ControlCommandId.LISTENING_MODE_CONFIGS, byteArrayOf(0b1110))
        repo.applyRemoteControlCommand(ControlCommandId.ALLOW_OFF_OPTION, byteArrayOf(2))
        assertEquals(0b1110, controls.listeningCycleMask)
        repo.updateControls { it.copy(listeningCycleMask = 0b1100) }
        repo.updateControls { it.copy(listeningCycleMask = 0b0011) }
        assertTrue(writes.isEmpty())
        assertEquals(0b1110, controls.listeningCycleMask)
        repo.applyRemoteControlCommand(ControlCommandId.ALLOW_OFF_OPTION, byteArrayOf(1))
        repo.updateControls { it.copy(listeningCycleMask = 0b1101) }
        assertEquals(0b0101, controls.listeningCycleMask)
        assertTrue(writes.single().valid())
    }

    @Test fun queuedCycleMaskIsRecheckedAgainstTheCorrectedProductAndOffPreference() = session {
        repo.applyRemoteControlCommand(ControlCommandId.ALLOW_OFF_OPTION, byteArrayOf(1))
        repo.updateControls { it.copy(listeningCycleMask = 0b1100) }
        repo.updateControls { it.copy(listeningCycleMask = 0b0011) }
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(modelNumber = AirPodsModels.AirPodsPro1.modelNumbers.first()))
        assertFalse(writes.first().valid())
        repo.applyRemoteControlCommand(ControlCommandId.ALLOW_OFF_OPTION, byteArrayOf(2))
        assertFalse(writes.last().valid())
        writes.forEach { it.complete(NOT_SENT) }
        runCurrent()
        assertEquals(0b1110, controls.listeningCycleMask)
    }

    @Test fun silenceAfterFlushKeepsChoiceUntilAValidReportAndNeverRetries() = session {
        repo.updateControls { it.copy(optimizedBatteryCharging = false) }
        assertFalse(controls.optimizedBatteryCharging)
        val request = writes.single()
        assertTrue(request.valid())
        assertEquals(11L, request.generation)
        request.complete(WRITTEN)
        advanceTimeBy(300_000)
        assertFalse(controls.optimizedBatteryCharging)
        repo.applyRemoteControlCommand(ControlCommandId.DYNAMIC_END_OF_CHARGE, byteArrayOf(3))
        assertFalse(controls.optimizedBatteryCharging)
        repo.applyRemoteControlCommand(ControlCommandId.DYNAMIC_END_OF_CHARGE, byteArrayOf(1))
        assertTrue(controls.optimizedBatteryCharging)
        assertEquals(1, writes.size)
    }

    @Test fun rejectionRestoresOnlyRejectedFieldsWithoutSendingTheAlias() = session {
        repo.onSettingWrite = { _, _, _, _ -> false }
        repo.setChimeVolume(21)
        repo.renameDevice("Rejected")
        repo.updateHardwareEq(HardwareCustomEq(true, low = 1))
        assertEquals(80, controls.chimeVolume)
        assertEquals(HardwareCustomEq(), repo.state.value.hardwareEq)
        assertEquals("A", repo.state.value.deviceName)
        assertEquals("A", AppSettings.lastDeviceName.value)
        assertTrue(aliases.isEmpty())
    }

    @Test fun partialFailureDoesNotRevertAnIndependentFieldOrUndoRealFeedback() = session {
        repo.updateControls { it.copy(chimeVolume = 47, volumeSwipe = false, muteCallAction = 1) }
        repo.applyRemoteControlCommand(ControlCommandId.CHIME_VOLUME, byteArrayOf(52))
        writes[0].complete(NOT_SENT)
        writes[1].complete(WRITTEN)
        writes[2].complete(NOT_SENT)
        runCurrent()
        assertEquals(52, controls.chimeVolume)
        assertFalse(controls.volumeSwipe)
        assertEquals(0, controls.muteCallAction)
        assertEquals(1, controls.endCallAction)
    }

    @Test fun earlierEchoDoesNotEraseQueuedSliderOrItsRollbackPoint() = session {
        for (outcome in listOf(WRITTEN, UNCERTAIN, NOT_SENT)) {
            repo.applyRemoteControlCommand(ControlCommandId.CHIME_VOLUME, byteArrayOf(80))
            repo.setChimeVolume(60)
            val first = writes.last()
            assertTrue(first.valid())
            first.complete(WRITTEN)
            repo.setChimeVolume(40)
            val newer = writes.last()
            repo.applyRemoteControlCommand(ControlCommandId.CHIME_VOLUME, byteArrayOf(60))
            assertEquals(40, controls.chimeVolume)
            if (outcome != NOT_SENT) assertTrue(newer.valid())
            newer.complete(outcome)
            runCurrent()
            assertEquals(if (outcome == NOT_SENT) 60 else 40, controls.chimeVolume)
            repo.applyRemoteControlCommand(ControlCommandId.CHIME_VOLUME, byteArrayOf(39))
            assertEquals(39, controls.chimeVolume)
        }
    }

    @Test fun queuedRenameAndEqKeepTheLatestDeviceReportAsTheirOwnFallback() = session {
        repo.renameDevice("Queued")
        val rename = writes.last()
        repo.updateHardwareEq(HardwareCustomEq(true, low = 32))
        val eq = writes.last()
        val received = HardwareCustomEq(true, low = 51)
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(name = "Original"))
        repo.updateHardwareEq(received, fromRemote = true)
        assertEquals("Queued", repo.state.value.deviceName)
        assertEquals(32, repo.state.value.hardwareEq.low)
        assertTrue(rename.valid())
        rename.complete(WRITTEN)
        eq.complete(NOT_SENT)
        runCurrent()
        assertEquals(listOf("Queued"), aliases)
        assertEquals(received, repo.state.value.hardwareEq)
        repo.renameDevice("Observed")
        val echo = writes.last()
        assertTrue(echo.valid())
        echo.complete(WRITTEN)
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(name = "Observed"))
        runCurrent()
        assertEquals(listOf("Queued", "Observed"), aliases)
    }

    @Test fun aWaitingReceiverCannotCarryAnUnstartedEditThroughTeardown() = session {
        val writer = AacpPacketWriter(backgroundScope)
        val output = ByteArrayOutputStream()
        writer.attach(output, 11)
        repo.onSettingWrite = { packet, generation, done, valid ->
            writer.enqueueTracked(packet, generation, done, valid)
        }
        runCurrent()
        repo.setChimeVolume(47)
        writer.detach()
        repo.finishReading(address, false)
        assertEquals(80, controls.chimeVolume)
        runCurrent()
        assertEquals(0, output.size())
        assertEquals(80, controls.chimeVolume)
    }

    @Test fun retirementKeepsAnInFlightEditWithoutClaimingConfirmation() = session {
        repo.setChimeVolume(30)
        assertTrue(writes.last().valid())
        repo.setChimeVolume(45)
        val waiting = writes.last()
        repo.finishReading(address, false)
        assertEquals(30, controls.chimeVolume)
        assertFalse(waiting.valid())
        writes.first().complete(UNCERTAIN)
        waiting.complete(NOT_SENT)
        runCurrent()
        assertEquals(30, controls.chimeVolume)
    }

    @Test fun overlappingSlidersRestoreTheMostRecentSurvivingValueInEitherOrder() = session {
        repo.setChimeVolume(60)
        repo.setChimeVolume(40)
        writes[0].complete(NOT_SENT)
        runCurrent()
        assertEquals(40, controls.chimeVolume)
        writes[1].complete(NOT_SENT)
        runCurrent()
        assertEquals(80, controls.chimeVolume)
        repo.setChimeVolume(50)
        repo.setChimeVolume(25)
        writes[3].complete(NOT_SENT)
        writes[2].complete(WRITTEN)
        runCurrent()
        assertEquals(50, controls.chimeVolume)
        repo.setChimeVolume(70)
        repo.setChimeVolume(17)
        writes[5].complete(WRITTEN)
        writes[4].complete(NOT_SENT)
        runCurrent()
        assertEquals(17, controls.chimeVolume)
    }

    @Test fun ambiguousDisconnectDoesNotClaimThatRenameReachedTheDevice() = session {
        repo.renameDevice("Uncertain")
        writes.single().complete(UNCERTAIN)
        runCurrent()
        assertEquals("Uncertain", repo.state.value.deviceName)
        assertEquals("A", AppSettings.lastDeviceName.value)
        assertTrue(aliases.isEmpty())
        repo.renameDevice("Flushed")
        writes.last().complete(WRITTEN)
        runCurrent()
        assertEquals(listOf("Flushed"), aliases)
        assertEquals("Flushed", AppSettings.lastDeviceName.value)
    }

    @Test fun nameShownAndPublishedToAndroidMatchesWhatTheEarbudsCanReceive() = session {
        val name = "耳".repeat(11)
        assertTrue(repo.renameDevice(name))
        writes.single().complete(WRITTEN)
        runCurrent()
        assertEquals("耳".repeat(10), aliases.single())
        assertEquals(aliases.single(), repo.state.value.deviceName)
        assertEquals(aliases.single(), AppSettings.lastDeviceName.value)
    }

    @Test fun onlyThisReadersPro3ReportCanSendAPpeCommand() = session {
        repo.setPpeWorkspaceProtection(true)
        repo.updateControls { it.copy(ppeWorkspaceProtection = true) }
        assertFalse(controls.ppeWorkspaceProtection)
        assertTrue(writes.isEmpty())
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(modelNumber = "A3065"))
        assertTrue(writes.isEmpty())
        repo.setPpeWorkspaceProtection(true)
        val request = writes.single()
        assertTrue(request.valid())
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(modelNumber = "A3048"))
        assertFalse(request.valid())
        request.complete(NOT_SENT)
        runCurrent()
        assertFalse(controls.ppeWorkspaceProtection)
        repo.onConnected("Pro 3", address, AirPodsModels.AirPodsPro3, generation = 12L)
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(modelNumber = "A3065"))
        repo.finishReading(address, false)
        repo.onConnected("Pro 3", address, AirPodsModels.AirPodsPro3, generation = 13L)
        assertEquals(AirPodsModels.AirPodsPro3, repo.state.value.timingModel)
        repo.setPpeWorkspaceProtection(true)
        assertEquals(1, writes.size)
    }

    @Test fun detachDrainsKnownLossAndOldCallbacksCannotAffectTheNextReader() = session {
        repo.setChimeVolume(9)
        repo.renameDevice("Late")
        writes[0].complete(NOT_SENT)
        repo.finishReading(address, failed = false)
        assertEquals(80, controls.chimeVolume)
        assertFalse(writes[1].valid())
        repo.onConnected("A", address, AirPodsModels.AirPodsPro3, generation = 12L)
        repo.setChimeVolume(9)
        writes[1].complete(WRITTEN)
        runCurrent()
        assertTrue(aliases.isEmpty())
        assertEquals(9, controls.chimeVolume)
        assertEquals(12L, writes.last().generation)
        assertFalse(writes[0].valid())
        repo.selectTarget("B", "A")
        assertFalse(writes.last().valid())
        writes.last().complete(NOT_SENT)
        runCurrent()
        assertEquals("B", repo.state.value.deviceAddress)
        assertEquals(80, controls.chimeVolume)
    }
}
