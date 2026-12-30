package com.podspaw

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.podspaw.feature.settings.DemoModelPickerSheetContent
import com.podspaw.feature.settings.LicensesSheetContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.podspaw.audio.engine.AutoEqEngineStatus
import com.podspaw.audio.engine.AutoEqUiState
import com.podspaw.audio.engine.EqComparison
import com.podspaw.audio.eq.AutoEqProfile
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.BuiltInProfileOverride
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.LegacyEqLayout
import com.podspaw.audio.eq.PersonalTiltConfig
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.AncRestriction
import com.podspaw.feature.dashboard.ModeHintBanner
import com.podspaw.data.BluetoothLinks
import com.podspaw.data.BudPosition
import com.podspaw.data.ConnectionState
import com.podspaw.data.ControlsConfig
import com.podspaw.data.DisconnectReason
import com.podspaw.data.PodsUiState
import com.podspaw.data.ListeningIssue
import com.podspaw.data.ListeningSync
import com.podspaw.feature.controls.ControlsScreen
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.HeadGesture
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.ModelEvidence
import com.podspaw.service.PodsService
import com.podspaw.ui.shell.LocalPreviewAutoEqProMode
import com.podspaw.ui.shell.LocalPreviewAutoEqState
import com.podspaw.ui.shell.LocalPreviewPodsState
import com.podspaw.ui.shell.MainShell
import com.podspaw.ui.shell.PodsTab
import com.podspaw.ui.shell.SubDestination
import com.podspaw.ui.theme.ApplySystemBars
import com.podspaw.ui.theme.PodsTheme
import com.podspaw.ui.theme.podsIsDark

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        com.podspaw.data.PodsRepository.refreshReadings()
        if (AppSettings.autoConnectEnabled.value &&
            AppSettings.onboardingCompleted.value &&
            PodsService.hasBluetoothPermissions(this)
        ) {
            PodsService.startIfNeeded(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PodsTheme {
                ApplySystemBars(window = window, appDark = podsIsDark())
                MainShell(
                    initialSub = if (AppSettings.onboardingCompleted.value) {
                        SubDestination.NONE
                    } else {
                        SubDestination.ONBOARDING
                    },
                )
            }
        }
    }
}

private fun sampleConnectedState(): PodsUiState = PodsUiState(
    connectionState = ConnectionState.CONNECTED,
    aacpConnected = true,
    links = BluetoothLinks(position = BudPosition.OUTSIDE, music = true, routed = true),
    bleLidOpen = false,
    bleExactPrecision = true,
    deviceName = "AirPods Pro 2",
    model = AirPodsModels.AirPodsPro2USBC,
    modelNumber = "A3047",
    firmwareVersion = "7E93",
    hardwareRevision = "1.0.0",
    serialNumber = "H3Q9X2PAW",
    leftBattery = BatteryReading(BatteryComponent.LEFT, 92, BatteryStatus.NOT_CHARGING),
    rightBattery = BatteryReading(BatteryComponent.RIGHT, 89, BatteryStatus.NOT_CHARGING),
    caseBattery = BatteryReading(BatteryComponent.CASE, 68, BatteryStatus.OPTIMIZED_CHARGING),
    earDetection = EarDetectionState(leftInEar = true, rightInEar = true),
    listeningMode = ListeningMode.ANC,
    listeningSync = ListeningSync(oneBudKnown = true, modeKnown = true),
    adaptiveStrength = 62,
    conversationalAwareness = true,
    personalizedVolume = true,
    controls = ControlsConfig(
        headTrackingEnabled = true,
        headPitchDeg = 8f,
        headYawDeg = -14f,
        headRollDeg = 2f,
        headCalibrated = true,
        lastHeadGesture = HeadGesture.NOD_YES,
    ),
    rootlessSupported = true,
    hiddenApiExempted = true,
)

private fun sampleDisconnectedState(): PodsUiState = PodsUiState(
    connectionState = ConnectionState.DISCONNECTED,
    disconnectReason = DisconnectReason.NO_PAIRED_DEVICE,
    deviceName = "",
    model = AirPodsModels.AirPodsPro2USBC,
    rootlessSupported = true,
    hiddenApiExempted = true,
)

private fun sampleConnectingState(): PodsUiState = PodsUiState(
    connectionState = ConnectionState.CONNECTING,
    disconnectReason = DisconnectReason.NONE,
    deviceName = "AirPods Pro 3",
    model = AirPodsModels.AirPodsPro3,
    rootlessSupported = true,
    hiddenApiExempted = true,
)

@Composable
private fun PreviewShell(
    state: PodsUiState,
    dark: Boolean,
    tab: PodsTab = PodsTab.PODS,
    sub: SubDestination = SubDestination.NONE,
    stack: List<SubDestination> = emptyList(),
    autoEqState: AutoEqUiState? = null,
    autoEqProMode: Boolean? = null,
) {
    CompositionLocalProvider(
        LocalPreviewPodsState provides state,
        LocalPreviewAutoEqState provides (autoEqState ?: if (tab == PodsTab.PODS && state.mediaAvailable) {
            previewEq(state.model.eqModelKey, identified = state.model.supportsAutomaticEq)
        } else null),
        LocalPreviewAutoEqProMode provides autoEqProMode,
    ) {
        PodsTheme(darkOverride = dark, seedOverride = 0xFF5B6BC0.toInt(), accentOverride = 0xFF39A0A8.toInt()) {
            MainShell(initialTab = tab, initialSub = sub, initialStack = stack)
        }
    }
}

@Preview(name = "Phone Light Connected", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun DashboardPhoneLightPreview() {
    PreviewShell(sampleConnectedState(), dark = false, tab = PodsTab.PODS)
}

@Preview(name = "Phone Dark Connected", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun DashboardPhoneDarkPreview() {
    PreviewShell(sampleConnectedState(), dark = true, tab = PodsTab.PODS)
}

@Preview(name = "Phone Light Transparency ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardTransparencyLightZhPreview() {
    PreviewShell(
        sampleConnectedState().copy(
            deviceName = "AirPods Pro 3",
            model = AirPodsModels.AirPodsPro3,
            listeningMode = ListeningMode.TRANSPARENCY,
        ),
        dark = false,
        tab = PodsTab.PODS,
    )
}

@Preview(name = "Phone Dark Transparency ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardTransparencyDarkZhPreview() {
    PreviewShell(
        sampleConnectedState().copy(
            deviceName = "AirPods Pro 3",
            model = AirPodsModels.AirPodsPro3,
            listeningMode = ListeningMode.TRANSPARENCY,
        ),
        dark = true,
        tab = PodsTab.PODS,
    )
}

@Preview(name = "Phone Dark Adaptive ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardAdaptiveDarkZhPreview() {
    PreviewShell(
        sampleConnectedState().copy(
            deviceName = "AirPods Pro 3",
            model = AirPodsModels.AirPodsPro3,
            listeningMode = ListeningMode.ADAPTIVE,
            adaptiveStrength = 64,
        ),
        dark = true,
        tab = PodsTab.PODS,
    )
}

@Preview(name = "Compact Phone Dark ZH", widthDp = 360, heightDp = 800, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardCompactPhoneZhPreview() {
    PreviewShell(
        sampleConnectedState().copy(
            deviceName = "AirPods Pro 3",
            model = AirPodsModels.AirPodsPro3,
            listeningMode = ListeningMode.TRANSPARENCY,
        ),
        dark = true,
        tab = PodsTab.PODS,
    )
}

private fun previewEq(
    key: String,
    profile: AutoEqProfile = BuiltInEqCatalog.defaultForModel(key),
    identified: Boolean = true,
    legacy: Boolean = false,
    sampleRate: Int = 48000,
    bands: Int = 127,
    tone: PersonalTiltConfig = PersonalTiltConfig(),
): AutoEqUiState {
    val source = GraphicEqProjector.project(profile, tilt = tone, sampleRate = sampleRate.toDouble())
    val projected = if (legacy) {
        LegacyEqLayout(doubleArrayOf(60.0, 230.0, 910.0, 3600.0, 14000.0), -1500, 1500).project(source)
    } else {
        GraphicEqProjector.resampleToBandCount(source, bands, sampleRate, tone.smartHeadroom && identified)
    }
    val status = when {
        !identified -> AutoEqEngineStatus.Bypassed
        legacy -> AutoEqEngineStatus.DegradedLegacyFallback
        else -> AutoEqEngineStatus.Active(bands)
    }
    return AutoEqUiState(
        airPodsConnected = true,
        connectionStateKnown = true,
        routedToAirPods = true,
        audioRouteKnown = true,
        matchedModelKey = key.takeIf { identified },
        activeProfile = profile,
        engineStatus = status,
        activeBandCount = projected.bandGainsDb.size,
        tilt = tone,
        projectedSampleRateHz = sampleRate,
        projectedPreampDb = projected.preampDb,
        projectedStrictPreampDb = projected.strictPreampDb,
        usingSmartHeadroom = projected.smartHeadroom,
        projectedLoudnessDeltaDb = projected.kWeightedLoudnessDeltaDb,
    )
}

@Preview(name = "Auto-EQ Phone Light ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun AutoEqPhoneLightZhPreview() {
    PreviewShell(
        sampleConnectedState().copy(deviceName = "AirPods 4 (ANC)", model = AirPodsModels.AirPods4ANC),
        dark = false, tab = PodsTab.EQ, autoEqState = previewEq("airpods_4_anc"), autoEqProMode = false,
    )
}

@Preview(name = "Auto-EQ Phone Dark ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun AutoEqPhoneDarkZhPreview() {
    PreviewShell(
        sampleConnectedState().copy(deviceName = "AirPods Pro 3", model = AirPodsModels.AirPodsPro3),
        dark = true, tab = PodsTab.EQ, autoEqState = previewEq("airpods_pro_3"), autoEqProMode = false,
    )
}

@Preview(name = "Auto-EQ Pro Dark ZH", widthDp = 412, heightDp = 2050, locale = "zh-rCN", showBackground = true)
@Composable
private fun AutoEqProPro3DarkZhPreview() {
    val factory = BuiltInEqCatalog.defaultForModel("airpods_pro_3")
    val modifiedBands = factory.bands.mapIndexed { idx, band ->
        if (idx == 0) band.copy(gainDb = 1.2) else band
    }
    val strictPreamp = GraphicEqProjector.computeSafePreamp(modifiedBands)
    val modified = factory.copy(bands = modifiedBands, preampDb = strictPreamp)
    PreviewShell(
        sampleConnectedState().copy(deviceName = "AirPods Pro 3", model = AirPodsModels.AirPodsPro3),
        dark = true, tab = PodsTab.EQ,
        autoEqState = previewEq(factory.modelKey, modified).copy(
            builtInOverrides = mapOf(factory.id to BuiltInProfileOverride(modifiedBands, strictPreamp)),
            canUndo = true,
        ),
        autoEqProMode = true,
    )
}

@Preview(name = "Auto-EQ Pro AirPods 4 ANC Dark ZH", widthDp = 412, heightDp = 2000, locale = "zh-rCN", showBackground = true)
@Composable
private fun AutoEqProAirPods4AncDarkZhPreview() {
    PreviewShell(
        sampleConnectedState().copy(deviceName = "AirPods 4 (ANC)", model = AirPodsModels.AirPods4ANC),
        dark = true, tab = PodsTab.EQ,
        autoEqState = previewEq("airpods_4_anc", sampleRate = 44100, bands = 32),
        autoEqProMode = true,
    )
}

@Preview(name = "Auto-EQ Pro AirPods Max Light EN", widthDp = 412, heightDp = 1840, locale = "en", showBackground = true)
@Composable
private fun AutoEqProMaxLightEnPreview() {
    PreviewShell(
        sampleConnectedState().copy(
            deviceName = "AirPods Max",
            model = AirPodsModels.AirPodsMax,
            leftBattery = BatteryReading(BatteryComponent.HEADSET, 84, BatteryStatus.NOT_CHARGING),
        ),
        dark = false, tab = PodsTab.EQ, autoEqProMode = true,
        autoEqState = previewEq("airpods_max", tone = PersonalTiltConfig(smartHeadroom = true)),
    )
}

@Preview(name = "Auto-EQ legacy", widthDp = 320, heightDp = 1360, locale = "en", showBackground = true)
@Composable
private fun AutoEqLegacyPreview() {
    PreviewShell(
        sampleConnectedState().copy(
            deviceName = "AirPods 4 (ANC)", model = AirPodsModels.AirPods4ANC,
            listeningMode = ListeningMode.TRANSPARENCY,
        ),
        dark = false, tab = PodsTab.EQ, autoEqProMode = true,
        autoEqState = previewEq("airpods_4_anc", legacy = true, tone = PersonalTiltConfig(smartHeadroom = true)),
    )
}

@Preview(name = "Auto-EQ preamp only", widthDp = 360, heightDp = 1030, locale = "en", showBackground = true)
@Composable
private fun AutoEqPreampOnlyPreview() {
    PreviewShell(
        sampleConnectedState().copy(deviceName = "AirPods Pro 3", model = AirPodsModels.AirPodsPro3),
        dark = true, tab = PodsTab.EQ, autoEqProMode = true,
        autoEqState = previewEq("airpods_pro_3", bands = 16).copy(comparison = EqComparison.PREAMP_ONLY),
    )
}

@Preview(name = "Auto-EQ landscape", widthDp = 840, heightDp = 390, locale = "zh-rCN", showBackground = true)
@Composable
private fun AutoEqLandscapePreview() {
    PreviewShell(
        sampleConnectedState(), dark = false, tab = PodsTab.EQ, autoEqProMode = true,
        autoEqState = previewEq("airpods_pro_2"),
    )
}

@Preview(name = "Auto-EQ pending match", widthDp = 360, heightDp = 820, locale = "zh-rCN", showBackground = true)
@Composable
private fun AutoEqPendingMatchPreview() {
    PreviewShell(
        sampleConnectedState().copy(model = AirPodsModels.AirPodsMaxUSBC),
        dark = false, tab = PodsTab.EQ, autoEqProMode = true,
        autoEqState = previewEq("airpods_max", identified = false),
    )
}

@Preview(name = "Quick EQ states", widthDp = 320, heightDp = 260, locale = "zh-rCN", showBackground = true)
@Composable
private fun QuickEqPreview() {
    PodsTheme(darkOverride = false) {
        Surface {
            Column(Modifier.padding(16.dp)) {
                val state = previewEq("airpods_pro_3")
                QuickEqRow(state) {}
                QuickEqRow(state.copy(comparison = EqComparison.ORIGINAL)) {}
                QuickEqRow(previewEq("airpods_max", identified = false)) {}
                QuickEqRow(state.copy(inCallBypass = true)) {}
            }
        }
    }
}

@Preview(name = "Phone Light Disconnected", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun DashboardPhoneLightDisconnectedPreview() {
    PreviewShell(sampleDisconnectedState(), dark = false, tab = PodsTab.PODS)
}

@Preview(name = "Phone Dark Disconnected", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun DashboardPhoneDarkDisconnectedPreview() {
    PreviewShell(sampleDisconnectedState(), dark = true, tab = PodsTab.PODS)
}

@Preview(name = "Phone Dark Connecting", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun DashboardPhoneDarkConnectingPreview() {
    PreviewShell(sampleConnectingState(), dark = true, tab = PodsTab.PODS)
}

@Preview(name = "Landscape Short Window", widthDp = 840, heightDp = 390, showBackground = true)
@Composable
private fun DashboardLandscapeShortPreview() {
    PreviewShell(sampleConnectedState(), dark = true, tab = PodsTab.PODS)
}

@Preview(name = "Landscape open case ZH", widthDp = 780, heightDp = 360, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardLandscapeCasePreview() {
    PreviewShell(sampleNearbyCase(open = true), dark = false)
}

@Preview(name = "Landscape single ear", widthDp = 720, heightDp = 360, showBackground = true)
@Composable
private fun DashboardLandscapeSinglePreview() {
    PreviewShell(singleBudSample(), dark = false)
}

@Preview(name = "Landscape adaptive ZH", widthDp = 880, heightDp = 412, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardLandscapeAdaptivePreview() {
    PreviewShell(sampleConnectedState().copy(
        deviceName = "AirPods Pro 3",
        model = AirPodsModels.AirPodsPro3,
        listeningMode = ListeningMode.ADAPTIVE,
        adaptiveStrength = 64,
    ), dark = true)
}

@Preview(name = "Tablet Dashboard ZH", widthDp = 1280, heightDp = 800, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardTabletZhPreview() {
    PreviewShell(sampleConnectedState(), dark = true, tab = PodsTab.PODS)
}

@Preview(name = "Tablet Auto-EQ Dark", widthDp = 1280, heightDp = 800, showBackground = true)
@Composable
private fun AutoEqTabletDarkPreview() {
    PreviewShell(sampleConnectedState(), dark = true, tab = PodsTab.EQ, autoEqState = previewEq("airpods_pro_2"), autoEqProMode = true)
}

@Preview(name = "Tablet Controls Dark", widthDp = 1280, heightDp = 800, showBackground = true)
@Composable
private fun ControlsTabletDarkPreview() {
    PreviewShell(sampleConnectedState(), dark = true, tab = PodsTab.PODS, sub = SubDestination.CONTROLS)
}

@Preview(name = "Tablet Settings ZH", widthDp = 1280, heightDp = 800, locale = "zh-rCN", showBackground = true)
@Composable
private fun SettingsTabletZhPreview() {
    PreviewShell(sampleConnectedState(), dark = true, tab = PodsTab.SETTINGS)
}

@Preview(name = "Controls after return ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun ControlsAfterReturnPreview() {
    PreviewShell(
        sampleConnectedState().copy(
            connectionState = ConnectionState.DISCONNECTED,
            links = BluetoothLinks(position = BudPosition.INSIDE, music = true, routed = true),
            earDetection = EarDetectionState(leftInCase = true, rightInCase = true),
        ),
        dark = false,
        stack = listOf(SubDestination.CONTROLS, SubDestination.HEAD_TRACKING),
    )
}

@Preview(name = "Controls Phone Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun ControlsPhoneDarkPreview() {
    PreviewShell(sampleConnectedState(), dark = true, tab = PodsTab.PODS, sub = SubDestination.CONTROLS)
}

@Preview(name = "Controls Phone Dark ZH", widthDp = 412, heightDp = 1240, locale = "zh-rCN", showBackground = true)
@Composable
private fun ControlsPhoneDarkZhPreview() {
    PreviewShell(sampleConnectedState(), dark = true, tab = PodsTab.PODS, sub = SubDestination.CONTROLS)
}

@Preview(name = "Pro 3 inline readout", widthDp = 320, fontScale = 1.6f, locale = "en", showBackground = true)
@Composable
private fun ControlsToneReadoutPreview() {
    ToneReadoutSample(held = false)
}

@Preview(name = "Pro 3 held tone bar", widthDp = 320, fontScale = 1.6f, locale = "en", showBackground = true)
@Composable
private fun ControlsToneHeldPreview() {
    ToneReadoutSample(held = true)
}

@Composable
private fun ToneReadoutSample(held: Boolean) {
    PodsTheme(darkOverride = false, seedOverride = 0xFF5B6BC0.toInt()) {
        val title = androidx.compose.ui.res.stringResource(R.string.controls_tone_volume)
        com.podspaw.ui.components.GroupedSliderRow(title, RoundedCornerShape(24.dp)) {
            com.podspaw.feature.controls.ToneVolumeSlider(
                title = title,
                level = 87f,
                minimum = 15,
                editing = held,
                onValueChange = {},
                onValueChangeFinished = {},
            )
        }
    }
}

@Preview(name = "Pro 3 tone midpoint", widthDp = 412, heightDp = 1240, locale = "zh-rCN", showBackground = true)
@Composable
private fun ControlsToneMidpointPreview() {
    ControlsTonePreviewContent(volume = 50, dark = false)
}

@Preview(name = "Pro 3 tone minimum", widthDp = 360, heightDp = 1240, locale = "zh-rCN", showBackground = true)
@Composable
private fun ControlsToneMinimumPreview() {
    ControlsTonePreviewContent(volume = 15, dark = true)
}

@Composable
private fun ControlsTonePreviewContent(volume: Int, dark: Boolean) {
    val sample = sampleConnectedState()
    PreviewShell(
        sample.copy(
            deviceName = "AirPods Pro 3",
            deviceAddress = "preview",
            model = AirPodsModels.AirPodsPro3,
            modelEvidence = ModelEvidence.DIRECT,
            modelNumber = "A3063",
            controls = sample.controls.copy(chimeVolume = volume),
        ),
        dark = dark,
        sub = SubDestination.CONTROLS,
    )
}

@Preview(name = "Pro 1 cycle without Off", widthDp = 360, heightDp = 800, locale = "zh-rCN", showBackground = true)
@Composable
private fun ControlsTwoModesPreview() {
    val current = sampleConnectedState()
    PreviewShell(current.copy(
        deviceName = "AirPods Pro",
        model = AirPodsModels.AirPodsPro1,
        modelNumber = "A2084",
        controls = current.controls.copy(allowOffListeningMode = false),
    ), dark = false, sub = SubDestination.CONTROLS)
}

@Preview(name = "Settings Phone ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun SettingsPhoneZhPreview() {
    PreviewShell(sampleConnectedState(), dark = true, tab = PodsTab.SETTINGS)
}

@Preview(name = "Head Tracking Phone Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun HeadTrackingPhoneDarkPreview() {
    PreviewShell(
        sampleConnectedState(),
        dark = true,
        tab = PodsTab.PODS,
        stack = listOf(SubDestination.CONTROLS, SubDestination.HEAD_TRACKING),
    )
}

@Preview(name = "Head Tracking Calibrating Dark ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun HeadTrackingCalibratingDarkZhPreview() {
    val base = sampleConnectedState()
    PreviewShell(
        base.copy(
            controls = base.controls.copy(
                headTrackingEnabled = true,
                headCalibrated = false,
                headPitchDeg = 0f,
                headYawDeg = 0f,
                headRollDeg = 0f,
            ),
        ),
        dark = true,
        tab = PodsTab.PODS,
        stack = listOf(SubDestination.CONTROLS, SubDestination.HEAD_TRACKING),
    )
}

@Preview(name = "Stem Timing Phone Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun StemTimingPhoneDarkPreview() {
    PreviewShell(
        sampleConnectedState(),
        dark = true,
        tab = PodsTab.PODS,
        stack = listOf(SubDestination.CONTROLS, SubDestination.STEM_TIMING),
    )
}

@Preview(name = "Calls And Mic Phone Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun CallsAndMicPhoneDarkPreview() {
    PreviewShell(
        sampleConnectedState(),
        dark = true,
        tab = PodsTab.PODS,
        stack = listOf(SubDestination.CONTROLS, SubDestination.CALLS_AND_MIC),
    )
}

@Preview(name = "Playback Settings Phone ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun PlaybackSettingsPhoneZhPreview() {
    PreviewShell(
        sampleConnectedState(),
        dark = true,
        tab = PodsTab.SETTINGS,
        stack = listOf(SubDestination.SETTINGS_PLAYBACK),
    )
}

@Preview(name = "System Settings Phone ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun SystemSettingsPhoneZhPreview() {
    PreviewShell(
        sampleConnectedState(),
        dark = true,
        tab = PodsTab.SETTINGS,
        stack = listOf(SubDestination.SETTINGS_SYSTEM),
    )
}

@Preview(name = "Appearance Settings Phone ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun AppearanceSettingsPhoneZhPreview() {
    PreviewShell(
        sampleConnectedState(),
        dark = true,
        tab = PodsTab.SETTINGS,
        stack = listOf(SubDestination.SETTINGS_APPEARANCE),
    )
}

@Preview(name = "Advanced Diagnostics Phone Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun AdvancedDiagnosticsPhoneDarkPreview() {
    PreviewShell(
        sampleConnectedState(),
        dark = true,
        tab = PodsTab.SETTINGS,
        stack = listOf(SubDestination.ADVANCED_DIAGNOSTICS),
    )
}

@Preview(name = "Advanced Diagnostics Phone Dark ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun AdvancedDiagnosticsPhoneDarkZhPreview() {
    PreviewShell(
        sampleConnectedState(),
        dark = true,
        tab = PodsTab.SETTINGS,
        stack = listOf(SubDestination.ADVANCED_DIAGNOSTICS),
    )
}

@Preview(name = "Advanced Diagnostics Phone Light ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun AdvancedDiagnosticsPhoneLightZhPreview() {
    PreviewShell(
        sampleConnectedState(),
        dark = false,
        tab = PodsTab.SETTINGS,
        stack = listOf(SubDestination.ADVANCED_DIAGNOSTICS),
    )
}

@Preview(name = "Demo Model Picker Sheet Dark ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun DemoModelPickerSheetDarkZhPreview() {
    PodsTheme(darkOverride = true, seedOverride = 0xFF5B6BC0.toInt(), accentOverride = 0xFF39A0A8.toInt()) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f),
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        BottomSheetDefaults.DragHandle()
                        DemoModelPickerSheetContent(
                            selectedModelId = AirPodsModels.AirPodsMaxUSBC.id,
                            onSelect = { _ -> Unit },
                            onClose = { Unit },
                        )
                    }
                }
            }
        }
    }
}

@Preview(name = "Licenses Sheet Dark ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun LicensesSheetDarkZhPreview() {
    LicensesSheetPreviewContainer(dark = true)
}

@Preview(name = "Licenses Sheet Light ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun LicensesSheetLightZhPreview() {
    LicensesSheetPreviewContainer(dark = false)
}

@Composable
private fun LicensesSheetPreviewContainer(dark: Boolean) {
    PodsTheme(darkOverride = dark, seedOverride = 0xFF5B6BC0.toInt(), accentOverride = 0xFF39A0A8.toInt()) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f),
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        BottomSheetDefaults.DragHandle()
                        LicensesSheetContent(
                            onOpenUrl = { _ -> Unit },
                            onClose = { Unit },
                        )
                    }
                }
            }
        }
    }
}

@Preview(name = "Connecting audio ZH", widthDp = 360, heightDp = 800, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardConnectingAudioZhPreview() {
    PreviewShell(
        sampleConnectedState().copy(
            connectionState = ConnectionState.DISCONNECTED,
            links = BluetoothLinks(position = BudPosition.OUTSIDE, requestingMusic = true),
        ),
        dark = true,
    )
}

@Preview(name = "Tablet audio unavailable ZH", widthDp = 1280, heightDp = 800, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardAudioUnavailableZhPreview() {
    PreviewShell(
        sampleConnectedState().copy(
            connectionState = ConnectionState.DISCONNECTED,
            links = BluetoothLinks(position = BudPosition.OUTSIDE, musicUnavailable = true),
        ),
        dark = false,
    )
}

@Preview(name = "Released audio ZH", widthDp = 360, heightDp = 800, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardAudioReleasedPreview() {
    PreviewShell(sampleConnectedState().copy(
        connectionState = ConnectionState.DISCONNECTED,
        links = BluetoothLinks(position = BudPosition.OUTSIDE, musicReleased = true),
    ), dark = false)
}

@Preview(name = "Headphones data only ZH", widthDp = 360, heightDp = 800, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardHeadphonesDataPreview() {
    PreviewShell(PodsUiState(
        aacpConnected = true,
        deviceName = "AirPods Max",
        deviceAddress = "preview",
        model = AirPodsModels.AirPodsMaxUSBC,
        modelEvidence = ModelEvidence.DIRECT,
        leftBattery = BatteryReading(BatteryComponent.HEADSET, 76, BatteryStatus.NOT_CHARGING),
    ), dark = false)
}

@Preview(name = "Nearby headset", widthDp = 360, heightDp = 800, showBackground = true)
@Preview(name = "Nearby headset ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardHeadphonesNearbyPreview() {
    PreviewShell(PodsUiState(
        links = BluetoothLinks(discovered = true),
        deviceName = "AirPods Max",
        deviceAddress = "preview",
        model = AirPodsModels.AirPodsMax,
        modelEvidence = ModelEvidence.ADVERTISEMENT,
        leftBattery = BatteryReading(BatteryComponent.HEADSET, 80, BatteryStatus.CHARGING, approximate = true),
    ), dark = true)
}

@Preview(name = "Nearby battery", widthDp = 360, heightDp = 800, showBackground = true)
@Preview(name = "Nearby battery ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardNearbyBatteryPreview() {
    PreviewShell(sampleNearbyCase(open = false), dark = true)
}

@Preview(name = "Case before reply", widthDp = 360, heightDp = 800, showBackground = true)
@Preview(name = "Case before reply large text", widthDp = 400, heightDp = 866, fontScale = 1.3f, showBackground = true)
@Preview(name = "Case before reply ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardCaseBeforeReplyPreview() {
    PreviewShell(sampleNearbyCase(open = true), dark = false)
}

private fun sampleNearbyCase(open: Boolean) = sampleConnectingState().copy(
    connectionState = ConnectionState.DISCONNECTED,
    links = BluetoothLinks(reading = true, discovered = true, lidKnown = open, caseOpenHint = open),
    bleLidOpen = open,
    leftBattery = BatteryReading(BatteryComponent.LEFT, 100, BatteryStatus.CHARGING),
    rightBattery = BatteryReading(BatteryComponent.RIGHT, 100, BatteryStatus.CHARGING),
    caseBattery = BatteryReading(BatteryComponent.CASE, 81, BatteryStatus.NOT_CHARGING),
)

@Preview(name = "Open case", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardOpenCasePreview() {
    PreviewShell(
        sampleConnectedState().copy(
            deviceName = "AirPods Pro 3",
            model = AirPodsModels.AirPodsPro3,
            connectionState = ConnectionState.DISCONNECTED,
            bleLidOpen = true,
            links = com.podspaw.data.BluetoothLinks(
                position = com.podspaw.data.BudPosition.INSIDE, music = true, routed = true,
            ),
            earDetection = EarDetectionState(leftInCase = true, rightInCase = true),
        ),
        dark = false,
        tab = PodsTab.PODS,
    )
}

@Preview(name = "In-case standby", widthDp = 360, heightDp = 800, showBackground = true)
@Preview(name = "In-case standby ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardInCaseStandbyPreview() {
    PreviewShell(
        sampleConnectedState().copy(
            deviceName = "AirPods Pro 3",
            model = AirPodsModels.AirPodsPro3,
            connectionState = ConnectionState.DISCONNECTED,
            links = BluetoothLinks(position = BudPosition.INSIDE, music = true),
            earDetection = EarDetectionState(leftInCase = true, rightInCase = true),
            caseStandbyUntil = 5_000L,
        ),
        dark = true,
    )
}

@Preview(name = "Closed case", widthDp = 360, heightDp = 800, showBackground = true)
@Preview(name = "Closed case ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardClosedCasePreview() {
    PreviewShell(
        sampleConnectedState().copy(
            connectionState = ConnectionState.DISCONNECTED,
            deviceName = "AirPods Pro 3",
            model = AirPodsModels.AirPodsPro3,
            earDetection = EarDetectionState(leftInCase = true, rightInCase = true),
            links = BluetoothLinks(position = BudPosition.INSIDE, music = true, lidKnown = true, caseDismissed = true),
        ),
        dark = true,
        tab = PodsTab.PODS,
    )
}

@Preview(name = "Closed after disconnect", widthDp = 360, heightDp = 800, showBackground = true)
@Preview(name = "Closed after disconnect ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardIdleCasePreview() {
    PreviewShell(
        sampleConnectingState().copy(
            connectionState = ConnectionState.DISCONNECTED,
            deviceAddress = "preview",
            idleCaseAddress = "preview",
            caseBattery = BatteryReading(BatteryComponent.CASE, 82, BatteryStatus.NOT_CHARGING, historical = true),
        ),
        dark = false,
    )
}

@Preview(name = "Stale case", widthDp = 360, heightDp = 800, showBackground = true)
@Composable
private fun DashboardStaleCasePreview() {
    PreviewShell(
        sampleConnectedState().copy(
            rightBattery = BatteryReading(BatteryComponent.RIGHT, 80, BatteryStatus.NOT_CHARGING, approximate = true),
            caseBattery = BatteryReading(BatteryComponent.CASE, 72, BatteryStatus.NOT_CHARGING, historical = true),
        ),
        dark = true,
        tab = PodsTab.PODS,
    )
}

@Preview(name = "Waiting for position", widthDp = 360, heightDp = 800, showBackground = true)
@Composable
private fun DashboardPositionPreview() {
    PreviewShell(
        sampleConnectedState().copy(
            connectionState = ConnectionState.DISCONNECTED,
            links = com.podspaw.data.BluetoothLinks(music = true),
        ),
        dark = true,
    )
}

private fun singleBudSample() = sampleConnectedState().copy(
    deviceName = "AirPods Pro 3",
    model = AirPodsModels.AirPodsPro3,
    listeningMode = ListeningMode.TRANSPARENCY,
    earDetection = EarDetectionState(rightInEar = true, leftInCase = true),
    leftBattery = BatteryReading(BatteryComponent.LEFT, 100, BatteryStatus.CHARGING),
)

@Preview(name = "Unworn earbuds", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardUnwornPreview() {
    PreviewShell(
        sampleConnectedState().copy(
            deviceName = "AirPods Pro 3",
            model = AirPodsModels.AirPodsPro3,
            listeningMode = ListeningMode.ADAPTIVE,
            earDetection = EarDetectionState(),
        ),
        dark = true,
    )
}

@Preview(name = "Single ear Off report", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardSingleOffPreview() {
    PreviewShell(
        singleBudSample().copy(
            listeningMode = ListeningMode.OFF,
            listeningSync = ListeningSync(oneBudKnown = true, modeKnown = true, singleEarOffReported = true),
        ),
        dark = false,
    )
}

@Preview(name = "Single ear", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardSingleEarPreview() {
    PreviewShell(singleBudSample(), dark = true)
}

@Preview(name = "Single ear hint", widthDp = 360, showBackground = true)
@Preview(name = "Single ear hint ZH", widthDp = 412, locale = "zh-rCN", showBackground = true)
@Preview(name = "Single ear hint large text", widthDp = 320, fontScale = 1.3f, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardModeHintPreview() {
    Column {
        for (dark in listOf(false, true)) {
            PodsTheme(darkOverride = dark) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                        ModeHintBanner(visible = true, reason = AncRestriction.ONE_BUD_DISABLED, onOpenControls = {})
                    }
                }
            }
        }
    }
}

@Preview(name = "Mode change", widthDp = 360, heightDp = 800, showBackground = true)
@Composable
private fun DashboardModeChangePreview() {
    PreviewShell(sampleConnectedState().copy(
        listeningSync = ListeningSync(oneBudKnown = true, modeKnown = true, pendingMode = ListeningMode.TRANSPARENCY),
    ), dark = false)
}

@Preview(name = "No mode reply", widthDp = 360, heightDp = 800, showBackground = true)
@Preview(name = "No mode reply ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardSilentModePreview() {
    PreviewShell(sampleConnectedState().copy(
        listeningMode = ListeningMode.TRANSPARENCY,
        listeningSync = ListeningSync(oneBudKnown = true, modeKnown = true, modeIssue = ListeningIssue.UNCONFIRMED),
    ), dark = false)
}

@Preview(name = "Mode rejected", widthDp = 360, heightDp = 800, showBackground = true)
@Preview(name = "Mode rejected ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardRejectedModePreview() {
    PreviewShell(sampleConnectedState().copy(
        listeningMode = ListeningMode.TRANSPARENCY,
        listeningSync = ListeningSync(oneBudKnown = true, modeKnown = true, modeIssue = ListeningIssue.FAILED),
    ), dark = true)
}

@Preview(name = "Both worn before reply", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardBeforeModeReplyPreview() {
    PreviewShell(sampleConnectedState().copy(
        deviceName = "AirPods Pro 3",
        model = AirPodsModels.AirPodsPro3,
        listeningSync = ListeningSync(previousStereoMode = ListeningMode.ADAPTIVE),
    ), dark = true)
}

@Preview(name = "Unconfirmed setting", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun ControlsUnconfirmedPreview() {
    PreviewShell(singleBudSample().copy(listeningSync = ListeningSync(modeKnown = true)), dark = false,
        sub = SubDestination.CONTROLS)
}

@Preview(name = "Single ear target", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Preview(name = "Single ear landscape", widthDp = 880, heightDp = 390, locale = "zh-rCN", showBackground = true)
@Preview(name = "Single ear tablet", widthDp = 1280, heightDp = 800, locale = "zh-rCN", showBackground = true)
@Composable
private fun ControlsOneBudTargetPreview() {
    OneBudControlsPreview(dark = true, state = singleBudSample())
}

@Preview(name = "Single ear enlarged", widthDp = 360, heightDp = 720, fontScale = 1.3f, showBackground = true)
@Composable
private fun ControlsOneBudLargePreview() {
    OneBudControlsPreview(dark = false, state = singleBudSample().copy(listeningSync = ListeningSync(modeKnown = true)))
}

@Composable
private fun OneBudControlsPreview(dark: Boolean, state: PodsUiState) {
    CompositionLocalProvider(LocalPreviewPodsState provides state) {
        PodsTheme(darkOverride = dark, seedOverride = 0xFF5B6BC0.toInt(), accentOverride = 0xFF39A0A8.toInt()) {
            Surface {
                ControlsScreen(
                    onBack = {}, onOpenHeadTracking = {}, onOpenStemTiming = {}, onOpenCallsAndMic = {},
                    focusOneBud = true,
                )
            }
        }
    }
}

@Preview(name = "Single ear sheet", widthDp = 380, locale = "zh-rCN", showBackground = true)
@Composable
private fun QuickListeningPreview() {
    PodsTheme(darkOverride = false) {
        Column(Modifier.padding(16.dp)) {
            QuickListeningModes(singleBudSample())
        }
    }
}
