package com.podspaw

import com.podspaw.protocol.AacpOpcodes
import com.podspaw.protocol.AacpPacketCodec
import com.podspaw.protocol.AirPodsModels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceInformationTest {
    private val header = AacpOpcodes.HEADER + byteArrayOf(0x1d, 0)
    private fun fields(vararg values: String) = values.joinToString("\u0000").toByteArray()

    @Test fun modelAndManufacturerLocateTheFieldsAcrossDifferentPreambles() {
        // Synthetic strings. The binary prefix follows the shape of LibrePods' AAP Definitions.
        val body = fields("测试 Pods", "A3065", "Apple Inc.", "unit", "build")
        for (prefix in listOf(
            byteArrayOf(2, (body.size + 2).toByte(), 0, 4, 0),
            byteArrayOf(0) + fields("prefix", ""),
            byteArrayOf(1, 1, 2, 0, 0, 0, 0),
            byteArrayOf(),
        )) {
            val info = requireNotNull(AacpPacketCodec.decodeInformationPacket(header + prefix + body))
            assertEquals("测试 Pods", info.name)
            assertEquals("A3065", info.modelNumber)
            assertEquals("build", info.version1)
        }
    }

    @Test fun emptyNameAndMissingFieldsKeepEachSubsequentValueInPlace() {
        val frame = header + byteArrayOf(2, 40, 0, 4, 0) +
            fields("", "A3063", "Apple Inc.", "unit", "", "version2", "rev", "", "", "right", "last")
        val info = requireNotNull(AacpPacketCodec.decodeInformationPacket(frame))
        assertEquals("", info.name)
        assertEquals("A3063", info.modelNumber)
        assertEquals("", info.version1)
        assertEquals("version2", info.version2)
        assertEquals("", info.leftSerialNumber)
        assertEquals("right", info.rightSerialNumber)
        assertEquals("last", info.version3)
    }

    @Test fun aNameOrATruncatedIdentifierCannotConfirmAReaderOrSelectAProduct() {
        val start = header + byteArrayOf(0) + fields("prefix", "A3065", "")
        val complete = fields("A3048", "Apple Inc.")
        for (cut in complete.indices) {
            assertNull("cut=$cut", AacpPacketCodec.decodeInformationPacket(start + complete.copyOf(cut)))
        }
        for (invalid in listOf(
            fields("A3065", "Other"), fields("", "Apple Inc.", "A3065"),
            fields("A30655", "Apple Inc."), fields("A30?5", "Apple Inc."),
            fields("A3065", "Apple Inc.", "A3048", "Apple Inc."),
        )) assertNull(AacpPacketCodec.decodeInformationPacket(start + invalid))
        assertEquals("A3048", AacpPacketCodec.decodeInformationPacket(start + complete)?.modelNumber)
    }

    @Test fun unknownProductNumbersReachTheModelPolicyWithoutBecomingKnown() {
        for (number in AirPodsModels.all.flatMap { it.modelNumbers } + "A9999") {
            val frame = header + fields("A3065", number, "Apple Inc.")
            assertEquals(number, AacpPacketCodec.decodeInformationPacket(frame)?.modelNumber)
        }
        assertNull(AirPodsModels.findByModelNumber("A9999"))
    }
}
