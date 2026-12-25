package com.podspaw.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.podspaw.core.settings.AppSettings

/** True when the resolved theme is dark (after the user's theme-mode override). */
val LocalPiliDark = staticCompositionLocalOf { true }

val LocalYoinColors = staticCompositionLocalOf<ColorScheme?> { null }

@Stable
class PageBackdrop internal constructor(
    private val baseState: State<Color>,
    private val accentState: State<Color>,
) {
    val base: Color get() = baseState.value
    val accent: Color get() = accentState.value
}

val LocalPageBackdrop = staticCompositionLocalOf<PageBackdrop?> { null }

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
    dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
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
    val motionScheme = MotionScheme.expressive()
    val colorScheme = animateColorScheme(
        targetColorScheme = target,
        darkTheme = dark,
        motionScheme = motionScheme,
    )
    val base = animateColorAsState(
        targetValue = colorScheme.primary,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "podsBackdropBase",
    )
    val accentColor = animateColorAsState(
        targetValue = colorScheme.tertiary,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "podsBackdropAccent",
    )
    val backdrop = remember(base, accentColor) { PageBackdrop(base, accentColor) }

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
