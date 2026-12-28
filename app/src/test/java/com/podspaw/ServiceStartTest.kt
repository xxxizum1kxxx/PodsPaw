package com.podspaw

import com.podspaw.service.ServiceStart
import org.junit.Assert.*
import org.junit.Test

class ServiceStartTest {
    @Test fun failedPromotionDoesNotTurnABackgroundWakeIntoAForegroundOpen() {
        val system = ServiceStart.forCheck(background = true, visible = false)
        assertTrue(system.promote)
        assertFalse(system.mayProbeOnReturn(visible = true))
        val fallback = system.fallback()
        assertTrue(fallback.fromBackground)
        assertFalse(fallback.promote)
        assertFalse(fallback.mayProbeOnReturn(visible = false))
        assertFalse(fallback.mayProbeOnReturn(visible = true))
    }

    @Test fun onlyAnActualVisibleAppReturnMayRequestTheForegroundCheck() {
        for (background in listOf(true, false)) for (atStart in listOf(true, false)) {
            val source = ServiceStart.forCheck(background, atStart)
            assertEquals(!atStart, source.promote)
            assertEquals(!background && atStart, source.mayProbeOnReturn(visible = true))
            assertFalse(source.mayProbeOnReturn(visible = false))
        }
    }

    @Test fun staleWidgetDisabledAutoOrFailedPromotionCannotColdStartDiscovery() {
        val wake = ServiceStart.forCheck(true, false)
        assertFalse(wake.mayInitialize(false, false, false, true, false))
        assertFalse(wake.mayInitialize(true, true, false, true, false))
        assertFalse(wake.mayInitialize(true, false, true, true, false))
        assertFalse(wake.mayInitialize(true, false, false, false, false))
        assertTrue(wake.mayInitialize(true, false, false, true, false))
        val button = ServiceStart.forCheck(false, true)
        assertTrue(button.mayInitialize(false, false, false, false, true))
    }
}
