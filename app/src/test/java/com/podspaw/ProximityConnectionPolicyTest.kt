package com.podspaw

import com.podspaw.data.BluetoothLinks
import com.podspaw.data.BudPosition
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.BleProximityStatus
import com.podspaw.protocol.BluetoothSession
import com.podspaw.protocol.atDelivery
import com.podspaw.service.mayRequestAudio
import org.junit.Assert.*
import org.junit.Test

class ProximityConnectionPolicyTest {
    private val session = BluetoothSession().apply { begin("A") }
    private val pending = PodsUiState(deviceAddress = "A", links = BluetoothLinks(reading = true, sessionId = 7L))

    private fun wearing(time: Long) = BleProximityStatus(
        "A", "AirPods Pro 3", 96, 97, null,
        leftCharging = false, rightCharging = false, caseCharging = false,
        leftInEar = true, rightInEar = true, lidOpen = false, exactPrecision = true,
        lidReliable = false, sampleMs = time,
    )

    @Test fun bothEarsCanRequestMusicBeforeAReplyWithoutUnlockingControls() {
        val start = 42_984L
        assertFalse(session.mayRequestAudio(pending, start))
        assertTrue(session.observeWear(wearing(start), start + 8))
        assertTrue(session.mayRequestAudio(pending, start + 8))
        assertTrue(session.requestAudio(start + 8, false))
        assertFalse(session.outside)
        val musicFirst = pending.withLinkState(pending.links.copy(music = true, routed = true))
        assertFalse(musicFirst.isConnected || musicFirst.mediaAvailable || musicFirst.acceptsControl(7))
        val direct = musicFirst.copy(aacpConnected = true).withLinkState(musicFirst.links.copy(position = BudPosition.OUTSIDE))
        assertTrue(direct.isConnected && direct.mediaAvailable && direct.acceptsControl(7))
    }

    @Test fun aSingleEarNeedsTwoTimelyConsistentSamplesAndAnAvailableBattery() {
        for (left in listOf(true, false)) {
            val s = BluetoothSession().apply { begin("A") }
            val one = wearing(100).copy(leftInEar = left, rightInEar = !left,
                leftCharging = !left, rightCharging = left, lidReliable = true, lidOpen = true)
            assertFalse(s.observeWear(one, 103))
            assertFalse(s.observeWear(one, 174))
            assertFalse(s.observeWear(one.copy(sampleMs = 115), 174))
            assertFalse(s.requestAudio(175, false))
            assertTrue(s.observeWear(one.copy(sampleMs = 191), 200))
            assertTrue(s.requestAudio(201, false))
            for (i in 2L..60L) assertFalse(s.observeWear(one.copy(sampleMs = i * 100), i * 100 + 1))
            assertTrue(s.hasRecentWear(6_030))
            assertFalse(s.hasRecentWear(7_501))
        }
    }

    @Test fun alternatingEarsOrAnInterveningBoxReportCannotCorroborateWear() {
        val left = wearing(10).copy(rightInEar = false)
        val right = wearing(200).copy(leftInEar = false)
        assertFalse(session.observeWear(left, 10))
        assertFalse(session.observeWear(right, 200))
        assertFalse(session.observeWear(wearing(300).copy(leftInEar = false, rightInEar = false), 300))
        assertFalse(session.observeWear(right.copy(sampleMs = 400), 400))
        assertFalse(session.observeWear(right.copy(sampleMs = 2_000), 2_000))
        assertFalse(session.mayRequestAudio(pending, 2_000))
    }

    @Test fun noAudioForStaleConflictingWrongDeviceOrBatteryOnlySignals() {
        val scan = wearing(10_000)
        for (invalid in listOf(
            scan.copy(leftCharging = true), scan.copy(rightCharging = true),
            scan.copy(leftCharging = true, rightCharging = true), scan.copy(lidReliable = true),
            scan.copy(leftInEar = false, rightInEar = false, lidOpen = true),
            scan.copy(leftBattery = null, rightBattery = null, caseBattery = 50, caseFromCache = true),
            scan.copy(leftBattery = 101, rightBattery = 0), scan.copy(delayed = true), scan.copy(address = "B"),
        )) {
            val s = BluetoothSession().apply { begin("A") }
            repeat(3) {
                val now = 10_000L + it * 100
                assertFalse(s.observeWear(invalid.copy(sampleMs = now), now))
                assertFalse(s.mayRequestAudio(pending, now))
            }
        }
        assertFalse(session.observeWear(scan, 9_999))
        assertFalse(session.observeWear(scan, 11_501))
        assertFalse(session.observeWear(requireNotNull(scan.atDelivery(15_016)), 15_016))
        session.markDisconnected(10_000)
        assertFalse(session.observeWear(scan, 10_000))
    }

    @Test fun directPositionAndSessionChangesVetoPendingQueries() {
        assertTrue(session.observeWear(wearing(100), 100))
        val before = session.audioGeneration
        assertTrue(session.requestAudio(110, false))
        val inside = pending.copy(aacpConnected = true, links = BluetoothLinks(position = BudPosition.INSIDE))
        assertFalse(session.mayRequestAudio(inside, 111))
        assertFalse(session.mayRequestAudio(pending.copy(links = BluetoothLinks(caseDismissed = true)), 111))
        assertFalse(session.mayRequestAudio(pending.copy(previewDemoMode = true), 111))
        assertFalse(session.mayRequestAudio(pending.copy(deviceAddress = "B"), 111))
        session.onPosition(out = false, bothInside = true)
        assertNotEquals(before, session.audioGeneration)
        assertFalse(session.mayRequestAudio(pending, 112))
        assertTrue(session.observeWear(wearing(300), 300))
        session.invalidate(stopAutomatic = true)
        assertFalse(session.observeWear(wearing(301), 301))
        assertFalse(session.mayRequestAudio(pending, 301))
        session.begin("B")
        assertFalse(session.hasRecentWear(302))
    }

    @Test fun freshWearSurvivesReadFailureButSharesTheDirectAudioRetryBudget() {
        assertTrue(session.observeWear(wearing(100), 100))
        assertTrue(session.requestAudio(100, false))
        session.endReading(135)
        assertTrue(session.mayRequestAudio(pending, 135))
        assertFalse(session.requestAudio(136, false))
        assertFalse(session.mayRequestAudio(pending, 1_601))
        assertFalse(session.requestAudio(4_100, false, retry = true))
        session.onPosition(out = true, bothInside = false)
        assertTrue(session.requestAudio(4_110, false))
        assertFalse(session.requestAudio(4_110, false, retry = true))
        assertFalse(session.requestAudio(4_111, false))
        assertFalse(session.requestAudio(8_111, false, retry = true))
    }

    @Test fun aLateDirectPositionCannotCreateAThirdMusicRequest() {
        assertTrue(session.observeWear(wearing(100), 100))
        assertTrue(session.requestAudio(100, false))
        session.observeWear(wearing(4_090), 4_090)
        assertTrue(session.requestAudio(4_100, false, retry = true))
        session.onPosition(true, false)
        assertFalse(session.requestAudio(9_100, false))
        assertFalse(session.requestAudio(9_110, false, retry = true))
        session.onPosition(false, true)
        session.onPosition(true, false)
        assertTrue(session.requestAudio(12_000, false))
    }
}
