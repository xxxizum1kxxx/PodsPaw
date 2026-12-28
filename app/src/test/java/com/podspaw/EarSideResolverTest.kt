package com.podspaw

import com.podspaw.data.PodsRepository
import com.podspaw.protocol.AacpPacketCodec
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.EarSideResolver
import org.junit.Assert.*
import org.junit.Test

class EarSideResolverTest {
    private val primaryWorn = EarDetectionState(leftInEar = true, rightInCase = true)
    private val secondaryWorn = EarDetectionState(rightInEar = true, leftInCase = true)

    @Test fun aLatePrimaryMapsOnlyTheMostRecentRawPositionOnEitherSide() {
        for (first in listOf(BatteryComponent.LEFT, BatteryComponent.RIGHT)) {
            val sides = EarSideResolver()
            assertEquals(secondaryWorn, sides.observeRaw(secondaryWorn, 1))
            assertEquals(primaryWorn, sides.observeRaw(primaryWorn, 20))
            assertNull(sides.deadline)
            val invalid = byteArrayOf(2, first.code, 0, 101, 2, 0, 4, 0, 90, 1, 0)
            assertNull(sides.onPrimary(AacpPacketCodec.decodeBatteryPrimaryComponent(invalid), 30))
            assertNull(sides.onPrimary(BatteryComponent.CASE, 40))
            assertNull(sides.onPrimary(BatteryComponent.HEADSET, 50))
            assertNull(sides.primaryRight)
            val right = first == BatteryComponent.RIGHT
            val correction = sides.onPrimary(first, 1_000)
            assertEquals(if (right) secondaryWorn else null, correction)
            assertNull(sides.onPrimary(first, 1_100))
            assertEquals(if (right) secondaryWorn else primaryWorn, sides.observeRaw(primaryWorn, 1_200))
            assertNull(sides.deadline)
        }
    }

    @Test fun normalBatteryFirstAndMidSessionHandoffStillUseTheShortSwapWindow() {
        val sides = EarSideResolver()
        assertNull(sides.onPrimary(BatteryComponent.RIGHT, 0))
        val left = EarDetectionState(leftInEar = true)
        val right = EarDetectionState(rightInEar = true)
        assertEquals(right, sides.observeRaw(left, 14))
        assertEquals(right, sides.observeRaw(right, 300))
        assertEquals(480L, sides.deadline)
        assertEquals(right, sides.onPrimary(BatteryComponent.LEFT, 393))
        assertNull(sides.deadline)
        assertEquals(right, sides.observeRaw(right, 454))
    }

    @Test fun incompletePositionIsMirroredWithItsKnownFlagsAndNeverCrossesReaders() {
        val first = EarSideResolver()
        val oneKnown = EarDetectionState(leftInEar = true, rightKnown = false)
        assertEquals(oneKnown, first.observeRaw(oneKnown, 10))
        assertEquals(EarDetectionState(rightInEar = true, leftKnown = false),
            first.onPrimary(BatteryComponent.RIGHT, 90))
        val next = EarSideResolver()
        assertNull(next.primaryRight)
        assertNull(next.onPrimary(BatteryComponent.RIGHT, 200))
    }

    @Test fun relabelingCannotInventAnotherMediaTransitionOrChangeTheNumberOfBuds() {
        val repo = PodsRepository
        val prior = repo.onEarDetectionEvent
        val events = mutableListOf<EarDetectionState>()
        try {
            repo.onDisconnected()
            repo.selectTarget("A", "Pods")
            repo.updateLinks { it.copy(sessionId = 42, music = true, routed = true) }
            repo.onConnected("Pods", "A", AirPodsModels.AirPodsPro3, confirmedData = true)
            repo.onEarDetectionEvent = { events.add(it) }
            repo.updateEarDetection(primaryWorn)
            assertTrue(repo.state.value.mediaAvailable)
            repo.correctEarSides(secondaryWorn)
            repo.correctEarSides(EarDetectionState(leftInEar = true, rightInEar = true))
            assertEquals(secondaryWorn, repo.state.value.earDetection)
            assertEquals(listOf(primaryWorn), events)
        } finally {
            repo.onEarDetectionEvent = prior
            repo.onDisconnected()
        }
    }
}
