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

    @Test fun linkGuidanceStartsOnlyWhereAnUnlinkedDeviceCannotRequestAudio() {
        for (sdk in listOf(31, 36, 37, 38)) {
            val result = request(sdk, pairedWithApp = false, legacy = { true })
            assertEquals(sdk >= 37, SystemAudioConnect.requiresAssociation(sdk))
            assertEquals(result == Result.BLOCKED, SystemAudioConnect.requiresAssociation(sdk))
        }
    }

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
        session.musicStartedConnecting("A", 2)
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
        s.begin("a", pressedAt = 0L)
        assertTrue(s.requestAudio(2, false))
        val request = AudioAttempt(s, "a", 3)
        assertFalse(request.canSuggestSettings(s, 4, false))
        assertTrue(request.canSuggestSettings(s, 4, true))
        assertFalse(request.canSuggestSettings(s, 3 + BluetoothSession.QUERY_TIMEOUT_MS, true))
        s.onPosition(false, true)
        assertFalse(request.current(s, 5))
        s.begin("a", pressedAt = 0L)
        assertFalse(request.canSuggestSettings(s, 6, true))
    }

    @Test fun systemCanBeFirstEvenBeforeTargetSelectionOrTheButton() {
        for (manual in listOf(true, false)) {
            val s = BluetoothSession()
            s.musicStartedConnecting("A", 100)
            s.begin("A", pressedAt = if (manual) 100L else null)
            if (!manual) s.onPosition(true, false)
            assertFalse(s.requestAudio(110, false))
            assertFalse(s.canSubmitMusic(111))
            assertTrue(s.musicDisconnected("A", 115, true))
            assertTrue(s.requestAudio(116, false))
            assertFalse(s.requestAudio(117, false))
        }
    }

    @Test fun aMissingSystemResultHasABoundedDeviceSpecificLifetime() {
        val s = BluetoothSession()
        s.begin("A")
        s.musicStartedConnecting("A", 0)
        s.onPosition(true, false)
        s.musicStartedConnecting("A", 24_999)
        assertFalse(s.requestAudio(25_000, false))
        assertTrue(s.requestAudio(25_001, false))
        s.musicStartedConnecting("A", 25_002)
        s.begin("B", pressedAt = 25_002L)
        assertTrue(s.requestAudio(25_003, false))
    }

    @Test fun aReleaseBetweenPublishingPositionAndItsCallbackIsStillHonored() {
        val s = BluetoothSession()
        s.begin("A")
        s.releasedBySystem(100, reportedOutside = true)
        s.onPosition(true, false)
        assertTrue(s.musicReleased)
        assertFalse(s.requestAudio(102, false))
        s.begin("A", pressedAt = 0L)
        assertFalse(s.musicReleased)
        assertTrue(s.requestAudio(103, false))
    }

    @Test fun losingDataBeforeTheEstablishedMusicProfileStillHonorsTheRelease() {
        for (readerFirst in listOf(false, true)) {
            val session = BluetoothSession()
            session.begin("A")
            session.onPosition(true, false)
            session.musicConnected(1_000)
            if (readerFirst) session.endReading(1_100)
            if (readerFirst) assertFalse(session.requestAudio(1_101, false))
            session.releasedBySystem(1_200)
            if (!readerFirst) session.endReading(1_300)
            assertTrue(session.musicReleased)
            session.onPosition(true, false)
            assertFalse(session.requestAudio(1_500, false))
            session.onPosition(false, true)
            session.onPosition(true, false)
            assertTrue(session.requestAudio(1_550, false))
        }
    }

    @Test fun inCaseMusicAndAnEarlierFailedReadNeverBlockTheFirstRealRemoval() {
        for (use in listOf("noUse", "readWithoutMusic", "returned", "otherTarget", "manual")) {
            val session = BluetoothSession()
            session.begin("A")
            if (use != "noUse") {
                session.onPosition(true, false)
                if (use != "readWithoutMusic") session.musicConnected(10)
                session.endReading(20)
                when (use) {
                    "returned" -> session.onPosition(false, true)
                    "otherTarget" -> session.begin("B")
                    "manual" -> { session.begin("A", pressedAt = 0L); session.finishManual() }
                }
            }
            session.musicConnected(100)
            session.releasedBySystem(200)
            assertFalse(use, session.musicReleased)
            session.onPosition(true, false)
            assertTrue(use, session.requestAudio(300, false))
        }
    }

    @Test fun repeatedOutsideReportsCannotUndoTheSystemReleasingAnEstablishedProfile() {
        for (manual in listOf(true, false)) {
            val s = BluetoothSession()
            s.begin("A")
            s.onPosition(true, false)
            s.resetAudio() // Android established music.
            s.releasedBySystem(100)
            repeat(3) {
                s.onPosition(true, false)
                assertFalse(s.requestAudio(110 + it.toLong(), false))
            }
            if (manual) s.begin("A", pressedAt = 0L) else {
                s.onPosition(false, true)
                s.onPosition(true, false)
            }
            assertTrue(s.requestAudio(200, false))
        }
    }
}
