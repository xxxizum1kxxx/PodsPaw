package com.podspaw

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.PodsRepository
import com.podspaw.protocol.AirPodsModels
import com.podspaw.service.PodsService
import com.podspaw.ui.shell.MainShell
import com.podspaw.ui.shell.PodsTab
import com.podspaw.ui.shell.SubDestination
import com.podspaw.ui.theme.ApplySystemBars
import com.podspaw.ui.theme.PodsTheme
import com.podspaw.ui.theme.podsIsDark

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (AppSettings.autoConnectEnabled.value) {
            PodsService.startIfNeeded(this)
        }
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

private fun ensurePreviewDemoState(): Boolean {
    if (!PodsRepository.state.value.isConnected) {
        PodsRepository.toggleDemoPreview(AirPodsModels.AirPodsPro2USBC)
    }
    return true
}

@Preview(name = "Dashboard Phone Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun DashboardPhoneLightPreview() {
    remember { ensurePreviewDemoState() }
    PodsTheme(darkOverride = false, seedOverride = 0xFF5B6BC0.toInt(), accentOverride = 0xFF39A0A8.toInt()) {
        MainShell(initialTab = PodsTab.PODS)
    }
}

@Preview(name = "Dashboard Phone Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun DashboardPhoneDarkPreview() {
    remember { ensurePreviewDemoState() }
    PodsTheme(darkOverride = true, seedOverride = 0xFF5B6BC0.toInt(), accentOverride = 0xFF39A0A8.toInt()) {
        MainShell(initialTab = PodsTab.PODS)
    }
}

@Preview(name = "Dashboard Tablet ZH", widthDp = 1280, heightDp = 800, locale = "zh-rCN", showBackground = true)
@Composable
private fun DashboardTabletZhPreview() {
    remember { ensurePreviewDemoState() }
    PodsTheme(darkOverride = true, seedOverride = 0xFF5B6BC0.toInt(), accentOverride = 0xFF39A0A8.toInt()) {
        MainShell(initialTab = PodsTab.PODS)
    }
}

@Preview(name = "Auto-EQ Tablet Dark", widthDp = 1280, heightDp = 800, showBackground = true)
@Composable
private fun AutoEqTabletDarkPreview() {
    remember { ensurePreviewDemoState() }
    PodsTheme(darkOverride = true, seedOverride = 0xFF5B6BC0.toInt(), accentOverride = 0xFF39A0A8.toInt()) {
        MainShell(initialTab = PodsTab.EQ)
    }
}

@Preview(name = "Controls Phone Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun ControlsPhoneDarkPreview() {
    PodsTheme(darkOverride = true, seedOverride = 0xFF5B6BC0.toInt(), accentOverride = 0xFF39A0A8.toInt()) {
        MainShell(initialTab = PodsTab.PODS, initialSub = SubDestination.CONTROLS)
    }
}

@Preview(name = "Hearing Phone Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun HearingPhoneLightPreview() {
    PodsTheme(darkOverride = false, seedOverride = 0xFF5B6BC0.toInt(), accentOverride = 0xFF39A0A8.toInt()) {
        MainShell(initialTab = PodsTab.PODS, initialSub = SubDestination.HEARING)
    }
}

@Preview(name = "Settings Phone ZH", widthDp = 412, heightDp = 915, locale = "zh-rCN", showBackground = true)
@Composable
private fun SettingsPhoneZhPreview() {
    PodsTheme(darkOverride = true, seedOverride = 0xFF5B6BC0.toInt(), accentOverride = 0xFF39A0A8.toInt()) {
        MainShell(initialTab = PodsTab.SETTINGS)
    }
}
