package com.podspaw

import android.app.Application
import com.podspaw.audio.engine.EqEngineMode
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.PodsRepository
import com.podspaw.protocol.RootlessCompatibility

class PodsPawApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppSettings.init(this)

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

        // Hydrate Auto-EQ controller from saved preferences
        val eq = PodsRepository.autoEq
        eq.hydrate(AppSettings.autoEqCustomProfilesJson.value)
        eq.setEnabled(AppSettings.autoEqEnabled.value)
        eq.setAutoMatch(AppSettings.autoEqAutoMatch.value)
        eq.setIntensityPercent(AppSettings.autoEqIntensityPercent.value)
        val mode = EqEngineMode.entries.find { it.key == AppSettings.autoEqEngineMode.value } ?: EqEngineMode.GLOBAL
        eq.setEngineMode(mode)
        BuiltInEqCatalog.byId(AppSettings.autoEqSelectedProfileId.value)?.let { eq.selectProfile(it) }

        // Evaluate ROM / Hidden-API / Xposed health snapshot
        val compat = RootlessCompatibility.evaluate()
        PodsRepository.updateCompatibilityState(
            rootless = compat.rootlessSupported,
            hiddenApi = compat.hiddenApiExempted,
            xposed = compat.xposedActive,
            vendorHook = compat.vendorIdHookActive,
        )

        DiagnosticsLog.log(
            "App",
            "PodsPaw ${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_HASH}) | " +
                "rootless=${compat.rootlessSupported} hiddenApi=${compat.hiddenApiExempted}",
        )
    }
}
