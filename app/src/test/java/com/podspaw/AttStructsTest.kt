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

    @Test
    fun transparency100BytePayloadWithoutOwnVoiceDecodesAsymmetricChannels() {
        val raw = ByteArray(100)
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        buf.putFloat(0, 1f) // enabled
        buf.putFloat(4, 12.5f) // leftEq[0] unclamped
        buf.putFloat(36, -0.6f) // leftAmp
        buf.putFloat(40, -0.4f) // leftTone
        buf.putFloat(44, 0f) // leftConv = false
        buf.putFloat(48, 0.2f) // leftNr
        buf.putFloat(52, -7.5f) // rightEq[0] unclamped
        buf.putFloat(84, 0.2f) // rightAmp
        buf.putFloat(88, 0.8f) // rightTone
        buf.putFloat(92, 1f) // rightConv = true
        buf.putFloat(96, 0.6f) // rightNr

        val decoded = AttStructs.decodeTransparency(raw)
        assertNotNull(decoded)
        assertTrue(decoded!!.enabled)
        assertEquals(-0.2f, decoded.amplification, 1e-5f)
        assertEquals(0.8f, decoded.balance, 1e-5f)
        assertEquals(0.2f, decoded.tone, 1e-5f)
        assertEquals(0.4f, decoded.ambientNoiseReduction, 1e-5f)
        assertTrue(decoded.conversationBoost)
        assertEquals(0.5f, decoded.ownVoiceAmplification, 1e-5f)
        assertEquals(12.5f, decoded.leftEq[0], 1e-5f)
        assertEquals(-7.5f, decoded.rightEq[0], 1e-5f)
    }

    @Test
    fun encodeAndDecodeClampOutOfRangeScalarsAndPadShortBands() {
        val transpCfg = TransparencyConfig(
            enabled = true,
            amplification = 2.5f,
            balance = -3.0f,
            tone = 4.0f,
            ambientNoiseReduction = -0.7f,
            conversationBoost = true,
            ownVoiceAmplification = 2.2f,
            leftEq = listOf(18f, -4f),
            rightEq = listOf(9f),
        )
        val transpRaw = AttStructs.encodeTransparency(transpCfg, includeOwnVoice = true)
        val tBuf = ByteBuffer.wrap(transpRaw).order(ByteOrder.LITTLE_ENDIAN)
        // amp clamped to 1f, bal clamped to -1f -> leftAmp = clamp(1 - (-0.5)) = 1f, rightAmp = 0.5f
        assertEquals(18f, tBuf.getFloat(4), 1e-5f)
        assertEquals(-4f, tBuf.getFloat(8), 1e-5f)
        assertEquals(0f, tBuf.getFloat(12), 1e-5f) // padded
        assertEquals(1f, tBuf.getFloat(36), 1e-5f) // leftAmp
        assertEquals(1f, tBuf.getFloat(40), 1e-5f) // tone
        assertEquals(0f, tBuf.getFloat(48), 1e-5f) // nr
        assertEquals(9f, tBuf.getFloat(52), 1e-5f)
        assertEquals(0f, tBuf.getFloat(56), 1e-5f) // padded
        assertEquals(0.5f, tBuf.getFloat(84), 1e-5f) // rightAmp
        assertEquals(1f, tBuf.getFloat(100), 1e-5f) // ownVoice

        val haCfg = HearingAidConfig(
            enabled = true,
            amplification = -2.5f,
            balance = 3.0f,
            tone = -5.0f,
            ambientNoiseReduction = 3.5f,
            conversationBoost = false,
            ownVoiceAmplification = -1.2f,
            leftAudiogram = listOf(45f),
            rightAudiogram = emptyList(),
        )
        val haRaw = AttStructs.encodeHearingAid(haCfg)
        val hBuf = ByteBuffer.wrap(haRaw).order(ByteOrder.LITTLE_ENDIAN)
        // amp clamped to -1f, bal clamped to 1f -> leftAmp = clamp(-1 - 0.5) = -1f, rightAmp = -0.5f
        assertEquals(45f, hBuf.getFloat(4), 1e-5f)
        assertEquals(0f, hBuf.getFloat(8), 1e-5f)
        assertEquals(-1f, hBuf.getFloat(36), 1e-5f)
        assertEquals(-1f, hBuf.getFloat(40), 1e-5f)
        assertEquals(1f, hBuf.getFloat(48), 1e-5f)
        assertEquals(0f, hBuf.getFloat(52), 1e-5f)
        assertEquals(-0.5f, hBuf.getFloat(84), 1e-5f)
        assertEquals(0f, hBuf.getFloat(100), 1e-5f)

        // Decode out-of-range wire floats to verify clamping on decode
        val extremeRaw = ByteArray(104).also {
            it[0] = 0x02; it[1] = 0x02; it[2] = 0x64; it[3] = 0x00
        }
        val eBuf = ByteBuffer.wrap(extremeRaw).order(ByteOrder.LITTLE_ENDIAN)
        eBuf.putFloat(36, -5f) // leftAmp
        eBuf.putFloat(40, 3f) // leftTone
        eBuf.putFloat(48, 2f) // leftNr
        eBuf.putFloat(84, 5f) // rightAmp
        eBuf.putFloat(88, 3f) // rightTone
        eBuf.putFloat(96, 2f) // rightNr
        eBuf.putFloat(100, -2f) // ownVoice

        val decodedHa = AttStructs.decodeHearingAid(extremeRaw)
        assertNotNull(decodedHa)
        assertEquals(0f, decodedHa!!.amplification, 1e-5f)
        assertEquals(1f, decodedHa.balance, 1e-5f)
        assertEquals(1f, decodedHa.tone, 1e-5f)
        assertEquals(1f, decodedHa.ambientNoiseReduction, 1e-5f)
        assertEquals(0f, decodedHa.ownVoiceAmplification, 1e-5f)
    }

    @Test
    fun hearingAidAsymmetricBalanceMathMatchesTransparency() {
        val transpRaw = AttStructs.encodeTransparency(
            TransparencyConfig(enabled = true, amplification = 0.25f, balance = -0.6f, tone = 0.1f),
        )
        val haRaw = AttStructs.encodeHearingAid(
            HearingAidConfig(enabled = true, amplification = 0.25f, balance = -0.6f, tone = 0.1f),
        )
        // Body bytes 4..103 must be bit-identical between Transparency and Hearing Aid
        assertTrue(transpRaw.copyOfRange(4, 104).contentEquals(haRaw.copyOfRange(4, 104)))

        val hBuf = ByteBuffer.wrap(haRaw).order(ByteOrder.LITTLE_ENDIAN)
        // leftAmp = 0.25 - (-0.3) = 0.55, rightAmp = 0.25 + (-0.3) = -0.05
        assertEquals(0.55f, hBuf.getFloat(36), 1e-5f)
        assertEquals(-0.05f, hBuf.getFloat(84), 1e-5f)
    }

    @Test
    fun hearingAidBaseTemplatePreservesHeaderAndTrailingBytesWithoutMutatingInput() {
        val template = ByteArray(112) { 0x33 }.also {
            it[0] = 0x09
            it[1] = 0x0A
            it[2] = 0x60
            it[3] = 0x0B
            for (i in 104 until 112) it[i] = (0xA0 + (i - 104)).toByte()
        }
        val originalCopy = template.copyOf()

        val encoded = AttStructs.encodeHearingAid(
            HearingAidConfig(enabled = true, amplification = 0.1f, ownVoiceAmplification = 0.7f),
            baseTemplate = template,
        )

        assertEquals(112, encoded.size)
        assertEquals(0x09.toByte(), encoded[0])
        assertEquals(0x0A.toByte(), encoded[1])
        assertEquals(0x64.toByte(), encoded[2])
        assertEquals(0x0B.toByte(), encoded[3])
        for (i in 104 until 112) {
            assertEquals((0xA0 + (i - 104)).toByte(), encoded[i])
        }
        // Input template must not be mutated
        assertTrue(originalCopy.contentEquals(template))

        // Short template (< 104 bytes) falls back to default 104-byte 0x02 0x02 0x64 0x00 header
        val shortFallback = AttStructs.encodeHearingAid(
            HearingAidConfig(enabled = true),
            baseTemplate = byteArrayOf(0x09, 0x0A, 0x60, 0x0B),
        )
        assertEquals(104, shortFallback.size)
        assertEquals(0x02.toByte(), shortFallback[0])
        assertEquals(0x02.toByte(), shortFallback[1])
        assertEquals(0x64.toByte(), shortFallback[2])
        assertEquals(0x00.toByte(), shortFallback[3])
    }

    @Test
    fun attReadWriteEncodes16BitLittleEndianHandlesAndCfm() {
        val rd = AttStructs.encodeAttReadRequest(0x0151)
        assertEquals(3, rd.size)
        assertEquals(0x0A.toByte(), rd[0])
        assertEquals(0x51.toByte(), rd[1])
        assertEquals(0x01.toByte(), rd[2])

        val wr = AttStructs.encodeAttWriteRequest(0x0219, byteArrayOf(0x01, 0x00))
        assertEquals(5, wr.size)
        assertEquals(0x12.toByte(), wr[0])
        assertEquals(0x19.toByte(), wr[1])
        assertEquals(0x02.toByte(), wr[2])
        assertEquals(0x01.toByte(), wr[3])
        assertEquals(0x00.toByte(), wr[4])

        val cfm = AttStructs.encodeAttHandleValueCfm()
        assertEquals(1, cfm.size)
        assertEquals(0x1E.toByte(), cfm[0])
    }

    @Test
    fun transparencyRoundTripPreserves100Vs104ByteOwnVoicePresence() {
        val raw100 = AttStructs.encodeTransparency(
            TransparencyConfig(enabled = true, amplification = 0.2f),
            includeOwnVoice = false,
        )
        assertEquals(100, raw100.size)
        val decoded100 = AttStructs.decodeTransparency(raw100)!!
        assertFalse(decoded100.hasOwnVoice)
        assertEquals(100, AttStructs.encodeTransparency(decoded100).size)

        val raw104 = AttStructs.encodeTransparency(
            TransparencyConfig(enabled = true, amplification = 0.2f, ownVoiceAmplification = 0.8f),
            includeOwnVoice = true,
        )
        assertEquals(104, raw104.size)
        val decoded104 = AttStructs.decodeTransparency(raw104)!!
        assertTrue(decoded104.hasOwnVoice)
        assertEquals(104, AttStructs.encodeTransparency(decoded104).size)
    }
}
