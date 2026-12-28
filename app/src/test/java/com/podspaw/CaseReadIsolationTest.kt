package com.podspaw

import com.podspaw.data.BluetoothLinks
import com.podspaw.data.BudPosition
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.AirPodsDeviceInfo
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.BleProximityStatus
import com.podspaw.protocol.BluetoothSession
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.ReadPublication
import com.podspaw.service.ReadIntent
import com.podspaw.service.ForegroundScanWait
import com.podspaw.service.closeReadIfDismissed
import com.podspaw.service.dropClassicLink
import com.podspaw.service.mayProbeOnReturn
import com.podspaw.service.mayRequestAudio
import com.podspaw.service.takeReadyRead
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class CaseReadIsolationTest {
    private val repo = PodsRepository
    private val oldClock = repo.elapsedMs
    private val session = BluetoothSession()
    private var now = 10_000L
    private val data get() = repo.state.value
    private val inside = EarDetectionState(leftInCase = true, rightInCase = true)
    private val model = AirPodsModels.AirPodsPro3
    private fun scan(reliable: Boolean = false, open: Boolean = false) = BleProximityStatus(
        "A", model.name, 100, 99, 81, true, true, false, false, false, open, true,
        lidReliable = reliable, sampleMs = now,
    )

    @Before fun setUp() {
        repo.onDisconnected()
        repo.stopObservingPairings()
        repo.elapsedMs = { now }
    }

    @After fun tearDown() {
        repo.onDisconnected()
        repo.stopObservingPairings()
        repo.elapsedMs = oldClock
    }

    private fun enterCase(standby: Boolean) {
        session.begin("A")
        repo.selectTarget("A", model.name)
        repo.updateLinks { it.copy(sessionId = session.generation, music = true, calls = true) }
        session.reads.started(now)
        repo.onConnected(model.name, "A", model, confirmedData = true, initialEar = inside, initialEarAt = now,
            initialReadings = listOf(BatteryComponent.LEFT, BatteryComponent.RIGHT).map {
                BatteryReading(it, 100, BatteryStatus.CHARGING) to now
            })
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(modelNumber = "A3065"))
        session.reads.answered()
        now += 1_300
        if (standby) repo.updateEarDetection(inside)
        now += 165
        repo.updateEarDetection(inside)
        assertEquals(standby, data.caseAtRest)
        assertFalse(session.mayRequestAudio(data, now))
        assertTrue(data.links.music && data.links.calls)
        assertFalse(data.mediaAvailable)
    }

    private fun endReader() {
        repo.finishReading("A", false)
        session.reads.ended(now)
        session.endReading(now)
        assertTrue(data.links.music && data.links.calls)
        assertFalse(data.aacpConnected)
    }

    private fun nearbyRead(): Boolean {
        if (session.target == null) {
            session.begin("A")
            repo.selectTarget("A", model.name)
            repo.updateLinks { it.copy(sessionId = now) }
        }
        val status = scan(true, true)
        val edge = session.observeLid(true)
        repo.onBleProximityUpdate(status, discover = true)
        session.reads.observe(status, now, edge, worn = false, visible = true)
        if (session.takeReadyRead("A", data, now, eligible = true, busy = false) == null) return false
        session.reads.started(now)
        repo.markReading("A")
        return true
    }

    @Test fun idleClassicDisconnectDoesNotRestartAContinuousOpening() {
        // Android 17 virtual accessory refusing the channel. The system drops the otherwise
        // idle classic link four seconds later while advertisements continue every 230 ms.
        var count = 0
        var nextLoss = Long.MAX_VALUE
        repeat(270) {
            if (now >= nextLoss) {
                session.dropClassicLink("A", now, automatic = true)
                nextLoss = Long.MAX_VALUE
            }
            if (nearbyRead()) {
                count++
                repo.finishReading("A", failed = true)
                session.reads.ended(now + 35)
                nextLoss = now + 4_050
            }
            now += 230
        }
        assertEquals(3, count)
        assertTrue(data.proximityOnly)
        assertFalse(data.aacpConnected || data.mediaAvailable || session.mayRequestAudio(data, now))
        session.observeLid(false)
        repo.onBleProximityUpdate(scan(true, false))
        assertTrue(session.closeReadIfDismissed(data))
        now += 200
        assertTrue(nearbyRead())
    }

    @Test fun lossBeforeOrAfterTheFailedReaderCallbackCountsOnceAndKeepsOnlyFreshNearbyData() {
        for (readerFirst in listOf(false, true)) {
            session.invalidate()
            repo.onDisconnected()
            now += 20_000
            assertTrue(nearbyRead())
            val reader = session.generation
            val uiSession = data.links.sessionId
            now += 50
            if (readerFirst) {
                repo.finishReading("A", failed = true)
                session.reads.ended(now)
            }
            session.dropClassicLink("A", now, automatic = true)
            assertFalse(session.current("A", reader))
            assertFalse(session.isCurrentSample(session.generation, now))
            assertTrue(data.proximityOnly)
            assertFalse(data.links.reading || data.aacpConnected || data.mediaAvailable)
            assertNotEquals(uiSession, data.links.sessionId)
            assertEquals(81, data.caseBattery.level)
            assertFalse(data.caseBattery.historical)
            assertNull(session.reads.delayMs(now + 750))
            now += 749
            assertFalse(nearbyRead())
            now++
            assertTrue(nearbyRead())
        }
    }

    @Test fun expiredDisplayCannotEraseTheLimitButAQuietGapCan() {
        repeat(3) {
            assertTrue(nearbyRead())
            repo.finishReading("A", failed = true)
            session.reads.ended(now + 1)
            now += 2_600
        }
        now += 1_000
        session.dropClassicLink("A", now, automatic = true)
        assertFalse(data.proximityOnly || data.links.discovered || data.bleLidOpen)
        assertTrue(data.caseBattery.historical)
        now++
        assertFalse(nearbyRead())
        assertTrue(data.proximityOnly)
        now += 12_000
        assertFalse(nearbyRead())
        now += 12_001
        assertTrue(nearbyRead())
    }

    @Test fun onlyAnAutomaticUnansweredProbeCanKeepNearbyDataOnClassicLoss() {
        for (condition in listOf("off", "music", "calls", "user", "answered", "closed", "suppressed", "expired")) {
            session.invalidate()
            repo.onDisconnected()
            now += 20_000
            assertTrue(nearbyRead())
            when (condition) {
                "music" -> repo.updateLinks { it.copy(music = true) }
                "calls" -> repo.updateLinks { it.copy(calls = true) }
                "user" -> session.begin("A", now)
                "answered" -> {
                    session.reads.answered()
                    repo.onConnected(model.name, "A", model, confirmedData = true)
                }
                "closed" -> repo.onBleProximityUpdate(scan(true, false))
                "suppressed" -> session.suppressAutomatic(now)
                "expired" -> now += 12_001
            }
            session.dropClassicLink("A", now, automatic = condition != "off")
            assertFalse(condition, data.proximityOnly || data.aacpConnected || data.links.discovered)
            assertFalse(condition, session.reads.awaitingReply || session.manual)
            assertEquals(condition, condition == "suppressed", session.suppressed)
            if (!session.suppressed) assertNull(condition, session.target)
        }
    }

    @Test fun aQueuedOpenExpiresBeforeBackgroundPublicationWithoutInvalidatingTimelyData() {
        repo.selectTarget("A", model.name)
        repo.onBleProximityUpdate(scan(true, true), discover = true)
        assertTrue(repo.hasFreshOpen("A"))
        assertFalse(repo.hasFreshOpen("B"))
        val first = ReadPublication(now)
        now += 3_499
        assertTrue(repo.hasFreshOpen("A"))
        now++
        assertFalse(repo.hasFreshOpen("A"))
        assertEquals(4_500L, first.remainingMs(now))
        first.answer()
        assertFalse(first.publish(false, repo.hasFreshOpen("A")))
        now += 10_000
        assertNull(first.remainingMs(now))
        assertTrue(first.publish(true, false))
        val second = ReadPublication(now)
        second.answer()
        repo.onBleProximityUpdate(scan(true, true), discover = true)
        now++
        repo.onBleProximityUpdate(scan(), discover = true)
        assertTrue(data.links.caseOpenHint)
        assertFalse(second.publish(false, repo.hasFreshOpen("A")))
        now++
        repo.onBleProximityUpdate(scan(true, true), discover = true)
        assertTrue(second.publish(false, repo.hasFreshOpen("A")))
    }

    @Test fun aRepeatOpenAfterAGapCanPublishTheExistingAnswerWithoutRenewingARead() {
        for (expired in listOf(false, true)) {
            session.begin("A")
            repo.selectTarget("A", model.name)
            val reader = ReadPublication(now)
            assertTrue(session.observeLid(true))
            repo.onBleProximityUpdate(scan(true, true), discover = true)
            session.reads.started(now)
            if (expired) now += 3_500 else {
                now++
                repo.onBleProximityUpdate(scan())
            }
            reader.answer()
            session.reads.answered()
            assertFalse(reader.publish(false, repo.hasFreshOpen("A")))
            now++
            assertFalse(session.observeLid(true))
            repo.onBleProximityUpdate(scan(true, true))
            assertTrue(reader.publish(false, repo.hasFreshOpen("A")))
            assertFalse(reader.publish(false, repo.hasFreshOpen("A")))
            assertNull(session.reads.delayMs(now))
            assertFalse(session.mayRequestAudio(data, now))
            session.invalidate()
            repo.onDisconnected()
        }
    }

    @Test fun deadlinesApplyToFirstAnswerOnlyAndDismissalDefeatsOlderButtonIntent() {
        val reader = ReadPublication(10_000)
        assertEquals(1L, reader.remainingMs(17_999))
        assertEquals(0L, reader.remainingMs(18_000))
        assertEquals(0L, reader.remainingMs(18_001))
        val manual = ReadPublication(10_000)
        manual.requestFromButton()
        manual.answer()
        assertFalse(manual.publish(false, true, dismissed = true))
        assertTrue(manual.publish(false, false))
    }

    @Test fun batteryOnlyAfterVisualStandbyRetainsTheSameRetryAsNoStandby() {
        for (hint in listOf(false, true)) for (wait in listOf(100L, 5_001L)) {
            enterCase(hint)
            now += 20
            repo.onBleProximityUpdate(scan(), discover = true)
            assertFalse(session.closeReadIfDismissed(data))
            assertEquals(hint, data.caseAtRest)
            assertNull(session.reads.delayMs(now))
            endReader()
            now += wait
            repo.refreshReadings()
            assertEquals(hint && wait < 5_000, data.caseAtRest)
            assertNull(session.reads.delayMs(now))
            val packet = scan()
            repo.onBleProximityUpdate(packet, discover = true)
            assertFalse(session.closeReadIfDismissed(data))
            session.reads.selectTiming(repo.timingModelFor("A"))
            session.reads.observe(packet, now, opening = false, worn = false, visible = true)
            val remaining = (750 - wait).coerceAtLeast(0)
            assertEquals(remaining, session.reads.delayMs(now))
            now += remaining
            assertEquals(ReadIntent.SILENT, session.takeReadyRead("A", data, now, true, false))
            assertNull(session.takeReadyRead("A", data, now, true, false))
            assertFalse(session.requestAudio(now, false))
            assertFalse(session.mayRequestAudio(data, now))
            session.invalidate()
            repo.onDisconnected()
            now += 20_000
        }
    }

    @Test fun reopeningWhileTheAnsweredReaderIsStillAliveDoesNotStrandTheNextRead() {
        enterCase(standby = false)
        now += 30
        assertFalse(session.observeLid(false))
        repo.onBleProximityUpdate(scan(reliable = true))
        assertTrue(session.closeReadIfDismissed(data))
        now += 200
        val open = scan(true, true)
        assertTrue(session.observeLid(true))
        repo.onBleProximityUpdate(open, discover = true)
        assertFalse(session.closeReadIfDismissed(data))
        // No new probe: the old socket has already replied and just stays open.
        assertTrue(data.aacpConnected)
        assertNull(session.reads.delayMs(now))
        now += 100
        endReader()
        now += 10
        assertFalse(session.observeLid(true))
        session.reads.observe(scan(true, true), now, opening = false, worn = false, visible = true)
        assertEquals(740L, session.reads.delayMs(now))
        now += 740
        assertTrue(session.reads.allowsHint(now - 1, now))
        assertEquals(ReadIntent.OPEN, session.takeReadyRead("A", data, now, eligible = true, busy = false))
        assertFalse(session.requestAudio(now, false))
    }

    @Test fun anOpeningSampledBeforeTeardownClearsTheClosureButCannotPayForAnotherRead() {
        enterCase(standby = false)
        session.observeLid(false)
        session.reads.close()
        now += 50
        val opening = scan(true, true)
        now += 10
        endReader()
        now += 10
        assertTrue(session.observeLid(true))
        session.reads.observe(opening, now, opening = true, worn = false, visible = true)
        assertNull(session.reads.delayMs(now))
        now += 10
        session.reads.observe(scan(true, true), now, opening = false, worn = false, visible = true)
        assertTrue(session.reads.consume(now))
    }

    @Test fun confirmedUseCanReleaseAContextClosedBeforeTheLastDirectReport() {
        for (direct in listOf(false, true)) {
            session.invalidate()
            session.begin("A")
            session.reads.close()
            if (direct) session.onPosition(true, false) else {
                val worn = scan().copy(leftCharging = false, rightCharging = false, leftInEar = true, rightInEar = true)
                assertTrue(session.observeWear(worn, now))
            }
            assertNull(session.reads.delayMs(now))
            session.reads.ended(now)
            now += 800
            assertTrue(session.reads.allowsHint(now - 1, now))
        }
    }

    @Test fun aLidlessReadingAloneCannotReopenAClosedReader() {
        enterCase(standby = false)
        assertFalse(session.observeLid(false))
        repo.onBleProximityUpdate(scan(reliable = true))
        assertTrue(session.closeReadIfDismissed(data))
        endReader()
        now += 1_500
        session.reads.observe(scan(), now, opening = false, worn = false, visible = true)
        assertNull(session.reads.delayMs(now))
        assertFalse(session.reads.allowsHint(now - 1, now))
    }

    @Test fun conflictingWearBitsWithBothChargingCannotLiftAClosureForAStartupProbe() {
        enterCase(standby = false)
        session.observeLid(false)
        repo.onBleProximityUpdate(scan(reliable = true))
        assertTrue(session.closeReadIfDismissed(data))
        endReader()
        for (reliable in listOf(false, true)) for (mask in 1..3) {
            now += 120
            val conflict = scan(reliable).copy(leftInEar = mask and 1 != 0, rightInEar = mask and 2 != 0)
            repo.onBleProximityUpdate(conflict, discover = true)
            assertFalse(session.mayProbeOnReturn("A", data, model.id, canRecognize = false))
            assertTrue(session.closeReadIfDismissed(data))
            assertTrue(data.caseAtRest)
            assertFalse(data.links.discovered || session.mayRequestAudio(data, now))
        }
        now += 120
        assertTrue(session.observeLid(true))
        repo.onBleProximityUpdate(scan(true, true).copy(leftInEar = true), discover = true)
        assertTrue(repo.hasFreshOpen("A"))
        assertFalse(data.caseAtRest)
        assertTrue(session.mayProbeOnReturn("A", data, model.id, canRecognize = false))
        assertFalse(session.mayRequestAudio(data, now))
    }

    @Test fun aSingleChargingSideCanDisagreeWithWearWithoutAuthorizingMusic() {
        // Pixel clip: two opening reports 74 ms apart flagged the charging left side as worn.
        // The direct position 362 ms after the first scan put the right side in the ear.
        session.begin("A")
        repo.selectTarget("A", model.name)
        val start = now
        for (offset in listOf(0L, 74L)) {
            now = start + offset
            val report = scan(true, true).copy(
                rightBattery = 100, caseBattery = 78, rightCharging = false, leftInEar = true,
            )
            repo.onBleProximityUpdate(report, discover = true)
            assertTrue(repo.hasFreshOpen("A"))
            assertFalse(session.observeWear(report, now))
            assertFalse(session.mayRequestAudio(data, now))
            assertEquals(BudPosition.UNKNOWN, data.links.position)
        }
        now = start + 362
        val rightWorn = EarDetectionState(leftInCase = true, rightInEar = true)
        repo.onConnected(model.name, "A", model, confirmedData = true, initialEar = rightWorn, initialEarAt = now)
        session.onPosition(out = true, bothInside = false)
        assertEquals(rightWorn, data.earDetection)
        assertTrue(session.mayRequestAudio(data, now))
    }

    @Test fun aLateBatteryHintCanRecoverOnceUntilARealClose() {
        enterCase(standby = true)
        repo.onBleProximityUpdate(scan(), discover = true)
        assertFalse(session.closeReadIfDismissed(data))
        endReader()
        val sample = now + 1
        now += 5_100
        repo.refreshReadings()
        assertTrue(session.reads.allowsHint(sample, now))
        assertTrue(session.acceptHint("A", session.generation, sample, true, false))
        assertTrue(session.retryFromHint("A", session.generation, true, false))
        assertFalse(session.retryFromHint("A", session.generation, true, false))
        repo.onBleProximityUpdate(scan(reliable = true), discover = true)
        assertTrue(session.closeReadIfDismissed(data))
        now += 5_100
        repo.onBleProximityUpdate(scan(), discover = true)
        assertTrue(session.closeReadIfDismissed(data))
        assertFalse(session.reads.allowsHint(now - 4_000, now))
        assertFalse(session.mayProbeOnReturn("A", data, model.id, false))
        assertFalse(session.mayRequestAudio(data, now))
    }

    @Test fun aFailedForegroundRegistrationRestoresOnlyTheDeferredCheckOnce() {
        val wait = ForegroundScanWait()
        val target = PodsUiState(deviceAddress = "A")
        fun attempt(
            address: String = "A",
            reader: Long = 1,
            state: PodsUiState = target,
            visible: Boolean = true,
            busy: Boolean = false,
            scanner: Boolean = false,
        ) = wait.takeFallback(address, session, reader, state, visible, busy, scanner)
        assertFalse(attempt())
        wait.defer("A", session, 1)
        assertFalse(attempt("B"))
        assertTrue(attempt())
        assertFalse(attempt())
        assertFalse(session.requestAudio(now, false))
        val blocked = listOf<() -> Boolean>(
            { attempt(reader = 2) }, { attempt(visible = false) }, { attempt(busy = true) },
            { attempt(scanner = true) }, { attempt(state = target.copy(aacpConnected = true)) },
            { attempt(state = target.copy(links = BluetoothLinks(caseDismissed = true))) },
            { attempt(state = target.copy(links = BluetoothLinks(requestingMusic = true))) },
        )
        for (run in blocked) {
            wait.defer("A", session, 1)
            assertFalse(run())
            assertFalse(attempt())
        }
        wait.defer("A", session, 1)
        wait.clear()
        assertFalse(attempt())
        wait.defer("A", session, 1)
        session.begin("A")
        assertFalse(attempt())
        wait.defer("A", session, 1)
        session.invalidate(stopAutomatic = true)
        assertFalse(attempt())
    }

    @Test fun aConfirmedHeadsetHasNoEarbudCaseEvenIfTheRawLidBitChanges() {
        val max = AirPodsModels.AirPodsMax
        session.begin("A")
        repo.selectTarget("A", max.name)
        repo.onConnected(max.name, "A", max, confirmedData = true)
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(modelNumber = max.modelNumbers.first()))
        for (open in listOf(false, true, false)) {
            now++
            repo.onBleProximityUpdate(scan(true, open).copy(modelName = max.name), discover = true)
            assertFalse(data.links.lidKnown || data.bleLidOpen || data.links.caseOpenHint)
            assertFalse(session.closeReadIfDismissed(data))
        }
    }

    @Test fun aRetainedOpenLabelDoesNotElevateSilentReadsAndBusyChecksDoNotConsumeTheSample() {
        session.begin("A")
        val label = PodsUiState(deviceAddress = "A", links = BluetoothLinks(caseOpenHint = true))
        session.reads.observe(scan(), now, false, false, true)
        assertNull(session.takeReadyRead("A", label, now, false, false))
        assertNull(session.takeReadyRead("A", label, now, true, true))
        assertNull(session.takeReadyRead("B", label, now, true, false))
        assertNull(session.takeReadyRead("A", label.copy(deviceAddress = "B"), now, true, false))
        assertNull(session.takeReadyRead("A", label.copy(aacpConnected = true), now, true, false))
        assertNull(session.takeReadyRead("A", label.copy(previewDemoMode = true), now, true, false))
        assertEquals(ReadIntent.SILENT, session.takeReadyRead("A", label, now, true, false))
        now++
        session.reads.observe(scan(true, true), now, true, false, true)
        val open = label.copy(links = label.links.copy(lidKnown = true), bleLidOpen = true)
        assertEquals(ReadIntent.OPEN, session.takeReadyRead("A", open, now, true, false))
        now++
        session.reads.observe(scan(), now, false, false, true)
        assertNull(session.takeReadyRead("A", label, now + 3_501, true, false))
        session.invalidate(stopAutomatic = true)
        assertFalse(session.mayProbeOnReturn("A", label, model.id, false))
        assertNull(session.takeReadyRead("A", label, now, true, false))
    }
}
