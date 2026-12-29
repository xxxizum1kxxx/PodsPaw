package com.podspaw.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.podspaw.core.settings.AppSettings

/** Yoin's three layout tiers (Compact < 600 <= Medium < 840 <= Expanded). */
enum class WidthClass { Compact, Medium, Expanded }

@Composable
fun widthClass(): WidthClass {
    val w = LocalConfiguration.current.screenWidthDp
    return when {
        w < 600 -> WidthClass.Compact
        w < 840 -> WidthClass.Medium
        else -> WidthClass.Expanded
    }
}

/** True on short landscape windows (e.g. a phone held sideways, height < 480dp). */
@Composable
fun isShortWindow(): Boolean = LocalConfiguration.current.screenHeightDp < 480

/**
 * Large windows put the shell's navigation in a side rail instead of the bottom bar: Expanded
 * width, or Medium width held sideways. Short windows (a phone on its side, under 480dp) keep the
 * bottom bar, as everything else does.
 */
fun sideRailFor(widthDp: Int, heightDp: Int): Boolean =
    heightDp >= 480 && (widthDp >= 840 || (widthDp >= 600 && widthDp > heightDp))

@Composable
fun useSideRail(): Boolean {
    val c = LocalConfiguration.current
    return sideRailFor(c.screenWidthDp, c.screenHeightDp)
}

/** The side rail's column. */
const val SideRailWidthDp = 88

/** Side rail placement preference (false = left, true = right). */
val SideRailRight: AppSettings.Key<Boolean> = AppSettings.register("side_rail_right", false)

/** Centers reading-width content (lists, text pages) on wide windows. */
fun Modifier.readingWidth(max: Dp = 840.dp): Modifier =
    this.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = max)

/** Keep controls clear of side navigation and cutouts. Lists already reserve the bottom inset. */
@Composable
internal fun Modifier.topAndSideInsets(): Modifier =
    windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))

/**
 * Space the shell's floating bar occupies at the bottom (0 on pushed pages).
 * Lists add it to their bottom content padding.
 */
val LocalBottomBarInset = staticCompositionLocalOf { 0.dp }
