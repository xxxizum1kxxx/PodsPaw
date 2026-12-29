package com.podspaw.service

import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.BudPosition
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.BleProximityStatus
import com.podspaw.protocol.EarDetectionState
import kotlin.math.roundToInt

enum class EarMediaAction {
    NONE,
    PAUSE,
    RESUME,
}

/**
 * One playback pause can be held for removal, conversation, or both. A second reason never
 * pauses twice, and only the final release of a pause we requested can resume playback.
 */
class EarDetectionTransitionEngine(
    private val selfActionIgnoreMs: Long = 800L,
) {
    private var prevInEarCount: Int = 0
    private var initialized: Boolean = false
    internal var pausedForRemoval = false
        private set
    internal var pausedForSpeech = false
        private set
    private val ownsPause get() = pausedForRemoval || pausedForSpeech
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
        if (!ownsPause) return
        if (!isPlaying) {
            observedStop = true
            return
        }
        // An actual stop followed by play overrides our pause even within the callback grace period.
        if (observedStop || nowMs - lastSelfActionMs >= selfActionIgnoreMs) {
            clearPause()
        }
    }

    private fun clearPause() {
        pausedForRemoval = false
        pausedForSpeech = false
        observedStop = false
    }

    private fun holdPause(speech: Boolean, playing: Boolean, nowMs: Long): EarMediaAction {
        if (playing) onManualPlaybackChanged(true, nowMs)
        val shared = ownsPause
        if (!shared && !playing) return EarMediaAction.NONE
        if (speech) pausedForSpeech = true else pausedForRemoval = true
        if (shared) return EarMediaAction.NONE
        observedStop = false
        lastSelfActionMs = nowMs
        return EarMediaAction.PAUSE
    }

    internal fun beginSpeech(playing: Boolean, nowMs: Long) = holdPause(true, playing, nowMs)

    internal fun consumeSingleEarPause(): Boolean {
        if (!pausedForRemoval || pausedForSpeech || !observedStop || prevInEarCount != 1) return false
        clearPause()
        return true
    }

    internal fun endSpeech(playing: Boolean, latestWear: EarDetectionState?, nowMs: Long): EarMediaAction {
        if (!pausedForSpeech) return EarMediaAction.NONE
        // One reported listener is sufficient for established single-bud use. After stereo use
        // an absent side could be the start of a removal. Do not send a speculative play key.
        if (latestWear != null && initialized && prevInEarCount == 2 && latestWear.wornCount() == null) {
            pausedForSpeech = false
            return EarMediaAction.NONE
        }
        // The reader can already know about a removal while its main-thread callback is queued.
        if (!playing && latestWear != null) onEarStateChanged(latestWear, false, nowMs)
        if (!pausedForSpeech) return EarMediaAction.NONE
        pausedForSpeech = false
        return if (playing || pausedForRemoval) EarMediaAction.NONE else EarMediaAction.RESUME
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

        if (count < prev) return holdPause(false, isMusicActive, nowMs)
        if (!pausedForRemoval) return EarMediaAction.NONE
        // Consume the pause even if Android already resumed, or a report skipped the single-bud step.
        pausedForRemoval = false
        if (count != prev + 1) {
            clearPause()
            return EarMediaAction.NONE
        }
        return if (isMusicActive || pausedForSpeech) EarMediaAction.NONE else EarMediaAction.RESUME
    }

    internal fun resetWear() {
        prevInEarCount = 0
        initialized = false
        pausedForRemoval = false
    }

    fun reset() {
        resetWear()
        clearPause()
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
class EarDetectionMediaController internal constructor(
    private val playback: MediaPlayback?,
    private val currentState: () -> PodsUiState,
    private val allowsMedia: () -> Boolean,
    private val isTargetMediaOutput: (String?) -> Boolean,
) {
    constructor(context: Context, allowsMedia: () -> Boolean, isTargetMediaOutput: (String?) -> Boolean) : this(
        context.getSystemService(AudioManager::class.java)?.let(::AndroidMediaPlayback),
        { PodsRepository.state.value },
        allowsMedia,
        isTargetMediaOutput,
    )

    private val transitionEngine = EarDetectionTransitionEngine()
    private var playbackOwner: MediaTarget? = null
    private var singleEar: SingleEarResume? = null

    private var conversationTarget: MediaTarget? = null
    private var volumeRamp: ConversationVolumeRamp? = null
    private var interruptedVolume: ConversationVolumeRamp? = null
    private var activeRampRunnable: Runnable? = null

    @Synchronized
    internal fun onPlaybackChanged(playing: Boolean) {
        val am = playback ?: return
        if (!allowsMedia()) return interruptForCall()
        interruptedVolume?.let { ramp ->
            interruptedVolume = null
            // The first step rechecks the route, session and last volume before writing.
            rampVolume(am, ramp, restoring = true)
        }
        transitionEngine.onManualPlaybackChanged(playing, am.now())
        if (!transitionEngine.pausedForRemoval) cancelSingleEarResume()
    }

    /** Discard all playback actions. Only our outstanding volume reduction can survive a call. */
    @Synchronized
    internal fun interruptForCall() {
        resetPlayback()
        conversationTarget = null
        val ramp = volumeRamp ?: return
        cancelRamp()
        interruptedVolume = ramp.takeIf { it.changed && it.owner.accepts(currentState()) }
    }

    @Synchronized
    internal fun resetEarDetection() {
        cancelSingleEarResume()
        transitionEngine.resetWear()
    }

    /** A completed reduction has no pending volume step to observe preference changes. */
    @Synchronized
    internal fun stopConversationDuck() {
        val am = playback ?: return
        volumeRamp?.let { rampVolume(am, it, restoring = true) }
    }

    private fun resetPlayback() {
        cancelSingleEarResume()
        transitionEngine.reset()
        playbackOwner = null
    }

    private fun bindPlayback(owner: MediaTarget) {
        if (owner == playbackOwner) return
        resetPlayback()
        playbackOwner = owner
    }

    @Synchronized
    internal fun establishBaseline(owner: MediaTarget, state: EarDetectionState) {
        if (!AppSettings.earDetectionAutoPlayPause.value) return
        bindPlayback(owner)
        transitionEngine.establishBaseline(state)
    }

    @Synchronized
    internal fun onEarStateChanged(owner: MediaTarget, state: EarDetectionState) {
        val am = playback ?: return
        val snapshot = currentState()
        singleEar?.let {
            if (it.owner == owner && !it.observeWear(state, am.now())) cancelSingleEarResume()
        }
        if (!owner.accepts(snapshot, state)) return
        if (owner == conversationTarget && state.wornCount() == 0) {
            // A fully ducked conversation has no runnable left to notice the last removal.
            volumeRamp?.takeIf { it.owner == owner }?.let {
                conversationTarget = null
                rampVolume(am, it, restoring = true)
            }
        }
        if (!AppSettings.earDetectionAutoPlayPause.value) return resetEarDetection()
        if (snapshot.links.position == BudPosition.INSIDE) {
            // Returning to the case revokes controls immediately. Use the prior baseline only
            // for this last removal, and never after another use has begun.
            if (!owner.sameReader(playbackOwner)) return
        } else establishBaseline(owner, state)
        if (!transitionEngine.changesWear(state)) return
        val playing = am.playing() ?: return resetPlayback()
        if (!isTargetMediaOutput(owner.address) || !allowsMedia()) return resetPlayback()
        if (!owner.accepts(currentState(), state)) return
        val action = transitionEngine.onEarStateChanged(
            state = state,
            isMusicActive = playing,
            nowMs = am.now(),
        )
        if (action == EarMediaAction.NONE) return
        val pause = action == EarMediaAction.PAUSE
        if (!owner.accepts(currentState(), state)) return resetPlayback()
        val key = if (pause) KeyEvent.KEYCODE_MEDIA_PAUSE else KeyEvent.KEYCODE_MEDIA_PLAY
        if (am.dispatch(key)) {
            if (pause && AppSettings.resumeSingleEar.value && AppSettings.autoConnectEnabled.value &&
                owner != conversationTarget && state.wornCount() == 1 && state.sidesAssigned
            ) {
                // A direct docking report can already have overtaken the removal callback.
                val latest = currentState()
                val now = am.now()
                val candidate = SingleEarResume(owner, state.leftInEar, now)
                if (owner.accepts(latest) && candidate.observeWear(latest.earDetection, now)) {
                    singleEar = candidate
                    DiagnosticsLog.log("Media", "Single-ear pause awaiting dock and case close")
                }
            }
            DiagnosticsLog.log("Media", if (pause) "Paused playback (ear detection)" else "Resumed playback (ear detection)")
        } else {
            resetPlayback()
        }
    }

    @Synchronized
    internal fun cancelSingleEarResume() {
        val attempt = singleEar ?: return
        singleEar = null
        attempt.task?.let { playback?.cancel(it) }
        DiagnosticsLog.log("Media", "Single-ear resume cancelled")
    }

    @Synchronized
    internal fun onCaseSample(status: BleProximityStatus) {
        val attempt = singleEar ?: return
        val am = playback ?: return
        val now = am.now()
        val state = currentState()
        if (!attempt.owner.accepts(state) || !attempt.observeWear(state.earDetection, now) ||
            !attempt.observeLid(status, now)
        ) return cancelSingleEarResume()
        if (attempt.task != null) return
        val delay = attempt.delayMs(now) ?: return
        val task = Runnable { finishSingleEarResume(attempt) }
        attempt.task = task
        am.schedule(task, delay)
        DiagnosticsLog.log("Media", "Single-ear close confirmed, waitingMs=$delay")
    }

    @Synchronized
    private fun finishSingleEarResume(attempt: SingleEarResume) {
        val am = playback ?: return
        if (attempt !== singleEar) return
        singleEar = null
        val owner = attempt.owner
        // Re-read the current listener and eligibility after Android's blocking route queries.
        val paused = isTargetMediaOutput(owner.address) && allowsMedia() && am.playing() == false
        val state = currentState()
        val now = am.now()
        if (!paused || owner != playbackOwner || conversationTarget != null ||
            !AppSettings.resumeSingleEar.value || !AppSettings.earDetectionAutoPlayPause.value ||
            !AppSettings.autoConnectEnabled.value ||
            !owner.accepts(state) || !attempt.observeWear(state.earDetection, now) ||
            attempt.delayMs(now) != 0L || !transitionEngine.consumeSingleEarPause()
        ) {
            DiagnosticsLog.log("Media", "Single-ear resume skipped after recheck")
            return
        }
        if (am.dispatch(KeyEvent.KEYCODE_MEDIA_PLAY)) {
            DiagnosticsLog.log("Media", "Resumed playback (single-ear case close)")
        } else resetPlayback()
    }

    /**
     * Smoothly ducks/restores media volume (or pauses playback when [AppSettings.caPauseMusic] is on)
     * in response to AACP `0x4B` Conversation Awareness status codes.
     * Aborts auto-restore if the user manually changed volume while ducked.
     */
    @Synchronized
    internal fun onConversationAwarenessStatus(owner: MediaTarget, status: Byte) {
        val am = playback ?: return
        val current = currentState()
        if (!owner.accepts(current)) return
        if (!allowsMedia()) return interruptForCall()
        when (status.toInt() and 0xFF) {
            1, 2 -> {
                cancelSingleEarResume()
                // A second start report must not undo a manual volume change or restart a pause.
                if (conversationTarget == owner || !isTargetMediaOutput(owner.address)) return
                conversationTarget = owner
                if (AppSettings.caPauseMusic.value) {
                    val playing = am.playing() ?: return
                    val wear = conversationWear(owner) ?: return
                    if (playing && !wear.hasWornBud()) return
                    bindPlayback(owner)
                    if (transitionEngine.beginSpeech(playing, am.now()) == EarMediaAction.PAUSE &&
                        !am.dispatch(KeyEvent.KEYCODE_MEDIA_PAUSE)
                    ) resetPlayback()
                    return
                }
                // The earbuds already alter their own sound. Only opt-in sessions may
                // change Android's shared music stream in addition to that processing.
                if (!AppSettings.caDuckMusic.value) return
                if (!currentState().earDetection.hasWornBud()) {
                    conversationTarget = null
                    return
                }
                val volume = am.volume() ?: return
                // If speech resumes during recovery, keep the original pre-conversation level.
                val previous = volumeRamp ?: interruptedVolume
                interruptedVolume = null
                val ramp = previous?.takeIf { it.matches(owner, volume) } ?: run {
                    val target = calculateConversationDuckTarget(
                        currentVolume = volume,
                        maxVolume = am.maxVolume() ?: return,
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
                if (!isTargetMediaOutput(owner.address)) {
                    if (owner == playbackOwner) resetPlayback()
                    cancelRamp()
                    return
                }
                if (owner == playbackOwner && transitionEngine.pausedForSpeech) {
                    val playing = am.playing()
                    val wear = conversationWear(owner)
                    if (playing == null || wear == null) {
                        resetPlayback()
                    } else {
                        val latest = wear.takeIf { AppSettings.earDetectionAutoPlayPause.value }
                        if (transitionEngine.endSpeech(playing, latest, am.now()) == EarMediaAction.RESUME &&
                            wear.hasWornBud()
                        ) {
                            am.dispatch(KeyEvent.KEYCODE_MEDIA_PLAY)
                        }
                    }
                }
                volumeRamp?.let { rampVolume(am, it, restoring = true) }
            }
        }
    }

    /** Android playback and route queries can block while the reader updates the selected buds. */
    private fun conversationWear(owner: MediaTarget): EarDetectionState? {
        if (!isTargetMediaOutput(owner.address) || !allowsMedia()) return null
        val state = currentState()
        return state.earDetection.takeIf { owner.accepts(state) }
    }

    private fun EarDetectionState.hasWornBud(): Boolean =
        (leftKnown && leftInEar && !leftInCase) || (rightKnown && rightInEar && !rightInCase)

    @Synchronized
    fun dispatchStemMediaKey(keyCode: Int) {
        val am = playback ?: return
        cancelSingleEarResume()
        val owner = MediaTarget.from(currentState()) ?: return
        if (isTargetMediaOutput(owner.address) && allowsMedia() && owner.accepts(currentState()) && am.dispatch(keyCode)) {
            DiagnosticsLog.log("Stem", "Dispatched media key $keyCode")
        }
    }

    @Synchronized
    internal fun reset(owner: MediaTarget? = null) {
        if (owner == null || owner == interruptedVolume?.owner) interruptedVolume = null
        if (owner == null || owner == playbackOwner) resetPlayback()
        if (owner == null || owner == conversationTarget) {
            conversationTarget = null
        }
        if (owner != null && owner != volumeRamp?.owner) return
        val ramp = volumeRamp
        cancelRamp()
        val am = playback ?: return
        if (ramp == null) return
        val current = am.volume() ?: return
        if (!isTargetMediaOutput(ramp.owner.address) || !allowsMedia()) return
        val state = currentState()
        if (state.previewDemoMode || state.deviceAddress != ramp.owner.address ||
            (state.links.sessionId != 0L && state.links.sessionId != ramp.owner.session)
        ) return
        // STREAM_MUSIC follows Android's current output. Never restore to the new route.
        ramp.restoreOnReset(current, originalOutputSelected = true)?.let(am::setVolume)
    }

    private fun cancelRamp() {
        activeRampRunnable?.let { playback?.cancel(it) }
        activeRampRunnable = null
        volumeRamp = null
    }

    private fun rampVolume(am: MediaPlayback, ramp: ConversationVolumeRamp, restoring: Boolean) {
        cancelRamp()
        volumeRamp = ramp
        val runnable = object : Runnable {
            private var recovering = restoring

            override fun run(): Unit = synchronized(this@EarDetectionMediaController) {
                // removeCallbacks cannot cancel a callback that the main loop already dequeued.
                if (activeRampRunnable !== this) return@synchronized
                if (!allowsMedia()) return@synchronized interruptForCall()
                val current = am.volume()
                if (current == null || !isTargetMediaOutput(ramp.owner.address)) {
                    cancelRamp()
                    return@synchronized
                }
                if (!allowsMedia()) return@synchronized interruptForCall()
                val state = currentState()
                val owner = MediaTarget.from(state)
                if (owner != ramp.owner && !state.previewDemoMode && state.deviceAddress == ramp.owner.address &&
                    state.links.sessionId == ramp.owner.session && ramp.matches(ramp.owner, current)
                ) {
                    // The reader has already revoked playback, but its final ear pause and reset
                    // may be queued behind this step. Leave restoration to that ordered cleanup.
                    activeRampRunnable = null
                    return@synchronized
                }
                if (!ramp.matches(owner, current)) return@synchronized cancelRamp()
                if (!recovering && (!AppSettings.caDuckMusic.value || AppSettings.caPauseMusic.value ||
                        !state.earDetection.hasWornBud())
                ) {
                    // A delayed speech end is not required to undo a partial reduction.
                    recovering = true
                    if (conversationTarget == owner) conversationTarget = null
                }
                val next = ramp.next(owner, current, recovering)
                if (next == null) {
                    activeRampRunnable = null
                    if (recovering) volumeRamp = null
                    return@synchronized
                }
                if (!am.setVolume(next)) {
                    cancelRamp()
                    return@synchronized
                }
                am.schedule(this, VOLUME_RAMP_STEP_MS)
            }
        }
        activeRampRunnable = runnable
        am.schedule(runnable)
    }

    companion object {
        private const val VOLUME_RAMP_STEP_MS = 50L
    }
}
