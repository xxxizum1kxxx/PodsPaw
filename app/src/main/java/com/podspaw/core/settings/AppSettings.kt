package com.podspaw.core.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.podspaw.BuildConfig
import com.podspaw.protocol.DeviceValueCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight, synchronous-read, reactive-flow settings store backed by SharedPreferences.
 * Mirrors the PiliPaw `AppSettings` contract so ported UI kit components work unmodified.
 */
object AppSettings {
    class Key<T>(
        val name: String,
        val default: T,
        internal val flow: MutableStateFlow<T>,
    ) {
        val state: StateFlow<T> = flow.asStateFlow()
        val value: T get() = flow.value
    }

    private var prefs: SharedPreferences? = null
    private val keys = LinkedHashMap<String, Key<*>>()

    // Theme & appearance
    val themeMode: Key<Int> = register("theme_mode", 0) // 0 system, 1 light, 2 dark
    val dynamicColor: Key<Boolean> = register("dynamic_color", true)
    val seedColor: Key<Int> = register("seed_color", 0xFF5B6BC0.toInt()) // Calm periwinkle indigo
    val ancAuraTint: Key<Boolean> = register("anc_aura_tint", true)
    val hapticFeedbackEnabled: Key<Boolean> = register("haptic_feedback_enabled", true)

    // Notifications
    val liveNotificationEnabled: Key<Boolean> = register("live_notification_enabled", true)
    val liveNotificationActions: Key<Boolean> = register("live_notification_actions", true)
    val lowBatteryAlertEnabled: Key<Boolean> = register("low_battery_alert_enabled", true)
    val lowBatteryThreshold: Key<Int> = register("low_battery_threshold", 15)
    val silentStandbyMonitor: Key<Boolean> = register("silent_standby_monitor", false)

    // Auto-EQ
    val autoEqEnabled: Key<Boolean> = register("auto_eq_enabled", true)
    val autoEqBypassed: Key<Boolean> = register("auto_eq_bypassed", false)
    val autoEqAutoMatch: Key<Boolean> = register("auto_eq_auto_match", true)
    val autoEqProMode: Key<Boolean> = register("auto_eq_pro_mode", false)
    val autoEqSelectedProfileId: Key<String> = register("auto_eq_profile_id", "pro2_jm1_tilt")
    val autoEqIntensityPercent: Key<Int> = register("auto_eq_intensity", 100)
    val autoEqEngineMode: Key<String> = register("auto_eq_engine_mode", "GLOBAL") // GLOBAL | SESSION
    val autoEqCustomProfilesJson: Key<String> = register("auto_eq_custom_profiles_json", "[]")

    // Conversational Awareness & automation
    val caPauseMusic: Key<Boolean> = register("ca_pause_music", false)
    val caDuckMusic: Key<Boolean> = register("ca_duck_music", false)
    val caRelativeVolume: Key<Boolean> = register("ca_relative_volume", true)
    val caTargetVolumePercent: Key<Int> = register("ca_target_volume_percent", 43)
    val qsClickBehavior: Key<String> = register("qs_click_behavior", "cycle") // cycle | sheet
    val headGestureSoundFeedback: Key<Boolean> = register("head_gesture_sound_feedback", true)

    // Device & onboarding
    val onboardingCompleted: Key<Boolean> = register("onboarding_completed", false)
    val autoConnectEnabled: Key<Boolean> = register("auto_connect_enabled", true)
    val earDetectionAutoPlayPause: Key<Boolean> = register("ear_detection_play_pause", true)
    val resumeSingleEar: Key<Boolean> = register("resume_single_ear", false)
    val headGesturesEnabled: Key<Boolean> = register("head_gestures_enabled", true)
    val allowOffListeningMode: Key<Boolean> = register("allow_off_listening_mode", true)
    val allowOffByAddress: Key<String> = register("allow_off_by_address", "")
    val lastDeviceName: Key<String> = register("last_device_name", "")
    val lastDeviceAddress: Key<String> = register("last_device_address", "")
    val lastDeviceModel: Key<String> = register("last_device_model", "")
    val deviceModelsByAddress: Key<String> = register("device_models_by_address", "")
    val deviceNamesByAddress: Key<String> = register("device_names_by_address", "")
    val stereoModesByAddress: Key<String> = register("stereo_modes_by_address", "")
    val widgetMobileBatteryEnabled: Key<Boolean> = register("widget_mobile_battery", false)

    // Diagnostics
    val diagnosticsLoggingEnabled: Key<Boolean> = register("diagnostics_logging_enabled", BuildConfig.DEBUG)
    val previewDemoModelId: Key<String> = register("preview_demo_model_id", "airpods_pro_3")

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences("podspaw_settings", Context.MODE_PRIVATE)
        prefs = sp
        keys.values.forEach { loadInto(sp, it) }
        // Old versions saved a single choice. Limit this display fallback to the last device
        // and mark the migration complete even if no previous address was saved.
        migrateAllowOff(
            lastDeviceAddress.value, allowOffListeningMode.value.takeIf { sp.contains(allowOffListeningMode.name) },
            hasHistory = sp.contains(allowOffByAddress.name),
        )?.let { migrated ->
            allowOffByAddress.flow.value = migrated
            sp.edit { putString(allowOffByAddress.name, migrated) }
        }
    }

    /** Null skips the write. An empty history records that the legacy choice had no owner. */
    internal fun migrateAllowOff(address: String?, legacy: Boolean?, hasHistory: Boolean): String? =
        if (hasHistory || legacy == null) null else DeviceValueCache.upsert("", address, legacy.toString())

    @Synchronized
    internal fun setPreferencesForTest(sp: SharedPreferences?) {
        prefs = sp
    }

    @Suppress("UNCHECKED_CAST")
    @Synchronized
    fun <T> register(name: String, default: T): Key<T> {
        keys[name]?.let { return it as Key<T> }
        val key = Key(name, default, MutableStateFlow(default))
        keys[name] = key
        prefs?.let { loadInto(it, key) }
        return key
    }

    fun <T> set(key: Key<T>, value: T) {
        if (key.flow.value == value) return
        key.flow.value = value
        val editor = prefs?.edit() ?: return
        when (value) {
            is Boolean -> editor.putBoolean(key.name, value)
            is Int -> editor.putInt(key.name, value)
            is Long -> editor.putLong(key.name, value)
            is Float -> editor.putFloat(key.name, value)
            is String -> editor.putString(key.name, value)
            else -> throw IllegalArgumentException("Unsupported setting type: ${value?.let { it::class }}")
        }
        editor.apply()
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> loadInto(sp: SharedPreferences, key: Key<T>) {
        if (!sp.contains(key.name)) return
        val loaded: Any? = when (key.default) {
            is Boolean -> sp.getBoolean(key.name, key.default)
            is Int -> sp.getInt(key.name, key.default)
            is Long -> sp.getLong(key.name, key.default)
            is Float -> sp.getFloat(key.name, key.default)
            is String -> sp.getString(key.name, key.default) ?: key.default
            else -> key.default
        }
        if (loaded != null) {
            key.flow.value = loaded as T
        }
    }
}
