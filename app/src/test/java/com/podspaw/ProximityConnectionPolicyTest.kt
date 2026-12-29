package com.podspaw

import android.bluetooth.BluetoothProfile
import com.podspaw.data.BluetoothLinks
import com.podspaw.data.BudPosition
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.AacpPacketCodec
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.ModelEvidence
import com.podspaw.protocol.ProximityReads
import com.podspaw.protocol.ReadPublication
import com.podspaw.protocol.BleProximityStatus
import com.podspaw.protocol.BluetoothSession
import com.podspaw.protocol.atDelivery
import com.podspaw.protocol.forProduct
import com.podspaw.service.afterPairingLookup
import com.podspaw.service.mayProbeOnReturn
import com.podspaw.service.mayRefreshRead
import com.podspaw.service.mayRequestAudio
import org.junit.Assert.*
import org.junit.Test

class ProximityConnectionPolicyTest {
    private val session = BluetoothSession().apply {
        begin("A")
        reads.selectTiming(AirPodsModels.AirPodsPro3)
    }
    private val pending = PodsUiState(deviceAddress = "A", links = BluetoothLinks(reading = true, sessionId = 7L))

    private fun wearing(time: Long) = BleProximityStatus(
        "A", "AirPods Pro 3", 96, 97, null,
        leftCharging = false, rightCharging = false, caseCharging = false,
        leftInEar = true, rightInEar = true, lidOpen = false, exactPrecision = true,
        lidReliable = false, sampleMs = time,
    )

    @Test fun aHeadsetAdvertisementAloneCanOnlyNarrowTheAvailableSignals() {
        val raw = wearing(1_000).copy(modelName = "AirPods Max 2", lidOpen = true, lidReliable = true)
        val single = raw.forProduct(null)
        assertTrue(single.hasLiveReading)
        assertEquals(96, single.leftBattery)
        assertNull(single.rightBattery)
        assertFalse(single.lidReliable || single.lidOpen || single.leftInEar || single.rightInEar)
        assertFalse(session.observeWear(single, 1_000))
        assertSame(single, single.forProduct(AirPodsModels.AirPodsMax2))
        assertSame(raw, raw.forProduct(AirPodsModels.AirPodsPro3))
        val ordinary = wearing(1_010)
        assertSame(ordinary, ordinary.forProduct(null))
    }

    @Test fun aConfirmedHeadsetRejectsEarbudWearThatPrecededTheFirstProductReport() {
        assertTrue(session.observeWear(wearing(1_000), 1_000))
        assertTrue(session.mayRequestAudio(pending, 1_001))
        val headset = pending.copy(model = AirPodsModels.AirPodsMax2, modelEvidence = ModelEvidence.DIRECT,
            aacpConnected = true)
        assertFalse(session.mayRequestAudio(headset, 1_002))
        session.begin("A", pressedAt = 1_003)
        assertTrue(session.mayRequestAudio(headset, 1_004))
    }

    @Test fun silentDirectInCaseReportVetoesQueuedAudioEvenBeforeTheMainThreadPublishesIt() {
        val reader = ReadPublication()
        assertTrue(session.observeWear(wearing(1_000), 1_005))
        assertTrue(session.requestAudio(1_005, false))
        reader.position(out = false, inside = true)
        reader.answer()
        assertFalse(reader.publish(false, false))
        assertFalse(session.mayRequestAudio(pending, 1_006, reader.bothInside))
        session.onPosition(out = false, bothInside = true)
        reader.position(out = false, inside = false)
        assertTrue(reader.bothInside)
        // Even if an old wear sample reached the proxy before the position callback.
        assertTrue(session.observeWear(wearing(1_050), 1_150))
        assertFalse(session.mayRequestAudio(pending, 1_150, reader.bothInside))
        session.begin("A", pressedAt = 0L)
        assertFalse(session.mayRequestAudio(pending, 1_155, reader.bothInside))
        reader.position(out = true, inside = false)
        assertTrue(reader.publish(false, false))
        assertTrue(session.mayRequestAudio(pending, 1_159, reader.bothInside))
        assertFalse(ReadPublication().bothInside)
    }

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

    @Test fun bothSingleEarObservationsMustStillBeFreshAtDelivery() {
        for (age in listOf(1_499L, 1_500L, 1_501L)) {
            val s = BluetoothSession().apply { begin("A") }
            val first = wearing(1_000).copy(rightInEar = false)
            assertFalse(s.observeWear(first, 1_010))
            val now = 1_000 + age
            assertEquals(age <= 1_500, s.observeWear(first.copy(sampleMs = 2_000), now))
            assertEquals(age <= 1_500, s.mayRequestAudio(pending, now))
            if (age > 1_500) assertTrue(s.observeWear(first.copy(sampleMs = now + 100), now + 110))
        }
    }

    @Test fun alternatingSidesCannotExtendPreviouslyConfirmedWearForever() {
        fun one(at: Long, left: Boolean) = wearing(at).copy(leftInEar = left, rightInEar = !left)
        for (left in listOf(true, false)) {
            val s = BluetoothSession().apply { begin("A") }
            assertFalse(s.observeWear(one(100, left), 100))
            assertTrue(s.observeWear(one(150, left), 150))
            assertFalse(s.observeWear(one(200, !left), 200))
            assertTrue(s.hasRecentWear(300))
            for (i in 1..20) {
                val at = 200L + i * 100L
                assertFalse(s.observeWear(one(at, if (i % 2 == 1) left else !left), at))
                assertEquals(at <= 1_650, s.hasRecentWear(at))
            }
            assertTrue(s.observeWear(one(2_300, !left), 2_300))
            assertTrue(s.mayRequestAudio(pending, 2_300))
            assertFalse(s.observeWear(wearing(2_400), 2_400))
            assertFalse(s.observeWear(one(3_800, left), 3_800))
            assertTrue(s.hasRecentWear(4_000))
        }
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

    @Test fun aLatchedRemovalCannotAuthorizeNewMusicWhenNoKnownBudIsOutside() {
        for (first in 0..3) for (second in 0..3) {
            val s = BluetoothSession().apply {
                begin("A")
                onPosition(out = true, bothInside = false)
            }
            val payload = byteArrayOf(first.toByte(), second.toByte())
            val reported = requireNotNull(AacpPacketCodec.decodeEarDetection(payload))
            val outside = first in 0..1 || second in 0..1
            val inside = first == 2 && second == 2
            // A partial [inside, missing] report retains the previous presentation.
            val state = pending.copy(aacpConnected = true, earDetection = reported).withLinkState(
                pending.links.copy(position = if (inside) BudPosition.INSIDE else BudPosition.OUTSIDE),
            )
            assertEquals("queued query [$first,$second]", outside, s.mayRequestAudio(state, 100))
            s.onPosition(out = outside, bothInside = inside)
            assertEquals("retry [$first,$second]", outside, s.mayRequestAudio(state, 4_100))
            s.begin("A", pressedAt = 4_110L)
            assertEquals(!inside, s.mayRequestAudio(state, 4_112))
            assertFalse(s.mayRequestAudio(state, 14_110))
        }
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

    @Test fun musicFirstWearCannotBeReusedAsAuthorityWhenTheSystemReleasesMuchLater() {
        session.musicConnected(50)
        assertTrue(session.observeWear(wearing(100), 100))
        session.musicConnected(100)
        assertFalse(session.hasRecentWear(10_000))
        assertFalse(session.requestAudio(10_000, false))
        session.releasedBySystem(12_000)
        assertTrue(session.musicReleased)
        assertTrue(session.observeWear(wearing(12_500), 12_500))
        assertFalse(session.requestAudio(12_500, false))
        session.onPosition(false, true)
        session.onPosition(true, false)
        assertTrue(session.requestAudio(13_000, false))
    }

    @Test fun pixelLongSystemConnectionReservesOneRetryUntilFailure() {
        // 23:56:34.527 requested, still connecting at +4s, failure at +15.097s.
        val time = 10_000L
        assertTrue(session.observeWear(wearing(time), time))
        assertTrue(session.requestAudio(time, false))
        session.musicStartedConnecting("A", time)
        session.endReading(time + 2_704)
        session.observeWear(wearing(time + 3_980), time + 3_982)
        assertFalse(session.requestAudio(time + 4_000, false, retry = true))
        assertFalse(session.musicDisconnected("B", time + 4_500, true))
        session.endReading(time + 11_497)
        session.observeWear(wearing(time + 14_800), time + 14_810)
        assertFalse(session.requestAudio(time + 14_810, false))
        assertTrue(session.musicDisconnected("A", time + 15_097, true))
        assertTrue(session.requestAudio(time + 15_099, false))
        assertFalse(session.musicDisconnected("A", time + 15_150, true))
        session.musicStartedConnecting("A", time + 15_200)
        assertFalse(session.musicDisconnected("A", time + 15_300, true))
        assertFalse(session.requestAudio(time + 15_310, false))
        assertFalse(session.requestAudio(time + 19_100, false, retry = true))
    }

    @Test fun aFailedSystemRequestNeedsFreshUseAndCannotReviveFromOldCallbacks() {
        for (mode in listOf("fresh", "expired", "inside", "user", "playback", "adapter")) {
            val s = BluetoothSession().apply { begin("A") }
            assertTrue(s.observeWear(wearing(100), 100))
            assertTrue(s.requestAudio(100, false))
            s.musicStartedConnecting("A", 100)
            if (mode == "inside") s.onPosition(false, true)
            if (mode == "user") s.invalidate(stopAutomatic = true)
            val at = if (mode == "adapter") 30_000L else 15_000L
            val failed = s.musicDisconnected("A", at, wasConnecting = mode != "playback")
            assertEquals(mode == "fresh" || mode == "expired", failed)
            assertFalse(s.requestAudio(at, false))
            if (mode == "user" || mode == "inside") continue
            val next = at + if (mode == "expired") 3_501 else 150
            s.observeWear(wearing(next), next)
            assertEquals(mode == "fresh", s.requestAudio(next, false))
        }
    }

    @Test fun quickFailureLeavesTheOriginalTimerAndSuccessDisarmsIt() {
        session.onPosition(true, false)
        assertTrue(session.requestAudio(100, false))
        session.musicStartedConnecting("A", 100)
        assertFalse(session.musicDisconnected("A", 1_000, true))
        assertFalse(session.requestAudio(1_001, false))
        assertTrue(session.requestAudio(4_100, false, retry = true))
        session.musicStartedConnecting("A", 4_100)
        session.resetAudio()
        assertFalse(session.musicDisconnected("A", 9_000, true))
        assertFalse(session.requestAudio(9_001, false, retry = true))
    }

    private fun open(time: Long) = wearing(time).copy(
        leftInEar = false, rightInEar = false, leftCharging = true, rightCharging = true,
        lidReliable = true, lidOpen = true, caseBattery = 82,
    )

    @Test fun pairingLookupCanDowngradeAnOpeningOrWearToBatteryOnly() {
        val opening = open(1_000)
        val ticket = session.generation
        assertSame(opening, session.afterPairingLookup(opening, ticket, 4_500, pending, true))
        val hint = checkNotNull(session.afterPairingLookup(opening, ticket, 4_501, pending, true))
        assertTrue(hint.delayed)
        assertFalse(hint.lidReliable || hint.lidOpen)
        assertEquals(82, hint.caseBattery)
        assertEquals(1_000L, hint.sampleMs)
        val lateWear = checkNotNull(session.afterPairingLookup(wearing(1_010), ticket, 4_511, pending, true))
        assertFalse(lateWear.leftInEar || lateWear.rightInEar || session.observeWear(lateWear, 4_511))
        assertFalse(session.requestAudio(4_511, false))
        assertTrue(session.retryFromHint("A", ticket, visible = true, busy = false))
        assertFalse(session.retryFromHint("A", ticket, visible = true, busy = false))
        assertNull(session.afterPairingLookup(open(2_000), ticket, 12_001, pending, true))
    }

    @Test fun aNewlyDelayedScanMustStillQualifyForForegroundRecovery() {
        val opening = open(2_000)
        val ticket = session.generation
        val closed = pending.copy(links = pending.links.copy(caseDismissed = true))
        val answered = pending.copy(aacpConnected = true)
        assertNull(session.afterPairingLookup(opening, ticket, 6_000, closed, true))
        assertNull(session.afterPairingLookup(opening, ticket, 6_000, answered, true))
        assertNull(session.afterPairingLookup(opening, ticket, 6_000, pending, false))
        assertNull(session.afterPairingLookup(opening.copy(address = "B"), ticket, 6_000, pending, true))
        assertNotNull(session.afterPairingLookup(opening, ticket, 6_000, pending, true))
        assertNull(session.afterPairingLookup(opening, ticket, 6_001, pending, true))
        session.invalidate()
        session.begin("A")
        assertNull(session.afterPairingLookup(open(6_002), ticket, 6_003, pending, true))
        assertNotNull(session.afterPairingLookup(open(6_002), session.generation, 6_003, pending, true))
    }

    @Test fun aSlowPairingLookupCannotReleaseManualSuppressionOnAnOldOpening() {
        session.suppressAutomatic(100)
        val ticket = session.generation
        assertFalse(session.observeWhileSuppressed(open(200).copy(lidOpen = false)))
        val opening = open(250)
        assertTrue(session.observeWhileSuppressed(opening))
        assertNull(session.afterPairingLookup(opening, ticket, 3_751, pending, true))
        assertTrue(session.suppressed)
        assertNotNull(session.afterPairingLookup(open(3_800), ticket, 3_809, pending, true))
        assertFalse(session.suppressed)
        assertNull(session.target)
        session.begin("A")
        assertTrue(session.observeLid(true))
        assertFalse(session.observeLid(true))
    }

    @Test fun activityRecreationAndExistingProfilesCannotBypassThreeUnansweredReads() {
        val reads = session.reads
        val linked = BluetoothLinks(music = true, calls = true)
        // Android 17 emulator. Three eight-second timeouts while the case keeps advertising.
        for (start in listOf(1_000L, 9_765L, 20_274L)) {
            reads.observe(open(start), start, start == 1_000L, false, true)
            assertTrue(reads.consume(start))
            reads.started(start)
            assertFalse(session.mayRefreshRead("A", linked, start + 1))
            reads.ended(start + 8_000)
        }
        for (now in listOf(28_500L, 37_281L, 47_000L, 57_000L, 60_034L)) {
            reads.observe(open(now), now, false, false, true)
            assertFalse(session.mayRefreshRead("A", linked, now))
            assertFalse(session.mayRefreshRead("A", linked, now, BluetoothProfile.A2DP))
            assertFalse(session.mayRefreshRead("A", linked, now, BluetoothProfile.HEADSET))
            assertFalse(reads.consume(now))
        }
        assertTrue(session.mayRefreshRead("A", linked.copy(music = false), 60_035, BluetoothProfile.A2DP))
        assertTrue(session.mayRefreshRead("A", linked.copy(calls = false), 60_035, BluetoothProfile.HEADSET))
        assertFalse(session.mayRefreshRead("B", BluetoothLinks(), 60_035, BluetoothProfile.A2DP))
        assertFalse(session.mayRefreshRead("A", linked, 72_034))
        assertTrue(session.mayRefreshRead("A", linked, 72_035))
        reads.close()
        assertFalse(session.mayRefreshRead("A", linked, 90_000))
        reads.observe(open(90_001), 90_001, true, false, true)
        assertTrue(reads.consume(90_001))
    }

    @Test fun refreshRespectsReadCooldownAndExplicitReconnectOwnsAFreshBudget() {
        val reads = session.reads
        val linked = BluetoothLinks(music = true)
        assertTrue(session.mayRefreshRead("A", linked, 100))
        for ((index, end) in listOf(9_000L, 18_000L, 29_000L).withIndex()) {
            reads.started(end - 8_000)
            reads.ended(end)
            val gap = if (index == 0) 750L else 2_500L
            assertFalse(session.mayRefreshRead("A", linked, end + gap - 1))
            assertEquals(index < 2, session.mayRefreshRead("A", linked, end + gap))
        }
        assertFalse(session.mayRefreshRead("A", linked, 41_000))
        assertTrue(session.mayRefreshRead("A", linked, 41_001))
        session.suppressAutomatic(41_100)
        assertFalse(session.mayRefreshRead("A", BluetoothLinks(), 41_200, BluetoothProfile.A2DP))
        session.begin("A", pressedAt = 41_300)
        assertTrue(session.mayRefreshRead("A", linked, 41_301))
    }

    @Test fun foregroundReturnCannotJumpAheadOfRecognizablePro3Signals() {
        val model = AirPodsModels.AirPodsPro3.id
        assertFalse(session.mayProbeOnReturn("A", pending, model, canRecognize = true))
        assertTrue(session.mayProbeOnReturn("A", pending, model, canRecognize = false))
        assertTrue(session.mayProbeOnReturn("A", pending, AirPodsModels.AirPodsPro2USBC.id, true))
        assertFalse(session.mayProbeOnReturn("B", pending, model, false))
        val sending = pending.copy(links = BluetoothLinks(requestingMusic = true))
        assertFalse(session.mayProbeOnReturn("A", sending, model, false))
        val closed = pending.copy(links = BluetoothLinks(caseDismissed = true))
        assertFalse(session.mayProbeOnReturn("A", closed, model, false))
        session.invalidate(stopAutomatic = true)
        assertFalse(session.mayProbeOnReturn("A", pending, model, false))
        session.begin("A", pressedAt = 0L)
        assertFalse(session.mayProbeOnReturn("A", pending, model, false))
        assertTrue(session.requestAudio(1_000, false))
    }

    @Test fun allModelsAndEvidenceLevelsShareOneGateForPassiveReturnAndReadTiming() {
        for (model in AirPodsModels.all) for (evidence in ModelEvidence.entries) {
            val current = pending.copy(model = model, modelEvidence = evidence)
            val verified = model == AirPodsModels.AirPodsPro3 &&
                evidence in setOf(ModelEvidence.PAIRING, ModelEvidence.DIRECT)
            val timing = current.timingModel
            assertEquals(!verified, session.mayProbeOnReturn("A", current, timing?.id, true))
            assertTrue(session.mayProbeOnReturn("A", current, timing?.id, false))
            for (raw in listOf(false, true)) {
                // Even a scan labeled Pro 3 cannot grant timing, nor can the raw bit prove an open.
                val read = ProximityReads()
                read.selectTiming(timing)
                val scan = open(100).copy(lidReliable = false, lidOpen = raw)
                read.observe(scan, 100, false, false, true)
                assertEquals(if (verified) 2_000L else 0L, read.delayMs(100))
                val wear = ProximityReads()
                wear.selectTiming(timing)
                wear.observe(wearing(1_000), 1_000, false, true, false)
                assertEquals(if (verified) 1_500L else 0L, wear.delayMs(1_000))
            }
        }
    }

    @Test fun losingTheModelCancelsAPendingSuggestionButDoesNotResetTheRetryBudget() {
        val reads = session.reads
        reads.observe(open(100).copy(lidReliable = false), 100, false, false, false)
        assertEquals(2_000L, reads.delayMs(100))
        reads.selectTiming(null)
        assertNull(reads.delayMs(2_100))
        reads.observe(open(2_200), 2_200, true, false, true)
        assertTrue(reads.consume(2_200))
        reads.started(2_200)
        reads.ended(3_000)
        reads.selectTiming(AirPodsModels.AirPodsPro3)
        reads.observe(open(3_100), 3_100, false, false, true)
        assertEquals(650L, reads.delayMs(3_100))
        assertTrue(reads.consume(3_750))
    }

    @Test fun anUnreliableLidBitAloneNeverRequestsABackgroundReadEvenWithoutSpecialTiming() {
        val reads = ProximityReads()
        val scan = open(100).copy(lidReliable = false, lidOpen = true, rightCharging = false)
        reads.observe(scan, 100, false, false, false)
        assertNull(reads.delayMs(100))
        reads.observe(scan.copy(sampleMs = 200), 200, false, false, true)
        assertTrue(reads.consume(200))
    }

    @Test fun pixelColdRemovalDoesNotStartADataReadBeforeWear() {
        // Elapsed from the first 23:56:29.203 scan. The original early probe was
        // followed by one 20.24 s Android connection, even across three sockets.
        val first = 10_000L
        val charging = open(first).copy(lidReliable = false)
        val leftOnly = charging.copy(rightBattery = null, rightCharging = false)
        val out = charging.copy(leftCharging = false, rightCharging = false, caseBattery = null)
        val scans = listOf(
            0L to charging,
            1_104L to leftOnly,
            3_051L to out.copy(rightBattery = null),
            3_842L to out,
            4_555L to out.copy(leftInEar = true),
            5_300L to out.copy(leftInEar = true),
        )
        val reads = session.reads
        var requests = 0
        var time = first
        for ((elapsed, report) in scans) {
            val now = first + elapsed
            while (time < now) {
                assertFalse("premature timer at $time", reads.consume(time))
                time += 10
            }
            val scan = report.copy(sampleMs = now)
            val worn = session.observeWear(scan, now)
            if (worn && session.requestAudio(now, false)) requests++
            reads.observe(scan, now, opening = false, worn = worn, visible = true)
            assertFalse("probe raced music at +$elapsed", reads.consume(now))
        }
        assertEquals(1, requests)
        assertTrue(session.mayRequestAudio(pending, first + 5_300))
        // A real Android connection (or an explicit request) starts reading immediately.
        reads.started(first + 5_410)
        assertNull(reads.delayMs(first + 5_411))
        reads.answered()
        assertFalse(reads.consume(first + 6_900))
    }

    @Test fun unknownLidNeverTrustsTheRawBitAndStableChargingStillGetsOneSilentRead() {
        for (rawLid in listOf(false, true)) {
            val reads = BluetoothSession().apply { begin("A") }.reads
            reads.selectTiming(AirPodsModels.AirPodsPro3)
            val nearby = open(1_000).copy(lidReliable = false, lidOpen = rawLid)
            reads.observe(nearby, 1_004, false, false, false)
            assertEquals(1_996L, reads.delayMs(1_004))
            assertFalse(reads.allowsHint(1_010, 2_200))
            for (time in 1_100L..2_999L step 100) {
                reads.observe(nearby.copy(sampleMs = time), time, false, false, false)
                assertFalse(reads.consume(time))
            }
            assertTrue(reads.consume(3_000))
            assertFalse(reads.consume(3_001))
            assertFalse(session.requestAudio(3_001, false))
        }
    }

    @Test fun partialRemovalInTheBackgroundPostponesOnlyAnExistingProbe() {
        val reads = session.reads
        val unknown = open(1_000).copy(lidReliable = false)
        val single = unknown.copy(rightBattery = null, rightCharging = false)
        reads.observe(single, 1_001, false, false, false)
        assertNull(reads.delayMs(1_001))
        reads.observe(unknown.copy(sampleMs = 1_200), 1_205, false, false, false)
        reads.observe(single.copy(sampleMs = 2_050), 2_060, false, false, false)
        assertEquals(4_000L, reads.delayMs(3_200))
        assertFalse(reads.consume(3_200))
        assertFalse(reads.consume(7_200))
    }

    @Test fun aRealOpenOrAnExistingLinkDoesNotWaitForAnUncertainProbe() {
        val reads = session.reads
        val charging = open(1_000).copy(lidReliable = false)
        reads.observe(charging, 1_000, false, false, true)
        assertEquals(2_000L, reads.delayMs(1_000))
        reads.observe(open(1_180), 1_183, true, false, true)
        assertTrue(reads.consume(1_183))
        reads.started(1_183)
        reads.observe(charging.copy(sampleMs = 1_700), 1_700, false, false, true)
        assertNull(reads.delayMs(1_700))
        reads.answered()
        assertNull(reads.delayMs(3_000))
    }

    @Test fun wearCanMoveAPendingProbeForwardAndTheFallbackDoesNotSlide() {
        val reads = session.reads
        val out = wearing(1_000).copy(leftInEar = false, rightInEar = false)
        reads.observe(out, 1_005, false, false, true)
        assertEquals(5_995L, reads.delayMs(1_005))
        reads.observe(wearing(1_200), 1_205, false, true, true)
        assertEquals(1_500L, reads.delayMs(1_205))
        reads.observe(wearing(2_200), 2_205, false, true, true)
        assertEquals(500L, reads.delayMs(2_205))
        assertFalse(reads.consume(2_704))
        assertTrue(reads.consume(2_705))
    }

    @Test fun unconfirmedRemovalWaitsForFreshEvidenceAndCloseCancelsTheTimer() {
        val reads = session.reads
        val out = wearing(1_000).copy(leftInEar = false, rightInEar = false)
        reads.observe(out, 1_005, false, false, true)
        assertFalse(reads.consume(7_000))
        reads.observe(out.copy(sampleMs = 7_010), 7_011, false, false, true)
        assertTrue(reads.consume(7_011))
        assertFalse(session.requestAudio(7_011, false))
        reads.close()
        reads.observe(open(7_020), 7_024, true, false, true)
        assertTrue(reads.consume(7_024))
        reads.close()
        reads.observe(wearing(8_000), 8_000, false, true, true)
        reads.close()
        assertNull(reads.delayMs(9_500))
        assertFalse(reads.consume(9_500))
    }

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

    @Test fun pixelBusyOpeningUsesTheLatestReliableSampleWithoutChangingTheCooldown() {
        // 18:20:15.213. At timeout the first opening was 3523 ms old and the second
        // 2696 ms old. After the existing cooldown this left just 54 ms for dispatch.
        val end = 10_000L
        for (delay in listOf(750L, 804L, 805L)) {
            val owner = BluetoothSession().apply { begin("A") }
            val reads = owner.reads
            reads.selectTiming(AirPodsModels.AirPodsPro3)
            reads.started(end - 8_000)
            owner.observeLid(false)
            reads.close()
            for (age in listOf(3_523L, 2_696L)) {
                val sample = end - age
                reads.observe(open(sample), sample + 2, owner.observeLid(true), false, true)
            }
            assertNull(reads.delayMs(end - 1))
            reads.ended(end)
            assertEquals(750L, reads.delayMs(end))
            assertFalse(reads.consume(end + 749))
            assertEquals(delay <= 804, reads.consume(end + delay))
            assertFalse(reads.consume(end + delay + 1))
            assertFalse(owner.requestAudio(end + delay, false))
        }
    }

    @Test fun aBusyReadCannotRefreshFromAnUnrelatedOrExpiredOpening() {
        val next = open(7_304)
        for (scan in listOf(
            next.copy(delayed = true), next.copy(lidReliable = false), next.copy(lidOpen = false),
            next.copy(address = "B"), next.copy(leftBattery = null, rightBattery = null, caseFromCache = true),
        )) {
            val reads = ProximityReads()
            reads.started(2_000)
            reads.observe(open(6_477), 6_479, true, false, true)
            reads.observe(scan, 7_306, false, false, true)
            reads.ended(10_000)
            assertFalse(reads.consume(10_750))
        }
        for (prior in listOf(open(3_000), wearing(6_477))) {
            val reads = ProximityReads()
            reads.started(2_000)
            reads.observe(prior, 6_478, prior.lidReliable, !prior.lidReliable, true)
            reads.observe(next, 7_306, false, false, true)
            reads.ended(10_000)
            assertFalse(reads.consume(10_750))
        }
    }

    @Test fun firstRealOpeningAfterThreeStartupTimeoutsStillGetsOneBoundedBurst() {
        for (model in listOf(null, AirPodsModels.AirPodsPro3)) {
            val reads = ProximityReads().apply { selectTiming(model) }
            // Android 17 kept its music link while the app checked the device before any scan.
            for (start in listOf(1_000L, 16_480L, 33_316L)) {
                reads.started(start)
                reads.ended(start + 8_000)
            }
            val attempts = mutableListOf<Long>()
            for (now in 50_727L..100_727L step 100) {
                reads.observe(open(now), now, now == 50_727L, false, true)
                if (reads.consume(now)) {
                    attempts += now
                    reads.started(now)
                    reads.ended(now + 10)
                }
            }
            assertEquals(listOf(50_727L, 51_527L, 54_127L), attempts)
            assertFalse(reads.allowsRefresh(100_728))
        }
    }

    @Test fun firstUsePreservesSocketCooldownAndCannotBeRearmedBySwitchingEvidence() {
        for (wearFirst in listOf(false, true)) {
            val reads = ProximityReads().apply { selectTiming(AirPodsModels.AirPodsPro3) }
            for (end in listOf(9_000L, 19_000L, 30_000L)) {
                reads.started(end - 8_000)
                reads.ended(end)
            }
            // Neither a delayed hint nor an uncertain lid can reset the exhausted budget.
            reads.observe(open(30_001).copy(delayed = true), 30_002, true, false, true)
            reads.observe(open(30_020).copy(lidReliable = false), 30_021, false, false, true)
            assertNull(reads.delayMs(32_500))
            val use = if (wearFirst) wearing(30_100) else open(30_100)
            reads.observe(use, 30_100, !wearFirst, wearFirst, true)
            assertFalse(reads.allowsRefresh(32_499))
            assertFalse(reads.consume(32_499))
            assertTrue(reads.consume(32_500))
            for ((index, start) in listOf(32_500L, 33_500L, 36_500L).withIndex()) {
                reads.started(start)
                reads.ended(start + 100)
                val next = start + if (index == 0) 1_000L else 3_000L
                val wear = (index % 2 == 0) != wearFirst
                reads.observe(if (wear) wearing(next) else open(next), next, !wear, wear, true)
                assertEquals(index < 2, reads.consume(next))
            }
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

    @Test fun lateBatteryAfterARealGapCanRetryOnceWithAndroidMusicStillConnected() {
        val reads = session.reads
        for (end in listOf(9_000L, 17_765L, 28_500L)) {
            reads.started(end - 8_000)
            reads.observe(open(end - 100), end - 100, false, false, true)
            reads.ended(end)
        }
        // Delivery past the quiet interval does not turn an old sample into a new one.
        assertFalse(reads.allowsHint(39_000, 44_000))
        assertFalse(reads.allowsHint(40_500, 45_500))
        assertTrue(reads.allowsHint(40_501, 45_501))
        fun retry(sample: Long): Boolean {
            val scan = requireNotNull(open(sample).atDelivery(sample + 5_000))
            assertTrue(scan.delayed)
            assertFalse(scan.lidReliable || scan.lidOpen)
            return session.acceptHint("A", session.generation, sample, visible = true, connected = false) &&
                reads.allowsHint(sample, sample + 5_000) &&
                session.retryFromHint("A", session.generation, visible = true, busy = false)
        }
        assertTrue(retry(41_000))
        assertFalse(retry(42_000))
        assertFalse(reads.consume(47_000))
        assertFalse(session.requestAudio(47_000, false))
        reads.close()
        assertFalse(retry(80_000))
    }

    @Test fun latestSampleAndActualDispatchTimeBothBoundLateRecovery() {
        val reads = session.reads
        for (end in listOf(9_000L, 18_000L, 29_000L)) {
            reads.started(end - 8_000)
            reads.ended(end)
        }
        reads.observe(open(30_000).copy(lidReliable = false), 30_000, false, false, true)
        assertFalse(reads.allowsHint(42_000, 47_000))
        assertTrue(reads.allowsHint(42_001, 52_001))
        assertFalse(reads.allowsHint(42_001, 52_002))
        assertFalse(ProximityReads().allowsHint(0, 1))
        assertFalse(ProximityReads().allowsHint(20, 19))
    }

    @Test fun liveReportsBridgeTwoLateHintsWithoutGrantingAnotherSilentRead() {
        val ticket = session.generation
        assertTrue(session.acceptHint("A", ticket, 1_000, true, false))
        assertTrue(session.retryFromHint("A", ticket, true, false))
        session.reads.started(6_000)
        val scan = open(10_000).copy(lidReliable = false)
        session.reads.observe(scan, 10_000, false, false, true)
        session.reads.ended(14_000)
        assertTrue(session.acceptHint("A", ticket, 15_000, true, false))
        assertTrue(session.reads.allowsHint(15_000, 20_000))
        assertFalse(session.retryFromHint("A", ticket, true, false))
        assertFalse(session.reads.hasRecentSignal(20_000))
        assertTrue(session.acceptHint("A", ticket, 27_001, true, false))
        assertTrue(session.retryFromHint("A", ticket, true, false))
    }

    @Test fun lateHintsCannotManufactureAQuietGapBetweenTwoLiveSamples() {
        val reads = session.reads
        for (end in listOf(9_000L, 18_000L, 29_000L)) {
            reads.started(end - 8_000)
            reads.observe(open(end - 100), end - 100, false, false, true)
            reads.ended(end)
        }
        for (sample in listOf(39_000L, 49_000L, 59_000L)) {
            assertTrue(session.acceptHint("A", session.generation, sample, true, false))
            assertFalse(reads.allowsHint(sample, sample + 5_000))
            assertFalse(reads.allowsRefresh(sample + 5_000))
        }
        reads.observe(open(66_000), 66_001, false, false, true)
        assertFalse(reads.consume(66_001))
        reads.observe(open(78_001), 78_002, false, false, true)
        assertTrue(reads.consume(78_002))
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
        assertFalse(reads.consume(2_202))
        assertEquals(1_500L, reads.delayMs(2_202))
        // A real link immediately bypasses the fallback delay.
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
