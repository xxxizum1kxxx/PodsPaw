package com.podspaw.ui.shell

import androidx.activity.BackEventCompat
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import com.podspaw.ui.theme.BackMotionTokens
import com.podspaw.ui.theme.YoinMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal enum class SubNavPhase {
    IDLE,
    PUSHING,
    GESTURE_BACK,
    CANCELLING_BACK,
    COMMITTING_POP,
}

/** A single moving page reveals the main tab during both forward and back gestures. */
internal fun dashboardStageVisible(renderedLayers: Int, phase: SubNavPhase): Boolean =
    renderedLayers == 0 || renderedLayers == 1 && phase != SubNavPhase.IDLE

internal data class SubNavLayerPose(
    val scale: Float = 1f,
    val translationX: Float = 0f,
    val cornerRadiusDp: Float = 0f,
    val shadowElevationDp: Float = 0f,
    val borderAlpha: Float = 0f,
    val clip: Boolean = false,
)

internal data class SubNavBeneathPose(
    val translationX: Float = 0f,
    val scrimAlpha: Float = 0f,
)

internal object SubNavTransitionTokens {
    const val BeneathParallaxMaxDp = 40f
    const val CardShadowMaxDp = 16f
    const val PushShadowMaxDp = 12f
    const val CardExitOvershootDp = 24f
    const val MaxScrimAlphaDark = 0.28f
    const val MaxScrimAlphaLight = 0.18f
    const val CardBorderMaxAlpha = 0.45f
    const val ClipCornerThresholdDp = 0.05f
}

internal fun maxScrimAlpha(dark: Boolean): Float =
    if (dark) SubNavTransitionTokens.MaxScrimAlphaDark else SubNavTransitionTokens.MaxScrimAlphaLight

internal fun backSwipeDirection(swipeEdge: Int): Float =
    if (swipeEdge == BackEventCompat.EDGE_LEFT) 1f else -1f

internal fun computeGestureCardMaxShiftPx(widthPx: Float, marginPx: Float): Float =
    ((widthPx * (1f - BackMotionTokens.PopPageScaleTarget) / 2f) - marginPx).coerceAtLeast(0f)

internal fun computeForegroundPose(
    phase: SubNavPhase,
    gestureProgress: Float,
    transitionProgress: Float,
    commitStartGestureProgress: Float,
    swipeEdge: Int,
    widthPx: Float,
    density: Float,
): SubNavLayerPose = when (phase) {
    SubNavPhase.IDLE -> SubNavLayerPose()
    SubNavPhase.PUSHING -> {
        val p = transitionProgress.coerceIn(0f, 1f)
        SubNavLayerPose(
            scale = 1f,
            translationX = (1f - p) * widthPx,
            cornerRadiusDp = 0f,
            shadowElevationDp = (1f - p) * SubNavTransitionTokens.PushShadowMaxDp,
            borderAlpha = 0f,
            clip = false,
        )
    }
    SubNavPhase.GESTURE_BACK,
    SubNavPhase.CANCELLING_BACK,
    -> {
        val g = gestureProgress.coerceIn(0f, 1f)
        val dir = backSwipeDirection(swipeEdge)
        val maxShift = computeGestureCardMaxShiftPx(
            widthPx = widthPx,
            marginPx = BackMotionTokens.DisplayBoundsMargin.value * density,
        )
        val corner = BackMotionTokens.PopPageCornerRadius.value * g
        SubNavLayerPose(
            scale = 1f - g * (1f - BackMotionTokens.PopPageScaleTarget),
            translationX = dir * g * maxShift,
            cornerRadiusDp = corner,
            shadowElevationDp = SubNavTransitionTokens.CardShadowMaxDp * g,
            borderAlpha = SubNavTransitionTokens.CardBorderMaxAlpha * g,
            clip = corner > SubNavTransitionTokens.ClipCornerThresholdDp,
        )
    }
    SubNavPhase.COMMITTING_POP -> {
        val startG = commitStartGestureProgress.coerceIn(0f, 1f)
        val c = transitionProgress.coerceIn(0f, 1f)
        val dir = backSwipeDirection(swipeEdge)
        val maxShift = computeGestureCardMaxShiftPx(
            widthPx = widthPx,
            marginPx = BackMotionTokens.DisplayBoundsMargin.value * density,
        )
        val startScale = 1f - startG * (1f - BackMotionTokens.PopPageScaleTarget)
        val startTx = dir * startG * maxShift
        val startCorner = BackMotionTokens.PopPageCornerRadius.value * startG
        val startShadow = SubNavTransitionTokens.CardShadowMaxDp * startG
        val startBorder = SubNavTransitionTokens.CardBorderMaxAlpha * startG
        val endTx = dir * (widthPx + SubNavTransitionTokens.CardExitOvershootDp * density)
        SubNavLayerPose(
            scale = startScale,
            translationX = startTx + (endTx - startTx) * c,
            cornerRadiusDp = startCorner,
            shadowElevationDp = startShadow,
            borderAlpha = startBorder,
            clip = startCorner > SubNavTransitionTokens.ClipCornerThresholdDp,
        )
    }
}

internal fun computeBeneathPose(
    phase: SubNavPhase,
    gestureProgress: Float,
    transitionProgress: Float,
    commitStartGestureProgress: Float,
    swipeEdge: Int,
    dark: Boolean,
    density: Float,
): SubNavBeneathPose {
    val beneathMaxPx = SubNavTransitionTokens.BeneathParallaxMaxDp * density
    val maxScrim = maxScrimAlpha(dark)
    return when (phase) {
        SubNavPhase.IDLE -> SubNavBeneathPose()
        SubNavPhase.PUSHING -> {
            val p = transitionProgress.coerceIn(0f, 1f)
            SubNavBeneathPose(
                translationX = -p * beneathMaxPx,
                scrimAlpha = p * maxScrim,
            )
        }
        SubNavPhase.GESTURE_BACK,
        SubNavPhase.CANCELLING_BACK,
        -> {
            val g = gestureProgress.coerceIn(0f, 1f)
            val dir = backSwipeDirection(swipeEdge)
            SubNavBeneathPose(
                translationX = -dir * (1f - g) * beneathMaxPx,
                scrimAlpha = (1f - g) * maxScrim,
            )
        }
        SubNavPhase.COMMITTING_POP -> {
            val startG = commitStartGestureProgress.coerceIn(0f, 1f)
            val c = transitionProgress.coerceIn(0f, 1f)
            val dir = backSwipeDirection(swipeEdge)
            val startTx = -dir * (1f - startG) * beneathMaxPx
            val startScrim = (1f - startG) * maxScrim
            SubNavBeneathPose(
                translationX = startTx * (1f - c),
                scrimAlpha = startScrim * (1f - c),
            )
        }
    }
}

@Stable
internal class SubNavTransitionState(
    private val scope: CoroutineScope,
) {
    var phase by mutableStateOf(SubNavPhase.IDLE)
        private set

    var exitingDestination by mutableStateOf<SubDestination?>(null)
        private set

    var swipeEdge by mutableIntStateOf(BackEventCompat.EDGE_LEFT)
        private set

    var commitStartGestureProgress by mutableFloatStateOf(0f)
        private set

    val gestureAnimatable = Animatable(0f)
    val transitionAnimatable = Animatable(0f)

    private var activeJob: Job? = null

    fun beginPush(waitForControlsLayout: Boolean = false) {
        activeJob?.cancel()
        exitingDestination = null
        swipeEdge = BackEventCompat.EDGE_LEFT
        commitStartGestureProgress = 0f
        phase = SubNavPhase.PUSHING
        activeJob = scope.launch {
            gestureAnimatable.snapTo(0f)
            transitionAnimatable.snapTo(0f)
            // Cold composition of the controls list can cost several frames. Keep it offscreen
            // for the first layout and draw before starting the spring's clock.
            if (waitForControlsLayout) repeat(2) { withFrameNanos { } }
            transitionAnimatable.animateTo(1f, YoinMotion.pageTransitionSpring())
            phase = SubNavPhase.IDLE
        }
    }

    suspend fun onGestureProgress(rawProgress: Float, edge: Int) {
        if (phase != SubNavPhase.GESTURE_BACK) {
            activeJob?.cancel()
            activeJob = null
            exitingDestination = null
            phase = SubNavPhase.GESTURE_BACK
        }
        swipeEdge = edge
        val eased = YoinMotion.backGestureEasing.transform(rawProgress).coerceIn(0f, 1f)
        gestureAnimatable.snapTo(eased)
    }

    fun commitGestureBack(exiting: SubDestination, onPop: () -> Unit) {
        activeJob?.cancel()
        commitStartGestureProgress = gestureAnimatable.value.coerceIn(0f, 1f)
        exitingDestination = exiting
        phase = SubNavPhase.COMMITTING_POP
        onPop()
        activeJob = scope.launch {
            transitionAnimatable.snapTo(0f)
            transitionAnimatable.animateTo(1f, YoinMotion.pageTransitionSpring())
            exitingDestination = null
            gestureAnimatable.snapTo(0f)
            transitionAnimatable.snapTo(0f)
            phase = SubNavPhase.IDLE
        }
    }

    fun cancelGestureBack() {
        activeJob?.cancel()
        phase = SubNavPhase.CANCELLING_BACK
        activeJob = scope.launch {
            gestureAnimatable.animateTo(0f, YoinMotion.predictiveBackCancelSpring())
            phase = SubNavPhase.IDLE
        }
    }

    fun triggerButtonBack(exiting: SubDestination, onPop: () -> Unit) {
        activeJob?.cancel()
        swipeEdge = BackEventCompat.EDGE_LEFT
        commitStartGestureProgress = 0f
        exitingDestination = exiting
        phase = SubNavPhase.COMMITTING_POP
        onPop()
        activeJob = scope.launch {
            gestureAnimatable.snapTo(0f)
            transitionAnimatable.snapTo(0f)
            transitionAnimatable.animateTo(1f, YoinMotion.pageTransitionSpring())
            exitingDestination = null
            transitionAnimatable.snapTo(0f)
            phase = SubNavPhase.IDLE
        }
    }

    fun foregroundPose(widthPx: Float, density: Float): SubNavLayerPose = computeForegroundPose(
        phase = phase,
        gestureProgress = gestureAnimatable.value,
        transitionProgress = transitionAnimatable.value,
        commitStartGestureProgress = commitStartGestureProgress,
        swipeEdge = swipeEdge,
        widthPx = widthPx,
        density = density,
    )

    fun beneathPose(dark: Boolean, density: Float): SubNavBeneathPose = computeBeneathPose(
        phase = phase,
        gestureProgress = gestureAnimatable.value,
        transitionProgress = transitionAnimatable.value,
        commitStartGestureProgress = commitStartGestureProgress,
        swipeEdge = swipeEdge,
        dark = dark,
        density = density,
    )
}

@Composable
internal fun rememberSubNavTransitionState(): SubNavTransitionState {
    val scope = rememberCoroutineScope()
    return remember(scope) { SubNavTransitionState(scope) }
}
