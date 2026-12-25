package com.podspaw.audio.engine

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import com.podspaw.data.DiagnosticsLog

/**
 * Zero-permission active playback & voice-call detector for Auto-EQ.
 * Ensures Auto-EQ stays engaged during music/video/game playback and automatically
 * yields during VoIP / cellular calls so voice intelligibility is never altered.
 */
class ActiveMediaSessionTracker(
    private val audioManager: AudioManager,
    private val onStateChanged: (mediaPlaying: Boolean, inCall: Boolean) -> Unit,
) {
    private var registered = false

    private val playbackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            evaluate(configs ?: emptyList())
        }
    }

    fun start() {
        if (registered) return
        audioManager.registerAudioPlaybackCallback(playbackCallback, null)
        registered = true
        evaluate(audioManager.activePlaybackConfigurations)
        DiagnosticsLog.log("MediaTracker", "AudioPlaybackCallback registered")
    }

    fun stop() {
        if (!registered) return
        runCatching { audioManager.unregisterAudioPlaybackCallback(playbackCallback) }
        registered = false
    }

    fun evaluate(configs: List<AudioPlaybackConfiguration>) {
        val mode = audioManager.mode
        val inCall = mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_RINGTONE

        val mediaPlaying = configs.any { cfg ->
            val usage = cfg.audioAttributes?.usage
            usage == AudioAttributes.USAGE_MEDIA || usage == AudioAttributes.USAGE_GAME
        }
        onStateChanged(mediaPlaying, inCall)
    }
}
