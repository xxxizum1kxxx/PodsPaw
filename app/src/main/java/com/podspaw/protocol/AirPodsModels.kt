package com.podspaw.protocol

enum class AirPodsFormFactor {
    PRO_2,
    PRO_3,
    PRO_1,
    STANDARD,
    MAX,
}

enum class Capability {
    LISTENING_MODE,
    CONVERSATION_AWARENESS,
    STEM_CONFIG,
    HEAD_GESTURES,
    PPE,
    SLEEP_DETECTION,
    ADAPTIVE_AUDIO,
    ADAPTIVE_VOLUME,
    SWIPE_FOR_VOLUME,
}

data class AirPodsModelSpec(
    val id: String,
    val modelNumbers: List<String>,
    val name: String,
    val shortName: String,
    val formFactor: AirPodsFormFactor,
    val eqModelKey: String,
    val capabilities: Set<Capability>,
    /** Model-specific routing must opt in. Keep [eqModelKey] for legacy menus and saved edits. */
    val supportsAutomaticEq: Boolean = false,
)

object AirPodsModels {
    val AirPods1 = AirPodsModelSpec(
        id = "airpods_1",
        supportsAutomaticEq = true,
        modelNumbers = listOf("A1523", "A1722"),
        name = "AirPods 1",
        shortName = "AirPods 1",
        formFactor = AirPodsFormFactor.STANDARD,
        eqModelKey = "airpods_open",
        capabilities = emptySet(),
    )

    val AirPods2 = AirPodsModelSpec(
        id = "airpods_2",
        supportsAutomaticEq = true,
        modelNumbers = listOf("A2032", "A2031"),
        name = "AirPods 2",
        shortName = "AirPods 2",
        formFactor = AirPodsFormFactor.STANDARD,
        eqModelKey = "airpods_open",
        capabilities = emptySet(),
    )

    val AirPods3 = AirPodsModelSpec(
        id = "airpods_3",
        supportsAutomaticEq = true,
        modelNumbers = listOf("A2565", "A2564"),
        name = "AirPods 3",
        shortName = "AirPods 3",
        formFactor = AirPodsFormFactor.STANDARD,
        eqModelKey = "airpods_open",
        capabilities = setOf(Capability.HEAD_GESTURES),
    )

    val AirPods4 = AirPodsModelSpec(
        id = "airpods_4",
        supportsAutomaticEq = true,
        modelNumbers = listOf("A3053", "A3050", "A3054"),
        name = "AirPods 4",
        shortName = "AirPods 4",
        formFactor = AirPodsFormFactor.STANDARD,
        eqModelKey = "airpods_open",
        capabilities = setOf(
            Capability.HEAD_GESTURES,
            Capability.SLEEP_DETECTION,
            Capability.ADAPTIVE_VOLUME,
        ),
    )

    val AirPods4ANC = AirPodsModelSpec(
        id = "airpods_4_anc",
        supportsAutomaticEq = true,
        modelNumbers = listOf("A3056", "A3055", "A3057"),
        name = "AirPods 4 (ANC)",
        shortName = "AirPods 4 ANC",
        formFactor = AirPodsFormFactor.STANDARD,
        eqModelKey = "airpods_4_anc",
        capabilities = setOf(
            Capability.LISTENING_MODE,
            Capability.CONVERSATION_AWARENESS,
            Capability.HEAD_GESTURES,
            Capability.ADAPTIVE_AUDIO,
            Capability.SLEEP_DETECTION,
            Capability.ADAPTIVE_VOLUME,
            Capability.STEM_CONFIG,
        ),
    )

    val AirPods5 = AirPodsModelSpec(
        id = "airpods_5",
        modelNumbers = listOf("A3531", "A3532", "A3533"),
        name = "AirPods 5",
        shortName = "AirPods 5",
        formFactor = AirPodsFormFactor.STANDARD,
        eqModelKey = "airpods_4_anc",
        capabilities = setOf(
            Capability.LISTENING_MODE,
            Capability.CONVERSATION_AWARENESS,
            Capability.HEAD_GESTURES,
            Capability.ADAPTIVE_AUDIO,
            Capability.SLEEP_DETECTION,
            Capability.ADAPTIVE_VOLUME,
            Capability.STEM_CONFIG,
        ),
    )

    val AirPods5WCC = AirPodsModelSpec(
        id = "airpods_5_wcc",
        modelNumbers = listOf("A3439", "A3440", "A3441"),
        name = "AirPods 5 (Wireless Charging Case)",
        shortName = "AirPods 5 WCC",
        formFactor = AirPodsFormFactor.STANDARD,
        eqModelKey = "airpods_4_anc",
        capabilities = setOf(
            Capability.LISTENING_MODE,
            Capability.CONVERSATION_AWARENESS,
            Capability.HEAD_GESTURES,
            Capability.ADAPTIVE_AUDIO,
            Capability.SLEEP_DETECTION,
            Capability.ADAPTIVE_VOLUME,
            Capability.STEM_CONFIG,
            Capability.SWIPE_FOR_VOLUME,
        ),
    )

    val AirPodsPro1 = AirPodsModelSpec(
        id = "airpods_pro_1",
        supportsAutomaticEq = true,
        modelNumbers = listOf("A2084", "A2083"),
        name = "AirPods Pro 1",
        shortName = "AirPods Pro 1",
        formFactor = AirPodsFormFactor.PRO_1,
        eqModelKey = "airpods_pro_1",
        capabilities = setOf(Capability.LISTENING_MODE),
    )

    val AirPodsPro2Lightning = AirPodsModelSpec(
        id = "airpods_pro_2_lightning",
        supportsAutomaticEq = true,
        modelNumbers = listOf("A2931", "A2699", "A2698"),
        name = "AirPods Pro 2 (Lightning)",
        shortName = "AirPods Pro 2",
        formFactor = AirPodsFormFactor.PRO_2,
        eqModelKey = "airpods_pro_2",
        capabilities = setOf(
            Capability.LISTENING_MODE,
            Capability.CONVERSATION_AWARENESS,
            Capability.STEM_CONFIG,
            Capability.SLEEP_DETECTION,
            Capability.ADAPTIVE_AUDIO,
            Capability.ADAPTIVE_VOLUME,
            Capability.SWIPE_FOR_VOLUME,
            Capability.HEAD_GESTURES,
        ),
    )

    val AirPodsPro2USBC = AirPodsModelSpec(
        id = "airpods_pro_2_usbc",
        supportsAutomaticEq = true,
        modelNumbers = listOf("A3047", "A3048", "A3049"),
        name = "AirPods Pro 2 (USB-C)",
        shortName = "AirPods Pro 2",
        formFactor = AirPodsFormFactor.PRO_2,
        eqModelKey = "airpods_pro_2",
        capabilities = setOf(
            Capability.LISTENING_MODE,
            Capability.CONVERSATION_AWARENESS,
            Capability.STEM_CONFIG,
            Capability.SLEEP_DETECTION,
            Capability.ADAPTIVE_AUDIO,
            Capability.ADAPTIVE_VOLUME,
            Capability.SWIPE_FOR_VOLUME,
            Capability.HEAD_GESTURES,
        ),
    )

    val AirPodsPro3 = AirPodsModelSpec(
        id = "airpods_pro_3",
        supportsAutomaticEq = true,
        modelNumbers = listOf("A3063", "A3064", "A3065"),
        name = "AirPods Pro 3",
        shortName = "AirPods Pro 3",
        formFactor = AirPodsFormFactor.PRO_3,
        eqModelKey = "airpods_pro_3",
        capabilities = setOf(
            Capability.LISTENING_MODE,
            Capability.CONVERSATION_AWARENESS,
            Capability.HEAD_GESTURES,
            Capability.STEM_CONFIG,
            Capability.PPE,
            Capability.SLEEP_DETECTION,
            Capability.ADAPTIVE_AUDIO,
            Capability.ADAPTIVE_VOLUME,
            Capability.SWIPE_FOR_VOLUME,
        ),
    )

    val AirPodsMax = AirPodsModelSpec(
        id = "airpods_max",
        supportsAutomaticEq = true,
        modelNumbers = listOf("A2096"),
        name = "AirPods Max (Lightning)",
        shortName = "AirPods Max",
        formFactor = AirPodsFormFactor.MAX,
        eqModelKey = "airpods_max",
        capabilities = setOf(
            Capability.LISTENING_MODE,
            Capability.STEM_CONFIG,
        ),
    )

    val AirPodsMaxUSBC = AirPodsModelSpec(
        id = "airpods_max_usbc",
        modelNumbers = listOf("A3184"),
        name = "AirPods Max (USB-C)",
        shortName = "AirPods Max",
        formFactor = AirPodsFormFactor.MAX,
        eqModelKey = "airpods_max",
        capabilities = setOf(
            Capability.LISTENING_MODE,
            Capability.STEM_CONFIG,
        ),
    )

    // Identify the headset without claiming support for any additional firmware controls.
    val AirPodsMax2 = AirPodsMaxUSBC.copy(
        id = "airpods_max_2",
        modelNumbers = listOf("A3454"),
        name = "AirPods Max 2",
        shortName = "AirPods Max 2",
    )

    val all: List<AirPodsModelSpec> = listOf(
        AirPods1, AirPods2, AirPods3, AirPods4, AirPods4ANC, AirPods5, AirPods5WCC,
        AirPodsPro1, AirPodsPro2Lightning, AirPodsPro2USBC, AirPodsPro3, AirPodsMax, AirPodsMaxUSBC, AirPodsMax2,
    )

    fun findByModelNumber(modelNumber: String?): AirPodsModelSpec? {
        if (modelNumber.isNullOrBlank()) return null
        val trimmed = modelNumber.trim().uppercase()
        return all.find { trimmed in it.modelNumbers }
    }

    fun findById(id: String?): AirPodsModelSpec? {
        if (id.isNullOrBlank()) return null
        val trimmed = id.trim()
        return all.find { it.id == trimmed }
    }

    private val standardName = Regex("""airpods\s*([1-5])\b""")
    private val noiseCancellingName = Regex("""\banc\b|active noise cancellation""")
    private val proOne = Regex("""\bpro\s*1\b""")
    private val maxTwo = Regex("""\bmax\s*2\b""")

    fun guessByName(name: String?): AirPodsModelSpec {
        val n = name?.lowercase().orEmpty()
        // A generation in the actual product name takes precedence over digits in a nickname.
        when (standardName.find(n)?.groupValues?.get(1)) {
            "1" -> return AirPods1
            "2" -> return AirPods2
            "3" -> return AirPods3
            "4" -> return if (noiseCancellingName.containsMatchIn(n)) AirPods4ANC else AirPods4
            "5" -> return AirPods5
        }
        return when {
            "pro 3" in n || "pro3" in n -> AirPodsPro3
            proOne.containsMatchIn(n) -> AirPodsPro1
            "pro" in n && "lightning" in n -> AirPodsPro2Lightning
            "pro" in n -> AirPodsPro2USBC
            maxTwo.containsMatchIn(n) -> AirPodsMax2
            "max" in n && "usb" in n -> AirPodsMaxUSBC
            "max" in n -> AirPodsMax
            "4" in n && noiseCancellingName.containsMatchIn(n) -> AirPods4ANC
            "4" in n -> AirPods4
            "3" in n -> AirPods3
            "2" in n -> AirPods2
            else -> AirPodsPro2USBC
        }
    }
}

/**
 * Pure-Kotlin bounded MAC-to-modelId cache persisted as `MAC=model_id;...` in [AppSettings]
 * so reconnects select the confirmed AirPods model and Auto-EQ curve immediately before
 * `INFORMATION (0x1D)` arrives.
 */
object DeviceModelCache {
    fun lookupModelId(serialized: String, address: String?): String? = DeviceValueCache.lookup(serialized, address)

    fun upsert(serialized: String, address: String?, modelId: String): String =
        DeviceValueCache.upsert(serialized, address, modelId)
}

/** Each preference owns a separate, bounded list of address/value pairs. */
internal object DeviceValueCache {
    private const val MAX_ENTRIES = 16

    fun lookup(serialized: String, address: String?): String? {
        val norm = normalizeAddress(address) ?: return null
        return parse(serialized)[norm]
    }

    fun remove(serialized: String, address: String?): String {
        val norm = normalizeAddress(address) ?: return serialized
        val map = parse(serialized)
        if (map.remove(norm) == null) return serialized
        return map.entries.joinToString(";") { "${it.key}=${it.value}" }
    }

    fun upsert(serialized: String, address: String?, value: String): String {
        val norm = normalizeAddress(address) ?: return serialized
        val cleanValue = value.trim().replace("=", "").replace(";", "")
        if (cleanValue.isEmpty()) return serialized
        val map = parse(serialized)
        map.remove(norm)
        map[norm] = cleanValue
        while (map.size > MAX_ENTRIES) {
            val oldest = map.entries.firstOrNull() ?: break
            map.remove(oldest.key)
        }
        return map.entries.joinToString(";") { "${it.key}=${it.value}" }
    }

    private fun normalizeAddress(address: String?): String? =
        address?.trim()?.uppercase()?.takeIf { it.isNotEmpty() && !it.contains(';') && !it.contains('=') }

    private fun parse(serialized: String): LinkedHashMap<String, String> {
        val map = LinkedHashMap<String, String>()
        if (serialized.isBlank()) return map
        serialized.split(';').forEach { entry ->
            val idx = entry.indexOf('=')
            if (idx <= 0 || idx >= entry.lastIndex) return@forEach
            val addr = normalizeAddress(entry.substring(0, idx)) ?: return@forEach
            val value = entry.substring(idx + 1).trim()
            if (value.isEmpty()) return@forEach
            map.remove(addr)
            map[addr] = value
        }
        return map
    }
}
