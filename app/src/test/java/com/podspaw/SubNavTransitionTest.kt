package com.podspaw

import androidx.activity.BackEventCompat
import androidx.compose.animation.core.SpringSpec
import com.podspaw.ui.shell.SubNavPhase
import com.podspaw.ui.shell.SubNavTransitionTokens
import com.podspaw.ui.shell.computeBeneathPose
import com.podspaw.ui.shell.computeForegroundPose
import com.podspaw.ui.shell.computeGestureCardMaxShiftPx
import com.podspaw.ui.shell.dashboardStageVisible
import com.podspaw.ui.shell.maxScrimAlpha
import com.podspaw.ui.theme.BackMotionTokens
import com.podspaw.ui.theme.YoinMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class SubNavTransitionTest {

    @Test
    fun onlyAnExposedDashboardKeepsTheBluetoothModeStageMoving() {
        for (phase in SubNavPhase.entries) {
            // The last controls layer can disappear immediately on reader loss.
            assertTrue(dashboardStageVisible(0, phase))
            assertEquals(phase != SubNavPhase.IDLE, dashboardStageVisible(1, phase))
            // Moving a nested page exposes its parent, never the dashboard.
            assertFalse(dashboardStageVisible(2, phase))
            assertFalse(dashboardStageVisible(3, phase))
        }
    }

    private fun projectRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(4) {
            if (File(dir, "app/build.gradle.kts").isFile) return dir
            dir = dir.parentFile ?: return dir
        }
        return dir
    }

    @Test
    fun gesturePoseBoundsAndSymmetry() {
        val density = 3f
        val widthPx = 412f * density
        val marginPx = BackMotionTokens.DisplayBoundsMargin.value * density

        val start = computeForegroundPose(
            phase = SubNavPhase.GESTURE_BACK,
            gestureProgress = 0f,
            transitionProgress = 0f,
            commitStartGestureProgress = 0f,
            swipeEdge = BackEventCompat.EDGE_LEFT,
            widthPx = widthPx,
            density = density,
        )
        assertEquals(1f, start.scale, 1e-4f)
        assertEquals(0f, start.translationX, 1e-4f)
        assertEquals(0f, start.cornerRadiusDp, 1e-4f)
        assertEquals(0f, start.shadowElevationDp, 1e-4f)
        assertEquals(0f, start.borderAlpha, 1e-4f)
        assertFalse(start.clip)

        val endLeft = computeForegroundPose(
            phase = SubNavPhase.GESTURE_BACK,
            gestureProgress = 1f,
            transitionProgress = 0f,
            commitStartGestureProgress = 0f,
            swipeEdge = BackEventCompat.EDGE_LEFT,
            widthPx = widthPx,
            density = density,
        )
        val endRight = computeForegroundPose(
            phase = SubNavPhase.GESTURE_BACK,
            gestureProgress = 1f,
            transitionProgress = 0f,
            commitStartGestureProgress = 0f,
            swipeEdge = BackEventCompat.EDGE_RIGHT,
            widthPx = widthPx,
            density = density,
        )
        assertEquals(BackMotionTokens.PopPageScaleTarget, endLeft.scale, 1e-4f)
        assertEquals(BackMotionTokens.PopPageCornerRadius.value, endLeft.cornerRadiusDp, 1e-4f)
        assertEquals(SubNavTransitionTokens.CardShadowMaxDp, endLeft.shadowElevationDp, 1e-4f)
        assertEquals(SubNavTransitionTokens.CardBorderMaxAlpha, endLeft.borderAlpha, 1e-4f)
        assertTrue(endLeft.clip)

        assertEquals(endLeft.scale, endRight.scale, 1e-4f)
        assertEquals(-endLeft.translationX, endRight.translationX, 1e-4f)
        assertEquals(endLeft.cornerRadiusDp, endRight.cornerRadiusDp, 1e-4f)

        val maxShift = computeGestureCardMaxShiftPx(widthPx, marginPx)
        val insetEachSide = widthPx * (1f - endLeft.scale) / 2f
        val trailingEdgeGap = insetEachSide - abs(endLeft.translationX)
        assertEquals(maxShift, abs(endLeft.translationX), 1e-4f)
        assertTrue("Expected >= display margin on trailing edge, got $trailingEdgeGap", trailingEdgeGap >= marginPx - 1e-3f)
    }

    @Test
    fun gestureToCommitHasExactC0Continuity() {
        val density = 3f
        val widthPx = 412f * density
        val edges = listOf(BackEventCompat.EDGE_LEFT, BackEventCompat.EDGE_RIGHT)
        val progressSamples = listOf(0f, 0.2f, 0.55f, 0.9f, 1f)

        for (edge in edges) {
            for (g in progressSamples) {
                val fgGesture = computeForegroundPose(
                    phase = SubNavPhase.GESTURE_BACK,
                    gestureProgress = g,
                    transitionProgress = 0f,
                    commitStartGestureProgress = 0f,
                    swipeEdge = edge,
                    widthPx = widthPx,
                    density = density,
                )
                val fgCommitStart = computeForegroundPose(
                    phase = SubNavPhase.COMMITTING_POP,
                    gestureProgress = g,
                    transitionProgress = 0f,
                    commitStartGestureProgress = g,
                    swipeEdge = edge,
                    widthPx = widthPx,
                    density = density,
                )
                assertEquals(fgGesture.scale, fgCommitStart.scale, 1e-4f)
                assertEquals(fgGesture.translationX, fgCommitStart.translationX, 1e-4f)
                assertEquals(fgGesture.cornerRadiusDp, fgCommitStart.cornerRadiusDp, 1e-4f)
                assertEquals(fgGesture.shadowElevationDp, fgCommitStart.shadowElevationDp, 1e-4f)
                assertEquals(fgGesture.borderAlpha, fgCommitStart.borderAlpha, 1e-4f)
                assertEquals(fgGesture.clip, fgCommitStart.clip)

                for (dark in listOf(true, false)) {
                    val bgGesture = computeBeneathPose(
                        phase = SubNavPhase.GESTURE_BACK,
                        gestureProgress = g,
                        transitionProgress = 0f,
                        commitStartGestureProgress = 0f,
                        swipeEdge = edge,
                        dark = dark,
                        density = density,
                    )
                    val bgCommitStart = computeBeneathPose(
                        phase = SubNavPhase.COMMITTING_POP,
                        gestureProgress = g,
                        transitionProgress = 0f,
                        commitStartGestureProgress = g,
                        swipeEdge = edge,
                        dark = dark,
                        density = density,
                    )
                    assertEquals(bgGesture.translationX, bgCommitStart.translationX, 1e-4f)
                    assertEquals(bgGesture.scrimAlpha, bgCommitStart.scrimAlpha, 1e-4f)
                }
            }
        }
    }

    @Test
    fun commitPopExitsOffScreenInSameSwipeDirectionAndClearsBeneath() {
        val density = 3f
        val widthPx = 412f * density

        val leftExit = computeForegroundPose(
            phase = SubNavPhase.COMMITTING_POP,
            gestureProgress = 0.5f,
            transitionProgress = 1f,
            commitStartGestureProgress = 0.5f,
            swipeEdge = BackEventCompat.EDGE_LEFT,
            widthPx = widthPx,
            density = density,
        )
        assertTrue("Expected left-edge back to exit right past screen width", leftExit.translationX >= widthPx)

        val rightExit = computeForegroundPose(
            phase = SubNavPhase.COMMITTING_POP,
            gestureProgress = 0.5f,
            transitionProgress = 1f,
            commitStartGestureProgress = 0.5f,
            swipeEdge = BackEventCompat.EDGE_RIGHT,
            widthPx = widthPx,
            density = density,
        )
        assertTrue("Expected right-edge back to exit left past screen width", rightExit.translationX <= -widthPx)

        val buttonExitStart = computeForegroundPose(
            phase = SubNavPhase.COMMITTING_POP,
            gestureProgress = 0f,
            transitionProgress = 0f,
            commitStartGestureProgress = 0f,
            swipeEdge = BackEventCompat.EDGE_LEFT,
            widthPx = widthPx,
            density = density,
        )
        assertEquals(1f, buttonExitStart.scale, 1e-4f)
        assertEquals(0f, buttonExitStart.translationX, 1e-4f)
        assertFalse(buttonExitStart.clip)

        val beneathEnd = computeBeneathPose(
            phase = SubNavPhase.COMMITTING_POP,
            gestureProgress = 0.5f,
            transitionProgress = 1f,
            commitStartGestureProgress = 0.5f,
            swipeEdge = BackEventCompat.EDGE_RIGHT,
            dark = true,
            density = density,
        )
        assertEquals(0f, beneathEnd.translationX, 1e-4f)
        assertEquals(0f, beneathEnd.scrimAlpha, 1e-4f)
    }

    @Test
    fun pushTransitionStartsOffRightAndSettlesToIdentity() {
        val density = 3f
        val widthPx = 412f * density

        val fgStart = computeForegroundPose(
            phase = SubNavPhase.PUSHING,
            gestureProgress = 0f,
            transitionProgress = 0f,
            commitStartGestureProgress = 0f,
            swipeEdge = BackEventCompat.EDGE_LEFT,
            widthPx = widthPx,
            density = density,
        )
        val fgEnd = computeForegroundPose(
            phase = SubNavPhase.PUSHING,
            gestureProgress = 0f,
            transitionProgress = 1f,
            commitStartGestureProgress = 0f,
            swipeEdge = BackEventCompat.EDGE_LEFT,
            widthPx = widthPx,
            density = density,
        )
        assertEquals(widthPx, fgStart.translationX, 1e-4f)
        assertEquals(1f, fgStart.scale, 1e-4f)
        assertEquals(0f, fgEnd.translationX, 1e-4f)
        assertEquals(0f, fgEnd.shadowElevationDp, 1e-4f)

        val bgStart = computeBeneathPose(
            phase = SubNavPhase.PUSHING,
            gestureProgress = 0f,
            transitionProgress = 0f,
            commitStartGestureProgress = 0f,
            swipeEdge = BackEventCompat.EDGE_LEFT,
            dark = false,
            density = density,
        )
        val bgEnd = computeBeneathPose(
            phase = SubNavPhase.PUSHING,
            gestureProgress = 0f,
            transitionProgress = 1f,
            commitStartGestureProgress = 0f,
            swipeEdge = BackEventCompat.EDGE_LEFT,
            dark = false,
            density = density,
        )
        assertEquals(0f, bgStart.translationX, 1e-4f)
        assertEquals(0f, bgStart.scrimAlpha, 1e-4f)
        assertEquals(-SubNavTransitionTokens.BeneathParallaxMaxDp * density, bgEnd.translationX, 1e-4f)
        assertEquals(maxScrimAlpha(dark = false), bgEnd.scrimAlpha, 1e-4f)
    }

    @Test
    fun pageTransitionAndCancelSpringsAreSmoothNoOvershoot() {
        val transitionSpec = YoinMotion.pageTransitionSpring<Float>() as SpringSpec
        assertEquals(1.0f, transitionSpec.dampingRatio, 1e-4f)
        assertEquals(500f, transitionSpec.stiffness, 1e-2f)

        val cancelSpec = YoinMotion.predictiveBackCancelSpring<Float>() as SpringSpec
        assertEquals(0.95f, cancelSpec.dampingRatio, 1e-4f)
        assertEquals(650f, cancelSpec.stiffness, 1e-2f)
    }

    @Test
    fun mainShellUsesOpaqueCardTransitionsWithoutGhostingAlpha() {
        val mainShellFile = File(projectRoot(), "app/src/main/java/com/podspaw/ui/shell/MainShell.kt")
        val content = mainShellFile.readText()
        assertTrue(
            "Expected MainShell to use rememberSubNavTransitionState()",
            content.contains("rememberSubNavTransitionState()"),
        )
        assertFalse(
            "MainShell must not dim the beneath layer via alpha (causes ghost bleed-through)",
            content.contains("0.72f + 0.28f"),
        )
        assertFalse(
            "MainShell must not use old beneathParallaxMod conditional layer toggling",
            content.contains("beneathParallaxMod"),
        )
        assertFalse(
            "MainShell must not fadeOut whole sub-destination pages on exit",
            content.contains("subDestinationContent"),
        )
    }
}
