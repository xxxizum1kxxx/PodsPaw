package com.podspaw.service

import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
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
                PodsService.startIfNeeded(context, fromBackground = true)
            }
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                val device = extractBluetoothDevice(intent) ?: return
                if (BluetoothAacpClient.isAirPodsDevice(device)) {
                    PodsService.startForDevice(context, device, fromBackground = true)
                }
            }
            BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
            -> {
                val state = intent.getIntExtra(
                    BluetoothProfile.EXTRA_STATE,
                    BluetoothProfile.STATE_DISCONNECTED,
                )
                // startForDevice treats this as an established link. CONNECTING
                // can still be waiting for the first radio response.
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    val device = extractBluetoothDevice(intent) ?: return
                    if (BluetoothAacpClient.isAirPodsDevice(device)) {
                        PodsService.startForDevice(context, device, fromBackground = true)
                    }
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
