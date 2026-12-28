package com.podspaw

import com.podspaw.PixelTrace.Kind.*
import com.podspaw.protocol.BatteryComponent.*
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus.*

/** Relative milliseconds after the base link. Decoded inputs only, no app decisions or identifiers. */
internal object PixelTrace {
    sealed class Event(val ms: Long)
    enum class Kind { MUSIC, CALLS, OUTPUT, END }
    class Link(ms: Long, val kind: Kind) : Event(ms)
    // 0 in ear, 1 out, 2 in case. Sides as decoded with the primary known at receipt.
    class Position(ms: Long, val left: Int, val right: Int) : Event(ms)
    class Battery(ms: Long, val primaryRight: Boolean, charging: String, val box: Int?) : Event(ms) {
        val readings = listOf(LEFT, RIGHT, CASE).map { part ->
            val available = part != CASE || box != null
            val status = when {
                !available -> DISCONNECTED
                part.name.first() in charging -> CHARGING
                else -> NOT_CHARGING
            }
            BatteryReading(part, if (part == CASE) box ?: 0 else 100, status)
        }
    }

    val runs = listOf(
        listOf(
            Battery(1215, true, "LR", 84),
            Position(1344, 2, 2),
            Link(1418, MUSIC),
            Link(1556, CALLS),
            Link(1997, OUTPUT),
            Battery(4081, true, "LR", 84),
            Position(4095, 2, 2),
            Position(7901, 2, 1),
            Position(7939, 2, 1),
            Battery(7967, true, "L", 84),
            Position(11696, 2, 0),
            Position(14728, 2, 0),
            Position(27234, 1, 0),
            Battery(27388, true, "", null),
            Position(30150, 0, 0),
            Position(33143, 0, 0),
            Position(64365, 0, 1),
            Position(67999, 0, 2),
            Position(68158, 0, 2),
            Battery(68162, true, "R", 84),
            Battery(68165, true, "R", 84),
            Battery(68208, true, "R", 84),
            Position(70289, 2, 0),
            Position(70318, 2, 1),
            Battery(70391, false, "R", 84),
            Position(70409, 1, 2),
            Battery(70416, false, "R", 84),
            Position(72120, 2, 2),
            Battery(72151, false, "LR", null),
            Position(72208, 2, 2),
            Battery(72285, false, "LR", 84),
            Battery(72455, false, "LR", 84),
            Battery(81305, false, "LRC", 83),
            Position(85000, 2, 1),
            Battery(85084, false, "LC", 83),
            Position(86059, 1, 2),
            Battery(86129, true, "LC", 83),
            Position(86136, 2, 1),
            Battery(86154, true, "LC", 83),
            Position(87731, 2, 0),
            Position(90698, 2, 0),
            Position(91286, 1, 0),
            Position(91292, 1, 0),
            Battery(91384, true, "", null),
            Position(94975, 0, 0),
            Position(97928, 0, 0),
            Position(102146, 1, 0),
            Position(103284, 2, 0),
            Position(103361, 2, 0),
            Battery(103403, true, "L", null),
            Position(104341, 2, 1),
            Position(105380, 2, 2),
            Battery(105416, true, "LR", 83),
            Position(105498, 2, 2),
            Battery(105562, true, "LR", 83),
            Position(105619, 2, 2),
            Battery(105653, true, "LR", 83),
            Position(105829, 2, 2),
            Battery(106875, true, "LR", 83),
            Link(109645, END),
        ),
        listOf(
            Battery(598, true, "LR", 83),
            Position(650, 2, 2),
            Link(681, MUSIC),
            Link(798, CALLS),
            Link(1046, OUTPUT),
            Battery(3664, true, "LR", 83),
            Position(3682, 2, 2),
            Position(10863, 2, 1),
            Position(10900, 2, 1),
            Battery(10927, true, "L", 83),
            Position(12082, 2, 1),
            Position(12292, 2, 1),
            Position(12725, 2, 0),
            Position(14116, 1, 0),
            Position(14123, 1, 0),
            Battery(14238, true, "", null),
            Position(15106, 1, 0),
            Position(15341, 1, 0),
            Position(15772, 1, 0),
            Position(15909, 0, 0),
            Position(19055, 0, 0),
            Position(19071, 1, 0),
            Position(20002, 2, 0),
            Battery(20095, true, "L", null),
            Position(20209, 2, 0),
            Position(21507, 2, 1),
            Position(22563, 2, 2),
            Battery(22589, true, "LR", null),
            Position(22650, 2, 2),
            Battery(22713, true, "LR", 83),
            Battery(22829, true, "LR", 83),
            Battery(22890, true, "LR", 83),
            Position(23011, 2, 2),
            Position(23082, 2, 2),
            Link(27055, END),
        ),
    )
}
