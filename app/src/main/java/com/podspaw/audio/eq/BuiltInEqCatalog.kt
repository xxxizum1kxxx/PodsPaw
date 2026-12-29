package com.podspaw.audio.eq

/**
 * Three-class psychoacoustic regularized B&K 5128 EQ catalog across 6 AirPods model keys ×
 * 4 canonical target slots = 24 built-in profiles:
 *
 * - **Class I (`IN_EAR_OCCLUDED`)**: AirPods Pro 3 / Pro 2 / Pro 1 — B&K 5128 JM-1 Tilt,
 *   5128 Diffuse Field, Olive 5128 IE preference, and canal-safe smooth treble.
 * - **Class II (`SEMI_OPEN_CONCHA`)**: AirPods 4 (ANC) / AirPods (Open: 1–4 non-ANC) —
 *   dedicated unoccluded concha target (~+4.8 dB open ear-gain, natural <60 Hz roll-off,
 *   zero sub-65 Hz excursion boost, wide Q <= 1.25).
 * - **Class III (`OVER_EAR_CIRCUMAURAL`)**: AirPods Max — Olive & Clark (AES 2025) B&K 5128
 *   Over-Ear targets with 5.6 kHz pinna phase-cancellation notch immunity.
 *
 * Raw B&K 5128 baseline FR arrays for Pro 2, Pro 1, AirPods 4 ANC, and AirPods Max come from
 * public **jaakkopasanen/AutoEq** (MIT) measurements; Pro 3 and passive open AirPods use
 * literature-grounded B&K 5128 estimates.
 */
object BuiltInEqCatalog {
    // --- Class I: IN_EAR_OCCLUDED 64-point log-spaced (20 Hz–20 kHz) targets ---
    private val TARGET_IE_JM1_TILT: List<Float> = listOf(
        3.66f, 3.68f, 3.69f, 3.69f, 3.69f, 3.69f, 3.67f, 3.63f,
        3.56f, 3.44f, 3.25f, 2.97f, 2.59f, 2.08f, 1.49f, 0.82f,
        0.16f, -0.45f, -0.95f, -1.33f, -1.59f, -1.73f, -1.79f, -1.78f,
        -1.72f, -1.62f, -1.49f, -1.33f, -1.13f, -0.88f, -0.61f, -0.33f,
        -0.07f, 0.14f, 0.33f, 0.54f, 0.87f, 1.37f, 1.96f, 2.63f,
        3.38f, 4.29f, 5.47f, 6.81f, 7.87f, 8.57f, 9.03f, 8.83f,
        7.99f, 6.92f, 5.92f, 5.20f, 4.78f, 4.68f, 4.76f, 4.30f,
        2.91f, 1.26f, -0.41f, -1.74f, -2.72f, -3.78f, -5.17f, -8.03f,
    )

    private val TARGET_IE_JM1_DF: List<Float> = listOf(
        1.50f, 1.36f, 1.21f, 1.08f, 0.94f, 0.79f, 0.66f, 0.52f,
        0.39f, 0.26f, 0.13f, 0.00f, -0.13f, -0.25f, -0.37f, -0.49f,
        -0.60f, -0.71f, -0.81f, -0.90f, -0.97f, -1.03f, -1.07f, -1.10f,
        -1.11f, -1.09f, -1.07f, -1.02f, -0.95f, -0.80f, -0.58f, -0.32f,
        0.05f, 0.35f, 0.38f, 0.12f, 0.28f, 1.01f, 1.43f, 1.71f,
        2.89f, 3.84f, 4.97f, 6.68f, 8.72f, 10.34f, 10.62f, 9.70f,
        8.60f, 7.82f, 7.22f, 6.59f, 5.67f, 4.81f, 5.37f, 5.12f,
        0.75f, 2.01f, -1.08f, -2.44f, -3.80f, -4.01f, -6.92f, -9.52f,
    )

    private val TARGET_IE_OLIVE_5128: List<Float> = listOf(
        6.00f, 5.99f, 5.98f, 5.96f, 5.94f, 5.93f, 5.91f, 5.90f,
        5.83f, 5.62f, 5.36f, 5.09f, 4.88f, 4.72f, 4.32f, 3.77f,
        3.29f, 3.02f, 2.54f, 1.85f, 1.19f, 0.80f, 0.46f, -0.09f,
        -0.60f, -0.81f, -0.84f, -0.90f, -0.95f, -0.99f, -0.94f, -0.79f,
        -0.61f, -0.46f, -0.35f, -0.11f, 0.06f, 0.41f, 0.87f, 1.23f,
        1.69f, 2.79f, 3.98f, 4.70f, 6.29f, 8.35f, 9.17f, 9.01f,
        8.83f, 7.79f, 6.62f, 6.15f, 5.51f, 5.13f, 4.56f, 3.97f,
        2.22f, 1.11f, -0.62f, -1.72f, -3.23f, -4.43f, -6.65f, -8.80f,
    )

    private val TARGET_IE_SMOOTH: List<Float> = listOf(
        3.66f, 3.68f, 3.69f, 3.69f, 3.69f, 3.69f, 3.67f, 3.63f,
        3.56f, 3.44f, 3.25f, 2.97f, 2.59f, 2.08f, 1.49f, 0.82f,
        0.16f, -0.45f, -0.95f, -1.33f, -1.59f, -1.73f, -1.79f, -1.78f,
        -1.72f, -1.62f, -1.49f, -1.33f, -1.13f, -0.88f, -0.61f, -0.33f,
        -0.07f, 0.14f, 0.33f, 0.54f, 0.87f, 1.37f, 1.96f, 2.63f,
        3.38f, 4.29f, 5.47f, 6.81f, 7.87f, 8.57f, 9.03f, 8.83f,
        7.92f, 6.63f, 5.28f, 4.11f, 3.18f, 2.52f, 2.03f, 1.02f,
        -0.88f, -2.96f, -4.96f, -6.49f, -7.52f, -8.58f, -9.97f, -12.83f,
    )

    // --- Class II: SEMI_OPEN_CONCHA 64-point log-spaced (20 Hz–20 kHz) targets ---
    private val TARGET_OPEN_BALANCED: List<Float> = listOf(
        -3.50f, -3.11f, -2.47f, -1.71f, -1.04f, -0.63f, -0.26f, 0.38f,
        1.07f, 1.54f, 1.70f, 1.92f, 2.12f, 2.17f, 2.04f, 1.86f,
        1.72f, 1.58f, 1.26f, 0.87f, 0.51f, 0.30f, 0.21f, 0.05f,
        -0.13f, -0.29f, -0.39f, -0.39f, -0.37f, -0.34f, -0.31f, -0.30f,
        -0.26f, -0.18f, -0.09f, -0.03f, 0.05f, 0.34f, 0.74f, 1.04f,
        1.35f, 2.05f, 2.81f, 3.23f, 3.79f, 4.50f, 4.77f, 4.54f,
        4.35f, 3.60f, 2.76f, 2.45f, 2.08f, 1.87f, 1.62f, 1.40f,
        0.86f, 0.46f, -0.37f, -0.98f, -2.23f, -3.23f, -5.25f, -7.20f,
    )

    private val TARGET_OPEN_UNMASKED: List<Float> = listOf(
        -4.20f, -3.84f, -3.24f, -2.53f, -1.91f, -1.52f, -1.21f, -0.65f,
        -0.06f, 0.35f, 0.47f, 0.61f, 0.75f, 0.78f, 0.67f, 0.53f,
        0.42f, 0.31f, 0.09f, -0.19f, -0.45f, -0.60f, -0.61f, -0.64f,
        -0.66f, -0.68f, -0.70f, -0.65f, -0.56f, -0.45f, -0.36f, -0.30f,
        -0.26f, -0.18f, -0.09f, -0.03f, 0.04f, 0.25f, 0.53f, 0.76f,
        1.11f, 1.98f, 2.91f, 3.43f, 3.99f, 4.70f, 4.97f, 4.74f,
        4.55f, 3.76f, 2.86f, 2.51f, 2.03f, 1.75f, 1.37f, 1.09f,
        0.48f, 0.06f, -0.77f, -1.39f, -2.75f, -3.83f, -5.85f, -7.80f,
    )

    private val TARGET_OPEN_PUNCH: List<Float> = listOf(
        -4.00f, -3.60f, -2.93f, -2.15f, -1.46f, -1.03f, -0.63f, 0.07f,
        0.82f, 1.34f, 1.61f, 2.09f, 2.61f, 2.96f, 3.02f, 3.07f,
        3.09f, 2.71f, 2.10f, 1.48f, 1.11f, 0.92f, 0.60f, 0.22f,
        -0.13f, -0.36f, -0.39f, -0.38f, -0.35f, -0.33f, -0.31f, -0.30f,
        -0.26f, -0.18f, -0.09f, -0.03f, 0.05f, 0.34f, 0.74f, 1.04f,
        1.37f, 2.14f, 2.97f, 3.43f, 3.99f, 4.70f, 4.96f, 4.68f,
        4.44f, 3.61f, 2.67f, 2.35f, 1.98f, 1.77f, 1.52f, 1.29f,
        0.68f, 0.26f, -0.57f, -1.19f, -2.49f, -3.53f, -5.55f, -7.50f,
    )

    private val TARGET_OPEN_SMOOTH: List<Float> = listOf(
        -3.50f, -3.11f, -2.47f, -1.71f, -1.04f, -0.63f, -0.26f, 0.38f,
        1.07f, 1.54f, 1.70f, 1.92f, 2.12f, 2.17f, 2.04f, 1.86f,
        1.72f, 1.58f, 1.26f, 0.87f, 0.51f, 0.30f, 0.21f, 0.05f,
        -0.13f, -0.29f, -0.39f, -0.39f, -0.37f, -0.34f, -0.31f, -0.30f,
        -0.26f, -0.18f, -0.09f, -0.03f, 0.05f, 0.31f, 0.67f, 0.94f,
        1.22f, 1.86f, 2.55f, 2.93f, 3.45f, 4.12f, 4.33f, 3.89f,
        3.54f, 2.62f, 1.59f, 1.15f, 0.51f, 0.11f, -0.58f, -1.07f,
        -1.97f, -2.58f, -3.65f, -4.39f, -5.75f, -6.83f, -8.95f, -11.00f,
    )

    // --- Class III: OVER_EAR_CIRCUMAURAL (Olive & Clark AES 2025 5128 OE) 64-point targets ---
    private val TARGET_OE_5128_BALANCED: List<Float> = listOf(
        4.20f, 4.19f, 4.18f, 4.16f, 4.14f, 4.13f, 4.11f, 4.10f,
        4.05f, 3.93f, 3.75f, 3.57f, 3.41f, 3.31f, 3.13f, 2.76f,
        2.32f, 1.96f, 1.76f, 1.50f, 1.12f, 0.69f, 0.33f, 0.10f,
        0.05f, -0.03f, -0.13f, -0.23f, -0.32f, -0.39f, -0.38f, -0.32f,
        -0.24f, -0.16f, -0.08f, -0.02f, 0.06f, 0.38f, 0.83f, 1.26f,
        1.51f, 2.35f, 3.65f, 4.66f, 5.42f, 6.83f, 7.80f, 7.52f,
        7.21f, 5.87f, 4.39f, 2.68f, 2.50f, 3.15f, 3.10f, 2.93f,
        1.67f, 0.76f, -0.67f, -1.64f, -3.31f, -4.63f, -6.60f, -8.50f,
    )

    private val TARGET_OE_5128_REFERENCE: List<Float> = listOf(
        1.50f, 1.48f, 1.46f, 1.43f, 1.39f, 1.35f, 1.33f, 1.31f,
        1.28f, 1.21f, 1.13f, 1.04f, 0.96f, 0.91f, 0.84f, 0.72f,
        0.57f, 0.45f, 0.39f, 0.30f, 0.16f, 0.01f, -0.12f, -0.20f,
        -0.22f, -0.25f, -0.29f, -0.33f, -0.37f, -0.39f, -0.38f, -0.32f,
        -0.24f, -0.16f, -0.08f, -0.02f, 0.05f, 0.35f, 0.78f, 1.17f,
        1.42f, 2.31f, 3.68f, 4.75f, 5.54f, 7.00f, 8.00f, 7.76f,
        7.51f, 6.13f, 4.59f, 2.80f, 2.54f, 3.06f, 2.90f, 2.62f,
        1.30f, 0.35f, -1.14f, -2.15f, -3.86f, -5.23f, -7.25f, -9.20f,
    )

    private val TARGET_OE_OLIVE_CLARK_2025: List<Float> = listOf(
        5.80f, 5.79f, 5.78f, 5.76f, 5.74f, 5.73f, 5.71f, 5.70f,
        5.64f, 5.46f, 5.23f, 4.97f, 4.76f, 4.62f, 4.37f, 3.87f,
        3.29f, 2.81f, 2.55f, 2.20f, 1.68f, 1.10f, 0.61f, 0.31f,
        0.23f, 0.12f, -0.02f, -0.17f, -0.29f, -0.38f, -0.38f, -0.32f,
        -0.24f, -0.16f, -0.08f, -0.02f, 0.06f, 0.41f, 0.89f, 1.34f,
        1.61f, 2.48f, 3.82f, 4.85f, 5.66f, 7.16f, 8.20f, 7.92f,
        7.61f, 6.23f, 4.69f, 2.90f, 2.67f, 3.26f, 3.15f, 2.92f,
        1.54f, 0.54f, -1.01f, -2.04f, -3.71f, -5.03f, -7.05f, -9.00f,
    )

    private val TARGET_OE_SMOOTH: List<Float> = listOf(
        4.20f, 4.19f, 4.18f, 4.16f, 4.14f, 4.13f, 4.11f, 4.10f,
        4.05f, 3.93f, 3.75f, 3.57f, 3.41f, 3.31f, 3.13f, 2.76f,
        2.32f, 1.96f, 1.76f, 1.50f, 1.12f, 0.69f, 0.33f, 0.10f,
        0.05f, -0.03f, -0.13f, -0.23f, -0.32f, -0.39f, -0.38f, -0.32f,
        -0.24f, -0.16f, -0.08f, -0.02f, 0.05f, 0.35f, 0.78f, 1.17f,
        1.41f, 2.23f, 3.49f, 4.46f, 5.18f, 6.49f, 7.40f, 6.93f,
        6.42f, 4.93f, 3.29f, 1.58f, 1.22f, 1.48f, 1.06f, 0.51f,
        -1.00f, -2.07f, -3.68f, -4.75f, -6.46f, -7.83f, -9.95f, -12.00f,
    )

    // --- Per-model 64-point log-spaced (20 Hz–20 kHz) raw FR measurements/estimates ---
    private val RAW_PRO2: List<Float> = listOf(
        4.54f, 4.54f, 4.60f, 4.56f, 4.51f, 4.43f, 4.33f, 4.15f,
        3.88f, 3.42f, 2.85f, 2.26f, 1.71f, 1.23f, 0.83f, 0.43f,
        0.13f, -0.14f, -0.36f, -0.48f, -0.61f, -0.76f, -0.75f, -0.67f,
        -0.67f, -0.59f, -0.33f, 0.31f, 0.55f, 0.34f, 0.25f, 0.11f,
        -0.32f, 0.03f, 0.16f, -0.23f, -0.28f, 0.03f, -0.01f, 0.23f,
        1.36f, 2.15f, 2.92f, 3.41f, 4.11f, 5.16f, 5.59f, 5.03f,
        3.99f, 3.27f, 2.94f, 3.28f, 4.77f, 5.45f, 4.78f, 2.90f,
        -1.95f, -3.88f, -1.54f, -3.48f, -7.48f, -7.29f, -9.25f, -19.30f,
    )

    // Tail coupler dropouts above 16 kHz clamped to -18.0 dB so FR plots remain readable
    private val RAW_PRO1: List<Float> = listOf(
        0.16f, 0.41f, 0.74f, 1.09f, 1.42f, 1.70f, 1.84f, 1.92f,
        1.87f, 1.72f, 1.44f, 1.11f, 0.68f, 0.14f, -0.43f, -0.85f,
        -1.32f, -1.84f, -2.24f, -2.49f, -2.63f, -2.64f, -2.51f, -2.33f,
        -2.17f, -2.12f, -1.98f, -1.50f, -1.23f, -0.73f, -0.25f, 0.07f,
        0.26f, 0.25f, -0.05f, -0.28f, -0.08f, 0.62f, 1.41f, 1.81f,
        1.75f, 2.19f, 3.28f, 4.51f, 5.31f, 5.71f, 5.81f, 5.40f,
        4.43f, 3.46f, 3.51f, 5.04f, 6.00f, 2.55f, 1.81f, 0.73f,
        -5.88f, -6.56f, -1.44f, -5.89f, -8.79f, -8.27f, -18.00f, -18.00f,
    )

    // Post-launch B&K 5128 V-shape estimate (+4.6 dB sub-bass, lower-mid scoop @ 500–650 Hz, +7.2 dB @ 8 kHz zing)
    private val RAW_PRO3: List<Float> = listOf(
        4.60f, 4.60f, 4.60f, 4.60f, 4.60f, 4.60f, 4.60f, 4.60f,
        4.57f, 4.47f, 4.35f, 4.23f, 4.14f, 4.07f, 3.90f, 3.66f,
        3.42f, 3.24f, 3.02f, 2.48f, 1.80f, 1.21f, 0.88f, 0.53f,
        -0.01f, -0.54f, -0.88f, -1.12f, -1.54f, -1.94f, -2.06f, -1.82f,
        -1.51f, -1.31f, -0.98f, -0.50f, -0.28f, -0.16f, -0.00f, 0.10f,
        0.78f, 1.99f, 3.19f, 3.91f, 5.58f, 7.91f, 9.40f, 9.11f,
        8.76f, 8.27f, 7.18f, 6.20f, 6.06f, 6.19f, 6.79f, 6.81f,
        4.99f, 3.35f, 0.85f, -0.39f, -2.43f, -3.83f, -5.74f, -7.60f,
    )

    private val RAW_AP4_ANC: List<Float> = listOf(
        -3.32f, -1.95f, -0.45f, 0.70f, 1.60f, 2.53f, 3.18f, 3.30f,
        3.34f, 3.18f, 3.11f, 3.01f, 2.99f, 2.92f, 2.64f, 2.15f,
        1.60f, 0.92f, 0.07f, -0.78f, -1.03f, -0.64f, -0.42f, -0.41f,
        -0.52f, -0.78f, -0.88f, -0.71f, -0.55f, -0.45f, -0.65f, -0.61f,
        -0.35f, 0.11f, 0.54f, 0.97f, 1.61f, 2.17f, 2.62f, 3.27f,
        3.56f, 3.56f, 4.05f, 4.56f, 4.71f, 4.34f, 3.84f, 2.37f,
        1.56f, 1.29f, 1.17f, 1.43f, 2.55f, 2.82f, 2.76f, 3.65f,
        3.73f, 3.43f, 3.45f, 3.92f, -4.43f, -2.36f, -0.59f, -13.44f,
    )

    // Passive open-chamber AirPods (1 / 2 / 3 / 4 non-ANC) unsealed concha B&K 5128 baseline
    private val RAW_AP_OPEN: List<Float> = listOf(
        -5.60f, -5.20f, -4.53f, -3.75f, -3.06f, -2.63f, -2.12f, -1.22f,
        -0.25f, 0.42f, 0.74f, 1.27f, 1.86f, 2.26f, 2.35f, 2.46f,
        2.59f, 2.68f, 2.68f, 2.61f, 2.52f, 2.44f, 2.38f, 2.04f,
        1.52f, 0.97f, 0.58f, 0.43f, 0.26f, 0.03f, -0.18f, -0.30f,
        -0.23f, -0.10f, 0.04f, 0.16f, 0.29f, 0.85f, 1.51f, 1.82f,
        1.95f, 2.14f, 2.31f, 2.44f, 3.02f, 3.79f, 4.06f, 3.76f,
        3.51f, 2.84f, 1.88f, 1.85f, 2.22f, 2.48f, 3.13f, 3.14f,
        2.69f, 2.34f, 1.39f, 0.58f, -1.66f, -3.46f, -7.39f, -11.20f,
    )

    private val RAW_MAX: List<Float> = listOf(
        6.42f, 6.17f, 5.88f, 5.55f, 5.25f, 4.94f, 4.51f, 4.33f,
        4.57f, 4.39f, 4.11f, 3.78f, 3.18f, 2.44f, 1.71f, 1.09f,
        0.72f, 0.52f, 0.24f, -0.16f, -0.29f, -0.23f, -0.32f, -0.52f,
        -0.63f, -1.33f, -1.96f, -1.81f, -1.30f, -0.94f, -0.76f, -0.57f,
        -0.25f, 0.16f, 0.55f, 0.87f, 1.15f, 1.29f, 1.14f, 0.85f,
        0.62f, 1.04f, 2.18f, 3.64f, 5.15f, 6.72f, 7.70f, 6.93f,
        4.26f, 3.51f, 0.76f, -2.56f, 1.87f, 3.07f, 3.12f, 3.97f,
        6.62f, 2.43f, 3.53f, -2.21f, 0.32f, -5.20f, -8.63f, -10.31f,
    )

    val all: List<AutoEqProfile> = listOf(
        // --- AirPods Pro 3 (Class I: IN_EAR_OCCLUDED) ---
        AutoEqProfile(
            id = "pro3_jm1_tilt",
            name = "AirPods Pro 3 → 5128 JM-1 Regularized",
            modelKey = "airpods_pro_3",
            modelDisplayName = "AirPods Pro 3",
            targetCurve = TargetCurve.JM1_TILT,
            preampDb = -2.0,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 95.0, -0.5, 0.71),
                PeqBand(FilterType.PEAKING, 135.0, -0.6, 1.15),
                PeqBand(FilterType.PEAKING, 520.0, 1.4, 1.00),
                PeqBand(FilterType.PEAKING, 1450.0, 0.6, 1.30),
                PeqBand(FilterType.PEAKING, 3200.0, -0.7, 1.45),
                PeqBand(FilterType.PEAKING, 5600.0, -0.9, 1.60),
                PeqBand(FilterType.PEAKING, 8000.0, -2.2, 1.60),
                PeqBand(FilterType.HIGH_SHELF, 12000.0, -0.6, 0.75),
            ),
            sourceNote = "5128 JM-1 regularized estimate (gentle bass tidy, 520 Hz body fill, broad 8 kHz smoothing)",
            rawResponsePointsDb = RAW_PRO3,
            targetResponsePointsDb = TARGET_IE_JM1_TILT,
            couplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
        ),
        AutoEqProfile(
            id = "pro3_jm1_neutral",
            name = "AirPods Pro 3 → 5128 DF Reference",
            modelKey = "airpods_pro_3",
            modelDisplayName = "AirPods Pro 3",
            targetCurve = TargetCurve.JM1_NEUTRAL,
            preampDb = -2.1,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 105.0, -2.2, 0.71),
                PeqBand(FilterType.PEAKING, 520.0, 1.5, 1.00),
                PeqBand(FilterType.PEAKING, 1450.0, 0.7, 1.30),
                PeqBand(FilterType.PEAKING, 3200.0, -0.6, 1.45),
                PeqBand(FilterType.PEAKING, 5600.0, -0.8, 1.60),
                PeqBand(FilterType.PEAKING, 8000.0, -2.4, 1.60),
                PeqBand(FilterType.HIGH_SHELF, 12000.0, -0.9, 0.75),
            ),
            sourceNote = "5128 Diffuse Field studio reference estimate (regularized)",
            rawResponsePointsDb = RAW_PRO3,
            targetResponsePointsDb = TARGET_IE_JM1_DF,
            couplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
        ),
        AutoEqProfile(
            id = "pro3_harman_2019",
            name = "AirPods Pro 3 → Olive 5128 IE",
            modelKey = "airpods_pro_3",
            modelDisplayName = "AirPods Pro 3",
            targetCurve = TargetCurve.HARMAN_2019,
            preampDb = -1.7,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 95.0, 0.9, 0.71),
                PeqBand(FilterType.PEAKING, 210.0, -0.7, 1.15),
                PeqBand(FilterType.PEAKING, 520.0, 1.2, 1.00),
                PeqBand(FilterType.PEAKING, 2900.0, 1.1, 1.25),
                PeqBand(FilterType.PEAKING, 5600.0, -1.2, 1.60),
                PeqBand(FilterType.PEAKING, 8000.0, -2.3, 1.60),
                PeqBand(FilterType.HIGH_SHELF, 12000.0, -0.5, 0.75),
            ),
            sourceNote = "Olive 5128 IE preference estimate (regularized, preserves sub-bass weight)",
            rawResponsePointsDb = RAW_PRO3,
            targetResponsePointsDb = TARGET_IE_OLIVE_5128,
            couplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
        ),
        AutoEqProfile(
            id = "pro3_smooth_treble",
            name = "AirPods Pro 3 → Canal-Safe Smooth",
            modelKey = "airpods_pro_3",
            modelDisplayName = "AirPods Pro 3",
            targetCurve = TargetCurve.SMOOTH_TREBLE,
            preampDb = -1.6,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 95.0, -0.5, 0.71),
                PeqBand(FilterType.PEAKING, 140.0, -0.5, 1.10),
                PeqBand(FilterType.PEAKING, 520.0, 1.1, 1.00),
                PeqBand(FilterType.PEAKING, 3400.0, -0.8, 1.40),
                PeqBand(FilterType.PEAKING, 5800.0, -1.6, 1.60),
                PeqBand(FilterType.PEAKING, 8000.0, -3.2, 1.60),
                PeqBand(FilterType.HIGH_SHELF, 11500.0, -1.8, 0.75),
            ),
            sourceNote = "Fatigue-free canal-safe treble smoothing estimate",
            rawResponsePointsDb = RAW_PRO3,
            targetResponsePointsDb = TARGET_IE_SMOOTH,
            couplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
        ),

        // --- AirPods Pro 2 (Class I: IN_EAR_OCCLUDED) ---
        AutoEqProfile(
            id = "pro2_jm1_tilt",
            name = "AirPods Pro 2 → 5128 JM-1 Regularized",
            modelKey = "airpods_pro_2",
            modelDisplayName = "AirPods Pro 2",
            targetCurve = TargetCurve.JM1_TILT,
            preampDb = -2.5,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 105.0, -1.4, 0.71),
                PeqBand(FilterType.PEAKING, 340.0, -1.6, 1.10),
                PeqBand(FilterType.PEAKING, 800.0, -0.7, 1.20),
                PeqBand(FilterType.PEAKING, 2600.0, 1.2, 1.10),
                PeqBand(FilterType.PEAKING, 3800.0, 1.6, 1.45),
                PeqBand(FilterType.PEAKING, 5800.0, -1.2, 1.65),
                PeqBand(FilterType.PEAKING, 8000.0, -0.8, 1.65),
                PeqBand(FilterType.HIGH_SHELF, 11500.0, 0.8, 0.75),
            ),
            sourceNote = "Rtings B&K 5128 (AutoEq, MIT), ERB-regularized K-centered JM-1 Tilt",
            rawResponsePointsDb = RAW_PRO2,
            targetResponsePointsDb = TARGET_IE_JM1_TILT,
            couplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
        ),
        AutoEqProfile(
            id = "pro2_jm1_neutral",
            name = "AirPods Pro 2 → 5128 DF Reference",
            modelKey = "airpods_pro_2",
            modelDisplayName = "AirPods Pro 2",
            targetCurve = TargetCurve.JM1_NEUTRAL,
            preampDb = -2.9,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 105.0, -3.2, 0.71),
                PeqBand(FilterType.PEAKING, 340.0, -1.2, 1.10),
                PeqBand(FilterType.PEAKING, 1350.0, -0.8, 1.25),
                PeqBand(FilterType.PEAKING, 2600.0, 1.3, 1.10),
                PeqBand(FilterType.PEAKING, 3800.0, 1.8, 1.45),
                PeqBand(FilterType.PEAKING, 5800.0, -0.6, 1.65),
                PeqBand(FilterType.HIGH_SHELF, 11500.0, 0.8, 0.75),
            ),
            sourceNote = "Rtings B&K 5128 (AutoEq, MIT), ERB-regularized 5128 DF studio reference",
            rawResponsePointsDb = RAW_PRO2,
            targetResponsePointsDb = TARGET_IE_JM1_DF,
            couplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
        ),
        AutoEqProfile(
            id = "pro2_harman_2019",
            name = "AirPods Pro 2 → Olive 5128 IE",
            modelKey = "airpods_pro_2",
            modelDisplayName = "AirPods Pro 2",
            targetCurve = TargetCurve.HARMAN_2019,
            preampDb = -3.0,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 100.0, 1.5, 0.71),
                PeqBand(FilterType.PEAKING, 320.0, -1.4, 1.10),
                PeqBand(FilterType.PEAKING, 800.0, -0.9, 1.20),
                PeqBand(FilterType.PEAKING, 2600.0, 1.2, 1.15),
                PeqBand(FilterType.PEAKING, 3800.0, 1.7, 1.45),
                PeqBand(FilterType.PEAKING, 5800.0, 0.5, 1.55),
                PeqBand(FilterType.HIGH_SHELF, 11500.0, -0.8, 0.75),
            ),
            sourceNote = "Rtings B&K 5128 (AutoEq, MIT), ERB-regularized Olive 5128 IE preference",
            rawResponsePointsDb = RAW_PRO2,
            targetResponsePointsDb = TARGET_IE_OLIVE_5128,
            couplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
        ),
        AutoEqProfile(
            id = "pro2_smooth_treble",
            name = "AirPods Pro 2 → Canal-Safe Smooth",
            modelKey = "airpods_pro_2",
            modelDisplayName = "AirPods Pro 2",
            targetCurve = TargetCurve.SMOOTH_TREBLE,
            preampDb = -1.6,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 105.0, -1.2, 0.71),
                PeqBand(FilterType.PEAKING, 340.0, -1.6, 1.10),
                PeqBand(FilterType.PEAKING, 2600.0, 0.8, 1.15),
                PeqBand(FilterType.PEAKING, 3800.0, 1.2, 1.45),
                PeqBand(FilterType.PEAKING, 5800.0, -2.0, 1.65),
                PeqBand(FilterType.PEAKING, 8000.0, -3.2, 1.65),
                PeqBand(FilterType.HIGH_SHELF, 11000.0, -2.4, 0.75),
            ),
            sourceNote = "Rtings B&K 5128 (AutoEq, MIT), canal-safe smooth treble",
            rawResponsePointsDb = RAW_PRO2,
            targetResponsePointsDb = TARGET_IE_SMOOTH,
            couplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
        ),

        // --- AirPods Pro 1 (Class I: IN_EAR_OCCLUDED) ---
        AutoEqProfile(
            id = "pro1_jm1_tilt",
            name = "AirPods Pro 1 → 5128 JM-1 Regularized",
            modelKey = "airpods_pro_1",
            modelDisplayName = "AirPods Pro 1",
            targetCurve = TargetCurve.JM1_TILT,
            preampDb = -2.1,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 105.0, 1.5, 0.71),
                PeqBand(FilterType.PEAKING, 260.0, -0.6, 1.10),
                PeqBand(FilterType.PEAKING, 900.0, -1.0, 1.20),
                PeqBand(FilterType.PEAKING, 2400.0, 1.1, 1.15),
                PeqBand(FilterType.PEAKING, 3800.0, 1.5, 1.45),
                PeqBand(FilterType.PEAKING, 5600.0, -2.0, 1.65),
                PeqBand(FilterType.PEAKING, 8200.0, 0.5, 1.60),
                PeqBand(FilterType.HIGH_SHELF, 11500.0, 0.6, 0.75),
            ),
            sourceNote = "HypetheSonics B&K 5128 (AutoEq, MIT), ERB-regularized JM-1 Tilt",
            rawResponsePointsDb = RAW_PRO1,
            targetResponsePointsDb = TARGET_IE_JM1_TILT,
            couplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
        ),
        AutoEqProfile(
            id = "pro1_jm1_neutral",
            name = "AirPods Pro 1 → 5128 DF Reference",
            modelKey = "airpods_pro_1",
            modelDisplayName = "AirPods Pro 1",
            targetCurve = TargetCurve.JM1_NEUTRAL,
            preampDb = -2.2,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 105.0, -1.5, 0.71),
                PeqBand(FilterType.PEAKING, 850.0, -1.2, 1.20),
                PeqBand(FilterType.PEAKING, 1450.0, -1.2, 1.30),
                PeqBand(FilterType.PEAKING, 2500.0, 1.0, 1.15),
                PeqBand(FilterType.PEAKING, 3800.0, 1.8, 1.45),
                PeqBand(FilterType.PEAKING, 5600.0, -1.8, 1.65),
                PeqBand(FilterType.HIGH_SHELF, 11500.0, 0.4, 0.75),
            ),
            sourceNote = "HypetheSonics B&K 5128 (AutoEq, MIT), ERB-regularized 5128 DF",
            rawResponsePointsDb = RAW_PRO1,
            targetResponsePointsDb = TARGET_IE_JM1_DF,
            couplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
        ),
        AutoEqProfile(
            id = "pro1_harman_2019",
            name = "AirPods Pro 1 → Olive 5128 IE",
            modelKey = "airpods_pro_1",
            modelDisplayName = "AirPods Pro 1",
            targetCurve = TargetCurve.HARMAN_2019,
            preampDb = -3.0,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 100.0, 2.5, 0.71),
                PeqBand(FilterType.PEAKING, 750.0, -1.2, 1.20),
                PeqBand(FilterType.PEAKING, 2400.0, 1.2, 1.15),
                PeqBand(FilterType.PEAKING, 3800.0, 1.7, 1.45),
                PeqBand(FilterType.PEAKING, 5600.0, -0.8, 1.60),
                PeqBand(FilterType.HIGH_SHELF, 11500.0, -0.5, 0.75),
            ),
            sourceNote = "HypetheSonics B&K 5128 (AutoEq, MIT), ERB-regularized Olive 5128 IE",
            rawResponsePointsDb = RAW_PRO1,
            targetResponsePointsDb = TARGET_IE_OLIVE_5128,
            couplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
        ),
        AutoEqProfile(
            id = "pro1_smooth_treble",
            name = "AirPods Pro 1 → Canal-Safe Smooth",
            modelKey = "airpods_pro_1",
            modelDisplayName = "AirPods Pro 1",
            targetCurve = TargetCurve.SMOOTH_TREBLE,
            preampDb = -1.5,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 105.0, 1.0, 0.71),
                PeqBand(FilterType.PEAKING, 750.0, -1.2, 1.20),
                PeqBand(FilterType.PEAKING, 2400.0, 0.8, 1.15),
                PeqBand(FilterType.PEAKING, 3800.0, 1.1, 1.45),
                PeqBand(FilterType.PEAKING, 5600.0, -2.8, 1.65),
                PeqBand(FilterType.PEAKING, 8000.0, -1.6, 1.65),
                PeqBand(FilterType.HIGH_SHELF, 11000.0, -1.5, 0.75),
            ),
            sourceNote = "HypetheSonics B&K 5128 (AutoEq, MIT), canal-safe smooth treble",
            rawResponsePointsDb = RAW_PRO1,
            targetResponsePointsDb = TARGET_IE_SMOOTH,
            couplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
        ),

        // --- AirPods 4 (ANC) (Class II: SEMI_OPEN_CONCHA) ---
        AutoEqProfile(
            id = "ap4_jm1_tilt",
            name = "AirPods 4 (ANC) → Open-Concha Balanced",
            modelKey = "airpods_4_anc",
            modelDisplayName = "AirPods 4 (ANC)",
            targetCurve = TargetCurve.JM1_TILT,
            preampDb = -1.6,
            bands = listOf(
                PeqBand(FilterType.PEAKING, 110.0, -0.6, 1.05),
                PeqBand(FilterType.PEAKING, 210.0, -1.8, 1.00),
                PeqBand(FilterType.PEAKING, 1400.0, -1.1, 1.20),
                PeqBand(FilterType.PEAKING, 2800.0, 1.2, 1.00),
                PeqBand(FilterType.PEAKING, 4800.0, 0.7, 1.15),
                PeqBand(FilterType.PEAKING, 7600.0, -1.6, 1.20),
                PeqBand(FilterType.HIGH_SHELF, 11500.0, -1.2, 0.71),
            ),
            sourceNote = "Rtings B&K 5128 ANC on (AutoEq, MIT), unoccluded concha target (0 dB <65 Hz boost)",
            rawResponsePointsDb = RAW_AP4_ANC,
            targetResponsePointsDb = TARGET_OPEN_BALANCED,
            couplingClass = AcousticCouplingClass.SEMI_OPEN_CONCHA,
        ),
        AutoEqProfile(
            id = "ap4_jm1_neutral",
            name = "AirPods 4 (ANC) → Open-Concha Unmasked",
            modelKey = "airpods_4_anc",
            modelDisplayName = "AirPods 4 (ANC)",
            targetCurve = TargetCurve.JM1_NEUTRAL,
            preampDb = -1.7,
            bands = listOf(
                PeqBand(FilterType.PEAKING, 95.0, -1.6, 1.05),
                PeqBand(FilterType.PEAKING, 210.0, -2.4, 1.00),
                PeqBand(FilterType.PEAKING, 1400.0, -1.5, 1.20),
                PeqBand(FilterType.PEAKING, 2900.0, 1.4, 1.05),
                PeqBand(FilterType.PEAKING, 4800.0, 0.6, 1.15),
                PeqBand(FilterType.PEAKING, 7600.0, -2.2, 1.20),
                PeqBand(FilterType.HIGH_SHELF, 11500.0, -1.4, 0.71),
            ),
            sourceNote = "Rtings B&K 5128 ANC on (AutoEq, MIT), unmasked upper-bass open-concha reference",
            rawResponsePointsDb = RAW_AP4_ANC,
            targetResponsePointsDb = TARGET_OPEN_UNMASKED,
            couplingClass = AcousticCouplingClass.SEMI_OPEN_CONCHA,
        ),
        AutoEqProfile(
            id = "ap4_harman_2019",
            name = "AirPods 4 (ANC) → Open-Concha Punch",
            modelKey = "airpods_4_anc",
            modelDisplayName = "AirPods 4 (ANC)",
            targetCurve = TargetCurve.HARMAN_2019,
            preampDb = -1.6,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 65.0, -1.2, 0.71),
                PeqBand(FilterType.PEAKING, 115.0, 1.4, 1.15),
                PeqBand(FilterType.PEAKING, 230.0, -1.8, 1.05),
                PeqBand(FilterType.PEAKING, 1400.0, -1.0, 1.20),
                PeqBand(FilterType.PEAKING, 2800.0, 1.4, 1.05),
                PeqBand(FilterType.PEAKING, 7600.0, -1.4, 1.20),
                PeqBand(FilterType.HIGH_SHELF, 11500.0, -1.2, 0.71),
            ),
            sourceNote = "Rtings B&K 5128 ANC on (AutoEq, MIT), safe 115 Hz mid-bass punch with <65 Hz excursion guard",
            rawResponsePointsDb = RAW_AP4_ANC,
            targetResponsePointsDb = TARGET_OPEN_PUNCH,
            couplingClass = AcousticCouplingClass.SEMI_OPEN_CONCHA,
        ),
        AutoEqProfile(
            id = "ap4_smooth_treble",
            name = "AirPods 4 (ANC) → Open-Concha Smooth",
            modelKey = "airpods_4_anc",
            modelDisplayName = "AirPods 4 (ANC)",
            targetCurve = TargetCurve.SMOOTH_TREBLE,
            preampDb = -0.6,
            bands = listOf(
                PeqBand(FilterType.PEAKING, 110.0, -0.6, 1.05),
                PeqBand(FilterType.PEAKING, 210.0, -2.0, 1.00),
                PeqBand(FilterType.PEAKING, 1400.0, -1.2, 1.20),
                PeqBand(FilterType.PEAKING, 2700.0, 0.8, 1.00),
                PeqBand(FilterType.PEAKING, 5500.0, -1.2, 1.20),
                PeqBand(FilterType.PEAKING, 7800.0, -2.8, 1.20),
                PeqBand(FilterType.HIGH_SHELF, 11000.0, -2.4, 0.71),
            ),
            sourceNote = "Rtings B&K 5128 ANC on (AutoEq, MIT), fatigue-free open-concha treble smoothing",
            rawResponsePointsDb = RAW_AP4_ANC,
            targetResponsePointsDb = TARGET_OPEN_SMOOTH,
            couplingClass = AcousticCouplingClass.SEMI_OPEN_CONCHA,
        ),

        // --- AirPods (Open: 1 / 2 / 3 / 4 non-ANC) (Class II: SEMI_OPEN_CONCHA) ---
        AutoEqProfile(
            id = "open_jm1_tilt",
            name = "AirPods (Open) → Open-Concha Balanced",
            modelKey = "airpods_open",
            modelDisplayName = "AirPods (Open)",
            targetCurve = TargetCurve.JM1_TILT,
            preampDb = -1.9,
            bands = listOf(
                PeqBand(FilterType.PEAKING, 220.0, -1.9, 1.00),
                PeqBand(FilterType.PEAKING, 1350.0, -0.9, 1.15),
                PeqBand(FilterType.PEAKING, 2800.0, 1.4, 1.00),
                PeqBand(FilterType.PEAKING, 4600.0, 0.6, 1.15),
                PeqBand(FilterType.PEAKING, 7500.0, -1.4, 1.20),
                PeqBand(FilterType.HIGH_SHELF, 11500.0, -1.0, 0.71),
            ),
            sourceNote = "Passive open-chamber B&K 5128 concha estimate (0 dB <65 Hz boost, 220 Hz mud unmasking)",
            rawResponsePointsDb = RAW_AP_OPEN,
            targetResponsePointsDb = TARGET_OPEN_BALANCED,
            couplingClass = AcousticCouplingClass.SEMI_OPEN_CONCHA,
        ),
        AutoEqProfile(
            id = "open_jm1_neutral",
            name = "AirPods (Open) → Open-Concha Unmasked",
            modelKey = "airpods_open",
            modelDisplayName = "AirPods (Open)",
            targetCurve = TargetCurve.JM1_NEUTRAL,
            preampDb = -1.6,
            bands = listOf(
                PeqBand(FilterType.PEAKING, 100.0, -1.0, 1.05),
                PeqBand(FilterType.PEAKING, 220.0, -2.2, 1.00),
                PeqBand(FilterType.PEAKING, 1350.0, -1.3, 1.15),
                PeqBand(FilterType.PEAKING, 2900.0, 1.5, 1.05),
                PeqBand(FilterType.PEAKING, 7500.0, -1.8, 1.20),
                PeqBand(FilterType.HIGH_SHELF, 11500.0, -1.2, 0.71),
            ),
            sourceNote = "Passive open-chamber B&K 5128 unmasked concha reference",
            rawResponsePointsDb = RAW_AP_OPEN,
            targetResponsePointsDb = TARGET_OPEN_UNMASKED,
            couplingClass = AcousticCouplingClass.SEMI_OPEN_CONCHA,
        ),
        AutoEqProfile(
            id = "open_harman_2019",
            name = "AirPods (Open) → Open-Concha Punch",
            modelKey = "airpods_open",
            modelDisplayName = "AirPods (Open)",
            targetCurve = TargetCurve.HARMAN_2019,
            preampDb = -1.7,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 65.0, -1.2, 0.71),
                PeqBand(FilterType.PEAKING, 115.0, 1.4, 1.15),
                PeqBand(FilterType.PEAKING, 230.0, -1.7, 1.05),
                PeqBand(FilterType.PEAKING, 1350.0, -0.8, 1.15),
                PeqBand(FilterType.PEAKING, 2800.0, 1.5, 1.05),
                PeqBand(FilterType.PEAKING, 7500.0, -1.2, 1.20),
                PeqBand(FilterType.HIGH_SHELF, 11500.0, -1.0, 0.71),
            ),
            sourceNote = "Passive open-chamber B&K 5128 mid-bass punch with <65 Hz excursion guard",
            rawResponsePointsDb = RAW_AP_OPEN,
            targetResponsePointsDb = TARGET_OPEN_PUNCH,
            couplingClass = AcousticCouplingClass.SEMI_OPEN_CONCHA,
        ),
        AutoEqProfile(
            id = "open_smooth_treble",
            name = "AirPods (Open) → Open-Concha Smooth",
            modelKey = "airpods_open",
            modelDisplayName = "AirPods (Open)",
            targetCurve = TargetCurve.SMOOTH_TREBLE,
            preampDb = -0.7,
            bands = listOf(
                PeqBand(FilterType.PEAKING, 220.0, -1.9, 1.00),
                PeqBand(FilterType.PEAKING, 1350.0, -1.0, 1.15),
                PeqBand(FilterType.PEAKING, 2700.0, 0.9, 1.00),
                PeqBand(FilterType.PEAKING, 5400.0, -1.2, 1.20),
                PeqBand(FilterType.PEAKING, 7800.0, -2.6, 1.20),
                PeqBand(FilterType.HIGH_SHELF, 11000.0, -2.2, 0.71),
            ),
            sourceNote = "Passive open-chamber B&K 5128 fatigue-free smooth treble",
            rawResponsePointsDb = RAW_AP_OPEN,
            targetResponsePointsDb = TARGET_OPEN_SMOOTH,
            couplingClass = AcousticCouplingClass.SEMI_OPEN_CONCHA,
        ),

        // --- AirPods Max (Class III: OVER_EAR_CIRCUMAURAL) ---
        AutoEqProfile(
            id = "max_jm1_tilt",
            name = "AirPods Max → 5128 Over-Ear JM-1",
            modelKey = "airpods_max",
            modelDisplayName = "AirPods Max",
            targetCurve = TargetCurve.JM1_TILT,
            preampDb = -2.4,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 105.0, -1.2, 0.71),
                PeqBand(FilterType.PEAKING, 200.0, -1.0, 1.10),
                PeqBand(FilterType.PEAKING, 1200.0, -0.6, 1.20),
                PeqBand(FilterType.PEAKING, 2300.0, 1.9, 1.00),
                PeqBand(FilterType.PEAKING, 5600.0, 0.8, 1.00),
                PeqBand(FilterType.PEAKING, 8500.0, -2.2, 1.50),
                PeqBand(FilterType.HIGH_SHELF, 12000.0, -0.6, 0.75),
            ),
            sourceNote = "Rtings B&K 5128 (AutoEq, MIT), 5128 Over-Ear DF Tilt with 5.6 kHz pinna-notch immunity",
            rawResponsePointsDb = RAW_MAX,
            targetResponsePointsDb = TARGET_OE_5128_BALANCED,
            couplingClass = AcousticCouplingClass.OVER_EAR_CIRCUMAURAL,
        ),
        AutoEqProfile(
            id = "max_jm1_neutral",
            name = "AirPods Max → 5128 Over-Ear DF",
            modelKey = "airpods_max",
            modelDisplayName = "AirPods Max",
            targetCurve = TargetCurve.JM1_NEUTRAL,
            preampDb = -2.4,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 105.0, -3.0, 0.71),
                PeqBand(FilterType.PEAKING, 200.0, -0.8, 1.10),
                PeqBand(FilterType.PEAKING, 1250.0, -0.8, 1.20),
                PeqBand(FilterType.PEAKING, 2350.0, 1.9, 1.00),
                PeqBand(FilterType.PEAKING, 5600.0, 0.9, 1.00),
                PeqBand(FilterType.PEAKING, 8500.0, -2.8, 1.50),
                PeqBand(FilterType.HIGH_SHELF, 12000.0, -1.0, 0.75),
            ),
            sourceNote = "Rtings B&K 5128 (AutoEq, MIT), 5128 Over-Ear Studio DF with 5.6 kHz pinna-notch immunity",
            rawResponsePointsDb = RAW_MAX,
            targetResponsePointsDb = TARGET_OE_5128_REFERENCE,
            couplingClass = AcousticCouplingClass.OVER_EAR_CIRCUMAURAL,
        ),
        AutoEqProfile(
            id = "max_harman_2019",
            name = "AirPods Max → Olive-Clark 5128 OE",
            modelKey = "airpods_max",
            modelDisplayName = "AirPods Max",
            targetCurve = TargetCurve.HARMAN_2019,
            preampDb = -2.4,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 95.0, 0.5, 0.71),
                PeqBand(FilterType.PEAKING, 210.0, -1.2, 1.10),
                PeqBand(FilterType.PEAKING, 1200.0, -0.7, 1.20),
                PeqBand(FilterType.PEAKING, 2300.0, 1.9, 1.00),
                PeqBand(FilterType.PEAKING, 5600.0, 0.9, 1.00),
                PeqBand(FilterType.PEAKING, 8500.0, -2.0, 1.50),
                PeqBand(FilterType.HIGH_SHELF, 12000.0, -0.8, 0.75),
            ),
            sourceNote = "Rtings B&K 5128 (AutoEq, MIT), Olive & Clark (AES 2025) 5128 Over-Ear preference",
            rawResponsePointsDb = RAW_MAX,
            targetResponsePointsDb = TARGET_OE_OLIVE_CLARK_2025,
            couplingClass = AcousticCouplingClass.OVER_EAR_CIRCUMAURAL,
        ),
        AutoEqProfile(
            id = "max_smooth_treble",
            name = "AirPods Max → Over-Ear Smooth",
            modelKey = "airpods_max",
            modelDisplayName = "AirPods Max",
            targetCurve = TargetCurve.SMOOTH_TREBLE,
            preampDb = -2.3,
            bands = listOf(
                PeqBand(FilterType.LOW_SHELF, 105.0, -1.2, 0.71),
                PeqBand(FilterType.PEAKING, 200.0, -1.0, 1.10),
                PeqBand(FilterType.PEAKING, 2300.0, 1.8, 1.00),
                PeqBand(FilterType.PEAKING, 5600.0, 0.4, 1.00),
                PeqBand(FilterType.PEAKING, 8500.0, -3.4, 1.50),
                PeqBand(FilterType.HIGH_SHELF, 11500.0, -2.0, 0.75),
            ),
            sourceNote = "Rtings B&K 5128 (AutoEq, MIT), fatigue-free over-ear smooth treble",
            rawResponsePointsDb = RAW_MAX,
            targetResponsePointsDb = TARGET_OE_SMOOTH,
            couplingClass = AcousticCouplingClass.OVER_EAR_CIRCUMAURAL,
        ),
    )

    fun byId(id: String): AutoEqProfile? = all.find { it.id == id }

    fun forModel(modelKey: String): List<AutoEqProfile> =
        all.filter { it.modelKey == modelKey }.ifEmpty { all.filter { it.modelKey == "airpods_pro_2" } }

    fun defaultForModel(modelKey: String): AutoEqProfile =
        forModel(modelKey).firstOrNull { it.targetCurve == TargetCurve.JM1_TILT }
            ?: forModel(modelKey).first()
}
