package com.podspaw

import com.podspaw.data.BluetoothLinks
import com.podspaw.data.ConnectionState
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.EarDetectionState
import com.podspaw.service.HeadTrackingPolicy
import com.podspaw.service.HeadTrackingPolicy.Change
import com.podspaw.service.HeadTrackingPolicy.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadTrackingPolicyTest {
    private val policy = HeadTrackingPolicy()
    private val call = PodsUiState(
        aacpConnected = true,
        deviceAddress = "A",
        model = AirPodsModels.AirPodsPro3,
        links = BluetoothLinks(calls = true, sessionId = 1),
        earDetection = EarDetectionState(leftInEar = true),
    )
    private val manual = call.copy(
        connectionState = ConnectionState.CONNECTED,
        links = call.links.copy(music = true),
        controls = call.controls.copy(headTrackingEnabled = true),
    )

    @Test fun callCanUseTheCallLinkAloneAndReleasesOnceOnPermissionLoss() {
        assertEquals(Change.NONE, policy.update(call, Event.RINGING, false))
        assertNull(policy.window)
        assertEquals(Change.START, policy.update(call, Event.RINGING, true))
        val first = policy.window
        assertTrue(first!!.forCall)
        assertEquals(Change.NONE, policy.update(call, Event.RINGING, true))
        assertSame(first, policy.window)
        assertEquals(Change.STOP, policy.update(call, Event.REFRESH, false))
        assertNull(policy.window)
        assertEquals(Change.NONE, policy.update(call, Event.CALL_ENDED, false))
        assertEquals(Change.NONE, policy.update(call, Event.REFRESH, true))
        assertEquals(Change.START, policy.update(call, Event.RINGING, true))
        assertNotSame(first, policy.window)
    }

    @Test fun lostWearCallLinkOrPreferenceReleasesTheStreamBeforeAnyLateGesture() {
        for (invalid in listOf(
            call.copy(earDetection = EarDetectionState()),
            call.copy(earDetection = call.earDetection.copy(leftKnown = false)),
            call.copy(earDetection = call.earDetection.copy(leftInCase = true)),
            call.copy(links = call.links.copy(calls = false)),
            call.copy(controls = call.controls.copy(headGesturesEnabled = false)),
            call.copy(model = AirPodsModels.AirPods1),
        )) {
            assertEquals(Change.START, policy.update(call, Event.RINGING, true))
            assertEquals(Change.STOP, policy.update(invalid, Event.REFRESH, true))
            assertNull(policy.window)
            assertEquals(Change.NONE, policy.update(invalid, Event.RINGING, true))
        }
    }

    @Test fun aCallAndTheOrientationScreenShareOneStreamUntilBothAreFinished() {
        assertEquals(Change.START, policy.update(manual, Event.REFRESH, true))
        assertEquals(Change.NONE, policy.update(manual, Event.RINGING, true))
        assertEquals(Change.NONE, policy.update(call, Event.REFRESH, true))
        assertTrue(policy.window!!.forCall)
        assertEquals(Change.STOP, policy.update(call, Event.CALL_ENDED, true))
        assertEquals(Change.START, policy.update(call, Event.RINGING, true))
        assertEquals(Change.NONE, policy.update(manual, Event.CALL_ENDED, true))
        assertNull(policy.window)
        assertEquals(Change.STOP, policy.update(manual, Event.STOP, false))
        assertEquals(Change.NONE, policy.update(manual, Event.STOP, false))
    }

    @Test fun testGesturesCannotBecomePhoneActions() {
        assertEquals(Change.START, policy.update(call, Event.START_TEST, false))
        val test = policy.window
        assertNotNull(test)
        assertFalse(test!!.forCall)
        assertEquals(Change.NONE, policy.update(call, Event.RINGING, true))
        assertSame(test, policy.window)
        assertEquals(Change.NONE, policy.update(call, Event.CALL_ENDED, true))
        assertEquals(Change.STOP, policy.update(call, Event.END_TEST, true))
        assertEquals(Change.START, policy.update(call, Event.RINGING, true))
        assertNotSame(test, policy.window)
        assertTrue(policy.window!!.forCall)
        val oldCall = policy.window
        assertEquals(Change.NONE, policy.update(call, Event.START_TEST, true))
        assertNotSame(oldCall, policy.window)
        assertFalse(policy.window!!.forCall)
        assertEquals(Change.STOP, policy.update(call, Event.END_TEST, true))
        assertNull(policy.window)
    }

    @Test fun demoAndDisconnectedOrReplacedSessionsNeverReceiveStaleCommands() {
        for (other in listOf(
            call.copy(previewDemoMode = true),
            call.copy(aacpConnected = false),
            call.copy(links = call.links.copy(sessionId = 0)),
            call.copy(links = call.links.copy(sessionId = 2)),
            call.copy(deviceAddress = "B"),
        )) {
            assertEquals(Change.START, policy.update(call, Event.RINGING, true))
            assertEquals(Change.NONE, policy.update(other, Event.REFRESH, true))
            assertNull(policy.window)
            assertEquals(Change.NONE, policy.update(other, Event.CALL_ENDED, true))
        }
    }
}
