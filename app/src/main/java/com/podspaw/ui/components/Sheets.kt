package com.podspaw.ui.components

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.podspaw.ui.theme.YoinMotion

/**
 * Edge-to-edge bottom sheets. Every sheet in the app uses [PodsModalBottomSheet] so its surface
 * runs under the navigation bar with unified spring motion (`YoinMotion.sheetMotionScheme`) and
 * restores the app's own motion scheme inside its content. Pad scrolling content's bottom with
 * [sheetBottomPadding] / [sheetContentPadding] (the last row clears the bar, the list scrolls
 * beneath it). Sheets with a text field keep `navigationBarsPadding().imePadding()` on their
 * column instead.
 */
val SheetInsets: @Composable () -> WindowInsets = { WindowInsets(0) }

/**
 * Unified modal bottom sheet wrapper injecting [YoinMotion.sheetMotionScheme] for the sheet shell
 * (smooth no-bounce rise, ~260–300 ms critically damped hide, synchronized scrim fade) while
 * restoring the outer [MaterialTheme.motionScheme] and [LocalTextStyle] inside [content].
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PodsModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    contentWindowInsets: @Composable () -> WindowInsets = SheetInsets,
    properties: ModalBottomSheetProperties = rememberSheetProperties(container = containerColor),
    dragHandle: (@Composable () -> Unit)? = { BottomSheetDefaults.DragHandle() },
    content: @Composable ColumnScope.() -> Unit,
) {
    val appMotion = MaterialTheme.motionScheme
    val outerTextStyle = LocalTextStyle.current
    MaterialTheme(motionScheme = YoinMotion.sheetMotionScheme) {
        CompositionLocalProvider(LocalTextStyle provides outerTextStyle) {
            ModalBottomSheet(
                onDismissRequest = onDismissRequest,
                modifier = modifier,
                sheetState = sheetState,
                containerColor = containerColor,
                contentWindowInsets = contentWindowInsets,
                properties = properties,
                dragHandle = dragHandle,
            ) {
                val sheetTextStyle = LocalTextStyle.current
                MaterialTheme(motionScheme = appMotion) {
                    CompositionLocalProvider(LocalTextStyle provides sheetTextStyle) {
                        content()
                    }
                }
            }
        }
    }
}

/** The navigation bar's height. */
@Composable
fun sheetNavBottom(): Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

/** Bottom padding for a sheet's content: [extra] plus the navigation bar. */
@Composable
fun sheetBottomPadding(extra: Dp = 24.dp): Dp = extra + sheetNavBottom()

/** [PaddingValues] for a sheet's list: horizontal / top as given, bottom clears the navigation bar. */
@Composable
fun sheetContentPadding(horizontal: Dp = 0.dp, top: Dp = 0.dp, bottom: Dp = 24.dp): PaddingValues =
    PaddingValues(start = horizontal, end = horizontal, top = top, bottom = sheetBottomPadding(bottom))

/**
 * Sheet window properties that match the page under it: status-bar icons as the page has
 * them (light over a black player strip or a dark cover), navigation-bar icons for the
 * sheet's own surface ([container], the sheet's default container unless overridden).
 */
@Composable
fun rememberSheetProperties(
    container: Color = MaterialTheme.colorScheme.surfaceContainerLow,
): ModalBottomSheetProperties {
    val activity = LocalActivity.current
    val view = LocalView.current
    val sheetIsLight = container.luminance() > 0.5f
    return remember(activity, view, sheetIsLight) {
        val window = activity?.window
        val lightStatus = window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars } ?: !sheetIsLight
        ModalBottomSheetProperties(
            isAppearanceLightStatusBars = lightStatus,
            isAppearanceLightNavigationBars = sheetIsLight,
        )
    }
}
