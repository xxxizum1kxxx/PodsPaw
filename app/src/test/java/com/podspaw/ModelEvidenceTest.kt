package com.podspaw

import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DisconnectReason
import com.podspaw.data.PodsRepository
import com.podspaw.protocol.AirPodsDeviceInfo
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.BleProximityStatus
import com.podspaw.protocol.DeviceModelCache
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
