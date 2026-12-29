package com.podspaw

import android.bluetooth.BluetoothProfile
import com.podspaw.data.BluetoothLinks
import com.podspaw.data.BudPosition
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.BleProximityStatus
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.BluetoothSession
import com.podspaw.protocol.BluetoothDeviceCandidate
import com.podspaw.protocol.BluetoothEventCoordinator
import com.podspaw.service.ProfileQueries
import com.podspaw.service.mayRequestAudio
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

    @Test fun aClassicDepartureCannotBecomeAStartupSelectionOnEitherProfile() {
        val music = lookups.start(media, session, 0)!!
        val calls = lookups.start(call, session, 0)!!
        lookups.onDeparture("b")
        lookups.onDeparture("C")
        for (request in listOf(music, calls)) {
            assertTrue(lookups.take(request, request.profile, session, 1))
            assertNull(request.select(listOf("B"), null))
            assertNull(request.select(listOf("A", "B"), "B"))
            assertNull(request.select(listOf("C"), "C"))
            assertEquals("A", request.select(listOf("A"), null))
        }
        assertEquals("B", lookups.start(media, session, 2)!!.select(listOf("B"), null))
    }

    @Test fun aDepartureRetiresItsOwnLookupsAndBlocksAnOlderHandoffToThatPair() {
        session.begin("A")
        val music = lookups.start(media, session, 0)!!
        val calls = lookups.start(call, session, 0)!!
        val active = lookups.checkMusic(session, "A", 0)
        lookups.onDeparture("B")
        assertTrue(lookups.current(active, session, 1))
        assertTrue(lookups.current(music, session, 1))
        assertNull(music.select(listOf("B"), null))
        assertEquals("A", calls.select(listOf("A"), null))
        lookups.onDeparture("a")
        assertFalse(lookups.current(active, session, 2))
        assertFalse(lookups.take(music, media, session, 2))
        assertFalse(lookups.take(calls, call, session, 2))
    }

    @Test fun emptyListRequiresAnIndependentDisconnectedState() {
        for (status in listOf(null, -1, BluetoothProfile.STATE_CONNECTING,
            BluetoothProfile.STATE_CONNECTED, BluetoothProfile.STATE_DISCONNECTING)
        ) assertFalse(lookups.confirmsAbsent("A", emptyList(), status))
        assertFalse(lookups.confirmsAbsent("A", listOf("a"), BluetoothProfile.STATE_DISCONNECTED))
        assertTrue(lookups.confirmsAbsent("A", listOf("B"), BluetoothProfile.STATE_DISCONNECTED))
    }

    @Test fun aNewBroadcastPreventsTheOldListFromAdoptingTheOtherDevice() {
        session.begin("A")
        val old = lookups.start(media, session, 0)!!
        assertEquals("B", old.select(listOf("B"), "B"))
        lookups.onBroadcast(media, "b")
        assertTrue(lookups.take(old, media, session, 1))
        assertEquals("A", old.select(listOf("A", "B"), "B"))
        assertNull(old.select(listOf("B"), "B"))
        val fresh = lookups.start(media, session, 2)!!
        assertEquals("B", fresh.select(listOf("B"), "B"))
    }

    @Test fun onlyTheLatestMusicCheckCanActAndANewerTargetBroadcastInvalidatesIt() {
        session.begin("A")
        val first = lookups.checkMusic(session, "A", 10)
        lookups.onBroadcast(call, "A")
        lookups.onBroadcast(media, "B")
        assertTrue(lookups.current(first, session, 11))
        lookups.onBroadcast(media, "a")
        assertFalse(lookups.current(first, session, 12))
        val second = lookups.checkMusic(session, "A", 13)
        val last = lookups.checkMusic(session, "A", 14)
        assertFalse(lookups.current(second, session, 15))
        assertTrue(lookups.current(last, session, 15))
        assertFalse(lookups.current(last, session, 1_514))
        val replaced = lookups.checkMusic(session, "A", 1_515)
        lookups.beforeSelection(session, 1_516)
        assertFalse(lookups.current(replaced, session, 1_517))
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

    @Test fun aWorkerResumingAfterApprovalCanOnlyVetoAnObsoleteMusicSubmission() {
        val links = BluetoothLinks(requestingMusic = true)
        val state = PodsUiState(deviceAddress = "A", links = links)
        session.begin("A", pressedAt = 0)
        assertTrue(session.requestAudio(9_500, false))
        val attempt = lookups.checkMusic(session, "A", 9_500)
        assertTrue(lookups.stillApproved(attempt, session, state, 9_999))
        assertFalse(lookups.stillApproved(attempt, session, state, 9_999, readerInside = true))
        assertFalse(lookups.stillApproved(attempt, session, state, 10_000))
        for (changed in listOf(
            state.copy(deviceAddress = "B"), state.copy(previewDemoMode = true),
            state.copy(links = links.copy(position = BudPosition.INSIDE)),
            state.copy(links = links.copy(caseDismissed = true)), state.copy(links = links.copy(music = true)),
            state.copy(links = links.copy(requestingMusic = false)),
        )) assertFalse(lookups.stillApproved(attempt, session, changed, 9_999))
        lookups.onBroadcast(media, "A")
        assertFalse(lookups.stillApproved(attempt, session, state, 9_999))
        val next = lookups.checkMusic(session, "A", 9_999)
        session.onPosition(false, true)
        assertFalse(lookups.stillApproved(next, session, state, 9_999))
    }

    @Test fun partialReturnBetweenApprovalAndDispatchCannotUseARetainedOutsidePosition() {
        session.begin("A")
        session.onPosition(out = true, bothInside = false)
        val current = PodsUiState(
            deviceAddress = "A", aacpConnected = true,
            links = BluetoothLinks(position = BudPosition.OUTSIDE, requestingMusic = true),
            earDetection = EarDetectionState(leftInEar = true, rightInCase = true),
        )
        assertTrue(session.requestAudio(100, false))
        val attempt = lookups.checkMusic(session, "A", 100)
        assertTrue(lookups.stillApproved(attempt, session, current, 101))
        assertFalse(lookups.stillApproved(attempt, session, current, 101, readerInside = true))
        // A direct [in case, missing] keeps OUTSIDE for display only.
        session.onPosition(out = false, bothInside = false)
        val partial = current.copy(earDetection = EarDetectionState(leftInCase = true, rightKnown = false))
        assertFalse(session.mayRequestAudio(partial, 102))
        assertFalse(lookups.stillApproved(attempt, session, partial, 102))
        assertFalse(lookups.stillApproved(attempt, session, current.copy(aacpConnected = false), 103))
    }

    @Test fun workerCannotBorrowTimeFromAProfileQueryAfterWearExpires() {
        val worn = BleProximityStatus(
            "A", "AirPods", 63, 98, null, false, false, false, true, true,
            lidOpen = false, exactPrecision = true, lidReliable = false, sampleMs = 100,
        )
        session.begin("A")
        assertTrue(session.observeWear(worn, 100))
        val state = PodsUiState(deviceAddress = "A", links = BluetoothLinks(requestingMusic = true))
        assertTrue(session.requestAudio(1_400, false))
        val attempt = lookups.checkMusic(session, "A", 1_400)
        assertTrue(lookups.stillApproved(attempt, session, state, 1_600))
        assertFalse(lookups.stillApproved(attempt, session, state, 1_601))
        assertTrue(session.observeWear(worn.copy(sampleMs = 1_650), 1_650))
        session.observeWear(worn.copy(leftInEar = false, rightInEar = false, sampleMs = 1_700), 1_700)
        assertFalse(lookups.stillApproved(attempt, session, state, 1_701))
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
