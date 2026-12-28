package com.podspaw

import com.podspaw.protocol.AacpOpcodes
import com.podspaw.protocol.AacpPacketCodec
import com.podspaw.protocol.AacpStreamFramer
import com.podspaw.protocol.ProximityKeySession
import com.podspaw.protocol.ProximityKeyType
import java.io.ByteArrayInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProximityKeySessionTest {
    private val session = ProximityKeySession()
    private val identity = ProximityKeyType.IRK
    private val precision = ProximityKeyType.ENC_KEY
    private val stored = mutableListOf<Pair<Boolean, Boolean>>()

    private fun entry(type: ProximityKeyType, length: Int = 16) =
        byteArrayOf(type.code, 0, length.toByte(), 0) + ByteArray(length)

    private fun response(vararg items: ByteArray): ByteArray {
        val header = AacpOpcodes.HEADER + byteArrayOf(AacpOpcodes.PROXIMITY_KEYS_RSP, 0, items.size.toByte())
        return items.fold(header) { bytes, item -> bytes + item }
    }

    private fun accept(frame: ByteArray) {
        session.accept(frame) { a, b -> stored += (a != null) to (b != null) }
    }

    @Test fun invalidOrTruncatedResponsesCannotSatisfyEitherRequest() {
        val both = response(entry(identity), entry(precision))
        for (size in 0 until both.size) accept(both.copyOf(size))
        for (size in listOf(0, 1, 15, 17, 32)) {
            accept(response(entry(identity, size), entry(precision, size)))
        }
        accept(both.copyOf().also { it[6] = 1 })
        accept(both.copyOf().also { it[1] = 1 })
        assertTrue(stored.isEmpty())
        assertFalse(session.complete)
        assertArrayEquals(AacpPacketCodec.requestProximityKeysPacket(), session.missingRequest())
    }

    @Test fun validIdentityAloneCanBeStoredAndMissingPrecisionRequestedOnce() {
        accept(response(entry(identity), entry(precision, 15)))
        assertEquals(listOf(true to false), stored)
        assertArrayEquals(AacpPacketCodec.requestProximityKeysPacket(precision.code), session.missingRequest())
        accept(response(entry(precision)))
        assertEquals(listOf(true to false, false to true), stored)
        assertTrue(session.complete)
        assertNull(session.missingRequest())
    }

    @Test fun earlyPrecisionWaitsForAnIdentityFromTheSameConnection() {
        accept(response(entry(precision)))
        assertTrue(stored.isEmpty())
        assertArrayEquals(AacpPacketCodec.requestProximityKeysPacket(identity.code), session.missingRequest())
        accept(response(entry(identity)))
        assertEquals(listOf(true to true), stored)
        assertTrue(session.complete)
        assertNull(session.missingRequest())
    }

    @Test fun reconnectDiscardsBothPendingAndCompletedReports() {
        accept(response(entry(precision)))
        session.clear()
        accept(response(entry(identity)))
        assertEquals(listOf(true to false), stored)
        assertFalse(session.complete)
        accept(response(entry(identity), entry(precision)))
        assertNull(session.missingRequest())
        session.clear()
        assertArrayEquals(AacpPacketCodec.requestProximityKeysPacket(), session.missingRequest())
    }

    @Test fun invalidLengthsOrMissingEntriesDoNotHoldTheNextResponse() {
        val both = response(entry(identity), entry(precision))
        for (bad in listOf(
            response(entry(identity)).also { it[9] = 100 },
            response(entry(identity)).also { it[6] = 2 },
            both.copyOf(both.size - 1),
        )) {
            val reader = AacpStreamFramer()
            val chunk = ByteArray(1024)
            assertTrue(reader.readFrom(ByteArrayInputStream(bad), chunk)!!.isEmpty())
            val frames = requireNotNull(reader.readFrom(ByteArrayInputStream(both), chunk))
            assertEquals(1, frames.size)
            assertTrue(frames.single().contentEquals(both))
        }
    }
}
