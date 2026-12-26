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
import androidx.compose.ui.platform.LocalContext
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
 * Computes a calm, mode-tinted [PageBackdrop] when [ancAuraTint] is enabled and headphones
 * are connected. Leaves [baseBackdrop] untouched when disconnected or disabled so the user's
 * chosen seed remains intact.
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
            base = lerp(baseBackdrop.base, scheme.outline, 0.65f),
            accent = lerp(baseBackdrop.accent, scheme.outlineVariant, 0.72f),
            surfaceContainer = scheme.surfaceContainerLow,
        )
        ListeningMode.TRANSPARENCY -> {
            val wash = if (dark) Color(0xFF173A44) else Color(0xFFDDF4F5)
            val accentTint = if (dark) Color(0xFF4FD1C5) else Color(0xFF28969D)
            val accent = lerp(baseBackdrop.accent, accentTint, 0.55f)
            baseBackdrop.copy(
                base = lerp(baseBackdrop.base, accent, 0.35f),
                accent = accent,
                surfaceContainer = lerp(baseBackdrop.surfaceContainer, wash, 0.65f),
            )
        }
        ListeningMode.ADAPTIVE -> {
            val wash = if (dark) Color(0xFF2B2A55) else Color(0xFFE7E4FF)
            val accentTint = if (dark) Color(0xFF9F8CFF) else Color(0xFF5B4BC4)
            val accent = lerp(baseBackdrop.accent, accentTint, 0.50f)
            baseBackdrop.copy(
                base = lerp(baseBackdrop.base, accent, 0.30f),
                accent = accent,
                surfaceContainer = lerp(baseBackdrop.surfaceContainer, wash, 0.60f),
            )
        }
        ListeningMode.ANC -> {
            val wash = if (dark) Color(0xFF262C5C) else Color(0xFFE1E5FF)
            val accentTint = if (dark) Color(0xFF7D96FF) else Color(0xFF4656A8)
            baseBackdrop.copy(
                base = baseBackdrop.base,
                accent = lerp(baseBackdrop.base, accentTint, 0.45f),
                surfaceContainer = lerp(baseBackdrop.surfaceContainer, wash, 0.55f),
            )
        }
    }
}

/**
 * Container and content colors for the Home breathing mode stage and active mode segment.
 */
fun modeStageColors(
    mode: ListeningMode,
    connected: Boolean,
    ancAuraTint: Boolean,
    scheme: ColorScheme,
    dark: Boolean,
): Pair<Color, Color> {
    if (!connected) {
        return scheme.surfaceContainerHigh to scheme.onSurfaceVariant
    }
    if (!ancAuraTint) {
        return if (mode == ListeningMode.OFF) {
            scheme.surfaceContainerHigh to scheme.onSurfaceVariant
        } else {
            scheme.primaryContainer to scheme.onPrimaryContainer
        }
    }
    return when (mode) {
        ListeningMode.OFF -> if (dark) Color(0xFF2E3142) to Color(0xFFD5D8EA) else Color(0xFFE1E3EE) to Color(0xFF2D3042)
        ListeningMode.TRANSPARENCY -> if (dark) Color(0xFF1E5A63) to Color(0xFFBFF2F5) else Color(0xFFC4EEF0) to Color(0xFF0E3F45)
        ListeningMode.ADAPTIVE -> if (dark) Color(0xFF46407D) to Color(0xFFE3DEFF) else Color(0xFFDCD8FF) to Color(0xFF2A2462)
        ListeningMode.ANC -> if (dark) Color(0xFF36418A) to Color(0xFFDDE1FF) else Color(0xFFD9DEFF) to Color(0xFF18245E)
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
    seed: Int,
    accent: Int,
    wallpaper: SeedPair?,
): ColorScheme = when {
    wallpaper != null -> ExpressiveColorSchemeFactory.fromSeeds(wallpaper.primary, wallpaper.accent, dark)
    dynamic ->
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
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
            appColorScheme(context, dark, dynamic, seed, accent, wallpaper)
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

    CompositionLocalProvider(
        LocalYoinColors provides colorScheme,
        LocalPiliDark provides dark,
        LocalPageBackdrop provides backdrop,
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
