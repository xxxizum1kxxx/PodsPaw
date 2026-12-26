package com.podspaw.service

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import com.podspaw.protocol.EarDetectionState

/**
 * Handles automatic media play/resume (both buds in ear), pause (removed from ear),
 * and smooth Conversation Awareness volume ducking (matching LibrePods `MediaController`).
 */
class EarDetectionMediaController(private val context: Context) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var pausedByPods = false
    private var previousBothInEar = false
    private var previousAnyInEar = false
    private var preDuckVolume: Int? = null
    private var activeRampRunnable: Runnable? = null

    @Synchronized
    fun onEarStateChanged(state: EarDetectionState) {
        if (!AppSettings.earDetectionAutoPlayPause.value) return
        val am = audioManager ?: return
        val anyInEar = state.leftInEar || state.rightInEar
        val bothInEar = state.leftInEar && state.rightInEar

        if (previousAnyInEar && !anyInEar) {
            if (am.isMusicActive) {
                dispatchMediaKey(am, KeyEvent.KEYCODE_MEDIA_PAUSE)
                pausedByPods = true
                DiagnosticsLog.log("Media", "Paused playback (removed from ear)")
            }
        } else if (!previousBothInEar && bothInEar && pausedByPods) {
            dispatchMediaKey(am, KeyEvent.KEYCODE_MEDIA_PLAY)
            pausedByPods = false
            DiagnosticsLog.log("Media", "Resumed playback (both buds in ear)")
        }

        previousAnyInEar = anyInEar
        previousBothInEar = bothInEar
    }

    /**
     * Smoothly ducks/restores media volume in response to AACP `0x4B` Conversation Awareness
     * status codes (`1`/`2` = speaking started, `6`/`8`/`9` = speaking ended).
     */
    @Synchronized
    fun onConversationAwarenessStatus(status: Byte) {
        val am = audioManager ?: return
        when (status.toInt() and 0xFF) {
            1, 2 -> {
                if (preDuckVolume == null) {
                    val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                    val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    val target = (maxVol * 0.25f).toInt().coerceAtLeast(1).coerceAtMost(current)
                    preDuckVolume = current
                    if (target < current) {
                        rampVolume(am, current, target)
                    }
                    DiagnosticsLog.log("CA", "Ducked volume $current -> $target")
                }
            }
            3, 6, 8, 9 -> {
                val restore = preDuckVolume ?: return
                preDuckVolume = null
                val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                rampVolume(am, current, restore)
                DiagnosticsLog.log("CA", "Restored volume $current -> $restore")
            }
        }
    }

    /**
     * Best-effort stem camera shutter dispatch.
     * Note: stock Android 12+ `MediaSessionService` drops non-media keys (`KEYCODE_CAMERA`)
     * unless handled by an OEM/privileged camera receiver.
     */
    @Synchronized
    fun triggerCameraShutter() {
        val am = audioManager ?: return
        dispatchMediaKey(am, KeyEvent.KEYCODE_CAMERA)
        DiagnosticsLog.log("Media", "Dispatched camera shutter key event (best-effort)")
    }

    @Synchronized
    fun reset() {
        pausedByPods = false
        previousBothInEar = false
        previousAnyInEar = false
        activeRampRunnable?.let { handler.removeCallbacks(it) }
        activeRampRunnable = null
        val restore = preDuckVolume
        preDuckVolume = null
        val am = audioManager
        if (restore != null && am != null) {
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, restore, 0) }
        }
    }

    private fun rampVolume(am: AudioManager, from: Int, to: Int) {
        activeRampRunnable?.let { handler.removeCallbacks(it) }
        if (from == to) return
        val step = if (from < to) 1 else -1
        var current = from
        val runnable = object : Runnable {
            override fun run() {
                if (current != to) {
                    current += step
                    runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, current, 0) }
                    handler.postDelayed(this, VOLUME_RAMP_STEP_MS)
                } else {
                    activeRampRunnable = null
                }
            }
        }
        activeRampRunnable = runnable
        handler.post(runnable)
    }

    private fun dispatchMediaKey(am: AudioManager, keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        runCatching {
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
        }.onFailure { t ->
            DiagnosticsLog.log("Media", "Media key $keyCode failed: ${t.message}")
        }
    }

    companion object {
        private const val VOLUME_RAMP_STEP_MS = 50L
    }
}
