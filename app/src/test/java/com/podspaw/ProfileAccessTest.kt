package com.podspaw

import android.bluetooth.BluetoothProfile
import com.podspaw.protocol.BluetoothSession
import com.podspaw.service.ProfileAccess
import com.podspaw.service.ProfileQueries
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileAccessTest {
    private class Probe {
        val proxy = Any()
        val closed = mutableListOf<Any>()
        var unavailable = 0
        var accepted = 0
        var reads = 0
        var binds = 0
        lateinit var deliver: (Any?) -> Unit

        fun start(
            scope: CoroutineScope, access: ProfileAccess,
            current: () -> Boolean = { true },
            bind: () -> Boolean = { true },
            read: suspend () -> Int? = { 42 },
        ) = access.start<Any, Int>(
            owner = scope,
            bind = { callback -> binds++; deliver = callback; bind() },
            close = { closed += it },
            current = current,
            read = { reads++; read() },
            accept = { accepted++ },
            unavailable = { unavailable++ },
        )
    }

    @Test fun aNonInterruptibleCallHoldsItsSlotBeyondTimeoutWithoutBlockingOtherProfiles() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val music = ProfileAccess(1, io)
        val calls = ProfileAccess(1, io)
        val gate = CompletableDeferred<Unit>()
        val blocked = Probe()
        blocked.start(this, music) {
            withContext(NonCancellable) { gate.await() }
            42
        }
        runCurrent()
        blocked.deliver(blocked.proxy)
        runCurrent()
        advanceTimeBy(BluetoothSession.QUERY_TIMEOUT_MS)
        runCurrent()
        val other = Probe()
        other.start(this, calls)
        runCurrent()
        other.deliver(other.proxy)
        runCurrent()
        assertEquals(1, other.accepted)
        assertEquals(listOf(other.proxy), other.closed)
        assertEquals(1, blocked.reads)
        assertTrue(blocked.closed.isEmpty())
        val busy = Probe()
        repeat(100) { busy.start(this, music) }
        assertEquals(100, busy.unavailable)
        assertEquals(0, busy.binds)
        gate.complete(Unit)
        runCurrent()
        assertEquals(0, blocked.accepted)
        assertEquals(1, blocked.unavailable)
        assertEquals(listOf(blocked.proxy), blocked.closed)
        val fresh = Probe()
        fresh.start(this, music)
        runCurrent()
        fresh.deliver(fresh.proxy)
        runCurrent()
        assertEquals(1, fresh.accepted)
    }

    @Test fun lateCallbacksAndOwnerCancellationReleaseOnlyTheCorrespondingProxy() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val access = ProfileAccess(1, io)
        for (reason in listOf("expired", "destroyed", "disconnected", "bindingFailed", "revoked")) {
            val owner = CoroutineScope(SupervisorJob() + io)
            val probe = Probe()
            var valid = true
            probe.start(owner, access, current = { valid }, bind = { reason != "bindingFailed" })
            runCurrent()
            when (reason) {
                "expired" -> advanceTimeBy(BluetoothSession.QUERY_TIMEOUT_MS)
                "destroyed" -> owner.cancel()
                "disconnected" -> probe.deliver(null)
                "revoked" -> valid = false
            }
            runCurrent()
            probe.deliver(probe.proxy)
            probe.deliver(probe.proxy)
            runCurrent()
            assertEquals(reason, 1, probe.unavailable)
            assertEquals(reason, 0, probe.reads)
            assertEquals(reason, 0, probe.accepted)
            assertEquals(reason, listOf(probe.proxy), probe.closed)
            owner.cancel()
        }
    }

    @Test fun newerEventsCanRevokeAReadEvenBetweenReceivingAndClosingTheProxy() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val access = ProfileAccess(1, io)
        for (reason in listOf("broadcast", "replacement", "suspended", "permission", "destroyed", "disconnected")) {
            val session = BluetoothSession().apply { begin("A") }
            val owner = CoroutineScope(SupervisorJob() + io)
            val queries = ProfileQueries()
            var elapsed = 0L
            val query = queries.start(BluetoothProfile.A2DP, session, elapsed)!!
            val gate = CompletableDeferred<Unit>()
            val probe = Probe()
            probe.start(owner, access, current = { queries.current(query, session, elapsed) }) {
                gate.await()
                if (reason == "permission") throw SecurityException()
                42
            }
            runCurrent()
            probe.deliver(probe.proxy)
            runCurrent()
            assertEquals(1, probe.reads)
            probe.deliver(probe.proxy)
            when (reason) {
                "broadcast" -> queries.onBroadcast(BluetoothProfile.A2DP, "A")
                "replacement" -> session.begin("B")
                "suspended" -> elapsed = BluetoothSession.QUERY_TIMEOUT_MS
                "destroyed" -> owner.cancel()
                "disconnected" -> probe.deliver(null)
            }
            gate.complete(Unit)
            runCurrent()
            assertEquals(reason, 0, probe.accepted)
            assertEquals(reason, 1, probe.unavailable)
            assertEquals(reason, listOf(probe.proxy), probe.closed)
            owner.cancel()
        }
    }

    @Test fun checkingMetadataConsumesTheSameBudgetAsTheMusicStateLookup() = runTest {
        val session = BluetoothSession().apply { begin("A") }
        val access = ProfileAccess(1, StandardTestDispatcher(testScheduler))
        val queries = ProfileQueries()
        val deadline = BluetoothSession.QUERY_TIMEOUT_MS
        for (time in listOf(deadline - 1, deadline)) {
            val attempt = queries.checkMusic(session, "A", 0)
            val probe = Probe()
            var elapsed = 0L
            probe.start(this, access, current = { queries.current(attempt, session, elapsed) }) {
                val state = BluetoothProfile.STATE_CONNECTED
                elapsed = time // elapsed time can advance while the scheduler is suspended
                state
            }
            runCurrent()
            probe.deliver(probe.proxy)
            runCurrent()
            assertEquals(if (time < deadline) 1 else 0, probe.accepted)
            assertEquals(listOf(probe.proxy), probe.closed)
        }
    }

    @Test fun aBlockingPlatformReadLeavesTheOwnerThreadFreeToProcessEvents() = runBlocking {
        val ownerThread = Thread.currentThread()
        val ready = CompletableDeferred<(Any?) -> Unit>()
        val entered = CompletableDeferred<Unit>()
        val released = CountDownLatch(1)
        val closed = CompletableDeferred<Unit>()
        val owner = this
        val access = ProfileAccess(1, Dispatchers.IO)
        access.start<Any, Int>(
            owner = owner,
            bind = { assertNotSame(ownerThread, Thread.currentThread()); ready.complete(it) },
            close = { assertNotSame(ownerThread, Thread.currentThread()); closed.complete(Unit) },
            current = { assertSame(ownerThread, Thread.currentThread()); true },
            read = {
                assertNotSame(ownerThread, Thread.currentThread())
                entered.complete(Unit)
                assertTrue(released.await(5, TimeUnit.SECONDS))
                42
            },
            accept = { assertSame(ownerThread, Thread.currentThread()); assertEquals(42, it) },
            unavailable = { fail("unexpected lookup failure") },
        )
        try {
            withTimeout(5_000) {
                ready.await()(Any())
                entered.await()
                launch { assertSame(ownerThread, Thread.currentThread()) }.join()
                assertFalse(closed.isCompleted)
            }
        } finally {
            released.countDown()
        }
        withTimeout(5_000) { closed.await() }
    }
}
