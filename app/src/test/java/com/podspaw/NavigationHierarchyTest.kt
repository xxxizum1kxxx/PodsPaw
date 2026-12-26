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
}
