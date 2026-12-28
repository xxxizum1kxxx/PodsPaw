package com.podspaw

import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DiagnosticsLogTest {
    @Test fun protocolTracingIsLazyAndFollowsTheSameSwitchAsTheInAppLog() {
        var traces = 0
        DiagnosticsLog.setEnabled(false)
        DiagnosticsLog.traceAacp { "trace ${++traces}" }
        assertEquals(0, traces)
        DiagnosticsLog.setEnabled(true)
        DiagnosticsLog.traceAacp { "trace ${++traces}" }
        assertEquals(1, traces)
        assertTrue(DiagnosticsLog.lines.value.isEmpty())
    }


    @Before
    fun setUp() {
        DiagnosticsLog.setEnabled(BuildConfig.DEBUG)
        DiagnosticsLog.clear()
    }

    @After
    fun tearDown() {
        DiagnosticsLog.setEnabled(BuildConfig.DEBUG)
        DiagnosticsLog.clear()
    }

    @Test
    fun defaultEnabledMatchesDebugBuildType() {
        assertEquals(BuildConfig.DEBUG, AppSettings.diagnosticsLoggingEnabled.default)
        assertEquals(BuildConfig.DEBUG, DiagnosticsLog.isEnabled)
    }

    @Test
    fun disabledLoggingSkipsNewEntriesWhilePreservingExistingBuffer() {
        DiagnosticsLog.setEnabled(true)
        DiagnosticsLog.log("AACP", "First event")
        assertEquals(1, DiagnosticsLog.lines.value.size)

        DiagnosticsLog.setEnabled(false)
        assertFalse(DiagnosticsLog.isEnabled)
        DiagnosticsLog.log("AACP", "Ignored event")

        assertEquals(1, DiagnosticsLog.lines.value.size)
        assertTrue(DiagnosticsLog.lines.value.first().contains("First event"))
    }

    @Test
    fun correlatesDevicesWithoutPrintingAddresses() {
        DiagnosticsLog.setEnabled(true)
        DiagnosticsLog.log("BLE", "AA:BB:CC:DD:EE:FF aa:bb:cc:dd:ee:ff 01:23:45:67:89:AB")
        val line = DiagnosticsLog.dumpText()
        assertFalse(line.contains("aa:bb", ignoreCase = true))
        assertTrue(line.contains("device#1 device#1 device#2"))
    }

    @Test
    fun enabledLoggingAppendsAndClearEmptiesDump() {
        DiagnosticsLog.setEnabled(true)
        assertTrue(DiagnosticsLog.isEnabled)
        DiagnosticsLog.log("AutoEq", "Applied balanced curve")

        assertEquals(1, DiagnosticsLog.lines.value.size)
        assertTrue(DiagnosticsLog.dumpText().contains("Applied balanced curve"))

        DiagnosticsLog.clear()
        assertTrue(DiagnosticsLog.lines.value.isEmpty())
        assertEquals("", DiagnosticsLog.dumpText())
    }
}
