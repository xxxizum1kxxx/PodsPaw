package com.podspaw.audio.eq

/**
 * Curated B&K 5128 / AutoEQ compensation profiles for AirPods models.
 *
 * Acoustic rationale:
 * - **AirPods Pro 2 (USB-C / Lightning)**: already remarkably close to JM-1 below 2 kHz thanks to
 *   Apple's Adaptive EQ feedback loop, with a gentle mid-bass fullness, slight 3 kHz dip, and mild
 *   6–8 kHz shimmer. Corrections are intentionally gentle and smooth to avoid ear-canal coupling artifacts.
 * - **AirPods Pro 3**: more V-shaped out of the box (elevated sub/mid-bass shelf, slight lower-mid
 *   scoop around 250–600 Hz, and a pronounced upper-treble peak near 7.5–8.5 kHz). The JM-1 Tilt preset
 *   tames the bass bloom, restores vocal warmth, and gently smooths the 8 kHz spike.
 */
object BuiltInEqCatalog {
    val all: List<AutoEqProfile> = listOf(
        // --- AirPods Pro 2 (USB-C / Lightning) ---
        AutoEqProfile(
            id = "pro2_jm1_tilt",
            name = "AirPods Pro 2 → JM-1 (5128 Tilt)",
            modelKey = "airpods_pro_2",
            modelDisplayName = "AirPods Pro 2",
            targetCurve = TargetCurve.JM1_TILT,
            preampDb = -2.6,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 95.0, -1.2, 0.70),
                PeqBand(FilterType.PEAKING, 220.0, -1.0, 1.10),
                PeqBand(FilterType.PEAKING, 950.0, 0.8, 1.20),
                PeqBand(FilterType.PEAKING, 2800.0, 1.8, 1.40),
                PeqBand(FilterType.PEAKING, 5200.0, -1.4, 2.20),
                PeqBand(FilterType.PEAKING, 7800.0, -1.6, 2.80),
                PeqBand(FilterType.HIGH_SHELF, 11500.0, 1.2, 0.75),
            ),
            sourceNote = "B&K 5128 JM-1 (-0.8 dB/oct tilt) reference",
        ),
        AutoEqProfile(
            id = "pro2_jm1_neutral",
            name = "AirPods Pro 2 → JM-1 Neutral",
            modelKey = "airpods_pro_2",
            modelDisplayName = "AirPods Pro 2",
            targetCurve = TargetCurve.JM1_NEUTRAL,
            preampDb = -2.4,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 105.0, -2.5, 0.71),
                PeqBand(FilterType.PEAKING, 210.0, -1.4, 1.00),
                PeqBand(FilterType.PEAKING, 1000.0, 0.7, 1.20),
                PeqBand(FilterType.PEAKING, 2900.0, 1.6, 1.50),
                PeqBand(FilterType.PEAKING, 5400.0, -1.5, 2.10),
                PeqBand(FilterType.PEAKING, 7900.0, -1.2, 2.60),
                PeqBand(FilterType.HIGH_SHELF, 12000.0, 1.0, 0.75),
            ),
            sourceNote = "B&K 5128 Diffuse-Field / JM-1 flat reference",
        ),
        AutoEqProfile(
            id = "pro2_harman_2019",
            name = "AirPods Pro 2 → Harman IE 2019v2",
            modelKey = "airpods_pro_2",
            modelDisplayName = "AirPods Pro 2",
            targetCurve = TargetCurve.HARMAN_2019,
            preampDb = -3.6,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 100.0, 1.8, 0.71),
                PeqBand(FilterType.PEAKING, 260.0, -1.8, 1.05),
                PeqBand(FilterType.PEAKING, 1400.0, 1.1, 1.40),
                PeqBand(FilterType.PEAKING, 3100.0, 2.6, 1.50),
                PeqBand(FilterType.PEAKING, 5800.0, -2.0, 2.40),
                PeqBand(FilterType.PEAKING, 8200.0, -1.5, 2.80),
                PeqBand(FilterType.HIGH_SHELF, 11000.0, 1.5, 0.70),
            ),
            sourceNote = "Harman IE 2019v2 target compensation",
        ),
        AutoEqProfile(
            id = "pro2_warm_vocal",
            name = "AirPods Pro 2 → Warm Vocal",
            modelKey = "airpods_pro_2",
            modelDisplayName = "AirPods Pro 2",
            targetCurve = TargetCurve.WARM_VOCAL,
            preampDb = -2.2,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 90.0, -0.8, 0.70),
                PeqBand(FilterType.PEAKING, 380.0, 1.2, 1.00),
                PeqBand(FilterType.PEAKING, 1600.0, 1.4, 1.30),
                PeqBand(FilterType.PEAKING, 3200.0, 0.8, 1.60),
                PeqBand(FilterType.PEAKING, 6500.0, -2.2, 2.00),
                PeqBand(FilterType.HIGH_SHELF, 11000.0, -1.0, 0.75),
            ),
            sourceNote = "Gentle mid-forward vocal tuning",
        ),

        // --- AirPods Pro 3 ---
        AutoEqProfile(
            id = "pro3_jm1_tilt",
            name = "AirPods Pro 3 → JM-1 (5128 Tilt)",
            modelKey = "airpods_pro_3",
            modelDisplayName = "AirPods Pro 3",
            targetCurve = TargetCurve.JM1_TILT,
            preampDb = -2.8,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 105.0, -2.4, 0.70),
                PeqBand(FilterType.PEAKING, 180.0, -1.2, 1.20),
                PeqBand(FilterType.PEAKING, 420.0, 1.8, 1.05),
                PeqBand(FilterType.PEAKING, 1350.0, 1.1, 1.35),
                PeqBand(FilterType.PEAKING, 3100.0, -1.0, 1.80),
                PeqBand(FilterType.PEAKING, 8000.0, -3.4, 2.90),
                PeqBand(FilterType.HIGH_SHELF, 12500.0, -0.8, 0.75),
            ),
            sourceNote = "B&K 5128 JM-1 tilt: tames V-shape & 8 kHz peak",
        ),
        AutoEqProfile(
            id = "pro3_jm1_neutral",
            name = "AirPods Pro 3 → JM-1 Neutral",
            modelKey = "airpods_pro_3",
            modelDisplayName = "AirPods Pro 3",
            targetCurve = TargetCurve.JM1_NEUTRAL,
            preampDb = -2.8,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 110.0, -3.8, 0.71),
                PeqBand(FilterType.PEAKING, 450.0, 2.0, 1.05),
                PeqBand(FilterType.PEAKING, 1400.0, 1.2, 1.30),
                PeqBand(FilterType.PEAKING, 3200.0, -1.2, 1.80),
                PeqBand(FilterType.PEAKING, 8000.0, -3.8, 2.80),
                PeqBand(FilterType.HIGH_SHELF, 12000.0, -1.2, 0.70),
            ),
            sourceNote = "B&K 5128 Diffuse-Field / JM-1 flat reference",
        ),
        AutoEqProfile(
            id = "pro3_harman_2019",
            name = "AirPods Pro 3 → Harman IE 2019v2",
            modelKey = "airpods_pro_3",
            modelDisplayName = "AirPods Pro 3",
            targetCurve = TargetCurve.HARMAN_2019,
            preampDb = -2.6,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 100.0, -0.8, 0.71),
                PeqBand(FilterType.PEAKING, 320.0, 1.4, 1.10),
                PeqBand(FilterType.PEAKING, 2900.0, 1.8, 1.50),
                PeqBand(FilterType.PEAKING, 5500.0, -1.8, 2.20),
                PeqBand(FilterType.PEAKING, 8100.0, -3.2, 2.80),
                PeqBand(FilterType.HIGH_SHELF, 12000.0, 0.6, 0.75),
            ),
            sourceNote = "Harman IE 2019v2 target compensation",
        ),
        AutoEqProfile(
            id = "pro3_smooth_treble",
            name = "AirPods Pro 3 → Smooth Treble",
            modelKey = "airpods_pro_3",
            modelDisplayName = "AirPods Pro 3",
            targetCurve = TargetCurve.SMOOTH_TREBLE,
            preampDb = -1.6,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 95.0, -1.0, 0.70),
                PeqBand(FilterType.PEAKING, 480.0, 1.0, 1.00),
                PeqBand(FilterType.PEAKING, 6200.0, -2.0, 2.00),
                PeqBand(FilterType.PEAKING, 8000.0, -4.2, 2.60),
                PeqBand(FilterType.HIGH_SHELF, 11500.0, -1.8, 0.70),
            ),
            sourceNote = "Fatigue-free treble smoothing for long listening",
        ),

        // --- AirPods Pro 1 ---
        AutoEqProfile(
            id = "pro1_jm1_tilt",
            name = "AirPods Pro 1 → JM-1 (5128 Tilt)",
            modelKey = "airpods_pro_1",
            modelDisplayName = "AirPods Pro 1",
            targetCurve = TargetCurve.JM1_TILT,
            preampDb = -3.4,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 85.0, 2.2, 0.70),
                PeqBand(FilterType.PEAKING, 250.0, -1.6, 1.10),
                PeqBand(FilterType.PEAKING, 1200.0, -0.8, 1.20),
                PeqBand(FilterType.PEAKING, 2800.0, 2.4, 1.50),
                PeqBand(FilterType.PEAKING, 6200.0, -1.8, 2.40),
                PeqBand(FilterType.HIGH_SHELF, 11000.0, 1.4, 0.70),
            ),
            sourceNote = "B&K 5128 JM-1 tilt reference",
        ),

        // --- AirPods 4 (ANC) ---
        AutoEqProfile(
            id = "ap4_jm1_tilt",
            name = "AirPods 4 (ANC) → JM-1 (5128 Tilt)",
            modelKey = "airpods_4_anc",
            modelDisplayName = "AirPods 4 (ANC)",
            targetCurve = TargetCurve.JM1_TILT,
            preampDb = -3.8,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 75.0, 3.0, 0.65),
                PeqBand(FilterType.PEAKING, 220.0, -2.0, 1.00),
                PeqBand(FilterType.PEAKING, 900.0, 0.9, 1.20),
                PeqBand(FilterType.PEAKING, 3100.0, 2.2, 1.50),
                PeqBand(FilterType.PEAKING, 6800.0, -1.6, 2.30),
                PeqBand(FilterType.HIGH_SHELF, 11500.0, 1.5, 0.70),
            ),
            sourceNote = "Open-fit JM-1 compensation",
        ),

        // --- AirPods Max ---
        AutoEqProfile(
            id = "max_jm1_tilt",
            name = "AirPods Max → JM-1 (5128 Tilt)",
            modelKey = "airpods_max",
            modelDisplayName = "AirPods Max",
            targetCurve = TargetCurve.JM1_TILT,
            preampDb = -3.2,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 100.0, -1.5, 0.70),
                PeqBand(FilterType.PEAKING, 280.0, -1.2, 1.10),
                PeqBand(FilterType.PEAKING, 1800.0, 1.4, 1.30),
                PeqBand(FilterType.PEAKING, 3400.0, 2.6, 1.60),
                PeqBand(FilterType.PEAKING, 5800.0, -2.4, 2.50),
                PeqBand(FilterType.HIGH_SHELF, 10500.0, 1.8, 0.75),
            ),
            sourceNote = "B&K 5128 over-ear JM-1 tilt reference",
        ),
    )

    fun byId(id: String): AutoEqProfile? = all.find { it.id == id }

    fun forModel(modelKey: String): List<AutoEqProfile> =
        all.filter { it.modelKey == modelKey }.ifEmpty { all.filter { it.modelKey == "airpods_pro_2" } }

    fun defaultForModel(modelKey: String): AutoEqProfile =
        forModel(modelKey).firstOrNull { it.targetCurve == TargetCurve.JM1_TILT }
            ?: forModel(modelKey).first()
}
