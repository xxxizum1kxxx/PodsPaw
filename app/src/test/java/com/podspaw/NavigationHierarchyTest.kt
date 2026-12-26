package com.podspaw

import com.podspaw.ui.shell.SubDestination
import com.podspaw.ui.shell.popSubDestination
import com.podspaw.ui.shell.pushSubDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationHierarchyTest {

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
        stack = pushSubDestination(stack, SubDestination.HEARING)
        stack = pushSubDestination(stack, SubDestination.ADVANCED_DIAGNOSTICS)
        assertEquals(
            listOf(
                SubDestination.CONTROLS,
                SubDestination.HEARING,
                SubDestination.ADVANCED_DIAGNOSTICS,
            ),
            stack,
        )

        stack = popSubDestination(stack)
        assertEquals(listOf(SubDestination.CONTROLS, SubDestination.HEARING), stack)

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
            SubDestination.HEARING to SubDestination.CUSTOM_TRANSPARENCY,
            SubDestination.HEARING to SubDestination.HEARING_AID,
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
