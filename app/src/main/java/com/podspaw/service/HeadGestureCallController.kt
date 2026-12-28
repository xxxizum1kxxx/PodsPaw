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
import com.podspaw.protocol.HeadGesture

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
    private var registered = false

    @Volatile var isRingingArmed: Boolean = false
        private set
    @Volatile var isTestingGestures: Boolean = false
        private set

    private val callStateCallback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
        override fun onCallStateChanged(state: Int) {
            handleCallState(state)
        }
    }

    fun start() {
        if (registered) return
        if (!hasReadPhoneStatePermission(context)) {
            DiagnosticsLog.log("Head", "Call-state listener deferred (READ_PHONE_STATE not granted)")
            return
        }
        val tm = telephonyManager ?: return
        runCatching {
            tm.registerTelephonyCallback(context.mainExecutor, callStateCallback)
            registered = true
            DiagnosticsLog.log("Head", "TelephonyCallback registered for head gestures")
        }.onFailure { t ->
            DiagnosticsLog.log("Head", "TelephonyCallback registration failed: ${t.message}")
        }
    }

    fun stop() {
        isRingingArmed = false
        isTestingGestures = false
        if (!registered) return
        runCatching { telephonyManager?.unregisterTelephonyCallback(callStateCallback) }
        registered = false
    }

    fun startGestureTest() {
        isTestingGestures = true
        onStartHeadTracking()
        DiagnosticsLog.log("Head", "Started head gesture test")
    }

    fun stopGestureTest() {
        if (!isTestingGestures) return
        isTestingGestures = false
        if (!PodsRepository.state.value.controls.headTrackingEnabled && !isRingingArmed) {
            onStopHeadTracking()
        }
        DiagnosticsLog.log("Head", "Stopped head gesture test")
    }

    internal fun handleCallState(state: Int) {
        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                val repoState = PodsRepository.state.value
                if (repoState.links.calls && repoState.aacpConnected && repoState.controls.headGesturesEnabled &&
                    (repoState.earDetection.leftInEar || repoState.earDetection.rightInEar)
                ) {
                    isRingingArmed = true
                    onStartHeadTracking()
                    DiagnosticsLog.log("Head", "Armed head gestures for incoming call")
                }
            }
            TelephonyManager.CALL_STATE_OFFHOOK,
            TelephonyManager.CALL_STATE_IDLE,
            -> {
                if (isRingingArmed) {
                    isRingingArmed = false
                    if (!PodsRepository.state.value.controls.headTrackingEnabled && !isTestingGestures) {
                        onStopHeadTracking()
                    }
                    DiagnosticsLog.log("Head", "Disarmed incoming-call head gestures (state=$state)")
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun onGestureDetected(gesture: HeadGesture) {
        if (isRingingArmed) {
            isRingingArmed = false
            val current = PodsRepository.state.value
            if (!current.links.calls || !current.aacpConnected || !current.controls.headGesturesEnabled ||
                !(current.earDetection.leftInEar || current.earDetection.rightInEar)
            ) return
            playFeedbackTone(accepted = gesture == HeadGesture.NOD_YES)
            if (hasAnswerCallsPermission(context)) {
                val tm = telecomManager
                runCatching {
                    when (gesture) {
                        HeadGesture.NOD_YES -> {
                            tm?.acceptRingingCall()
                            DiagnosticsLog.log("Head", "Answered incoming call via NOD_YES")
                        }
                        HeadGesture.SHAKE_NO -> {
                            @Suppress("DEPRECATION")
                            tm?.endCall()
                            DiagnosticsLog.log("Head", "Declined incoming call via SHAKE_NO")
                        }
                    }
                }.onFailure { t ->
                    DiagnosticsLog.log("Head", "Telecom call action failed: ${t.message}")
                }
            } else {
                DiagnosticsLog.log("Head", "ANSWER_PHONE_CALLS not granted; cannot act on $gesture")
            }
            if (!PodsRepository.state.value.controls.headTrackingEnabled && !isTestingGestures) {
                onStopHeadTracking()
            }
            return
        }
        if (isTestingGestures) {
            val current = PodsRepository.state.value
            if (!current.links.calls || !current.aacpConnected || !current.controls.headGesturesEnabled ||
                !(current.earDetection.leftInEar || current.earDetection.rightInEar)
            ) return
            playFeedbackTone(accepted = gesture == HeadGesture.NOD_YES)
            DiagnosticsLog.log("Head", "Test gesture confirmed: $gesture")
        }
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
