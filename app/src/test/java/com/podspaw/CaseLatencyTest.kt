package com.podspaw

import com.podspaw.data.BluetoothLinks
import com.podspaw.data.BudPosition
import com.podspaw.data.DisconnectReason
import com.podspaw.data.PodsRepository
import com.podspaw.data.closedWithBudsInside
import com.podspaw.feature.dashboard.DashboardStatus
import com.podspaw.feature.dashboard.toBatteryBentoSlice
import com.podspaw.feature.dashboard.toHeroStageSlice
import com.podspaw.feature.dashboard.toEntryPortalSlice
import com.podspaw.feature.dashboard.toSmartAudioSlice
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.AirPodsDeviceInfo
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.BleProximityStatus
import com.podspaw.protocol.BluetoothSession
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.atDelivery
import com.podspaw.service.ProfileQueries
import com.podspaw.service.ReconnectRequest
import com.podspaw.service.ReconnectTarget
import com.podspaw.service.dropClassicLink
import com.podspaw.service.mayProbeOnReturn
import com.podspaw.service.mayRequestAudio
import com.podspaw.ui.theme.audioControlHint
import com.podspaw.ui.theme.connectionLabel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class CaseLatencyTest {
    private val repo = PodsRepository
    private val originalClock = repo.elapsedMs
    private val address = "A"
    private val inside = EarDetectionState(leftInCase = true, rightInCase = true)
    private val data get() = repo.state.value
    private var now = 10_000L

    @Before fun setUp() {
        repo.onDisconnected()
        repo.stopObservingPairings()
        repo.elapsedMs = { now }
        repo.selectTarget(address, "AirPods Pro 3")
    }

    @After fun tearDown() {
        repo.onDisconnected()
        repo.stopObservingPairings()
        repo.elapsedMs = originalClock
    }

    private fun report(open: Boolean) = BleProximityStatus(
        address, "AirPods Pro 3", 100, 100, 82,
        leftCharging = true, rightCharging = true, caseCharging = false,
        leftInEar = false, rightInEar = false,
        lidOpen = open, exactPrecision = true, sampleMs = now,
    )

    private val charging = listOf(
        BatteryReading(BatteryComponent.LEFT, 100, BatteryStatus.CHARGING),
        BatteryReading(BatteryComponent.RIGHT, 100, BatteryStatus.CHARGING),
        BatteryReading(BatteryComponent.CASE, 82, BatteryStatus.NOT_CHARGING),
    )

    private fun receiveData(model: com.podspaw.protocol.AirPodsModelSpec = AirPodsModels.AirPodsPro3) {
        repo.onConnected(
            model.name, address, model, confirmedData = true,
            initialReadings = charging.map { it to repo.elapsedMs() },
            initialEar = inside, initialEarAt = repo.elapsedMs(),
        )
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(modelNumber = model.modelNumbers.first()))
    }

    @Test fun foregroundReadKeepsHomeDisconnectedUntilTheFirstBattery() {
        // Pixel 10 Pro, three openings. Offsets from the system link to read and first battery.
        for ((start, firstBattery) in listOf(68L to 691L, 43L to 912L, 30L to 681L)) {
            val origin = now
            repo.markReading("other")
            assertFalse(data.links.reading)
            now = origin + start
            repo.markReading(address)
            assertEquals(R.string.status_nearby, data.connectionLabel)
            assertEquals(DashboardStatus.DISCONNECTED, data.toHeroStageSlice().status)
            assertFalse(data.links.requestingMusic)
            assertTrue(data.proximityOnly)
            assertFalse(data.aacpConnected || data.mediaAvailable)
            now = origin + firstBattery
            receiveData()
            repo.markReading(address)
            assertEquals(R.string.status_data_ready, data.connectionLabel)
            assertEquals(DashboardStatus.DATA_CONNECTED, data.toHeroStageSlice().status)
            assertFalse(data.links.reading || data.mediaAvailable)
            assertEquals("82%", data.caseBattery.percentage)
            repo.onDisconnected()
            now += 10_000L
        }
    }

    @Test fun nextForegroundReadReplacesExpiredManualAudioFailureBeforeDataArrives() {
        repo.updateLinks { it.copy(musicUnavailable = true) }
        assertEquals(R.string.status_audio_failed, data.connectionLabel)
        assertEquals(DashboardStatus.DISCONNECTED, data.toHeroStageSlice().status)
        repo.markReading(address)
        assertEquals(R.string.status_nearby, data.connectionLabel)
        assertEquals(DashboardStatus.DISCONNECTED, data.toHeroStageSlice().status)
        assertFalse(data.links.musicUnavailable || data.aacpConnected || data.mediaAvailable)
    }

    @Test fun openAndBatteryPrecedeDirectReplyEvenAcrossAConnectionTimeout() {
        repo.onBleProximityUpdate(report(true), discover = true)
        repo.markReading(address)
        for (delta in listOf(0, 2300, 2300, 557)) {
            now += delta
            repo.onBleProximityUpdate(report(true), discover = true)
            assertEquals(R.string.status_case_open, data.connectionLabel)
            assertEquals(DashboardStatus.DATA_CONNECTED, data.toHeroStageSlice().status)
            assertTrue(data.proximityOnly)
            assertFalse(data.links.requestingMusic || data.dataOnly || data.mediaAvailable || data.aacpConnected)
            assertEquals("82%", data.toBatteryBentoSlice().caseBattery.percentage)
        }
        repo.finishReading(address, failed = true)
        assertEquals(R.string.status_case_open, data.connectionLabel)
        assertEquals(DashboardStatus.DATA_CONNECTED, data.toHeroStageSlice().status)
        now += 54
        repo.markReading(address)
        repo.updateLinks { it.copy(music = true, routed = true, sessionId = 1L) }
        assertEquals(R.string.status_case_open, data.connectionLabel)
        assertEquals(DashboardStatus.DATA_CONNECTED, data.toHeroStageSlice().status)
        now += 1064
        receiveData()
        assertEquals(R.string.status_data_ready, data.connectionLabel)
        assertEquals(DashboardStatus.DATA_CONNECTED, data.toHeroStageSlice().status)
        assertFalse(data.proximityOnly)
        assertFalse(data.toSmartAudioSlice().isConnected || data.toEntryPortalSlice().isConnected)
        assertFalse(data.acceptsControl(1L) || data.mediaAvailable)
        repo.updateEarDetection(inside.copy(rightInCase = false))
        assertTrue(data.acceptsControl(1L) && data.mediaAvailable)
    }

    @Test fun batteryWithoutLidDoesNotInventOpeningOrOverrideAConfirmedClose() {
        val uncertain = report(true).copy(lidReliable = false)
        repo.onBleProximityUpdate(uncertain, discover = true)
        repo.markReading(address)
        assertEquals(R.string.status_nearby, data.connectionLabel)
        assertEquals(DashboardStatus.DATA_CONNECTED, data.toHeroStageSlice().status)
        assertEquals("82%", data.displayCaseBattery.percentage)
        assertFalse(data.links.requestingMusic)
        repo.onBleProximityUpdate(report(true), discover = true)
        now += 25
        repo.onBleProximityUpdate(uncertain.copy(sampleMs = now), discover = true)
        assertEquals(R.string.status_case_open, data.connectionLabel)
        assertEquals(DashboardStatus.DATA_CONNECTED, data.toHeroStageSlice().status)
        assertFalse(data.bleLidOpen)
        repo.onBleProximityUpdate(report(false))
        repo.onBleProximityUpdate(uncertain.copy(sampleMs = now), discover = true)
        assertEquals(R.string.status_case_closed, data.connectionLabel)
        assertEquals(DashboardStatus.DISCONNECTED, data.toHeroStageSlice().status)
        assertFalse(data.links.caseOpenHint)
        repo.onDisconnected(keepCaseHistory = true)
        assertEquals(R.string.status_case_closed, data.connectionLabel)
        assertFalse(data.toHeroStageSlice().reconnectEnabled)
        now += 3_500
        repo.refreshReadings()
        assertEquals(R.string.status_disconnected, data.connectionLabel)
        assertEquals(DashboardStatus.DISCONNECTED, data.toHeroStageSlice().status)
        assertTrue(data.displayCaseBattery.historical)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun unconfirmedReportsDoNotExtendTheOriginalLidDeadline() = runTest {
        val previousScope = repo.expiryScope
        try {
            repo.expiryScope = this
            repo.elapsedMs = { 10_000L + testScheduler.currentTime }
            repo.onBleProximityUpdate(report(true).copy(sampleMs = 9_500L), discover = true)
            repo.markReading(address)
            advanceTimeBy(2_999L)
            repo.onBleProximityUpdate(report(true).copy(lidReliable = false, sampleMs = 12_999L), discover = true)
            assertEquals(R.string.status_case_open, data.connectionLabel)
            assertEquals(DashboardStatus.DATA_CONNECTED, data.toHeroStageSlice().status)
            advanceTimeBy(1)
            runCurrent()
            assertEquals(R.string.status_nearby, data.connectionLabel)
            assertEquals(DashboardStatus.DATA_CONNECTED, data.toHeroStageSlice().status)
            assertFalse(data.links.requestingMusic || data.aacpConnected)
            assertEquals("82%", data.displayCaseBattery.percentage)
        } finally {
            repo.onDisconnected()
            repo.expiryScope = previousScope
            repo.elapsedMs = originalClock
        }
    }

    @Test fun staleBatteryHintCannotClaimOpenAndAudioProgressRemainsInternal() {
        repo.onBleProximityUpdate(requireNotNull(report(true).atDelivery(now + 5_000)), discover = true)
        assertFalse(data.links.caseOpenHint)
        assertEquals(R.string.status_nearby, data.connectionLabel)
        assertEquals(DashboardStatus.DATA_CONNECTED, data.toHeroStageSlice().status)
        repo.updateLinks { it.copy(requestingMusic = true) }
        assertEquals(R.string.status_connecting, data.connectionLabel)
        assertEquals(DashboardStatus.DATA_CONNECTED, data.toHeroStageSlice().status)
        assertTrue(data.links.requestingMusic)
        assertFalse(data.proximityOnly)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun androidMusicCannotKeepAnUnansweredScanAlive() = runTest {
        val previousScope = repo.expiryScope
        try {
            repo.expiryScope = this
            repo.elapsedMs = { 10_000L + testScheduler.currentTime }
            repo.onBleProximityUpdate(report(true).copy(exactPrecision = false), discover = true)
            repo.updateLinks { it.copy(music = true, routed = true) }
            repo.markReading(address)
            advanceTimeBy(8_000)
            repo.finishReading(address, failed = true)
            advanceTimeBy(21_999)
            assertEquals(DashboardStatus.DATA_CONNECTED, data.toHeroStageSlice().status)
            advanceTimeBy(1)
            runCurrent()
            assertEquals(DashboardStatus.DISCONNECTED, data.toHeroStageSlice().status)
            assertFalse(data.links.discovered || data.leftBattery.isAvailable || data.rightBattery.isAvailable)
            assertTrue(data.links.music && data.links.routed && data.caseBattery.historical)
            assertFalse(data.mediaAvailable || data.links.requestingMusic)
            advanceTimeBy(270_000)
            runCurrent()
            assertFalse(data.caseBattery.isAvailable)
        } finally {
            repo.onDisconnected()
            repo.expiryScope = previousScope
            repo.elapsedMs = originalClock
        }
    }

    @Test fun scansExpirePerSideFromSamplingAndCanRecoverWithoutAnotherAudioEvent() {
        repo.onBleProximityUpdate(report(true), discover = true)
        now += 29_000
        val rightOnly = report(true).copy(
            sampleMs = now - 5_000, leftBattery = null, caseBattery = null, rightBattery = 47,
        )
        repo.onBleProximityUpdate(requireNotNull(rightOnly.atDelivery(now)), discover = true)
        now += 1_000
        repo.refreshReadings()
        assertFalse(data.leftBattery.isAvailable)
        assertEquals(47, data.rightBattery.level)
        assertTrue(data.links.discovered && data.caseBattery.historical)
        now += 24_000
        repo.refreshReadings()
        assertFalse(data.links.discovered || data.rightBattery.isAvailable)
        repo.onBleProximityUpdate(report(true), discover = true)
        assertEquals(DashboardStatus.DATA_CONNECTED, data.toHeroStageSlice().status)
        assertFalse(data.aacpConnected || data.links.requestingMusic)
    }

    @Test fun endingAReaderPublishesTheFallbackAndDisconnectTogether() {
        repo.onBleProximityUpdate(report(true).copy(leftBattery = 10, leftCharging = false), discover = true)
        now += 1_000
        val direct = BatteryReading(BatteryComponent.LEFT, 17, BatteryStatus.NOT_CHARGING)
        repo.onConnected("Pods", address, AirPodsModels.AirPodsPro3, confirmedData = true,
            initialReadings = listOf(direct to now), initialEar = EarDetectionState(leftInEar = true))
        repo.updateLinks { it.copy(music = true) }
        assertTrue(data.isConnected)
        assertEquals(17, data.leftBattery.level)
        val saved = repo.onStateUpdatedForNotification
        val updates = mutableListOf<Pair<Boolean, Int>>()
        try {
            repo.onStateUpdatedForNotification = { updates.add(it.isConnected to it.leftBattery.level) }
            repo.finishReading(address, failed = true)
            assertEquals(listOf(false to 10), updates)
            assertFalse(data.aacpConnected)
            assertTrue(data.links.music)
        } finally {
            repo.onStateUpdatedForNotification = saved
        }
    }

    @Test fun directLevelsSurviveScanExpiryButReaderLossCannotReviveAnOldScan() {
        repo.onBleProximityUpdate(report(true), discover = true)
        receiveData()
        now += 31_000
        repo.refreshReadings()
        assertTrue(data.leftBattery.isAvailable && data.aacpConnected)
        repo.finishReading(address, failed = false)
        assertFalse(data.leftBattery.isAvailable || data.rightBattery.isAvailable || data.links.discovered)
        assertTrue(data.caseBattery.historical)
        repo.onBleProximityUpdate(report(true), discover = true)
        now += 31_000 // A delayed wake can deliver the reader before the expiry timer.
        repo.onConnected("Pods", address, AirPodsModels.AirPodsPro3, confirmedData = true)
        assertTrue(data.aacpConnected)
        assertFalse(data.leftBattery.isAvailable || data.rightBattery.isAvailable)
    }

    @Test fun classicLossCannotTurnFreshClosureIntoAPermissionToReconnect() {
        val session = BluetoothSession().apply { begin(address) }
        receiveData()
        repo.onBleProximityUpdate(report(false))
        now += 2_000
        session.dropClassicLink(address, now, automatic = true)
        assertNull(session.target)
        assertFalse(data.links.discovered || data.aacpConnected || data.leftBattery.isAvailable)
        assertTrue(data.caseBattery.historical)
        assertEquals(R.string.status_case_closed, data.connectionLabel)
        assertFalse(data.toHeroStageSlice().reconnectEnabled)
        assertFalse(ReconnectRequest(ReconnectTarget(data), now + 1).current(session, data, now + 2))
        assertFalse(session.mayProbeOnReturn(address, data, null, false))
        now += 1_499
        repo.refreshReadings()
        assertTrue(data.caseAtRest)
        now++
        repo.refreshReadings()
        assertFalse(data.caseAtRest)
        assertTrue(data.toHeroStageSlice().reconnectEnabled)
        assertTrue(ReconnectRequest(ReconnectTarget(data), now).current(session, data, now))
    }

    @Test fun onlyARealReopeningNeedsDeviceResolutionDuringManualStop() {
        val session = BluetoothSession().apply { begin(address) }
        session.suppressAutomatic(now)
        val stopped = session.generation
        val beforeStop = report(false)
        now++
        assertFalse(session.observeWhileSuppressed(beforeStop))
        assertFalse(session.observeWhileSuppressed(report(false).copy(address = "B")))
        assertFalse(session.observeWhileSuppressed(report(false).copy(lidReliable = false)))
        assertFalse(session.observeWhileSuppressed(report(false).copy(delayed = true)))
        repeat(50) {
            now++
            assertFalse(session.observeWhileSuppressed(report(true)))
        }
        repeat(50) {
            now++
            assertFalse(session.observeWhileSuppressed(report(false)))
        }
        now++
        assertFalse(session.observeWhileSuppressed(report(true).copy(address = "B")))
        assertFalse(session.observeWhileSuppressed(report(true).copy(lidReliable = false)))
        assertTrue(session.observeWhileSuppressed(report(true)))
        // The first lookup failed. A later opening must still be eligible for resolution.
        now++
        assertTrue(session.observeWhileSuppressed(report(true)))
        assertEquals(stopped, session.generation)
        assertTrue(session.suppressed)
        assertTrue(session.observeLid(true))
        assertFalse(session.suppressed)
    }

    @Test fun lateAndroidDisconnectKeepsTheClosureSeenAfterManualStopWithoutRestoringHistory() {
        val session = BluetoothSession().apply { begin(address) }
        receiveData()
        session.suppressAutomatic(now)
        repo.onDisconnected()
        now++
        assertFalse(session.observeLid(false))
        repo.onIdleCaseClosed(report(false))
        val button = ReconnectTarget(data)
        now += 2_000
        session.dropClassicLink(address, now, automatic = true)
        assertFalse(ReconnectRequest(button, now + 1).current(session, data, now + 1))
        assertFalse(data.toHeroStageSlice().reconnectEnabled)
        assertTrue(session.suppressed)
        assertFalse(data.caseBattery.isAvailable || data.aacpConnected)
        now += 1_500
        repo.refreshReadings()
        assertTrue(data.toHeroStageSlice().reconnectEnabled)
        assertTrue(ReconnectRequest(button, now).current(session, data, now))
        assertFalse(data.caseBattery.isAvailable || data.aacpConnected)
        assertTrue(session.suppressed)
        assertTrue(session.observeLid(true))
        assertFalse(session.suppressed)
    }

    @Test fun onlyAnotherQualifiedClosureCanMoveTheDisconnectDeadline() {
        for (extra in listOf("lidless", "contradictory", "closed")) {
            receiveData()
            repo.onBleProximityUpdate(report(false))
            now += 2_000
            repo.onBleProximityUpdate(report(false).copy(
                lidReliable = extra != "lidless", leftInEar = extra == "contradictory",
            ))
            repo.onDisconnected(keepCaseHistory = true)
            assertTrue(data.caseAtRest)
            now += 1_500
            repo.refreshReadings()
            assertEquals(extra, extra == "closed", data.caseAtRest)
            now += 2_000
            repo.refreshReadings()
            assertFalse(data.caseAtRest)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun repeatedIdleClosureAfterSleepUsesCaptureTimeWithoutResumingTheApp() = runTest {
        val previousScope = repo.expiryScope
        val previousSleep = repo.suspendedMs
        try {
            var sleep = 0L
            repo.expiryScope = this
            repo.elapsedMs = { 10_000L + testScheduler.currentTime + sleep }
            repo.suspendedMs = { sleep }
            val closed = report(false).copy(sampleMs = 10_000L)
            repo.onIdleCaseClosed(closed)
            runCurrent()
            sleep = 2_500
            repo.onIdleCaseClosed(closed.copy(sampleMs = 10_100L))
            advanceTimeBy(1_099)
            runCurrent()
            assertTrue(data.caseAtRest)
            advanceTimeBy(1)
            runCurrent()
            assertFalse(data.caseAtRest)
        } finally {
            repo.onDisconnected()
            repo.expiryScope = previousScope
            repo.elapsedMs = originalClock
            repo.suspendedMs = previousSleep
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun idleClosuresExpireFromCaptureAndNeverRefreshHistoryOrPublishBuds() = runTest {
        val previousScope = repo.expiryScope
        try {
            repo.expiryScope = this
            repo.elapsedMs = { 10_000L + testScheduler.currentTime }
            receiveData()
            repo.onDisconnected(keepCaseHistory = true)
            repo.onIdleCaseClosed(report(false).copy(sampleMs = 9_500L))
            val first = data
            assertFalse(first.toHeroStageSlice().reconnectEnabled)
            assertTrue(first.caseBattery.historical)
            advanceTimeBy(2_999)
            repo.onIdleCaseClosed(report(false).copy(sampleMs = 12_999L, caseBattery = 43))
            repo.onIdleCaseClosed(report(false).copy(sampleMs = 12_500L))
            advanceTimeBy(1)
            runCurrent()
            assertSame(first, data)
            assertTrue(data.caseAtRest)
            advanceTimeBy(3_498)
            runCurrent()
            assertTrue(data.caseAtRest)
            advanceTimeBy(1)
            runCurrent()
            assertFalse(data.caseAtRest)
            assertTrue(data.toHeroStageSlice().reconnectEnabled)
            advanceTimeBy(293_500)
            repo.onIdleCaseClosed(report(false).copy(sampleMs = 309_999L))
            assertTrue(data.caseBattery.historical)
            assertEquals("82%", data.caseBattery.percentage)
            advanceTimeBy(1)
            runCurrent()
            assertTrue(data.caseAtRest)
            assertFalse(data.leftBattery.isAvailable || data.rightBattery.isAvailable || data.caseBattery.isAvailable)
        } finally {
            repo.onDisconnected()
            repo.expiryScope = previousScope
            repo.elapsedMs = originalClock
        }
    }

    @Test fun idleClosureNeedsTwoChargingBudsAndARecentMatchedReliableLid() {
        val valid = report(false)
        val original = data
        for (invalid in listOf(
            valid.copy(address = "B"), valid.copy(address = ""), valid.copy(lidOpen = true),
            valid.copy(delayed = true), valid.copy(lidReliable = false), valid.copy(sampleMs = null),
            valid.copy(sampleMs = now + 1), valid.copy(sampleMs = now - 3_500), valid.copy(leftInEar = true),
            valid.copy(rightInEar = true), valid.copy(leftCharging = false), valid.copy(rightCharging = false),
        )) {
            repo.onIdleCaseClosed(invalid)
            assertSame(original, data)
        }
        receiveData()
        repo.onIdleCaseClosed(valid)
        assertFalse(data.caseAtRest)
    }

    @Test fun closedCaseDoesNotChooseAPairOrBlockOtherDevicesAndIsForgottenOnUnpair() {
        repo.onDisconnected(DisconnectReason.NO_PAIRED_DEVICE)
        repo.onPairedDeviceAvailable()
        repo.onIdleCaseClosed(report(false))
        assertNull(data.deviceAddress)
        assertFalse(data.aacpConnected || data.links.discovered || data.links.caseDismissed)
        assertFalse(data.caseBattery.isAvailable || data.leftBattery.isAvailable || data.rightBattery.isAvailable)
        val session = BluetoothSession()
        assertFalse(session.mayProbeOnReturn(address, data, null, false))
        assertTrue(session.mayProbeOnReturn("B", data, null, false))
        repo.selectTarget(address, "AirPods Pro 3")
        assertTrue(data.caseAtRest)
        repo.selectTarget("B", "AirPods Pro 2")
        assertFalse(data.caseAtRest)
        repo.selectTarget(address, "AirPods Pro 3")
        assertFalse(data.caseAtRest)
        repo.onIdleCaseClosed(report(false))
        repo.forgetDevice(address)
        assertFalse(data.caseAtRest)
        assertNull(data.deviceAddress)
    }

    @Test fun closureVetoesAnAlreadyQueuedRequestButOpeningOrRemovalImmediatelyWins() {
        val session = BluetoothSession().apply { begin(address, now) }
        val queries = ProfileQueries()
        val pending = queries.checkMusic(session, address, now)
        repo.updateLinks { it.copy(requestingMusic = true) }
        assertTrue(queries.stillApproved(pending, session, data, now))
        assertTrue(session.mayRequestAudio(data, now))
        repo.onIdleCaseClosed(report(false))
        assertFalse(queries.stillApproved(pending, session, data, now))
        assertFalse(session.mayRequestAudio(data, now))
        now++
        repo.onBleProximityUpdate(report(true), discover = true)
        assertFalse(data.caseClosed)
        assertTrue(repo.hasFreshOpen(address))
        repo.onDisconnected()
        repo.onIdleCaseClosed(report(false))
        receiveData()
        assertTrue(data.caseAtRest)
        repo.updateEarDetection(inside.copy(rightInCase = false))
        assertFalse(data.caseAtRest)
        repo.onDisconnected(keepCaseHistory = true)
        assertFalse(data.caseAtRest)
    }

    @Test fun verifiedCloseCollapsesCaseBeforeAndroidReleasesAudioAndSurvivesLateReplies() {
        receiveData()
        repo.updateLinks { it.copy(music = true, routed = true, discovered = true) }
        repo.onBleProximityUpdate(report(true))
        now += 3000
        repo.onBleProximityUpdate(report(false))
        assertEquals(R.string.status_case_closed, data.connectionLabel)
        assertEquals(DashboardStatus.DISCONNECTED, data.toHeroStageSlice().status)
        assertFalse(data.toHeroStageSlice().retryAudio || data.toHeroStageSlice().reconnectEnabled)
        assertTrue(data.dataOnly)
        assertFalse(data.links.requestingMusic)
        assertEquals(R.string.open_case_for_battery, data.audioControlHint)
        val battery = data.toBatteryBentoSlice()
        assertFalse(battery.leftBattery.isAvailable || battery.rightBattery.isAvailable)
        assertTrue(battery.caseBattery.historical)
        assertEquals("82%", battery.caseBattery.percentage)
        assertTrue(data.aacpConnected && data.links.music && data.links.routed)
        assertFalse(data.mediaAvailable || data.acceptsControl(data.links.sessionId))
        // Neither an in-case refresh nor the end of the lid freshness window reopens the card.
        repo.updateEarDetection(inside)
        now += 3_500
        repo.onLidUnknown(address)
        repo.finishReading(address, failed = false)
        repo.markReading(address)
        assertEquals(R.string.status_case_closed, data.connectionLabel)
        assertEquals(DashboardStatus.DISCONNECTED, data.toHeroStageSlice().status)
        repo.onDisconnected(keepCaseHistory = true)
        assertEquals(R.string.status_disconnected, data.connectionLabel)
        assertEquals(DashboardStatus.DISCONNECTED, data.toHeroStageSlice().status)
        assertTrue(data.caseBattery.historical)
    }

    @Test fun fastReopenReusesTheExistingReadAndNeverRequestsMusic() {
        val session = BluetoothSession().apply { begin(address) }
        repo.updateLinks { BluetoothLinks(reading = true, discovered = true) }
        assertTrue(session.observeLid(true))
        repo.onBleProximityUpdate(report(true))
        assertEquals("82%", data.caseBattery.percentage)
        assertFalse(data.aacpConnected)
        now += 200
        assertFalse(session.observeLid(false))
        repo.onBleProximityUpdate(report(false))
        receiveData()
        assertTrue(data.links.caseDismissed)
        now += 200
        assertTrue(session.observeLid(true))
        repo.onBleProximityUpdate(report(true))
        assertFalse(session.observeLid(true))
        assertFalse(data.links.caseDismissed)
        assertTrue(data.dataOnly)
        assertEquals(DashboardStatus.DATA_CONNECTED, data.toHeroStageSlice().status)
        assertFalse(data.toBatteryBentoSlice().caseBattery.historical)
        assertFalse(session.requestAudio(now, false))
    }

    @Test fun uncertainLidSilenceAndDelayedPacketsCannotDismissAnOpenCase() {
        receiveData()
        repo.onBleProximityUpdate(report(true))
        repo.onLidUnknown(address)
        assertFalse(data.links.caseDismissed)
        for (sample in listOf(
            report(false).copy(lidReliable = false),
            report(false).copy(leftInEar = true),
            report(false).copy(address = "other"),
            requireNotNull(report(false).atDelivery(now + 5100)),
        )) {
            repo.onBleProximityUpdate(sample)
            assertFalse(data.links.caseDismissed)
            assertEquals(R.string.status_data_ready, data.connectionLabel)
            assertEquals(DashboardStatus.DATA_CONNECTED, data.toHeroStageSlice().status)
        }
    }

    @Test fun firstCloseRequiresBothBudsAndTrustworthyCurrentEvidence() {
        val close = report(false)
        assertTrue(close.closedWithBudsInside(BudPosition.UNKNOWN))
        assertFalse(close.closedWithBudsInside(BudPosition.OUTSIDE))
        assertFalse(close.copy(rightCharging = false).closedWithBudsInside(BudPosition.UNKNOWN))
        assertFalse(close.copy(leftCharging = false).closedWithBudsInside(BudPosition.UNKNOWN))
        assertFalse(close.copy(rightInEar = true).closedWithBudsInside(BudPosition.INSIDE))
        assertFalse(close.copy(delayed = true).closedWithBudsInside(BudPosition.INSIDE))
        assertTrue(close.copy(leftCharging = false, rightCharging = false).closedWithBudsInside(BudPosition.INSIDE))
    }

    @Test fun outsideBudTakesPriorityAndPreviousSessionScansCannotReopen() {
        receiveData()
        repo.updateLinks { it.copy(music = true, routed = true) }
        repo.onBleProximityUpdate(report(false))
        assertTrue(data.links.caseDismissed)
        repo.updateEarDetection(inside.copy(rightInCase = false, rightInEar = true))
        assertEquals(BudPosition.OUTSIDE, data.links.position)
        assertTrue(data.mediaAvailable)
        repo.onBleProximityUpdate(report(false))
        assertFalse(data.links.caseDismissed)
        assertTrue(data.mediaAvailable)
        val session = BluetoothSession().apply { begin(address) }
        val previous = session.generation
        session.markDisconnected(now)
        session.invalidate()
        assertFalse(session.isCurrentSample(previous, now + 10))
        assertFalse(session.isCurrentSample(session.generation, now - 1))
        assertTrue(session.isCurrentSample(session.generation, now + 1))
    }

    private fun pairAfterRest() {
        now += 1_300
        repo.updateEarDetection(inside)
        now += 165
        repo.updateEarDetection(inside)
    }

    @Test fun aNameAndAnAdvertisementNeverAuthorizeStandbyAndAConflictRetractsIt() {
        repo.onBleProximityUpdate(report(false).copy(lidReliable = false), discover = true)
        val model = AirPodsModels.AirPodsPro3
        repo.onConnected(model.name, address, model, confirmedData = true,
            initialReadings = charging.map { it to now }, initialEar = inside, initialEarAt = now)
        pairAfterRest()
        assertFalse(data.caseAtRest)
        assertNull(repo.timingModelFor(address))
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(modelNumber = "A3065"))
        pairAfterRest()
        assertTrue(data.caseAtRest)
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(modelNumber = AirPodsModels.AirPodsPro2USBC.modelNumbers.first()))
        assertNull(repo.timingModelFor(address))
        assertFalse(data.caseAtRest)
        pairAfterRest()
        assertFalse(data.caseAtRest)
    }

    @Test fun replayInCaseReportsFromThreePixelCyclesKeepsStandbyIndependentOfRealLinks() {
        // Milliseconds from first direct battery reply. Negative entries are battery refreshes.
        val cycles = listOf(
            listOf(39, -3056, 3065, 18760, 19236),
            listOf(14, 1464, 1622, -3171, 3179),
            listOf(19, -3071, 3095, 23925, 24042),
        )
        for ((index, events) in cycles.withIndex()) {
            val origin = now
            receiveData()
            val music = index != 1
            repo.updateLinks { it.copy(music = music, routed = music) }
            val hit = if (index == 1) 1622 else events.last()
            for (event in events) {
                now = origin + kotlin.math.abs(event)
                if (event < 0) repo.updateBatteries(charging) else repo.updateEarDetection(inside)
                val expected = now - origin >= hit
                assertEquals("cycle $index at $event", expected, data.caseAtRest)
                assertFalse(data.links.caseDismissed || data.links.lidKnown || data.mediaAvailable)
                assertTrue(data.aacpConnected)
                assertEquals(music, data.links.music)
                assertEquals(music, data.links.routed)
                assertTrue(data.leftBattery.isAvailable && data.rightBattery.isAvailable)
                assertEquals(expected, data.toBatteryBentoSlice().caseBattery.historical)
            }
            assertEquals(R.string.status_case_standby, data.connectionLabel)
            assertEquals(DashboardStatus.DISCONNECTED, data.toHeroStageSlice().status)
            repo.onDisconnected(keepCaseHistory = true)
            assertFalse(data.caseAtRest)
            now += 12_000
        }
    }

    @Test fun explicitLidAndOutsideEvidenceSupersedeTemporaryStandby() {
        receiveData()
        pairAfterRest()
        assertTrue(data.caseAtRest)
        repo.onBleProximityUpdate(report(true))
        assertFalse(data.caseAtRest)
        assertTrue(data.bleLidOpen)
        pairAfterRest()
        assertFalse(data.caseAtRest)
        receiveData()
        repo.onLidUnknown(address)
        pairAfterRest()
        assertTrue(data.caseAtRest)
        repo.updateEarDetection(inside.copy(leftInCase = false))
        assertFalse(data.caseAtRest)
        assertTrue(data.displayLeftBattery.isAvailable)
        receiveData()
        pairAfterRest()
        repo.onBleProximityUpdate(report(false))
        assertTrue(data.links.caseDismissed)
        assertNull(data.caseStandbyUntil)
        assertEquals(R.string.status_case_closed, data.connectionLabel)
        assertEquals(DashboardStatus.DISCONNECTED, data.toHeroStageSlice().status)
    }

    @Test fun anAmbiguousPacketCannotHideLevelsWhileTheOpenHintIsStillFresh() {
        receiveData()
        repo.onBleProximityUpdate(report(true), discover = true)
        assertTrue(repo.hasFreshOpen(address))
        now += 100
        repo.onBleProximityUpdate(report(true).copy(lidReliable = false))
        assertFalse(repo.hasFreshOpen(address))
        pairAfterRest()
        assertTrue(data.links.caseOpenHint)
        assertFalse(data.caseAtRest)
        assertTrue(data.displayLeftBattery.isAvailable)
        assertFalse(data.mediaAvailable)
        // A second ambiguous packet must not extend the original deadline.
        now += 500
        repo.onBleProximityUpdate(report(true).copy(lidReliable = false))
        pairAfterRest() // first at +3365, second at +3530: the pair straddles the hint
        assertFalse(data.caseAtRest)
        repo.refreshReadings()
        assertFalse(data.links.caseOpenHint)
        pairAfterRest()
        assertTrue(data.caseAtRest)
        assertFalse(data.links.caseDismissed)
    }

    @Test fun delayedScannerTimerAfterSleepCannotKeepAnOldOpenAlive() {
        receiveData()
        repo.onBleProximityUpdate(report(true), discover = true)
        now += 3_499
        repo.refreshReadings()
        assertTrue(data.links.lidKnown && data.bleLidOpen && data.links.caseOpenHint)
        now++
        repo.refreshReadings()
        assertFalse(data.links.lidKnown || data.bleLidOpen || data.links.caseOpenHint)
        assertTrue(data.aacpConnected && data.displayCaseBattery.isAvailable)
        assertFalse(data.caseAtRest)
        repo.onBleProximityUpdate(report(false))
        assertTrue(data.links.lidKnown && data.links.caseDismissed)
        now += 3_500
        repo.refreshReadings()
        assertFalse(data.links.lidKnown)
        assertTrue(data.links.caseDismissed)
    }

    @Test fun inCaseReportsUseElapsedOpenAgeBeforeEitherTimerWakesUp() {
        receiveData()
        repo.onBleProximityUpdate(report(true), discover = true)
        now += 4_000
        pairAfterRest()
        assertTrue(data.caseAtRest)
        assertFalse(data.links.caseDismissed || data.mediaAvailable)
        assertTrue(data.aacpConnected)
    }

    @Test fun aRecentOpenCancelsTheCurrentPairButNotANewOneAfterRadioSilence() {
        receiveData()
        now += 1_200
        repo.updateEarDetection(inside)
        repo.onBleProximityUpdate(report(true))
        now += 120
        repo.updateEarDetection(inside)
        assertFalse(data.caseAtRest)
        now += 3_600
        repo.onLidUnknown(address)
        assertFalse(data.caseAtRest)
        pairAfterRest()
        assertTrue(data.caseAtRest)
        assertFalse(data.links.caseDismissed)
        repo.onBleProximityUpdate(report(true))
        assertFalse(data.caseAtRest)
    }

    @Test fun newWearOrChargingEvidenceRetractsTheHintWithoutRoutingAudio() {
        receiveData()
        pairAfterRest()
        assertTrue(data.caseAtRest)
        repo.updateBatteries(listOf(charging.first().copy(status = BatteryStatus.NOT_CHARGING)))
        assertFalse(data.caseAtRest)
        assertFalse(data.mediaAvailable)
        repo.onBleProximityUpdate(report(false))
        assertTrue(data.links.caseDismissed)
        val ambiguous = report(false).copy(lidReliable = false, leftInEar = true)
        repo.onBleProximityUpdate(ambiguous)
        assertTrue(data.caseAtRest)
        // A noncharging bud can be in use, even when the advertised side disagrees.
        now += 100
        repo.onBleProximityUpdate(ambiguous.copy(rightCharging = false, sampleMs = now))
        assertFalse(data.caseAtRest)
        assertFalse(data.mediaAvailable)
    }

    @Test fun ordinaryPlacementRefreshAndOtherModelsDoNotLookLikeStandby() {
        receiveData()
        repo.updateEarDetection(inside.copy(leftInCase = false))
        pairAfterRest()
        assertFalse(data.caseAtRest)
        now += 2_000
        repo.updateEarDetection(inside)
        now += 100
        repo.updateBatteries(charging)
        now += 100
        repo.updateEarDetection(inside)
        assertFalse(data.caseAtRest)
        repo.updateBatteries(charging.drop(1))
        pairAfterRest()
        assertFalse(data.caseAtRest)
        receiveData(AirPodsModels.AirPodsPro2USBC)
        pairAfterRest()
        assertFalse(data.caseAtRest)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun standbyRetractsAutomaticallyAfterFiveSecondsWithoutAnyNewEvidence() = runTest {
        val previousScope = repo.expiryScope
        try {
            repo.expiryScope = this
            repo.elapsedMs = { testScheduler.currentTime }
            receiveData()
            advanceTimeBy(1_300)
            repo.updateEarDetection(inside)
            advanceTimeBy(180)
            repo.updateEarDetection(inside)
            advanceTimeBy(4_999)
            runCurrent()
            assertTrue(data.caseAtRest)
            advanceTimeBy(1)
            runCurrent()
            assertFalse(data.caseAtRest)
            assertEquals(R.string.status_data_ready, data.connectionLabel)
            assertEquals(DashboardStatus.DATA_CONNECTED, data.toHeroStageSlice().status)
            assertFalse(data.displayCaseBattery.historical)
        } finally {
            repo.onDisconnected()
            repo.expiryScope = previousScope
            repo.elapsedMs = originalClock
        }
    }
}
