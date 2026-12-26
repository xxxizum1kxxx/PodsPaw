package com.podspaw.protocol

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothProfile
import java.util.UUID

data class BluetoothDeviceCandidate(
    val address: String,
    val name: String?,
    val uuids: Collection<UUID>?,
)

/**
 * Pure-Kotlin event coordinator for Bluetooth connection/disconnection/adapter-state events.
 * Keeps AirPods filtering, auto-connect gating, and disconnect scoping cleanly separated from
 * Android framework IPC so every transition is directly unit-testable on the JVM.
 */
class BluetoothEventCoordinator(
    private val isAutoConnectEnabled: () -> Boolean,
    private val isAirPodsCandidate: (name: String?, uuids: Collection<UUID>?) -> Boolean =
        BluetoothAacpClient::isAirPodsCandidate,
    private val onConnectDevice: (address: String) -> Unit,
    private val onDisconnectDevice: (address: String?) -> Unit,
    private val onQueryActiveProfiles: () -> Unit,
) {
    fun onAclConnected(candidate: BluetoothDeviceCandidate): Boolean {
        if (!isAutoConnectEnabled()) return false
        if (!isAirPodsCandidate(candidate.name, candidate.uuids)) return false
        onConnectDevice(candidate.address)
        return true
    }

    fun onA2dpConnectionStateChanged(
        state: Int,
        candidate: BluetoothDeviceCandidate,
    ): Boolean {
        if (state != BluetoothProfile.STATE_CONNECTED) return false
        if (!isAutoConnectEnabled()) return false
        if (!isAirPodsCandidate(candidate.name, candidate.uuids)) return false
        onConnectDevice(candidate.address)
        return true
    }

    fun onAclDisconnected(
        deviceAddress: String?,
        connectedAddress: String?,
        activeAttemptAddress: String?,
    ): Boolean {
        if (deviceAddress != null) {
            val matchesConnected = connectedAddress != null &&
                deviceAddress.equals(connectedAddress, ignoreCase = true)
            val matchesAttempt = activeAttemptAddress != null &&
                deviceAddress.equals(activeAttemptAddress, ignoreCase = true)
            if (!matchesConnected && !matchesAttempt) {
                return false
            }
        } else if (connectedAddress == null && activeAttemptAddress == null) {
            return false
        }
        onDisconnectDevice(deviceAddress)
        return true
    }

    fun onAdapterStateChanged(state: Int) {
        when (state) {
            BluetoothAdapter.STATE_ON -> {
                if (isAutoConnectEnabled()) {
                    onQueryActiveProfiles()
                }
            }
            BluetoothAdapter.STATE_TURNING_OFF,
            BluetoothAdapter.STATE_OFF,
            -> {
                onDisconnectDevice(null)
            }
        }
    }

    fun onProfileConnectedDevices(candidates: List<BluetoothDeviceCandidate>): Boolean {
        if (!isAutoConnectEnabled()) return false
        val match = candidates.firstOrNull { isAirPodsCandidate(it.name, it.uuids) } ?: return false
        onConnectDevice(match.address)
        return true
    }
}
