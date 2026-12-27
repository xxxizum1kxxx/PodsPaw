package com.podspaw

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
    fun candidateSpecsPrioritizeTargetedVoiceAssistAndAssistBeforeFallback() {
        val specs = AssistantIntentResolver.candidateSpecs("com.google.android.googlequicksearchbox")
        assertEquals(
            listOf(
                AssistantLaunchSpec(
                    AssistantIntentResolver.ACTION_VOICE_ASSIST,
                    "com.google.android.googlequicksearchbox",
                ),
                AssistantLaunchSpec(
                    AssistantIntentResolver.ACTION_ASSIST,
                    "com.google.android.googlequicksearchbox",
                ),
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_VOICE_ASSIST, null),
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_ASSIST, null),
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_VOICE_COMMAND, null),
            ),
            specs,
        )
    }

    @Test
    fun candidateSpecsWithoutDefaultPackageStartWithUntargetedVoiceAssist() {
        val specs = AssistantIntentResolver.candidateSpecs(null)
        assertEquals(
            listOf(
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_VOICE_ASSIST, null),
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_ASSIST, null),
                AssistantLaunchSpec(AssistantIntentResolver.ACTION_VOICE_COMMAND, null),
            ),
            specs,
        )
    }
}
