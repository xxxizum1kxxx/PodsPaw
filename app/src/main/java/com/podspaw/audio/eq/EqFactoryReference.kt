package com.podspaw.audio.eq

import kotlin.math.pow

/** Source of the reduced *display* baseline, independent of any preset or listening approval. */
internal enum class EqBaselineSource { RTINGS_5128, HYPETHESONICS_5128, ESTIMATE }
internal enum class EqRecordingCondition { ANC_ON, PASSIVE, UNKNOWN }

internal data class EqFactoryReference(
    val manifestId: String,
    val source: EqBaselineSource,
    val condition: EqRecordingCondition,
    val catalogRevision: String = "d3fdc85",
) {
    // The AutoEq grid ends at 19955.54 Hz. Pro 1's last two display samples
    // also diverge from the source. Never stretch the shorter trace to 20 kHz.
    val supportedPointCount: Int
        get() = when (source) {
            EqBaselineSource.RTINGS_5128 -> 63
            EqBaselineSource.HYPETHESONICS_5128 -> 62
            EqBaselineSource.ESTIMATE -> 0
        }

    val lastSupportedHz: Double
        get() = if (supportedPointCount == 0) 0.0 else 20.0 * 1000.0.pow((supportedPointCount - 1) / 63.0)

    fun supportsLayers(ancOn: Boolean): Boolean =
        supportedPointCount > 0 && (condition != EqRecordingCondition.ANC_ON || ancOn)
}

private val factoryReferences = mapOf(
    "airpods_pro_3" to EqFactoryReference("pro3", EqBaselineSource.ESTIMATE, EqRecordingCondition.UNKNOWN),
    "airpods_pro_2" to EqFactoryReference("pro2", EqBaselineSource.RTINGS_5128, EqRecordingCondition.UNKNOWN),
    "airpods_pro_1" to EqFactoryReference("pro1", EqBaselineSource.HYPETHESONICS_5128, EqRecordingCondition.UNKNOWN),
    "airpods_4_anc" to EqFactoryReference("ap4anc", EqBaselineSource.RTINGS_5128, EqRecordingCondition.ANC_ON),
    "airpods_open" to EqFactoryReference("open-estimate", EqBaselineSource.ESTIMATE, EqRecordingCondition.PASSIVE),
    "airpods_max" to EqFactoryReference("max", EqBaselineSource.RTINGS_5128, EqRecordingCondition.UNKNOWN),
)

/**
 * Keep schema 1 unchanged. Editing bands preserves the original display reference.
 * A custom profile, even one carrying raw points or a borrowed ID, cannot claim a factory source.
 */
internal val AutoEqProfile.factoryReference: EqFactoryReference?
    get() {
        if (!isBuiltIn) return null
        val factory = BuiltInEqCatalog.byId(id) ?: return null
        if (modelKey != factory.modelKey || targetCurve != factory.targetCurve ||
            couplingClass != factory.couplingClass || rawResponsePointsDb != factory.rawResponsePointsDb ||
            targetResponsePointsDb != factory.targetResponsePointsDb
        ) return null
        return factoryReferences[modelKey]
    }
