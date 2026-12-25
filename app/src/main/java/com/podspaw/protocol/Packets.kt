package com.podspaw.protocol

/**
 * Apple AACP protocol opcodes & pure-Kotlin packet encoders/decoders.
 * Grounded in LibrePods's documented wire format (GPL-3.0).
 */
object AacpOpcodes {
    const val HEADER_BYTES: Byte = 0x04
    const val BATTERY_INFO: Byte = 0x04
    const val EAR_DETECTION: Byte = 0x06
    const val CONTROL_COMMAND: Byte = 0x09
    const val CONVERSATION_AWARENESS: Byte = 0x4B
    const val CUSTOM_EQ: Byte = 0x39
    const val HEAD_TRACKING: Byte = 0x17
    const val RENAME: Byte = 0x1E
}

enum class ControlCommandId(val code: Byte) {
    LISTENING_MODE(0x0D),
    MIC_MODE(0x01),
    PRESS_AND_HOLD_LEFT(0x16),
    PRESS_AND_HOLD_RIGHT(0x17),
    PRESS_SPEED(0x18),
    PRESS_AND_HOLD_DURATION(0x19),
    ANC_ONE_BUD(0x1B),
    VOLUME_SWIPE(0x25),
    SWIPE_SPEED(0x26),
    PERSONALIZED_VOLUME(0x26),
    CONVERSATION_AWARENESS_CONFIG(0x28),
    ADAPTIVE_AUDIO_STRENGTH(0x2E),
    ALLOW_OFF_LISTENING_MODE(0x34),
    LOUD_SOUND_REDUCTION(0x37),
    SLEEP_DETECTION(0x38),
    CALL_CONTROLS(0x2B),
    CAMERA_CONTROL(0x33),
}

enum class ListeningMode(val code: Byte) {
    OFF(0x01),
    ANC(0x02),
    TRANSPARENCY(0x03),
    ADAPTIVE(0x04);

    fun next(allowOff: Boolean = true): ListeningMode {
        val cycle = if (allowOff) {
            listOf(OFF, TRANSPARENCY, ADAPTIVE, ANC)
        } else {
            listOf(TRANSPARENCY, ADAPTIVE, ANC)
        }
        val idx = cycle.indexOf(this)
        return cycle[(idx + 1) % cycle.size]
    }

    companion object {
        fun fromCode(code: Byte): ListeningMode =
            entries.find { it.code == code } ?: OFF
    }
}

enum class BatteryComponent(val code: Byte) {
    LEFT(0x04),
    RIGHT(0x02),
    CASE(0x08);

    companion object {
        fun fromCode(code: Byte): BatteryComponent? = entries.find { it.code == code }
    }
}

enum class BatteryStatus(val code: Byte) {
    CHARGING(0x01),
    NOT_CHARGING(0x02),
    DISCONNECTED(0x04);

    companion object {
        fun fromCode(code: Byte): BatteryStatus = entries.find { it.code == code } ?: NOT_CHARGING
    }
}

data class BatteryReading(
    val component: BatteryComponent,
    val level: Int,
    val status: BatteryStatus,
) {
    val isAvailable: Boolean get() = status != BatteryStatus.DISCONNECTED && level in 0..100
    val isCharging: Boolean get() = status == BatteryStatus.CHARGING
}

data class EarDetectionState(
    val leftInEar: Boolean = false,
    val rightInEar: Boolean = false,
    val leftInCase: Boolean = false,
    val rightInCase: Boolean = false,
)

data class HardwareCustomEq(
    val enabled: Boolean = false,
    val low: Int = 50,
    val mid: Int = 50,
    val high: Int = 50,
) {
    init {
        require(low in 0..100) { "low must be in 0..100, got $low" }
        require(mid in 0..100) { "mid must be in 0..100, got $mid" }
        require(high in 0..100) { "high must be in 0..100, got $high" }
    }

    fun toPacket(): ByteArray = byteArrayOf(
        AacpOpcodes.CUSTOM_EQ, 0x00,
        0x05, 0x00,
        0x01, if (enabled) 0x02 else 0x01,
        low.toByte(), mid.toByte(), high.toByte(),
    )

    companion object {
        fun fromPacket(data: ByteArray): HardwareCustomEq? {
            if (data.size < 9 || data[0] != AacpOpcodes.CUSTOM_EQ) return null
            return HardwareCustomEq(
                enabled = data[5].toInt() == 2,
                low = (data[6].toInt() and 0xFF).coerceIn(0, 100),
                mid = (data[7].toInt() and 0xFF).coerceIn(0, 100),
                high = (data[8].toInt() and 0xFF).coerceIn(0, 100),
            )
        }
    }
}

data class TransparencyConfig(
    val enabled: Boolean = false,
    val amplification: Float = 0.5f,
    val balance: Float = 0.5f,
    val tone: Float = 0.5f,
    val ambientNoiseReduction: Float = 0.2f,
    val conversationBoost: Boolean = false,
)

data class HearingAidConfig(
    val enabled: Boolean = false,
    val ownVoiceAmplification: Float = 0.5f,
    val mediaAssist: Boolean = true,
    val leftAudiogram: List<Float> = List(8) { 0f },
    val rightAudiogram: List<Float> = List(8) { 0f },
)

object AacpPacketCodec {
    private val CONTROL_HEADER = byteArrayOf(0x04, 0x00, 0x04, 0x00, AacpOpcodes.CONTROL_COMMAND, 0x00)

    fun encodeControlCommand(id: ControlCommandId, value: ByteArray): ByteArray {
        val out = ByteArray(CONTROL_HEADER.size + 1 + 4)
        System.arraycopy(CONTROL_HEADER, 0, out, 0, CONTROL_HEADER.size)
        out[6] = id.code
        for (i in 0 until minOf(value.size, 4)) {
            out[7 + i] = value[i]
        }
        return out
    }

    fun encodeListeningMode(mode: ListeningMode): ByteArray =
        encodeControlCommand(ControlCommandId.LISTENING_MODE, byteArrayOf(mode.code))

    fun encodeConversationalAwareness(enabled: Boolean): ByteArray =
        encodeControlCommand(
            ControlCommandId.CONVERSATION_AWARENESS_CONFIG,
            byteArrayOf(if (enabled) 0x01 else 0x02),
        )

    fun encodeAdaptiveStrength(strength: Int): ByteArray =
        encodeControlCommand(
            ControlCommandId.ADAPTIVE_AUDIO_STRENGTH,
            byteArrayOf(strength.coerceIn(0, 100).toByte()),
        )

    fun decodeBattery(payload: ByteArray): List<BatteryReading> {
        // Expected format after opcode header: [count, (component, 0x01, level, status, 0x01) * count]
        if (payload.size < 2) return emptyList()
        val count = (payload[0].toInt() and 0xFF).coerceAtMost(3)
        val result = ArrayList<BatteryReading>(count)
        var offset = 1
        repeat(count) {
            if (offset + 4 >= payload.size) return result
            val comp = BatteryComponent.fromCode(payload[offset])
            val level = payload[offset + 2].toInt() and 0xFF
            val status = BatteryStatus.fromCode(payload[offset + 3])
            if (comp != null) {
                result += BatteryReading(comp, level.coerceIn(0, 100), status)
            }
            offset += 5
        }
        return result
    }

    fun decodeEarDetection(payload: ByteArray): EarDetectionState? {
        if (payload.size < 2) return null
        val primary = payload[0].toInt() and 0xFF
        val secondary = payload[1].toInt() and 0xFF
        // 0x00 = in ear, 0x01 = out of ear, 0x02 = in case
        return EarDetectionState(
            leftInEar = primary == 0x00,
            rightInEar = secondary == 0x00,
            leftInCase = primary == 0x02,
            rightInCase = secondary == 0x02,
        )
    }

    fun decodeListeningMode(payload: ByteArray): ListeningMode? {
        if (payload.isEmpty()) return null
        return ListeningMode.fromCode(payload[0])
    }

    fun encodeRenamePacket(name: String): ByteArray {
        val bytes = name.trim().take(32).toByteArray(Charsets.UTF_8)
        val header = byteArrayOf(
            0x04, 0x00, 0x04, 0x00,
            AacpOpcodes.RENAME, 0x00, 0x01,
            bytes.size.toByte(),
        )
        return header + bytes
    }
}
