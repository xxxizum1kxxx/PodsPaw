package com.podspaw

import com.podspaw.protocol.BluetoothSession
import com.podspaw.protocol.AacpPacketCodec
import org.junit.Assert.*
import org.junit.Test

class BluetoothSessionTest {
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
        s.begin("a", user = true)
        assertTrue(s.requestAudio(0, false))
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

    @Test fun missingEarDoesNotMeanOutOfCase() {
        val payload = byteArrayOf(3, 2)
        val ear = requireNotNull(AacpPacketCodec.decodeEarDetection(payload))
        assertFalse(ear.leftKnown)
        assertFalse(AacpPacketCodec.hasBudOutOfCaseOrInEar(payload))
    }
}
