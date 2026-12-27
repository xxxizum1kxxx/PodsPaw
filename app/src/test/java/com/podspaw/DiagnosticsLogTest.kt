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
