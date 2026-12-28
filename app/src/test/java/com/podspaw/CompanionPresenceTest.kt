package com.podspaw

import android.companion.DevicePresenceEvent
import com.podspaw.service.CompanionPresence
import com.podspaw.service.CompanionTarget
import com.podspaw.service.PresenceWake
import org.junit.Assert.*
import org.junit.Test

class CompanionPresenceTest {
    private val a = CompanionTarget(7, "AA")
    private val b = CompanionTarget(8, "BB")
    private val pairs = listOf(a, b)

    @Test fun onlyPositiveSystemEventsWakeAndOnlyARealConnectionSuggestsACheck() {
        assertEquals(PresenceWake.OBSERVE, CompanionPresence.wake(DevicePresenceEvent.EVENT_BLE_APPEARED))
        assertEquals(PresenceWake.CHECK_LINK, CompanionPresence.wake(DevicePresenceEvent.EVENT_BT_CONNECTED))
        for (event in listOf(-1, DevicePresenceEvent.EVENT_BLE_DISAPPEARED,
            DevicePresenceEvent.EVENT_BT_DISCONNECTED, DevicePresenceEvent.EVENT_SELF_MANAGED_APPEARED,
            DevicePresenceEvent.EVENT_SELF_MANAGED_DISAPPEARED, 100)
        ) assertNull(CompanionPresence.wake(event))
    }

    @Test fun validateEachApiGenerationAgainstCurrentAssociations() {
        val legacy = CompanionTarget(null, "AA")
        assertEquals(legacy, CompanionPresence.target(listOf(legacy), null, "aa"))
        assertEquals(a, CompanionPresence.target(pairs, 7, "aa"))
        assertEquals(b, CompanionPresence.target(pairs, 8, null))
        assertNull(CompanionPresence.target(pairs, 7, "bb"))
        assertNull(CompanionPresence.target(pairs, DevicePresenceEvent.NO_ASSOCIATION, null))
        assertNull(CompanionPresence.target(pairs, 0, "AA"))
        assertNull(CompanionPresence.target(pairs, null, null))
        assertNull(CompanionPresence.target(pairs, null, " "))
        assertNull(CompanionPresence.target(listOf(b), 7, null)) // removed after the event was queued
        assertNull(CompanionPresence.target(listOf(a, b.copy(id = 7)), 7, null))
    }

    @Test fun missingPreferredPairDoesNotRegisterEveryOtherDevice() {
        assertEquals(listOf(a), CompanionPresence.observationTargets(pairs, " aa ", true))
        assertEquals(listOf(b), CompanionPresence.observationTargets(listOf(b), null, true))
        assertTrue(CompanionPresence.observationTargets(pairs, null, true).isEmpty())
        assertTrue(CompanionPresence.observationTargets(pairs, "CC", true).isEmpty())
        assertEquals(pairs, CompanionPresence.observationTargets(pairs, "AA", false))
    }
}
