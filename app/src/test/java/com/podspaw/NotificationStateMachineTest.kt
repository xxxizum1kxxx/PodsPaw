package com.podspaw

import com.podspaw.audio.eq.TargetCurve
import com.podspaw.data.ConnectionState
import com.podspaw.data.BatteryReadingMerger
import com.podspaw.data.BatteryReadingMerger.Source
import com.podspaw.data.PodsUiState
import com.podspaw.data.BluetoothLinks
import com.podspaw.data.ListeningSync
import com.podspaw.notification.liveStatus
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.EarDetectionState
import com.podspaw.notification.NotificationActionEffect
import com.podspaw.notification.NotificationStateMachine
import com.podspaw.notification.formatLiveNotificationContent
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.ModelEvidence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationStateMachineTest {

    private val controlled = PodsUiState(
        connectionState = ConnectionState.CONNECTED, aacpConnected = true, deviceAddress = "A",
        deviceName = "AirPods", links = BluetoothLinks(sessionId = 101L, music = true),
        earDetection = EarDetectionState(true, true),
        listeningSync = ListeningSync(oneBudKnown = true, modeKnown = true),
    )

    @Test fun identicalLiveTextWithANewReaderReplacesTheButtonsExactlyOnce() {
        val sm = NotificationStateMachine()
        fun render(s: PodsUiState) = sm.evaluate(s, true, true, false, false, 15, null)
            .filterIsInstance<NotificationActionEffect.ShowLiveStatus>()
        val first = render(controlled).single()
        assertTrue(first.canCycle)
        assertEquals(101L, first.session)
        assertTrue(render(controlled).isEmpty())
        val new = controlled.copy(links = controlled.links.copy(sessionId = 102L))
        assertEquals(102L, render(new).single().session)
        assertTrue(render(new).isEmpty())
        assertEquals(101L, first.session)
        assertNull(new.liveStatus(null, false, null).session)
        assertNull(new.copy(aacpConnected = false).liveStatus(null, true, null).session)
        assertNull(new.copy(previewDemoMode = true).liveStatus(null, true, null).session)
    }

    @Test fun unavailableListeningActionsNeverRemoveIndependentEqControls() {
        val sm = NotificationStateMachine()
        val stereo = controlled.copy(listeningMode = ListeningMode.TRANSPARENCY)
        fun render(s: PodsUiState) = sm.evaluate(s, true, true, false, false, 15, null)
            .filterIsInstance<NotificationActionEffect.ShowLiveStatus>().single()
        assertTrue(render(stereo).canCycle)
        val mono = render(stereo.copy(
            earDetection = EarDetectionState(true, false),
            controls = stereo.controls.copy(ancWithOneBud = false),
        ))
        assertFalse(mono.canCycle)
        assertEquals(101L, mono.session)
        val basic = stereo.copy(model = AirPodsModels.AirPods3).liveStatus(null, true, null)
        assertFalse(basic.canCycle)
        assertEquals(101L, basic.session)
        assertTrue(render(stereo).canCycle)
    }

    private fun bud(component: BatteryComponent, level: Int, status: BatteryStatus = BatteryStatus.NOT_CHARGING) =
        BatteryReading(component, level, status)

    @Test fun fallingBackToAnOlderChargingOrHighSampleCannotRestartALowAlert() {
        for (scan in listOf(bud(BatteryComponent.LEFT, 10, BatteryStatus.CHARGING), bud(BatteryComponent.LEFT, 20))) {
            val sm = NotificationStateMachine()
            val merger = BatteryReadingMerger()
            val low = bud(BatteryComponent.LEFT, 10)
            fun update(reading: BatteryReading, at: Long): Boolean {
                merger.record(reading, Source.DIRECT, at)
                val state = controlled.copy(leftBattery = merger.reading(BatteryComponent.LEFT, at))
                return sm.evaluate(state, false, false, false, true, 15, null)
                    .any { it is NotificationActionEffect.ShowLowBatteryAlert }
            }
            merger.record(scan, Source.PRECISE, 10)
            assertTrue(update(low, 11))
            sm.alertDelivery(BatteryComponent.LEFT, true)
            assertFalse(update(low.copy(status = BatteryStatus.DISCONNECTED), 12))
            assertEquals(scan.level, merger.reading(BatteryComponent.LEFT, 12).level)
            assertFalse(update(low.copy(level = 9), 13))
            assertFalse(update(scan, 14))
            assertTrue(update(low, 15))
        }
    }

    @Test fun anOldLowReadingCannotTriggerAnAlertUntilMeasuredAgain() {
        val sm = NotificationStateMachine()
        val merger = BatteryReadingMerger()
        val low = bud(BatteryComponent.LEFT, 10)
        fun alert(at: Long): Boolean {
            val state = controlled.copy(leftBattery = merger.reading(BatteryComponent.LEFT, at))
            return sm.evaluate(state, false, false, false, true, 15, null)
                .any { it is NotificationActionEffect.ShowLowBatteryAlert }
        }
        merger.record(low, Source.COARSE, 10)
        merger.record(low.copy(level = 52), Source.DIRECT, 11)
        assertFalse(alert(11))
        merger.endDirect()
        assertEquals(10, merger.reading(BatteryComponent.LEFT, 12).level)
        assertFalse(alert(12))
        merger.record(low, Source.COARSE, 13)
        assertTrue(alert(13))
    }

    @Test fun alternateHeadsetAndLeftSlotsShareOneDischargeCycle() {
        for (first in listOf(BatteryComponent.LEFT, BatteryComponent.HEADSET)) {
            val sm = NotificationStateMachine()
            val state = controlled.copy(model = AirPodsModels.AirPodsMax, modelEvidence = ModelEvidence.DIRECT)
            fun update(sample: PodsUiState) = sm.evaluate(sample, false, false, false, true, 15, null)
            val low = state.copy(leftBattery = bud(first, 12), rightBattery = bud(BatteryComponent.RIGHT, 9))
            val posted = update(low).filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().single()
            assertEquals(BatteryComponent.HEADSET, posted.component)
            sm.alertDelivery(posted.component, succeeded = true)
            val alternate = if (first == BatteryComponent.LEFT) BatteryComponent.HEADSET else BatteryComponent.LEFT
            assertTrue(update(low.copy(leftBattery = bud(alternate, 10))).isEmpty())
            val charging = low.copy(leftBattery = bud(alternate, 10, BatteryStatus.CHARGING))
            assertTrue(update(charging).single() is NotificationActionEffect.DismissLowBatteryAlert)
            assertTrue(update(low).single() is NotificationActionEffect.ShowLowBatteryAlert)
        }
    }

    @Test fun resolvingTheProductAfterTheFirstAlertDoesNotReplayTheSameAlert() {
        val sm = NotificationStateMachine()
        fun update(state: PodsUiState) = sm.evaluate(state, false, false, false, true, 15, null)
        val low = controlled.copy(leftBattery = bud(BatteryComponent.LEFT, 10))
        val first = update(low).filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().single()
        sm.alertDelivery(first.component, true)
        assertTrue(update(low.copy(
            model = AirPodsModels.AirPodsMaxUSBC, modelEvidence = ModelEvidence.DIRECT,
            leftBattery = bud(BatteryComponent.HEADSET, 10),
        )).isEmpty())
    }

    @Test
    fun disconnectedDismissesNotificationByDefault() {
        val sm = NotificationStateMachine()
        val effects = sm.evaluate(
            state = PodsUiState(connectionState = ConnectionState.DISCONNECTED),
            liveStatusEnabled = true,
            liveActionsEnabled = true,
            silentStandbyEnabled = false,
            lowBatteryAlertEnabled = true,
            lowBatteryThreshold = 15,
            activeEqCurve = TargetCurve.JM1_TILT,
        )
        assertEquals(listOf(NotificationActionEffect.DismissLiveStatus), effects)
    }

    @Test
    fun connectingNeverEmitsErrorOrLiveStatusUnlessStandbyOptIn() {
        val sm = NotificationStateMachine()
        val connecting = PodsUiState(
            connectionState = ConnectionState.CONNECTING,
            leftBattery = bud(BatteryComponent.LEFT, 10),
        )
        val defaultEffects = sm.evaluate(connecting, true, true, false, true, 15, TargetCurve.JM1_TILT)
        assertEquals(listOf(NotificationActionEffect.DismissLiveStatus), defaultEffects)

        val standbyEffects = sm.evaluate(connecting, true, true, true, true, 15, TargetCurve.JM1_TILT)
        assertEquals(listOf(NotificationActionEffect.ShowStandbyStatus), standbyEffects)
    }

    @Test
    fun disconnectedWithSilentStandbyEmitsStandbyStatusWithoutLowBatteryAlerts() {
        val sm = NotificationStateMachine()
        val disconnected = PodsUiState(
            connectionState = ConnectionState.DISCONNECTED,
            leftBattery = bud(BatteryComponent.LEFT, 10),
        )
        val effects = sm.evaluate(
            state = disconnected,
            liveStatusEnabled = true,
            liveActionsEnabled = true,
            silentStandbyEnabled = true,
            lowBatteryAlertEnabled = true,
            lowBatteryThreshold = 15,
            activeEqCurve = TargetCurve.JM1_TILT,
        )
        assertEquals(listOf(NotificationActionEffect.ShowStandbyStatus), effects)
    }

    @Test
    fun disconnectedLowBatteryDoesNotTriggerSpuriousAlert() {
        val sm = NotificationStateMachine()
        val disconnectedLow = PodsUiState(
            connectionState = ConnectionState.DISCONNECTED,
            leftBattery = bud(BatteryComponent.LEFT, 8),
            rightBattery = bud(BatteryComponent.RIGHT, 5),
        )
        val effects = sm.evaluate(disconnectedLow, true, true, false, true, 15, null)
        assertEquals(listOf(NotificationActionEffect.DismissLiveStatus), effects)
    }

    @Test
    fun connectedShowsSingleLiveStatusWithBatteryAndEqTag() {
        val sm = NotificationStateMachine()
        val state = PodsUiState(
            connectionState = ConnectionState.CONNECTED,
            deviceName = "AirPods Pro 2",
            listeningMode = ListeningMode.ANC,
            leftBattery = bud(BatteryComponent.LEFT, 90),
            rightBattery = bud(BatteryComponent.RIGHT, 88),
            caseBattery = bud(BatteryComponent.CASE, 70),
        )
        val effects = sm.evaluate(
            state = state,
            liveStatusEnabled = true,
            liveActionsEnabled = true,
            silentStandbyEnabled = false,
            lowBatteryAlertEnabled = true,
            lowBatteryThreshold = 15,
            activeEqCurve = TargetCurve.JM1_TILT,
        )
        val live = effects.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().single()
        assertEquals("AirPods Pro 2", live.deviceName)
        assertEquals(ListeningMode.ANC, live.listeningMode)
        assertEquals(90, live.leftBattery.level)
        assertEquals(88, live.rightBattery.level)
        assertEquals(70, live.caseBattery.level)
        assertEquals(TargetCurve.JM1_TILT, live.eqCurve)
        assertTrue(live.showActions)
    }

    @Test
    fun connectedPreservesListeningModeAndActionFlagSemantically() {
        val sm = NotificationStateMachine()
        for (mode in ListeningMode.entries) {
            val state = PodsUiState(
                connectionState = ConnectionState.CONNECTED,
                deviceName = "AirPods Pro 2",
                listeningMode = mode,
            )
            val effects = sm.evaluate(
                state = state,
                liveStatusEnabled = true,
                liveActionsEnabled = false,
                silentStandbyEnabled = false,
                lowBatteryAlertEnabled = false,
                lowBatteryThreshold = 15,
                activeEqCurve = null,
            )
            val live = effects.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().single()
            assertEquals("AirPods Pro 2", live.deviceName)
            assertEquals(mode, live.listeningMode)
            assertFalse(live.leftBattery.isAvailable)
            assertFalse(live.rightBattery.isAvailable)
            assertFalse(live.caseBattery.isAvailable)
            assertNull(live.eqCurve)
            assertFalse(live.showActions)
        }
    }

    @Test
    fun liveNotificationFormatterUsesLocalizedLabelsAndFallback() {
        val (enTitle, enBody) = formatLiveNotificationContent(
            deviceName = "AirPods Pro 2",
            modeLabel = "Noise Cancellation",
            batterySummary = "L 90%  R 88%",
            eqTag = "JM-1",
            connectedFallback = "Connected",
        )
        assertEquals("AirPods Pro 2  Noise Cancellation", enTitle)
        assertEquals("L 90%  R 88%   JM-1", enBody)

        val (zhTitle, zhFallbackBody) = formatLiveNotificationContent(
            deviceName = "AirPods Pro 2",
            modeLabel = "降噪",
            batterySummary = "",
            eqTag = null,
            connectedFallback = "已连接",
        )
        assertEquals("AirPods Pro 2  降噪", zhTitle)
        assertEquals("已连接", zhFallbackBody)
    }

    @Test
    fun liveStatusDisabledStillAllowsSingleLowBatteryAlertWithoutLiveCard() {
        val sm = NotificationStateMachine()
        val low = PodsUiState(
            connectionState = ConnectionState.CONNECTED,
            leftBattery = bud(BatteryComponent.LEFT, 12),
        )
        val effects = sm.evaluate(
            state = low,
            liveStatusEnabled = false,
            liveActionsEnabled = true,
            silentStandbyEnabled = true,
            lowBatteryAlertEnabled = true,
            lowBatteryThreshold = 15,
            activeEqCurve = TargetCurve.JM1_TILT,
        )
        assertEquals(1, effects.filterIsInstance<NotificationActionEffect.DismissLiveStatus>().size)
        assertEquals(0, effects.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().size)
        assertEquals(1, effects.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)
    }

    @Test
    fun lowBatteryExhaustiveLifecycleCoversHysteresisRechargeDisconnectAndReconnect() {
        val sm = NotificationStateMachine()
        val base = PodsUiState(
            connectionState = ConnectionState.CONNECTED,
            deviceName = "AirPods Pro 3",
            leftBattery = bud(BatteryComponent.LEFT, 85),
            rightBattery = bud(BatteryComponent.RIGHT, 84),
        )

        // 1. Connect healthy -> live card only
        val step1 = sm.evaluate(base, true, true, false, true, 15, TargetCurve.JM1_TILT)
        assertEquals(1, step1.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().size)
        assertEquals(0, step1.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)

        // 2. Drops to 16% (above threshold) -> still no alert
        val step2 = sm.evaluate(base.copy(leftBattery = bud(BatteryComponent.LEFT, 16)), true, true, false, true, 15, TargetCurve.JM1_TILT)
        assertEquals(0, step2.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)

        // 3. Crosses threshold (15%) -> fires ONCE for Left
        val step3 = sm.evaluate(base.copy(leftBattery = bud(BatteryComponent.LEFT, 15)), true, true, false, true, 15, TargetCurve.JM1_TILT)
        val firstAlert = step3.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().single()
        assertEquals(BatteryComponent.LEFT, firstAlert.component)
        assertEquals(15, firstAlert.level)
        assertEquals("AirPods Pro 3", firstAlert.deviceName)

        // 4. Stays low (14%, 10%) -> ZERO duplicate alerts
        val step4a = sm.evaluate(base.copy(leftBattery = bud(BatteryComponent.LEFT, 14)), true, true, false, true, 15, null)
        val step4b = sm.evaluate(base.copy(leftBattery = bud(BatteryComponent.LEFT, 10)), true, true, false, true, 15, null)
        assertEquals(0, step4a.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)
        assertEquals(0, step4b.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)

        // 5. Partial non-charging rebound to 19% (below threshold+5% = 20%) -> latch stays armed, no new alert on drop
        sm.evaluate(base.copy(leftBattery = bud(BatteryComponent.LEFT, 19)), true, true, false, true, 15, null)
        val step5 = sm.evaluate(base.copy(leftBattery = bud(BatteryComponent.LEFT, 14)), true, true, false, true, 15, null)
        assertEquals(0, step5.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)

        // 6. Recharges above hysteresis (20%+) -> latch resets; subsequent drop fires ONCE again
        sm.evaluate(base.copy(leftBattery = bud(BatteryComponent.LEFT, 22, BatteryStatus.CHARGING)), true, true, false, true, 15, null)
        val step6 = sm.evaluate(base.copy(leftBattery = bud(BatteryComponent.LEFT, 13)), true, true, false, true, 15, null)
        assertEquals(1, step6.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)

        // 7. Disconnect -> live status dismissed, cycle reset
        val step7 = sm.evaluate(base.copy(connectionState = ConnectionState.DISCONNECTED), true, true, false, true, 15, null)
        assertEquals(listOf(NotificationActionEffect.DismissLiveStatus), step7)

        // 8. Reconnect while still low -> fresh cycle fires ONCE
        val step8 = sm.evaluate(base.copy(leftBattery = bud(BatteryComponent.LEFT, 12)), true, true, false, true, 15, null)
        assertEquals(1, step8.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().size)
        assertEquals(1, step8.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)
    }

    @Test
    fun readOnlyCaseDoesNotStartAnotherAlertCycleOrShowLiveControls() {
        val sm = NotificationStateMachine()
        val active = PodsUiState(
            connectionState = ConnectionState.CONNECTED, aacpConnected = true,
            leftBattery = bud(BatteryComponent.LEFT, 10),
        )
        fun events(s: PodsUiState) = sm.evaluate(s, true, true, false, true, 15, null)
        assertTrue(events(active).any { it is NotificationActionEffect.ShowLowBatteryAlert })
        val inside = active.copy(connectionState = ConnectionState.DISCONNECTED)
        assertEquals(listOf(NotificationActionEffect.DismissLiveStatus), events(inside))
        assertFalse(events(active).any { it is NotificationActionEffect.ShowLowBatteryAlert })
    }

    @Test
    fun bothBudsCrossingThresholdEmitOneAlertEachOnce() {
        val sm = NotificationStateMachine()
        val lowBoth = PodsUiState(
            connectionState = ConnectionState.CONNECTED,
            leftBattery = bud(BatteryComponent.LEFT, 11),
            rightBattery = bud(BatteryComponent.RIGHT, 12),
        )
        val first = sm.evaluate(lowBoth, true, true, false, true, 15, null)
        val alerts = first.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>()
        assertEquals(2, alerts.size)
        assertEquals(setOf(BatteryComponent.LEFT, BatteryComponent.RIGHT), alerts.map { it.component }.toSet())

        val second = sm.evaluate(lowBoth, true, true, false, true, 15, null)
        assertEquals(0, second.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)
    }

    @Test fun alertOwnershipSurvivesReaderRotationButNeverASwitchToAnotherPair() {
        val sm = NotificationStateMachine()
        val a = controlled.copy(leftBattery = bud(BatteryComponent.LEFT, 10))
        fun events(s: PodsUiState) = sm.evaluate(s, true, true, false, true, 15, null)
        assertTrue(events(a).any { it is NotificationActionEffect.ShowLowBatteryAlert })
        sm.alertDelivery(BatteryComponent.LEFT, true)
        assertFalse(events(a.copy(links = a.links.copy(sessionId = 102))).any {
            it is NotificationActionEffect.ShowLowBatteryAlert
        })
        val handoff = events(a.copy(deviceAddress = "B"))
        assertTrue(handoff.any { it is NotificationActionEffect.DismissLowBatteryAlert })
        assertTrue(handoff.any { it is NotificationActionEffect.ShowLowBatteryAlert })
        sm.alertDelivery(BatteryComponent.LEFT, true)
        assertTrue(events(a.copy(deviceAddress = "B")).isEmpty())
    }

    @Test fun chargingCanRearmInsideTheCaseButMissingOrHistoricalValuesCannot() {
        val sm = NotificationStateMachine()
        val low = controlled.copy(leftBattery = bud(BatteryComponent.LEFT, 10))
        val inside = low.copy(connectionState = ConnectionState.DISCONNECTED)
        fun alert(s: PodsUiState) = sm.evaluate(s, true, true, false, true, 15, null)
            .any { it is NotificationActionEffect.ShowLowBatteryAlert }
        assertTrue(alert(low))
        assertFalse(alert(inside.copy(leftBattery = low.leftBattery.copy(historical = true, level = 90))))
        assertFalse(alert(low))
        assertFalse(alert(inside.copy(leftBattery = low.leftBattery.copy(status = BatteryStatus.DISCONNECTED))))
        assertFalse(alert(low))
        assertFalse(alert(inside.copy(leftBattery = bud(BatteryComponent.LEFT, 12, BatteryStatus.CHARGING))))
        assertTrue(alert(low))
        assertFalse(alert(inside.copy(leftBattery = bud(BatteryComponent.LEFT, 22))))
        assertTrue(alert(low))
    }

    @Test fun permissionAndFailedPostsLeaveOnlyTheUndeliveredBudEligible() {
        val sm = NotificationStateMachine()
        val low = controlled.copy(leftBattery = bud(BatteryComponent.LEFT, 10), rightBattery = bud(BatteryComponent.RIGHT, 14))
        fun events(enabled: Boolean) = sm.evaluate(low, true, true, false, enabled, 15, null)
            .filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().map { it.component }
        assertTrue(events(false).isEmpty())
        assertEquals(listOf(BatteryComponent.LEFT, BatteryComponent.RIGHT), events(true))
        sm.alertDelivery(BatteryComponent.LEFT, true)
        sm.alertDelivery(BatteryComponent.RIGHT, false)
        assertEquals(listOf(BatteryComponent.RIGHT), events(true))
        sm.alertDelivery(BatteryComponent.RIGHT, true)
        val partial = low.copy(leftBattery = bud(BatteryComponent.LEFT, 97))
        val effects = sm.evaluate(partial, true, true, false, true, 15, null)
        assertEquals(listOf(BatteryComponent.LEFT),
            effects.filterIsInstance<NotificationActionEffect.DismissLowBatteryAlert>().map { it.component })
        assertTrue(sm.evaluate(partial, true, true, false, true, 15, null).isEmpty())
    }

    @Test
    fun optimizedChargingClearsLowBatteryLatchAndSuppressedWhenDisabled() {
        val sm = NotificationStateMachine()
        val low = PodsUiState(
            connectionState = ConnectionState.CONNECTED,
            leftBattery = bud(BatteryComponent.LEFT, 12),
        )
        // Disabled -> never fires
        val disabled = sm.evaluate(low, true, true, false, false, 15, null)
        assertEquals(0, disabled.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)

        // Enabled -> fires once
        assertEquals(1, sm.evaluate(low, true, true, false, true, 15, null).filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)
        // Optimized charging resets latch
        sm.evaluate(low.copy(leftBattery = bud(BatteryComponent.LEFT, 12, BatteryStatus.OPTIMIZED_CHARGING)), true, true, false, true, 15, null)
        // Back off charger at 12% -> fires once again
        assertEquals(1, sm.evaluate(low, true, true, false, true, 15, null).filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)
    }

    @Test
    fun togglingNotificationSettingsUpdatesOrDismissesLiveStatusImmediately() {
        val sm = NotificationStateMachine()
        val connected = PodsUiState(
            connectionState = ConnectionState.CONNECTED,
            deviceName = "AirPods Pro 2",
            listeningMode = ListeningMode.ANC,
            leftBattery = bud(BatteryComponent.LEFT, 80),
            rightBattery = bud(BatteryComponent.RIGHT, 82),
        )

        val withActions = sm.evaluate(connected, true, true, false, true, 15, TargetCurve.JM1_TILT)
            .filterIsInstance<NotificationActionEffect.ShowLiveStatus>().single()
        assertTrue(withActions.showActions)

        // Disabling actions updates card immediately
        val withoutActions = sm.evaluate(connected, true, false, false, true, 15, TargetCurve.JM1_TILT)
            .filterIsInstance<NotificationActionEffect.ShowLiveStatus>().single()
        assertFalse(withoutActions.showActions)

        // Disabling live notification dismisses live card immediately
        val dismissed = sm.evaluate(connected, false, false, true, true, 15, TargetCurve.JM1_TILT)
        assertEquals(listOf(NotificationActionEffect.DismissLiveStatus), dismissed)
    }

    @Test
    fun identicalConnectedLiveStatusPayloadsDeduplicateWhileFieldChangesEmitUpdates() {
        val sm = NotificationStateMachine()
        val connected = PodsUiState(
            connectionState = ConnectionState.CONNECTED,
            deviceName = "AirPods Pro 2",
            listeningMode = ListeningMode.ANC,
            leftBattery = bud(BatteryComponent.LEFT, 90),
            rightBattery = bud(BatteryComponent.RIGHT, 88),
        )

        // First evaluation emits ShowLiveStatus
        val first = sm.evaluate(connected, true, true, false, true, 15, TargetCurve.JM1_TILT)
        assertEquals(1, first.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().size)

        // Identical consecutive payload emits nothing
        val duplicate = sm.evaluate(connected, true, true, false, true, 15, TargetCurve.JM1_TILT)
        assertTrue(duplicate.isEmpty())

        // Battery change emits a new ShowLiveStatus
        val batteryChanged = sm.evaluate(
            connected.copy(leftBattery = bud(BatteryComponent.LEFT, 89)),
            true, true, false, true, 15, TargetCurve.JM1_TILT,
        )
        assertEquals(1, batteryChanged.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().size)
        assertTrue(
            sm.evaluate(
                connected.copy(leftBattery = bud(BatteryComponent.LEFT, 89)),
                true, true, false, true, 15, TargetCurve.JM1_TILT,
            ).isEmpty(),
        )

        // Listening mode change emits a new ShowLiveStatus
        val modeChanged = sm.evaluate(
            connected.copy(
                leftBattery = bud(BatteryComponent.LEFT, 89),
                listeningMode = ListeningMode.TRANSPARENCY,
            ),
            true, true, false, true, 15, TargetCurve.JM1_TILT,
        )
        assertEquals(1, modeChanged.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().size)

        // EQ tag change emits a new ShowLiveStatus
        val eqChanged = sm.evaluate(
            connected.copy(
                leftBattery = bud(BatteryComponent.LEFT, 89),
                listeningMode = ListeningMode.TRANSPARENCY,
            ),
            true, true, false, true, 15, null,
        )
        assertEquals(1, eqChanged.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().size)

        // Inline actions flag change emits a new ShowLiveStatus
        val actionsChanged = sm.evaluate(
            connected.copy(
                leftBattery = bud(BatteryComponent.LEFT, 89),
                listeningMode = ListeningMode.TRANSPARENCY,
            ),
            true, false, false, true, 15, null,
        )
        val updated = actionsChanged.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().single()
        assertFalse(updated.showActions)
    }

    @Test
    fun silentStandbyAndRepeatedDismissEventsDeduplicateAndReconnectPostsNormally() {
        val sm = NotificationStateMachine()
        val disconnected = PodsUiState(connectionState = ConnectionState.DISCONNECTED)
        val connected = PodsUiState(
            connectionState = ConnectionState.CONNECTED,
            deviceName = "AirPods Pro 2",
            listeningMode = ListeningMode.ANC,
            leftBattery = bud(BatteryComponent.LEFT, 80),
        )

        // Repeated silent standby payloads deduplicate
        val standbyFirst = sm.evaluate(disconnected, true, true, true, true, 15, null)
        assertEquals(listOf(NotificationActionEffect.ShowStandbyStatus), standbyFirst)
        assertTrue(sm.evaluate(disconnected, true, true, true, true, 15, null).isEmpty())

        // Transition to dismiss emits once, then repeated dismisses deduplicate
        val dismissFirst = sm.evaluate(disconnected, true, true, false, true, 15, null)
        assertEquals(listOf(NotificationActionEffect.DismissLiveStatus), dismissFirst)
        assertTrue(sm.evaluate(disconnected, true, true, false, true, 15, null).isEmpty())

        // Reconnect posts normally after dismiss
        val reconnect = sm.evaluate(connected, true, true, false, true, 15, TargetCurve.JM1_TILT)
        assertEquals(1, reconnect.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().size)

        // Disconnect again emits DismissLiveStatus once, then deduplicates
        assertEquals(
            listOf(NotificationActionEffect.DismissLiveStatus),
            sm.evaluate(disconnected, true, true, false, true, 15, null),
        )
        assertTrue(sm.evaluate(disconnected, true, true, false, true, 15, null).isEmpty())
    }

    @Test
    fun invalidateLiveStatusReemitsLiveCardWhilePreservingLowBatteryHysteresis() {
        val sm = NotificationStateMachine()
        val low = PodsUiState(
            connectionState = ConnectionState.CONNECTED,
            deviceName = "AirPods Pro 2",
            leftBattery = bud(BatteryComponent.LEFT, 12),
        )

        val first = sm.evaluate(low, true, true, false, true, 15, TargetCurve.JM1_TILT)
        assertEquals(1, first.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().size)
        assertEquals(1, first.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)

        // Unchanged call emits neither live status nor low-battery alert
        assertTrue(sm.evaluate(low, true, true, false, true, 15, TargetCurve.JM1_TILT).isEmpty())

        // Invalidating live status re-emits ShowLiveStatus without re-firing low-battery alert
        sm.invalidateLiveStatus()
        val afterInvalidate = sm.evaluate(low, true, true, false, true, 15, TargetCurve.JM1_TILT)
        assertEquals(1, afterInvalidate.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().size)
        assertEquals(0, afterInvalidate.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)

        // Full resetCycle clears both latches
        sm.resetCycle()
        val afterReset = sm.evaluate(low, true, true, false, true, 15, TargetCurve.JM1_TILT)
        assertEquals(1, afterReset.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().size)
        assertEquals(1, afterReset.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)
    }

    @Test
    fun customEqNameUpdatesAndDeduplicatesLiveStatus() {
        val sm = NotificationStateMachine()
        val connected = PodsUiState(
            connectionState = ConnectionState.CONNECTED,
            deviceName = "AirPods Pro 3",
            listeningMode = ListeningMode.ANC,
            leftBattery = bud(BatteryComponent.LEFT, 90),
        )
        val first = sm.evaluate(connected, true, true, false, true, 15, TargetCurve.CUSTOM, "自定义 1")
            .filterIsInstance<NotificationActionEffect.ShowLiveStatus>().single()
        assertEquals("自定义 1", first.eqCustomName)

        // Identical custom name deduplicates
        assertTrue(sm.evaluate(connected, true, true, false, true, 15, TargetCurve.CUSTOM, "自定义 1").isEmpty())

        // Renaming custom profile emits an updated live notification
        val renamed = sm.evaluate(connected, true, true, false, true, 15, TargetCurve.CUSTOM, "Late Night")
            .filterIsInstance<NotificationActionEffect.ShowLiveStatus>().single()
        assertEquals("Late Night", renamed.eqCustomName)
    }
}
