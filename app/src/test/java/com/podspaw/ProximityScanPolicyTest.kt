package com.podspaw

import android.os.Build
import com.podspaw.protocol.ProximityScanType
import com.podspaw.protocol.ProximityScanWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProximityScanPolicyTest {
    class Builder {
        var scan = 2
        fun setScanType(type: Int) = apply { scan = type }
    }

    class UnsupportedBuilder {
        fun setScanType(type: Int): Nothing = throw UnsupportedOperationException("unsupported $type")
    }

    @Test fun firstAdvertisementOnlyOnPublicApiAndFallbackIfUnavailable() {
        val sdk36 = Build.VERSION_CODES_FULL.BAKLAVA
        val builder = Builder()
        assertFalse(ProximityScanType.requestPassive(builder, sdk36))
        assertEquals(2, builder.scan)
        assertTrue(ProximityScanType.requestPassive(builder, sdk36 + 1))
        assertEquals(1, builder.scan)
        assertFalse(ProximityScanType.requestPassive(Any(), sdk36 + 1))
        assertFalse(ProximityScanType.requestPassive(UnsupportedBuilder(), sdk36 + 1))
    }

    @Test fun foregroundBoostIsBoundedAndNotExtendedByDeviceCallbacks() {
        val window = ProximityScanWindow()
        window.visibilityChanged(false, 0)
        assertEquals(0L, window.remainingMs(50))
        window.visibilityChanged(true, 100)
        assertEquals(60_000L, window.remainingMs(100))
        window.visibilityChanged(true, 20_000)
        assertEquals(1L, window.remainingMs(60_099))
        assertEquals(0L, window.remainingMs(60_100))
        window.visibilityChanged(true, 70_000)
        assertEquals(0L, window.remainingMs(70_000))
        window.visibilityChanged(false, 75_000)
        window.visibilityChanged(true, 80_000)
        assertEquals(60_000L, window.remainingMs(80_000))
    }

    @Test fun backgroundDropsBoostAndRapidResumeDoesNotLoopRegistrations() {
        val window = ProximityScanWindow()
        window.visibilityChanged(true, 100)
        assertTrue(window.remainingMs(200) > 0)
        repeat(100) {
            val now = 300L + it * 200
            window.visibilityChanged(false, now)
            assertEquals(0L, window.remainingMs(now))
            window.visibilityChanged(true, now + 100)
            assertEquals(0L, window.remainingMs(now + 100))
        }
    }
}
