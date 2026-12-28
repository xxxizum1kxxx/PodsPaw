package com.podspaw

import android.os.Build
import com.podspaw.protocol.ProximityScanHistory
import com.podspaw.protocol.ProximityScanType
import com.podspaw.protocol.ProximityScanWindow
import com.podspaw.protocol.proximitySampleMs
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

    @Test fun elapsedAgeWinsWhenSleepLooksExactlyLikeScanDelay() {
        val history = ProximityScanHistory()
        val stamp = 70_979L
        // A delayed Pixel report must not turn into a 21 ms old open or wear event.
        assertEquals(null, proximitySampleMs(stamp, stamp + 5_490L, stamp + 21L))
        assertEquals(null, history.rejectReason(stamp * MS, (stamp + 5_490) * MS))
        // A plausible alternate clock reading is diagnostic only, even after a long sleep.
        assertEquals(450_979L, proximitySampleMs(stamp, 451_000, 71_000))
        assertEquals("expired", history.rejectReason(stamp * MS, 451_000 * MS))
        assertEquals(null, history.rejectReason(stamp * MS, (stamp + 10_000) * MS))
        assertEquals("expired", history.rejectReason(stamp * MS, (stamp + 10_000) * MS + 1))
        assertEquals("invalidTime", history.rejectReason(0L, 100 * MS))
        assertEquals("invalidTime", history.rejectReason(100 * MS + 1, 100 * MS))
    }

    @Test fun onlyAcceptedScansAdvanceOrderingAndDifferentEdgesInTheSameMillisecondSurvive() {
        val history = ProximityScanHistory()
        val now = 10_000 * MS
        assertEquals(null, history.rejectReason(now, now)) // A different device.
        val open = now - 200
        val close = now - 100
        assertEquals(null, history.rejectReason(open, now))
        assertTrue(history.accepted(open, delayed = false))
        assertEquals(null, history.rejectReason(close, now))
        assertFalse(history.accepted(close, delayed = false))
        assertEquals("duplicateOrOlder", history.rejectReason(open, now))
        assertEquals("duplicateOrOlder", history.rejectReason(close, now))
        history.reset(now)
        assertEquals(null, history.checkLid(10_001))
        assertEquals("duplicateOrOlder", history.rejectReason(now - 1, now + 1))
        assertEquals(null, history.rejectReason(now + 1, now + 1))
        assertTrue(history.accepted(now + 1, delayed = false))
    }

    @Test fun aBurstUsesOneTimerAndCannotExtendLidEvidenceWithLateBatteryReports() {
        val history = ProximityScanHistory()
        assertTrue(history.accepted(1_000 * MS, delayed = false))
        repeat(800) { assertFalse(history.accepted((1_001 + it) * MS, delayed = false)) }
        assertEquals(800L, history.checkLid(4_500))
        // A late battery packet must not cancel the pending expiry or start another one.
        assertFalse(history.accepted(1_801 * MS, delayed = true))
        assertEquals(0L, history.checkLid(5_302))
        assertEquals(null, history.checkLid(5_303))
        assertFalse(history.accepted(1_802 * MS, delayed = true))
        assertEquals(null, history.checkLid(5_304))
        assertTrue(history.accepted(6_000 * MS, delayed = false))
        assertEquals(0L, history.checkLid(60_000))
        assertEquals(null, history.checkLid(60_001))
    }

    private companion object { const val MS = 1_000_000L }
}
