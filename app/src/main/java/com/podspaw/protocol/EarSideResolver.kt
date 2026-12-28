package com.podspaw.protocol

/**
 * Position reports use primary/secondary order. The primary change can be reported in
 * the next battery frame. Keep the last side assignment briefly, never delay ear count.
 * Owned by one direct connection, under its read lock.
 */
internal class EarSideResolver {
    var primaryRight: Boolean? = null
        private set
    private var unassigned: EarDetectionState? = null
    private var stable: EarDetectionState? = null
    private var pending: EarDetectionState? = null
    var deadline: Long? = null
        private set

    /** Before the first valid battery report, preserve primary/secondary order for counts only. */
    fun observeRaw(value: EarDetectionState, now: Long): EarDetectionState = when (primaryRight) {
        null -> value.copy(sidesAssigned = false).also { unassigned = it }
        true -> observe(value.reverseSides(), now)
        false -> observe(value, now)
    }

    /** Returns a correction to the last observation, never a second wear event. */
    fun onPrimary(component: BatteryComponent?, now: Long): EarDetectionState? {
        val right = when (component) {
            BatteryComponent.LEFT -> false
            BatteryComponent.RIGHT -> true
            else -> return null
        }
        val previous = primaryRight
        if (previous == right) return null
        primaryRight = right
        if (previous != null) return primaryChanged(now)
        val first = unassigned ?: return null
        unassigned = null
        // A left primary confirms the existing order too. No additional wear event is needed.
        return accept((if (right) first.reverseSides() else first).copy(sidesAssigned = true))
    }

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
        // A swap involves two known slots. Reversing them never changes how many are in the case.
        val swap = pending ?: return null
        return accept(EarDetectionState(
            leftKnown = false, rightKnown = false, sidesAssigned = false,
            unresolvedOutsideCount = if (swap.leftInCase || swap.rightInCase) 1 else 2,
        ))
    }

    private fun accept(value: EarDetectionState): EarDetectionState {
        pending = null
        deadline = null
        stable = value
        return value
    }

    companion object { const val WINDOW_MS = 180L }
}

internal fun EarDetectionState.reverseSides() =
    copy(
        leftInEar = rightInEar, rightInEar = leftInEar,
        leftInCase = rightInCase, rightInCase = leftInCase,
        leftKnown = rightKnown, rightKnown = leftKnown,
    )
