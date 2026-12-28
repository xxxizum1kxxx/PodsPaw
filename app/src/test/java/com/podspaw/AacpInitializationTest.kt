package com.podspaw

import com.podspaw.protocol.AacpPacketCodec
import com.podspaw.protocol.BoundedConnectionRunner
import com.podspaw.protocol.ReadPublication
import com.podspaw.protocol.initializeSubscriptions
import com.podspaw.protocol.watchFirstReply
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AacpInitializationTest {
    @Test
    fun aSilentPeerReleasesTheActualReaderBeforeAnotherOpening() = runTest {
        val reader = BoundedConnectionRunner(this)
        var released = 0
        val lock = Any()
        assertTrue(reader.triggerConnect("A") {
            try {
                awaitCancellation()
            } finally {
                released++
            }
        })
        var ended = 0
        val timer = watchFirstReply(ReadPublication(0), lock, { currentTime }, { true }) {
            assertTrue(Thread.holdsLock(lock))
            assertTrue(reader.cancel("A"))
            assertFalse(reader.isActiveConnection)
            ended++
        }
        advanceTimeBy(7_999)
        assertTrue(reader.isActiveConnection)
        assertFalse(reader.triggerConnect("A") { true })
        advanceTimeBy(1)
        runCurrent()
        assertTrue(timer.isCompleted)
        assertEquals(1, released)
        assertEquals(1, ended)
        assertTrue(reader.triggerConnect("A") { true })
    }

    @Test
    fun anAnsweredOrReplacedReaderCannotExpireAtThePreviousDeadline() = runTest {
        for (answer in listOf(true, false)) {
            val publication = ReadPublication(currentTime)
            var generation = 7
            val timer = watchFirstReply(publication, Any(), { currentTime }, { generation == 7 }) {
                error("A stale deadline must never terminate the replacement")
            }
            advanceTimeBy(7_999)
            if (answer) publication.answer() else generation++
            advanceTimeBy(2)
            assertTrue(timer.isCompleted)
        }
    }

    @Test
    fun aDelayedWatchdogIncludesTheElapsedTimeBeforeItsFirstDispatch() = runTest {
        var elapsed = 600L
        var expirations = 0
        watchFirstReply(ReadPublication(elapsed), Any(), { elapsed }, { true }) { expirations++ }
        elapsed += 8_300
        runCurrent()
        assertEquals(1, expirations)
        assertEquals(0L, currentTime)
    }

    @Test
    fun subscriptionsKeepTheirCadenceAndRetryOnlyStillMissingFields() = runTest {
        val sent = mutableListOf<Pair<Long, List<Byte>>>()
        val retry = AacpPacketCodec.requestProximityKeysPacket(0x04)
        initializeSubscriptions(17, { bytes, generation ->
            assertEquals(17L, generation)
            sent.add(currentTime to bytes.toList())
        }) {
            assertEquals(3_600L, currentTime)
            retry
        }
        val flags = AacpPacketCodec.setFeatureFlagsPacket().toList()
        val notifications = AacpPacketCodec.requestNotificationsPacket().toList()
        assertEquals(
            listOf(
                200L to flags,
                400L to notifications,
                600L to AacpPacketCodec.enableEqCapabilityPacket().toList(),
                800L to AacpPacketCodec.requestProximityKeysPacket().toList(),
                3_300L to flags,
                3_450L to notifications,
                3_600L to retry.toList(),
            ),
            sent,
        )
    }

    @Test
    fun completeReplyDuringTheLastDelaySkipsTheRetry() = runTest {
        var count = 0
        initializeSubscriptions(1, { _, _ -> count++; true }) {
            if (currentTime >= 3_500) null else AacpPacketCodec.requestProximityKeysPacket()
        }
        assertEquals(6, count)
    }

    @Test
    fun sameAddressReplacementCannotContinueTheOriginalPass() = runTest {
        val attempts = mutableListOf<Long>()
        var generation = 1L
        val init = launch {
            initializeSubscriptions(generation, { _, ticket ->
                attempts.add(ticket)
                generation == ticket
            }) { error("must stop at the first rejection") }
        }
        advanceTimeBy(250)
        generation++
        init.join()
        assertEquals(listOf(1L, 1L), attempts)
        assertEquals(400L, currentTime)
    }

    @Test
    fun teardownDuringFirstDelayDoesNotTouchTheWriter() = runTest {
        val init = launch {
            initializeSubscriptions(1, { _, _ -> error("unexpected packet") }) { error("unexpected retry") }
        }
        advanceTimeBy(200)
        init.cancel()
        init.join()
    }
}
