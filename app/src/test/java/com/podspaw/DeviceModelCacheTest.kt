package com.podspaw

import com.podspaw.core.settings.AppSettings
import com.podspaw.data.PodsRepository
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.DeviceModelCache
import com.podspaw.protocol.DeviceValueCache
import com.podspaw.protocol.AirPodsDeviceInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceModelCacheTest {

    @After
    fun tearDown() {
        PodsRepository.stopObservingPairings()
        PodsRepository.onDisconnected(com.podspaw.data.DisconnectReason.NO_PAIRED_DEVICE)
        AppSettings.set(AppSettings.stereoModesByAddress, "")
        AppSettings.set(AppSettings.lastDeviceName, "")
        AppSettings.set(AppSettings.deviceModelsByAddress, "")
        AppSettings.set(AppSettings.lastDeviceAddress, "")
        AppSettings.set(AppSettings.lastDeviceModel, "")
    }

    @Test fun oldAllowOffChoiceCanMigrateOnlyOnceAndOnlyForTheLastAddress() {
        assertNull(AppSettings.migrateAllowOff("A", null, hasHistory = false))
        assertNull(AppSettings.migrateAllowOff("B", false, hasHistory = true))
        assertEquals("", AppSettings.migrateAllowOff("", false, hasHistory = false))
        for (choice in listOf(true, false)) {
            val migrated = requireNotNull(AppSettings.migrateAllowOff("A", choice, hasHistory = false))
            assertEquals(choice.toString(), DeviceValueCache.lookup(migrated, "a"))
            assertNull(DeviceValueCache.lookup(migrated, "B"))
        }
    }

    @Test
    fun unpairingRetiresOnlyThatDevicesModelListeningAndIdentity() {
        val a = "AA:BB:CC:11:22:33"
        val b = "AA:BB:CC:11:22:44"
        PodsRepository.onConnected("A", a, AirPodsModels.AirPodsPro3)
        PodsRepository.onDeviceInfoReceived(AirPodsDeviceInfo(modelNumber = "A3065", serialNumber = "test"))
        PodsRepository.cacheConfirmedModel(b, "A3048")
        assertEquals(AirPodsModels.AirPodsPro3.id, AppSettings.lastDeviceModel.value)
        val modes = AppSettings.stereoModesByAddress
        AppSettings.set(modes, DeviceValueCache.upsert(DeviceValueCache.upsert("", a, "2"), b, "3"))
        PodsRepository.onDisconnected()
        assertEquals("2", DeviceValueCache.lookup(modes.value, a))
        PodsRepository.forgetDevice(a.lowercase())
        assertEquals("", AppSettings.lastDeviceAddress.value)
        assertEquals("", AppSettings.lastDeviceModel.value)
        assertEquals("", AppSettings.lastDeviceName.value)
        assertNull(PodsRepository.state.value.deviceAddress)
        assertNull(PodsRepository.state.value.serialNumber)
        assertNull(PodsRepository.state.value.modelNumber)
        assertNull(DeviceModelCache.lookupModelId(AppSettings.deviceModelsByAddress.value, a))
        assertNull(DeviceValueCache.lookup(modes.value, a))
        assertEquals(AirPodsModels.AirPodsPro2USBC.id, DeviceModelCache.lookupModelId(AppSettings.deviceModelsByAddress.value, b))
        assertEquals("3", DeviceValueCache.lookup(modes.value, b))
        PodsRepository.selectTarget(a, "AirPods Pro")
        assertEquals(AirPodsModels.AirPodsPro2USBC, PodsRepository.state.value.model)
    }

    @Test
    fun unpairingANeighborDoesNotChangeTheCurrentSession() {
        val a = "AA:BB:CC:11:22:33"
        PodsRepository.onConnected("A", a, AirPodsModels.AirPodsPro3)
        val before = PodsRepository.state.value
        PodsRepository.forgetDevice("AA:BB:CC:11:22:44")
        assertEquals(before, PodsRepository.state.value)
        assertEquals(a, AppSettings.lastDeviceAddress.value)
        assertEquals("A", AppSettings.lastDeviceName.value)
    }

    @Test
    fun upsertAndLookupSupportCaseInsensitivityMultipleDevicesAndUpdates() {
        var raw = ""
        raw = DeviceModelCache.upsert(raw, "30:a7:f5:1c:5d:76", AirPodsModels.AirPodsPro3.id)
        raw = DeviceModelCache.upsert(raw, "AA:BB:CC:DD:EE:FF", AirPodsModels.AirPodsMax.id)

        assertEquals(AirPodsModels.AirPodsPro3.id, DeviceModelCache.lookupModelId(raw, "30:A7:F5:1C:5D:76"))
        assertEquals(AirPodsModels.AirPodsMax.id, DeviceModelCache.lookupModelId(raw, "aa:bb:cc:dd:ee:ff"))
        assertNull(DeviceModelCache.lookupModelId(raw, "11:22:33:44:55:66"))

        raw = DeviceModelCache.upsert(raw, "30:A7:F5:1C:5D:76", AirPodsModels.AirPodsPro2USBC.id)
        assertEquals(AirPodsModels.AirPodsPro2USBC.id, DeviceModelCache.lookupModelId(raw, "30:a7:f5:1c:5d:76"))
    }

    @Test
    fun cacheEnforcesBoundedSizeAndIgnoresMalformedEntries() {
        var raw = "broken;;=no_mac;EMPTY="
        for (i in 1..20) {
            val addr = "00:00:00:00:00:${i.toString(16).padStart(2, '0')}"
            raw = DeviceModelCache.upsert(raw, addr, AirPodsModels.AirPodsPro3.id)
        }
        assertNull(DeviceModelCache.lookupModelId(raw, "00:00:00:00:00:01"))
        assertNull(DeviceModelCache.lookupModelId(raw, "00:00:00:00:00:04"))
        assertEquals(AirPodsModels.AirPodsPro3.id, DeviceModelCache.lookupModelId(raw, "00:00:00:00:00:05"))
        assertEquals(AirPodsModels.AirPodsPro3.id, DeviceModelCache.lookupModelId(raw, "00:00:00:00:00:14"))
    }

    @Test
    fun resolveInitialModelUsesMacCacheBeforeGuessingByName() {
        val mac = "30:A7:F5:1C:5D:76"
        val updated = DeviceModelCache.upsert("", mac, AirPodsModels.AirPodsPro3.id)
        AppSettings.set(AppSettings.deviceModelsByAddress, updated)

        // Generic Bluetooth name "Wentao的AirPods Pro" would otherwise guess AirPods Pro 2 (USB-C).
        assertEquals(
            AirPodsModels.AirPodsPro3,
            PodsRepository.resolveInitialModel(mac.lowercase(), "Wentao的AirPods Pro"),
        )
        assertEquals(
            AirPodsModels.AirPodsPro2USBC,
            PodsRepository.resolveInitialModel("99:88:77:66:55:44", "Someone's AirPods Pro"),
        )
    }
}
