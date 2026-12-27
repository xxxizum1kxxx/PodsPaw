package com.podspaw

import androidx.compose.animation.core.SpringSpec
import androidx.compose.ui.unit.IntSize
import com.podspaw.ui.theme.YoinMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MotionAndSheetTest {

    private fun projectRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(4) {
            if (File(dir, "app/build.gradle.kts").isFile) return dir
            dir = dir.parentFile ?: return dir
        }
        return dir
    }

    @Test
    fun sheetMotionSchemeUsesSmoothNearCriticalShowAndNoBounceHide() {
        val showSpec = YoinMotion.sheetMotionScheme.defaultSpatialSpec<Float>() as SpringSpec
        val hideSpec = YoinMotion.sheetMotionScheme.fastEffectsSpec<Float>() as SpringSpec
        val scrimSpec = YoinMotion.sheetMotionScheme.defaultEffectsSpec<Float>() as SpringSpec

        assertEquals(0.92f, showSpec.dampingRatio, 1e-4f)
        assertEquals(500f, showSpec.stiffness, 1e-2f)

        assertEquals(1.0f, hideSpec.dampingRatio, 1e-4f)
        assertEquals(600f, hideSpec.stiffness, 1e-2f)

        assertEquals(1.0f, scrimSpec.dampingRatio, 1e-4f)
        assertEquals(900f, scrimSpec.stiffness, 1e-2f)
    }

    @Test
    fun smoothSpatialNoBounceSpecUsesCriticallyDamped700fSpring() {
        val spec = YoinMotion.smoothSpatialNoBounceSpec<IntSize>() as SpringSpec
        assertEquals(1.0f, spec.dampingRatio, 1e-4f)
        assertEquals(700f, spec.stiffness, 1e-2f)
    }

    @Test
    fun featureScreensRouteAllBottomSheetsThroughPodsModalBottomSheet() {
        val featureRoot = File(projectRoot(), "app/src/main/java/com/podspaw/feature")
        val offenders = mutableListOf<String>()
        featureRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            file.readLines().forEachIndexed { idx, line ->
                val trimmed = line.trim()
                if (!trimmed.startsWith("//") && !trimmed.startsWith("*") && trimmed.contains("ModalBottomSheet(") &&
                    !trimmed.contains("PodsModalBottomSheet(")
                ) {
                    offenders += "${file.name}:${idx + 1}: $trimmed"
                }
            }
        }
        assertTrue(
            "Expected zero raw ModalBottomSheet( calls in feature/; found:\n${offenders.joinToString("\n")}",
            offenders.isEmpty(),
        )
    }
}
