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
    LOUD_SOUND_REDUCTION,
    PPE,
    SLEEP_DETECTION,
    HEARING_AID,
    ADAPTIVE_AUDIO,
    ADAPTIVE_VOLUME,
    SWIPE_FOR_VOLUME,
    HRM,
}

data class AirPodsModelSpec(
    val id: String,
    val modelNumbers: List<String>,
    val name: String,
    val shortName: String,
    val formFactor: AirPodsFormFactor,
    val eqModelKey: String,
    val capabilities: Set<Capability>,
)

object AirPodsModels {
    val AirPods1 = AirPodsModelSpec(
        id = "airpods_1",
        modelNumbers = listOf("A1523", "A1722"),
        name = "AirPods 1",
        shortName = "AirPods 1",
        formFactor = AirPodsFormFactor.STANDARD,
        eqModelKey = "airpods_4_anc",
        capabilities = emptySet(),
    )

    val AirPods2 = AirPodsModelSpec(
        id = "airpods_2",
        modelNumbers = listOf("A2032", "A2031"),
        name = "AirPods 2",
        shortName = "AirPods 2",
        formFactor = AirPodsFormFactor.STANDARD,
        eqModelKey = "airpods_4_anc",
        capabilities = emptySet(),
    )

    val AirPods3 = AirPodsModelSpec(
        id = "airpods_3",
        modelNumbers = listOf("A2565", "A2564"),
        name = "AirPods 3",
        shortName = "AirPods 3",
        formFactor = AirPodsFormFactor.STANDARD,
        eqModelKey = "airpods_4_anc",
        capabilities = setOf(Capability.HEAD_GESTURES),
    )

    val AirPods4 = AirPodsModelSpec(
        id = "airpods_4",
        modelNumbers = listOf("A3053", "A3050", "A3054"),
        name = "AirPods 4",
        shortName = "AirPods 4",
        formFactor = AirPodsFormFactor.STANDARD,
        eqModelKey = "airpods_4_anc",
        capabilities = setOf(
            Capability.HEAD_GESTURES,
            Capability.SLEEP_DETECTION,
            Capability.ADAPTIVE_VOLUME,
        ),
    )

    val AirPods4ANC = AirPodsModelSpec(
        id = "airpods_4_anc",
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
        modelNumbers = listOf("A2084", "A2083"),
        name = "AirPods Pro 1",
        shortName = "AirPods Pro 1",
        formFactor = AirPodsFormFactor.PRO_1,
        eqModelKey = "airpods_pro_1",
        capabilities = setOf(Capability.LISTENING_MODE),
    )

    val AirPodsPro2Lightning = AirPodsModelSpec(
        id = "airpods_pro_2_lightning",
        modelNumbers = listOf("A2931", "A2699", "A2698"),
        name = "AirPods Pro 2 (Lightning)",
        shortName = "AirPods Pro 2",
        formFactor = AirPodsFormFactor.PRO_2,
        eqModelKey = "airpods_pro_2",
        capabilities = setOf(
            Capability.LISTENING_MODE,
            Capability.CONVERSATION_AWARENESS,
            Capability.STEM_CONFIG,
            Capability.LOUD_SOUND_REDUCTION,
            Capability.SLEEP_DETECTION,
            Capability.HEARING_AID,
            Capability.ADAPTIVE_AUDIO,
            Capability.ADAPTIVE_VOLUME,
            Capability.SWIPE_FOR_VOLUME,
            Capability.HEAD_GESTURES,
        ),
    )

    val AirPodsPro2USBC = AirPodsModelSpec(
        id = "airpods_pro_2_usbc",
        modelNumbers = listOf("A3047", "A3048", "A3049"),
        name = "AirPods Pro 2 (USB-C)",
        shortName = "AirPods Pro 2",
        formFactor = AirPodsFormFactor.PRO_2,
        eqModelKey = "airpods_pro_2",
        capabilities = setOf(
            Capability.LISTENING_MODE,
            Capability.CONVERSATION_AWARENESS,
            Capability.STEM_CONFIG,
            Capability.LOUD_SOUND_REDUCTION,
            Capability.SLEEP_DETECTION,
            Capability.HEARING_AID,
            Capability.ADAPTIVE_AUDIO,
            Capability.ADAPTIVE_VOLUME,
            Capability.SWIPE_FOR_VOLUME,
            Capability.HEAD_GESTURES,
        ),
    )

    val AirPodsPro3 = AirPodsModelSpec(
        id = "airpods_pro_3",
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
            Capability.LOUD_SOUND_REDUCTION,
            Capability.PPE,
            Capability.SLEEP_DETECTION,
            Capability.HEARING_AID,
            Capability.ADAPTIVE_AUDIO,
            Capability.ADAPTIVE_VOLUME,
            Capability.SWIPE_FOR_VOLUME,
            Capability.HRM,
        ),
    )

    val AirPodsMax = AirPodsModelSpec(
        id = "airpods_max",
        modelNumbers = listOf("A2096", "A3184"),
        name = "AirPods Max",
        shortName = "AirPods Max",
        formFactor = AirPodsFormFactor.MAX,
        eqModelKey = "airpods_max",
        capabilities = setOf(
            Capability.LISTENING_MODE,
            Capability.HEAD_GESTURES,
            Capability.STEM_CONFIG,
        ),
    )

    val all: List<AirPodsModelSpec> = listOf(
        AirPods1, AirPods2, AirPods3, AirPods4, AirPods4ANC, AirPods5, AirPods5WCC,
        AirPodsPro1, AirPodsPro2Lightning, AirPodsPro2USBC, AirPodsPro3, AirPodsMax,
    )

    fun findByModelNumber(modelNumber: String?): AirPodsModelSpec? {
        if (modelNumber.isNullOrBlank()) return null
        val trimmed = modelNumber.trim().uppercase()
        return all.find { trimmed in it.modelNumbers }
    }

    fun guessByName(name: String?): AirPodsModelSpec {
        val n = name?.lowercase().orEmpty()
        return when {
            "pro 3" in n || "pro3" in n -> AirPodsPro3
            "pro 2" in n || "pro2" in n || "pro" in n -> AirPodsPro2USBC
            "max" in n -> AirPodsMax
            "4" in n && "anc" in n -> AirPods4ANC
            "4" in n -> AirPods4
            "3" in n -> AirPods3
            "2" in n -> AirPods2
            else -> AirPodsPro2USBC
        }
    }
}
