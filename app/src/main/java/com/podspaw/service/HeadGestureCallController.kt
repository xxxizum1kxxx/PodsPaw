package com.podspaw.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.telecom.TelecomManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.HeadGesture
import com.podspaw.service.HeadTrackingPolicy.Change
import com.podspaw.service.HeadTrackingPolicy.Event

/**
 * Coordinates incoming-call head-gesture answering/rejection (nod = accept, shake = decline)
 * and in-app head-gesture testing, matching LibrePods's rootless `TelephonyCallback` +
 * `TelecomManager` flow (`minSdk = 31`).
 */
class HeadGestureCallController(
    private val context: Context,
    private val onStartHeadTracking: () -> Unit,
    private val onStopHeadTracking: () -> Unit,
) {
    private val telephonyManager = context.getSystemService(TelephonyManager::class.java)
    private val telecomManager = context.getSystemService(TelecomManager::class.java)
    private val tracking = HeadTrackingPolicy()
    private var listener: TelephonyCallback? = null

    val isRingingArmed: Boolean get() = tracking.window?.forCall == true
    val isTestingGestures: Boolean get() = tracking.window?.forCall == false

    private fun callPermissionsGranted(): Boolean =
        hasReadPhoneStatePermission(context) && hasAnswerCallsPermission(context)

    /** Safe to call again after the permission sheet or a visit to Android settings. */
    fun start() {
        if (!callPermissionsGranted()) {
            unregister()
            update(Event.CALL_ENDED)
            return
        }
        if (listener != null) return
        val tm = telephonyManager ?: return
        val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(state: Int) {
                if (listener === this) handleCallState(state)
            }
        }
        runCatching {
            tm.registerTelephonyCallback(context.mainExecutor, callback)
            listener = callback
            DiagnosticsLog.log("Head", "TelephonyCallback registered for head gestures")
        }.onFailure { t ->
            DiagnosticsLog.log("Head", "TelephonyCallback registration failed: ${t.message}")
        }
    }

    private fun unregister() {
        val callback = listener ?: return
        listener = null
        runCatching { telephonyManager?.unregisterTelephonyCallback(callback) }
    }

    fun stop() {
        unregister()
        update(Event.STOP)
    }

    fun startGestureTest() = update(Event.START_TEST)

    fun stopGestureTest() = update(Event.END_TEST)

    internal fun onPodsStateChanged(state: PodsUiState) {
        update(Event.REFRESH, state)
    }

    internal fun onTrackingPreferenceChanged(enabled: Boolean) {
        val current = PodsRepository.state.value
        if (current.controls.headTrackingEnabled == enabled) update(Event.REFRESH, current)
    }

    private fun update(event: Event, state: PodsUiState = PodsRepository.state.value) {
        when (tracking.update(state, event, callPermission = listener != null)) {
            Change.START -> onStartHeadTracking()
            Change.STOP -> onStopHeadTracking()
            Change.NONE -> Unit
        }
    }

    internal fun handleCallState(state: Int) {
        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                if (callPermissionsGranted()) update(Event.RINGING) else start()
            }
            TelephonyManager.CALL_STATE_OFFHOOK, TelephonyManager.CALL_STATE_IDLE -> update(Event.CALL_ENDED)
        }
    }

    fun onGestureDetected(gesture: HeadGesture) {
        val captured = tracking.window ?: return
        // Sensor packets arrive on the Bluetooth reader. Serialize decisions with call state callbacks.
        context.mainExecutor.execute {
            if (captured !== tracking.window) return@execute
            update(Event.REFRESH)
            if (captured !== tracking.window) return@execute
            if (captured.forCall) {
                // Release on all paths, including a revoked permission or a call answered elsewhere.
                update(Event.CALL_ENDED)
                if (!callPermissionsGranted()) {
                    unregister()
                    return@execute
                }
                if (!requestCallAction(gesture)) return@execute
            }
            playFeedbackTone(accepted = gesture == HeadGesture.NOD_YES)
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun requestCallAction(gesture: HeadGesture): Boolean {
        val telecom = telecomManager ?: return false
        return runCatching {
            // Recheck the phone just before acting, since the user could have answered elsewhere.
            if (telephonyManager?.callState != TelephonyManager.CALL_STATE_RINGING) return false
            when (gesture) {
                HeadGesture.NOD_YES -> {
                    telecom.acceptRingingCall()
                    true
                }
                HeadGesture.SHAKE_NO -> telecom.endCall()
            }
        }.onFailure { t ->
            DiagnosticsLog.log("Head", "Telecom call action failed: ${t.message}")
        }.getOrDefault(false)
    }

    private fun playFeedbackTone(accepted: Boolean) {
        if (!AppSettings.headGestureSoundFeedback.value) return
        runCatching {
            val tone = if (accepted) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_NACK
            val gen = ToneGenerator(AudioManager.STREAM_ACCESSIBILITY, 80)
            gen.startTone(tone, 140)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                { runCatching { gen.release() } },
                250L,
            )
        }
    }

    companion object {
        fun hasReadPhoneStatePermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) ==
                PackageManager.PERMISSION_GRANTED

        fun hasAnswerCallsPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) ==
                PackageManager.PERMISSION_GRANTED
    }
}
