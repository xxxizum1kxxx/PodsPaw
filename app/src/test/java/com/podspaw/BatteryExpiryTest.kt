package com.podspaw

import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.BleProximityStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BatteryExpiryTest {
    private val repo = PodsRepository
    private val box = BatteryReading(BatteryComponent.CASE, 81, BatteryStatus.CHARGING)
    private val left = BatteryReading(BatteryComponent.LEFT, 73, BatteryStatus.NOT_CHARGING)
    private var sleep = 0L

    @Test fun widgetsCannotShowLiveChargeAfterEitherKindOfStandby() {
        val visible = PodsUiState(leftBattery = left, caseBattery = box)
        assertEquals("L 73%  C 81%", visible.formatBatterySummary("L", "R", "C"))
        for (state in listOf(
            visible.copy(links = visible.links.copy(caseDismissed = true)),
            visible.copy(caseStandbyUntil = 5_000),
        )) {
            val widget = state.forSystemSurface()
            assertFalse(widget.leftBattery.isAvailable || widget.rightBattery.isAvailable)
            assertTrue(widget.caseBattery.historical)
            assertFalse(widget.caseBattery.isCharging)
            assertEquals(state.displayCaseBattery, widget.caseBattery)
            assertEquals("", state.formatBatterySummary("L", "R", "C"))
            assertTrue(state.caseBattery.isCharging)
        }
        assertSame(visible, visible.forSystemSurface())
    }

    private fun virtualTime(test: TestScope.() -> Unit) = runTest {
        val originalScope = repo.expiryScope
        val clock = repo.elapsedMs
        val suspended = repo.suspendedMs
        val timer = SupervisorJob()
        try {
            repo.onDisconnected()
            repo.expiryScope = CoroutineScope(coroutineContext + timer)
            repo.elapsedMs = { currentTime + sleep }
            repo.suspendedMs = { sleep }
            repo.selectTarget("A", "Pods")
            test()
        } finally {
            repo.onDisconnected()
            timer.cancel()
            repo.elapsedMs = clock
            repo.suspendedMs = suspended
            repo.expiryScope = originalScope
        }
    }

    @Test fun alternatingTransmittersCanUpdateBudsWithoutExtendingCaseFreshness() = virtualTime {
        advanceTimeBy(1_000)
        val docked = BleProximityStatus(
            "A", "AirPods Pro 3", 85, 87, 61,
            leftCharging = true, rightCharging = false, caseCharging = true,
            leftInEar = false, rightInEar = true, lidOpen = false, exactPrecision = true, sampleMs = currentTime,
        )
        repo.onBleProximityUpdate(docked, discover = true)
        advanceTimeBy(1_390)
        repo.onBleProximityUpdate(docked.copy(
            rightBattery = 86, caseBattery = 60, caseCharging = false, lidReliable = false, sampleMs = currentTime,
        ))
        assertEquals(86, repo.state.value.rightBattery.level)
        assertEquals(61, repo.state.value.caseBattery.level)
        assertTrue(repo.state.value.caseBattery.isCharging)
        advanceTimeBy(28_610)
        runCurrent()
        assertTrue(repo.state.value.caseBattery.historical)
        assertFalse(repo.state.value.caseBattery.isCharging)
        advanceTimeBy(270_000)
        runCurrent()
        assertFalse(repo.state.value.caseBattery.isAvailable)
    }

    @Test fun repeatedReportsUseOneTimerAndExpireFromTheLastSample() = virtualTime {
        repo.updateBatteries(listOf(box))
        runCurrent()
        val owner = requireNotNull(repo.expiryScope.coroutineContext[kotlinx.coroutines.Job])
        val first = owner.children.single()
        repeat(300) {
            advanceTimeBy(50)
            repo.updateBatteries(listOf(box, left))
            assertSame(first, owner.children.single())
        }
        advanceTimeBy(29_999)
        runCurrent()
        assertTrue(repo.state.value.caseBattery.isCharging)
        advanceTimeBy(1)
        runCurrent()
        assertTrue(repo.state.value.caseBattery.historical)
        assertFalse(repo.state.value.caseBattery.isCharging)
        advanceTimeBy(270_000)
        runCurrent()
        assertFalse(repo.state.value.caseBattery.isAvailable || repo.state.value.leftBattery.isAvailable)
        assertFalse(owner.children.any())
    }

    @Test fun aBudUpdateAfterSleepKeepsBothOriginalCaseDeadlinesWithoutAnActivityResume() = virtualTime {
        repo.updateBatteries(listOf(box))
        runCurrent()
        sleep += 25_000L
        repo.updateBatteries(listOf(left))
        advanceTimeBy(4_999)
        runCurrent()
        assertTrue(repo.state.value.caseBattery.isCharging)
        advanceTimeBy(1)
        runCurrent()
        assertTrue(repo.state.value.caseBattery.historical)
        assertFalse(repo.state.value.caseBattery.isCharging)
        sleep += 265_000L
        repo.updateBatteries(listOf(left))
        advanceTimeBy(4_999)
        runCurrent()
        assertTrue(repo.state.value.caseBattery.isAvailable)
        advanceTimeBy(1)
        runCurrent()
        assertFalse(repo.state.value.caseBattery.isAvailable)
        assertTrue(repo.state.value.leftBattery.isAvailable)
    }

    @Test fun earlierCaseBoundaryPreemptsTheBudTimerAndResumeAccountsForSleep() = virtualTime {
        repo.updateBatteries(listOf(left))
        advanceTimeBy(1_000)
        repo.updateBatteries(listOf(box))
        advanceTimeBy(3_000)
        sleep = 26_999
        repo.refreshReadings()
        assertTrue(repo.state.value.caseBattery.isCharging)
        advanceTimeBy(1)
        runCurrent()
        assertTrue(repo.state.value.caseBattery.historical)
        sleep += 270_000
        repo.refreshReadings()
        assertFalse(repo.state.value.caseBattery.isAvailable || repo.state.value.leftBattery.isAvailable)
    }
}
