package com.podspaw

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.podspaw.audio.engine.EqEngineMode
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.BluetoothJournal
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.PodsRepository
import com.podspaw.protocol.RootlessCompatibility

class PodsPawApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppSettings.init(this)
        if (BuildConfig.DEBUG) {
            DiagnosticsLog.attachDebugJournal(BluetoothJournal(
                directory = { noBackupFilesDir.resolve("podspaw-bluetooth") },
            ))
        }
        DiagnosticsLog.setEnabled(AppSettings.diagnosticsLoggingEnabled.value)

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

        // Device-specific controls are restored after selecting the actual pair.
        PodsRepository.hydrateLocalControls(headGestures = AppSettings.headGesturesEnabled.value)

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
        private val visible = kotlinx.coroutines.flow.MutableStateFlow(false)
        val activityVisibility: kotlinx.coroutines.flow.StateFlow<Boolean> get() = visible
        var hasVisibleActivity: Boolean
            get() = visible.value
            internal set(value) {
                val changed = visible.value != value
                visible.value = value
                if (BuildConfig.DEBUG && changed) DiagnosticsLog.log("App", "visible=$value")
            }
    }
}
