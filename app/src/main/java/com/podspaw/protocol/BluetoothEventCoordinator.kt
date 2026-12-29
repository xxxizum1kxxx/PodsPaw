package com.podspaw.protocol

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import java.util.Locale
import java.util.UUID

data class BluetoothDeviceCandidate(
    val address: String,
    val name: String?,
    val uuids: Collection<UUID>?,
    val confirmedPairing: Boolean = false,
)

/** Only Android 12/12L lack a transport field. Newer malformed events are not classic links. */
internal fun isClassicAcl(transport: Int?): Boolean =
    transport == null || transport == BluetoothDevice.TRANSPORT_BREDR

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
    private val mayRefreshExistingLink: (String) -> Boolean = { true },
) {
    private val connectedProfilesByAddress = HashMap<String, MutableSet<Int>>()

    private fun normalize(address: String): String = address.trim().uppercase(Locale.US)

    private fun accepts(candidate: BluetoothDeviceCandidate): Boolean =
        candidate.address.isNotBlank() &&
            (candidate.confirmedPairing || isAirPodsCandidate(candidate.name, candidate.uuids))

    fun forget(address: String) {
        connectedProfilesByAddress.remove(normalize(address))
    }

    /**
     * When Apple H2 AirPods are also paired to an iCloud device, opening the case or wearing them
     * establishes BR/EDR ACL to Android without initiating A2DP. Run a silent background AACP
     * probe (without changing UI state) so putting a bud in-ear triggers `BluetoothA2dp.connect`,
     * while closed-case housekeeping ACL wakes stay completely invisible.
     */
    fun onAclConnected(candidate: BluetoothDeviceCandidate): Boolean {
        if (!isAutoConnectEnabled()) return false
        if (!accepts(candidate)) return false
        val norm = normalize(candidate.address)
        if (connectedProfilesByAddress[norm].isNullOrEmpty()) {
            onSilentProbeDevice(candidate.address)
            onQueryActiveProfiles()
        } else if (mayRefreshExistingLink(candidate.address)) {
            // The manifest receiver can forward a profile event already seen by the service.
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
        if (profile != BluetoothProfile.A2DP && profile != BluetoothProfile.HEADSET) return false
        if (candidate.address.isBlank()) return false
        val norm = normalize(candidate.address)
        return when (state) {
            BluetoothProfile.STATE_CONNECTED -> {
                val automatic = isAutoConnectEnabled()
                val activeReader = norm.equals(activeAttemptAddress, true) && norm.equals(connectedAddress, true)
                if (!automatic && (!activeReader || onProfilesChanged == null)) return false
                if (!accepts(candidate)) return false
                val profiles = connectedProfilesByAddress.getOrPut(norm) { mutableSetOf() }
                val added = profiles.add(profile)
                onProfilesChanged?.invoke(candidate.address, profiles.toSet())
                if (automatic && (added || mayRefreshExistingLink(candidate.address))) {
                    onConnectDevice(candidate.address)
                }
                true
            }
            BluetoothProfile.STATE_DISCONNECTED -> {
                val profiles = connectedProfilesByAddress[norm]
                if (profiles == null && !norm.equals(connectedAddress, true) &&
                    !norm.equals(activeAttemptAddress, true)
                ) return false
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
        if (deviceAddress.isNullOrBlank()) return false
        val norm = normalize(deviceAddress)
        connectedProfilesByAddress.remove(norm)
        val matchesConnected = connectedAddress != null && norm == normalize(connectedAddress)
        val matchesAttempt = activeAttemptAddress != null && norm == normalize(activeAttemptAddress)
        if (!matchesConnected && !matchesAttempt) return false
        onDisconnectDevice(deviceAddress)
        // A second pair can establish music before the old classic link disappears.
        // Its earlier broadcast could not replace the active target. Confirm it once now.
        if (isAutoConnectEnabled() && connectedProfilesByAddress.values.any { BluetoothProfile.A2DP in it }) {
            onQueryActiveProfiles()
        }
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
        onSelected: (String) -> Unit = onConnectDevice,
    ): Boolean {
        if (!isAutoConnectEnabled()) return false
        if (profile != BluetoothProfile.A2DP && profile != BluetoothProfile.HEADSET) return false
        val match = candidates.filter(::accepts).distinctBy { normalize(it.address) }.singleOrNull() ?: return false
        connectedProfilesByAddress.getOrPut(normalize(match.address)) { mutableSetOf() }.add(profile)
        onProfilesChanged?.invoke(match.address, connectedProfilesByAddress[normalize(match.address)].orEmpty().toSet())
        onSelected(match.address)
        return true
    }
}
