package com.podspaw

import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DisconnectReason
import com.podspaw.data.HardwareSettings
import com.podspaw.data.PodsRepository
import com.podspaw.feature.dashboard.toBatteryBentoSlice
import com.podspaw.feature.widgets.WidgetSnapshot
import com.podspaw.notification.liveStatus
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.AirPodsDeviceInfo
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.BleProximityStatus
import com.podspaw.protocol.DeviceModelCache
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.ModelEvidence
import com.podspaw.protocol.PairingModels
import com.podspaw.protocol.ReaderModels
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class ModelEvidenceTest {
    private val repo = PodsRepository
    private val state get() = repo.state.value
    private val a = "AA:BB:CC:11:22:01"
    private val b = "AA:BB:CC:11:22:02"
    private val pro3 = AirPodsModels.AirPodsPro3
    private val pro2 = AirPodsModels.AirPodsPro2USBC

    @Before @After fun clear() {
        repo.stopObservingPairings()
        repo.forgetDevice(a)
        repo.forgetDevice(b)
        repo.onDisconnected(DisconnectReason.NO_PAIRED_DEVICE)
    }

    private fun report(number: String) = repo.onDeviceInfoReceived(AirPodsDeviceInfo(modelNumber = number))

    private fun advertisement(address: String) = BleProximityStatus(
        address, pro3.name, 77, 88, 99, true, true, false,
        false, false, true, true, sampleMs = repo.elapsedMs(),
    )

    @Test fun publicationCanReuseTheSelectedNameWithoutOverridingANewerModelOrAnotherPair() {
        repo.selectTarget(a, "Commute")
        repo.onBleProximityUpdate(advertisement(a), discover = true)
        val selected = state
        val model = repo.resolveInitialModel(a, selected.deviceName)
        assertEquals(pro3, model)
        repo.onConnected(selected.deviceName, a, model, confirmedData = true)
        assertEquals("Commute", state.deviceName)
        assertNull(state.timingModel)
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(name = "Office", modelNumber = "A3065"))
        assertEquals("Office", state.deviceName)
        assertEquals(pro3, state.reportedModel)
        repo.onDisconnected()
        repo.selectTarget(b, "Travel")
        repo.onConnected(selected.deviceName, a, model, confirmedData = true)
        assertEquals("Travel", state.deviceName)
        assertFalse(state.aacpConnected)
    }

    @Test fun externalNameChangesFollowOnlyThatPairAndNeverWriteBack() {
        val remote = "早班车; A=B + 50%"
        repo.selectTarget(a, "old")
        repo.onConnected("old", a, pro3, confirmedData = true)
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(name = remote))
        assertEquals(remote, AppSettings.lastDeviceName.value)
        repo.onDisconnected()
        repo.selectTarget(b, "old")
        assertEquals("old", state.deviceName)
        repo.selectTarget(a, "old")
        assertEquals(remote, state.deviceName)
        repo.onConnected("old", a, pro3, confirmedData = true)
        assertEquals(remote, state.deviceName)
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(name = "new"))
        repo.onDeviceInfoReceived(AirPodsDeviceInfo(name = " "))
        assertEquals("new", state.deviceName)
        assertEquals("new", AppSettings.lastDeviceName.value)
        repo.forgetDevice(a)
        repo.selectTarget(a, "paired")
        assertEquals("paired", state.deviceName)
    }

    @Test fun familyOnlyAirPodsFiveCannotGrantOrEraseTheWirelessCaseControls() {
        repo.selectTarget(a, "AirPods 5")
        repo.onConnected("AirPods 5", a, AirPodsModels.guessByName("AirPods 5"), confirmedData = true)
        assertFalse(HardwareSettings.swipe.supportedBy(state))
        val family = advertisement(a).copy(modelName = "AirPods 5")
        repo.onBleProximityUpdate(family)
        assertEquals(ModelEvidence.ADVERTISEMENT, state.modelEvidence)
        assertFalse(HardwareSettings.swipe.supportedBy(state))
        report("A3441")
        assertTrue(HardwareSettings.swipe.supportedBy(state))
        repo.onBleProximityUpdate(family.copy(sampleMs = repo.elapsedMs()))
        assertEquals(AirPodsModels.AirPods5WCC, state.reportedModel)
        assertTrue(HardwareSettings.swipe.supportedBy(state))
    }

    @Test fun theFirstMatchedHeadsetScanHasOneBatteryButCannotAuthorizeAudioOrCrownWrites() {
        for (name in listOf("AirPods Max", "AirPods Max (USB-C)", "AirPods Max 2")) {
            repo.selectTarget(a, "Headphones")
            val scan = advertisement(a).copy(modelName = name, leftBattery = null,
                rightBattery = 79, rightCharging = true, caseBattery = null, exactPrecision = true)
            repo.onBleProximityUpdate(scan, discover = true)
            assertEquals(ModelEvidence.ADVERTISEMENT, state.modelEvidence)
            assertFalse(state.isConfirmedMax || state.offerAudioButton || state.links.lidKnown || state.links.caseOpenHint)
            assertNull(state.timingModel)
            val widget = WidgetSnapshot.of(state, false).battery
            assertEquals(BatteryComponent.HEADSET, widget.left.component)
            assertTrue(widget.left.isCharging)
            assertEquals("79%", state.formatBatterySummary("L", "R", "C"))
            assertEquals(widget.left, state.toBatteryBentoSlice().leftBattery)
            assertEquals(widget.left, state.liveStatus(null, false, null).leftBattery)
            assertFalse(widget.right.isAvailable || widget.case.isAvailable)
            repo.onConnected("Headphones", a, state.model, confirmedData = true)
            repo.updateLinks { it.copy(music = true) }
            assertFalse(state.isConnected || state.mediaAvailable || HardwareSettings.crown.supportedBy(state))
            repo.finishReading(a, false)
            assertEquals("79%", state.formatBatterySummary("L", "R", "C"))
            repo.onDisconnected()
        }
    }

    @Test fun aHeadphoneNicknameCannotSuppressTheFirstRealEarbudOpening() {
        repo.selectTarget(a, "AirPods Max")
        repo.onBleProximityUpdate(advertisement(a), discover = true)
        assertTrue(state.links.caseOpenHint && state.links.lidKnown)
        assertEquals(pro3, state.model)
        assertEquals(BatteryComponent.LEFT, state.displayLeftBattery.component)
        assertTrue(state.displayRightBattery.isAvailable && state.displayCaseBattery.isAvailable)
    }

    @Test fun aSingleHeadsetReadingCanOccupyAnyLiveBatteryFieldWithoutCreatingACase() {
        repo.selectTarget(a, "Headphones")
        repo.updateLinks { it.copy(sessionId = 1) }
        repo.onConnected("Headphones", a, pro2, confirmedData = true)
        report("A3454")
        val sample = advertisement(a).copy(
            leftBattery = null, rightBattery = null, caseBattery = 79, caseCharging = true,
            leftCharging = false, rightCharging = false, lidOpen = true,
        )
        repo.onBleProximityUpdate(sample)
        assertEquals(79, state.displayLeftBattery.level)
        assertTrue(state.displayLeftBattery.isCharging)
        assertFalse(state.caseBattery.isAvailable || state.links.lidKnown || state.links.caseOpenHint)
        repo.onBleProximityUpdate(sample.copy(caseFromCache = true, caseBattery = 10))
        assertEquals(79, state.displayLeftBattery.level)
        repo.onBleProximityUpdate(sample.copy(leftBattery = null, rightBattery = 0))
        assertEquals(0, state.displayLeftBattery.level)
        assertTrue(state.displayLeftBattery.isAvailable)
        assertFalse(state.displayLeftBattery.isCharging || state.rightBattery.isAvailable)
        repo.onBleProximityUpdate(sample.copy(leftBattery = 66, rightBattery = 12))
        assertEquals(66, state.displayLeftBattery.level)
    }

    @Test fun aLateMatchedAdvertisementCorrectsGenericModesAndEqWithoutGrantingProductAuthority() {
        val autoMatch = repo.autoEq.state.value.autoMatch
        val writer = repo.onSettingWrite
        var writable: (() -> Boolean)? = null
        try {
            repo.autoEq.setAutoMatch(true)
            repo.selectTarget(a, "AirPods Pro")
            repo.updateLinks { it.copy(sessionId = 1, music = true, routed = true) }
            repo.onConnected("AirPods Pro", a, pro2, confirmedData = true,
                initialEar = EarDetectionState(leftInEar = true, rightInEar = true))
            assertEquals(ModelEvidence.DISPLAY, state.modelEvidence)
            assertTrue(repo.autoEq.state.value.autoMatchOnHold)
            assertFalse(repo.autoEq.state.value.shouldAttachBackend)
            repo.onSettingWrite = { _, _, _, valid -> writable = valid; true }
            repo.setListeningMode(ListeningMode.ADAPTIVE)
            assertTrue(requireNotNull(writable)())
            val pro1 = AirPodsModels.AirPodsPro1
            repo.onBleProximityUpdate(advertisement(a).copy(modelName = pro1.name))
            assertEquals(pro1, state.model)
            assertFalse(requireNotNull(writable)())
            assertNull(state.listeningSync.pendingMode)
            assertNull(state.listeningSync.modeIssue)
            assertEquals(pro1.eqModelKey, repo.autoEq.state.value.activeProfile.modelKey)
            assertFalse(repo.autoEq.state.value.autoMatchOnHold)
            assertNull(state.timingModel)
            assertNull(state.reportedModel)
            report("A2083")
            assertEquals(pro1, state.reportedModel)
            assertEquals(pro1.eqModelKey, repo.autoEq.state.value.activeProfile.modelKey)
        } finally {
            repo.onSettingWrite = writer
            repo.autoEq.setAutoMatch(autoMatch)
        }
    }

    @Test fun aDelayedOrForeignAdvertisementCannotChangeTheCurrentProduct() {
        repo.selectTarget(a, "AirPods Pro")
        repo.onConnected("AirPods Pro", a, pro2, confirmedData = true)
        repo.onBleProximityUpdate(advertisement(a).copy(delayed = true))
        repo.onBleProximityUpdate(advertisement(b))
        assertEquals(pro2, state.model)
        assertEquals(ModelEvidence.DISPLAY, state.modelEvidence)
        repo.onBleProximityUpdate(advertisement(a))
        assertEquals(pro3, state.model)
        assertEquals(ModelEvidence.ADVERTISEMENT, state.modelEvidence)
        assertNull(state.timingModel)
        assertNull(state.reportedModel)
    }

    @Test fun chimeFloorAppliesOnlyToTheCurrentlyIdentifiedProThree() {
        repo.selectTarget(a, "AirPods Pro 3")
        repo.onConnected("AirPods Pro 3", a, pro3, confirmedData = true)
        assertEquals(0, HardwareSettings.chimeMinimum(state))
        report("A3063")
        assertEquals(15, HardwareSettings.chimeMinimum(state))
        repo.finishReading(a, false)
        assertEquals(0, HardwareSettings.chimeMinimum(state))
        repo.onDisconnected()
        repo.selectTarget(b, "AirPods Pro 3")
        repo.onConnected("AirPods Pro 3", b, pro3, confirmedData = true)
        report("A3047")
        assertEquals(pro2, state.reportedModel)
        assertEquals(0, HardwareSettings.chimeMinimum(state))
    }

    @Test fun nicknameOldCacheAndFreshAdvertisementCannotAuthorizeSpecialBehavior() {
        val cache = AppSettings.deviceModelsByAddress
        AppSettings.set(cache, DeviceModelCache.upsert(cache.value, a, pro3.id))
        repo.selectTarget(a, "AirPods Pro 3")
        assertEquals(pro3, state.model)
        assertNull(repo.timingModelFor(a))
        repo.onBleProximityUpdate(advertisement(b), discover = true)
        assertFalse(state.links.discovered)
        repo.onBleProximityUpdate(advertisement(a), discover = true)
        assertEquals(ModelEvidence.ADVERTISEMENT, state.modelEvidence)
        assertNull(state.timingModel)
        repo.onConnected("Pro 3", a, pro3, confirmedData = true)
        assertNull(state.reportedModel)
        assertNull(repo.timingModelFor(a))
    }

    @Test fun onlyTheCurrentConnectionCanAuthorizeWritesAndHistoryCannotOutliveMonitoring() {
        repo.onConnected("AirPods Pro", a, pro2)
        report("a3065")
        assertEquals(pro3, state.reportedModel)
        report("A3063")
        assertEquals(pro3, state.timingModel)
        repo.finishReading(a, false)
        assertEquals(ModelEvidence.PAIRING, state.modelEvidence)
        assertNull(state.modelNumber)
        assertNull(state.reportedModel)
        assertNull(repo.timingModelFor(b))
        assertEquals(pro3, repo.timingModelFor(a.lowercase()))
        repo.onConnected("AirPods Pro", a, pro3, confirmedData = true)
        assertNull(state.reportedModel)
        repo.onDisconnected()
        repo.stopObservingPairings()
        assertNull(repo.timingModelFor(a))
        assertEquals(pro3, repo.resolveInitialModel(a, "AirPods Pro"))
    }

    @Test fun directReportReplacesPairingHistoryButTwoConflictingCurrentReportsRevokeIt() {
        repo.cacheConfirmedModel(a, "A3065")
        repo.selectTarget(a, "AirPods Pro")
        assertEquals(pro3, state.timingModel)
        repo.onConnected("AirPods Pro", a, pro3, confirmedData = true)
        report("A3048")
        assertEquals(pro2, state.reportedModel)
        repo.onBleProximityUpdate(advertisement(a))
        assertEquals(pro2, state.reportedModel)
        report("A3064")
        assertEquals(ModelEvidence.CONFLICT, state.modelEvidence)
        assertNull(state.reportedModel)
        report("A3065")
        assertNull(repo.timingModelFor(a))
        repo.finishReading(a, false)
        assertNull(repo.timingModelFor(a))
        repo.onConnected("Pro", a, pro2, confirmedData = true)
        report("A3064")
        assertEquals(pro3, state.reportedModel)
    }

    @Test fun unknownNumbersCannotHideAProductSwitchAcrossSilentAndPublishedReports() {
        for (silentCount in 0..3) for (last in listOf("A3048", "A3065")) {
            repo.onDisconnected()
            repo.stopObservingPairings()
            repo.selectTarget(a, "Pro")
            val numbers = listOf("A3048", "A9999", last)
            val history = ReaderModels()
            numbers.take(silentCount).forEach {
                history.observe(it)
                repo.cacheConfirmedModel(a, it, history.conflict)
            }
            repo.onConnected("Pro", a, pro2, confirmedData = true)
            if (silentCount > 0) {
                repo.publishStashedDeviceInfo(AirPodsDeviceInfo(modelNumber = numbers[silentCount - 1]), history)
            }
            numbers.drop(silentCount).forEach(::report)
            if (last == "A3048") {
                assertEquals(pro2, state.reportedModel)
                assertEquals(ModelEvidence.DIRECT, state.modelEvidence)
            } else {
                assertEquals(ModelEvidence.CONFLICT, state.modelEvidence)
                assertNull(state.reportedModel)
                assertNull(repo.timingModelFor(a))
                report("A3048")
                assertEquals(ModelEvidence.CONFLICT, state.modelEvidence)
            }
        }
    }

    @Test fun unknownNumberAndUnpairingRevokeAuthorityWithoutGuessingAnotherProduct() {
        repo.onConnected("AirPods Pro 3", a, pro3)
        report("A3065")
        report("")
        assertEquals(pro3, state.reportedModel)
        report("A9999")
        assertEquals(ModelEvidence.UNRECOGNIZED, state.modelEvidence)
        assertNull(state.reportedModel)
        assertNull(repo.timingModelFor(a))
        report("A3065")
        repo.forgetDevice(a)
        report("A3065")
        assertNull(repo.timingModelFor(a))
        assertNull(state.reportedModel)
    }

    @Test fun historyIsBoundedAndAllocatedPerAddress() {
        val models = PairingModels()
        repeat(18) { models.record("target$it", pro3) }
        assertNull(models.lookup("target1"))
        assertEquals(pro3, models.lookup("TARGET2"))
        models.record("TARGET2", null)
        assertNull(models.lookup("target2"))
        assertEquals(pro3, models.lookup("target17"))
    }
}
