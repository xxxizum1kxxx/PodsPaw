package com.podspaw

import com.podspaw.protocol.BluetoothSession
import com.podspaw.service.AudioAttempt
import com.podspaw.service.SystemAudioConnect
import com.podspaw.service.SystemAudioConnect.Result
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.InvocationTargetException

class SystemAudioConnectTest {
    private fun request(
        sdk: Int = 37, pairedWithApp: Boolean = true,
        check: () -> Boolean = { true },
        modern: () -> Int? = { throw AssertionError("unexpected companion request") },
        legacy: () -> Boolean? = { throw AssertionError("unexpected legacy request") },
    ) = SystemAudioConnect.submit(sdk, pairedWithApp, check, modern, legacy)

    @Test fun publicConnectNeedsAssociationAndReturnsOnlyAnAcknowledgement() {
        assertEquals(Result.REQUESTED, request(modern = { 0 }))
        assertEquals(Result.BLOCKED, request(pairedWithApp = false))
        assertEquals(Result.UNAVAILABLE, request(modern = { throw NoSuchMethodException() }))
        for (code in listOf(1, 2, 3, 6, Int.MAX_VALUE)) {
            assertEquals(Result.BLOCKED, request(modern = { code }))
        }
    }

    @Test fun denialOrUncertainDeliveryNeverCausesASecondRequest() {
        for (sdk in listOf(31, 36, 37)) {
            assertEquals(Result.UNCERTAIN, request(sdk, modern = { null }))
            assertEquals(Result.BLOCKED, request(sdk, modern = { throw SecurityException() }))
            assertEquals(Result.BLOCKED, request(sdk, modern = {
                throw InvocationTargetException(SecurityException())
            }))
            assertEquals(Result.UNCERTAIN, request(sdk, modern = {
                throw InvocationTargetException(NoSuchMethodException())
            }))
            assertEquals(Result.CANCELED, request(sdk, check = { false }))
        }
    }

    @Test fun olderSystemsOnlyUseTheMusicFallbackBeforeAnythingWasSent() {
        assertEquals(Result.REQUESTED, request(31, false, legacy = { true }))
        assertEquals(Result.DECLINED, request(32, false, legacy = { false }))
        assertEquals(Result.REQUESTED, request(36, modern = { throw NoSuchMethodException() }, legacy = { true }))
        var outside = true
        assertEquals(Result.CANCELED, request(36, check = { outside }, modern = {
            outside = false
            throw NoSuchMethodException()
        }))
    }

    @Test fun systemConnectingWinsEvenWhenTheOlderProxyReadSaysDisconnected() {
        val session = BluetoothSession()
        session.begin("A")
        session.onPosition(true, false)
        assertFalse(session.canSubmitMusic(0))
        assertTrue(session.requestAudio(1, false))
        assertTrue(session.canSubmitMusic(2))
        session.musicStartedConnecting("A")
        assertFalse(session.canSubmitMusic(3))
        assertFalse(session.requestAudio(4_001, false, retry = true))
        assertTrue(session.musicDisconnected("A", 5_000, true))
        assertTrue(session.requestAudio(5_001, false))
        assertTrue(session.canSubmitMusic(5_002))
        session.onPosition(false, true)
        assertFalse(session.canSubmitMusic(5_003))
    }

    @Test fun onlyAFreshVisibleManualRequestCanSuggestSettings() {
        val s = BluetoothSession()
        s.begin("a")
        assertFalse(AudioAttempt(s, "a", 0).canSuggestSettings(s, 1, true))
        s.begin("a", user = true)
        assertTrue(s.requestAudio(2, false))
        val request = AudioAttempt(s, "a", 3)
        assertFalse(request.canSuggestSettings(s, 4, false))
        assertTrue(request.canSuggestSettings(s, 4, true))
        assertFalse(request.canSuggestSettings(s, 3 + BluetoothSession.QUERY_TIMEOUT_MS, true))
        s.onPosition(false, true)
        assertFalse(request.current(s, 5))
        s.begin("a", user = true)
        assertFalse(request.canSuggestSettings(s, 6, true))
    }
}
