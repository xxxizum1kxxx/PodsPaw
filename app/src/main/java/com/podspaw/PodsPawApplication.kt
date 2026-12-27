package com.podspaw

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.podspaw.audio.engine.EqEngineMode
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.PodsRepository
import com.podspaw.data.StemPressAction
import com.podspaw.protocol.RootlessCompatibility

class PodsPawApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppSettings.init(this)

        registerActivityLifecycleCallbacks(
            object : ActivityLifecycleCallbacks {
                private var startedCount = 0

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

                override fun onActivityStarted(activity: Activity) {
                    startedCount = (startedCount + 1).coerceAtLeast(1)
                    hasVisibleActivity = true
                }

                override fun onActivityResumed(activity: Activity) = Unit

                override fun onActivityPaused(activity: Activity) = Unit

                override fun onActivityStopped(activity: Activity) {
                    startedCount = (startedCount - 1).coerceAtLeast(0)
                    hasVisibleActivity = startedCount > 0
                }

                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )

        // Capture uncaught exceptions into DiagnosticsLog (Pawify rule A4)
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            DiagnosticsLog.log("CRASH", "${thread.name}: ${throwable.javaClass.simpleName}: ${throwable.message}")
            previousHandler?.uncaughtException(thread, throwable)
        }

        // Persist Auto-EQ custom profiles, model mappings, and PersonalTiltConfig automatically
        PodsRepository.onPersistEqState = {
            AppSettings.set(AppSettings.autoEqCustomProfilesJson, PodsRepository.autoEq.exportPersistedJson())
        }

        // Hydrate Auto-EQ controller atomically from saved preferences (supporting both custom & built-in profiles)
        val mode = EqEngineMode.entries.find { it.key == AppSettings.autoEqEngineMode.value } ?: EqEngineMode.GLOBAL
        PodsRepository.autoEq.hydrate(
            rawJson = AppSettings.autoEqCustomProfilesJson.value,
            enabled = AppSettings.autoEqEnabled.value,
            bypassed = AppSettings.autoEqBypassed.value,
            autoMatch = AppSettings.autoEqAutoMatch.value,
            intensityPercent = AppSettings.autoEqIntensityPercent.value,
            engineMode = mode,
            selectedProfileId = AppSettings.autoEqSelectedProfileId.value,
        )

        // Hydrate persisted local controls (including stem press-and-hold actions since AirPods
        // connect dumps do not push 0x16 CLICK_HOLD_MODE back to Android).
        val leftHold = StemPressAction.entries.find { it.name == AppSettings.leftPressAndHold.value }
            ?: StemPressAction.NOISE_CONTROL
        val rightHold = StemPressAction.entries.find { it.name == AppSettings.rightPressAndHold.value }
            ?: StemPressAction.NOISE_CONTROL
        PodsRepository.hydrateLocalControls(
            headGestures = AppSettings.headGesturesEnabled.value,
            leftPressAndHold = leftHold,
            rightPressAndHold = rightHold,
            allowOffListeningMode = AppSettings.allowOffListeningMode.value,
        )

        refreshCompatibilityState()
    }

    private fun refreshCompatibilityState() {
        val compat = RootlessCompatibility.evaluate()
        PodsRepository.updateCompatibilityState(
            rootless = compat.rootlessSupported,
            hiddenApi = compat.hiddenApiExempted,
        )
        DiagnosticsLog.log(
            "App",
            "PodsPaw ${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_HASH}) | " +
                "rootless=${compat.rootlessSupported} hiddenApi=${compat.hiddenApiExempted}",
        )
    }

    companion object {
        @Volatile
        var hasVisibleActivity: Boolean = false
            internal set
    }
}
