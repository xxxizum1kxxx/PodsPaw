package com.podspaw.audio.eq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class LegacyEqLayoutTest {
    private val source = GraphicEqProjector.fromBands(
        doubleArrayOf(100.0, 1000.0, 10000.0),
        floatArrayOf(316f, 3162f, 22050f),
        doubleArrayOf(-3.008, 1.017, 4.001),
        smartHeadroom = true,
    )

    @Test
    fun interpolatesQuantizesAndRecomputesStrictBeforeBakingAttenuation() {
        val centers = doubleArrayOf(60.0, sqrt(100.0 * 1000.0), 1000.0, sqrt(1000.0 * 10000.0))
        val layout = LegacyEqLayout(centers, -1500, 1500)
        val projected = layout.project(source)
        assertFalse(projected.smartHeadroom)
        assertEquals(listOf(-3.01, -1.0, 1.02, 2.51), projected.bandGainsDb.toList())
        assertEquals(-3.01, projected.preampDb, 1e-9)
        assertEquals(listOf(-602, -401, -199, -50), layout.levelsMb(source).map { it.toInt() })
        assertTrue(layout.levelsMb(source).contentEquals(layout.levelsMb(projected)))
    }

    @Test
    fun unsupportedRangesAndInvalidCentersFailBeforeAnyWrite() {
        val limited = LegacyEqLayout(doubleArrayOf(100.0, 10000.0), -500, 500)
        assertThrows(IllegalArgumentException::class.java) { limited.levelsMb(source) }
        for (centers in listOf(doubleArrayOf(), doubleArrayOf(Double.NaN), doubleArrayOf(100.0, 100.0))) {
            assertThrows(IllegalArgumentException::class.java) { LegacyEqLayout(centers, -1500, 1500) }
        }
        assertThrows(IllegalArgumentException::class.java) { LegacyEqLayout(doubleArrayOf(1000.0), 50, 600) }
        val cutOnly = LegacyEqLayout(doubleArrayOf(45.0), -1500, 1500)
        assertEquals(-301, cutOnly.levelsMb(source).single().toInt())
    }
}
