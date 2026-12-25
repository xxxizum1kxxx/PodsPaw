package com.podspaw

import com.podspaw.audio.engine.AutoEqController
import com.podspaw.audio.engine.EqBackend
import com.podspaw.audio.engine.EqEngineMode
import com.podspaw.audio.eq.GraphicEqProjector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoEqControllerTest {

    private class FakeBackend(val sessionId: Int) : EqBackend {
        var lastEnabled: Boolean = false
        var applyCount: Int = 0
        var released: Boolean = false
        override val backendName: String = "Fake($sessionId)"

        override fun apply(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean) {
            lastEnabled = enabled
            applyCount++
        }

        override fun release() {
            released = true
        }
    }

    @Test
    fun autoMatchesModelOnConnectAndBypassesOnDisconnect() {
        val created = mutableListOf<FakeBackend>()
        val controller = AutoEqController(backendFactory = { FakeBackend(it).also(created::add) })

        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_3")
        assertEquals("pro3_jm1_tilt", controller.state.value.activeProfile.id)
        assertTrue(controller.state.value.isEffectivelyActive)
        assertEquals(1, created.size)
        assertTrue(created.first().lastEnabled)

        controller.onAirPodsConnectionChanged(connected = false, eqModelKey = null)
        assertFalse(controller.state.value.isEffectivelyActive)
        assertFalse(created.first().lastEnabled)
    }

    @Test
    fun sessionModeAttachesOnlyToOpenSessions() {
        val created = mutableMapOf<Int, FakeBackend>()
        val controller = AutoEqController(backendFactory = { FakeBackend(it).also { b -> created[it] = b } })

        controller.setEngineMode(EqEngineMode.SESSION)
        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_2")
        assertEquals("Waiting for player", controller.state.value.backendStatus)
        assertTrue(created.isEmpty())

        controller.onSessionOpened(42)
        assertEquals(1, created.size)
        assertTrue(created[42]?.lastEnabled == true)

        controller.onSessionClosed(42)
        assertTrue(created[42]?.released == true)
    }

    @Test
    fun bypassAndIntensityScaleSafely() {
        val controller = AutoEqController(backendFactory = { FakeBackend(it) })
        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_2")
        assertTrue(controller.state.value.isEffectivelyActive)

        controller.toggleBypass()
        assertFalse(controller.state.value.isEffectivelyActive)

        controller.toggleBypass()
        assertTrue(controller.state.value.isEffectivelyActive)

        controller.setIntensityPercent(200) // clamped to 150
        assertEquals(150, controller.state.value.intensityPercent)
    }
}
