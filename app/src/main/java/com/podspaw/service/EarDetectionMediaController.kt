package com.podspaw.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.podspaw.PodsPawApplication
import com.podspaw.R
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import com.podspaw.notification.PodsNotificationManager
import com.podspaw.protocol.EarDetectionState
import kotlin.math.roundToInt

enum class EarMediaAction {
    NONE,
    PAUSE,
    RESUME,
}

/**
 * Pure-Kotlin 4-transition ear-detection decision engine (matches LibrePods `AirPodsService.processEarDetectionChange`):
 * - `2 -> 1` (removed one bud): pause immediately.
 * - `* -> 0` (removed all buds): force pause.
 * - `1 -> 2` (put second bud back in): resume (unless user manually paused or already playing).
 * - `0 -> 1` (put first bud in): resume if previously paused by pods.
 */
class EarDetectionTransitionEngine(
    private val selfActionIgnoreMs: Long = 800L,
) {
    private var prevInEarCount: Int = 0
    private var initialized: Boolean = false
    private var pausedByPods: Boolean = false
    private var userPlayedManually: Boolean = false
    private var lastSelfActionMs: Long = Long.MIN_VALUE

    fun onManualPlaybackChanged(isPlaying: Boolean, nowMs: Long) {
        if (lastSelfActionMs != Long.MIN_VALUE && nowMs - lastSelfActionMs < selfActionIgnoreMs) {
            return
        }
        if (isPlaying) {
            userPlayedManually = true
            pausedByPods = false
        }
    }

    fun onEarStateChanged(
        state: EarDetectionState,
        isMusicActive: Boolean,
        nowMs: Long,
    ): EarMediaAction {
        val count = (if (state.leftInEar) 1 else 0) + (if (state.rightInEar) 1 else 0)
        if (!initialized) {
            initialized = true
            prevInEarCount = count
            return EarMediaAction.NONE
        }
        val prev = prevInEarCount
        prevInEarCount = count
        if (prev == count) return EarMediaAction.NONE

        return when {
            // 2 -> 1: user pulled one bud out
            prev == 2 && count == 1 -> {
                userPlayedManually = false
                if (isMusicActive) {
                    pausedByPods = true
                    lastSelfActionMs = nowMs
                    EarMediaAction.PAUSE
                } else {
                    EarMediaAction.NONE
                }
            }
            // * -> 0: all buds removed (force pause)
            prev > 0 && count == 0 -> {
                userPlayedManually = false
                if (isMusicActive) {
                    pausedByPods = true
                    lastSelfActionMs = nowMs
                    EarMediaAction.PAUSE
                } else {
                    EarMediaAction.NONE
                }
            }
            // 1 -> 2: second bud reinserted — only resume playback that ear detection paused,
            // never spuriously auto-start music when freshly putting AirPods on while HFP negotiates.
            prev == 1 && count == 2 -> {
                if (pausedByPods && !isMusicActive) {
                    pausedByPods = false
                    lastSelfActionMs = nowMs
                    EarMediaAction.RESUME
                } else {
                    EarMediaAction.NONE
                }
            }
            // 0 -> 1: first bud inserted
            prev == 0 && count == 1 -> {
                if (pausedByPods) {
                    pausedByPods = false
                    lastSelfActionMs = nowMs
                    EarMediaAction.RESUME
                } else {
                    EarMediaAction.NONE
                }
            }
            else -> EarMediaAction.NONE
        }
    }

    fun reset() {
        prevInEarCount = 0
        initialized = false
        pausedByPods = false
        userPlayedManually = false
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
class EarDetectionMediaController(private val context: Context) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val transitionEngine = EarDetectionTransitionEngine()

    private var preDuckVolume: Int? = null
    private var lastDuckedVolume: Int? = null
    private var pausedByCa: Boolean = false
    private var activeRampRunnable: Runnable? = null
    private var playbackCallbackRegistered = false

    private val playbackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            val mediaActive = configs?.any { cfg ->
                val usage = cfg.audioAttributes?.usage
                usage == AudioAttributes.USAGE_MEDIA || usage == AudioAttributes.USAGE_GAME
            } == true
            synchronized(this@EarDetectionMediaController) {
                transitionEngine.onManualPlaybackChanged(mediaActive, SystemClock.elapsedRealtime())
            }
        }
    }

    @Synchronized
    fun start() {
        if (playbackCallbackRegistered) return
        val am = audioManager ?: return
        runCatching {
            am.registerAudioPlaybackCallback(playbackCallback, handler)
            playbackCallbackRegistered = true
        }
    }

    @Synchronized
    fun stop() {
        if (playbackCallbackRegistered) {
            runCatching { audioManager?.unregisterAudioPlaybackCallback(playbackCallback) }
            playbackCallbackRegistered = false
        }
        reset()
    }

    @Synchronized
    fun onEarStateChanged(state: EarDetectionState) {
        if (!AppSettings.earDetectionAutoPlayPause.value) return
        val am = audioManager ?: return
        val action = transitionEngine.onEarStateChanged(
            state = state,
            isMusicActive = am.isMusicActive,
            nowMs = SystemClock.elapsedRealtime(),
        )
        when (action) {
            EarMediaAction.PAUSE -> {
                dispatchMediaKey(am, KeyEvent.KEYCODE_MEDIA_PAUSE)
                DiagnosticsLog.log("Media", "Paused playback (ear detection)")
            }
            EarMediaAction.RESUME -> {
                dispatchMediaKey(am, KeyEvent.KEYCODE_MEDIA_PLAY)
                DiagnosticsLog.log("Media", "Resumed playback (ear detection)")
            }
            EarMediaAction.NONE -> Unit
        }
    }

    /**
     * Smoothly ducks/restores media volume (or pauses playback when [AppSettings.caPauseMusic] is on)
     * in response to AACP `0x4B` Conversation Awareness status codes.
     * Aborts auto-restore if the user manually changed volume while ducked.
     */
    @Synchronized
    fun onConversationAwarenessStatus(status: Byte) {
        val am = audioManager ?: return
        val pauseMode = AppSettings.caPauseMusic.value
        when (status.toInt() and 0xFF) {
            1, 2 -> {
                if (pauseMode) {
                    if (!pausedByCa && am.isMusicActive) {
                        pausedByCa = true
                        dispatchMediaKey(am, KeyEvent.KEYCODE_MEDIA_PAUSE)
                        DiagnosticsLog.log("CA", "Paused playback (speaking started)")
                    }
                    return
                }
                if (preDuckVolume == null) {
                    val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                    val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    val target = calculateConversationDuckTarget(
                        currentVolume = current,
                        maxVolume = maxVol,
                        relative = AppSettings.caRelativeVolume.value,
                        targetPercent = AppSettings.caTargetVolumePercent.value,
                    )
                    preDuckVolume = current
                    lastDuckedVolume = target
                    if (target < current) {
                        rampVolume(am, current, target)
                    }
                    DiagnosticsLog.log("CA", "Ducked volume $current -> $target")
                }
            }
            3, 6, 8, 9 -> {
                if (pausedByCa) {
                    pausedByCa = false
                    dispatchMediaKey(am, KeyEvent.KEYCODE_MEDIA_PLAY)
                    DiagnosticsLog.log("CA", "Resumed playback (speaking ended)")
                }
                val restore = preDuckVolume ?: return
                val expected = lastDuckedVolume
                preDuckVolume = null
                lastDuckedVolume = null
                val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                // Respect manual volume adjustments made while conversation was active.
                if (expected != null && current != expected && current != restore) {
                    DiagnosticsLog.log("CA", "Skipped auto-restore (user changed volume $expected -> $current)")
                    return
                }
                rampVolume(am, current, restore)
                DiagnosticsLog.log("CA", "Restored volume $current -> $restore")
            }
        }
    }

    @Synchronized
    fun launchDigitalAssistant() {
        val voiceInteraction = runCatching {
            Settings.Secure.getString(context.contentResolver, "voice_interaction_service")
        }.getOrNull()
        val assistantSetting = runCatching {
            Settings.Secure.getString(context.contentResolver, "assistant")
        }.getOrNull()
        val defaultPackage = AssistantIntentResolver.extractPackageName(voiceInteraction, assistantSetting)
        val specs = AssistantIntentResolver.candidateSpecs(defaultPackage)
        var lastError: Throwable? = null
        val pm = context.packageManager
        val canStartFromBackground = PodsPawApplication.hasVisibleActivity ||
            runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

        specs.forEachIndexed { index, spec ->
            val intent = buildAssistantIntent(spec, pm) ?: return@forEachIndexed
            val isLast = index == specs.lastIndex
            val canResolve = runCatching { intent.resolveActivity(pm) != null }.getOrDefault(false)
            if (!canResolve && !isLast) return@forEachIndexed
            val launched = runCatching {
                context.startActivity(intent)
                DiagnosticsLog.log(
                    "Stem",
                    "Launched digital assistant (${spec.action}, pkg=${spec.packageName ?: "default"}, bgAllowed=$canStartFromBackground)",
                )
            }
            if (launched.isSuccess) {
                if (!canStartFromBackground) {
                    postAssistantFallbackNotification(intent)
                }
                return
            }
            lastError = launched.exceptionOrNull()
        }
        DiagnosticsLog.log("Stem", "Assistant launch failed: ${lastError?.message ?: "no matching activity"}")
    }

    private fun buildAssistantIntent(spec: AssistantLaunchSpec, pm: PackageManager): Intent? {
        if (spec.addLauncherCategory && !spec.packageName.isNullOrBlank()) {
            val launch = runCatching { pm.getLaunchIntentForPackage(spec.packageName) }.getOrNull()
            if (launch != null) {
                return launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return Intent(spec.action).apply {
            if (spec.addLauncherCategory) {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            if (!spec.packageName.isNullOrBlank()) {
                setPackage(spec.packageName)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    @SuppressLint("MissingPermission")
    private fun postAssistantFallbackNotification(assistantIntent: Intent) {
        val nmCompat = NotificationManagerCompat.from(context)
        if (!nmCompat.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val pi = PendingIntent.getActivity(
            context,
            ASSISTANT_NOTIF_REQUEST_CODE,
            assistantIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, PodsNotificationManager.CHANNEL_BATTERY_ALERT)
            .setSmallIcon(R.drawable.ic_stat_podspaw)
            .setContentTitle(context.getString(R.string.notif_assistant_tap_title))
            .setContentText(context.getString(R.string.notif_assistant_tap_body))
            .setContentIntent(pi)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching {
            nmCompat.notify(NOTIF_ID_ASSISTANT_FALLBACK, notification)
            DiagnosticsLog.log(
                "Stem",
                "Overlay permission missing in background; posted tap-to-open assistant notification",
            )
        }
    }

    @Synchronized
    fun dispatchStemMediaKey(keyCode: Int) {
        val am = audioManager ?: return
        dispatchMediaKey(am, keyCode)
        DiagnosticsLog.log("Stem", "Dispatched media key $keyCode")
    }

    @Synchronized
    fun reset() {
        transitionEngine.reset()
        pausedByCa = false
        activeRampRunnable?.let { handler.removeCallbacks(it) }
        activeRampRunnable = null
        val restore = preDuckVolume
        preDuckVolume = null
        lastDuckedVolume = null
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
                    lastDuckedVolume = current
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
        private const val NOTIF_ID_ASSISTANT_FALLBACK = 1005
        private const val ASSISTANT_NOTIF_REQUEST_CODE = 105
    }
}

internal data class AssistantLaunchSpec(
    val action: String,
    val packageName: String? = null,
    val addLauncherCategory: Boolean = false,
)

/**
 * Pure-Kotlin assistant launch ordering:
 * - On Google App / Gemini setups (or when `Settings.Secure` is unset/unreadable), prioritizes
 *   standalone Gemini (`com.google.android.apps.bard`, resolved via `getLaunchIntentForPackage`
 *   -> `BardEntryPointActivity` -> `robin.main.MainActivity`). On Android 16/17, Google App
 *   explicitly rejects third-party callers on `ACTION_VOICE_COMMAND` (`THIRD_PARTY is not
 *   authorized`) and redirects external `ACTION_ASSIST` / `ACTION_VOICE_ASSIST` to legacy Search.
 * - On non-Google third-party assistants (e.g. ChatGPT, Claude, Perplexity), targets that assistant's
 *   `ACTION_ASSIST`, `ACTION_VOICE_ASSIST`, and `ACTION_VOICE_COMMAND` first.
 */
internal object AssistantIntentResolver {
    const val ACTION_MAIN = "android.intent.action.MAIN"
    const val ACTION_VOICE_ASSIST = "android.intent.action.VOICE_ASSIST"
    const val ACTION_ASSIST = "android.intent.action.ASSIST"
    const val ACTION_VOICE_COMMAND = "android.intent.action.VOICE_COMMAND"

    const val GOOGLE_QSB_PKG = "com.google.android.googlequicksearchbox"
    const val GOOGLE_BARD_PKG = "com.google.android.apps.bard"

    fun extractPackageName(vararg componentStrings: String?): String? {
        for (raw in componentStrings) {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) continue
            val slash = trimmed.indexOf('/')
            val pkg = if (slash > 0) trimmed.substring(0, slash).trim() else ""
            if (pkg.isNotEmpty() && pkg.contains('.')) {
                return pkg
            }
        }
        return null
    }

    fun candidateSpecs(defaultPackage: String?): List<AssistantLaunchSpec> {
        val pkg = defaultPackage?.trim()?.takeIf { it.isNotEmpty() }
        val isGoogleOrUnset = pkg == null || pkg == GOOGLE_QSB_PKG || pkg == GOOGLE_BARD_PKG
        return buildList {
            if (isGoogleOrUnset) {
                add(AssistantLaunchSpec(ACTION_MAIN, GOOGLE_BARD_PKG, addLauncherCategory = true))
                if (pkg == GOOGLE_QSB_PKG) {
                    add(AssistantLaunchSpec(ACTION_ASSIST, GOOGLE_QSB_PKG))
                }
                add(AssistantLaunchSpec(ACTION_ASSIST, null))
                add(AssistantLaunchSpec(ACTION_VOICE_ASSIST, null))
                add(AssistantLaunchSpec(ACTION_VOICE_COMMAND, null))
            } else {
                add(AssistantLaunchSpec(ACTION_ASSIST, pkg))
                add(AssistantLaunchSpec(ACTION_VOICE_ASSIST, pkg))
                add(AssistantLaunchSpec(ACTION_VOICE_COMMAND, pkg))
                add(AssistantLaunchSpec(ACTION_ASSIST, null))
                add(AssistantLaunchSpec(ACTION_VOICE_ASSIST, null))
                add(AssistantLaunchSpec(ACTION_VOICE_COMMAND, null))
            }
        }
    }
}
