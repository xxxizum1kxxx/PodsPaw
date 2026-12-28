package com.podspaw

import android.bluetooth.BluetoothProfile
import com.podspaw.protocol.BluetoothSession
import com.podspaw.protocol.BluetoothDeviceCandidate
import com.podspaw.protocol.BluetoothEventCoordinator
import com.podspaw.service.ProfileQueries
import org.junit.Assert.*
import org.junit.Test

class ProfileQueriesTest {
    private val session = BluetoothSession()
    private val lookups = ProfileQueries()
    private val media = BluetoothProfile.A2DP
    private val call = BluetoothProfile.HEADSET

    @Test fun nullAtStartupIsNotAWildcardWhenTheTargetChanges() {
        val old = lookups.start(media, session, 0)!!
        session.begin("A")
        assertFalse(lookups.take(old, media, session, 1))
        val selected = lookups.start(media, session, 2)!!
        session.begin("B")
        session.begin("A")
        assertFalse(lookups.take(selected, media, session, 3))
    }

    @Test fun sameRoundCoalescesAndTheFirstProfileCanRenewThePeerOnce() {
        val first = lookups.start(media, session, 0)!!
        val second = lookups.start(call, session, 0)!!
        assertNull(lookups.start(media, session, 12))
        assertTrue(lookups.take(first, media, session, 13))
        assertEquals(listOf(call), lookups.beforeSelection(session, 14))
        session.begin("A")
        val renewed = lookups.start(call, session, 14)!!
        assertFalse(lookups.take(second, call, session, 16))
        assertTrue(lookups.take(renewed, call, session, 17))
        assertFalse(lookups.take(renewed, call, session, 18))
    }

    @Test fun timeoutRejectionAndWrongCallbacksCannotConsumeNewerLookups() {
        val expired = lookups.start(media, session, 0)!!
        val latest = lookups.start(media, session, BluetoothSession.QUERY_TIMEOUT_MS)!!
        lookups.discard(expired)
        assertFalse(lookups.take(expired, media, session, 1_501))
        assertTrue(lookups.take(latest, media, session, 1_502))
        val wrong = lookups.start(media, session, 2_000)!!
        assertFalse(lookups.take(wrong, call, session, 2_001))
        val noProxy = lookups.start(media, session, 2_002)!!
        lookups.discard(noProxy)
        assertFalse(lookups.take(noProxy, media, session, 2_003))
        val late = lookups.start(media, session, 2_004)!!
        assertFalse(lookups.take(late, media, session, 3_504))
    }

    @Test fun aNewerBroadcastRetiresOnlyTheCorrespondingProfileAndTarget() {
        session.begin("A")
        val old = lookups.start(media, session, 0)!!
        val other = lookups.start(call, session, 0)!!
        lookups.onBroadcast(call, "B")
        lookups.onBroadcast(media, "a")
        assertFalse(lookups.take(old, media, session, 1))
        assertTrue(lookups.take(other, call, session, 1))
        val beforeTap = lookups.start(call, session, 2)!!
        session.suppressAutomatic(3)
        assertFalse(lookups.take(beforeTap, call, session, 4))
        assertNull(lookups.start(media, session, 4))
    }

    @Test fun emptyListRequiresAnIndependentDisconnectedState() {
        for (status in listOf(null, -1, BluetoothProfile.STATE_CONNECTING,
            BluetoothProfile.STATE_CONNECTED, BluetoothProfile.STATE_DISCONNECTING)
        ) assertFalse(lookups.confirmsAbsent("A", emptyList(), status))
        assertFalse(lookups.confirmsAbsent("A", listOf("a"), BluetoothProfile.STATE_DISCONNECTED))
        assertTrue(lookups.confirmsAbsent("A", listOf("B"), BluetoothProfile.STATE_DISCONNECTED))
    }

    @Test fun timedChecksStayOnTheOriginalPairEvenWhenCombinedWithABroaderQuery() {
        assertNull(lookups.start(media, session, 0, targetOnly = true))
        session.begin("A")
        for (timedFirst in listOf(false, true)) {
            val request = lookups.start(media, session, 1, targetOnly = timedFirst)!!
            assertNull(lookups.start(media, session, 2, targetOnly = !timedFirst))
            assertTrue(lookups.take(request, media, session, 3))
            assertNull(request.select(listOf("B"), "B"))
            assertEquals("A", request.select(listOf("B", "A"), "B"))
        }
    }

    @Test fun staleMusicCanBeCorrectedForTheSameButtonButNeverAfterAnInCaseReply() {
        session.begin("A", pressedAt = 0L)
        val request = lookups.start(media, session, 1)!!
        assertNull(request.select(listOf("B"), "B"))
        assertFalse(session.requestAudio(2, connectedOrConnecting = true))
        assertTrue(request.recheckButton(session, 3, previouslyConnected = true))
        assertTrue(session.requestAudio(3, connectedOrConnecting = false))
        assertFalse(session.requestAudio(4, connectedOrConnecting = false))
        assertFalse(request.recheckButton(session, 4, previouslyConnected = false))
        session.onPosition(false, true)
        assertFalse(request.recheckButton(session, 5, previouslyConnected = true))
        session.begin("B", pressedAt = 0L)
        assertFalse(request.recheckButton(session, 6, previouslyConnected = true))
    }

    @Test fun newMusicBeforeOldDisconnectGetsOneRecheckOnlyForAnEligibleHandoff() {
        for (auto in listOf(false, true)) {
            var queries = 0
            var enabled = true
            val coordinator = BluetoothEventCoordinator(
                isAutoConnectEnabled = { enabled }, onConnectDevice = {},
                onDisconnectDevice = { enabled = auto }, onQueryActiveProfiles = { queries++ },
            )
            for (id in listOf("A", "B")) {
                coordinator.onProfileConnectedDevices(listOf(BluetoothDeviceCandidate(id, "AirPods", null)))
            }
            assertFalse(coordinator.onAclDisconnected("C", "A", null))
            assertEquals(0, queries)
            assertTrue(coordinator.onAclDisconnected("A", "A", null))
            assertEquals(if (auto) 1 else 0, queries)
            assertTrue(coordinator.onAclDisconnected("B", "B", null))
            assertEquals(if (auto) 1 else 0, queries)
        }
    }
}
