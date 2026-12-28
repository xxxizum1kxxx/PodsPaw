package com.podspaw.protocol

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class HeadGesture {
    NOD_YES,
    SHAKE_NO,
}

/** One immutable listener per test or ringing call, even when orientation keeps streaming. */
fun interface HeadGestureWindow {
    fun detected(gesture: HeadGesture)
}

data class HeadOrientationSample(
    val pitchDeg: Float = 0f,
    val yawDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val calibrated: Boolean = false,
)

/**
 * Pure-Kotlin AirPods head-tracking packet decoder + LibrePods-grade nod/shake gesture detector.
 * Auto-calibrates neutral posture from the first 10 valid frames, rejects calibration outliers
 * (`> 6000`), applies a 3-sample moving average, detects alternating smoothed peaks/troughs with
 * dynamic hysteresis, and requires composite confidence >= 0.7 (amplitude, rhythm, alternation,
 * and cross-axis isolation).
 */
class HeadGestureEngine(
    private val isGestureDetectionEnabled: () -> Boolean = { true },
    private val onGesture: ((HeadGesture) -> Unit)? = null,
) {
    private data class Extreme(val value: Float, val timeMs: Long, val isPeak: Boolean)

    private val calibrationSamples = mutableListOf<Triple<Int, Int, Int>>()
    private var calibrated = false
    private var calibrationCompleteMs = 0L
    private var o1Neutral = 19000
    private var o2Neutral = 0
    private var o3Neutral = 0

    private val hSmooth = ArrayDeque<Float>(SMOOTHING_WINDOW)
    private val vSmooth = ArrayDeque<Float>(SMOOTHING_WINDOW)
    private val hExtremes = ArrayDeque<Extreme>(MAX_EXTREMES)
    private val vExtremes = ArrayDeque<Extreme>(MAX_EXTREMES)
    private val hHistory = ArrayDeque<Float>(VARIANCE_WINDOW)
    private val vHistory = ArrayDeque<Float>(VARIANCE_WINDOW)

    private var prevHSmooth = 0f
    private var prevVSmooth = 0f
    private var hDir = 0 // 1 rising, -1 falling, 0 init
    private var vDir = 0
    private var lastGestureMs = 0L
    private var activeWindow: HeadGestureWindow? = null

    @Synchronized
    fun processPacket(
        packet: ByteArray,
        nowMs: Long = System.nanoTime() / 1_000_000L,
        window: HeadGestureWindow? = null,
    ): HeadOrientationSample? {
        if (packet.size < 55 || packet[4] != AacpOpcodes.HEAD_TRACKING) return null

        if (window !== activeWindow) {
            // Keep orientation calibration, but never carry motion or cooldown into a new call.
            activeWindow = window
            resetGestureWindow()
            lastGestureMs = 0L
        }

        val o1 = leShort(packet[43], packet[44])
        val o2 = leShort(packet[45], packet[46])
        val o3 = leShort(packet[47], packet[48])
        val hAccel = leShort(packet[51], packet[52]).toFloat()
        val vAccel = leShort(packet[53], packet[54]).toFloat()

        // Reject calibration/corrupt IMU bursts (matches LibrePods GestureDetector.MAX_VALID_ORIENTATION_VALUE).
        if (abs(hAccel) > MAX_VALID_ACCEL || abs(vAccel) > MAX_VALID_ACCEL) {
            return if (calibrated) null else HeadOrientationSample(calibrated = false)
        }

        if (!calibrated) {
            calibrationSamples += Triple(o1, o2, o3)
            if (calibrationSamples.size >= CALIBRATION_COUNT) {
                o1Neutral = calibrationSamples.map { it.first + ORIENTATION_OFFSET }.average().roundToInt()
                o2Neutral = calibrationSamples.map { it.second + ORIENTATION_OFFSET }.average().roundToInt()
                o3Neutral = calibrationSamples.map { it.third + ORIENTATION_OFFSET }.average().roundToInt()
                calibrated = true
                calibrationCompleteMs = nowMs
            }
            return HeadOrientationSample(calibrated = false)
        }

        val o1Norm = (o1 + ORIENTATION_OFFSET) - o1Neutral
        val o2Norm = (o2 + ORIENTATION_OFFSET) - o2Neutral
        val o3Norm = (o3 + ORIENTATION_OFFSET) - o3Neutral

        val pitch = ((o2Norm + o3Norm) / 2f / 32000f * 180f).coerceIn(-90f, 90f)
        val yaw = ((o2Norm - o3Norm) / 2f / 32000f * 180f).coerceIn(-90f, 90f)
        val roll = (o1Norm / 32000f * 90f).coerceIn(-60f, 60f)

        val inWarmup = nowMs - calibrationCompleteMs < WARMUP_AFTER_CAL_MS
        if (isGestureDetectionEnabled() && !inWarmup) {
            detectGesture(vAccel, hAccel, nowMs)
        } else {
            resetGestureWindow()
        }
        return HeadOrientationSample(pitchDeg = pitch, yawDeg = yaw, rollDeg = roll, calibrated = true)
    }

    private fun resetGestureWindow() {
        hSmooth.clear()
        vSmooth.clear()
        hExtremes.clear()
        vExtremes.clear()
        hHistory.clear()
        vHistory.clear()
        prevHSmooth = 0f
        prevVSmooth = 0f
        hDir = 0
        vDir = 0
    }

    private fun pushSmooth(queue: ArrayDeque<Float>, value: Float): Float {
        if (queue.size >= SMOOTHING_WINDOW) queue.removeFirst()
        queue.addLast(value)
        var sum = 0f
        for (v in queue) sum += v
        return sum / queue.size
    }

    private fun pushVariance(queue: ArrayDeque<Float>, value: Float): Float {
        if (queue.size >= VARIANCE_WINDOW) queue.removeFirst()
        queue.addLast(value)
        if (queue.size < 2) return 0f
        var sum = 0f
        for (v in queue) sum += v
        val mean = sum / queue.size
        var sq = 0f
        for (v in queue) {
            val d = v - mean
            sq += d * d
        }
        return sqrt(sq / queue.size)
    }

    private fun trackExtreme(
        extremes: ArrayDeque<Extreme>,
        smoothed: Float,
        prevSmoothed: Float,
        prevDir: Int,
        stdDev: Float,
        nowMs: Long,
    ): Int {
        // Prune stale extremes outside detection window
        while (extremes.isNotEmpty() && nowMs - extremes.first().timeMs > WINDOW_MS) {
            extremes.removeFirst()
        }
        val hysteresis = max(MIN_HYSTERESIS, min(MAX_HYSTERESIS, stdDev / 3f))
        val delta = smoothed - prevSmoothed
        val newDir = when {
            delta > hysteresis -> 1
            delta < -hysteresis -> -1
            else -> prevDir
        }
        if (prevDir != 0 && newDir != prevDir && abs(prevSmoothed) >= MIN_PEAK_AMPLITUDE) {
            val isPeak = prevDir == 1 && newDir == -1
            val last = extremes.lastOrNull()
            if (last == null || nowMs - last.timeMs >= MIN_PEAK_SPACING_MS) {
                if (extremes.size >= MAX_EXTREMES) extremes.removeFirst()
                extremes.addLast(Extreme(prevSmoothed, nowMs, isPeak))
            }
        }
        return newDir
    }

    private fun scoreAxis(primary: ArrayDeque<Extreme>, secondary: ArrayDeque<Extreme>): Float {
        if (primary.size < MIN_EXTREMES) return 0f
        val list = primary.toList()
        val recent = list.takeLast(min(list.size, 4))

        // 1. Amplitude score (0..1)
        val avgAmp = recent.map { abs(it.value) }.average().toFloat()
        val ampScore = ((avgAmp - MIN_PEAK_AMPLITUDE) / 600f).coerceIn(0f, 1f)

        // 2. Alternation score (0..1)
        var altOk = 0
        for (i in 1 until recent.size) {
            if (recent[i].isPeak != recent[i - 1].isPeak) altOk++
        }
        val altScore = altOk.toFloat() / (recent.size - 1)

        // 3. Rhythm consistency score (0..1)
        val intervals = (1 until recent.size).map { (recent[it].timeMs - recent[it - 1].timeMs).toFloat() }
        val avgInt = intervals.average().toFloat().coerceAtLeast(1f)
        val maxDev = intervals.maxOf { abs(it - avgInt) }
        val rhythmScore = (1f - maxDev / (avgInt * 1.5f)).coerceIn(0f, 1f)

        // 4. Cross-axis isolation score (0..1)
        val secEnergy = secondary.sumOf { abs(it.value).toDouble() }.toFloat()
        val priEnergy = recent.sumOf { abs(it.value).toDouble() }.toFloat().coerceAtLeast(1f)
        val isolationScore = (1f - (secEnergy / (priEnergy * 1.5f))).coerceIn(0f, 1f)

        return 0.4f * ampScore + 0.2f * rhythmScore + 0.2f * altScore + 0.2f * isolationScore
    }

    private fun detectGesture(vAccel: Float, hAccel: Float, nowMs: Long) {
        val hSm = pushSmooth(hSmooth, hAccel)
        val vSm = pushSmooth(vSmooth, vAccel)
        val hStd = pushVariance(hHistory, hSm)
        val vStd = pushVariance(vHistory, vSm)

        hDir = trackExtreme(hExtremes, hSm, prevHSmooth, hDir, hStd, nowMs)
        vDir = trackExtreme(vExtremes, vSm, prevVSmooth, vDir, vStd, nowMs)
        prevHSmooth = hSm
        prevVSmooth = vSm

        if (lastGestureMs != 0L && nowMs - lastGestureMs < COOLDOWN_MS) return

        val nodScore = scoreAxis(vExtremes, hExtremes)
        val shakeScore = scoreAxis(hExtremes, vExtremes)
        val gesture = when {
            nodScore >= CONFIDENCE_THRESHOLD && nodScore >= shakeScore -> HeadGesture.NOD_YES
            shakeScore >= CONFIDENCE_THRESHOLD && shakeScore > nodScore -> HeadGesture.SHAKE_NO
            else -> return
        }
        lastGestureMs = nowMs
        hExtremes.clear()
        vExtremes.clear()
        val captured = activeWindow
        onGesture?.invoke(gesture)
        captured?.detected(gesture)
    }

    @Synchronized
    fun reset() {
        calibrationSamples.clear()
        calibrated = false
        calibrationCompleteMs = 0L
        lastGestureMs = 0L
        activeWindow = null
        resetGestureWindow()
    }

    private fun leShort(lo: Byte, hi: Byte): Int =
        ((hi.toInt() shl 8) or (lo.toInt() and 0xFF)).toShort().toInt()

    companion object {
        private const val CALIBRATION_COUNT = 10
        private const val ORIENTATION_OFFSET = 5500
        private const val MAX_VALID_ACCEL = 6000f
        private const val WARMUP_AFTER_CAL_MS = 150L
        private const val SMOOTHING_WINDOW = 3
        private const val VARIANCE_WINDOW = 10
        private const val MAX_EXTREMES = 8
        private const val MIN_EXTREMES = 3
        private const val MIN_PEAK_AMPLITUDE = 400f
        private const val MIN_HYSTERESIS = 50f
        private const val MAX_HYSTERESIS = 150f
        private const val MIN_PEAK_SPACING_MS = 120L
        private const val WINDOW_MS = 1500L
        private const val COOLDOWN_MS = 2200L
        private const val CONFIDENCE_THRESHOLD = 0.7f
    }
}
