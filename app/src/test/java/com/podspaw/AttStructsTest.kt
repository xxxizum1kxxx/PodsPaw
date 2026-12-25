package com.podspaw

import com.podspaw.protocol.AttHandle
import com.podspaw.protocol.AttStructs
import com.podspaw.protocol.HearingAidConfig
import com.podspaw.protocol.TransparencyConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AttStructsTest {

    @Test
    fun attHandlesMatchLibrePods() {
        assertEquals(0x18, AttHandle.TRANSPARENCY.code)
        assertEquals(0x19, AttHandle.TRANSPARENCY.cccdCode)
        assertEquals(0x1B, AttHandle.LOUD_SOUND_REDUCTION.code)
        assertEquals(0x2A, AttHandle.HEARING_AID.code)
        assertEquals(0x2B, AttHandle.HEARING_AID.cccdCode)
    }

    @Test
    fun transparency104ByteRoundTripAndExactOffsets() {
        val cfg = TransparencyConfig(
            enabled = true,
            amplification = 0.7f,
            balance = 0.0f, // 0f = centered in LibrePods -1f..1f range
            tone = -0.35f,
            ambientNoiseReduction = 0.35f,
            conversationBoost = true,
            ownVoiceAmplification = 0.4f,
            leftEq = listOf(0.1f, 0.2f, 0.3f, 0.4f, 0.2f, 0.1f, 0.0f, -0.1f),
            rightEq = listOf(0.1f, 0.2f, 0.3f, 0.4f, 0.2f, 0.1f, 0.0f, -0.1f),
        )
        val raw = AttStructs.encodeTransparency(cfg, includeOwnVoice = true)
        assertEquals(104, raw.size)

        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1f, buf.getFloat(0), 1e-6f)
        assertEquals(0.1f, buf.getFloat(4), 1e-6f)
        assertEquals(0.7f, buf.getFloat(36), 1e-5f) // left amp
        assertEquals(-0.35f, buf.getFloat(40), 1e-5f) // left tone (-1f..1f)
        assertEquals(1f, buf.getFloat(44), 1e-6f) // left conv boost
        assertEquals(0.35f, buf.getFloat(48), 1e-5f) // left ambient NR (0f..1f)
        assertEquals(0.7f, buf.getFloat(84), 1e-5f) // right amp
        assertEquals(0.4f, buf.getFloat(100), 1e-5f) // own voice (0f..1f)

        val decoded = AttStructs.decodeTransparency(raw)
        assertNotNull(decoded)
        assertTrue(decoded!!.enabled)
        assertEquals(0.7f, decoded.amplification, 0.01f)
        assertEquals(0.0f, decoded.balance, 0.01f)
        assertEquals(-0.35f, decoded.tone, 0.01f)
        assertEquals(0.35f, decoded.ambientNoiseReduction, 0.01f)
        assertTrue(decoded.conversationBoost)
        assertEquals(0.4f, decoded.ownVoiceAmplification, 0.01f)
    }

    @Test
    fun transparencySupportsNegativeToPositiveBalanceAndAmpRange() {
        val cfg = TransparencyConfig(
            enabled = true,
            amplification = -0.2f,
            balance = 0.5f, // right = -0.2 + 0.25 = 0.05, left = -0.2 - 0.25 = -0.45
            tone = 0.6f,
        )
        val raw = AttStructs.encodeTransparency(cfg, includeOwnVoice = true)
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(-0.45f, buf.getFloat(36), 1e-5f)
        assertEquals(0.05f, buf.getFloat(84), 1e-5f)

        val decoded = AttStructs.decodeTransparency(raw)
        assertNotNull(decoded)
        assertEquals(-0.2f, decoded!!.amplification, 0.01f)
        assertEquals(0.5f, decoded.balance, 0.01f)
        assertEquals(0.6f, decoded.tone, 0.01f)
    }

    @Test
    fun transparency100ByteWithoutOwnVoiceDefaultsSafely() {
        val cfg = TransparencyConfig(enabled = false, amplification = 0.3f, balance = -0.4f, conversationBoost = false)
        val raw = AttStructs.encodeTransparency(cfg, includeOwnVoice = false)
        assertEquals(100, raw.size)
        val decoded = AttStructs.decodeTransparency(raw)
        assertNotNull(decoded)
        assertFalse(decoded!!.enabled)
        assertFalse(decoded.conversationBoost)
        assertEquals(0.3f, decoded.amplification, 0.01f)
        assertEquals(-0.4f, decoded.balance, 0.02f)
        assertEquals(0.5f, decoded.ownVoiceAmplification, 0.01f)
    }

    @Test
    fun hearingAid104ByteRoundTripPreservesHeaderAndTemplate() {
        val template = ByteArray(104) { 0x55 }.also {
            it[0] = 0x02; it[1] = 0x02; it[2] = 0x60; it[3] = 0x00
        }
        val cfg = HearingAidConfig(
            enabled = true,
            amplification = -0.15f,
            balance = 0.3f,
            tone = -0.25f,
            ambientNoiseReduction = 0.5f,
            conversationBoost = true,
            ownVoiceAmplification = 0.3f,
            leftAudiogram = listOf(5f, 10f, 15f, 20f, 25f, 30f, 20f, 15f),
            rightAudiogram = listOf(0f, 5f, 10f, 15f, 20f, 25f, 15f, 10f),
        )
        val raw = AttStructs.encodeHearingAid(cfg, baseTemplate = template)
        assertEquals(104, raw.size)
        assertEquals(0x02.toByte(), raw[0])
        assertEquals(0x02.toByte(), raw[1])
        assertEquals(0x64.toByte(), raw[2])
        assertEquals(0x00.toByte(), raw[3])
        val decoded = AttStructs.decodeHearingAid(raw)
        assertNotNull(decoded)
        assertEquals(-0.15f, decoded!!.amplification, 0.01f)
        assertEquals(0.3f, decoded.balance, 0.01f)
        assertEquals(-0.25f, decoded.tone, 0.01f)
        assertEquals(15f, decoded.leftAudiogram[2], 0.01f)
        assertEquals(20f, decoded.rightAudiogram[4], 0.01f)
        assertEquals(0.3f, decoded.ownVoiceAmplification, 0.01f)
        assertTrue(decoded.conversationBoost)
    }

    @Test
    fun hearingAidDecodePreservesCurrentEnabledState() {
        val raw = AttStructs.encodeHearingAid(HearingAidConfig(enabled = false, amplification = 0.25f))
        val decodedDisabled = AttStructs.decodeHearingAid(raw, currentEnabled = false)
        assertNotNull(decodedDisabled)
        assertFalse(decodedDisabled!!.enabled)
        assertEquals(0.25f, decodedDisabled.amplification, 0.01f)

        val decodedEnabled = AttStructs.decodeHearingAid(raw, currentEnabled = true)
        assertNotNull(decodedEnabled)
        assertTrue(decodedEnabled!!.enabled)
    }

    @Test
    fun truncatedAttPayloadsReturnNull() {
        assertNull(AttStructs.decodeTransparency(ByteArray(40)))
        assertNull(AttStructs.decodeHearingAid(ByteArray(100)))
    }

    @Test
    fun attReadAndWritePduFraming() {
        val rd = AttStructs.encodeAttReadRequest(0x18)
        assertEquals(3, rd.size)
        assertEquals(0x0A.toByte(), rd[0])
        assertEquals(0x18.toByte(), rd[1])
        assertEquals(0x00.toByte(), rd[2])

        val wr = AttStructs.encodeAttWriteRequest(0x2A, byteArrayOf(1, 2, 3))
        assertEquals(0x12.toByte(), wr[0])
        assertEquals(0x2A.toByte(), wr[1])
        assertEquals(0x00.toByte(), wr[2])
        assertEquals(6, wr.size)
    }
}
