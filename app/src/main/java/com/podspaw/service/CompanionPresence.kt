package com.podspaw.service

import android.companion.DevicePresenceEvent
import android.os.Build
import androidx.annotation.RequiresApi

/** A system association can outlive the pairing. The caller must recheck bonding before use. */
internal data class CompanionTarget(val id: Int?, val address: String)

internal enum class PresenceWake { OBSERVE, CHECK_LINK }

internal object CompanionPresence {
    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    fun wake(event: Int): PresenceWake? = when (event) {
        DevicePresenceEvent.EVENT_BLE_APPEARED -> PresenceWake.OBSERVE
        DevicePresenceEvent.EVENT_BT_CONNECTED -> PresenceWake.CHECK_LINK
        // Loss of proximity alone must never close a healthy reader or a music connection.
        else -> null
    }

    fun target(
        records: List<CompanionTarget>,
        id: Int?,
        address: String?,
    ): CompanionTarget? {
        if (id != null && id <= 0 || id == null && address.isNullOrBlank()) return null
        if (address != null && address.isBlank()) return null
        return records.singleOrNull {
            it.address.isNotBlank() && (id == null || it.id == id) &&
                (address == null || it.address.equals(address.trim(), true))
        }
    }

    fun observationTargets(
        records: List<CompanionTarget>,
        preferred: String?,
        enabled: Boolean,
    ): List<CompanionTarget> {
        if (!enabled) return records // stop observations without removing any association
        if (preferred.isNullOrBlank()) return listOfNotNull(records.singleOrNull())
        return listOfNotNull(target(records, null, preferred))
    }
}
