package com.podspaw.service

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.CompanionDeviceService
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import java.util.Locale
import java.util.regex.Pattern

/**
 * Official Android 12+ (`minSdk = 31`) Companion Device Service.
 * Mirrors Google Pixel Buds (`maestro.companion`):
 * 1. Android System automatically wakes and binds this service whenever associated AirPods
 *    appear in range or establish a Bluetooth link, even after PodsPaw is swiped away or rebooted.
 * 2. Grants the official `ALLOW_FGS_START_REASON_COMPANION_DEVICE` exemption so [PodsService]
 *    can start cleanly from the background.
 * 3. Satisfies `AdapterServiceBinder.connectAllEnabledProfiles` (`enforceCdmAssociationIfNotBluetoothPrivileged`)
 *    so PodsPaw can connect A2DP + HFP simultaneously without Android's 6-second PhonePolicy delay.
 */
class PodsCompanionService : CompanionDeviceService() {

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onDeviceAppeared(address: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
        handleDeviceAppeared(address)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        handleDeviceAppeared(associationInfo.deviceMacAddress?.toString())
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onDeviceDisappeared(address: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
        DiagnosticsLog.log("Companion", "Associated AirPods disappeared ($address)")
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun onDeviceDisappeared(associationInfo: AssociationInfo) {
        DiagnosticsLog.log("Companion", "Associated AirPods disappeared (${associationInfo.deviceMacAddress})")
    }

    @SuppressLint("MissingPermission")
    private fun handleDeviceAppeared(rawAddress: String?) {
        val address = rawAddress?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotEmpty() } ?: return
        AppSettings.init(applicationContext)
        if (!AppSettings.autoConnectEnabled.value ||
            !AppSettings.onboardingCompleted.value ||
            !PodsService.hasBluetoothPermissions(applicationContext)
        ) {
            return
        }
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
        if (!adapter.isEnabled) return
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull() ?: return
        DiagnosticsLog.log("Companion", "System woke PodsPaw for AirPods ($address); starting PodsService")
        PodsService.startForDevice(applicationContext, device, fromBackground = true)
    }
}

/**
 * API-guarded wrapper for Android [CompanionDeviceManager] association and presence observation.
 */
object CompanionDeviceBridge {
    fun isSupported(context: Context): Boolean {
        val hasFeature = runCatching {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)
        }.getOrDefault(false)
        if (!hasFeature) return false
        return runCatching { context.getSystemService(CompanionDeviceManager::class.java) != null }
            .getOrDefault(false)
    }

    fun associatedAddresses(context: Context): Set<String> {
        if (!isSupported(context)) return emptySet()
        val cdm = runCatching { context.getSystemService(CompanionDeviceManager::class.java) }.getOrNull()
            ?: return emptySet()
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                cdm.myAssociations
                    .mapNotNull { it.deviceMacAddress?.toString()?.uppercase(Locale.US) }
                    .toSet()
            } else {
                @Suppress("DEPRECATION")
                cdm.associations.map { it.uppercase(Locale.US) }.toSet()
            }
        }.getOrDefault(emptySet())
    }

    fun isAssociated(context: Context, macAddress: String?): Boolean {
        val all = associatedAddresses(context)
        if (all.isEmpty()) return false
        val target = macAddress?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotEmpty() }
            ?: return true
        return target in all
    }

    fun ensureObservingPresence(context: Context, macAddress: String? = null) {
        if (!isSupported(context)) return
        val cdm = runCatching { context.getSystemService(CompanionDeviceManager::class.java) }.getOrNull()
            ?: return
        val targets = buildSet {
            val all = associatedAddresses(context)
            val preferred = macAddress?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotEmpty() }
            if (preferred != null && preferred in all) {
                add(preferred)
            } else {
                addAll(all)
            }
        }
        for (mac in targets) {
            runCatching {
                @Suppress("DEPRECATION")
                cdm.startObservingDevicePresence(mac)
                DiagnosticsLog.log("Companion", "Observing system device presence for $mac")
            }.onFailure { t ->
                DiagnosticsLog.log("Companion", "startObservingDevicePresence($mac) skipped: ${t.message}")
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
                            val mac = associationInfo.deviceMacAddress?.toString() ?: normalizedMac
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
            DiagnosticsLog.log("Companion", "CDM associate failed: ${t.message}")
            onError(t.message ?: "Association failed")
        }
    }
}
