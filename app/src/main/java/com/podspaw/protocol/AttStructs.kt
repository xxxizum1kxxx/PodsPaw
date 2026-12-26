package com.podspaw.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class AttHandle(val code: Int) {
    TRANSPARENCY(0x18),
    LOUD_SOUND_REDUCTION(0x1B),
    HEARING_AID(0x2A);

    val cccdCode: Int get() = code + 1
}

/**
 * Exact binary codecs for AirPods BR/EDR ATT characteristics (PSM `0x001F`).
 * Matches LibrePods's `Transparency.kt` & `HearingAid.kt` little-endian float structs.
 */
object AttStructs {
    private data class AcousticBody(
        val amplification: Float,
        val balance: Float,
        val tone: Float,
        val ambientNoiseReduction: Float,
        val conversationBoost: Boolean,
        val ownVoiceAmplification: Float,
        val leftBands: List<Float>,
        val rightBands: List<Float>,
    )

    private fun decodeAcousticBody(buf: ByteBuffer): AcousticBody {
        buf.position(4)
        val leftBands = List(8) { buf.float }
        val leftAmp = buf.float
        val leftTone = buf.float
        val leftConv = buf.float > 0.5f
        val leftNr = buf.float

        val rightBands = List(8) { buf.float }
        val rightAmp = buf.float
        val rightTone = buf.float
        val rightConv = buf.float > 0.5f
        val rightNr = buf.float

        val ownVoice = if (buf.remaining() >= 4) buf.float else 0.5f
        return AcousticBody(
            amplification = ((leftAmp + rightAmp) / 2f).coerceIn(-1f, 1f),
            balance = (rightAmp - leftAmp).coerceIn(-1f, 1f),
            tone = ((leftTone + rightTone) / 2f).coerceIn(-1f, 1f),
            ambientNoiseReduction = ((leftNr + rightNr) / 2f).coerceIn(0f, 1f),
            conversationBoost = leftConv || rightConv,
            ownVoiceAmplification = ownVoice.coerceIn(0f, 1f),
            leftBands = leftBands,
            rightBands = rightBands,
        )
    }

    private fun encodeAcousticBody(buf: ByteBuffer, body: AcousticBody, includeOwnVoice: Boolean) {
        val amp = body.amplification.coerceIn(-1f, 1f)
        val balOffset = body.balance.coerceIn(-1f, 1f) * 0.5f
        val leftAmp = (amp - balOffset).coerceIn(-1f, 1f)
        val rightAmp = (amp + balOffset).coerceIn(-1f, 1f)
        val tone = body.tone.coerceIn(-1f, 1f)
        val convBoost = if (body.conversationBoost) 1f else 0f
        val nr = body.ambientNoiseReduction.coerceIn(0f, 1f)

        buf.position(4)
        for (i in 0..7) buf.putFloat(body.leftBands.getOrElse(i) { 0f })
        buf.putFloat(leftAmp)
        buf.putFloat(tone)
        buf.putFloat(convBoost)
        buf.putFloat(nr)

        for (i in 0..7) buf.putFloat(body.rightBands.getOrElse(i) { 0f })
        buf.putFloat(rightAmp)
        buf.putFloat(tone)
        buf.putFloat(convBoost)
        buf.putFloat(nr)

        if (includeOwnVoice) {
            buf.putFloat(body.ownVoiceAmplification.coerceIn(0f, 1f))
        }
    }

    fun decodeTransparency(data: ByteArray): TransparencyConfig? {
        if (data.size < 100) return null
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val enabled = buf.getFloat(0) > 0.5f
        val body = decodeAcousticBody(buf)

        return TransparencyConfig(
            enabled = enabled,
            amplification = body.amplification,
            balance = body.balance,
            tone = body.tone,
            ambientNoiseReduction = body.ambientNoiseReduction,
            conversationBoost = body.conversationBoost,
            ownVoiceAmplification = body.ownVoiceAmplification,
            leftEq = body.leftBands,
            rightEq = body.rightBands,
            hasOwnVoice = data.size >= 104,
        )
    }

    fun encodeTransparency(config: TransparencyConfig, includeOwnVoice: Boolean = config.hasOwnVoice): ByteArray {
        val size = if (includeOwnVoice) 104 else 100
        val buf = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putFloat(0, if (config.enabled) 1f else 0f)
        encodeAcousticBody(
            buf = buf,
            body = AcousticBody(
                amplification = config.amplification,
                balance = config.balance,
                tone = config.tone,
                ambientNoiseReduction = config.ambientNoiseReduction,
                conversationBoost = config.conversationBoost,
                ownVoiceAmplification = config.ownVoiceAmplification,
                leftBands = config.leftEq,
                rightBands = config.rightEq,
            ),
            includeOwnVoice = includeOwnVoice,
        )
        return buf.array()
    }

    fun decodeHearingAid(data: ByteArray, currentEnabled: Boolean = true): HearingAidConfig? {
        if (data.size < 104) return null
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        // Skip 0x02 0x02 0x60/0x64 0x00 header (decodeAcousticBody starts at offset 4)
        val body = decodeAcousticBody(buf)

        return HearingAidConfig(
            enabled = currentEnabled,
            amplification = body.amplification,
            balance = body.balance,
            tone = body.tone,
            ambientNoiseReduction = body.ambientNoiseReduction,
            conversationBoost = body.conversationBoost,
            ownVoiceAmplification = body.ownVoiceAmplification,
            leftAudiogram = body.leftBands,
            rightAudiogram = body.rightBands,
        )
    }

    fun encodeHearingAid(config: HearingAidConfig, baseTemplate: ByteArray? = null): ByteArray {
        val raw = if (baseTemplate != null && baseTemplate.size >= 104) {
            baseTemplate.copyOf()
        } else {
            ByteArray(104).also {
                it[0] = 0x02
                it[1] = 0x02
                it[2] = 0x64
                it[3] = 0x00
            }
        }
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(2, 0x64)
        encodeAcousticBody(
            buf = buf,
            body = AcousticBody(
                amplification = config.amplification,
                balance = config.balance,
                tone = config.tone,
                ambientNoiseReduction = config.ambientNoiseReduction,
                conversationBoost = config.conversationBoost,
                ownVoiceAmplification = config.ownVoiceAmplification,
                leftBands = config.leftAudiogram,
                rightBands = config.rightAudiogram,
            ),
            includeOwnVoice = true,
        )
        return raw
    }

    fun encodeAttReadRequest(handle: Int): ByteArray =
        byteArrayOf(0x0A, (handle and 0xFF).toByte(), ((handle shr 8) and 0xFF).toByte())

    fun encodeAttWriteRequest(handle: Int, data: ByteArray): ByteArray =
        byteArrayOf(0x12, (handle and 0xFF).toByte(), ((handle shr 8) and 0xFF).toByte()) + data

    fun encodeAttHandleValueCfm(): ByteArray = byteArrayOf(0x1E)
}
