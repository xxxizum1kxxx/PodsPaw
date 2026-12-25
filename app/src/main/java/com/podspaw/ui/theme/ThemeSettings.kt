package com.podspaw.ui.theme

import com.podspaw.core.settings.AppSettings

object ThemeSettings {
    const val StyleExpressive = 0
    const val StyleSystem = 1

    val colorStyle: AppSettings.Key<Int> = AppSettings.register("color_style", StyleExpressive)
    val accentSeed: AppSettings.Key<Int> = AppSettings.register("accent_seed", 0xFF39A0A8.toInt())

    val presetSeeds: List<Int> = listOf(
        0xFF5B6BC0.toInt(), // Periwinkle indigo (PodsPaw signature)
        0xFF39A0A8.toInt(), // Lagoon teal
        0xFF2D7FF9.toInt(), // Clear sky
        0xFF6E56CF.toInt(), // Soft violet
        0xFF0E9F6E.toInt(), // Mint sage
        0xFFE6774C.toInt(), // Warm apricot
        0xFFD65A8A.toInt(), // Berry blush
    )
}
