package com.podspaw.ui.theme

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import com.podspaw.core.settings.AppSettings
import com.podspaw.protocol.ListeningMode

/** True when the resolved theme is dark (after the user's theme-mode override). */
val LocalPiliDark = staticCompositionLocalOf { true }

val LocalYoinColors = staticCompositionLocalOf<ColorScheme?> { null }

@Immutable
data class PageBackdrop(
    val base: Color,
    val accent: Color,
    val surfaceContainer: Color,
    val surface: Color,
    val dark: Boolean,
)

val LocalPageBackdrop = staticCompositionLocalOf<PageBackdrop?> { null }

/**
 * Semantic surface hierarchy helpers calibrated for both Expressive and System dynamic color schemes:
 * - Light mode: crisp elevated `surfaceContainerLowest` cards + subtle hairline border over soft tinted
 *   wash / `surfaceContainerLow` sub-pages (matching Android 16 Material 3 Expressive contrast).
 * - Dark mode: clear `surfaceContainerHigh` (+11 tones above `surface`) cards + `surfaceContainerHighest`
 *   nested controls so interactive surfaces never flatten into the backdrop.
 */
fun ColorScheme.cardContainerColor(dark: Boolean): Color =
    if (dark) surfaceContainerHigh else surfaceContainerLowest

fun ColorScheme.cardBorderColor(dark: Boolean): Color =
    outlineVariant.copy(alpha = if (dark) 0.28f else 0.50f)

fun ColorScheme.subPageBackgroundColor(dark: Boolean): Color =
    if (dark) surface else surfaceContainerLow

fun ColorScheme.nestedControlContainerColor(dark: Boolean): Color =
    if (dark) surfaceContainerHighest else surfaceContainer

/**
 * Computes a calm, mode-tinted [PageBackdrop] when [ancAuraTint] is enabled and headphones
 * are connected. Leaves [baseBackdrop] untouched when disconnected or disabled so the user's
 * chosen seed remains intact.
 *
 * Wash strength is intentionally restrained so foreground cards, [modeStageColors], and
 * [modeActivePillColors] remain unmistakably distinct against the backdrop in both Light and Dark.
 */
fun modeTintedBackdrop(
    baseBackdrop: PageBackdrop,
    listeningMode: ListeningMode,
    connected: Boolean,
    ancAuraTint: Boolean,
    scheme: ColorScheme,
): PageBackdrop {
    if (!ancAuraTint || !connected) return baseBackdrop
    val dark = baseBackdrop.dark
    return when (listeningMode) {
        ListeningMode.OFF -> baseBackdrop.copy(
            base = lerp(baseBackdrop.base, scheme.outline, 0.55f),
            accent = lerp(baseBackdrop.accent, scheme.outlineVariant, 0.62f),
            surfaceContainer = scheme.surfaceContainerLow,
        )
        ListeningMode.TRANSPARENCY -> {
            val wash = if (dark) Color(0xFF122C34) else Color(0xFFE6F6F7)
            val accentTint = if (dark) Color(0xFF42C4BA) else Color(0xFF1F878E)
            val accent = lerp(baseBackdrop.accent, accentTint, 0.38f)
            baseBackdrop.copy(
                base = lerp(baseBackdrop.base, accent, 0.20f),
                accent = accent,
                surfaceContainer = lerp(baseBackdrop.surfaceContainer, wash, 0.28f),
            )
        }
        ListeningMode.ADAPTIVE -> {
            val wash = if (dark) Color(0xFF201F40) else Color(0xFFEFEDFF)
            val accentTint = if (dark) Color(0xFF8F7DFF) else Color(0xFF5544BD)
            val accent = lerp(baseBackdrop.accent, accentTint, 0.36f)
            baseBackdrop.copy(
                base = lerp(baseBackdrop.base, accent, 0.18f),
                accent = accent,
                surfaceContainer = lerp(baseBackdrop.surfaceContainer, wash, 0.26f),
            )
        }
        ListeningMode.ANC -> {
            val wash = if (dark) Color(0xFF1C2248) else Color(0xFFEAEEFF)
            val accentTint = if (dark) Color(0xFF728CFF) else Color(0xFF3E4FA6)
            baseBackdrop.copy(
                base = baseBackdrop.base,
                accent = lerp(baseBackdrop.base, accentTint, 0.34f),
                surfaceContainer = lerp(baseBackdrop.surfaceContainer, wash, 0.26f),
            )
        }
    }
}

/**
 * Container and content colors for the 208dp Home breathing mode stage.
 * Tuned for a calm yet clearly silhouetted focal surface over [modeTintedBackdrop].
 */
fun modeStageColors(
    mode: ListeningMode,
    connected: Boolean,
    ancAuraTint: Boolean,
    scheme: ColorScheme,
    dark: Boolean,
): Pair<Color, Color> {
    if (!connected) {
        return (if (dark) scheme.surfaceContainerHigh else scheme.surfaceContainerHighest) to scheme.onSurfaceVariant
    }
    if (!ancAuraTint) {
        return if (mode == ListeningMode.OFF) {
            scheme.surfaceContainerHighest to scheme.onSurfaceVariant
        } else {
            scheme.primaryContainer to scheme.onPrimaryContainer
        }
    }
    return when (mode) {
        ListeningMode.OFF -> if (dark) Color(0xFF2F3347) to Color(0xFFDFE2F2) else Color(0xFFD8DCEB) to Color(0xFF242838)
        ListeningMode.TRANSPARENCY -> if (dark) Color(0xFF165E69) to Color(0xFFC7F7FB) else Color(0xFF96E3EC) to Color(0xFF00363C)
        ListeningMode.ADAPTIVE -> if (dark) Color(0xFF433A85) to Color(0xFFE9E4FF) else Color(0xFFCFC7FF) to Color(0xFF241A63)
        ListeningMode.ANC -> if (dark) Color(0xFF313E8E) to Color(0xFFE1E6FF) else Color(0xFFC6D0FF) to Color(0xFF15215C)
    }
}

/**
 * High-emphasis container and content colors for the active listening-mode button pill.
 * Uses M3 primary-tone contrast (deep fill + white ink in Light; bright fill + deep ink in Dark)
 * so the active mode is unmistakable against both Expressive and System backdrops.
 */
fun modeActivePillColors(
    mode: ListeningMode,
    connected: Boolean,
    ancAuraTint: Boolean,
    scheme: ColorScheme,
    dark: Boolean,
): Pair<Color, Color> {
    if (!connected) {
        return scheme.surfaceContainerHighest to scheme.onSurfaceVariant
    }
    if (!ancAuraTint) {
        return if (mode == ListeningMode.OFF) {
            scheme.secondary to scheme.onSecondary
        } else {
            scheme.primary to scheme.onPrimary
        }
    }
    return when (mode) {
        ListeningMode.OFF -> if (dark) Color(0xFFC3C7DC) to Color(0xFF1C2030) else Color(0xFF474B60) to Color(0xFFFFFFFF)
        ListeningMode.TRANSPARENCY -> if (dark) Color(0xFF5DD8E5) to Color(0xFF00363D) else Color(0xFF006874) to Color(0xFFFFFFFF)
        ListeningMode.ADAPTIVE -> if (dark) Color(0xFFC0B2FF) to Color(0xFF221362) else Color(0xFF5541C2) to Color(0xFFFFFFFF)
        ListeningMode.ANC -> if (dark) Color(0xFFA3B4FF) to Color(0xFF101D5A) else Color(0xFF3949AB) to Color(0xFFFFFFFF)
    }
}

@Composable
fun podsIsDark(): Boolean {
    val mode by AppSettings.themeMode.state.collectAsState()
    return when (mode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
}

internal fun appColorScheme(
    context: Context,
    dark: Boolean,
    dynamic: Boolean,
    style: Int,
    seed: Int,
    accent: Int,
    wallpaper: SeedPair?,
): ColorScheme = when {
    wallpaper != null -> ExpressiveColorSchemeFactory.fromSeeds(wallpaper.primary, wallpaper.accent, dark)
    dynamic ->
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    style == ThemeSettings.StyleSystem -> ExpressiveColorSchemeFactory.fromSeedSystem(seed, dark)
    else -> ExpressiveColorSchemeFactory.fromSeeds(seed, accent, dark)
}

@Composable
fun PodsTheme(
    darkOverride: Boolean? = null,
    seedOverride: Int? = null,
    accentOverride: Int? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val dark = darkOverride ?: podsIsDark()
    val dynamic by AppSettings.dynamicColor.state.collectAsState()
    val seed by AppSettings.seedColor.state.collectAsState()
    val accent by ThemeSettings.accentSeed.state.collectAsState()
    val style by ThemeSettings.colorStyle.state.collectAsState()
    val wantsWallpaper = seedOverride == null && dynamic && style == ThemeSettings.StyleExpressive
    val wallpaper = rememberWallpaperSeeds(enabled = wantsWallpaper)

    val target: ColorScheme = remember(
        context, dark, dynamic, style, seed, accent, wallpaper, seedOverride, accentOverride
    ) {
        if (seedOverride != null) {
            ExpressiveColorSchemeFactory.fromSeeds(seedOverride, accentOverride, dark)
        } else {
            appColorScheme(context, dark, dynamic, style, seed, accent, wallpaper)
        }
    }
    val motionScheme = YoinMotion.expressiveMotionScheme
    val colorScheme = animateColorScheme(
        targetColorScheme = target,
        darkTheme = dark,
        motionScheme = motionScheme,
    )
    val backdrop = remember(
        target.primary,
        target.tertiary,
        target.surfaceContainer,
        target.surface,
        dark,
    ) {
        PageBackdrop(
            base = target.primary,
            accent = target.tertiary,
            surfaceContainer = target.surfaceContainer,
            surface = target.surface,
            dark = dark,
        )
    }
    val baseHaptics = LocalHapticFeedback.current
    val gatedHaptics = remember(baseHaptics) {
        if (baseHaptics is GatedHapticFeedback) {
            baseHaptics
        } else {
            GatedHapticFeedback(baseHaptics) { AppSettings.hapticFeedbackEnabled.value }
        }
    }

    CompositionLocalProvider(
        LocalYoinColors provides colorScheme,
        LocalPiliDark provides dark,
        LocalPageBackdrop provides backdrop,
        LocalHapticFeedback provides gatedHaptics,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            motionScheme = motionScheme,
            shapes = YoinShapes,
            typography = YoinTypography,
        ) {
            CompositionLocalProvider(
                LocalContentColor provides colorScheme.onSurface,
                content = content,
            )
        }
    }
}

internal class GatedHapticFeedback(
    private val delegate: HapticFeedback,
    private val isEnabled: () -> Boolean,
) : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        if (isEnabled()) {
            delegate.performHapticFeedback(hapticFeedbackType)
        }
    }
}
