package com.podspaw

import com.podspaw.protocol.AacpOpcodes
import com.podspaw.protocol.AacpPacketCodec
import com.podspaw.protocol.AacpStreamFramer
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.HardwareCustomEq
import com.podspaw.protocol.ListeningMode
import java.io.ByteArrayInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AacpFrameReaderTest {
    private val header = AacpOpcodes.HEADER
    private val mode = AacpPacketCodec.encodeListeningMode(ListeningMode.ADAPTIVE)
    private val position = header + byteArrayOf(6, 0, 2, 0)
    // Documented AAP battery layout with the order and charging state of the first Pixel run.
    private val battery = header + byteArrayOf(
        4, 0, 3, 2, 1, 100, 1, 1, 4, 1, 100, 1, 1, 8, 1, 84, 2, 1,
    )
    private val sensor = ByteArray(80).also {
        (header + byteArrayOf(0x17, 0, 0, 0, 0x10, 0, 0x44, 0)).copyInto(it)
        position.copyInto(it, 20)
        mode.copyInto(it, 49)
    }
    private val chunk = ByteArray(1024)

    // Exercise the same per-read boundary and reusable buffer as BluetoothAacpClient.
    private fun AacpStreamFramer.read(bytes: ByteArray) =
        requireNotNull(readFrom(ByteArrayInputStream(bytes), chunk))

    private fun checkFrames(actual: List<ByteArray>, vararg expected: ByteArray) {
        assertEquals(expected.size, actual.size)
        expected.forEachIndexed { i, bytes -> assertArrayEquals(bytes, actual[i]) }
    }

    @Test fun everySplitKeepsKnownFramesIntactUntilTheFinalByte() {
        val packets = listOf(
            battery, position, mode, sensor, HardwareCustomEq().toPacket(),
            header + byteArrayOf(0x19, 0, 8, 1),
            header + byteArrayOf(0x4B, 0, 2, 0, 1, 8),
            header + byteArrayOf(0x31, 0, 1, 1, 0, 16, 0) + ByteArray(16).also { position.copyInto(it) },
        )
        for (packet in packets) {
            for (cut in 1 until packet.size) {
                val reader = AacpStreamFramer()
                checkFrames(reader.read(mode + packet.copyOf(cut)), mode)
                checkFrames(reader.read(packet.copyOfRange(cut, packet.size) + position), packet, position)
            }
        }
    }

    @Test fun binaryPayloadCannotPublishEmbeddedCommandsEvenOneByteAtATime() {
        val reader = AacpStreamFramer()
        val packets = (sensor + battery + mode).flatMap { reader.read(byteArrayOf(it)) }
        checkFrames(packets, sensor, battery, mode)
    }

    @Test fun trailingDeviceInfoIsDeliveredAtTheReadBoundaryWithoutAnotherPacket() {
        val reader = AacpStreamFramer()
        val info = header + byteArrayOf(0x1D, 0, 0) + "prefix\u0000Pods\u0000A3064\u0000Apple Inc.".toByteArray()
        val frames = reader.read(mode + info)
        checkFrames(frames, mode, info)
        assertEquals("A3064", AacpPacketCodec.decodeInformationPacket(frames.last())?.modelNumber)
        checkFrames(reader.read(header + byteArrayOf(0x71, 0, 1, 2)), header + byteArrayOf(0x71, 0, 1, 2))
        assertNull(reader.readFrom(ByteArrayInputStream(byteArrayOf()), chunk))
    }

    @Test fun truncatedBatteryNeverBorrowsTheNextFrameOrPublishesTheFirstEntry() {
        for (cut in 6 until battery.size) {
            val reader = AacpStreamFramer()
            val truncated = battery.copyOf(cut)
            checkFrames(reader.read(truncated))
            checkFrames(reader.read(mode), mode)
            checkFrames(reader.read(truncated + position), position)
            val payload = truncated.copyOfRange(6, cut)
            assertTrue(AacpPacketCodec.decodeBattery(payload).isEmpty())
            assertNull(AacpPacketCodec.decodeBatteryPrimaryComponent(payload))
        }
    }

    @Test fun truncatedScalarsCannotCreateWearOrAFalseModeFromTheFollowingHeader() {
        val stem = header + byteArrayOf(0x19, 0, 8, 1)
        val conversation = header + byteArrayOf(0x4B, 0, 2, 0, 1, 8)
        for (first in listOf(position, mode, stem, conversation, HardwareCustomEq(true).toPacket())) {
            for (second in listOf(position, mode, battery, sensor)) {
                for (cut in 6 until first.size) {
                    val reader = AacpStreamFramer()
                    val prefix = first.copyOf(cut)
                    checkFrames(reader.read(prefix))
                    checkFrames(reader.read(second), second)
                    checkFrames(reader.read(prefix + second), second)
                }
            }
        }
    }

    @Test fun legitimateEqValuesCanOverlapTheBeginningOfTheNextHeader() {
        for (eq in listOf(HardwareCustomEq(true, 4, 0, 4), HardwareCustomEq(false, 50, 4, 0))) {
            val packet = eq.toPacket()
            for (next in listOf(position, mode, battery, sensor)) {
                val stream = packet + next
                for (cut in 1 until stream.size) {
                    val reader = AacpStreamFramer()
                    val result = reader.read(stream.copyOf(cut)) + reader.read(stream.copyOfRange(cut, stream.size))
                    checkFrames(result, packet, next)
                }
            }
        }
    }

    @Test fun aSplitNewHeaderNeverCompletesAnEmptyModeValueAsAdaptive() {
        for (cut in 1 until position.size) {
            val reader = AacpStreamFramer()
            checkFrames(reader.read(mode.copyOf(7) + position.copyOf(cut)))
            checkFrames(reader.read(position.copyOfRange(cut, position.size)), position)
        }
    }

    @Test fun aDisconnectedBudSuffixOverlappingTheNextHeaderDoesNotDiscardEitherPacket() {
        val report = header + byteArrayOf(4, 0, 2, 2, 1, 77, 2, 1, 4, 0, -1, 4, 0)
        for (next in listOf(mode, position, battery, sensor)) {
            val reader = AacpStreamFramer()
            checkFrames(reader.read(report + next), report, next)
        }
    }

    @Test fun invalidPositionCodesCannotAuthorizeAudioOrConsumeASplitHeader() {
        for (code in listOf(4, 20, 254, 255)) {
            for (payload in listOf(byteArrayOf(code.toByte(), 0), byteArrayOf(0, code.toByte()))) {
                assertNull(AacpPacketCodec.decodeEarDetection(payload))
                assertTrue(!AacpPacketCodec.hasBudOutOfCaseOrInEar(payload))
            }
        }
        for (cut in 6 until position.size) {
            val reader = AacpStreamFramer()
            val frames = (position.copyOf(cut) + mode).flatMap { reader.read(byteArrayOf(it)) }
            checkFrames(frames, mode)
        }
    }

    @Test fun invalidCountsAndMismatchedLengthsCannotChangeThePrimary() {
        val reader = AacpStreamFramer()
        for (count in listOf(0, 1, 2, 4, 5, 255)) {
            val malformed = battery.copyOf().also { it[6] = count.toByte() }
            val payload = malformed.copyOfRange(6, malformed.size)
            assertTrue(AacpPacketCodec.decodeBattery(payload).isEmpty())
            assertNull(AacpPacketCodec.decodeBatteryPrimaryComponent(payload))
            checkFrames(reader.read(malformed + battery), battery)
        }
        val extra = battery.copyOfRange(6, battery.size) + ByteArray(5)
        assertTrue(AacpPacketCodec.decodeBattery(extra).isEmpty())
        assertNull(AacpPacketCodec.decodeBatteryPrimaryComponent(extra))
    }

    @Test fun duplicateHeadersAndOversizedUnknownPacketsDoNotBlockTheNextReading() {
        val reader = AacpStreamFramer(maxBufferBytes = 32)
        checkFrames(reader.read(header + mode), mode)
        checkFrames(reader.read(header + battery), battery)
        checkFrames(reader.read(header + byteArrayOf(0x71, 0) + ByteArray(70)))
        checkFrames(reader.read(battery + mode + position), battery, mode, position)
        val full = ByteArray(chunk.size)
        val info = header + byteArrayOf(0x1D, 0) + ByteArray(full.size - 6)
        checkFrames(requireNotNull(AacpStreamFramer().readFrom(ByteArrayInputStream(info), full)), info)
    }

    @Test fun callerCanReuseAnEntireReadBufferEvenWhenTheFirstPacketIsPartial() {
        val reader = AacpStreamFramer()
        val shared = battery.copyOf(11)
        checkFrames(reader.feed(shared))
        battery.copyInto(shared, startIndex = 11)
        checkFrames(reader.feed(shared), battery)
        shared.fill(0)
        checkFrames(reader.flush())
    }

    @Test fun unusablePrimaryDoesNotPromoteTheOtherEarOrDiscardItsReading() {
        for ((level, status) in listOf(20 to 0, 20 to 0x7f, 101 to 2, 255 to 4)) {
            val payload = byteArrayOf(
                2, 2, 1, level.toByte(), status.toByte(), 1,
                4, 0, 65, 5, 0,
            )
            val report = requireNotNull(AacpPacketCodec.decodeBatteryReport(payload))
            assertNull(report.primary)
            val live = report.readings.single { it.isAvailable }
            assertEquals(BatteryComponent.LEFT, live.component)
            assertEquals(BatteryStatus.OPTIMIZED_CHARGING, live.status)
            if (status == 4) {
                assertEquals(BatteryStatus.DISCONNECTED, report.readings.first().status)
            } else {
                assertEquals(1, report.readings.size)
            }
        }
    }

    @Test fun pixelBatteryAndPositionPreserveTheirWireOrderAcrossShortReads() {
        val reader = AacpStreamFramer()
        checkFrames(reader.read(battery.copyOf(12)))
        val frames = reader.read(battery.copyOfRange(12, battery.size) + position)
        checkFrames(frames, battery, position)
        val report = requireNotNull(AacpPacketCodec.decodeBatteryReport(frames.first().drop(6).toByteArray()))
        assertEquals(BatteryComponent.RIGHT, report.primary)
        val first = PixelTrace.runs.first().filterIsInstance<PixelTrace.Battery>().first()
        assertEquals(first.readings.toSet(), report.readings.toSet())
    }
}
