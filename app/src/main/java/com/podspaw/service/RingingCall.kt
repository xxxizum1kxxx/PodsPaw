package com.podspaw.service

import android.media.AudioManager
import android.telephony.TelephonyManager

/** A phone-state callback includes call waiting. An aggregate endCall() can hang up an active call. */
internal class RingingCall {
    enum class Signal { ARM, RELEASE, IGNORE }

    private var idle = true
    var subscription: Int? = null
        private set

    fun observe(state: Int, defaultSubscription: Int?): Signal {
        if (state == TelephonyManager.CALL_STATE_RINGING && idle &&
            defaultSubscription != null && defaultSubscription >= 0
        ) {
            idle = false
            subscription = defaultSubscription
            return Signal.ARM
        }
        if (state == TelephonyManager.CALL_STATE_RINGING && subscription != null &&
            subscription == defaultSubscription
        ) return Signal.IGNORE
        // OFFHOOK -> RINGING means call waiting. Reject repeat RINGING until the line is idle.
        idle = state == TelephonyManager.CALL_STATE_IDLE
        subscription = null
        return Signal.RELEASE
    }

    fun clear() {
        subscription = null
        idle = true
    }

    fun canAct(defaultSubscription: Int, calls: Map<Int, Int>, managedCall: Boolean, mode: Int): Boolean {
        if (subscription != defaultSubscription || !managedCall ||
            mode != AudioManager.MODE_NORMAL && mode != AudioManager.MODE_RINGTONE
        ) return false
        if (calls[defaultSubscription] != TelephonyManager.CALL_STATE_RINGING) return false
        return calls.all { (id, state) -> id == defaultSubscription || state == TelephonyManager.CALL_STATE_IDLE }
    }
}
