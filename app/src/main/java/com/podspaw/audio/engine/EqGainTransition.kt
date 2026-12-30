package com.podspaw.audio.engine

import com.podspaw.audio.eq.GraphicEqProjector

/** A single point on the transition between two nominal PostEQ responses. */
internal class EqGainTransition(val gains: DoubleArray, val preamp: Double) {
    fun toward(target: EqGainTransition, step: Int, steps: Int, strict: Boolean): EqGainTransition {
        require(step in 1..steps && gains.size == target.gains.size)
        if (step == steps) return target
        val t = step.toDouble() / steps
        val alpha = t * t * (3.0 - 2.0 * t)
        val intermediate = DoubleArray(gains.size) { i -> gains[i] + (target.gains[i] - gains[i]) * alpha }
        val gain = preamp + (target.preamp - preamp) * alpha
        return EqGainTransition(
            intermediate,
            if (strict) minOf(gain, GraphicEqProjector.computeSafePreamp(intermediate)) else gain,
        )
    }

    companion object {
        /** Each HAL write is separate. Keep the more negative preamp through the band change. */
        inline fun writeInOrder(
            previous: Double,
            next: Float,
            setPreamp: (Float) -> Unit,
            setBands: () -> Unit,
        ) {
            if (next <= previous) setPreamp(next)
            setBands()
            if (next > previous) setPreamp(next)
        }
    }
}
