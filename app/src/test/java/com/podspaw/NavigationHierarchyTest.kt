package com.podspaw

import com.podspaw.feature.controls.controlsVisibilityFor
import com.podspaw.feature.controls.oneBudTargetIndex
import com.podspaw.protocol.AirPodsModels
import com.podspaw.ui.shell.SubDestination
import com.podspaw.ui.shell.availableSubDestinations
import com.podspaw.ui.shell.popSubDestination
import com.podspaw.ui.shell.pushSubDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationHierarchyTest {
    @Test fun onlyTheHintShortcutTargetsTheNoiseControlGroup() {
        val controls = controlsVisibilityFor(AirPodsModels.AirPodsPro3)
        assertEquals(1, controls.oneBudTargetIndex(requested = true))
        assertEquals(null, controls.oneBudTargetIndex(requested = false))
    }

    @Test fun shortcutIgnoresDevicesWithoutTheOneBudSwitchEvenWhenHearingIsVisible() {
        val controls = controlsVisibilityFor(AirPodsModels.AirPods1)
        assertEquals(null, controls.oneBudTargetIndex(requested = true))
        assertEquals(null, controls.copy(showPpeProtection = true).oneBudTargetIndex(requested = true))
    }

    @Test fun returningBudsClosesDevicePagesEvenWhenAndroidKeepsAudioConnected() {
        val controls = SubDestination.CONTROLS
        for (page in listOf(controls, SubDestination.HEAD_TRACKING, SubDestination.CALLS_AND_MIC, SubDestination.STEM_TIMING)) {
            val stack = pushSubDestination(listOf(controls), page)
            assertEquals(stack, availableSubDestinations(stack, controlsAvailable = true))
            assertTrue(availableSubDestinations(stack, controlsAvailable = false).isEmpty())
            assertTrue(availableSubDestinations(listOf(page), controlsAvailable = false).isEmpty())
        }
    }

    @Test fun appSettingsAndOnboardingStayAccessibleWithoutEarbuds() {
        for (page in listOf(
            SubDestination.SETTINGS_APPEARANCE, SubDestination.SETTINGS_PLAYBACK,
            SubDestination.SETTINGS_SYSTEM, SubDestination.ADVANCED_DIAGNOSTICS, SubDestination.ONBOARDING,
        )) {
            val stack = listOf(page)
            assertEquals(stack, availableSubDestinations(stack, controlsAvailable = false))
            assertEquals(stack, availableSubDestinations(stack + SubDestination.CONTROLS, controlsAvailable = false))
        }
    }


    @Test
    fun pushIgnoresNoneAndConsecutiveDuplicates() {
        val empty = emptyList<SubDestination>()
        assertEquals(empty, pushSubDestination(empty, SubDestination.NONE))

        val first = pushSubDestination(empty, SubDestination.CONTROLS)
        assertEquals(listOf(SubDestination.CONTROLS), first)

        val duplicate = pushSubDestination(first, SubDestination.CONTROLS)
        assertEquals(listOf(SubDestination.CONTROLS), duplicate)
    }

    @Test
    fun multiLevelPushAndPopPreserveParentOrder() {
        var stack = emptyList<SubDestination>()
        stack = pushSubDestination(stack, SubDestination.CONTROLS)
        stack = pushSubDestination(stack, SubDestination.HEAD_TRACKING)
        stack = pushSubDestination(stack, SubDestination.ADVANCED_DIAGNOSTICS)
        assertEquals(
            listOf(
                SubDestination.CONTROLS,
                SubDestination.HEAD_TRACKING,
                SubDestination.ADVANCED_DIAGNOSTICS,
            ),
            stack,
        )

        stack = popSubDestination(stack)
        assertEquals(listOf(SubDestination.CONTROLS, SubDestination.HEAD_TRACKING), stack)

        stack = popSubDestination(stack)
        assertEquals(listOf(SubDestination.CONTROLS), stack)

        stack = popSubDestination(stack)
        assertTrue(stack.isEmpty())

        // Popping an empty stack is a safe no-op.
        assertTrue(popSubDestination(stack).isEmpty())
    }

    @Test
    fun levelTwoSubPagesPopBackToParentHub() {
        val paths = listOf(
            SubDestination.CONTROLS to SubDestination.HEAD_TRACKING,
            SubDestination.CONTROLS to SubDestination.STEM_TIMING,
            SubDestination.CONTROLS to SubDestination.CALLS_AND_MIC,
        )
        for ((parent, child) in paths) {
            val stack = pushSubDestination(pushSubDestination(emptyList(), parent), child)
            assertEquals(listOf(parent, child), stack)
            assertEquals(listOf(parent), popSubDestination(stack))
            assertTrue(popSubDestination(popSubDestination(stack)).isEmpty())
        }

        val settingsChildren = listOf(
            SubDestination.SETTINGS_PLAYBACK,
            SubDestination.SETTINGS_SYSTEM,
            SubDestination.SETTINGS_APPEARANCE,
            SubDestination.ADVANCED_DIAGNOSTICS,
        )
        for (child in settingsChildren) {
            val stack = pushSubDestination(emptyList(), child)
            assertEquals(listOf(child), stack)
            assertTrue(popSubDestination(stack).isEmpty())
        }
    }
}
