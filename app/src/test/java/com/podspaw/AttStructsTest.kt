package com.podspaw

import com.podspaw.protocol.AttStructs
import com.podspaw.protocol.HearingAidConfig
import com.podspaw.protocol.TransparencyConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AttStructsTest {

    @Test
    fun transparency104ByteRoundTrip() {
        val cfg = TransparencyConfig(
            enabled = true,
            amplification = 0.7f,
            balance = 0.5f,
            tone = 0.6f,
            ambientNoiseReduction = 0.35f,
            conversationBoost = true,
            ownVoiceAmplification = 0.4f,
            leftEq = listOf(0.1f, 0.2f, 0.3f, 0.4f, 0.2f, 0.1f, 0.0f, -0.1f),
            rightEq = listOf(0.1f, 0.2f, 0.3f, 0.4f, 0.2f, 0.1f, 0.0f, -0.1f),
        )
        val raw = AttStructs.encodeTransparency(cfg, includeOwnVoice = true)
        assertEquals(104, raw.size)
        val decoded = AttStructs.decodeTransparency(raw)
        assertNotNull(decoded)
        assertTrue(decoded!!.enabled)
        assertEquals(0.7f, decoded.amplification, 0.01f)
        assertEquals(0.6f, decoded.tone, 0.01f)
        assertEquals(0.35f, decoded.ambientNoiseReduction, 0.01f)
        assertTrue(decoded.conversationBoost)
        assertEquals(0.4f, decoded.ownVoiceAmplification, 0.01f)
    }

    @Test
    fun hearingAid104ByteRoundTripPreservesHeader() {
        val cfg = HearingAidConfig(
            enabled = true,
            amplification = 0.65f,
            balance = 0.5f,
            tone = 0.45f,
            ambientNoiseReduction = 0.5f,
            conversationBoost = true,
            ownVoiceAmplification = 0.3f,
            leftAudiogram = listOf(5f, 10f, 15f, 20f, 25f, 30f, 20f, 15f),
            rightAudiogram = listOf(0f, 5f, 10f, 15f, 20f, 25f, 15f, 10f),
        )
        val raw = AttStructs.encodeHearingAid(cfg)
        assertEquals(104, raw.size)
        assertEquals(0x64.toByte(), raw[2])
        val decoded = AttStructs.decodeHearingAid(raw)
        assertNotNull(decoded)
        assertEquals(15f, decoded!!.leftAudiogram[2], 0.01f)
        assertEquals(20f, decoded.rightAudiogram[4], 0.01f)
        assertEquals(0.3f, decoded.ownVoiceAmplification, 0.01f)
    }

    @Test
    fun attReadAndWritePduFraming() {
        val rd = AttStructs.encodeAttReadRequest(0x18)
        assertEquals(0x0A.toByte(), rd[0])
        assertEquals(0x18.toByte(), rd[1])

        val wr = AttStructs.encodeAttWriteRequest(0x2A, byteArrayOf(1, 2, 3))
        assertEquals(0x12.toByte(), wr[0])
        assertEquals(0x2A.toByte(), wr[1])
        assertEquals(6, wr.size)
    }
}
