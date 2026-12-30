package com.podspaw.audio.engine

import com.podspaw.audio.eq.GraphicEqProjector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EqGainTransitionTest {
    @Test
    fun everyIntermediateWriteRetainsStrictHeadroomInBothDirections() {
        val states = listOf(
            EqGainTransition(doubleArrayOf(0.0, 0.0), 0.0),
            EqGainTransition(doubleArrayOf(-2.0, -4.0), 0.0),
            EqGainTransition(doubleArrayOf(18.0, -12.0), -18.5),
            EqGainTransition(doubleArrayOf(-3.0, 2.0), -2.5),
            EqGainTransition(doubleArrayOf(0.0, 0.0), -1.25),
        )
        for (from in states) for (to in states) {
            var current = from
            var written = from.gains
            var gain = from.preamp
            var writes = 0
            fun inspect() {
                writes++
                assertTrue(gain <= GraphicEqProjector.computeSafePreamp(written) + 1e-6)
            }
            for (step in 1..3) {
                current = from.toward(to, step, 3, strict = true)
                EqGainTransition.writeInOrder(
                    gain,
                    current.preamp.toFloat(),
                    setPreamp = {
                        gain = it.toDouble()
                        inspect()
                    },
                    setBands = {
                        written = current.gains
                        inspect()
                    },
                )
            }
            assertEquals(6, writes)
            assertSame(to, current)
            assertEquals(to.preamp, gain, 1e-6)
        }
    }
}
