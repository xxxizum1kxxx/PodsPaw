package com.podspaw.audio.eq

import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * android.media.audiofx.Equalizer has no independent input gain. Bake strict
 * attenuation into the millibel levels, using the frequencies reported by this effect.
 * Band edges here are for display only. OEM crossover and overlap are unknown.
 */
internal class LegacyEqLayout(
    private val centersHz: DoubleArray,
    private val minimumMb: Int,
    private val maximumMb: Int,
) {
    val count: Int get() = centersHz.size

    init {
        require(count > 0 && centersHz.indices.all { i ->
            centersHz[i].isFinite() && centersHz[i] > 0.0 && (i == 0 || centersHz[i] > centersHz[i - 1])
        }) { "Invalid legacy EQ frequencies" }
        require(minimumMb in Short.MIN_VALUE..0 && maximumMb in 0..Short.MAX_VALUE) {
            "Legacy EQ cannot represent flat levels"
        }
    }

    fun project(source: GraphicEqProjector.ProjectedEq): GraphicEqProjector.ProjectedEq {
        val gains = DoubleArray(count) { (100.0 * source.interpolateDb(centersHz[it])).roundToInt() / 100.0 }
        val cutoffs = FloatArray(count) { i ->
            if (i == count - 1) maxOf(20000.0, centersHz[i]).toFloat()
            else sqrt(centersHz[i] * centersHz[i + 1]).toFloat()
        }
        return GraphicEqProjector.fromBands(centersHz, cutoffs, gains, smartHeadroom = false)
    }

    /** Compute and validate the entire write before enabling or changing a single band. */
    fun levelsMb(source: GraphicEqProjector.ProjectedEq): ShortArray {
        val response = project(source)
        return ShortArray(count) { i ->
            val mb = ((response.bandGainsDb[i] + response.strictPreampDb) * 100.0).roundToInt()
            require(mb in minimumMb..maximumMb && mb <= 0) { "Legacy EQ level outside supported range" }
            mb.toShort()
        }
    }
}
