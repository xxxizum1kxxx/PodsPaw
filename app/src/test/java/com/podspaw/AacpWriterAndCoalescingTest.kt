package com.podspaw

import android.content.ContextWrapper
import com.podspaw.data.PodsRepository
import com.podspaw.data.SliderWriteCoalescer
import com.podspaw.protocol.AacpPacketCodec
import com.podspaw.protocol.AacpPacketWriter
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.BluetoothAacpClient
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.HardwareCustomEq
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.PacketWriteOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Verifies:
 * 1. [AacpPacketWriter] non-blocking caller path, FIFO IO serialization, bounded overflow,
 *    and stale-packet discard across socket disconnect/reconnect.
 * 2. [BluetoothAacpClient.handleIncomingFrame] echo guard for listening mode, conversational
 *    awareness, adaptive strength, and hardware EQ.
 * 3. [SliderWriteCoalescer] write reduction during simulated 60-120 Hz drags and guaranteed
 *    final-value commit on release.
 */
class AacpWriterAndCoalescingTest {
    private val sentPackets = mutableListOf<ByteArray>()

    @Before
    fun setUp() {
        sentPackets.clear()
        PodsRepository.onSendAacpPacket = { sentPackets += it }
        PodsRepository.onConnected(
            "AirPods Pro 2", "AA:BB:CC:11:22:33", AirPodsModels.AirPodsPro2USBC,
            initialEar = com.podspaw.protocol.EarDetectionState(leftInEar = true, rightInEar = true),
        )
        PodsRepository.setConversationalAwareness(false, fromRemote = true)
        PodsRepository.setAdaptiveStrength(50, fromRemote = true)
        PodsRepository.updateHardwareEq(HardwareCustomEq(), fromRemote = true)
        sentPackets.clear()
    }

    @After
    fun tearDown() {
        PodsRepository.onSendAacpPacket = null
        PodsRepository.onDisconnected()
    }

    @Test
    fun enqueueReturnsImmediatelyWithoutBlockingCallerThread() {
        val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val writeStarted = CountDownLatch(1)
            val unblockWrite = CountDownLatch(1)
            val flushDone = CountDownLatch(1)
            val writerThread = AtomicReference<String>()
            val written = Collections.synchronizedList(mutableListOf<ByteArray>())

            val blockingOut = object : OutputStream() {
                override fun write(b: Int) = Unit
                override fun write(b: ByteArray, off: Int, len: Int) {
                    writerThread.set(Thread.currentThread().name)
                    writeStarted.countDown()
                    unblockWrite.await(5, TimeUnit.SECONDS)
                    written += b.copyOfRange(off, off + len)
                }

                override fun flush() {
                    flushDone.countDown()
                }
            }

            val writer = AacpPacketWriter(ioScope)
            writer.attach(blockingOut)

            val callerThread = Thread.currentThread().name
            val payload = AacpPacketCodec.encodeListeningMode(ListeningMode.ANC)

            val startNs = System.nanoTime()
            val enqueued = writer.enqueue(payload)
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

            assertTrue("enqueue should succeed while attached", enqueued)
            assertTrue("enqueue must return immediately without waiting on socket I/O (took ${elapsedMs}ms)", elapsedMs < 50L)
            assertTrue("writer should enter OutputStream.write on IO thread", writeStarted.await(5, TimeUnit.SECONDS))
            assertNotEquals("OutputStream.write must not run on caller thread", callerThread, writerThread.get())
            assertEquals("write should still be blocked until latch releases", 0, written.size)

            unblockWrite.countDown()
            assertTrue("flush should complete after unblocking write", flushDone.await(5, TimeUnit.SECONDS))
            assertEquals(1, written.size)
            assertArrayEquals(payload, written[0])

            writer.detach()
        } finally {
            ioScope.cancel()
        }
    }

    @Test
    fun writerDrainsHandshakeAndCommandsInStrictFifoOrder() {
        val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val expected = listOf(
                AacpPacketCodec.handshakePacket(),
                AacpPacketCodec.setFeatureFlagsPacket(),
                AacpPacketCodec.requestNotificationsPacket(),
                AacpPacketCodec.enableEqCapabilityPacket(),
                AacpPacketCodec.requestProximityKeysPacket(),
                AacpPacketCodec.encodeListeningMode(ListeningMode.ANC),
                AacpPacketCodec.encodeConversationalAwareness(true),
                AacpPacketCodec.encodeAdaptiveStrength(80),
            )
            val done = CountDownLatch(expected.size)
            val received = Collections.synchronizedList(mutableListOf<ByteArray>())

            val out = object : OutputStream() {
                override fun write(b: Int) = Unit
                override fun write(b: ByteArray, off: Int, len: Int) {
                    received += b.copyOfRange(off, off + len)
                }

                override fun flush() {
                    done.countDown()
                }
            }

            val writer = AacpPacketWriter(ioScope)
            writer.attach(out)
            expected.forEach { assertTrue(writer.enqueue(it)) }

            assertTrue("All FIFO packets must flush", done.await(5, TimeUnit.SECONDS))
            assertEquals(expected.size, received.size)
            expected.forEachIndexed { idx, pkt ->
                assertArrayEquals("Packet $idx out of FIFO order", pkt, received[idx])
            }
            writer.detach()
        } finally {
            ioScope.cancel()
        }
    }

    @Test
    fun detachDiscardsPendingPacketsAndPreventsLeakIntoReconnectedSession() {
        val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val firstWriteEntered = CountDownLatch(1)
            val unblockFirstWrite = CountDownLatch(1)
            val session1Writes = Collections.synchronizedList(mutableListOf<ByteArray>())

            val session1Out = object : OutputStream() {
                override fun write(b: Int) = Unit
                override fun write(b: ByteArray, off: Int, len: Int) {
                    firstWriteEntered.countDown()
                    unblockFirstWrite.await(5, TimeUnit.SECONDS)
                    session1Writes += b.copyOfRange(off, off + len)
                }
            }

            val writer = AacpPacketWriter(ioScope)
            assertFalse("enqueue must return false when detached", writer.enqueue(byteArrayOf(0x01)))

            writer.attach(session1Out)
            assertTrue(writer.enqueue(byteArrayOf(0x01)))
            assertTrue(firstWriteEntered.await(5, TimeUnit.SECONDS))

            // Queue stale packets while session 1 is stalled on packet 0x01
            assertTrue(writer.enqueue(byteArrayOf(0x02)))
            assertTrue(writer.enqueue(byteArrayOf(0x03)))
            assertTrue(writer.enqueue(byteArrayOf(0x04)))

            // Disconnect session 1 -> pending stale packets must be discarded
            writer.detach()
            unblockFirstWrite.countDown()
            assertFalse("enqueue must return false immediately after detach", writer.enqueue(byteArrayOf(0x05)))

            // Reconnect session 2 -> only fresh packet 0x09 should be written
            val session2Done = CountDownLatch(1)
            val session2Writes = Collections.synchronizedList(mutableListOf<ByteArray>())
            val session2Out = object : OutputStream() {
                override fun write(b: Int) = Unit
                override fun write(b: ByteArray, off: Int, len: Int) {
                    session2Writes += b.copyOfRange(off, off + len)
                }

                override fun flush() {
                    session2Done.countDown()
                }
            }

            writer.attach(session2Out)
            assertTrue(writer.enqueue(byteArrayOf(0x09)))
            assertTrue(session2Done.await(5, TimeUnit.SECONDS))

            assertEquals("Reconnected session must receive only its own packets", 1, session2Writes.size)
            assertArrayEquals(byteArrayOf(0x09), session2Writes[0])
            writer.detach()
        } finally {
            ioScope.cancel()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun trackedPacketsRejectStaleSessionsAndCheckValidityAtWriteTime() = runTest {
        val writer = AacpPacketWriter(backgroundScope)
        val output = ByteArrayOutputStream()
        val failures = mutableListOf<Int>()
        var valid = true
        assertFalse(writer.enqueue(byteArrayOf(0), 8L, { failures += 0 }))
        writer.attach(output, 8L)
        assertFalse(writer.enqueue(byteArrayOf(1), 7L, { failures += 1 }))
        assertTrue(writer.enqueue(byteArrayOf(2), 8L, { failures += 2 }, { valid }))
        assertTrue(writer.enqueue(byteArrayOf(3), 8L, { failures += 3 }))
        valid = false
        runCurrent()
        assertEquals(listOf(2), failures)
        assertArrayEquals(byteArrayOf(3), output.toByteArray())
        writer.detach()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun retiringTheWriterDuringValidationDiscardsTheDequeuedPacketOnce() = runTest {
        for (operation in listOf("detach", "replace", "cancel")) {
            val owner = CoroutineScope(backgroundScope.coroutineContext + SupervisorJob())
            try {
                val writer = AacpPacketWriter(owner)
                val old = ByteArrayOutputStream()
                val next = ByteArrayOutputStream()
                val results = mutableListOf<PacketWriteOutcome>()
                writer.attach(old, 1)
                assertTrue(writer.enqueueTracked(byteArrayOf(1), 1, { results += it }) {
                    when (operation) {
                        "detach" -> writer.detach()
                        "replace" -> writer.attach(next, 2)
                        "cancel" -> owner.cancel()
                    }
                    true
                })
                runCurrent()
                assertEquals(operation, 0, old.size())
                assertEquals(operation, listOf(PacketWriteOutcome.NOT_SENT), results)
                if (operation == "replace") {
                    assertTrue(writer.enqueueTracked(byteArrayOf(2), 2, { results += it }))
                    runCurrent()
                    assertArrayEquals(byteArrayOf(2), next.toByteArray())
                    assertEquals(listOf(PacketWriteOutcome.NOT_SENT, PacketWriteOutcome.WRITTEN), results)
                } else {
                    assertFalse(writer.isAttached)
                }
            } finally {
                owner.cancel()
                runCurrent()
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun overflowReplacementAndDetachReportEachDiscardOnlyOnce() = runTest {
        val writer = AacpPacketWriter(backgroundScope, capacity = 1)
        val failures = mutableListOf<Int>()
        writer.attach(ByteArrayOutputStream(), 1L)
        assertTrue(writer.enqueue(byteArrayOf(1), 1L, { failures += 1 }))
        assertTrue(writer.enqueue(byteArrayOf(2), 1L, { failures += 2 }))
        assertEquals(listOf(1), failures)
        writer.attach(ByteArrayOutputStream(), 2L)
        assertEquals(listOf(1, 2), failures)
        assertTrue(writer.enqueue(byteArrayOf(3), 2L, { failures += 3 }))
        writer.detach()
        runCurrent()
        assertEquals(listOf(1, 2, 3), failures)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun writeAndFlushErrorsReportInFlightAndQueuedFailuresOnly() = runTest {
        for (failOnFlush in listOf(false, true)) {
            val failures = mutableListOf<Int>()
            val errors = mutableListOf<Throwable>()
            val error = IOException("disconnected")
            val writer = AacpPacketWriter(backgroundScope, onWriteError = { errors += it })
            writer.attach(object : OutputStream() {
                override fun write(b: Int) {
                    if (!failOnFlush) throw error
                }

                override fun flush() {
                    if (failOnFlush) throw error
                }
            })
            assertTrue(writer.enqueue(byteArrayOf(1), onFailure = { failures += 1 }))
            assertTrue(writer.enqueue(byteArrayOf(2), onFailure = { failures += 2 }))
            runCurrent()
            assertEquals(listOf(error), errors)
            assertEquals(listOf(1, 2), failures)
            assertFalse(writer.isAttached)
        }
    }

    @Test
    fun boundedQueueDropsOldestDeterministicallyUnderBackpressure() {
        val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val firstWriteEntered = CountDownLatch(1)
            val unblockFirstWrite = CountDownLatch(1)
            val allFlushed = CountDownLatch(5) // 1 in-flight + 4 newest buffered
            val received = Collections.synchronizedList(mutableListOf<Int>())

            val out = object : OutputStream() {
                override fun write(b: Int) = Unit
                override fun write(b: ByteArray, off: Int, len: Int) {
                    val tag = b[off].toInt() and 0xFF
                    if (tag == 0) {
                        firstWriteEntered.countDown()
                        unblockFirstWrite.await(5, TimeUnit.SECONDS)
                    }
                    received += tag
                }

                override fun flush() {
                    allFlushed.countDown()
                }
            }

            val writer = AacpPacketWriter(ioScope, capacity = 4)
            writer.attach(out)

            assertTrue(writer.enqueue(byteArrayOf(0)))
            assertTrue(firstWriteEntered.await(5, TimeUnit.SECONDS))

            // Overflow capacity 4 with packets 1..10; oldest (1..6) must be dropped deterministically
            for (i in 1..10) {
                assertTrue("enqueue must never block or fail under DROP_OLDEST", writer.enqueue(byteArrayOf(i.toByte())))
            }

            unblockFirstWrite.countDown()
            assertTrue("In-flight + 4 newest packets should flush", allFlushed.await(5, TimeUnit.SECONDS))
            assertEquals(listOf(0, 7, 8, 9, 10), received)
            writer.detach()
        } finally {
            ioScope.cancel()
        }
    }

    @Test
    fun inboundFramesUpdatePodsRepositoryWithoutEchoingOutboundPackets() {
        val client = BluetoothAacpClient(object : ContextWrapper(null) {})
        sentPackets.clear()

        val modeFrame = AacpPacketCodec.encodeListeningMode(ListeningMode.TRANSPARENCY)
        val caFrame = AacpPacketCodec.encodeConversationalAwareness(true)
        val adaptiveFrame = AacpPacketCodec.encodeAdaptiveStrength(65)
        val expectedEq = HardwareCustomEq(enabled = true, low = 62, mid = 54, high = 71)
        val eqFrame = expectedEq.toPacket()

        client.handleIncomingFrame(modeFrame)
        client.handleIncomingFrame(caFrame)
        client.handleIncomingFrame(adaptiveFrame)
        client.handleIncomingFrame(eqFrame)

        assertTrue("Inbound frames must trigger zero outbound echo packets", sentPackets.isEmpty())

        val state = PodsRepository.state.value
        assertEquals(ListeningMode.TRANSPARENCY, state.listeningMode)
        assertTrue(state.conversationalAwareness)
        assertEquals(65, state.adaptiveStrength)
        assertEquals(expectedEq, state.hardwareEq)

        // Confirm user-initiated commands still emit outbound packets normally
        PodsRepository.setListeningMode(ListeningMode.ANC)
        PodsRepository.setConversationalAwareness(false)
        PodsRepository.updateHardwareEq(expectedEq.copy(low = 70))
        assertEquals(3, sentPackets.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun anOldDragCannotReachAReplacementReaderOrANewDeviceWithTheSameName() = runTest {
        val repo = PodsRepository
        val address = requireNotNull(repo.state.value.deviceAddress)
        repo.updateLinks { it.copy(music = true, sessionId = 7) }
        val owner = requireNotNull(repo.state.value.controlTarget)
        val slider = SliderWriteCoalescer<Int>(this) { value ->
            repo.editIfCurrent(owner) { repo.setChimeVolume(value) }
        }
        slider.onValueChanged(52)
        slider.onValueChanged(28)
        assertEquals(1, sentPackets.size)
        repo.finishReading(address, failed = false)
        repo.onConnected(
            "AirPods Pro 2", address, AirPodsModels.AirPodsPro2USBC, confirmedData = true,
            initialEar = EarDetectionState(leftInEar = true, rightInEar = true),
        )
        assertTrue(repo.state.value.isConnected)
        assertFalse(repo.state.value.acceptsControl(7))
        assertNotEquals(owner, repo.state.value.controlTarget)
        advanceTimeBy(100)
        slider.onValueChangeFinished(22)
        assertEquals(1, sentPackets.size)
        repo.selectTarget("other", "AirPods Pro 2")
        repo.onConnected("AirPods Pro 2", "other", AirPodsModels.AirPodsPro2USBC,
            initialEar = EarDetectionState(leftInEar = true, rightInEar = true))
        repo.updateLinks { it.copy(music = true, sessionId = 7) }
        slider.commitNow(11)
        assertEquals(1, sentPackets.size)
        assertTrue(repo.editIfCurrent(repo.state.value.controlTarget) { repo.setChimeVolume(35) })
        assertEquals(2, sentPackets.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun sliderCoalescerReduces60HzAnd120HzDragsAndAlwaysCommitsFinalValue() = runTest {
        // 1. Simulated 60 Hz drag (30 frames @ 16ms) on Adaptive Strength
        val adaptiveEmitted = mutableListOf<Int>()
        val adaptiveCoalescer = SliderWriteCoalescer<Int>(scope = this, intervalMs = 60L) {
            adaptiveEmitted += it
        }
        for (value in 1..30) {
            adaptiveCoalescer.onValueChanged(value)
            advanceTimeBy(16L)
            runCurrent()
        }
        adaptiveCoalescer.onValueChangeFinished(30)
        runCurrent()

        assertTrue(
            "60 Hz drag should coalesce 30 frames into <= 12 writes (got ${adaptiveEmitted.size})",
            adaptiveEmitted.size <= 12,
        )
        assertEquals("Final Adaptive Strength value must always be committed on release", 30, adaptiveEmitted.last())

        // 2. Simulated 120 Hz drag (60 frames @ 8ms) on Hardware EQ low band
        val eqEmitted = mutableListOf<HardwareCustomEq>()
        val eqCoalescer = SliderWriteCoalescer<HardwareCustomEq>(scope = this, intervalMs = 60L) {
            eqEmitted += it
        }
        for (low in 1..60) {
            eqCoalescer.onValueChanged(HardwareCustomEq(enabled = true, low = low, mid = 50, high = 50))
            advanceTimeBy(8L)
            runCurrent()
        }
        val finalEq = HardwareCustomEq(enabled = true, low = 60, mid = 50, high = 50)
        eqCoalescer.onValueChangeFinished(finalEq)
        runCurrent()

        assertTrue(
            "120 Hz drag should coalesce 60 frames into <= 12 writes (got ${eqEmitted.size})",
            eqEmitted.size <= 12,
        )
        assertEquals("Final Hardware EQ value must always be committed on release", finalEq, eqEmitted.last())

        // 3. Rapid burst inside a single window followed by immediate release
        val burstEmitted = mutableListOf<Int>()
        val burstCoalescer = SliderWriteCoalescer<Int>(scope = this, intervalMs = 60L) {
            burstEmitted += it
        }
        for (v in 10..25) {
            burstCoalescer.onValueChanged(v)
        }
        burstCoalescer.onValueChangeFinished(25)
        runCurrent()
        assertEquals(listOf(10, 25), burstEmitted)

        // 4. commitNow cancels stale pending drag value and emits immediately
        val toggleEmitted = mutableListOf<HardwareCustomEq>()
        val toggleCoalescer = SliderWriteCoalescer<HardwareCustomEq>(scope = this, intervalMs = 60L) {
            toggleEmitted += it
        }
        toggleCoalescer.onValueChanged(HardwareCustomEq(enabled = true, low = 51))
        toggleCoalescer.onValueChanged(HardwareCustomEq(enabled = true, low = 55))
        val toggledOff = HardwareCustomEq(enabled = false, low = 55)
        toggleCoalescer.commitNow(toggledOff)
        advanceTimeBy(120L)
        runCurrent()
        assertEquals(listOf(HardwareCustomEq(enabled = true, low = 51), toggledOff), toggleEmitted)
    }
}
