package com.podspaw.service

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.PodsRepository
import com.podspaw.protocol.EarDetectionState
import kotlin.math.roundToInt

enum class EarMediaAction {
    NONE,
    PAUSE,
    RESUME,
}

/**
 * A complete wear report establishes the baseline. Pause on removal and resume only
 * after a pause requested by this engine, when a single bud is reinserted.
 */
class EarDetectionTransitionEngine(
    private val selfActionIgnoreMs: Long = 800L,
) {
    private var prevInEarCount: Int = 0
    private var initialized: Boolean = false
    private var pausedByPods: Boolean = false
    private var observedStop: Boolean = false
    private var lastSelfActionMs: Long = Long.MIN_VALUE

    /** Route, preference and call callbacks may establish a baseline, never consume a wear change. */
    internal fun establishBaseline(state: EarDetectionState) {
        if (initialized) return
        prevInEarCount = state.wornCount() ?: return
        initialized = true
    }

    internal fun changesWear(state: EarDetectionState): Boolean =
        initialized && state.wornCount()?.let { it != prevInEarCount } == true

    fun onManualPlaybackChanged(isPlaying: Boolean, nowMs: Long) {
        if (!pausedByPods) return
        if (!isPlaying) {
            observedStop = true
            return
        }
        // An actual stop followed by play overrides our pause even within the callback grace period.
        if (observedStop || nowMs - lastSelfActionMs >= selfActionIgnoreMs) {
            pausedByPods = false
        }
    }

    fun onEarStateChanged(
        state: EarDetectionState,
        isMusicActive: Boolean,
        nowMs: Long,
    ): EarMediaAction {
        establishBaseline(state)
        val count = state.wornCount() ?: return EarMediaAction.NONE
        val prev = prevInEarCount
        prevInEarCount = count
        if (prev == count) return EarMediaAction.NONE

        if (count < prev) {
            if (!isMusicActive) return EarMediaAction.NONE
            pausedByPods = true
            observedStop = false
            lastSelfActionMs = nowMs
            return EarMediaAction.PAUSE
        }
        // Consume the pause even if Android already resumed, or a report skipped the single-bud step.
        val resume = pausedByPods && !isMusicActive && count == prev + 1
        pausedByPods = false
        if (!resume) return EarMediaAction.NONE
        lastSelfActionMs = nowMs
        return EarMediaAction.RESUME
    }

    fun reset() {
        prevInEarCount = 0
        initialized = false
        pausedByPods = false
        observedStop = false
        lastSelfActionMs = Long.MIN_VALUE
    }
}

/**
 * Pure helper computing Conversational Awareness ducked stream volume.
 */
fun calculateConversationDuckTarget(
    currentVolume: Int,
    maxVolume: Int,
    relative: Boolean,
    targetPercent: Int,
): Int {
    val pct = targetPercent.coerceIn(10, 85) / 100f
    val raw = if (relative) {
        (currentVolume * pct).roundToInt()
    } else {
        (maxVolume * pct).roundToInt()
    }
    return raw.coerceAtLeast(1).coerceAtMost(currentVolume)
}

/**
 * Handles automatic media play/resume/pause on all 4 ear-detection transitions,
 * smooth customizable Conversation Awareness ducking/pause, and stem media/assistant actions.
 */
class EarDetectionMediaController(
    context: Context,
    private val isTargetMediaOutput: (String?) -> Boolean,
) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val transitionEngine = EarDetectionTransitionEngine()
    private var earOwner: MediaTarget? = null

    private var conversationTarget: MediaTarget? = null
    private var volumeRamp: ConversationVolumeRamp? = null
    private var pausedByCa: Boolean = false
    private var activeRampRunnable: Runnable? = null

    @Synchronized
    internal fun onPlaybackChanged(playing: Boolean) {
        transitionEngine.onManualPlaybackChanged(playing, SystemClock.elapsedRealtime())
        if (playing) pausedByCa = false
    }

    @Synchronized
    internal fun resetEarDetection() {
        transitionEngine.reset()
        earOwner = null
    }

    @Synchronized
    internal fun establishBaseline(owner: MediaTarget, state: EarDetectionState) {
        if (!AppSettings.earDetectionAutoPlayPause.value) return
        if (owner != earOwner) {
            transitionEngine.reset()
            earOwner = owner
        }
        transitionEngine.establishBaseline(state)
    }

    @Synchronized
    internal fun onEarStateChanged(owner: MediaTarget, state: EarDetectionState) {
        if (!owner.accepts(PodsRepository.state.value, state)) return
        if (!AppSettings.earDetectionAutoPlayPause.value) return resetEarDetection()
        val am = audioManager ?: return
        establishBaseline(owner, state)
        if (!transitionEngine.changesWear(state)) return
        val playing = runCatching { am.isMusicActive }.getOrNull() ?: return resetEarDetection()
        val action = transitionEngine.onEarStateChanged(
            state = state,
            isMusicActive = playing,
            nowMs = SystemClock.elapsedRealtime(),
        )
        if (action == EarMediaAction.NONE) return
        val pause = action == EarMediaAction.PAUSE
        val target = MediaTarget.from(PodsRepository.state.value, finalPause = pause)
        if (target != owner || !isTargetMediaOutput(owner.address) ||
            !owner.accepts(PodsRepository.state.value, state)
        ) return resetEarDetection()
        val key = if (pause) KeyEvent.KEYCODE_MEDIA_PAUSE else KeyEvent.KEYCODE_MEDIA_PLAY
        if (dispatchMediaKey(am, key)) {
            DiagnosticsLog.log("Media", if (pause) "Paused playback (ear detection)" else "Resumed playback (ear detection)")
        } else {
            resetEarDetection()
        }
    }

    /**
     * Smoothly ducks/restores media volume (or pauses playback when [AppSettings.caPauseMusic] is on)
     * in response to AACP `0x4B` Conversation Awareness status codes.
     * Aborts auto-restore if the user manually changed volume while ducked.
     */
    @Synchronized
    internal fun onConversationAwarenessStatus(owner: MediaTarget, status: Byte) {
        val am = audioManager ?: return
        val current = PodsRepository.state.value
        if (!owner.accepts(current)) return
        when (status.toInt() and 0xFF) {
            1, 2 -> {
                // A second start report must not undo a manual volume change or restart a pause.
                if (conversationTarget == owner || !isTargetMediaOutput(owner.address)) return
                conversationTarget = owner
                pausedByCa = false
                if (AppSettings.caPauseMusic.value) {
                    pausedByCa = runCatching { am.isMusicActive }.getOrDefault(false) &&
                        dispatchMediaKey(am, KeyEvent.KEYCODE_MEDIA_PAUSE)
                    return
                }
                val volume = runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrNull() ?: return
                // If speech resumes during recovery, keep the original pre-conversation level.
                val ramp = volumeRamp?.takeIf { it.matches(owner, volume) } ?: run {
                    val target = calculateConversationDuckTarget(
                        currentVolume = volume,
                        maxVolume = runCatching { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrNull() ?: return,
                        relative = AppSettings.caRelativeVolume.value,
                        targetPercent = AppSettings.caTargetVolumePercent.value,
                    )
                    ConversationVolumeRamp(owner, volume, target)
                }
                rampVolume(am, ramp, restoring = false)
            }
            3, 6, 8, 9 -> {
                if (conversationTarget != owner) return
                conversationTarget = null
                val resume = pausedByCa
                pausedByCa = false
                if (!isTargetMediaOutput(owner.address)) {
                    cancelRamp()
                    return
                }
                val ear = current.earDetection
                val worn = (ear.leftKnown && ear.leftInEar && !ear.leftInCase) ||
                    (ear.rightKnown && ear.rightInEar && !ear.rightInCase)
                if (resume && worn && runCatching { !am.isMusicActive }.getOrDefault(false)) {
                    dispatchMediaKey(am, KeyEvent.KEYCODE_MEDIA_PLAY)
                }
                volumeRamp?.let { rampVolume(am, it, restoring = true) }
            }
        }
    }

    @Synchronized
    fun dispatchStemMediaKey(keyCode: Int) {
        val am = audioManager ?: return
        val owner = MediaTarget.from(PodsRepository.state.value) ?: return
        if (isTargetMediaOutput(owner.address) && dispatchMediaKey(am, keyCode)) {
            DiagnosticsLog.log("Stem", "Dispatched media key $keyCode")
        }
    }

    @Synchronized
    internal fun reset(owner: MediaTarget? = null) {
        if (owner == null || owner == earOwner) resetEarDetection()
        if (owner == null || owner == conversationTarget) {
            pausedByCa = false
            conversationTarget = null
        }
        if (owner != null && owner != volumeRamp?.owner) return
        val ramp = volumeRamp
        cancelRamp()
        val am = audioManager ?: return
        if (ramp == null) return
        val state = PodsRepository.state.value
        if (state.previewDemoMode || state.deviceAddress != ramp.owner.address ||
            (state.links.sessionId != 0L && state.links.sessionId != ramp.owner.session)
        ) return
        // STREAM_MUSIC follows Android's current output. Never restore to the new route.
        runCatching {
            val sameOutput = isTargetMediaOutput(ramp.owner.address)
            val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            ramp.restoreOnReset(current, sameOutput)?.let { am.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) }
        }
    }

    private fun cancelRamp() {
        activeRampRunnable?.let { handler.removeCallbacks(it) }
        activeRampRunnable = null
        volumeRamp = null
    }

    private fun rampVolume(am: AudioManager, ramp: ConversationVolumeRamp, restoring: Boolean) {
        cancelRamp()
        volumeRamp = ramp
        val runnable = object : Runnable {
            override fun run(): Unit = synchronized(this@EarDetectionMediaController) {
                // removeCallbacks cannot cancel a callback that the main loop already dequeued.
                if (activeRampRunnable !== this) return@synchronized
                val owner = MediaTarget.from(PodsRepository.state.value)
                val current = runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrNull()
                if (current == null || !ramp.matches(owner, current) || !isTargetMediaOutput(ramp.owner.address)) {
                    cancelRamp()
                    return@synchronized
                }
                val next = ramp.next(owner, current, restoring)
                if (next == null) {
                    activeRampRunnable = null
                    if (restoring) volumeRamp = null
                    return@synchronized
                }
                runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0) }
                    .onFailure {
                        cancelRamp()
                        return@synchronized
                    }
                handler.postDelayed(this, VOLUME_RAMP_STEP_MS)
            }
        }
        activeRampRunnable = runnable
        handler.post(runnable)
    }

    private fun dispatchMediaKey(am: AudioManager, keyCode: Int): Boolean {
        val now = SystemClock.uptimeMillis()
        return runCatching {
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
        }.onFailure { t ->
            DiagnosticsLog.log("Media", "Media key $keyCode failed: ${t.javaClass.simpleName}")
        }.isSuccess
    }

    companion object {
        private const val VOLUME_RAMP_STEP_MS = 50L
    }
}
