package com.podspaw.protocol

import kotlin.math.abs
import kotlin.math.roundToInt

enum class HeadGesture {
    NOD_YES,
    SHAKE_NO,
}

data class HeadOrientationSample(
    val pitchDeg: Float = 0f,
    val yawDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val calibrated: Boolean = false,
)

/**
 * Pure-Kotlin AirPods head-tracking packet decoder + nod/shake gesture detector.
 * Auto-calibrates neutral head posture from the first 10 packets (matching LibrePods).
 */
class HeadGestureEngine(
    private val isGestureDetectionEnabled: () -> Boolean = { true },
    private val onGesture: ((HeadGesture) -> Unit)? = null,
) {
    private val calibrationSamples = mutableListOf<Triple<Int, Int, Int>>()
    private var calibrated = false
    private var o1Neutral = 19000
    private var o2Neutral = 0
    private var o3Neutral = 0

    private var lastVertical = 0f
    private var lastHorizontal = 0f
    private var verticalReversals = 0
    private var horizontalReversals = 0
    private var windowStartMs = 0L
    private var lastGestureMs = 0L

    @Synchronized
    fun processPacket(packet: ByteArray, nowMs: Long = System.currentTimeMillis()): HeadOrientationSample? {
        if (packet.size < 55 || packet[4] != AacpOpcodes.HEAD_TRACKING) return null

        val o1 = leShort(packet[43], packet[44])
        val o2 = leShort(packet[45], packet[46])
        val o3 = leShort(packet[47], packet[48])
        val hAccel = leShort(packet[51], packet[52]).toFloat()
        val vAccel = leShort(packet[53], packet[54]).toFloat()

        if (!calibrated) {
            calibrationSamples += Triple(o1, o2, o3)
            if (calibrationSamples.size >= CALIBRATION_COUNT) {
                o1Neutral = calibrationSamples.map { it.first + ORIENTATION_OFFSET }.average().roundToInt()
                o2Neutral = calibrationSamples.map { it.second + ORIENTATION_OFFSET }.average().roundToInt()
                o3Neutral = calibrationSamples.map { it.third + ORIENTATION_OFFSET }.average().roundToInt()
                calibrated = true
            }
            return HeadOrientationSample(calibrated = false)
        }

        val o1Norm = (o1 + ORIENTATION_OFFSET) - o1Neutral
        val o2Norm = (o2 + ORIENTATION_OFFSET) - o2Neutral
        val o3Norm = (o3 + ORIENTATION_OFFSET) - o3Neutral

        val pitch = ((o2Norm + o3Norm) / 2f / 32000f * 180f).coerceIn(-90f, 90f)
        val yaw = ((o2Norm - o3Norm) / 2f / 32000f * 180f).coerceIn(-90f, 90f)
        val roll = (o1Norm / 32000f * 90f).coerceIn(-60f, 60f)

        if (isGestureDetectionEnabled()) {
            detectGesture(vAccel, hAccel, nowMs)
        } else {
            resetGestureWindow()
        }
        return HeadOrientationSample(pitchDeg = pitch, yawDeg = yaw, rollDeg = roll, calibrated = true)
    }

    private fun resetGestureWindow() {
        verticalReversals = 0
        horizontalReversals = 0
        windowStartMs = 0L
        lastVertical = 0f
        lastHorizontal = 0f
    }

    private fun detectGesture(vAccel: Float, hAccel: Float, nowMs: Long) {
        if (windowStartMs == 0L || nowMs - windowStartMs > WINDOW_MS) {
            windowStartMs = nowMs
            verticalReversals = 0
            horizontalReversals = 0
        }
        if (abs(vAccel - lastVertical) > ACCEL_THRESHOLD && (vAccel * lastVertical < 0f || abs(lastVertical) < 10f)) {
            verticalReversals++
        }
        if (abs(hAccel - lastHorizontal) > ACCEL_THRESHOLD && (hAccel * lastHorizontal < 0f || abs(lastHorizontal) < 10f)) {
            horizontalReversals++
        }
        lastVertical = vAccel
        lastHorizontal = hAccel

        if (lastGestureMs != 0L && nowMs - lastGestureMs < COOLDOWN_MS) return
        when {
            verticalReversals >= MIN_REVERSALS && verticalReversals > horizontalReversals -> {
                lastGestureMs = nowMs
                verticalReversals = 0
                horizontalReversals = 0
                onGesture?.invoke(HeadGesture.NOD_YES)
            }
            horizontalReversals >= MIN_REVERSALS && horizontalReversals > verticalReversals -> {
                lastGestureMs = nowMs
                verticalReversals = 0
                horizontalReversals = 0
                onGesture?.invoke(HeadGesture.SHAKE_NO)
            }
        }
    }

    @Synchronized
    fun reset() {
        calibrationSamples.clear()
        calibrated = false
        verticalReversals = 0
        horizontalReversals = 0
        windowStartMs = 0L
        lastGestureMs = 0L
        lastVertical = 0f
        lastHorizontal = 0f
    }

    private fun leShort(lo: Byte, hi: Byte): Int =
        ((hi.toInt() shl 8) or (lo.toInt() and 0xFF)).toShort().toInt()

    companion object {
        private const val CALIBRATION_COUNT = 10
        private const val ORIENTATION_OFFSET = 5500
        private const val ACCEL_THRESHOLD = 400f
        private const val MIN_REVERSALS = 3
        private const val WINDOW_MS = 1800L
        private const val COOLDOWN_MS = 2200L
    }
}
