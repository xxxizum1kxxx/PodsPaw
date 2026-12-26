package com.podspaw

import android.app.Application
import com.podspaw.audio.engine.EqEngineMode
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

        // Hydrate Auto-EQ controller atomically from saved preferences (supporting both custom & built-in profiles)
        val mode = EqEngineMode.entries.find { it.key == AppSettings.autoEqEngineMode.value } ?: EqEngineMode.GLOBAL
        PodsRepository.autoEq.hydrate(
            rawJson = AppSettings.autoEqCustomProfilesJson.value,
            enabled = AppSettings.autoEqEnabled.value,
            bypassed = AppSettings.autoEqBypassed.value,
            yieldForHearingAssist = AppSettings.autoEqYieldForHearingAssist.value,
            autoMatch = AppSettings.autoEqAutoMatch.value,
            intensityPercent = AppSettings.autoEqIntensityPercent.value,
            engineMode = mode,
            selectedProfileId = AppSettings.autoEqSelectedProfileId.value,
        )

        // Hydrate persisted local controls
        PodsRepository.hydrateLocalControls(
            headGestures = AppSettings.headGesturesEnabled.value,
            cameraControl = AppSettings.cameraControlEnabled.value,
        )
        XposedState.vendorIdHookEnabled = AppSettings.vendorIdHookEnabled.value
        XposedState.onVendorIdHookChanged = { enabled ->
            AppSettings.set(AppSettings.vendorIdHookEnabled, enabled)
            runCatching {
                xposedService?.getRemotePreferences("podspaw_settings")?.edit()
                    ?.putBoolean("vendor_id_hook", enabled)
                    ?.apply()
            }
            refreshCompatibilityState()
            DiagnosticsLog.log("Xposed", "VendorID hook → $enabled (toggle Bluetooth to apply)")
        }

        refreshCompatibilityState()
    }

    override fun onServiceBind(service: XposedService) {
        xposedService = service
        val bluetoothScoped = service.scope.any {
            it == "com.android.bluetooth" || it == "com.google.android.bluetooth"
        }
        XposedState.active = bluetoothScoped
        val remotePref = runCatching {
            service.getRemotePreferences("podspaw_settings").getBoolean("vendor_id_hook", AppSettings.vendorIdHookEnabled.value)
        }.getOrDefault(AppSettings.vendorIdHookEnabled.value)
        XposedState.vendorIdHookEnabled = remotePref
        AppSettings.set(AppSettings.vendorIdHookEnabled, remotePref)
        refreshCompatibilityState()
        DiagnosticsLog.log("Xposed", "Bound LSPosed/Vector service (btScope=$bluetoothScoped, vendorHook=$remotePref)")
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
