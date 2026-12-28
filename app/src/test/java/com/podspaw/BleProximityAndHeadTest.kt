package com.podspaw

import com.podspaw.protocol.AacpOpcodes
import com.podspaw.protocol.AppleProximityDecoder
import com.podspaw.protocol.BluetoothCryptography
import com.podspaw.protocol.HeadGesture
import com.podspaw.protocol.HeadGestureEngine
import com.podspaw.protocol.RomCompatibilityReason
import com.podspaw.protocol.RootlessCompatibility
import com.podspaw.protocol.atDelivery
import com.podspaw.protocol.BluetoothSession
import com.podspaw.protocol.proximitySampleMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BleProximityAndHeadTest {
    @Test
    fun aTruncatedProximityRecordCannotSupplyBatteryWearOrLidEvidence() {
        val record = ByteArray(27)
        record[0] = 7
        record[1] = 0x19
        record[5] = 0x4a
        record[6] = 0x72
        for (length in 0 until record.size) {
            assertEquals("length=$length", null, AppleProximityDecoder.decode("A", record.copyOf(length)))
        }
        assertNotNull(AppleProximityDecoder.decode("A", record))
    }

    @Test
    fun elapsedScanKeepsItsOriginalAgeEvenIfUptimeIsClose() {
        assertEquals(9_800L, proximitySampleMs(9_800, 10_000, 9_900))
        assertEquals(6_500L, proximitySampleMs(6_500, 10_000, 2_000))
    }

    @Test
    fun uptimeScanMapsToElapsedWithoutRenewingDelayedBatches() {
        assertEquals(450_979L, proximitySampleMs(70_979, 451_000, 71_000))
        assertEquals(447_500L, proximitySampleMs(67_500, 451_000, 71_000))
        for (stamp in listOf(-1L, 0L, 67_499L, 71_001L, 447_499L, 451_001L)) {
            assertEquals(null, proximitySampleMs(stamp, 451_000, 71_000))
        }
    }


    @Test
    fun pixelDelayedScanCanOnlySupplyOriginalBatteryAndOneForegroundRetry() {
        val bytes = ByteArray(27)
        bytes[0] = 7
        bytes[1] = 0x19
        bytes[5] = 0x4a
        bytes[7] = 8
        val scan = requireNotNull(AppleProximityDecoder.decode("A", bytes)).copy(sampleMs = 1000)
        assertTrue(scan.atDelivery(4500)!!.lidReliable)
        val hint = requireNotNull(scan.atDelivery(6490))
        assertTrue(hint.delayed)
        assertFalse(hint.lidOpen || hint.lidReliable || hint.leftInEar || hint.rightInEar)
        assertEquals(1000L, hint.sampleMs)
        assertEquals(80, hint.caseBattery)
        assertEquals(null, hint.atDelivery(11001))
        assertEquals(null, scan.copy(leftBattery = null, rightBattery = null, caseFromCache = true).atDelivery(6490))
        val s = BluetoothSession()
        s.begin("A")
        val ticket = s.generation
        assertFalse(s.retryFromHint("B", ticket, true, false))
        assertFalse(s.retryFromHint("A", ticket, false, false))
        assertFalse(s.retryFromHint("A", ticket, true, true))
        assertTrue(s.retryFromHint("A", ticket, true, false))
        assertFalse(s.requestAudio(6490, false))
        assertFalse(s.retryFromHint("A", ticket, true, false))
        s.invalidate(stopAutomatic = true)
        assertFalse(s.retryFromHint("A", s.generation, true, false))
        s.begin("A")
        assertFalse(s.retryFromHint("A", ticket, true, false))
    }

    @Test
    fun trustedReadingMayBeUsefulEvenIfTheLidBitIsAmbiguous() {
        val bytes = ByteArray(27)
        bytes[0] = 7
        bytes[1] = 0x19
        bytes[3] = 0x27
        bytes[4] = 0x20
        bytes[6] = 0xff.toByte()
        bytes[7] = 0x08
        val reading = requireNotNull(AppleProximityDecoder.decode("test", bytes))
        assertFalse(reading.lidReliable)
        assertTrue(reading.hasLiveReading)
        assertFalse(reading.copy(caseFromCache = true).hasLiveReading)
        assertFalse(reading.copy(caseBattery = null).hasLiveReading)
    }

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
    fun unencryptedNullCaseBatteryClearsChargingFlag() {
        val mfg = ByteArray(27)
        mfg[0] = 0x07
        mfg[1] = 0x19
        mfg[2] = 0x01
        mfg[3] = 0x27 // AirPods Pro 3 (0x2720)
        mfg[4] = 0x20
        mfg[5] = 0x20 // primaryLeft=1
        mfg[6] = 0xFF.toByte() // both buds unknown
        mfg[7] = 0x7F // case nibble = 0xF (unknown), all charging bits set (0x07)
        mfg[8] = 0x08 // lid shut

        val status = AppleProximityDecoder.decode("AA:BB:CC:DD:EE:FF", mfg)
        assertNotNull(status)
        assertEquals(null, status!!.leftBattery)
        assertEquals(null, status.rightBattery)
        assertEquals(null, status.caseBattery)
        assertFalse(status.leftCharging)
        assertFalse(status.rightCharging)
        assertFalse(status.caseCharging)
    }

    @Test
    fun decryptedSentinelFFClearsBatteryAndChargingFlags() {
        val encKey = ByteArray(16) { (it + 1).toByte() }
        val plain = ByteArray(16)
        plain[1] = 0xFF.toByte() // left unknown (0xFF has bit 7 set)
        plain[2] = 94.toByte()   // right 94% discharging
        plain[3] = 0xFF.toByte() // case unknown (must NOT report charging=true)
        // Encrypt with AES/ECB/NoPadding so decryptProximityTail recovers `plain`.
        val cipher = javax.crypto.Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, javax.crypto.spec.SecretKeySpec(encKey, "AES"))
        val encrypted = cipher.doFinal(plain)
        val mfg = ByteArray(27)
        mfg[0] = 0x07
        mfg[1] = 0x19
        mfg[3] = 0x27
        mfg[4] = 0x20
        mfg[5] = 0x20 // primaryLeft=1 (flipped=false)
        encrypted.copyInto(mfg, mfg.size - 16)

        val status = AppleProximityDecoder.decode("AA:BB:CC:DD:EE:FF", mfg, encKey)
        assertNotNull(status)
        assertTrue(status!!.exactPrecision)
        assertEquals(null, status.leftBattery)
        assertFalse(status.leftCharging)
        assertEquals(94, status.rightBattery)
        assertFalse(status.rightCharging)
        assertEquals(null, status.caseBattery)
        assertFalse(status.caseCharging)
        assertNotNull(BluetoothCryptography.decryptProximityTail(mfg, encKey))
        val extended = AppleProximityDecoder.decode(status.address, mfg + byteArrayOf(1, 1, 0), encKey)
        assertEquals(status, extended?.copy(sampleMs = status.sampleMs))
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

        // Realistic ~25 Hz smooth vertical nod triggers NOD_YES
        val vSeq = listOf(0, 300, 700, 1100, 1200, 1000, 400, -200, -800, -1200, -1000, -300, 400, 1000, 1200, 800, 0)
        vSeq.forEachIndexed { idx, v ->
            engine.processPacket(makePacket(0, 0, 0, 0, v), nowMs = 500L + idx * 50L)
        }
        assertTrue("Expected NOD_YES on smooth nod wave", gestures.contains(HeadGesture.NOD_YES))
    }

    @Test
    fun headGestureEngineRejectsOutliersAndStartupJitter() {
        val gestures = mutableListOf<HeadGesture>()
        val engine = HeadGestureEngine { gestures += it }

        fun makePacket(hAccel: Int, vAccel: Int): ByteArray {
            val pkt = ByteArray(56)
            pkt[4] = AacpOpcodes.HEAD_TRACKING
            pkt[51] = (hAccel and 0xFF).toByte(); pkt[52] = (hAccel shr 8).toByte()
            pkt[53] = (vAccel and 0xFF).toByte(); pkt[54] = (vAccel shr 8).toByte()
            return pkt
        }

        repeat(10) { engine.processPacket(makePacket(0, 0), nowMs = it * 20L) }

        // Huge calibration spikes (> 6000) and small oscillating jitter (±250) must never fire
        val noisy = listOf(9000, -9500, 12000, 250, -250, 240, -240, 260, -260, 250, -250)
        noisy.forEachIndexed { idx, h ->
            engine.processPacket(makePacket(h, 0), nowMs = 500L + idx * 50L)
        }
        assertTrue("Noise/outliers must not trigger gestures, got $gestures", gestures.isEmpty())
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

        val vSeq = listOf(0, 300, 700, 1100, 1200, 1000, 400, -200, -800, -1200, -1000, -300, 400, 1000, 1200, 800, 0)
        vSeq.forEachIndexed { idx, v ->
            val sample = engine.processPacket(makePacket(0, 2000, 2000, 0, v), nowMs = 500L + idx * 50L)
            assertTrue(sample!!.calibrated)
        }
        assertTrue("Gestures must be suppressed when headGesturesEnabled is false", gestures.isEmpty())

        enabled = true
        vSeq.forEachIndexed { idx, v ->
            engine.processPacket(makePacket(0, 0, 0, 0, v), nowMs = 3000L + idx * 50L)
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
        assertEquals(RomCompatibilityReason.UNSUPPORTED_ROM, legacy.reason)
    }
}
