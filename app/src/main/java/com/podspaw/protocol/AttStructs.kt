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
    fun decodeTransparency(data: ByteArray): TransparencyConfig? {
        if (data.size < 100) return null
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val enabled = buf.float > 0.5f
        val leftEq = List(8) { buf.float }
        val leftAmp = buf.float
        val leftTone = buf.float
        val leftConv = buf.float > 0.5f
        val leftNr = buf.float

        val rightEq = List(8) { buf.float }
        val rightAmp = buf.float
        val rightTone = buf.float
        val rightConv = buf.float > 0.5f
        val rightNr = buf.float

        val ownVoice = if (buf.remaining() >= 4) buf.float else 0.5f
        val amp = ((leftAmp + rightAmp) / 2f).coerceIn(0f, 1f)
        val balance = (((rightAmp - leftAmp) / 2f) + 0.5f).coerceIn(0f, 1f)

        return TransparencyConfig(
            enabled = enabled,
            amplification = amp,
            balance = balance,
            tone = ((leftTone + rightTone) / 2f).coerceIn(0f, 1f),
            ambientNoiseReduction = ((leftNr + rightNr) / 2f).coerceIn(0f, 1f),
            conversationBoost = leftConv || rightConv,
            ownVoiceAmplification = ownVoice.coerceIn(0f, 1f),
            leftEq = leftEq,
            rightEq = rightEq,
        )
    }

    fun encodeTransparency(config: TransparencyConfig, includeOwnVoice: Boolean = true): ByteArray {
        val size = if (includeOwnVoice) 104 else 100
        val buf = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        val balOffset = (config.balance - 0.5f) * 2f // -1..+1
        val leftAmp = (config.amplification - balOffset * 0.5f).coerceIn(0f, 1f)
        val rightAmp = (config.amplification + balOffset * 0.5f).coerceIn(0f, 1f)

        buf.putFloat(if (config.enabled) 1f else 0f)
        for (i in 0..7) buf.putFloat(config.leftEq.getOrElse(i) { 0f })
        buf.putFloat(leftAmp)
        buf.putFloat(config.tone.coerceIn(0f, 1f))
        buf.putFloat(if (config.conversationBoost) 1f else 0f)
        buf.putFloat(config.ambientNoiseReduction.coerceIn(0f, 1f))

        for (i in 0..7) buf.putFloat(config.rightEq.getOrElse(i) { 0f })
        buf.putFloat(rightAmp)
        buf.putFloat(config.tone.coerceIn(0f, 1f))
        buf.putFloat(if (config.conversationBoost) 1f else 0f)
        buf.putFloat(config.ambientNoiseReduction.coerceIn(0f, 1f))

        if (includeOwnVoice) {
            buf.putFloat(config.ownVoiceAmplification.coerceIn(0f, 1f))
        }
        return buf.array()
    }

    fun decodeHearingAid(data: ByteArray): HearingAidConfig? {
        if (data.size < 104) return null
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(4) // Skip 0x02 0x02 0x60/0x64 0x00 header
        val leftEq = List(8) { buf.float }
        val leftAmp = buf.float
        val leftTone = buf.float
        val leftConv = buf.float > 0.5f
        val leftNr = buf.float

        val rightEq = List(8) { buf.float }
        val rightAmp = buf.float
        val rightTone = buf.float
        val rightConv = buf.float > 0.5f
        val rightNr = buf.float

        val ownVoice = buf.float
        return HearingAidConfig(
            enabled = true,
            amplification = ((leftAmp + rightAmp) / 2f).coerceIn(0f, 1f),
            balance = (((rightAmp - leftAmp) / 2f) + 0.5f).coerceIn(0f, 1f),
            tone = ((leftTone + rightTone) / 2f).coerceIn(0f, 1f),
            ambientNoiseReduction = ((leftNr + rightNr) / 2f).coerceIn(0f, 1f),
            conversationBoost = leftConv || rightConv,
            ownVoiceAmplification = ownVoice.coerceIn(0f, 1f),
            leftAudiogram = leftEq,
            rightAudiogram = rightEq,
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
        val balOffset = (config.balance - 0.5f) * 2f
        val leftAmp = (config.amplification - balOffset * 0.5f).coerceIn(0f, 1f)
        val rightAmp = (config.amplification + balOffset * 0.5f).coerceIn(0f, 1f)

        for (i in 0..7) buf.putFloat(4 + i * 4, config.leftAudiogram.getOrElse(i) { 0f })
        buf.putFloat(36, leftAmp)
        buf.putFloat(40, config.tone.coerceIn(0f, 1f))
        buf.putFloat(44, if (config.conversationBoost) 1f else 0f)
        buf.putFloat(48, config.ambientNoiseReduction.coerceIn(0f, 1f))

        for (i in 0..7) buf.putFloat(52 + i * 4, config.rightAudiogram.getOrElse(i) { 0f })
        buf.putFloat(84, rightAmp)
        buf.putFloat(88, config.tone.coerceIn(0f, 1f))
        buf.putFloat(92, if (config.conversationBoost) 1f else 0f)
        buf.putFloat(96, config.ambientNoiseReduction.coerceIn(0f, 1f))

        buf.putFloat(100, config.ownVoiceAmplification.coerceIn(0f, 1f))
        return raw
    }

    fun encodeAttReadRequest(handle: Int): ByteArray =
        byteArrayOf(0x0A, handle.toByte(), 0x00)

    fun encodeAttWriteRequest(handle: Int, data: ByteArray): ByteArray =
        byteArrayOf(0x12, handle.toByte(), 0x00) + data
}
