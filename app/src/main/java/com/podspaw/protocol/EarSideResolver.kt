package com.podspaw.protocol

/**
 * Position reports use primary/secondary order. The primary change can be reported in
 * the next battery frame. Keep the last side assignment briefly, never delay ear count.
 * Owned by one direct connection, under its read lock.
 */
internal class EarSideResolver {
    private var stable: EarDetectionState? = null
    private var pending: EarDetectionState? = null
    var deadline: Long? = null
        private set

    fun observe(value: EarDetectionState, now: Long): EarDetectionState {
        val old = stable
        if (old == null || !old.leftKnown || !old.rightKnown || !value.leftKnown || !value.rightKnown) {
            return accept(value)
        }
        val caseSwap = old.leftInCase != old.rightInCase && old.leftInCase == value.rightInCase &&
            old.rightInCase == value.leftInCase
        val wearSwap = !old.leftInCase && !old.rightInCase && !value.leftInCase && !value.rightInCase &&
            old.leftInEar != old.rightInEar && old.leftInEar == value.rightInEar &&
            old.rightInEar == value.leftInEar
        if (!caseSwap && !wearSwap) return accept(value)
        if (deadline == null) deadline = now + WINDOW_MS
        pending = value
        // The pending frame may already say that a bud was removed from the ear.
        return value.reverseSides()
    }

    fun primaryChanged(now: Long): EarDetectionState? {
        val frame = pending ?: return null
        return expire(now) ?: accept(frame.reverseSides())
    }

    fun expire(now: Long): EarDetectionState? {
        val end = deadline ?: return null
        if (now < end) return null
        return accept(EarDetectionState(leftKnown = false, rightKnown = false))
    }

    private fun accept(value: EarDetectionState): EarDetectionState {
        pending = null
        deadline = null
        stable = value
        return value
    }

    private fun EarDetectionState.reverseSides() =
        EarDetectionState(rightInEar, leftInEar, rightInCase, leftInCase, rightKnown, leftKnown)

    companion object { const val WINDOW_MS = 180L }
}
