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

/** The first recognized product anchors one reader. An unknown number cannot erase that history. */
internal class ReaderModels {
    private var first: AirPodsModelSpec? = null
    var conflict = false
        private set

    fun observe(number: String?): AirPodsModelSpec? {
        val product = AirPodsModels.findByModelNumber(number) ?: return null
        val previous = first
        if (previous == null) first = product
        // Different model numbers may identify different parts of one product.
        else if (previous.id != product.id) conflict = true
        return product.takeUnless { conflict }
    }
}

internal fun advertisedModel(name: String): AirPodsModelSpec? = when (name) {
    "AirPods Pro 2" -> AirPodsModels.AirPodsPro2Lightning
    "AirPods Max" -> AirPodsModels.AirPodsMax
    else -> AirPodsModels.all.firstOrNull { it.name == name }
}
