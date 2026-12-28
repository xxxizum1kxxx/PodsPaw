package com.podspaw.protocol

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothProfile
import java.util.Locale
import java.util.UUID

data class BluetoothDeviceCandidate(
    val address: String,
    val name: String?,
    val uuids: Collection<UUID>?,
)

/**
 * Pure-Kotlin event coordinator for Bluetooth connection/disconnection/adapter-state events.
 * Keeps AirPods filtering, audio-profile gating (A2DP/HFP), auto-connect gating, and disconnect
 * scoping cleanly separated from Android framework IPC so every transition is unit-testable.
 */
class BluetoothEventCoordinator(
    private val isAutoConnectEnabled: () -> Boolean,
    private val isAirPodsCandidate: (name: String?, uuids: Collection<UUID>?) -> Boolean =
        BluetoothAacpClient::isAirPodsCandidate,
    private val onConnectDevice: (address: String) -> Unit,
    private val onSilentProbeDevice: (address: String) -> Unit = {},
    private val onDisconnectDevice: (address: String?) -> Unit,
    private val onQueryActiveProfiles: () -> Unit,
    private val onProfilesChanged: ((String, Set<Int>) -> Unit)? = null,
) {
    private val connectedProfilesByAddress = HashMap<String, MutableSet<Int>>()

    private fun normalize(address: String): String = address.trim().uppercase(Locale.US)

    /**
     * When Apple H2 AirPods are also paired to an iCloud device, opening the case or wearing them
     * establishes BR/EDR ACL to Android without initiating A2DP. Run a silent background AACP
     * probe (without changing UI state) so putting a bud in-ear triggers `BluetoothA2dp.connect`,
     * while closed-case housekeeping ACL wakes stay completely invisible.
     */
    fun onAclConnected(candidate: BluetoothDeviceCandidate): Boolean {
        if (!isAutoConnectEnabled()) return false
        if (!isAirPodsCandidate(candidate.name, candidate.uuids)) return false
        val norm = normalize(candidate.address)
        if (connectedProfilesByAddress[norm].isNullOrEmpty()) {
            onSilentProbeDevice(candidate.address)
            onQueryActiveProfiles()
        } else {
            onConnectDevice(candidate.address)
        }
        return true
    }

    fun onAudioProfileConnectionStateChanged(
        profile: Int,
        state: Int,
        candidate: BluetoothDeviceCandidate,
        connectedAddress: String? = null,
        activeAttemptAddress: String? = null,
    ): Boolean {
        val norm = normalize(candidate.address)
        return when (state) {
            BluetoothProfile.STATE_CONNECTED -> {
                if (!isAutoConnectEnabled()) return false
                if (!isAirPodsCandidate(candidate.name, candidate.uuids)) return false
                connectedProfilesByAddress.getOrPut(norm) { mutableSetOf() }.add(profile)
                onProfilesChanged?.invoke(candidate.address, connectedProfilesByAddress[norm].orEmpty().toSet())
                onConnectDevice(candidate.address)
                true
            }
            BluetoothProfile.STATE_DISCONNECTED -> {
                val profiles = connectedProfilesByAddress[norm]
                profiles?.remove(profile)
                if (profiles != null && profiles.isEmpty()) {
                    connectedProfilesByAddress.remove(norm)
                }
                if (onProfilesChanged != null) {
                    onProfilesChanged.invoke(candidate.address, profiles.orEmpty().toSet())
                    return true
                }
                if (connectedProfilesByAddress[norm].isNullOrEmpty()) {
                    val matchesConnected = connectedAddress != null &&
                        norm == normalize(connectedAddress)
                    val matchesAttempt = activeAttemptAddress != null &&
                        norm == normalize(activeAttemptAddress)
                    if (matchesConnected || matchesAttempt) {
                        onDisconnectDevice(candidate.address)
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            }
            else -> false
        }
    }

    /** A successful profile query can repair a missed disconnect broadcast. */
    fun onProfileAbsent(address: String, profile: Int) {
        val key = normalize(address)
        val profiles = connectedProfilesByAddress[key] ?: return
        if (!profiles.remove(profile)) return
        if (profiles.isEmpty()) connectedProfilesByAddress.remove(key)
        onProfilesChanged?.invoke(address, profiles.toSet())
    }

    fun onAclDisconnected(
        deviceAddress: String?,
        connectedAddress: String?,
        activeAttemptAddress: String?,
    ): Boolean {
        if (deviceAddress != null) {
            val norm = normalize(deviceAddress)
            connectedProfilesByAddress.remove(norm)
            val matchesConnected = connectedAddress != null &&
                norm == normalize(connectedAddress)
            val matchesAttempt = activeAttemptAddress != null &&
                norm == normalize(activeAttemptAddress)
            if (!matchesConnected && !matchesAttempt) {
                return false
            }
        } else {
            connectedProfilesByAddress.clear()
            if (connectedAddress == null && activeAttemptAddress == null) {
                return false
            }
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
                connectedProfilesByAddress.clear()
                onDisconnectDevice(null)
            }
        }
    }

    fun onProfileConnectedDevices(
        candidates: List<BluetoothDeviceCandidate>,
        profile: Int = BluetoothProfile.A2DP,
    ): Boolean {
        if (!isAutoConnectEnabled()) return false
        val match = candidates.firstOrNull { isAirPodsCandidate(it.name, it.uuids) } ?: return false
        connectedProfilesByAddress.getOrPut(normalize(match.address)) { mutableSetOf() }.add(profile)
        onProfilesChanged?.invoke(match.address, connectedProfilesByAddress[normalize(match.address)].orEmpty().toSet())
        onConnectDevice(match.address)
        return true
    }
}
