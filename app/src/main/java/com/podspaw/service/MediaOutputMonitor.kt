package com.podspaw.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRoute2Info
import android.media.MediaRouter
import android.media.MediaRouter2
import android.media.RouteDiscoveryPreference
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import com.podspaw.data.DiagnosticsLog

internal data class MediaOutput(val type: Int, val address: String?) {
    private val bluetooth: Boolean get() = type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
        type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER

    companion object {
        /** The stream may be mirrored to unrelated devices. Neither a label nor a route ID proves ownership. */
        fun matches(target: String?, outputs: List<MediaOutput>, legacyBluetoothSelected: Boolean? = null): Boolean {
            if (target.isNullOrBlank() || target == "02:00:00:00:00:00" || target == "00:00:00:00:00:00") return false
            val selected = when (legacyBluetoothSelected) {
                // Android 12 reports available outputs, including the unused built-in speaker.
                true -> outputs.singleOrNull { it.bluetooth }?.takeIf { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
                false -> return false
                null -> outputs.singleOrNull()?.takeIf { it.bluetooth }
            } ?: return false
            return target.equals(selected.address, ignoreCase = true)
        }
    }
}

/** Main thread only. Passive route signals invalidate a query, never select a device or start playback. */
internal class MediaOutputMonitor(
    private val context: Context,
    private val audio: AudioManager,
    private val onChange: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val media = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()
    private var watching = false
    private var pending = false
    private val refresh = Runnable {
        pending = false
        if (watching) onChange()
    }

    fun invalidate() {
        if (!watching || pending) return
        pending = handler.post(refresh)
    }

    /** Also run immediately before each media key or volume step, even if a callback was lost. */
    fun selected(address: String?): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val routed = audio.getAudioDevicesForAttributes(media)
            MediaOutput.matches(address, routed.map { MediaOutput(it.type, it.address) })
        } else {
            val route = context.getSystemService(MediaRouter::class.java)?.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO)
            val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            MediaOutput.matches(address, outputs.map { MediaOutput(it.type, it.address) },
                legacyBluetoothSelected = route?.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH)
        }
    }.getOrDefault(false)

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = invalidate()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = invalidate()
    }
    private val legacy = object : MediaRouter.SimpleCallback() {
        override fun onRouteSelected(router: MediaRouter, type: Int, info: MediaRouter.RouteInfo) = invalidate()
        override fun onRouteUnselected(router: MediaRouter, type: Int, info: MediaRouter.RouteInfo) = invalidate()
        override fun onRouteChanged(router: MediaRouter, info: MediaRouter.RouteInfo) = invalidate()
    }
    private val controllers = object : MediaRouter2.ControllerCallback() {
        override fun onControllerUpdated(controller: MediaRouter2.RoutingController) = invalidate()
    }
    @Suppress("OVERRIDE_DEPRECATION")
    private val routes = object : MediaRouter2.RouteCallback() {
        override fun onRoutesAdded(routes: List<MediaRoute2Info>) = invalidate()
        override fun onRoutesRemoved(routes: List<MediaRoute2Info>) = invalidate()
        override fun onRoutesChanged(routes: List<MediaRoute2Info>) = invalidate()
        @RequiresApi(34)
        override fun onRoutesUpdated(routes: List<MediaRoute2Info>) = invalidate()
    }

    private val detach = mutableListOf<() -> Unit>()
    private fun observe(register: () -> Unit, unregister: () -> Unit) {
        runCatching { register() }.onSuccess { detach += unregister }.onFailure {
            DiagnosticsLog.log("Media", "Route observer unavailable: ${it.javaClass.simpleName}")
        }
    }

    fun watch(enabled: Boolean) {
        if (enabled == watching) return
        watching = enabled
        if (!enabled) {
            handler.removeCallbacks(refresh)
            pending = false
            detach.forEach { runCatching(it) }
            detach.clear()
            return
        }
        observe({ audio.registerAudioDeviceCallback(devices, handler) }) { audio.unregisterAudioDeviceCallback(devices) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val router = runCatching { MediaRouter2.getInstance(context) }.getOrNull() ?: return
            observe({
                val preference = RouteDiscoveryPreference.Builder(listOf(MediaRoute2Info.FEATURE_LIVE_AUDIO), false).build()
                router.registerRouteCallback(context.mainExecutor, routes, preference)
            }) { router.unregisterRouteCallback(routes) }
            observe({ router.registerControllerCallback(context.mainExecutor, controllers) }) {
                router.unregisterControllerCallback(controllers)
            }
        } else {
            val router = context.getSystemService(MediaRouter::class.java) ?: return
            observe({ router.addCallback(MediaRouter.ROUTE_TYPE_LIVE_AUDIO, legacy) }) { router.removeCallback(legacy) }
        }
    }
}
