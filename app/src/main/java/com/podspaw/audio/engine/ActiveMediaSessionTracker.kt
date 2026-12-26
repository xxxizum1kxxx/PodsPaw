package com.podspaw.audio.engine

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.podspaw.data.DiagnosticsLog
import java.util.concurrent.Executor

/**
 * Zero-permission active playback & millisecond-level voice-call detector for Auto-EQ.
 *
 * Uses both:
 * - [AudioManager.AudioPlaybackCallback] (media/game playback + voice-comm usages for VoIP apps
 *   that begin streaming before toggling audio mode), and
 * - API 31+ [AudioManager.OnModeChangedListener] (instant cellular/VoIP/ringtone mode detection
 *   with zero extra permissions on `minSdk = 31`).
 */
class ActiveMediaSessionTracker(
    private val audioManager: AudioManager,
    private val onStateChanged: (mediaPlaying: Boolean, inCall: Boolean) -> Unit,
) {
    @Volatile
    private var registered = false
    private var hasEmitted = false
    private var lastMediaPlaying = false
    private var lastInCall = false

    private val mainExecutor: Executor = Executor { command ->
        val looper = Looper.getMainLooper()
        if (looper != null && Looper.myLooper() == looper) {
            command.run()
        } else if (looper != null) {
            Handler(looper).post(command)
        } else {
            command.run()
        }
    }

    private val playbackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            evaluate(configs ?: emptyList())
        }
    }

    private val modeChangedListener = AudioManager.OnModeChangedListener { mode ->
        evaluate(audioManager.activePlaybackConfigurations, modeOverride = mode)
    }

    fun start() {
        synchronized(this) {
            if (registered) return
            val handler = Looper.getMainLooper()?.let { Handler(it) }
            audioManager.registerAudioPlaybackCallback(playbackCallback, handler)
            runCatching {
                audioManager.addOnModeChangedListener(mainExecutor, modeChangedListener)
            }.onFailure { t ->
                DiagnosticsLog.log("MediaTracker", "OnModeChangedListener registration failed: ${t.message}")
            }
            registered = true
            hasEmitted = false
            evaluate(audioManager.activePlaybackConfigurations)
            DiagnosticsLog.log("MediaTracker", "AudioPlaybackCallback + OnModeChangedListener registered")
        }
    }

    fun stop() {
        synchronized(this) {
            if (!registered) return
            runCatching { audioManager.unregisterAudioPlaybackCallback(playbackCallback) }
            runCatching { audioManager.removeOnModeChangedListener(modeChangedListener) }
            registered = false
        }
    }

    fun refresh() {
        evaluate(audioManager.activePlaybackConfigurations)
    }

    fun evaluate(configs: List<AudioPlaybackConfiguration>, modeOverride: Int? = null) {
        val mode = modeOverride ?: audioManager.mode
        val callMode = mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_RINGTONE ||
            mode == AudioManager.MODE_CALL_SCREENING ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && mode == AudioManager.MODE_COMMUNICATION_REDIRECT)

        val mediaPlaying = configs.any { cfg ->
            val usage = cfg.audioAttributes?.usage
            usage == AudioAttributes.USAGE_MEDIA || usage == AudioAttributes.USAGE_GAME
        }
        val voiceStreamActive = configs.any { cfg ->
            when (cfg.audioAttributes?.usage) {
                AudioAttributes.USAGE_VOICE_COMMUNICATION,
                AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING,
                AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
                -> true
                else -> false
            }
        }
        // Avoid sticky inCallBypass from idle/unreleased VoIP tracks while normal media is playing.
        val inCall = callMode || (voiceStreamActive && !mediaPlaying)

        val shouldEmit = synchronized(this) {
            val changed = !hasEmitted || lastMediaPlaying != mediaPlaying || lastInCall != inCall
            hasEmitted = true
            lastMediaPlaying = mediaPlaying
            lastInCall = inCall
            changed
        }
        if (shouldEmit) {
            onStateChanged(mediaPlaying, inCall)
        }
    }
}
