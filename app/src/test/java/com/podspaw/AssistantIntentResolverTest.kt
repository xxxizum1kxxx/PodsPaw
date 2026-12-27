package com.podspaw

import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DisconnectReason
import com.podspaw.data.PodsRepository
import com.podspaw.data.StemPressAction
import com.podspaw.protocol.AirPodsModels
import com.podspaw.service.AssistantIntentResolver
import com.podspaw.service.AssistantLaunchSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AssistantIntentResolverTest {

    @Test
    fun extractPackageNameParsesVoiceInteractionComponent() {
        val pkg = AssistantIntentResolver.extractPackageName(
            "com.google.android.googlequicksearchbox/com.google.android.voiceinteraction.GsaVoiceInteractionService",
            "com.example.other/.Assist",
        )
        assertEquals("com.google.android.googlequicksearchbox", pkg)
    }

    @Test
    fun extractPackageNameFallsBackOrReturnsNullForInvalidInputs() {
        assertEquals(
            "com.openai.chatgpt",
            AssistantIntentResolver.extractPackageName(
                null,
                "   ",
                "invalid_no_slash",
                "com.openai.chatgpt/.AssistantProxyActivity",
            ),
        )
        assertNull(AssistantIntentResolver.extractPackageName(null, "", "broken", "/NoPackage"))
    }

    @Test
    fun candidateSpecsForGoogleAppPrioritizeGeminiGatewayAndBardBeforeLegacyAssist() {
        val specs = AssistantIntentResolver.candidateSpecs("com.google.android.googlequicksearchbox")
        assertEquals(
            listOf(
                AssistantLaunchSpec(
                    AssistantIntentResolver.ACTION_AI_ASSIST,
                    AssistantIntentResolver.GOOGLE_QSB_PKG,
                ),
                AssistantLaunchSpec(
                    AssistantIntentResolver.ACTION_MAIN,
                    AssistantIntentResolver.GOOGLE_BARD_PKG,
                    addLauncherCategory = true,
                ),
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_AI_ASSIST, null),
                AssistantLaunchSpec(
                    AssistantIntentResolver.ACTION_ASSIST,
                    AssistantIntentResolver.GOOGLE_QSB_PKG,
                ),
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_ASSIST, null),
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_VOICE_ASSIST, null),
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_VOICE_COMMAND, null),
            ),
            specs,
        )
    }

    @Test
    fun candidateSpecsWithoutDefaultPackagePrioritizeGeminiGatewayBeforeUntargetedAssist() {
        val specs = AssistantIntentResolver.candidateSpecs(null)
        assertEquals(
            listOf(
                AssistantLaunchSpec(
                    AssistantIntentResolver.ACTION_AI_ASSIST,
                    AssistantIntentResolver.GOOGLE_QSB_PKG,
                ),
                AssistantLaunchSpec(
                    AssistantIntentResolver.ACTION_MAIN,
                    AssistantIntentResolver.GOOGLE_BARD_PKG,
                    addLauncherCategory = true,
                ),
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_AI_ASSIST, null),
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_ASSIST, null),
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_VOICE_ASSIST, null),
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_VOICE_COMMAND, null),
            ),
            specs,
        )
    }

    @Test
    fun candidateSpecsForThirdPartyAssistantKeepPackageTargetedAssistFirst() {
        val specs = AssistantIntentResolver.candidateSpecs("com.openai.chatgpt")
        assertEquals(
            listOf(
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_ASSIST, "com.openai.chatgpt"),
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_VOICE_ASSIST, "com.openai.chatgpt"),
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_AI_ASSIST, null),
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_ASSIST, null),
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_VOICE_ASSIST, null),
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_VOICE_COMMAND, null),
            ),
            specs,
        )
    }

    @Test
    fun stemPressAndHoldActionsPersistAndHydrateWithoutEmittingPackets() {
        val sent = mutableListOf<ByteArray>()
        val prevSender = PodsRepository.onSendAacpPacket
        try {
            PodsRepository.onSendAacpPacket = { sent += it }
            PodsRepository.onConnected("Test AirPods", "AA:BB:CC:DD:EE:FF", AirPodsModels.AirPodsPro3)
            sent.clear()

            PodsRepository.updateControls {
                it.copy(
                    leftPressAndHold = StemPressAction.DIGITAL_ASSISTANT,
                    rightPressAndHold = StemPressAction.NOISE_CONTROL,
                )
            }
            assertEquals("DIGITAL_ASSISTANT", AppSettings.leftPressAndHold.value)
            assertEquals("NOISE_CONTROL", AppSettings.rightPressAndHold.value)
            assertEquals(2, sent.size) // CLICK_HOLD_MODE (0x16) + STEM_CONFIG (0x39)

            sent.clear()
            PodsRepository.hydrateLocalControls(
                headGestures = true,
                leftPressAndHold = StemPressAction.NOISE_CONTROL,
                rightPressAndHold = StemPressAction.DIGITAL_ASSISTANT,
            )
            assertEquals(0, sent.size)
            assertEquals(StemPressAction.NOISE_CONTROL, PodsRepository.state.value.controls.leftPressAndHold)
            assertEquals(StemPressAction.DIGITAL_ASSISTANT, PodsRepository.state.value.controls.rightPressAndHold)
        } finally {
            PodsRepository.hydrateLocalControls(
                headGestures = true,
                leftPressAndHold = StemPressAction.NOISE_CONTROL,
                rightPressAndHold = StemPressAction.NOISE_CONTROL,
            )
            AppSettings.set(AppSettings.leftPressAndHold, "NOISE_CONTROL")
            AppSettings.set(AppSettings.rightPressAndHold, "NOISE_CONTROL")
            PodsRepository.onDisconnected(DisconnectReason.NONE)
            PodsRepository.onSendAacpPacket = prevSender
        }
    }
}
