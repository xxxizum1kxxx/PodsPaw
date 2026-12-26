package com.podspaw.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import dynamiccolor.ColorSpec
import dynamiccolor.DynamicScheme
import dynamiccolor.Variant
import hct.Hct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import palettes.TonalPalette
import scheme.SchemeExpressive

class ColorSchemeRefactorTest {

    @Test
    fun fromSeedMatchesDarkAndLightBuilderTokens() {
        val seeds = listOf(0xFF6750A4.toInt(), 0xFF006D3B.toInt(), 0xFFB3261E.toInt())
        val contrasts = listOf(0.0, 0.5)

        for (seed in seeds) {
            for (contrast in contrasts) {
                for (isDark in listOf(true, false)) {
                    val actual = ExpressiveColorSchemeFactory.fromSeed(
                        seedArgb = seed,
                        isDark = isDark,
                        contrastLevel = contrast,
                    )
                    val dynamicScheme = SchemeExpressive(
                        sourceColorHct = Hct.fromInt(seed),
                        isDark = isDark,
                        contrastLevel = contrast,
                        specVersion = ColorSpec.SpecVersion.SPEC_2025,
                        platform = DynamicScheme.Platform.PHONE,
                    )
                    val expected = referenceColorScheme(dynamicScheme, isDark)
                    assertAll48TokensEqual(expected, actual)
                }
            }
        }
    }

    @Test
    fun fromSeedsWithDistinctAccentMatchesDarkAndLightBuilderTokens() {
        val primarySeed = 0xFF1A73E8.toInt()
        val distinctAccent = 0xFFE91E63.toInt()
        val greyAccent = 0xFF808080.toInt()

        for (isDark in listOf(true, false)) {
            val actual = ExpressiveColorSchemeFactory.fromSeeds(
                primarySeedArgb = primarySeed,
                accentSeedArgb = distinctAccent,
                isDark = isDark,
            )
            val base = SchemeExpressive(
                sourceColorHct = Hct.fromInt(primarySeed),
                isDark = isDark,
                contrastLevel = 0.0,
                specVersion = ColorSpec.SpecVersion.SPEC_2025,
                platform = DynamicScheme.Platform.PHONE,
            )
            val customScheme = DynamicScheme(
                sourceColorHct = base.sourceColorHct,
                variant = Variant.EXPRESSIVE,
                isDark = isDark,
                contrastLevel = 0.0,
                platform = DynamicScheme.Platform.PHONE,
                specVersion = ColorSpec.SpecVersion.SPEC_2025,
                primaryPalette = base.primaryPalette,
                secondaryPalette = base.secondaryPalette,
                tertiaryPalette = TonalPalette.fromHueAndChroma(Hct.fromInt(distinctAccent).hue, 48.0),
                neutralPalette = base.neutralPalette,
                neutralVariantPalette = base.neutralVariantPalette,
                errorPalette = base.errorPalette,
            )
            assertAll48TokensEqual(referenceColorScheme(customScheme, isDark), actual)

            val singleSeed = ExpressiveColorSchemeFactory.fromSeed(primarySeed, isDark = isDark)
            assertNotEquals(singleSeed.tertiary, actual.tertiary)

            val greyFallback = ExpressiveColorSchemeFactory.fromSeeds(
                primarySeedArgb = primarySeed,
                accentSeedArgb = greyAccent,
                isDark = isDark,
            )
            assertAll48TokensEqual(singleSeed, greyFallback)
        }
    }

    @Test
    fun lerpColorSchemeMatchesDarkAndLightBuilderTokens() {
        val darkFrom = ExpressiveColorSchemeFactory.fromSeeds(
            primarySeedArgb = 0xFF6750A4.toInt(),
            accentSeedArgb = 0xFF00BFA5.toInt(),
            isDark = true,
        )
        val darkTo = ExpressiveColorSchemeFactory.fromSeeds(
            primarySeedArgb = 0xFFE65100.toInt(),
            accentSeedArgb = 0xFF2962FF.toInt(),
            isDark = true,
        )
        val lightFrom = ExpressiveColorSchemeFactory.fromSeeds(
            primarySeedArgb = 0xFF6750A4.toInt(),
            accentSeedArgb = 0xFF00BFA5.toInt(),
            isDark = false,
        )
        val lightTo = ExpressiveColorSchemeFactory.fromSeeds(
            primarySeedArgb = 0xFFE65100.toInt(),
            accentSeedArgb = 0xFF2962FF.toInt(),
            isDark = false,
        )

        val pairs = listOf(
            darkFrom to darkTo,
            lightFrom to lightTo,
            darkFrom to lightTo,
            lightFrom to darkTo,
        )
        val fractions = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)

        for ((from, to) in pairs) {
            assertAll48TokensEqual(from, lerpColorScheme(from, to, 0f))
            assertAll48TokensEqual(to, lerpColorScheme(from, to, 1f))

            for (fraction in fractions) {
                val actual = lerpColorScheme(from, to, fraction)
                assertAll48TokensEqual(referenceLerpColorScheme(from, to, fraction, isDark = true), actual)
                assertAll48TokensEqual(referenceLerpColorScheme(from, to, fraction, isDark = false), actual)
            }
        }
    }

    private fun referenceColorScheme(scheme: DynamicScheme, isDark: Boolean): ColorScheme =
        if (isDark) {
            darkColorScheme(
                primary = Color(scheme.primary),
                onPrimary = Color(scheme.onPrimary),
                primaryContainer = Color(scheme.primaryContainer),
                onPrimaryContainer = Color(scheme.onPrimaryContainer),
                inversePrimary = Color(scheme.inversePrimary),
                secondary = Color(scheme.secondary),
                onSecondary = Color(scheme.onSecondary),
                secondaryContainer = Color(scheme.secondaryContainer),
                onSecondaryContainer = Color(scheme.onSecondaryContainer),
                tertiary = Color(scheme.tertiary),
                onTertiary = Color(scheme.onTertiary),
                tertiaryContainer = Color(scheme.tertiaryContainer),
                onTertiaryContainer = Color(scheme.onTertiaryContainer),
                background = Color(scheme.background),
                onBackground = Color(scheme.onBackground),
                surface = Color(scheme.surface),
                onSurface = Color(scheme.onSurface),
                surfaceVariant = Color(scheme.surfaceVariant),
                onSurfaceVariant = Color(scheme.onSurfaceVariant),
                surfaceTint = Color(scheme.surfaceTint),
                inverseSurface = Color(scheme.inverseSurface),
                inverseOnSurface = Color(scheme.inverseOnSurface),
                error = Color(scheme.error),
                onError = Color(scheme.onError),
                errorContainer = Color(scheme.errorContainer),
                onErrorContainer = Color(scheme.onErrorContainer),
                outline = Color(scheme.outline),
                outlineVariant = Color(scheme.outlineVariant),
                scrim = Color(scheme.scrim),
                surfaceBright = Color(scheme.surfaceBright),
                surfaceDim = Color(scheme.surfaceDim),
                surfaceContainer = Color(scheme.surfaceContainer),
                surfaceContainerHigh = Color(scheme.surfaceContainerHigh),
                surfaceContainerHighest = Color(scheme.surfaceContainerHighest),
                surfaceContainerLow = Color(scheme.surfaceContainerLow),
                surfaceContainerLowest = Color(scheme.surfaceContainerLowest),
                primaryFixed = Color(scheme.primaryFixed),
                primaryFixedDim = Color(scheme.primaryFixedDim),
                onPrimaryFixed = Color(scheme.onPrimaryFixed),
                onPrimaryFixedVariant = Color(scheme.onPrimaryFixedVariant),
                secondaryFixed = Color(scheme.secondaryFixed),
                secondaryFixedDim = Color(scheme.secondaryFixedDim),
                onSecondaryFixed = Color(scheme.onSecondaryFixed),
                onSecondaryFixedVariant = Color(scheme.onSecondaryFixedVariant),
                tertiaryFixed = Color(scheme.tertiaryFixed),
                tertiaryFixedDim = Color(scheme.tertiaryFixedDim),
                onTertiaryFixed = Color(scheme.onTertiaryFixed),
                onTertiaryFixedVariant = Color(scheme.onTertiaryFixedVariant),
            )
        } else {
            lightColorScheme(
                primary = Color(scheme.primary),
                onPrimary = Color(scheme.onPrimary),
                primaryContainer = Color(scheme.primaryContainer),
                onPrimaryContainer = Color(scheme.onPrimaryContainer),
                inversePrimary = Color(scheme.inversePrimary),
                secondary = Color(scheme.secondary),
                onSecondary = Color(scheme.onSecondary),
                secondaryContainer = Color(scheme.secondaryContainer),
                onSecondaryContainer = Color(scheme.onSecondaryContainer),
                tertiary = Color(scheme.tertiary),
                onTertiary = Color(scheme.onTertiary),
                tertiaryContainer = Color(scheme.tertiaryContainer),
                onTertiaryContainer = Color(scheme.onTertiaryContainer),
                background = Color(scheme.background),
                onBackground = Color(scheme.onBackground),
                surface = Color(scheme.surface),
                onSurface = Color(scheme.onSurface),
                surfaceVariant = Color(scheme.surfaceVariant),
                onSurfaceVariant = Color(scheme.onSurfaceVariant),
                surfaceTint = Color(scheme.surfaceTint),
                inverseSurface = Color(scheme.inverseSurface),
                inverseOnSurface = Color(scheme.inverseOnSurface),
                error = Color(scheme.error),
                onError = Color(scheme.onError),
                errorContainer = Color(scheme.errorContainer),
                onErrorContainer = Color(scheme.onErrorContainer),
                outline = Color(scheme.outline),
                outlineVariant = Color(scheme.outlineVariant),
                scrim = Color(scheme.scrim),
                surfaceBright = Color(scheme.surfaceBright),
                surfaceDim = Color(scheme.surfaceDim),
                surfaceContainer = Color(scheme.surfaceContainer),
                surfaceContainerHigh = Color(scheme.surfaceContainerHigh),
                surfaceContainerHighest = Color(scheme.surfaceContainerHighest),
                surfaceContainerLow = Color(scheme.surfaceContainerLow),
                surfaceContainerLowest = Color(scheme.surfaceContainerLowest),
                primaryFixed = Color(scheme.primaryFixed),
                primaryFixedDim = Color(scheme.primaryFixedDim),
                onPrimaryFixed = Color(scheme.onPrimaryFixed),
                onPrimaryFixedVariant = Color(scheme.onPrimaryFixedVariant),
                secondaryFixed = Color(scheme.secondaryFixed),
                secondaryFixedDim = Color(scheme.secondaryFixedDim),
                onSecondaryFixed = Color(scheme.onSecondaryFixed),
                onSecondaryFixedVariant = Color(scheme.onSecondaryFixedVariant),
                tertiaryFixed = Color(scheme.tertiaryFixed),
                tertiaryFixedDim = Color(scheme.tertiaryFixedDim),
                onTertiaryFixed = Color(scheme.onTertiaryFixed),
                onTertiaryFixedVariant = Color(scheme.onTertiaryFixedVariant),
            )
        }

    private fun referenceLerpColorScheme(
        from: ColorScheme,
        to: ColorScheme,
        fraction: Float,
        isDark: Boolean,
    ): ColorScheme {
        fun t(select: (ColorScheme) -> Color): Color = lerp(select(from), select(to), fraction)
        return if (isDark) {
            darkColorScheme(
                primary = t { it.primary },
                onPrimary = t { it.onPrimary },
                primaryContainer = t { it.primaryContainer },
                onPrimaryContainer = t { it.onPrimaryContainer },
                inversePrimary = t { it.inversePrimary },
                secondary = t { it.secondary },
                onSecondary = t { it.onSecondary },
                secondaryContainer = t { it.secondaryContainer },
                onSecondaryContainer = t { it.onSecondaryContainer },
                tertiary = t { it.tertiary },
                onTertiary = t { it.onTertiary },
                tertiaryContainer = t { it.tertiaryContainer },
                onTertiaryContainer = t { it.onTertiaryContainer },
                background = t { it.background },
                onBackground = t { it.onBackground },
                surface = t { it.surface },
                onSurface = t { it.onSurface },
                surfaceVariant = t { it.surfaceVariant },
                onSurfaceVariant = t { it.onSurfaceVariant },
                surfaceTint = t { it.surfaceTint },
                inverseSurface = t { it.inverseSurface },
                inverseOnSurface = t { it.inverseOnSurface },
                error = t { it.error },
                onError = t { it.onError },
                errorContainer = t { it.errorContainer },
                onErrorContainer = t { it.onErrorContainer },
                outline = t { it.outline },
                outlineVariant = t { it.outlineVariant },
                scrim = t { it.scrim },
                surfaceBright = t { it.surfaceBright },
                surfaceDim = t { it.surfaceDim },
                surfaceContainer = t { it.surfaceContainer },
                surfaceContainerHigh = t { it.surfaceContainerHigh },
                surfaceContainerHighest = t { it.surfaceContainerHighest },
                surfaceContainerLow = t { it.surfaceContainerLow },
                surfaceContainerLowest = t { it.surfaceContainerLowest },
                primaryFixed = t { it.primaryFixed },
                primaryFixedDim = t { it.primaryFixedDim },
                onPrimaryFixed = t { it.onPrimaryFixed },
                onPrimaryFixedVariant = t { it.onPrimaryFixedVariant },
                secondaryFixed = t { it.secondaryFixed },
                secondaryFixedDim = t { it.secondaryFixedDim },
                onSecondaryFixed = t { it.onSecondaryFixed },
                onSecondaryFixedVariant = t { it.onSecondaryFixedVariant },
                tertiaryFixed = t { it.tertiaryFixed },
                tertiaryFixedDim = t { it.tertiaryFixedDim },
                onTertiaryFixed = t { it.onTertiaryFixed },
                onTertiaryFixedVariant = t { it.onTertiaryFixedVariant },
            )
        } else {
            lightColorScheme(
                primary = t { it.primary },
                onPrimary = t { it.onPrimary },
                primaryContainer = t { it.primaryContainer },
                onPrimaryContainer = t { it.onPrimaryContainer },
                inversePrimary = t { it.inversePrimary },
                secondary = t { it.secondary },
                onSecondary = t { it.onSecondary },
                secondaryContainer = t { it.secondaryContainer },
                onSecondaryContainer = t { it.onSecondaryContainer },
                tertiary = t { it.tertiary },
                onTertiary = t { it.onTertiary },
                tertiaryContainer = t { it.tertiaryContainer },
                onTertiaryContainer = t { it.onTertiaryContainer },
                background = t { it.background },
                onBackground = t { it.onBackground },
                surface = t { it.surface },
                onSurface = t { it.onSurface },
                surfaceVariant = t { it.surfaceVariant },
                onSurfaceVariant = t { it.onSurfaceVariant },
                surfaceTint = t { it.surfaceTint },
                inverseSurface = t { it.inverseSurface },
                inverseOnSurface = t { it.inverseOnSurface },
                error = t { it.error },
                onError = t { it.onError },
                errorContainer = t { it.errorContainer },
                onErrorContainer = t { it.onErrorContainer },
                outline = t { it.outline },
                outlineVariant = t { it.outlineVariant },
                scrim = t { it.scrim },
                surfaceBright = t { it.surfaceBright },
                surfaceDim = t { it.surfaceDim },
                surfaceContainer = t { it.surfaceContainer },
                surfaceContainerHigh = t { it.surfaceContainerHigh },
                surfaceContainerHighest = t { it.surfaceContainerHighest },
                surfaceContainerLow = t { it.surfaceContainerLow },
                surfaceContainerLowest = t { it.surfaceContainerLowest },
                primaryFixed = t { it.primaryFixed },
                primaryFixedDim = t { it.primaryFixedDim },
                onPrimaryFixed = t { it.onPrimaryFixed },
                onPrimaryFixedVariant = t { it.onPrimaryFixedVariant },
                secondaryFixed = t { it.secondaryFixed },
                secondaryFixedDim = t { it.secondaryFixedDim },
                onSecondaryFixed = t { it.onSecondaryFixed },
                onSecondaryFixedVariant = t { it.onSecondaryFixedVariant },
                tertiaryFixed = t { it.tertiaryFixed },
                tertiaryFixedDim = t { it.tertiaryFixedDim },
                onTertiaryFixed = t { it.onTertiaryFixed },
                onTertiaryFixedVariant = t { it.onTertiaryFixedVariant },
            )
        }
    }

    private fun assertAll48TokensEqual(expected: ColorScheme, actual: ColorScheme) {
        val tokens: List<Pair<String, (ColorScheme) -> Color>> = listOf(
            "primary" to { it.primary },
            "onPrimary" to { it.onPrimary },
            "primaryContainer" to { it.primaryContainer },
            "onPrimaryContainer" to { it.onPrimaryContainer },
            "inversePrimary" to { it.inversePrimary },
            "secondary" to { it.secondary },
            "onSecondary" to { it.onSecondary },
            "secondaryContainer" to { it.secondaryContainer },
            "onSecondaryContainer" to { it.onSecondaryContainer },
            "tertiary" to { it.tertiary },
            "onTertiary" to { it.onTertiary },
            "tertiaryContainer" to { it.tertiaryContainer },
            "onTertiaryContainer" to { it.onTertiaryContainer },
            "background" to { it.background },
            "onBackground" to { it.onBackground },
            "surface" to { it.surface },
            "onSurface" to { it.onSurface },
            "surfaceVariant" to { it.surfaceVariant },
            "onSurfaceVariant" to { it.onSurfaceVariant },
            "surfaceTint" to { it.surfaceTint },
            "inverseSurface" to { it.inverseSurface },
            "inverseOnSurface" to { it.inverseOnSurface },
            "error" to { it.error },
            "onError" to { it.onError },
            "errorContainer" to { it.errorContainer },
            "onErrorContainer" to { it.onErrorContainer },
            "outline" to { it.outline },
            "outlineVariant" to { it.outlineVariant },
            "scrim" to { it.scrim },
            "surfaceBright" to { it.surfaceBright },
            "surfaceDim" to { it.surfaceDim },
            "surfaceContainer" to { it.surfaceContainer },
            "surfaceContainerHigh" to { it.surfaceContainerHigh },
            "surfaceContainerHighest" to { it.surfaceContainerHighest },
            "surfaceContainerLow" to { it.surfaceContainerLow },
            "surfaceContainerLowest" to { it.surfaceContainerLowest },
            "primaryFixed" to { it.primaryFixed },
            "primaryFixedDim" to { it.primaryFixedDim },
            "onPrimaryFixed" to { it.onPrimaryFixed },
            "onPrimaryFixedVariant" to { it.onPrimaryFixedVariant },
            "secondaryFixed" to { it.secondaryFixed },
            "secondaryFixedDim" to { it.secondaryFixedDim },
            "onSecondaryFixed" to { it.onSecondaryFixed },
            "onSecondaryFixedVariant" to { it.onSecondaryFixedVariant },
            "tertiaryFixed" to { it.tertiaryFixed },
            "tertiaryFixedDim" to { it.tertiaryFixedDim },
            "onTertiaryFixed" to { it.onTertiaryFixed },
            "onTertiaryFixedVariant" to { it.onTertiaryFixedVariant },
        )
        assertEquals(48, tokens.size)
        for ((name, selector) in tokens) {
            assertEquals("Token '$name' mismatch", selector(expected), selector(actual))
        }
    }
}
