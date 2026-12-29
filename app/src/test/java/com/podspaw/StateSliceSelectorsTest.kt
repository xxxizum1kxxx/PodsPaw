package com.podspaw

import com.podspaw.audio.engine.AutoEqUiState
import com.podspaw.audio.eq.AcousticCouplingClass
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.TargetCurve
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.BluetoothLinks
import com.podspaw.data.BudPosition
import com.podspaw.data.ConnectionState
import com.podspaw.data.ControlsConfig
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.DisconnectReason
import com.podspaw.data.PodsUiState
import com.podspaw.feature.controls.toAccessibilitySwitchesSlice
import com.podspaw.feature.controls.toDeviceNameSlice
import com.podspaw.feature.controls.toHeadOrientationSlice
import com.podspaw.feature.controls.toStemsAndCallsSlice
import com.podspaw.feature.dashboard.DashboardStatus
import com.podspaw.feature.dashboard.toBatteryBentoSlice
import com.podspaw.feature.dashboard.toEntryPortalSlice
import com.podspaw.feature.dashboard.toHeroStageSlice
import com.podspaw.feature.dashboard.toListeningModeSlice
import com.podspaw.feature.dashboard.toQuickAutoEqSlice
import com.podspaw.feature.dashboard.toSmartAudioSlice
import com.podspaw.feature.eq.toEqHeroSlice
import com.podspaw.feature.eq.toEqModelKey
import com.podspaw.feature.eq.toHardwareEqSlice
import com.podspaw.feature.eq.toIntensityAndEngineSlice
import com.podspaw.feature.eq.toParametricBandsSlice
import com.podspaw.feature.eq.toPersonalTiltSlice
import com.podspaw.feature.eq.toTargetCurveSlice
import com.podspaw.feature.settings.toConnectionHealthSlice
import com.podspaw.feature.settings.toHardwareInfoSlice
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.BluetoothSession
import com.podspaw.protocol.ModelEvidence
import com.podspaw.service.mayRequestAudio
import com.podspaw.ui.shell.PodsTab
import com.podspaw.ui.shell.isAvailable
import com.podspaw.ui.shell.selectDistinct
import com.podspaw.ui.theme.audioControlHint
import com.podspaw.ui.theme.connectionLabel
import com.podspaw.ui.theme.displayNameRes
import com.podspaw.ui.theme.modelLabelRes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class StateSliceSelectorsTest {
    @Test
    fun eqRequiresTheConnectedHeadphonesToBeTheMediaOutput() {
        val active = PodsUiState(
            aacpConnected = true,
            connectionState = ConnectionState.CONNECTED,
            links = BluetoothLinks(position = BudPosition.OUTSIDE, music = true, routed = true),
        )
        assertTrue(PodsTab.EQ.isAvailable(active.mediaAvailable))
        val inactive = listOf(
            PodsUiState(),
            active.copy(connectionState = ConnectionState.CONNECTING),
            active.copy(aacpConnected = false),
            active.copy(previewDemoMode = true),
            active.withLinkState(active.links.copy(position = BudPosition.INSIDE)),
            active.withLinkState(active.links.copy(music = false, calls = true)),
            active.withLinkState(active.links.copy(routed = false)),
        )
        for (state in inactive) {
            assertFalse(state.mediaAvailable)
            assertFalse(PodsTab.EQ.isAvailable(state.mediaAvailable))
            assertTrue(PodsTab.PODS.isAvailable(state.mediaAvailable))
            assertTrue(PodsTab.SETTINGS.isAvailable(state.mediaAvailable))
        }
    }

    @Test
    fun dataWithoutMusicExplainsWhenControlsBecomeAvailable() {
        val data = PodsUiState(aacpConnected = true)
        for (position in BudPosition.entries) {
            val links = BluetoothLinks(position = position)
            for (phase in listOf(links, links.copy(requestingMusic = true), links.copy(musicUnavailable = true))) {
                val state = data.copy(links = phase)
                assertEquals(R.string.controls_after_audio, state.audioControlHint)
                if (phase.requestingMusic && position == BudPosition.OUTSIDE) {
                    assertEquals(R.string.status_connecting, state.connectionLabel)
                }
            }
        }
        assertEquals(null, PodsUiState().audioControlHint)
    }

    @Test fun incomingMusicCannotHideTheReadOnlyCaseOrUnknownPosition() {
        val ready = PodsUiState(
            aacpConnected = true,
            links = BluetoothLinks(music = true, routed = true),
            leftBattery = BatteryReading(BatteryComponent.LEFT, 98, BatteryStatus.CHARGING),
        )
        assertEquals(R.string.take_out_for_audio, ready.audioControlHint)
        assertTrue(ready.dataOnly)
        assertEquals(R.string.status_data_ready, ready.connectionLabel)
        val inside = ready.withLinkState(ready.links.copy(position = BudPosition.INSIDE))
        assertEquals(DashboardStatus.DATA_CONNECTED, ready.toHeroStageSlice().status)
        assertEquals(ready.toHeroStageSlice(), inside.toHeroStageSlice())
        assertFalse(inside.toEntryPortalSlice().isConnected || inside.mediaAvailable)
    }

    @Test fun homeShowsOnlyThreeStatesAcrossOneOpenUseReturnCycle() = runTest {
        val flow = MutableStateFlow(PodsUiState())
        val (hero, _) = collectSliceCount(flow, PodsUiState::toHeroStageSlice)
        val (labels, _) = collectSliceCount(flow) { it.toHeroStageSlice().status.label }
        val found = BluetoothLinks(discovered = true, reading = true)
        flow.value = flow.value.copy(links = found)
        flow.value = flow.value.copy(caseBattery = BatteryReading(BatteryComponent.CASE, 81, BatteryStatus.NOT_CHARGING))
        flow.value = flow.value.copy(links = found.copy(caseOpenHint = true))
        flow.value = flow.value.copy(links = found.copy(reading = false), disconnectReason = DisconnectReason.CONNECTION_FAILED)
        flow.value = flow.value.copy(aacpConnected = true, disconnectReason = DisconnectReason.NONE)
        val inside = BluetoothLinks(position = BudPosition.INSIDE, sessionId = 1L)
        flow.value = flow.value.withLinkState(inside)
        val outside = inside.copy(position = BudPosition.OUTSIDE)
        flow.value = flow.value.withLinkState(outside.copy(requestingMusic = true))
        assertFalse(flow.value.acceptsControl(1L))
        flow.value = flow.value.withLinkState(outside.copy(music = true, routed = true))
        assertTrue(flow.value.acceptsControl(1L))
        flow.value = flow.value.withLinkState(inside.copy(music = true, routed = true))
        assertFalse(flow.value.acceptsControl(1L))
        flow.value = flow.value.withLinkState(inside.copy(caseDismissed = true))
        flow.value = PodsUiState(caseBattery = flow.value.caseBattery.copy(historical = true))
        assertEquals(
            listOf(
                R.string.status_disconnected, R.string.status_data_ready, R.string.status_connected,
                R.string.status_data_ready, R.string.status_disconnected,
            ),
            labels,
        )
        assertEquals(2, hero.count { it.status == DashboardStatus.DATA_CONNECTED })
    }

    @Test fun pendingReadsAndHistoryDoNotMakeTheHomeScreenLookLive() {
        val old = BatteryReading(BatteryComponent.CASE, 81, BatteryStatus.NOT_CHARGING, historical = true)
        val pending = PodsUiState(
            links = BluetoothLinks(reading = true, discovered = true, caseOpenHint = true),
            caseBattery = old,
            connectionState = ConnectionState.CONNECTING,
        )
        assertEquals(DashboardStatus.DISCONNECTED, pending.toHeroStageSlice().status)
        assertFalse(pending.toHeroStageSlice().reconnectEnabled)
        val confirmed = PodsUiState(aacpConnected = true, caseBattery = old)
        assertEquals(DashboardStatus.DATA_CONNECTED, confirmed.toHeroStageSlice().status)
        assertFalse(confirmed.toEntryPortalSlice().isConnected)
        val disabled = PodsUiState(disconnectReason = DisconnectReason.BLUETOOTH_OFF).toHeroStageSlice()
        assertEquals(DisconnectReason.BLUETOOTH_OFF, disabled.disconnectReason)
        assertTrue(disabled.reconnectEnabled)
        val live = pending.copy(caseBattery = old.copy(historical = false))
        assertEquals(DashboardStatus.DATA_CONNECTED, live.toHeroStageSlice().status)
        assertEquals(DashboardStatus.DISCONNECTED, live.copy(caseStandbyUntil = 5_000L).toHeroStageSlice().status)
    }

    @Test fun releasedMusicLeavesAnExplicitButtonWithoutMislabelingTheReleaseAsFailure() {
        val state = PodsUiState(aacpConnected = true)
        val released = BluetoothLinks(position = BudPosition.OUTSIDE, musicReleased = true)
        val current = state.withLinkState(released)
        assertTrue(current.toHeroStageSlice().retryAudio)
        assertEquals(R.string.status_data_ready, current.connectionLabel)
        assertFalse(current.withLinkState(released.copy(position = BudPosition.INSIDE)).toHeroStageSlice().retryAudio)
        assertFalse(current.withLinkState(released.copy(requestingMusic = true)).toHeroStageSlice().retryAudio)
        assertFalse(current.withLinkState(released.copy(music = true)).toHeroStageSlice().retryAudio)
        assertFalse(current.copy(aacpConnected = false).toHeroStageSlice().retryAudio)
    }

    @Test fun audioFailureRetryRequiresEarbudsOutsideOrHeadphones() {
        val reading = PodsUiState(
            aacpConnected = true,
            rightBattery = BatteryReading(BatteryComponent.RIGHT, 80, BatteryStatus.NOT_CHARGING),
            links = BluetoothLinks(musicUnavailable = true),
        )
        for (position in BudPosition.entries) {
            val state = reading.withLinkState(reading.links.copy(position = position))
            val hero = state.toHeroStageSlice()
            assertEquals(DashboardStatus.DATA_CONNECTED, hero.status)
            assertEquals(position == BudPosition.OUTSIDE, hero.retryAudio)
            assertFalse(state.withLinkState(state.links.copy(requestingMusic = true)).toHeroStageSlice().retryAudio)
        }
        assertTrue(reading.copy(model = AirPodsModels.AirPodsMaxUSBC).toHeroStageSlice().retryAudio)
    }

    @Test fun aConfirmedHeadsetCanOfferAudioWithoutInventingAnOutOfCaseEvent() {
        for (model in AirPodsModels.all) for (level in ModelEvidence.entries) {
            val state = PodsUiState(
                deviceAddress = "A", model = model, modelEvidence = level,
                aacpConnected = true, links = BluetoothLinks(sessionId = 1),
            )
            val confirmed = model in listOf(AirPodsModels.AirPodsMax, AirPodsModels.AirPodsMaxUSBC, AirPodsModels.AirPodsMax2) &&
                level in listOf(ModelEvidence.PAIRING, ModelEvidence.DIRECT)
            val hero = state.toHeroStageSlice()
            assertEquals("${model.id} $level", confirmed, hero.retryAudio)
            assertEquals(confirmed, state.offerAudioButton)
            assertEquals(confirmed, hero.reconnectTarget?.matches(state) == true)
            val session = BluetoothSession()
            session.begin("A")
            assertFalse(session.mayRequestAudio(state, 110))
            if (!confirmed) continue
            session.begin("A", pressedAt = 110)
            assertTrue(session.mayRequestAudio(state, 111))
            assertFalse(session.mayRequestAudio(state, 10_110))
            assertFalse(state.copy(deviceAddress = null).toHeroStageSlice().retryAudio)
            val inside = state.withLinkState(state.links.copy(position = BudPosition.INSIDE, musicUnavailable = true))
            assertFalse(inside.toHeroStageSlice().retryAudio)
            val pending = state.withLinkState(state.links.copy(requestingMusic = true))
            assertFalse(pending.toHeroStageSlice().retryAudio)
            assertFalse(pending.offerAudioButton)
            assertEquals(R.string.status_connecting, pending.connectionLabel)
            assertEquals(R.string.status_audio_failed, state.copy(links = state.links.copy(musicUnavailable = true)).connectionLabel)
            assertFalse(state.withLinkState(state.links.copy(music = true)).toHeroStageSlice().retryAudio)
        }
    }

    private fun <S, T> TestScope.collectSliceCount(
        source: StateFlow<S>,
        selector: (S) -> T,
    ): Pair<MutableList<T>, kotlinx.coroutines.Job> {
        val values = mutableListOf<T>()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            source.selectDistinct(selector).collect { values += it }
        }
        return values to job
    }

    @Test
    fun chargingRowOnlyResizesWhenTheFirstChargeStartsOrTheLastStops() = runTest {
        val idle = PodsUiState()
        val flow = MutableStateFlow(idle)
        val (expanded, _) = collectSliceCount(flow) { it.toBatteryBentoSlice().showChargingRow }
        val (hero, _) = collectSliceCount(flow, PodsUiState::toHeroStageSlice)
        val left = BatteryReading(BatteryComponent.LEFT, 55, BatteryStatus.CHARGING)
        val right = BatteryReading(BatteryComponent.RIGHT, 80, BatteryStatus.OPTIMIZED_CHARGING)
        val box = BatteryReading(BatteryComponent.CASE, 48, BatteryStatus.CHARGING)

        flow.value = idle.copy(leftBattery = left)
        assertEquals(listOf(false, true), expanded)
        flow.value = flow.value.copy(leftBattery = left.copy(level = 56), rightBattery = right)
        flow.value = idle.copy(rightBattery = right)
        flow.value = idle.copy(caseBattery = box)
        assertEquals(listOf(false, true), expanded)
        flow.value = idle.copy(caseBattery = box.copy(status = BatteryStatus.NOT_CHARGING))
        assertEquals(listOf(false, true, false), expanded)
        assertEquals(1, hero.size)
    }

    @Test
    fun chargingRowIgnoresHiddenHistoricalAndInvalidReadings() {
        val charging = BatteryReading(BatteryComponent.CASE, 48, BatteryStatus.CHARGING)
        val state = PodsUiState(caseBattery = charging)
        assertFalse(state.copy(caseBattery = charging.copy(historical = true)).toBatteryBentoSlice().showChargingRow)
        assertFalse(state.copy(caseBattery = charging.copy(level = 101)).toBatteryBentoSlice().showChargingRow)
        assertFalse(state.copy(links = BluetoothLinks(caseDismissed = true)).toBatteryBentoSlice().showChargingRow)
        val max = state.copy(model = AirPodsModels.AirPodsMaxUSBC)
        assertFalse(max.toBatteryBentoSlice().showChargingRow)
        val headphones = max.copy(leftBattery = charging.copy(component = BatteryComponent.HEADSET))
        assertTrue(headphones.toBatteryBentoSlice().showChargingRow)
    }

    @Test
    fun batteryUpdateEmitsOnlyBatteryBentoSliceAcrossAllScreens() = runTest {
        val flow = MutableStateFlow(PodsUiState())

        val (hero, _) = collectSliceCount(flow, PodsUiState::toHeroStageSlice)
        val (listening, _) = collectSliceCount(flow, PodsUiState::toListeningModeSlice)
        val (battery, _) = collectSliceCount(flow, PodsUiState::toBatteryBentoSlice)
        val (smartAudio, _) = collectSliceCount(flow, PodsUiState::toSmartAudioSlice)
        val (eqModelKey, _) = collectSliceCount(flow, PodsUiState::toEqModelKey)
        val (hardwareEq, _) = collectSliceCount(flow, PodsUiState::toHardwareEqSlice)
        val (headOrientation, _) = collectSliceCount(flow, PodsUiState::toHeadOrientationSlice)
        val (deviceName, _) = collectSliceCount(flow, PodsUiState::toDeviceNameSlice)
        val (accessibility, _) = collectSliceCount(flow, PodsUiState::toAccessibilitySwitchesSlice)
        val (stemsAndCalls, _) = collectSliceCount(flow, PodsUiState::toStemsAndCallsSlice)
        val (connectionHealth, _) = collectSliceCount(flow, PodsUiState::toConnectionHealthSlice)
        val (hardwareInfo, _) = collectSliceCount(flow, PodsUiState::toHardwareInfoSlice)

        // Emit three battery telemetry frames
        flow.value = flow.value.copy(
            leftBattery = BatteryReading(BatteryComponent.LEFT, 85, BatteryStatus.NOT_CHARGING),
            rightBattery = BatteryReading(BatteryComponent.RIGHT, 82, BatteryStatus.NOT_CHARGING),
        )
        flow.value = flow.value.copy(
            leftBattery = BatteryReading(BatteryComponent.LEFT, 84, BatteryStatus.NOT_CHARGING),
        )
        flow.value = flow.value.copy(
            caseBattery = BatteryReading(BatteryComponent.CASE, 60, BatteryStatus.NOT_CHARGING),
        )

        assertEquals("BatteryBentoSlice should emit initial + 3 updates", 4, battery.size)
        assertEquals("HeroStageSlice should not emit on battery level updates", 1, hero.size)
        assertEquals("ListeningModeSlice should not emit on battery updates", 1, listening.size)
        assertEquals("SmartAudioSlice should not emit on battery updates", 1, smartAudio.size)
        assertEquals("EqModelKey should not emit on battery updates", 1, eqModelKey.size)
        assertEquals("HardwareEqSlice should not emit on battery updates", 1, hardwareEq.size)
        assertEquals("HeadOrientationSlice should not emit on battery updates", 1, headOrientation.size)
        assertEquals("DeviceNameSlice should not emit on battery updates", 1, deviceName.size)
        assertEquals("AccessibilitySwitchesSlice should not emit on battery updates", 1, accessibility.size)
        assertEquals("StemsAndCallsSlice should not emit on battery updates", 1, stemsAndCalls.size)
        assertEquals("ConnectionHealthSlice should not emit on battery updates", 1, connectionHealth.size)
        assertEquals("HardwareInfoSlice should not emit on battery updates", 1, hardwareInfo.size)
    }

    @Test
    fun adaptiveStrengthTicksEmitOnlyListeningModeSlice() = runTest {
        val flow = MutableStateFlow(PodsUiState())

        val (hero, _) = collectSliceCount(flow, PodsUiState::toHeroStageSlice)
        val (listening, _) = collectSliceCount(flow, PodsUiState::toListeningModeSlice)
        val (battery, _) = collectSliceCount(flow, PodsUiState::toBatteryBentoSlice)
        val (smartAudio, _) = collectSliceCount(flow, PodsUiState::toSmartAudioSlice)

        flow.value = flow.value.copy(adaptiveStrength = 60)
        flow.value = flow.value.copy(adaptiveStrength = 75)

        assertEquals(3, listening.size)
        assertEquals(1, hero.size)
        assertEquals(1, battery.size)
        assertEquals(1, smartAudio.size)
    }

    @Test
    fun autoEqIntensityDragEmitsOnlyHeroIntensityAndQuickCardSlices() = runTest {
        val flow = MutableStateFlow(AutoEqUiState())

        val (hero, _) = collectSliceCount(flow, AutoEqUiState::toEqHeroSlice)
        val (targetCurve, _) = collectSliceCount(flow, AutoEqUiState::toTargetCurveSlice)
        val (tilt, _) = collectSliceCount(flow, AutoEqUiState::toPersonalTiltSlice)
        val (intensity, _) = collectSliceCount(flow, AutoEqUiState::toIntensityAndEngineSlice)
        val (bands, _) = collectSliceCount(flow, AutoEqUiState::toParametricBandsSlice)
        val (quickCard, _) = collectSliceCount(flow, AutoEqUiState::toQuickAutoEqSlice)

        flow.value = flow.value.copy(intensityPercent = 80, projectedPreampDb = -3.8)
        flow.value = flow.value.copy(intensityPercent = 65, projectedPreampDb = -3.1)

        assertEquals(3, hero.size)
        assertEquals(3, intensity.size)
        assertEquals(3, quickCard.size)
        assertEquals("TargetCurveSlice must stay idle during intensity drags", 1, targetCurve.size)
        assertEquals("PersonalTiltSlice must stay idle during intensity drags", 1, tilt.size)
        assertEquals("ParametricBandsSlice must stay idle during intensity drags", 1, bands.size)

        // Switching active profile emits TargetCurve + Bands + Hero + QuickCard, not Intensity or Tilt
        val otherProfile = BuiltInEqCatalog.forModel("airpods_pro_2").first { it.id != flow.value.activeProfile.id }
        flow.value = flow.value.copy(activeProfile = otherProfile)
        assertEquals(2, targetCurve.size)
        assertEquals(2, bands.size)
        assertEquals(3, intensity.size)
        assertEquals(1, tilt.size)

        // Updating ear-gain presence emits PersonalTilt + Hero, not IntensityAndEngine
        flow.value = flow.value.copy(
            tilt = flow.value.tilt.copy(presenceGainDb = 1.5f),
            projectedLoudnessDeltaDb = -0.4,
        )
        assertEquals(2, tilt.size)
        assertEquals(3, intensity.size)
        assertEquals(5, hero.size)

        // Toggling smart headroom / equal-loudness A/B emits IntensityAndEngine + Hero, not PersonalTilt
        flow.value = flow.value.copy(
            tilt = flow.value.tilt.copy(smartHeadroom = false, loudnessMatchedBypass = false),
            projectedPreampDb = -2.2,
            projectedLoudnessDeltaDb = -1.1,
        )
        assertEquals(4, intensity.size)
        assertEquals("PersonalTiltSlice must stay idle when headroom/loudness switches toggle", 2, tilt.size)
        assertEquals(6, hero.size)
    }

    @Test
    fun couplingAwareTargetAndModelLabelsAreDistinctPerAcousticClass() {
        val modelLabels = AcousticCouplingClass.entries.map { it.modelLabelRes() }.toSet()
        assertEquals(3, modelLabels.size)
        assertEquals(R.string.eq_coupling_in_ear, AcousticCouplingClass.IN_EAR_OCCLUDED.modelLabelRes())
        assertEquals(R.string.eq_coupling_semi_open, AcousticCouplingClass.SEMI_OPEN_CONCHA.modelLabelRes())
        assertEquals(R.string.eq_coupling_over_ear, AcousticCouplingClass.OVER_EAR_CIRCUMAURAL.modelLabelRes())

        for (curve in listOf(
            TargetCurve.JM1_TILT,
            TargetCurve.JM1_NEUTRAL,
            TargetCurve.HARMAN_2019,
            TargetCurve.SMOOTH_TREBLE,
        )) {
            val perClass = AcousticCouplingClass.entries.map { curve.displayNameRes(it) }.toSet()
            assertEquals("Expected distinct coupling-aware target labels for $curve", 3, perClass.size)
        }
        assertEquals(
            R.string.eq_curve_oe_olive_clark,
            TargetCurve.HARMAN_2019.displayNameRes(AcousticCouplingClass.OVER_EAR_CIRCUMAURAL),
        )
        assertEquals(
            R.string.eq_curve_open_balanced,
            TargetCurve.JM1_TILT.displayNameRes(AcousticCouplingClass.SEMI_OPEN_CONCHA),
        )
        assertEquals(
            R.string.eq_curve_ie_jm1_tilt,
            TargetCurve.JM1_TILT.displayNameRes(AcousticCouplingClass.IN_EAR_OCCLUDED),
        )
    }

    @Test
    fun headOrientationUpdatesDoNotEmitSiblingControlsSlices() = runTest {
        val flow = MutableStateFlow(PodsUiState())

        val (headOrientation, _) = collectSliceCount(flow, PodsUiState::toHeadOrientationSlice)
        val (deviceName, _) = collectSliceCount(flow, PodsUiState::toDeviceNameSlice)
        val (accessibility, _) = collectSliceCount(flow, PodsUiState::toAccessibilitySwitchesSlice)
        val (stemsAndCalls, _) = collectSliceCount(flow, PodsUiState::toStemsAndCallsSlice)

        flow.value = flow.value.copy(
            controls = flow.value.controls.copy(headPitchDeg = 12f, headYawDeg = -8f),
        )
        flow.value = flow.value.copy(
            controls = flow.value.controls.copy(headPitchDeg = 18f, headYawDeg = -4f),
        )

        assertEquals(3, headOrientation.size)
        assertEquals(1, deviceName.size)
        assertEquals(1, accessibility.size)
        assertEquals(1, stemsAndCalls.size)
    }

    @Test
    fun diagnosticsLogEmissionIsIsolatedFromSettingsAndPodsState() = runTest {
        DiagnosticsLog.clear()
        val podsFlow = MutableStateFlow(PodsUiState())

        val (diagLines, _) = collectSliceCount(DiagnosticsLog.lines) { it }
        val (connectionHealth, _) = collectSliceCount(podsFlow, PodsUiState::toConnectionHealthSlice)
        val (themeMode, _) = collectSliceCount(AppSettings.themeMode.state) { it }
        val (notifLive, _) = collectSliceCount(AppSettings.liveNotificationEnabled.state) { it }

        DiagnosticsLog.log("Test", "frame 1")
        DiagnosticsLog.log("Test", "frame 2")

        assertEquals(3, diagLines.size)
        assertEquals(1, connectionHealth.size)
        assertEquals(1, themeMode.size)
        assertEquals(1, notifLive.size)
        DiagnosticsLog.clear()
    }

    @Test
    fun coreStateModelsAreAnnotatedImmutable() {
        var root = File(System.getProperty("user.dir") ?: ".")
        if (root.name == "app") root = root.parentFile ?: root
        val podsStateSrc = File(root, "app/src/main/java/com/podspaw/data/PodsState.kt").readText()
        val autoEqSrc = File(root, "app/src/main/java/com/podspaw/audio/engine/AutoEqController.kt").readText()

        assertTrue(
            "PodsUiState must be annotated @Immutable",
            Regex("""@Immutable\s+data class PodsUiState\b""").containsMatchIn(podsStateSrc),
        )
        assertTrue(
            "ControlsConfig must be annotated @Immutable",
            Regex("""@Immutable\s+data class ControlsConfig\b""").containsMatchIn(podsStateSrc),
        )
        assertTrue(
            "AutoEqUiState must be annotated @Immutable",
            Regex("""@Immutable\s+data class AutoEqUiState\b""").containsMatchIn(autoEqSrc),
        )
    }

    @Test
    fun screenRootsDoNotCollectMonolithicStateFlowsDirectly() {
        var root = File(System.getProperty("user.dir") ?: ".")
        if (root.name == "app") root = root.parentFile ?: root
        val featureDir = File(root, "app/src/main/java/com/podspaw/feature")

        val screens = listOf(
            "dashboard/DashboardScreen.kt" to "fun DashboardScreen(",
            "eq/AutoEqScreen.kt" to "fun AutoEqScreen(",
            "settings/SettingsScreen.kt" to "fun SettingsScreen(",
            "settings/SettingsSubScreens.kt" to "fun PlaybackSettingsScreen(",
            "settings/SettingsSubScreens.kt" to "fun SystemSettingsScreen(",
            "settings/SettingsSubScreens.kt" to "fun AppearanceSettingsScreen(",
            "settings/AdvancedDiagnosticsScreen.kt" to "fun AdvancedDiagnosticsScreen(",
            "controls/ControlsScreen.kt" to "fun ControlsScreen(",
            "controls/ControlsSubScreens.kt" to "fun HeadTrackingScreen(",
            "controls/ControlsSubScreens.kt" to "fun StemTimingScreen(",
            "controls/ControlsSubScreens.kt" to "fun CallsAndMicScreen(",
        )

        for ((relPath, signature) in screens) {
            val content = File(featureDir, relPath).readText()
            val startIdx = content.indexOf(signature)
            assertTrue("Expected $signature in $relPath", startIdx >= 0)
            // Extract body of the root composable up to the next top-level @Composable / fun declaration
            val nextDecl = Regex("""\n(?:@Composable|private fun |internal fun |fun )""")
                .find(content, startIndex = startIdx + signature.length)
            val rootBody = if (nextDecl != null) content.substring(startIdx, nextDecl.range.first) else content.substring(startIdx)

            assertFalse("$relPath root must not collect PodsRepository.state", rootBody.contains("PodsRepository.state.collectAsState"))
            assertFalse("$relPath root must not collect PodsRepository.autoEq.state", rootBody.contains("PodsRepository.autoEq.state.collectAsState"))
            assertFalse("$relPath root must not collect DiagnosticsLog.lines", rootBody.contains("DiagnosticsLog.lines.collectAsState"))
        }

        val autoEqContent = File(featureDir, "eq/AutoEqScreen.kt").readText()
        assertFalse("AutoEqScreen must not define root curveAndControls lambda", autoEqContent.contains("val curveAndControls:"))
        assertFalse("AutoEqScreen must not define root bandsAndHardware lambda", autoEqContent.contains("val bandsAndHardware:"))
        assertTrue("AutoEqScreen must hoist EQ_FREQ_TICKS", autoEqContent.contains("private val EQ_FREQ_TICKS ="))
    }
}
