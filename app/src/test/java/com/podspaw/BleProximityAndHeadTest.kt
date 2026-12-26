package com.podspaw

import com.podspaw.protocol.AacpOpcodes
import com.podspaw.protocol.AppleProximityDecoder
import com.podspaw.protocol.HeadGesture
import com.podspaw.protocol.HeadGestureEngine
import com.podspaw.protocol.RomCompatibilityReason
import com.podspaw.protocol.RootlessCompatibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BleProximityAndHeadTest {

    @Test
    fun decodesUnencryptedAppleProximityMessage() {
        val mfg = ByteArray(27)
        mfg[0] = 0x07
        mfg[1] = 0x19
        mfg[2] = 0x01
        mfg[3] = 0x24 // AirPods Pro 2 USB-C (0x2420)
        mfg[4] = 0x20
        mfg[5] = 0x2A // primaryLeft=1, inEar flags
        mfg[6] = 0x89.toByte() // left=90%, right=80%
        mfg[7] = 0x46 // case=60%, case charging
        mfg[8] = 0x00 // lid open

        val status = AppleProximityDecoder.decode("AA:BB:CC:DD:EE:FF", mfg)
        assertNotNull(status)
        assertEquals("AirPods Pro 2 (USB-C)", status!!.modelName)
        assertEquals(90, status.leftBattery)
        assertEquals(80, status.rightBattery)
        assertEquals(60, status.caseBattery)
        assertTrue(status.caseCharging)
        assertTrue(status.lidOpen)
        assertFalse(status.exactPrecision)
    }

    @Test
    fun headGestureEngineCalibratesAndDetectsNod() {
        val gestures = mutableListOf<HeadGesture>()
        val engine = HeadGestureEngine { gestures += it }

        fun makePacket(o1: Int, o2: Int, o3: Int, hAccel: Int, vAccel: Int): ByteArray {
            val pkt = ByteArray(56)
            pkt[4] = AacpOpcodes.HEAD_TRACKING
            pkt[43] = (o1 and 0xFF).toByte(); pkt[44] = (o1 shr 8).toByte()
            pkt[45] = (o2 and 0xFF).toByte(); pkt[46] = (o2 shr 8).toByte()
            pkt[47] = (o3 and 0xFF).toByte(); pkt[48] = (o3 shr 8).toByte()
            pkt[51] = (hAccel and 0xFF).toByte(); pkt[52] = (hAccel shr 8).toByte()
            pkt[53] = (vAccel and 0xFF).toByte(); pkt[54] = (vAccel shr 8).toByte()
            return pkt
        }

        // First 10 packets calibrate
        repeat(10) {
            val s = engine.processPacket(makePacket(0, 0, 0, 0, 0), nowMs = it * 20L)
            assertFalse(s!!.calibrated)
        }
        val calibratedSample = engine.processPacket(makePacket(0, 2000, 2000, 0, 0), nowMs = 300L)
        assertTrue(calibratedSample!!.calibrated)

        // Strong vertical oscillation triggers NOD_YES
        val vSeq = listOf(800, -800, 900, -900, 800)
        vSeq.forEachIndexed { idx, v ->
            engine.processPacket(makePacket(0, 0, 0, 0, v), nowMs = 500L + idx * 120L)
        }
        assertTrue(gestures.contains(HeadGesture.NOD_YES))
    }

    @Test
    fun headGestureEngineGatesEmissionWhenDisabled() {
        var enabled = false
        val gestures = mutableListOf<HeadGesture>()
        val engine = HeadGestureEngine(isGestureDetectionEnabled = { enabled }) { gestures += it }

        fun makePacket(o1: Int, o2: Int, o3: Int, hAccel: Int, vAccel: Int): ByteArray {
            val pkt = ByteArray(56)
            pkt[4] = AacpOpcodes.HEAD_TRACKING
            pkt[43] = (o1 and 0xFF).toByte(); pkt[44] = (o1 shr 8).toByte()
            pkt[45] = (o2 and 0xFF).toByte(); pkt[46] = (o2 shr 8).toByte()
            pkt[47] = (o3 and 0xFF).toByte(); pkt[48] = (o3 shr 8).toByte()
            pkt[51] = (hAccel and 0xFF).toByte(); pkt[52] = (hAccel shr 8).toByte()
            pkt[53] = (vAccel and 0xFF).toByte(); pkt[54] = (vAccel shr 8).toByte()
            return pkt
        }

        repeat(10) { engine.processPacket(makePacket(0, 0, 0, 0, 0), nowMs = it * 20L) }

        val vSeq = listOf(800, -800, 900, -900, 800)
        vSeq.forEachIndexed { idx, v ->
            val sample = engine.processPacket(makePacket(0, 2000, 2000, 0, v), nowMs = 500L + idx * 120L)
            assertTrue(sample!!.calibrated)
        }
        assertTrue("Gestures must be suppressed when headGesturesEnabled is false", gestures.isEmpty())

        enabled = true
        vSeq.forEachIndexed { idx, v ->
            engine.processPacket(makePacket(0, 0, 0, 0, v), nowMs = 3000L + idx * 120L)
        }
        assertTrue("Gestures must resume when headGesturesEnabled is re-enabled", gestures.contains(HeadGesture.NOD_YES))
    }

    @Test
    fun rootlessCompatibilityRecognizesSupportedRoms() {
        val pixel = RootlessCompatibility.evaluate(manufacturer = "Google", sdkInt = 36, buildId = "CP1A.260305.001")
        assertTrue(pixel.rootlessSupported)
        assertEquals(RomCompatibilityReason.PIXEL_ANDROID_16_QPR3, pixel.reason)

        val onePlus = RootlessCompatibility.evaluate(manufacturer = "OnePlus", sdkInt = 36, buildId = "UKQ1")
        assertTrue(onePlus.rootlessSupported)
        assertEquals(RomCompatibilityReason.COLOROS_OXYGENOS_16, onePlus.reason)

        val android17 = RootlessCompatibility.evaluate(manufacturer = "Samsung", sdkInt = 37, buildId = "XYZ")
        assertTrue(android17.rootlessSupported)
        assertEquals(RomCompatibilityReason.ANDROID_17_NATIVE, android17.reason)

        val legacy = RootlessCompatibility.evaluate(manufacturer = "Samsung", sdkInt = 34, buildId = "UP1A")
        assertFalse(legacy.rootlessSupported)
        assertEquals(RomCompatibilityReason.REQUIRES_XPOSED_HOOK, legacy.reason)
    }
}
