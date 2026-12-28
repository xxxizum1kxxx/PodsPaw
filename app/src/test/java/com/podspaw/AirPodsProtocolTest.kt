package com.podspaw

import com.podspaw.protocol.AacpOpcodes
import com.podspaw.protocol.AacpPacketCodec
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.AppleProximityDecoder
import com.podspaw.protocol.advertisedModel
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.ControlCommandId
import com.podspaw.protocol.HardwareCustomEq
import com.podspaw.protocol.ListeningMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AirPodsProtocolTest {

    @Test
    fun decodesBatteryPayloadCorrectly() {
        val payload = byteArrayOf(
            0x02,
            BatteryComponent.LEFT.code, 0x01, 85, BatteryStatus.NOT_CHARGING.code, 0x01,
            BatteryComponent.CASE.code, 0x01, 60, BatteryStatus.CHARGING.code, 0x01,
        )
        val decoded = AacpPacketCodec.decodeBattery(payload)
        assertEquals(2, decoded.size)
        assertEquals(BatteryComponent.LEFT, decoded[0].component)
        assertEquals(85, decoded[0].level)
        assertEquals(BatteryStatus.CHARGING, decoded[1].status)
    }

    @Test
    fun decodesEarDetectionCorrectly() {
        val payload = byteArrayOf(0x00, 0x02) // Left in ear, right in case
        val ear = AacpPacketCodec.decodeEarDetection(payload)
        assertNotNull(ear)
        assertTrue(ear!!.leftInEar)
        assertTrue(ear.rightInCase)
    }

    @Test
    fun encodesListeningModeControlPacket() {
        val packet = AacpPacketCodec.encodeListeningMode(ListeningMode.ANC)
        assertEquals(AacpOpcodes.CONTROL_COMMAND, packet[4])
        assertEquals(ControlCommandId.LISTENING_MODE.code, packet[6])
        assertEquals(ListeningMode.ANC.code, packet[7])
    }

    @Test
    fun hardwareEqPacketRoundTrip() {
        val eq = HardwareCustomEq(enabled = true, low = 45, mid = 52, high = 60)
        val packet = eq.toPacket()
        val parsed = HardwareCustomEq.fromPacket(packet)
        assertEquals(eq, parsed)
    }

    @Test
    fun modelLookupRecognizesPro2Pro3MaxAndAirPods5() {
        assertEquals("airpods_pro_2", AirPodsModels.findByModelNumber("A3047")?.eqModelKey)
        assertEquals("airpods_pro_3", AirPodsModels.findByModelNumber("A3063")?.eqModelKey)
        assertEquals("airpods_max", AirPodsModels.findByModelNumber("A2096")?.eqModelKey)
        assertNotNull(AirPodsModels.findByModelNumber("A3531"))
        assertNotNull(AirPodsModels.findByModelNumber("A3439"))
    }

    @Test
    fun batteryDisconnectedWithFFLevelIsPreservedAndPrimaryPodDetected() {
        val payload = byteArrayOf(
            0x03,
            BatteryComponent.RIGHT.code, 0x01, 91, BatteryStatus.NOT_CHARGING.code, 0x01,
            BatteryComponent.LEFT.code, 0x01, 88, BatteryStatus.NOT_CHARGING.code, 0x01,
            BatteryComponent.CASE.code, 0x01, 0xFF.toByte(), BatteryStatus.DISCONNECTED.code, 0x01,
        )
        val decoded = AacpPacketCodec.decodeBattery(payload)
        assertEquals(3, decoded.size)
        assertEquals(BatteryStatus.DISCONNECTED, decoded[2].status)
        assertEquals(BatteryComponent.RIGHT, AacpPacketCodec.decodeBatteryPrimaryComponent(payload))

        val ear = AacpPacketCodec.decodeEarDetection(byteArrayOf(0x00, 0x02), primaryIsRight = true)!!
        assertTrue(ear.rightInEar)
        assertTrue(ear.leftInCase)
    }

    @Test
    fun airPodsMaxDoesNotClaimHeadGestures() {
        val max = AirPodsModels.findByModelNumber("A2096")!!
        assertTrue(com.podspaw.protocol.Capability.HEAD_GESTURES !in max.capabilities)
    }

    @Test
    fun earlyModelHintsDoNotTurnBaseAirPodsIntoProsOrClaimTheWirelessCase() {
        for (high in listOf(0x30, 0x36)) {
            val frame = ByteArray(27)
            frame[0] = 7
            frame[1] = 0x19
            frame[3] = high.toByte()
            frame[4] = 0x20
            val sample = requireNotNull(AppleProximityDecoder.decode("A", frame))
            assertEquals(AirPodsModels.AirPods5, advertisedModel(sample.modelName))
        }
        for (model in AirPodsModels.all) {
            // The displayed family shares a name until a direct report distinguishes the case.
            val hint = if (model == AirPodsModels.AirPods5WCC) AirPodsModels.AirPods5 else model
            assertEquals(model.id, hint, AirPodsModels.guessByName("Test ${model.name}"))
        }
        assertEquals(AirPodsModels.AirPods5, AirPodsModels.guessByName("AirPods 5 with Wireless Charging Case"))
        assertEquals(AirPodsModels.AirPods4, AirPodsModels.guessByName("Frances's AirPods 4"))
        assertEquals(AirPodsModels.AirPods4ANC, AirPodsModels.guessByName("AirPods 4 with Active Noise Cancellation"))
    }

    @Test
    fun maxTwoCanBeDistinguishedWithoutUsingTheOwnersNameAsAProductNumber() {
        val product = requireNotNull(AirPodsModels.findByModelNumber("A3454"))
        assertEquals("AirPods Max 2", product.name)
        assertEquals(AirPodsModels.AirPodsMaxUSBC.formFactor, product.formFactor)
        assertEquals(AirPodsModels.AirPodsMaxUSBC.capabilities, product.capabilities)
        val record = ByteArray(27)
        record[0] = 7
        record[1] = 0x19
        record[3] = 0x2d
        record[4] = 0x20
        val scan = requireNotNull(AppleProximityDecoder.decode("A", record))
        assertEquals(product, advertisedModel(scan.modelName))
        assertEquals(product, AirPodsModels.guessByName("AirPods Max 2"))
        assertEquals(AirPodsModels.AirPodsMaxUSBC, AirPodsModels.guessByName("AirPods Max (USB-C) #2"))
        assertEquals(AirPodsModels.AirPodsMax, AirPodsModels.guessByName("AirPods Max (2020)"))
    }

    @Test
    fun airPodsMaxModelsAreDistinctAndAllCatalogEntriesAreUnique() {
        assertEquals(AirPodsModels.AirPodsMax, AirPodsModels.findByModelNumber("A2096"))
        assertEquals(AirPodsModels.AirPodsMaxUSBC, AirPodsModels.findByModelNumber("A3184"))
        assertEquals("airpods_max", AirPodsModels.AirPodsMaxUSBC.eqModelKey)
        assertEquals(AirPodsModels.AirPodsMaxUSBC, AirPodsModels.guessByName("AirPods Max (USB-C)"))
        assertEquals(AirPodsModels.AirPodsMaxUSBC, AirPodsModels.guessByName("AirPods Max 1 USB-C"))
        assertEquals(AirPodsModels.AirPodsMax, AirPodsModels.guessByName("AirPods Max"))

        val ids = AirPodsModels.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        val modelNumbers = AirPodsModels.all.flatMap { it.modelNumbers }
        assertEquals(modelNumbers.size, modelNumbers.toSet().size)
    }
}
