package com.podspaw.audio.eq

import kotlinx.serialization.Serializable

@Serializable
enum class FilterType(
    val apoCode: String,
    val label: String,
    val simpleLabel: String,
) {
    PEAKING("PK", "Peaking", "Bell"),
    LOW_SHELF("LSC", "Low Shelf", "Bass Shelf"),
    HIGH_SHELF("HSC", "High Shelf", "Treble Shelf"),
}

@Serializable
data class PeqBand(
    val type: FilterType = FilterType.PEAKING,
    val freqHz: Double,
    val gainDb: Double,
    val q: Double = 1.0,
    val enabled: Boolean = true,
) {
    init {
        require(freqHz in 10.0..24000.0) { "freqHz out of range: $freqHz" }
        require(gainDb in -24.0..24.0) { "gainDb out of range: $gainDb" }
        require(q in 0.1..20.0) { "q out of range: $q" }
    }
}

@Serializable
enum class TargetCurve(
    val displayName: String,
    val shortName: String,
    val simpleName: String,
) {
    JM1_TILT("JM-1 (5128 Tilt)", "JM-1", "Balanced"),
    JM1_NEUTRAL("JM-1 Neutral", "JM-1 Flat", "Neutral"),
    HARMAN_2019("Harman IE 2019v2", "Harman", "Dynamic"),
    REFERENCE_FLAT("Reference Flat", "Flat", "Flat"),
    WARM_VOCAL("Warm Vocal", "Warm", "Warm"),
    SMOOTH_TREBLE("Smooth Treble", "Smooth", "Smooth"),
    CUSTOM("Custom", "Custom", "Custom"),
}

@Serializable
data class AutoEqProfile(
    val id: String,
    val name: String,
    val modelKey: String,
    val modelDisplayName: String,
    val targetCurve: TargetCurve,
    val preampDb: Double,
    val bands: List<PeqBand>,
    val sourceNote: String = "B&K 5128 / AutoEQ reference",
    val isBuiltIn: Boolean = true,
    /** Optional 64-point log-spaced (20 Hz–20 kHz) raw measurement normalized near 500–1000 Hz. */
    val rawResponsePointsDb: List<Float> = emptyList(),
    /** Optional 64-point log-spaced (20 Hz–20 kHz) target curve normalized near 500–1000 Hz. */
    val targetResponsePointsDb: List<Float> = emptyList(),
    /** Physical acoustic coupling class (defaults to IN_EAR_OCCLUDED for JSON backward compatibility). */
    val couplingClass: AcousticCouplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
)
