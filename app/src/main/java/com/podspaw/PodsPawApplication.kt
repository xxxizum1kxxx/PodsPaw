package com.podspaw

import android.app.Application
import com.podspaw.audio.engine.EqEngineMode
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.PodsRepository
import com.podspaw.protocol.RootlessCompatibility
import com.podspaw.protocol.XposedState
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

class PodsPawApplication : Application(), XposedServiceHelper.OnServiceListener {
    @Volatile
    private var xposedService: XposedService? = null

    override fun onCreate() {
        super.onCreate()
        AppSettings.init(this)
        runCatching { XposedServiceHelper.registerListener(this) }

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

        // Hydrate Auto-EQ controller from saved preferences (supporting both custom & built-in profiles)
        val eq = PodsRepository.autoEq
        eq.hydrate(AppSettings.autoEqCustomProfilesJson.value)
        eq.setEnabled(AppSettings.autoEqEnabled.value)
        eq.setAutoMatch(AppSettings.autoEqAutoMatch.value)
        eq.setIntensityPercent(AppSettings.autoEqIntensityPercent.value)
        val mode = EqEngineMode.entries.find { it.key == AppSettings.autoEqEngineMode.value } ?: EqEngineMode.GLOBAL
        eq.setEngineMode(mode)
        val savedId = AppSettings.autoEqSelectedProfileId.value
        val savedProfile = eq.state.value.customProfiles.find { it.id == savedId }
            ?: BuiltInEqCatalog.byId(savedId)
        savedProfile?.let { eq.selectProfile(it) }

        // Hydrate persisted local controls
        PodsRepository.hydrateLocalControls(
            headGestures = AppSettings.headGesturesEnabled.value,
            cameraControl = AppSettings.cameraControlEnabled.value,
        )

        refreshCompatibilityState()
    }

    override fun onServiceBind(service: XposedService) {
        xposedService = service
        val bluetoothScoped = service.scope.any {
            it == "com.android.bluetooth" || it == "com.google.android.bluetooth"
        }
        XposedState.active = bluetoothScoped
        XposedState.vendorIdHookEnabled = runCatching {
            service.getRemotePreferences("podspaw_settings").getBoolean("vendor_id_hook", false)
        }.getOrDefault(AppSettings.vendorIdHookEnabled.value)
        refreshCompatibilityState()
        DiagnosticsLog.log("Xposed", "Bound LSPosed/Vector service (btScope=$bluetoothScoped)")
    }

    override fun onServiceDied(service: XposedService) {
        xposedService = null
        XposedState.active = false
        refreshCompatibilityState()
    }

    private fun refreshCompatibilityState() {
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
                "rootless=${compat.rootlessSupported} hiddenApi=${compat.hiddenApiExempted} xposed=${compat.xposedActive}",
        )
    }
}
