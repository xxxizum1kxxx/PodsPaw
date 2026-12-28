package com.podspaw

import android.media.AudioManager
import android.telephony.TelephonyManager.CALL_STATE_IDLE
import android.telephony.TelephonyManager.CALL_STATE_OFFHOOK
import android.telephony.TelephonyManager.CALL_STATE_RINGING
import com.podspaw.service.RingingCall
import com.podspaw.service.RingingCall.Signal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RingingCallTest {
    private val call = RingingCall()
    private val ringing = mapOf(12 to CALL_STATE_RINGING, 21 to CALL_STATE_IDLE)

    @Test fun onlyOneWindowPerIdleToRingingTransition() {
        assertEquals(Signal.ARM, call.observe(CALL_STATE_RINGING, 12))
        assertEquals(Signal.IGNORE, call.observe(CALL_STATE_RINGING, 12))
        assertTrue(call.canAct(12, ringing, true, AudioManager.MODE_RINGTONE))
        assertTrue(call.canAct(12, ringing, true, AudioManager.MODE_NORMAL))
        assertEquals(Signal.RELEASE, call.observe(CALL_STATE_OFFHOOK, null))
        assertEquals(Signal.RELEASE, call.observe(CALL_STATE_RINGING, 12))
        assertEquals(Signal.RELEASE, call.observe(CALL_STATE_RINGING, 12))
        assertFalse(call.canAct(12, ringing, true, AudioManager.MODE_RINGTONE))
        assertEquals(Signal.RELEASE, call.observe(CALL_STATE_IDLE, null))
        assertEquals(Signal.ARM, call.observe(CALL_STATE_RINGING, 12))
        call.clear()
        assertFalse(call.canAct(12, ringing, true, AudioManager.MODE_RINGTONE))
    }

    @Test fun aReplacementOrMissingDefaultLineCannotInheritARing() {
        assertEquals(Signal.RELEASE, call.observe(CALL_STATE_RINGING, -1))
        call.observe(CALL_STATE_IDLE, null)
        assertEquals(Signal.ARM, call.observe(CALL_STATE_RINGING, 12))
        assertFalse(call.canAct(21, mapOf(21 to CALL_STATE_RINGING), true, AudioManager.MODE_RINGTONE))
        assertEquals(Signal.RELEASE, call.observe(CALL_STATE_RINGING, 21))
        assertFalse(call.canAct(12, ringing, true, AudioManager.MODE_RINGTONE))
    }

    @Test fun ambiguousOrAnsweredCallsCannotBeEndedByHeadMovement() {
        call.observe(CALL_STATE_RINGING, 12)
        for (calls in listOf(
            emptyMap(), ringing + (12 to CALL_STATE_IDLE), ringing + (12 to CALL_STATE_OFFHOOK),
            ringing + (21 to CALL_STATE_RINGING), ringing + (21 to CALL_STATE_OFFHOOK),
        )) assertFalse(call.canAct(12, calls, true, AudioManager.MODE_RINGTONE))
        assertFalse(call.canAct(12, ringing, false, AudioManager.MODE_RINGTONE))
        assertFalse(call.canAct(12, ringing, true, AudioManager.MODE_IN_COMMUNICATION))
        assertFalse(call.canAct(12, ringing, true, AudioManager.MODE_IN_CALL))
    }
}
