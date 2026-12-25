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
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AacpFramerAndPacketsTest {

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
    fun framerHandlesVariableLengthBatteryAndCustomEq() {
        val framer = AacpStreamFramer()
        val eqPkt = HardwareCustomEq(enabled = true, low = 40, mid = 55, high = 70).toPacket()
        val frames = framer.feed(eqPkt)
        assertEquals(1, frames.size)
        assertEquals(AacpOpcodes.CUSTOM_EQ, frames[0][4])
        assertEquals(0x63.toByte(), AacpOpcodes.CUSTOM_EQ)
        val decoded = HardwareCustomEq.fromPacket(frames[0])
        assertEquals(HardwareCustomEq(true, 40, 55, 70), decoded)
    }

    @Test
    fun renameUsesRealOpcode0x1A() {
        val pkt = AacpPacketCodec.encodeRenamePacket("PodsPaw")
        assertEquals(AacpOpcodes.RENAME, pkt[4])
        assertEquals(0x1A.toByte(), pkt[4])
        assertEquals(7, pkt[7].toInt())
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
    fun optimizedChargingFlagIsRecognized() {
        val payload = byteArrayOf(
            0x01,
            BatteryComponent.CASE.code, 0x01, 80, BatteryStatus.OPTIMIZED_CHARGING.code, 0x01,
        )
        val r = AacpPacketCodec.decodeBattery(payload).single()
        assertTrue(r.isCharging)
        assertTrue(r.isOptimizedCharging)
    }
}
