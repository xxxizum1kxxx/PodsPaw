package com.podspaw.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Apple Accessory Communication Protocol (AACP) wire opcodes and packet codecs.
 * Verified byte-for-byte against upstream LibrePods (`AACPManager.kt`, GPL-3.0).
 */
object AacpOpcodes {
    val HEADER: ByteArray = byteArrayOf(0x04, 0x00, 0x04, 0x00)
    const val HEADER_BYTE_0: Byte = 0x04

    const val BATTERY_INFO: Byte = 0x04
    const val EAR_DETECTION: Byte = 0x06
    const val CONTROL_COMMAND: Byte = 0x09
    const val AUDIO_SOURCE_2: Byte = 0x0C
    const val AUDIO_SOURCE: Byte = 0x0E
    const val REQUEST_NOTIFICATIONS: Byte = 0x0F
    const val SMART_ROUTING: Byte = 0x10
    const val SMART_ROUTING_RESP: Byte = 0x11
    const val SEND_CONNECTED_MAC: Byte = 0x14
    const val HEAD_TRACKING: Byte = 0x17
    const val STEM_PRESS: Byte = 0x19
    const val RENAME: Byte = 0x1A
    const val INFORMATION: Byte = 0x1D
    const val CONNECTED_DEVICES: Byte = 0x2E
    const val PROXIMITY_KEYS_REQ: Byte = 0x30
    const val PROXIMITY_KEYS_RSP: Byte = 0x31
    const val CONVERSATION_AWARENESS: Byte = 0x4B
    const val SET_FEATURE_FLAGS: Byte = 0x4D
    const val HEADPHONE_ACCOMMODATION: Byte = 0x53
    const val CUSTOM_EQ: Byte = 0x63
}

enum class AudioSourceType(val code: Byte) {
    NONE(0x00),
    CALL(0x01),
    MEDIA(0x02);

    companion object {
        fun fromCode(code: Byte): AudioSourceType? = entries.find { it.code == code }
    }
}

data class HeadphoneAccommodationState(
    val phoneEnabled: Boolean,
    val mediaEnabled: Boolean,
    val eq: FloatArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HeadphoneAccommodationState) return false
        return phoneEnabled == other.phoneEnabled &&
            mediaEnabled == other.mediaEnabled &&
            eq.contentEquals(other.eq)
    }

    override fun hashCode(): Int {
        var result = phoneEnabled.hashCode()
        result = 31 * result + mediaEnabled.hashCode()
        result = 31 * result + eq.contentHashCode()
        return result
    }
}

enum class ControlCommandId(val code: Byte) {
    MIC_MODE(0x01),
    BUTTON_SEND_MODE(0x05),
    OWNS_CONNECTION(0x06),
    EAR_DETECTION_CONFIG(0x0A),
    LISTENING_MODE(0x0D),
    VOICE_TRIGGER(0x12),
    SINGLE_CLICK_MODE(0x14),
    DOUBLE_CLICK_MODE(0x15),
    CLICK_HOLD_MODE(0x16),
    DOUBLE_CLICK_INTERVAL(0x17),
    CLICK_HOLD_INTERVAL(0x18),
    LISTENING_MODE_CONFIGS(0x1A),
    ONE_BUD_ANC_MODE(0x1B),
    CROWN_ROTATION_DIRECTION(0x1C),
    AUTO_ANSWER_MODE(0x1E),
    CHIME_VOLUME(0x1F),
    AUTOMATIC_CONNECTION_CONFIG(0x20),
    VOLUME_SWIPE_INTERVAL(0x23),
    CALL_MANAGEMENT_CONFIG(0x24),
    VOLUME_SWIPE_MODE(0x25),
    ADAPTIVE_VOLUME_CONFIG(0x26),
    SOFTWARE_MUTE_CONFIG(0x27),
    CONVERSATION_DETECT_CONFIG(0x28),
    SSL(0x29),
    HEARING_AID(0x2C),
    AUTO_ANC_STRENGTH(0x2E),
    HPS_GAIN_SWIPE(0x2F),
    HRM_STATE(0x30),
    IN_CASE_TONE_CONFIG(0x31),
    SIRI_MULTITONE_CONFIG(0x32),
    HEARING_ASSIST_CONFIG(0x33),
    ALLOW_OFF_OPTION(0x34),
    SLEEP_DETECTION_CONFIG(0x35),
    ALLOW_AUTO_CONNECT(0x36),
    PPE_TOGGLE_CONFIG(0x37),
    PPE_CAP_LEVEL_CONFIG(0x38),
    STEM_CONFIG(0x39),
    DYNAMIC_END_OF_CHARGE(0x3B);

    companion object {
        fun fromCode(code: Byte): ControlCommandId? = entries.find { it.code == code }
    }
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
        fun fromCodeOrNull(code: Byte): ListeningMode? =
            entries.find { it.code == code }

        fun fromCode(code: Byte): ListeningMode =
            fromCodeOrNull(code) ?: OFF
    }
}

enum class BatteryComponent(val code: Byte) {
    HEADSET(0x01),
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
    DISCONNECTED(0x04),
    OPTIMIZED_CHARGING(0x05);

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
    val isCharging: Boolean get() = status == BatteryStatus.CHARGING || status == BatteryStatus.OPTIMIZED_CHARGING
    val isOptimizedCharging: Boolean get() = status == BatteryStatus.OPTIMIZED_CHARGING
}

data class EarDetectionState(
    val leftInEar: Boolean = false,
    val rightInEar: Boolean = false,
    val leftInCase: Boolean = false,
    val rightInCase: Boolean = false,
)

data class AirPodsDeviceInfo(
    val name: String = "",
    val modelNumber: String = "",
    val manufacturer: String = "",
    val serialNumber: String = "",
    val version1: String = "",
    val version2: String = "",
    val hardwareRevision: String = "",
    val updaterIdentifier: String = "",
    val leftSerialNumber: String = "",
    val rightSerialNumber: String = "",
    val version3: String = "",
)

data class ConnectedPeerDevice(
    val mac: String,
    val info1: Byte,
    val info2: Byte,
    val type: String? = null,
)

enum class ProximityKeyType(val code: Byte) {
    IRK(0x01),
    ENC_KEY(0x04);

    companion object {
        fun fromCode(code: Byte): ProximityKeyType? = entries.find { it.code == code }
    }
}

enum class StemPressType(val code: Byte) {
    SINGLE_PRESS(0x05),
    DOUBLE_PRESS(0x06),
    TRIPLE_PRESS(0x07),
    LONG_PRESS(0x08);

    companion object {
        fun fromCode(code: Byte): StemPressType? = entries.find { it.code == code }
    }
}

enum class StemPressBudType(val code: Byte) {
    LEFT(0x01),
    RIGHT(0x02);

    companion object {
        fun fromCode(code: Byte): StemPressBudType? = entries.find { it.code == code }
    }
}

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

    /** Returns the full framed AACP packet (`04 00 04 00 63 00 05 00 01 <state> <low> <mid> <high>`). */
    fun toPacket(): ByteArray = AacpOpcodes.HEADER + byteArrayOf(
        AacpOpcodes.CUSTOM_EQ, 0x00,
        0x05, 0x00,
        0x01, if (enabled) 0x02 else 0x01,
        low.toByte(), mid.toByte(), high.toByte(),
    )

    companion object {
        fun fromPacket(data: ByteArray): HardwareCustomEq? {
            // Accept both full framed packets (starting with 04 00 04 00) and opcode-relative slices.
            val start = if (data.size >= 13 &&
                data[0] == 0x04.toByte() && data[1] == 0x00.toByte() &&
                data[2] == 0x04.toByte() && data[3] == 0x00.toByte()
            ) {
                4
            } else {
                0
            }
            if (data.size - start < 9 || data[start] != AacpOpcodes.CUSTOM_EQ) return null
            return HardwareCustomEq(
                enabled = (data[start + 5].toInt() and 0xFF) == 2,
                low = (data[start + 6].toInt() and 0xFF).coerceIn(0, 100),
                mid = (data[start + 7].toInt() and 0xFF).coerceIn(0, 100),
                high = (data[start + 8].toInt() and 0xFF).coerceIn(0, 100),
            )
        }
    }
}

data class TransparencyConfig(
    val enabled: Boolean = false,
    val amplification: Float = 0f,
    val balance: Float = 0f,
    val tone: Float = 0f,
    val ambientNoiseReduction: Float = 0.2f,
    val conversationBoost: Boolean = false,
    val ownVoiceAmplification: Float = 0.5f,
    val leftEq: List<Float> = List(8) { 0f },
    val rightEq: List<Float> = List(8) { 0f },
    val hasOwnVoice: Boolean = true,
)

data class HearingAidConfig(
    val enabled: Boolean = false,
    val amplification: Float = 0f,
    val balance: Float = 0f,
    val tone: Float = 0f,
    val ambientNoiseReduction: Float = 0.2f,
    val conversationBoost: Boolean = false,
    val ownVoiceAmplification: Float = 0.5f,
    val mediaAssist: Boolean = true,
    val phoneAssist: Boolean = true,
    val leftAudiogram: List<Float> = List(8) { 0f },
    val rightAudiogram: List<Float> = List(8) { 0f },
)

data class ControlCommandMessage(
    val identifier: ControlCommandId,
    val rawId: Byte,
    val value: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ControlCommandMessage) return false
        return identifier == other.identifier && rawId == other.rawId && value.contentEquals(other.value)
    }

    override fun hashCode(): Int =
        (identifier.hashCode() * 31 + rawId.toInt()) * 31 + value.contentHashCode()
}

object AacpPacketCodec {
    fun handshakePacket(): ByteArray = byteArrayOf(
        0x00, 0x00, 0x04, 0x00, 0x01, 0x00, 0x02, 0x00,
        0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
    )

    fun setFeatureFlagsPacket(flagsByte: Byte = 0xD7.toByte()): ByteArray =
        AacpOpcodes.HEADER + byteArrayOf(
            AacpOpcodes.SET_FEATURE_FLAGS, 0x00,
            flagsByte, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        )

    fun requestNotificationsPacket(): ByteArray =
        AacpOpcodes.HEADER + byteArrayOf(
            AacpOpcodes.REQUEST_NOTIFICATIONS, 0x00,
            0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
        )

    fun requestProximityKeysPacket(mask: Byte = 0x05): ByteArray =
        AacpOpcodes.HEADER + byteArrayOf(
            AacpOpcodes.PROXIMITY_KEYS_REQ, 0x00,
            mask, 0x00,
        )

    /** Matches LibrePods `AACPManager.sendSomePacketIDontKnowWhatItIs()` (`0x29`) enabling EQ writes. */
    fun enableEqCapabilityPacket(): ByteArray =
        AacpOpcodes.HEADER + byteArrayOf(
            0x29, 0x00,
            0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
            0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
        )

    fun encodeOwnsConnection(owns: Boolean): ByteArray =
        encodeControlCommand(ControlCommandId.OWNS_CONNECTION, byteArrayOf(if (owns) 0x01 else 0x00))

    fun startHeadTrackingPacket(): ByteArray = AacpOpcodes.HEADER + byteArrayOf(
        AacpOpcodes.HEAD_TRACKING, 0x00,
        0x00, 0x00, 0x10, 0x00, 0x10, 0x00, 0x08, 0xA1.toByte(),
        0x02, 0x42, 0x0B, 0x08, 0x0E, 0x10, 0x02, 0x1A,
        0x05, 0x01, 0x40, 0x9C.toByte(), 0x00, 0x00,
    )

    fun stopHeadTrackingPacket(): ByteArray = AacpOpcodes.HEADER + byteArrayOf(
        AacpOpcodes.HEAD_TRACKING, 0x00,
        0x00, 0x00, 0x10, 0x00, 0x11, 0x00, 0x08, 0x7E,
        0x10, 0x02, 0x42, 0x0B, 0x08, 0x4E, 0x10, 0x02,
        0x1A, 0x05, 0x01, 0x00, 0x00, 0x00, 0x00,
    )

    /** Matches LibrePods `AACPManager.createAlternateStartHeadTrackingPacket()` (default on Pro 2/3). */
    fun alternateStartHeadTrackingPacket(): ByteArray = AacpOpcodes.HEADER + byteArrayOf(
        AacpOpcodes.HEAD_TRACKING, 0x00,
        0x00, 0x00, 0x10, 0x00, 0x0F, 0x00, 0x08, 0x73,
        0x42, 0x0B, 0x08, 0x10, 0x10, 0x02, 0x1A, 0x05,
        0x01, 0x40, 0x9C.toByte(), 0x00, 0x00,
    )

    /** Matches LibrePods `AACPManager.createAlternateStopHeadTrackingPacket()`. */
    fun alternateStopHeadTrackingPacket(): ByteArray = AacpOpcodes.HEADER + byteArrayOf(
        AacpOpcodes.HEAD_TRACKING, 0x00,
        0x00, 0x00, 0x10, 0x00, 0x0F, 0x00, 0x08, 0x75,
        0x42, 0x0B, 0x08, 0x10, 0x10, 0x02, 0x1A, 0x05,
        0x01, 0x00, 0x00, 0x00, 0x00,
    )

    /** Matches LibrePods `isHeadTrackingData`: checks opcode `0x17` sensor frame header & min size. */
    fun isHeadTrackingSensorFrame(frame: ByteArray): Boolean =
        frame.size >= 70 &&
            frame[4] == AacpOpcodes.HEAD_TRACKING &&
            frame[6] == 0x00.toByte() &&
            frame[7] == 0x00.toByte() &&
            frame[8] == 0x10.toByte() &&
            frame[9] == 0x00.toByte() &&
            (frame[10] == 0x44.toByte() || frame[10] == 0x45.toByte()) &&
            frame[11] == 0x00.toByte()

    fun encodeControlCommand(id: ControlCommandId, value: ByteArray): ByteArray {
        val out = ByteArray(AacpOpcodes.HEADER.size + 7)
        System.arraycopy(AacpOpcodes.HEADER, 0, out, 0, 4)
        out[4] = AacpOpcodes.CONTROL_COMMAND
        out[5] = 0x00
        out[6] = id.code
        for (i in 0 until minOf(value.size, 4)) {
            out[7 + i] = value[i]
        }
        return out
    }

    fun encodeControlToggle(id: ControlCommandId, enabled: Boolean): ByteArray =
        encodeControlCommand(id, byteArrayOf(if (enabled) 0x01 else 0x02))

    fun encodeControlByte(id: ControlCommandId, value: Int): ByteArray =
        encodeControlCommand(id, byteArrayOf(value.toByte()))

    fun encodeListeningMode(mode: ListeningMode): ByteArray =
        encodeControlCommand(ControlCommandId.LISTENING_MODE, byteArrayOf(mode.code))

    fun encodeListeningModeConfigMask(mask: Int): ByteArray =
        encodeControlCommand(ControlCommandId.LISTENING_MODE_CONFIGS, byteArrayOf((mask and 0x0F).toByte()))

    fun encodeConversationalAwareness(enabled: Boolean): ByteArray =
        encodeControlToggle(ControlCommandId.CONVERSATION_DETECT_CONFIG, enabled)

    fun encodePersonalizedVolume(enabled: Boolean): ByteArray =
        encodeControlToggle(ControlCommandId.ADAPTIVE_VOLUME_CONFIG, enabled)

    /** `0x2E`: UI slider 0..100 maps inverted to wire byte `100 - strength` (matches LibrePods). */
    fun encodeAdaptiveStrength(strength: Int): ByteArray =
        encodeControlCommand(
            ControlCommandId.AUTO_ANC_STRENGTH,
            byteArrayOf((100 - strength.coerceIn(0, 100)).toByte()),
        )

    fun decodeAdaptiveStrength(wireByte: Byte): Int =
        (100 - (wireByte.toInt() and 0xFF)).coerceIn(0, 100)

    fun encodeAllowOffOption(allowed: Boolean): ByteArray =
        encodeControlToggle(ControlCommandId.ALLOW_OFF_OPTION, allowed)

    fun encodeLoudSoundReduction(enabled: Boolean): ByteArray =
        encodeControlToggle(ControlCommandId.PPE_TOGGLE_CONFIG, enabled)

    fun encodeSleepDetection(enabled: Boolean): ByteArray =
        encodeControlToggle(ControlCommandId.SLEEP_DETECTION_CONFIG, enabled)

    fun encodeEarDetectionConfig(enabled: Boolean): ByteArray =
        encodeControlToggle(ControlCommandId.EAR_DETECTION_CONFIG, enabled)

    fun encodeOneBudAnc(enabled: Boolean): ByteArray =
        encodeControlToggle(ControlCommandId.ONE_BUD_ANC_MODE, enabled)

    fun encodeVolumeSwipe(enabled: Boolean): ByteArray =
        encodeControlToggle(ControlCommandId.VOLUME_SWIPE_MODE, enabled)

    /** `0x23`: `1` = Default, `2` = Longer, `3` = Longest (matches LibrePods `AccessibilitySettingsScreen`). */
    fun encodeVolumeSwipeInterval(speed: Int): ByteArray =
        encodeControlByte(ControlCommandId.VOLUME_SWIPE_INTERVAL, speed.coerceIn(1, 3))

    /** `0x1F`: Chime volume 0..100 plus trailing `0x50` (matches LibrePods `AccessibilitySettingsScreen`). */
    fun encodeChimeVolume(level: Int): ByteArray =
        encodeControlCommand(
            ControlCommandId.CHIME_VOLUME,
            byteArrayOf(level.coerceIn(0, 100).toByte(), 0x50),
        )

    /** `0x2C`: `[0x01 (enrolled), 0x01 (enabled) | 0x02 (disabled)]` (matches LibrePods `HearingAidScreen`). */
    fun encodeHearingAidToggle(enabled: Boolean): ByteArray =
        encodeControlCommand(ControlCommandId.HEARING_AID, byteArrayOf(0x01, if (enabled) 0x01 else 0x02))

    /** `0x33`: `0x01` = enabled, `0x02` = disabled (paired with `HEARING_AID 0x2C`). */
    fun encodeHearingAssistConfig(enabled: Boolean): ByteArray =
        encodeControlToggle(ControlCommandId.HEARING_ASSIST_CONFIG, enabled)

    /** `0x01`: Automatic = 0x00, Always Right = 0x01, Always Left = 0x02 (matches LibrePods). */
    fun encodeMicMode(mode: Int): ByteArray =
        encodeControlByte(ControlCommandId.MIC_MODE, mode.coerceIn(0, 2))

    fun encodeClickHoldMode(mode: Int): ByteArray =
        encodeControlByte(ControlCommandId.CLICK_HOLD_MODE, mode.coerceIn(1, 5))

    /** `0x16`: first byte = right bud, second byte = left bud (`0x01` = noise control, `0x05` = assistant). */
    fun encodeClickHoldMode(rightMode: Int, leftMode: Int): ByteArray =
        encodeControlCommand(
            ControlCommandId.CLICK_HOLD_MODE,
            byteArrayOf(rightMode.coerceIn(1, 5).toByte(), leftMode.coerceIn(1, 5).toByte()),
        )

    fun encodeClickHoldInterval(duration: Int): ByteArray =
        encodeControlByte(ControlCommandId.CLICK_HOLD_INTERVAL, duration.coerceIn(0, 2))

    fun encodeDoubleClickInterval(speed: Int): ByteArray =
        encodeControlByte(ControlCommandId.DOUBLE_CLICK_INTERVAL, speed.coerceIn(0, 2))

    /** `0x1C`: `0x01` = reversed, `0x02` = default (matches LibrePods `control_commands.md`). */
    fun encodeCrownRotation(reversed: Boolean): ByteArray =
        encodeControlByte(ControlCommandId.CROWN_ROTATION_DIRECTION, if (reversed) 0x01 else 0x02)

    /** `0x24`: 2 bytes (`00 03` default, `00 02` flipped) matching LibrePods `AppNavGraph.kt:245`. */
    fun encodeCallManagement(flipped: Boolean): ByteArray =
        encodeControlCommand(
            ControlCommandId.CALL_MANAGEMENT_CONFIG,
            if (flipped) byteArrayOf(0x00, 0x02) else byteArrayOf(0x00, 0x03),
        )

    fun encodeCallManagement(answerMode: Int, muteMode: Int, endMode: Int): ByteArray =
        encodeCallManagement(flipped = muteMode == 1)

    fun encodeStemConfig(
        singleCustomized: Boolean = false,
        doubleCustomized: Boolean = false,
        tripleCustomized: Boolean = false,
        longCustomized: Boolean = false,
    ): ByteArray {
        val value = (if (singleCustomized) 0x01 else 0) or
            (if (doubleCustomized) 0x02 else 0) or
            (if (tripleCustomized) 0x04 else 0) or
            (if (longCustomized) 0x08 else 0)
        return encodeControlByte(ControlCommandId.STEM_CONFIG, value)
    }

    /**
     * Wire format matches LibrePods `AACPManager.createRenamePacket` & `linux/airpods_packets.h`:
     * `04 00 04 00 1A 00 01 <byteLen> 00 <utf8NameBytes>`.
     */
    fun encodeRenamePacket(name: String): ByteArray {
        val rawUtf8 = name.trim().toByteArray(Charsets.UTF_8)
        val bytes = if (rawUtf8.size <= 32) {
            rawUtf8
        } else {
            // Avoid splitting a multi-byte UTF-8 sequence when truncating to 32 bytes.
            var end = 32
            while (end > 0 && (rawUtf8[end].toInt() and 0xC0) == 0x80) end--
            rawUtf8.copyOf(end)
        }
        return AacpOpcodes.HEADER + byteArrayOf(
            AacpOpcodes.RENAME, 0x00, 0x01, bytes.size.toByte(), 0x00,
        ) + bytes
    }

    fun encodeHeadphoneAccommodation(eq: FloatArray, phoneEnabled: Boolean, mediaEnabled: Boolean): ByteArray {
        require(eq.size == 8) { "EQ must have 8 floats" }
        val header = AacpOpcodes.HEADER + byteArrayOf(
            AacpOpcodes.HEADPHONE_ACCOMMODATION, 0x00,
            0x84.toByte(), 0x00,
            0x02, 0x02,
            if (phoneEnabled) 0x01 else 0x02,
            if (mediaEnabled) 0x01 else 0x02,
        )
        val buffer = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN)
        repeat(4) {
            for (v in eq) buffer.putFloat(v)
        }
        return header + buffer.array()
    }

    fun decodeControlCommand(frame: ByteArray): ControlCommandMessage? {
        var offset = 0
        while (frame.size - offset >= 4 &&
            frame[offset] == 0x04.toByte() &&
            frame[offset + 1] == 0x00.toByte() &&
            frame[offset + 2] == 0x04.toByte() &&
            frame[offset + 3] == 0x00.toByte()
        ) {
            offset += 4
        }
        if (frame.size - offset < 7 || frame[offset] != AacpOpcodes.CONTROL_COMMAND) return null
        val rawId = frame[offset + 2]
        val id = ControlCommandId.fromCode(rawId) ?: return null
        val value = frame.copyOfRange(offset + 3, minOf(frame.size, offset + 7))
        val trimmed = value.dropLastWhile { it == 0x00.toByte() }.toByteArray()
        return ControlCommandMessage(id, rawId, if (trimmed.isEmpty()) byteArrayOf(0x00) else trimmed)
    }

    fun decodeBattery(payload: ByteArray): List<BatteryReading> {
        if (payload.size < 2) return emptyList()
        val count = (payload[0].toInt() and 0xFF).coerceIn(0, 4)
        val result = ArrayList<BatteryReading>(count)
        var offset = 1
        repeat(count) {
            if (offset + 4 >= payload.size) return result
            val comp = BatteryComponent.fromCode(payload[offset])
            val level = payload[offset + 2].toInt() and 0xFF
            val status = BatteryStatus.fromCode(payload[offset + 3])
            if (comp != null && level <= 100) {
                result += BatteryReading(comp, level, status)
            }
            offset += 5
        }
        return result
    }

    fun decodeEarDetection(payload: ByteArray): EarDetectionState? {
        if (payload.size < 2) return null
        val primary = payload[0].toInt() and 0xFF
        val secondary = payload[1].toInt() and 0xFF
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

    fun decodeInformationPacket(frame: ByteArray): AirPodsDeviceInfo? {
        val start = if (frame.size > 6 && frame[4] == AacpOpcodes.INFORMATION) 6 else 0
        if (start >= frame.size) return null
        val data = frame.copyOfRange(start, frame.size)
        var idx = 0
        while (idx < data.size && data[idx] != 0x00.toByte()) idx++
        val strings = mutableListOf<String>()
        while (idx < data.size) {
            while (idx < data.size && data[idx] == 0x00.toByte()) idx++
            if (idx >= data.size) break
            val s = idx
            while (idx < data.size && data[idx] != 0x00.toByte()) idx++
            val token = data.copyOfRange(s, idx).decodeToString()
            if (token.isNotEmpty()) strings += token
        }
        if (strings.size <= 1) return null
        // Upstream AACPManager skips the leading token/prefix before AirPods name.
        strings.removeAt(0)
        return AirPodsDeviceInfo(
            name = strings.getOrElse(0) { "" },
            modelNumber = strings.getOrElse(1) { "" },
            manufacturer = strings.getOrElse(2) { "" },
            serialNumber = strings.getOrElse(3) { "" },
            version1 = strings.getOrElse(4) { "" },
            version2 = strings.getOrElse(5) { "" },
            hardwareRevision = strings.getOrElse(6) { "" },
            updaterIdentifier = strings.getOrElse(7) { "" },
            leftSerialNumber = strings.getOrElse(8) { "" },
            rightSerialNumber = strings.getOrElse(9) { "" },
            version3 = strings.getOrElse(10) { "" },
        )
    }

    fun decodeProximityKeysResponse(frame: ByteArray): Map<ProximityKeyType, ByteArray> {
        if (frame.size < 7 || frame[4] != AacpOpcodes.PROXIMITY_KEYS_RSP) return emptyMap()
        val count = frame[6].toInt() and 0xFF
        val out = LinkedHashMap<ProximityKeyType, ByteArray>()
        var offset = 7
        repeat(count) {
            if (offset + 3 >= frame.size) return out
            val typeByte = frame[offset]
            val len = frame[offset + 2].toInt() and 0xFF
            offset += 4
            if (offset + len > frame.size) return out
            val key = frame.copyOfRange(offset, offset + len)
            ProximityKeyType.fromCode(typeByte)?.let { out[it] = key }
            offset += len
        }
        return out
    }

    fun decodeConnectedDevices(frame: ByteArray): List<ConnectedPeerDevice> {
        if (frame.size < 9 || frame[4] != AacpOpcodes.CONNECTED_DEVICES) return emptyList()
        val count = (frame[8].toInt() and 0xFF).coerceAtMost(8)
        val out = ArrayList<ConnectedPeerDevice>(count)
        var offset = 9
        repeat(count) {
            if (offset + 8 > frame.size) return out
            val mac = frame.copyOfRange(offset, offset + 6).joinToString(":") { "%02X".format(it) }
            out += ConnectedPeerDevice(mac, frame[offset + 6], frame[offset + 7])
            offset += 8
        }
        return out
    }

    fun decodeStemPress(frame: ByteArray): Pair<StemPressType, StemPressBudType>? {
        if (frame.size < 8 || frame[4] != AacpOpcodes.STEM_PRESS) return null
        val type = StemPressType.fromCode(frame[6]) ?: return null
        val bud = StemPressBudType.fromCode(frame[7]) ?: return null
        return type to bud
    }

    /** Matches LibrePods `ConversationAwarenessNotification`: `04 00 04 00 4B 00 02 00 ?? <status>`. */
    fun decodeConversationAwareness(frame: ByteArray): Byte? {
        if (frame.size != 10 ||
            frame[4] != AacpOpcodes.CONVERSATION_AWARENESS ||
            frame[5] != 0x00.toByte() ||
            frame[6] != 0x02.toByte() ||
            frame[7] != 0x00.toByte()
        ) {
            return null
        }
        return frame[9]
    }

    /** Matches LibrePods `AACPManager.parseAudioSourceResponse`: MAC reversed at 6..11, type at 12. */
    fun decodeAudioSource(frame: ByteArray): Pair<String, AudioSourceType>? {
        if (frame.size < 13 || frame[4] != AacpOpcodes.AUDIO_SOURCE) return null
        val mac = frame.copyOfRange(6, 12).reversedArray().joinToString(":") { "%02X".format(it) }
        val type = AudioSourceType.fromCode(frame[12]) ?: return null
        return mac to type
    }

    /** Matches LibrePods `AACPManager` `HEADPHONE_ACCOMMODATION` (`0x53`, 140 bytes, id `0x84`). */
    fun decodeHeadphoneAccommodation(frame: ByteArray): HeadphoneAccommodationState? {
        if (frame.size != 140 || frame[4] != AacpOpcodes.HEADPHONE_ACCOMMODATION || frame[6] != 0x84.toByte()) {
            return null
        }
        val buf = ByteBuffer.wrap(frame, 12, 32).order(ByteOrder.LITTLE_ENDIAN)
        val eq = FloatArray(8) { buf.float }
        // Matches encodeHeadphoneAccommodation / sendPhoneMediaEQ byte layout: [10]=phone, [11]=media
        return HeadphoneAccommodationState(
            phoneEnabled = frame[10] == 0x01.toByte(),
            mediaEnabled = frame[11] == 0x01.toByte(),
            eq = eq,
        )
    }

    /** Extracts peer MAC & best-effort device type from `SMART_ROUTING_RESP` (`0x11`). */
    fun decodeSmartRoutingPeerType(frame: ByteArray): Pair<String, String>? {
        if (frame.size < 12 || frame[4] != AacpOpcodes.SMART_ROUTING_RESP) return null
        val sender = frame.copyOfRange(6, 12).reversedArray().joinToString(":") { "%02X".format(it) }
        val text = frame.decodeToString()
        val type = when {
            "iPad" in text -> "iPad"
            "Mac" in text -> "Mac"
            "iPhone" in text -> "iPhone"
            "Linux" in text -> "Linux"
            "Android" in text -> "Android"
            else -> return null
        }
        return sender to type
    }
}
