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

    @Test fun androidCallbackBetweenTheDataUpdateAndTheMainThreadPositionStillConnects() {
        assertTrue(session.observeWear(wearing(100), 105))
        assertTrue(session.requestAudio(106, false))
        val inFlight = session.audioGeneration
        val direct = pending.copy(aacpConnected = true)
        val outside = direct.withLinkState(direct.links.copy(position = BudPosition.OUTSIDE))
        // Incoming device data has updated the repository, but the service callback is queued.
        assertFalse(session.outside)
        assertTrue(session.mayRequestAudio(outside, 145))
        assertFalse(session.mayRequestAudio(outside.copy(aacpConnected = false), 145))
        val inside = direct.withLinkState(direct.links.copy(position = BudPosition.INSIDE))
        assertFalse(session.mayRequestAudio(inside, 145))
        session.onPosition(out = true, bothInside = false)
        assertEquals(inFlight, session.audioGeneration)
        assertFalse(session.requestAudio(147, false))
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

    private fun open(time: Long) = wearing(time).copy(
        leftInEar = false, rightInEar = false, leftCharging = true, rightCharging = true,
        lidReliable = true, lidOpen = true, caseBattery = 82,
    )

    @Test fun pixelTimeoutNeedsFreshEvidenceAndTheOldIdleTimerCannotEndTheSecondRead() {
        val reads = session.reads
        // Relative to the 23:27:59.161 read. The Pixel dropped the second socket at +15006.
        val t = 10_000L
        val ticket = session.generation
        reads.observe(open(t), t, opening = true, worn = false, visible = true)
        assertTrue(reads.consume(t))
        reads.started(t)
        reads.observe(open(t + 7_990), t + 7_991, false, false, true)
        reads.ended(t + 7_993)
        assertNull(reads.delayMs(t + 7_994))
        reads.observe(open(t + 7_992), t + 8_015, false, false, true)
        assertNull(reads.delayMs(t + 8_015))
        reads.observe(open(t + 8_015), t + 8_015, false, false, true)
        assertEquals(728L, reads.delayMs(t + 8_015))
        assertFalse(reads.consume(t + 8_742))
        assertTrue(reads.consume(t + 8_743))
        assertFalse(reads.consume(t + 8_743))
        reads.started(t + 8_743)
        assertFalse(session.releaseIdle(ticket, hasAudio = false, lidOpen = false))
        assertTrue(reads.awaitingReply)
        reads.answered()
        assertFalse(reads.awaitingReply)
        assertNull(reads.delayMs(t + 15_006))
        assertFalse(session.requestAudio(t + 15_006, false))
    }

    @Test fun rapidLidCycleReusesPendingReadAndCannotReplayOldWorkAfterClose() {
        val reads = session.reads
        reads.started(1_000)
        reads.close()
        reads.observe(open(2_000), 2_005, true, false, true)
        assertNull(reads.delayMs(2_005))
        reads.answered()
        assertNull(reads.delayMs(2_050))
        reads.ended(4_000)
        reads.observe(open(4_110), 4_111, false, false, true)
        assertEquals(639L, reads.delayMs(4_111))
        reads.close()
        assertFalse(reads.consume(4_750))
        assertFalse(reads.allowsHint(1_100, 6_000))
        reads.observe(open(6_010).copy(lidReliable = false), 6_020, false, false, true)
        assertFalse(reads.consume(6_020))
        reads.observe(open(6_030), 6_040, true, false, true)
        assertTrue(reads.consume(6_040))
    }

    @Test fun reopenedWhileBusyGetsOneChanceAfterTimeoutButOnlyWhileStillFresh() {
        for (fresh in listOf(true, false)) {
            val s = BluetoothSession().apply { begin("A") }
            val reads = s.reads
            reads.started(1_000)
            reads.close()
            val reopen = if (fresh) 8_500L else 2_200L
            reads.observe(open(reopen), reopen, true, false, true)
            reads.ended(9_000)
            assertFalse(reads.consume(9_000))
            assertEquals(fresh, reads.consume(9_750))
            assertFalse(reads.consume(9_751))
        }
    }

    @Test fun repeatedReportsNeverCreateAnUnboundedRetryLoop() {
        val reads = session.reads
        val attempts = mutableListOf<Long>()
        for (now in 1_000L..65_000L step 50) {
            reads.observe(open(now), now, now == 1_000L, false, true)
            if (reads.consume(now)) {
                attempts += now
                reads.started(now)
                reads.ended(now + 10)
            }
        }
        assertEquals(listOf(1_000L, 1_800L, 4_350L), attempts)
        assertTrue(reads.hasRecentSignal(66_000))
        assertFalse(reads.allowsHint(61_000, 66_000))
        assertFalse(reads.hasRecentSignal(77_001))
        reads.observe(open(77_001), 77_001, false, false, true)
        assertTrue(reads.consume(77_001))
    }

    @Test fun onlyLiveEvidenceMayRecoverAnAmbiguousLidAndQueuedReadsExpire() {
        val reads = session.reads
        reads.started(500)
        reads.ended(1_000)
        val nearby = open(1_200).copy(lidOpen = false, lidReliable = false)
        reads.observe(nearby.copy(delayed = true), 1_200, false, false, true)
        reads.observe(nearby, 1_200, false, false, false)
        assertNull(reads.delayMs(1_200))
        assertFalse(reads.allowsHint(1_100, 1_200))
        val cached = nearby.copy(leftBattery = null, rightBattery = null, caseFromCache = true, sampleMs = 1_300)
        reads.observe(cached, 1_300, false, false, true)
        assertNull(reads.delayMs(1_300))
        reads.observe(nearby.copy(sampleMs = 1_400), 1_403, false, false, true)
        assertEquals(347L, reads.delayMs(1_403))
        assertFalse(reads.consume(4_901))
        reads.observe(nearby.copy(sampleMs = 5_000), 5_000, false, false, true)
        assertTrue(reads.consume(5_000))
    }

    @Test fun failureAndRetryStateCannotMoveToAnotherDeviceOrSurviveManualDisconnect() {
        session.reads.started(1_000)
        session.reads.ended(9_000)
        session.reads.observe(open(9_100), 9_100, false, false, true)
        val first = session.generation
        session.invalidate(stopAutomatic = true)
        assertFalse(session.current("A", first))
        assertNull(session.reads.delayMs(9_750))
        session.begin("B")
        assertFalse(session.reads.awaitingReply)
        assertNull(session.reads.delayMs(10_000))
    }

    @Test fun aDelayedSampleFromBeforeTheFailureCannotBypassTheReadBudget() {
        val reads = session.reads
        reads.started(1_000)
        reads.ended(9_000)
        assertFalse(reads.allowsHint(5_000, 10_000))
        assertFalse(reads.allowsHint(9_000, 14_000))
        assertTrue(reads.allowsHint(9_001, 14_001))
        reads.started(14_001)
        assertFalse(reads.allowsHint(14_200, 19_200))
        reads.answered()
        assertNull(reads.delayMs(19_201))
    }

    @Test fun aFreshWearReportCanRestoreDataInTheBackgroundWithoutWaitingForAnOpenEdge() {
        val reads = session.reads
        reads.close()
        val scan = wearing(2_200)
        val worn = session.observeWear(scan, 2_202)
        reads.observe(scan, 2_202, opening = false, worn = worn, visible = false)
        assertTrue(session.mayRequestAudio(pending, 2_202))
        assertTrue(session.requestAudio(2_202, false))
        assertTrue(reads.consume(2_202))
        reads.started(2_202)
        session.observeWear(wearing(2_700), 2_707)
        reads.ended(2_720)
        session.endReading(2_720)
        assertNull(reads.delayMs(2_721))
        assertFalse(session.observeWear(wearing(2_740), 2_750))
        reads.observe(wearing(2_740), 2_750, opening = false, worn = session.hasRecentWear(2_750), visible = false)
        assertTrue(reads.consume(3_470))
        assertFalse(session.requestAudio(3_470, false))
    }
}
