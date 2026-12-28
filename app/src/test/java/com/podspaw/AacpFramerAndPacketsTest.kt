package com.podspaw

import com.podspaw.protocol.AacpOpcodes
import com.podspaw.protocol.AacpPacketCodec
import com.podspaw.protocol.AacpStreamFramer
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.ControlCommandId
import com.podspaw.protocol.HardwareCustomEq
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.ProximityKeyType
import com.podspaw.protocol.StemPressBudType
import com.podspaw.protocol.StemPressType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Byte-for-byte AACP framing & codec parity tests anchored against `.ref/librepods` `AACPManager.kt`.
 */
class AacpFramerAndPacketsTest {

    @Test
    fun opcodesMatchLibrePodsByteForByte() {
        assertArrayEquals(byteArrayOf(0x04, 0x00, 0x04, 0x00), AacpOpcodes.HEADER)
        assertEquals(0x04.toByte(), AacpOpcodes.BATTERY_INFO)
        assertEquals(0x06.toByte(), AacpOpcodes.EAR_DETECTION)
        assertEquals(0x09.toByte(), AacpOpcodes.CONTROL_COMMAND)
        assertEquals(0x0F.toByte(), AacpOpcodes.REQUEST_NOTIFICATIONS)
        assertEquals(0x17.toByte(), AacpOpcodes.HEAD_TRACKING)
        assertEquals(0x19.toByte(), AacpOpcodes.STEM_PRESS)
        assertEquals(0x1A.toByte(), AacpOpcodes.RENAME)
        assertEquals(0x1D.toByte(), AacpOpcodes.INFORMATION)
        assertEquals(0x30.toByte(), AacpOpcodes.PROXIMITY_KEYS_REQ)
        assertEquals(0x31.toByte(), AacpOpcodes.PROXIMITY_KEYS_RSP)
        assertEquals(0x4B.toByte(), AacpOpcodes.CONVERSATION_AWARENESS)
        assertEquals(0x4D.toByte(), AacpOpcodes.SET_FEATURE_FLAGS)
        assertEquals(0x63.toByte(), AacpOpcodes.CUSTOM_EQ)
    }

    @Test
    fun initSequencePacketsMatchLibrePodsByteForByte() {
        assertArrayEquals(
            byteArrayOf(0x00, 0x00, 0x04, 0x00, 0x01, 0x00, 0x02, 0x00, 0, 0, 0, 0, 0, 0, 0, 0),
            AacpPacketCodec.handshakePacket(),
        )
        assertArrayEquals(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x4D, 0x00, 0xD7.toByte(), 0, 0, 0, 0, 0, 0, 0),
            AacpPacketCodec.setFeatureFlagsPacket(),
        )
        assertArrayEquals(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x0F, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()),
            AacpPacketCodec.requestNotificationsPacket(),
        )
        assertArrayEquals(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x30, 0x00, 0x05, 0x00),
            AacpPacketCodec.requestProximityKeysPacket(),
        )
    }

    @Test
    fun headTrackingStartAndStopPacketsMatchLibrePodsByteForByte() {
        val expectedStart = byteArrayOf(
            0x04, 0x00, 0x04, 0x00, 0x17, 0x00,
            0x00, 0x00, 0x10, 0x00, 0x10, 0x00, 0x08, 0xA1.toByte(),
            0x02, 0x42, 0x0B, 0x08, 0x0E, 0x10, 0x02, 0x1A,
            0x05, 0x01, 0x40, 0x9C.toByte(), 0x00, 0x00,
        )
        val expectedStop = byteArrayOf(
            0x04, 0x00, 0x04, 0x00, 0x17, 0x00,
            0x00, 0x00, 0x10, 0x00, 0x11, 0x00, 0x08, 0x7E,
            0x10, 0x02, 0x42, 0x0B, 0x08, 0x4E, 0x10, 0x02,
            0x1A, 0x05, 0x01, 0x00, 0x00, 0x00, 0x00,
        )
        assertArrayEquals(expectedStart, AacpPacketCodec.startHeadTrackingPacket())
        assertArrayEquals(expectedStop, AacpPacketCodec.stopHeadTrackingPacket())

        val expectedAltStart = byteArrayOf(
            0x04, 0x00, 0x04, 0x00, 0x17, 0x00,
            0x00, 0x00, 0x10, 0x00, 0x0F, 0x00, 0x08, 0x73,
            0x42, 0x0B, 0x08, 0x10, 0x10, 0x02, 0x1A, 0x05,
            0x01, 0x40, 0x9C.toByte(), 0x00, 0x00,
        )
        val expectedAltStop = byteArrayOf(
            0x04, 0x00, 0x04, 0x00, 0x17, 0x00,
            0x00, 0x00, 0x10, 0x00, 0x0F, 0x00, 0x08, 0x75,
            0x42, 0x0B, 0x08, 0x10, 0x10, 0x02, 0x1A, 0x05,
            0x01, 0x00, 0x00, 0x00, 0x00,
        )
        assertArrayEquals(expectedAltStart, AacpPacketCodec.alternateStartHeadTrackingPacket())
        assertArrayEquals(expectedAltStop, AacpPacketCodec.alternateStopHeadTrackingPacket())
    }

    @Test
    fun framerHandlesCoalescedAndFragmentedHeadTrackingFrames() {
        val framer = AacpStreamFramer()
        val payloadLen = 0x44 // 68 bytes -> total 80 bytes
        val ht = ByteArray(12 + payloadLen)
        ht[0] = 0x04; ht[2] = 0x04
        ht[4] = AacpOpcodes.HEAD_TRACKING
        ht[8] = 0x10
        ht[10] = payloadLen.toByte()
        ht[11] = 0x00
        val mode = AacpPacketCodec.encodeListeningMode(ListeningMode.ANC)
        val combined = ht + mode

        assertTrue(AacpPacketCodec.isHeadTrackingSensorFrame(ht))
        assertEquals(emptyList<ByteArray>(), framer.feed(combined.copyOfRange(0, 30)))
        val out = framer.feed(combined.copyOfRange(30, combined.size))
        assertEquals(2, out.size)
        assertArrayEquals(ht, out[0])
        assertArrayEquals(mode, out[1])
    }

    @Test
    fun controlCommandsEncodeExactLibrePodsBytes() {
        fun assertCmd(id: ControlCommandId, expectedPayload: ByteArray, actual: ByteArray) {
            assertEquals(11, actual.size)
            assertEquals(0x04.toByte(), actual[0])
            assertEquals(0x09.toByte(), actual[4])
            assertEquals(0x00.toByte(), actual[5])
            assertEquals(id.code, actual[6])
            val tail = ByteArray(4)
            expectedPayload.copyInto(tail)
            assertArrayEquals(tail, actual.copyOfRange(7, 11))
        }

        assertCmd(ControlCommandId.LISTENING_MODE, byteArrayOf(0x02), AacpPacketCodec.encodeListeningMode(ListeningMode.ANC))
        assertCmd(ControlCommandId.LISTENING_MODE, byteArrayOf(0x03), AacpPacketCodec.encodeListeningMode(ListeningMode.TRANSPARENCY))
        assertCmd(ControlCommandId.LISTENING_MODE, byteArrayOf(0x04), AacpPacketCodec.encodeListeningMode(ListeningMode.ADAPTIVE))
        assertCmd(ControlCommandId.LISTENING_MODE, byteArrayOf(0x01), AacpPacketCodec.encodeListeningMode(ListeningMode.OFF))
        assertCmd(ControlCommandId.CONVERSATION_DETECT_CONFIG, byteArrayOf(0x01), AacpPacketCodec.encodeConversationalAwareness(true))
        assertCmd(ControlCommandId.CONVERSATION_DETECT_CONFIG, byteArrayOf(0x02), AacpPacketCodec.encodeConversationalAwareness(false))
        assertCmd(ControlCommandId.ADAPTIVE_VOLUME_CONFIG, byteArrayOf(0x01), AacpPacketCodec.encodePersonalizedVolume(true))
        // AUTO_ANC_STRENGTH wire byte is inverted: wire = 100 - uiSlider
        assertCmd(ControlCommandId.AUTO_ANC_STRENGTH, byteArrayOf(25), AacpPacketCodec.encodeAdaptiveStrength(75))
        assertEquals(75, AacpPacketCodec.decodeAdaptiveStrength(25))
        assertCmd(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(0x01), AacpPacketCodec.encodeOneBudAnc(true))
        assertCmd(ControlCommandId.PPE_TOGGLE_CONFIG, byteArrayOf(0x01), AacpPacketCodec.encodePpeToggle(true))
        assertCmd(ControlCommandId.EAR_DETECTION_CONFIG, byteArrayOf(0x02), AacpPacketCodec.encodeEarDetectionConfig(false))
        assertCmd(ControlCommandId.SLEEP_DETECTION_CONFIG, byteArrayOf(0x01), AacpPacketCodec.encodeSleepDetection(true))
        assertCmd(ControlCommandId.ALLOW_OFF_OPTION, byteArrayOf(0x02), AacpPacketCodec.encodeAllowOffOption(false))
        assertCmd(ControlCommandId.LISTENING_MODE_CONFIGS, byteArrayOf(0x0E), AacpPacketCodec.encodeListeningModeConfigMask(0x1E))
        assertCmd(ControlCommandId.CLICK_HOLD_MODE, byteArrayOf(0x02), AacpPacketCodec.encodeClickHoldMode(2))
        assertCmd(ControlCommandId.CLICK_HOLD_MODE, byteArrayOf(0x01, 0x05), AacpPacketCodec.encodeClickHoldMode(rightMode = 1, leftMode = 5))
        // VOLUME_SWIPE_INTERVAL clamped to 1..3 (1=Default, 2=Longer, 3=Longest)
        assertCmd(ControlCommandId.VOLUME_SWIPE_INTERVAL, byteArrayOf(0x01), AacpPacketCodec.encodeVolumeSwipeInterval(0))
        assertCmd(ControlCommandId.VOLUME_SWIPE_INTERVAL, byteArrayOf(0x03), AacpPacketCodec.encodeVolumeSwipeInterval(9))
        // MIC_MODE: 0=Auto, 1=Always Right, 2=Always Left
        assertCmd(ControlCommandId.MIC_MODE, byteArrayOf(0x00), AacpPacketCodec.encodeMicMode(0))
        assertCmd(ControlCommandId.MIC_MODE, byteArrayOf(0x01), AacpPacketCodec.encodeMicMode(1))
        assertCmd(ControlCommandId.MIC_MODE, byteArrayOf(0x02), AacpPacketCodec.encodeMicMode(2))
        // CROWN_ROTATION_DIRECTION: 0x01=reversed, 0x02=default
        assertCmd(ControlCommandId.CROWN_ROTATION_DIRECTION, byteArrayOf(0x01), AacpPacketCodec.encodeCrownRotation(reversed = true))
        assertCmd(ControlCommandId.CROWN_ROTATION_DIRECTION, byteArrayOf(0x02), AacpPacketCodec.encodeCrownRotation(reversed = false))
        // CALL_MANAGEMENT_CONFIG: 2-byte 00 03 (default) / 00 02 (flipped)
        assertCmd(ControlCommandId.CALL_MANAGEMENT_CONFIG, byteArrayOf(0x00, 0x03), AacpPacketCodec.encodeCallManagement(flipped = false))
        assertCmd(ControlCommandId.CALL_MANAGEMENT_CONFIG, byteArrayOf(0x00, 0x02), AacpPacketCodec.encodeCallManagement(flipped = true))
        // CHIME_VOLUME: [level, 0x50]
        assertCmd(ControlCommandId.CHIME_VOLUME, byteArrayOf(65, 0x50), AacpPacketCodec.encodeChimeVolume(65))
        assertCmd(
            ControlCommandId.STEM_CONFIG,
            byteArrayOf(0x09),
            AacpPacketCodec.encodeStemConfig(singleCustomized = true, longCustomized = true),
        )
    }

    @Test
    fun decodesConversationAwareness() {
        val conv = AacpOpcodes.HEADER + byteArrayOf(AacpOpcodes.CONVERSATION_AWARENESS, 0x00, 0x02, 0x00, 0x01, 0x01)
        assertEquals(0x01.toByte(), AacpPacketCodec.decodeConversationAwareness(conv))
        assertNull(AacpPacketCodec.decodeConversationAwareness(byteArrayOf(0x04, 0x00)))
    }

    @Test
    fun framerSplitsCoalescedAndReassemblesFragmentedPackets() {
        val framer = AacpStreamFramer()
        val p1 = AacpPacketCodec.encodeListeningMode(ListeningMode.ANC)
        val p2 = AacpPacketCodec.encodeConversationalAwareness(true)
        val combined = byteArrayOf(0xDE.toByte(), 0xAD.toByte()) + p1 + p2

        // Split across arbitrary boundary inside p2
        val partA = combined.copyOfRange(0, p1.size + 5)
        val partB = combined.copyOfRange(p1.size + 5, combined.size)

        val out1 = framer.feed(partA)
        assertEquals(1, out1.size)
        assertArrayEquals(p1, out1[0])

        val out2 = framer.feed(partB)
        assertEquals(1, out2.size)
        assertArrayEquals(p2, out2[0])
    }

    @Test
    fun framerReassemblesOneByteAtATimeIncludingSplitHeader() {
        val framer = AacpStreamFramer()
        val pkt = AacpPacketCodec.encodeListeningMode(ListeningMode.TRANSPARENCY)
        val stream = byteArrayOf(0x04, 0x00, 0xFF.toByte()) + pkt
        val emitted = mutableListOf<ByteArray>()
        for (b in stream) {
            emitted += framer.feed(byteArrayOf(b))
        }
        assertEquals(1, emitted.size)
        assertArrayEquals(pkt, emitted[0])
    }

    @Test
    fun framerHandlesVariableLengthBatteryAndCustomEq() {
        val framer = AacpStreamFramer()
        val eqPkt = HardwareCustomEq(enabled = true, low = 40, mid = 55, high = 70).toPacket()
        val frames = framer.feed(eqPkt)
        assertEquals(1, frames.size)
        assertEquals(AacpOpcodes.CUSTOM_EQ, frames[0][4])
        assertEquals(0x63.toByte(), AacpOpcodes.CUSTOM_EQ)
        val decoded = HardwareCustomEq.fromPacket(frames[0])
        assertEquals(HardwareCustomEq(true, 40, 55, 70), decoded)
        // Unframed opcode-relative slice also decodes cleanly
        assertEquals(HardwareCustomEq(true, 40, 55, 70), HardwareCustomEq.fromPacket(eqPkt.copyOfRange(4, eqPkt.size)))
    }

    @Test
    fun renameMatchesLibrePodsByteForByteIncludingReservedZeroByte() {
        val name = "PodsPaw"
        val pkt = AacpPacketCodec.encodeRenamePacket(name)
        val expected = byteArrayOf(
            0x04, 0x00, 0x04, 0x00,
            0x1A, 0x00, 0x01, name.length.toByte(), 0x00,
        ) + name.toByteArray(Charsets.UTF_8)
        assertArrayEquals(expected, pkt)
    }

    @Test
    fun multibyteNamesMatchTheExactBytesWithoutCuttingACharacter() {
        for (name in listOf("耳".repeat(11), "1234567" + "🎧".repeat(7), "a".repeat(32), "A\u0000B", "  Earbuds  ")) {
            val limited = AacpPacketCodec.deviceName(name)
            val packet = AacpPacketCodec.encodeRenamePacket(name)
            val wire = packet.copyOfRange(9, packet.size)
            assertEquals(wire.size, packet[7].toInt())
            assertTrue(wire.size <= 32)
            assertEquals(limited, wire.decodeToString(throwOnInvalidSequence = true))
        }
        assertEquals("耳".repeat(10), AacpPacketCodec.deviceName("耳".repeat(11)))
        assertEquals("AB", AacpPacketCodec.deviceName("A\u0000B"))
    }

    @Test
    fun controlCommandDecodeHandlesRepeatedHeaders() {
        val cmd = AacpOpcodes.HEADER + AacpPacketCodec.encodeListeningMode(ListeningMode.ADAPTIVE)
        val decoded = AacpPacketCodec.decodeControlCommand(cmd)
        assertNotNull(decoded)
        assertEquals(ControlCommandId.LISTENING_MODE, decoded!!.identifier)
        assertEquals(ListeningMode.ADAPTIVE.code, decoded.value[0])
    }

    @Test
    fun decodesInformationPacketFields() {
        val payload = listOf(
            "prefix", "My AirPods", "A3048", "Apple Inc.", "H3Q9X",
            "7E93", "7E93", "1.0.0", "upd", "L123", "R456", "1A",
        ).joinToString("\u0000") { it }.toByteArray(Charsets.UTF_8)
        val frame = AacpOpcodes.HEADER + byteArrayOf(AacpOpcodes.INFORMATION, 0x00, 0x00) + payload
        val info = AacpPacketCodec.decodeInformationPacket(frame)
        assertNotNull(info)
        assertEquals("A3048", info!!.modelNumber)
        assertEquals("7E93", info.version1)
        assertEquals("L123", info.leftSerialNumber)
        assertEquals("R456", info.rightSerialNumber)
    }

    @Test
    fun decodesProximityKeysResponse() {
        val irk = ByteArray(16) { it.toByte() }
        val enc = ByteArray(16) { (it + 16).toByte() }
        val frame = AacpOpcodes.HEADER + byteArrayOf(
            AacpOpcodes.PROXIMITY_KEYS_RSP, 0x00, 0x02,
            ProximityKeyType.IRK.code, 0x00, 0x10, 0x00,
        ) + irk + byteArrayOf(
            ProximityKeyType.ENC_KEY.code, 0x00, 0x10, 0x00,
        ) + enc
        val keys = AacpPacketCodec.decodeProximityKeysResponse(frame)
        assertEquals(2, keys.size)
        assertArrayEquals(irk, keys[ProximityKeyType.IRK])
        assertArrayEquals(enc, keys[ProximityKeyType.ENC_KEY])
    }

    @Test
    fun decodesStemPress() {
        val stem = AacpOpcodes.HEADER + byteArrayOf(
            AacpOpcodes.STEM_PRESS, 0x00,
            StemPressType.LONG_PRESS.code, StemPressBudType.LEFT.code,
        )
        assertEquals(StemPressType.LONG_PRESS to StemPressBudType.LEFT, AacpPacketCodec.decodeStemPress(stem))
        assertNull(AacpPacketCodec.decodeStemPress(byteArrayOf(0x04, 0x00)))
    }

    @Test
    fun optimizedChargingFlagAndInvalidLevelsHandled() {
        val payload = byteArrayOf(
            0x02,
            BatteryComponent.CASE.code, 0x01, 80, BatteryStatus.OPTIMIZED_CHARGING.code, 0x01,
            BatteryComponent.LEFT.code, 0x01, 120, BatteryStatus.NOT_CHARGING.code, 0x01,
        )
        val r = AacpPacketCodec.decodeBattery(payload).single()
        assertTrue(r.isCharging)
        assertTrue(r.isOptimizedCharging)
    }

    @Test
    fun listeningModeFromCodeOrNullRejectsUnknownBytesAndHeadsetBatteryDecodes() {
        assertEquals(ListeningMode.ADAPTIVE, ListeningMode.fromCodeOrNull(0x04))
        assertNull(ListeningMode.fromCodeOrNull(0x00))
        assertNull(ListeningMode.fromCodeOrNull(0x7F))

        val headsetPayload = byteArrayOf(
            0x01,
            BatteryComponent.HEADSET.code, 0x01, 77, BatteryStatus.NOT_CHARGING.code, 0x01,
        )
        val reading = AacpPacketCodec.decodeBattery(headsetPayload).single()
        assertEquals(BatteryComponent.HEADSET, reading.component)
        assertEquals(77, reading.level)
    }

    @Test
    fun encodesAutoConnectDynamicChargeAndPpeControlCommands() {
        assertEquals(ControlCommandId.AUTOMATIC_CONNECTION_CONFIG.code, AacpPacketCodec.encodeAutomaticConnectionConfig(true)[6])
        assertEquals(ControlCommandId.DYNAMIC_END_OF_CHARGE.code, AacpPacketCodec.encodeDynamicEndOfCharge(true)[6])
        assertEquals(ControlCommandId.PPE_TOGGLE_CONFIG.code, AacpPacketCodec.encodePpeToggle(false)[6])
    }
}
