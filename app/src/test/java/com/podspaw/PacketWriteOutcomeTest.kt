package com.podspaw

import com.podspaw.protocol.AacpPacketWriter
import com.podspaw.protocol.PacketWriteOutcome
import com.podspaw.protocol.PacketWriteOutcome.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class PacketWriteOutcomeTest {
    @Test fun onlyFlushCompletesTheWriteAndRejectionDoesNotInvokeTheCallback() = runTest {
        val events = mutableListOf<String>()
        val writer = AacpPacketWriter(backgroundScope)
        val out = object : ByteArrayOutputStream() {
            override fun flush() { events += "flush" }
        }
        writer.attach(out, generation = 8)
        val bytes = byteArrayOf(3, 4)
        assertFalse(writer.enqueueTracked(bytes, 7, { fail("Wrong session") }))
        assertTrue(writer.enqueueTracked(bytes, 8, { events += it.name }))
        bytes[0] = 1
        assertTrue(events.isEmpty())
        runCurrent()
        assertEquals(listOf("flush", "WRITTEN"), events)
        assertArrayEquals(byteArrayOf(3, 4), out.toByteArray())
        writer.detach()
    }

    @Test fun overflowInvalidationAndDetachAreDefinitelyUnsent() = runTest {
        val results = mutableListOf<Pair<Int, PacketWriteOutcome>>()
        val writer = AacpPacketWriter(backgroundScope, capacity = 2)
        val out = ByteArrayOutputStream()
        writer.attach(out, 1)
        fun put(id: Int, valid: () -> Boolean = { true }) {
            assertTrue(writer.enqueueTracked(byteArrayOf(id.toByte()), 1, { results += id to it }, valid))
        }
        put(1)
        put(2) { false }
        put(3) { error("invalid owner") }
        runCurrent()
        put(4)
        writer.detach()
        runCurrent()
        assertEquals(0, out.size())
        assertEquals((1..4).map { it to NOT_SENT }, results)
    }

    @Test fun failedFlushIsUncertainAndDrainsOnlyTheFailedGeneration() = runTest {
        val results = mutableListOf<PacketWriteOutcome>()
        val writer = AacpPacketWriter(backgroundScope)
        var failures = 0
        val broken = object : ByteArrayOutputStream() {
            override fun flush() = throw IOException("flush failed")
        }
        writer.attach(broken, 1) { failures++ }
        repeat(2) { assertTrue(writer.enqueueTracked(byteArrayOf(11), 1, { results += it })) }
        runCurrent()
        assertArrayEquals(byteArrayOf(11), broken.toByteArray())
        assertEquals(listOf(UNCERTAIN, NOT_SENT), results)
        assertEquals(1, failures)
        assertFalse(writer.isAttached)
        val replacement = ByteArrayOutputStream()
        writer.attach(replacement, 2)
        assertTrue(writer.enqueueTracked(byteArrayOf(12), 2, { results += it }))
        runCurrent()
        assertEquals(listOf(UNCERTAIN, NOT_SENT, WRITTEN), results)
        assertArrayEquals(byteArrayOf(12), replacement.toByteArray())
        writer.detach()
    }
}
