package com.podspaw

import android.os.VibrationEffect
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import com.podspaw.core.settings.AppSettings
import com.podspaw.ui.theme.GatedHapticFeedback
import com.podspaw.ui.theme.RichHaptics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RichHapticsTest {

    @Test
    fun pageEnterAndExitUseSingleCrispLowAmplitudeTick() {
        val enterBeats = RichHaptics.pageEnterBeats()
        val exitBeats = RichHaptics.pageExitBeats()

        assertEquals(1, enterBeats.size)
        assertEquals(1, exitBeats.size)

        val enter = enterBeats.single()
        val exit = exitBeats.single()

        assertEquals(0, enter.atMs)
        assertEquals(0, exit.atMs)
        assertEquals(VibrationEffect.Composition.PRIMITIVE_TICK, enter.primitive)
        assertEquals(VibrationEffect.Composition.PRIMITIVE_TICK, exit.primitive)
        assertTrue("Page enter scale should stay light (<= 0.4f)", enter.scale <= 0.4f)
        assertTrue("Page exit scale should be softer than enter", exit.scale < enter.scale)
        assertTrue("Page exit scale should stay positive", exit.scale > 0f)
    }

    @Test
    fun gatedHapticFeedbackRespectsDynamicEnabledFlag() {
        val recorded = mutableListOf<HapticFeedbackType>()
        val delegate = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                recorded += hapticFeedbackType
            }
        }
        var enabled = true
        val gated = GatedHapticFeedback(delegate) { enabled }

        gated.performHapticFeedback(HapticFeedbackType.SegmentTick)
        assertEquals(listOf(HapticFeedbackType.SegmentTick), recorded)

        enabled = false
        gated.performHapticFeedback(HapticFeedbackType.ToggleOn)
        assertEquals(listOf(HapticFeedbackType.SegmentTick), recorded)

        enabled = true
        gated.performHapticFeedback(HapticFeedbackType.Confirm)
        assertEquals(
            listOf(HapticFeedbackType.SegmentTick, HapticFeedbackType.Confirm),
            recorded,
        )
    }

    @Test
    fun hapticFeedbackSettingDefaultsToEnabledAndUpdatesCleanly() {
        val original = AppSettings.hapticFeedbackEnabled.value
        try {
            assertTrue(AppSettings.hapticFeedbackEnabled.default)
            AppSettings.set(AppSettings.hapticFeedbackEnabled, false)
            assertEquals(false, AppSettings.hapticFeedbackEnabled.value)
            AppSettings.set(AppSettings.hapticFeedbackEnabled, true)
            assertEquals(true, AppSettings.hapticFeedbackEnabled.value)
        } finally {
            AppSettings.set(AppSettings.hapticFeedbackEnabled, original)
        }
    }
}
