package com.podspaw.service

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.podspaw.core.settings.AppSettings
import com.podspaw.protocol.BluetoothAacpClient

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        AppSettings.init(context)
        if (!AppSettings.autoConnectEnabled.value ||
            !AppSettings.onboardingCompleted.value ||
            !PodsService.hasBluetoothPermissions(context)
        ) {
            return
        }

        when (action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            -> {
                PodsService.startIfNeeded(context)
            }
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                val device = extractBluetoothDevice(intent) ?: return
                if (BluetoothAacpClient.isAirPodsDevice(device)) {
                    PodsService.startForDevice(context, device)
                }
            }
        }
    }

    private fun extractBluetoothDevice(intent: Intent): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }
}
