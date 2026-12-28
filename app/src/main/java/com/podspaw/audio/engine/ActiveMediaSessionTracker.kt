package com.podspaw.audio.engine

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import com.podspaw.data.DiagnosticsLog
import java.util.concurrent.Executor

internal data class PlaybackActivity(val playing: Boolean, val voice: Boolean, val mode: Int) {
    // Only normal mode is suitable for media keys, including on Android versions with new call modes.
    val automationAllowed: Boolean get() = mode == AudioManager.MODE_NORMAL && !voice
    // Keep the existing EQ behavior for apps that leave a VoIP track around while music is playing.
    val yieldEq: Boolean get() = mode != AudioManager.MODE_NORMAL || (voice && !playing)
}

/**
 * Shared playback and call monitor for media automation and Auto-EQ.
 *
 * Uses both:
 * - [AudioManager.AudioPlaybackCallback] (media/game playback + voice-comm usages for VoIP apps
 *   that begin streaming before toggling audio mode), and
 * - API 31+ [AudioManager.OnModeChangedListener] (instant cellular/VoIP/ringtone mode detection
 *   with zero extra permissions on `minSdk = 31`).
 */
internal class ActiveMediaSessionTracker(
    private val audioManager: AudioManager,
    private val mainExecutor: Executor,
    private val onActivity: (PlaybackActivity) -> Unit,
) {
    private var registered = false
    private var observingPlayback = false
    private var observingMode = false
    private var activity: PlaybackActivity? = null

    /** A mode change may already have happened while its callback is queued. */
    fun allowsMedia(): Boolean = registered && activity?.automationAllowed == true &&
        runCatching { audioManager.mode == AudioManager.MODE_NORMAL }.getOrDefault(false)

    private val playbackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            if (registered) evaluate(configs ?: emptyList())
        }
    }

    private val modeChangedListener = AudioManager.OnModeChangedListener { mode ->
        if (registered) refresh(mode)
    }

    fun start() {
        if (registered) return
        registered = true
        observingPlayback = runCatching {
            audioManager.registerAudioPlaybackCallback(playbackCallback, Handler(Looper.getMainLooper()))
        }.isSuccess
        observingMode = runCatching {
            audioManager.addOnModeChangedListener(mainExecutor, modeChangedListener)
        }.isSuccess
        DiagnosticsLog.log("MediaTracker", "Observing playback=$observingPlayback, audio mode=$observingMode")
        refresh()
    }

    fun stop() {
        if (!registered) return
        registered = false
        activity = null
        if (observingPlayback) runCatching { audioManager.unregisterAudioPlaybackCallback(playbackCallback) }
        if (observingMode) runCatching { audioManager.removeOnModeChangedListener(modeChangedListener) }
    }

    fun refresh(mode: Int? = null) {
        if (!registered) return
        val configs = runCatching { audioManager.activePlaybackConfigurations }.getOrNull()
        evaluate(configs.orEmpty(), if (configs == null) AudioManager.MODE_INVALID else mode)
    }

    private fun evaluate(configs: List<AudioPlaybackConfiguration>, modeOverride: Int? = null) {
        val mode = modeOverride ?: runCatching { audioManager.mode }.getOrDefault(AudioManager.MODE_INVALID)
        var media = false
        var voice = false
        for (config in configs) {
            when (config.audioAttributes?.usage) {
                AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_GAME -> media = true
                AudioAttributes.USAGE_VOICE_COMMUNICATION,
                AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING,
                AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
                -> voice = true
            }
        }
        val next = PlaybackActivity(media, voice, mode)
        activity = next
        // A player can move without flipping the playing bit. Refresh its route even on equal states.
        onActivity(next)
    }
}
