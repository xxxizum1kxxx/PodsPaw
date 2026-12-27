package com.podspaw

import com.podspaw.protocol.AacpPacketCodec
import com.podspaw.protocol.EarDetectionState
import com.podspaw.service.EarDetectionTransitionEngine
import com.podspaw.service.EarMediaAction
import com.podspaw.service.calculateConversationDuckTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceAutomationTest {

    @Test
    fun earDetectionPausesOnSingleBudRemovalAndResumesOnReinsert() {
        val engine = EarDetectionTransitionEngine(selfActionIgnoreMs = 800L)
        val both = EarDetectionState(leftInEar = true, rightInEar = true)
        val one = EarDetectionState(leftInEar = true, rightInEar = false)
        val none = EarDetectionState(leftInEar = false, rightInEar = false)

        // Initial seed produces no spurious action
        assertEquals(EarMediaAction.NONE, engine.onEarStateChanged(both, isMusicActive = true, nowMs = 1000L))

        // 2 -> 1 pauses immediately (fixes live capture bug where 00 01 didn't pause)
        assertEquals(EarMediaAction.PAUSE, engine.onEarStateChanged(one, isMusicActive = true, nowMs = 2000L))

        // 1 -> 2 resumes playback
        assertEquals(EarMediaAction.RESUME, engine.onEarStateChanged(both, isMusicActive = false, nowMs = 3000L))

        // 2 -> 0 pauses playback
        assertEquals(EarMediaAction.PAUSE, engine.onEarStateChanged(none, isMusicActive = true, nowMs = 4000L))

        // 0 -> 1 resumes playback when paused by pods
        assertEquals(EarMediaAction.RESUME, engine.onEarStateChanged(one, isMusicActive = false, nowMs = 5000L))
    }

    @Test
    fun initialBudInsertionDoesNotSpuriouslyAutoStartUnpausedMedia() {
        val engine = EarDetectionTransitionEngine(selfActionIgnoreMs = 800L)
        val one = EarDetectionState(leftInEar = false, rightInEar = true)
        val both = EarDetectionState(leftInEar = true, rightInEar = true)

        assertEquals(EarMediaAction.NONE, engine.onEarStateChanged(one, isMusicActive = false, nowMs = 1000L))
        assertEquals(EarMediaAction.NONE, engine.onEarStateChanged(both, isMusicActive = false, nowMs = 2500L))
    }

    @Test
    fun hasBudOutOfCaseOrInEarDistinguishesActiveUseFromClosedCase() {
        assertTrue(AacpPacketCodec.hasBudOutOfCaseOrInEar(byteArrayOf(0x00, 0x02))) // in-ear + in-case
        assertTrue(AacpPacketCodec.hasBudOutOfCaseOrInEar(byteArrayOf(0x01, 0x02))) // lifted out of case
        assertTrue(AacpPacketCodec.hasBudOutOfCaseOrInEar(byteArrayOf(0x02, 0x01))) // secondary out of case
        assertFalse(AacpPacketCodec.hasBudOutOfCaseOrInEar(byteArrayOf(0x02, 0x02))) // closed case housekeeping
        assertFalse(AacpPacketCodec.hasBudOutOfCaseOrInEar(byteArrayOf(0x02, 0x03))) // in-case + disconnected
        assertFalse(AacpPacketCodec.hasBudOutOfCaseOrInEar(byteArrayOf(0x03, 0x03))) // both disconnected
    }

    @Test
    fun conversationAwarenessDuckTargetSupportsRelativeAndAbsoluteModes() {
        // Relative: 43% of current 14 = round(6.02) = 6
        assertEquals(6, calculateConversationDuckTarget(currentVolume = 14, maxVolume = 25, relative = true, targetPercent = 43))
        // Absolute: 43% of max 25 = round(10.75) = 11
        assertEquals(11, calculateConversationDuckTarget(currentVolume = 14, maxVolume = 25, relative = false, targetPercent = 43))
        // Never raises volume above current
        assertEquals(5, calculateConversationDuckTarget(currentVolume = 5, maxVolume = 25, relative = false, targetPercent = 60))
        // Clamps to minimum 1
        assertEquals(1, calculateConversationDuckTarget(currentVolume = 2, maxVolume = 25, relative = true, targetPercent = 10))
    }
}
