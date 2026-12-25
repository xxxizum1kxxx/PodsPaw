package com.podspaw.service

import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import com.podspaw.protocol.EarDetectionState

/**
 * Handles automatic media play/resume (both buds in ear) and pause (bud removed)
 * without requiring root or special accessibility permissions.
 */
class EarDetectionMediaController(private val context: Context) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var pausedByPods = false
    private var previousBothInEar = false
    private var previousAnyInEar = false

    fun onEarStateChanged(state: EarDetectionState) {
        if (!AppSettings.earDetectionAutoPlayPause.value) return
        val anyInEar = state.leftInEar || state.rightInEar
        val bothInEar = state.leftInEar && state.rightInEar

        if (previousAnyInEar && !anyInEar) {
            if (audioManager.isMusicActive) {
                dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
                pausedByPods = true
                DiagnosticsLog.log("Media", "Paused playback (removed from ear)")
            }
        } else if (!previousBothInEar && bothInEar && pausedByPods) {
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
            pausedByPods = false
            DiagnosticsLog.log("Media", "Resumed playback (both buds in ear)")
        }

        previousAnyInEar = anyInEar
        previousBothInEar = bothInEar
    }

    fun reset() {
        pausedByPods = false
        previousBothInEar = false
        previousAnyInEar = false
    }

    private fun dispatchMediaKey(keyCode: Int) {
        val now = System.currentTimeMillis()
        runCatching {
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
        }.onFailure { t ->
            DiagnosticsLog.log("Media", "Media key $keyCode failed: ${t.message}")
        }
    }
}
