package com.podspaw.service

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.companion.ObservingDevicePresenceRequest
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.PodsRepository
import java.util.Locale
import java.util.regex.Pattern

/** System wake-ups provide presence hints, never a connection or permission to take audio. */
class PodsCompanionService : CompanionDeviceService() {
    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        val wake = CompanionPresence.wake(event.event) ?: return
        handlePresence(event.associationId, null, wake)
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onDeviceAppeared(address: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
        handlePresence(null, address, PresenceWake.OBSERVE)
    }

    // Required by the Android 12 service contract. Only actual link events can retire a session.
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onDeviceDisappeared(address: String) = Unit

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) return
        val address = associationInfo.deviceMacAddress?.toString() ?: return
        handlePresence(associationInfo.id, address, PresenceWake.OBSERVE)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onDeviceDisappeared(associationInfo: AssociationInfo) = Unit

    @SuppressLint("MissingPermission")
    private fun handlePresence(id: Int?, rawAddress: String?, wake: PresenceWake) {
        AppSettings.init(applicationContext)
        if (!AppSettings.autoConnectEnabled.value || !AppSettings.onboardingCompleted.value ||
            !PodsService.hasBluetoothPermissions(this) || PodsRepository.state.value.previewDemoMode
        ) return
        val target = CompanionPresence.target(CompanionDeviceBridge.records(this), id, rawAddress) ?: return
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
        if (!adapter.isEnabled) return
        val device = runCatching { adapter.getRemoteDevice(target.address) }.getOrNull() ?: return
        if (!device.stillPaired()) return
        DiagnosticsLog.log("Companion", "System presence check=$wake")
        when (wake) {
            PresenceWake.OBSERVE -> PodsService.startIfNeeded(this, fromBackground = true)
            PresenceWake.CHECK_LINK -> PodsService.startForDevice(this, device, fromBackground = true)
        }
    }
}

object CompanionDeviceBridge {
    private fun manager(context: Context): CompanionDeviceManager? = runCatching {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)) null
        else context.getSystemService(CompanionDeviceManager::class.java)
    }.getOrNull()

    fun isSupported(context: Context): Boolean = manager(context) != null

    internal fun records(context: Context): List<CompanionTarget> =
        manager(context)?.let(::records).orEmpty()

    private fun records(cdm: CompanionDeviceManager): List<CompanionTarget> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            cdm.myAssociations.mapNotNull {
                val mac = it.deviceMacAddress?.toString() ?: return@mapNotNull null
                CompanionTarget(it.id, mac.uppercase(Locale.US))
            }
        } else {
            @Suppress("DEPRECATION")
            cdm.associations.map { CompanionTarget(null, it.uppercase(Locale.US)) }
        }.distinct()
    }.getOrDefault(emptyList())

    fun isAssociated(context: Context, macAddress: String?): Boolean =
        !macAddress.isNullOrBlank() && CompanionPresence.target(records(context), null, macAddress) != null

    fun ensureObservingPresence(
        context: Context,
        macAddress: String?,
        enabled: Boolean = AppSettings.autoConnectEnabled.value,
    ) {
        val cdm = manager(context) ?: return
        val targets = CompanionPresence.observationTargets(records(cdm), macAddress, enabled)
        for (target in targets) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                    val request = ObservingDevicePresenceRequest.Builder()
                        .setAssociationId(target.id ?: return@runCatching)
                        .build()
                    if (enabled) cdm.startObservingDevicePresence(request)
                    else cdm.stopObservingDevicePresence(request)
                } else {
                    @Suppress("DEPRECATION")
                    if (enabled) cdm.startObservingDevicePresence(target.address)
                    else cdm.stopObservingDevicePresence(target.address)
                }
                DiagnosticsLog.log("Companion", "Presence observation enabled=$enabled")
            }.onFailure { t ->
                DiagnosticsLog.log("Companion", "Presence update skipped: ${t.javaClass.simpleName}")
            }
        }
    }

    fun requestAssociation(
        context: Context,
        macAddress: String?,
        onIntentSenderReady: (IntentSender) -> Unit,
        onAlreadyAssociated: () -> Unit,
        onError: (String) -> Unit,
    ) {
        if (!isSupported(context)) {
            onError("CompanionDeviceManager not supported")
            return
        }
        val normalizedMac = macAddress?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotEmpty() }
        if (normalizedMac != null && isAssociated(context, normalizedMac)) {
            ensureObservingPresence(context, normalizedMac)
            onAlreadyAssociated()
            return
        }
        val cdm = runCatching { context.getSystemService(CompanionDeviceManager::class.java) }.getOrNull()
        if (cdm == null) {
            onError("CompanionDeviceManager unavailable")
            return
        }

        val filterBuilder = BluetoothDeviceFilter.Builder()
        if (normalizedMac != null) {
            filterBuilder.setAddress(normalizedMac)
        } else {
            filterBuilder.setNamePattern(Pattern.compile(".*AirPods.*", Pattern.CASE_INSENSITIVE))
        }
        val request = AssociationRequest.Builder()
            .addDeviceFilter(filterBuilder.build())
            .setSingleDevice(normalizedMac != null)
            .build()

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                cdm.associate(
                    request,
                    ContextCompat.getMainExecutor(context),
                    object : CompanionDeviceManager.Callback() {
                        override fun onAssociationPending(intentSender: IntentSender) {
                            onIntentSenderReady(intentSender)
                        }

                        override fun onAssociationCreated(associationInfo: AssociationInfo) {
                            val mac = associationInfo.deviceMacAddress?.toString()
                            if (mac == null || normalizedMac != null && !normalizedMac.equals(mac, true)) {
                                onError("Companion association did not match this device")
                                return
                            }
                            ensureObservingPresence(context, mac)
                            onAlreadyAssociated()
                        }

                        override fun onFailure(error: CharSequence?) {
                            onError(error?.toString().orEmpty().ifBlank { "Association failed" })
                        }
                    },
                )
            } else {
                @Suppress("DEPRECATION")
                cdm.associate(
                    request,
                    object : CompanionDeviceManager.Callback() {
                        @Suppress("OVERRIDE_DEPRECATION")
                        override fun onDeviceFound(chooserLauncher: IntentSender) {
                            onIntentSenderReady(chooserLauncher)
                        }

                        override fun onFailure(error: CharSequence?) {
                            onError(error?.toString().orEmpty().ifBlank { "Association failed" })
                        }
                    },
                    null,
                )
            }
        }.onFailure { t ->
            DiagnosticsLog.log("Companion", "CDM associate failed: ${t.javaClass.simpleName}")
            onError(t.message ?: "Association failed")
        }
    }
}
