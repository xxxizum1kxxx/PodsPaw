package com.podspaw.protocol

/**
 * Describes the source of the displayed model, independently of whether a
 * particular scan or socket belongs to this device. Never authorizes a link.
 */
enum class ModelEvidence {
    DISPLAY, ADVERTISEMENT, PAIRING, DIRECT, UNRECOGNIZED, CONFLICT;

    internal val allowsTiming: Boolean get() = this == PAIRING || this == DIRECT
}

/** Keep this separate from the persistent, display-only model cache. */
internal class PairingModels {
    private val known = linkedMapOf<String, AirPodsModelSpec>()

    fun lookup(address: String?): AirPodsModelSpec? = known[address?.uppercase()]

    fun record(address: String, model: AirPodsModelSpec?) {
        if (address.isBlank()) return
        val key = address.uppercase()
        known.remove(key)
        if (model == null) return
        if (known.size >= 16) known.remove(known.keys.first())
        known[key] = model
    }

    fun clear() = known.clear()
}

/** A model number can identify either side, or the case, of the same product. */
internal fun conflictingReports(first: String?, second: String?): Boolean {
    val a = AirPodsModels.findByModelNumber(first) ?: return false
    val b = AirPodsModels.findByModelNumber(second) ?: return false
    return a.id != b.id
}

internal fun advertisedModel(name: String): AirPodsModelSpec? = when (name) {
    "AirPods Pro 2" -> AirPodsModels.AirPodsPro2Lightning
    "AirPods Max" -> AirPodsModels.AirPodsMax
    else -> AirPodsModels.all.firstOrNull { it.name == name }
}
