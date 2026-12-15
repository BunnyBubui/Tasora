package th.ogay.tasora

import java.time.LocalDate

/**
 * The rules behind the day screen, kept apart from the views so they can be tested on a plain JVM.
 * Minutes are counted from 00:00 of the day shown, 0 to 1440.
 */
object DayPlan {
    const val STEP = 15

    /** Blocks on the hour axis: a range on [day] that is not an all-day appointment. */
    fun blocksOn(all: List<Task>, d: LocalDate): List<Task> =
        all.filter { it.hasRange() && !it.allDay && Clock.dayOf(it.start) == d }

    fun apptsOn(all: List<Task>, d: LocalDate): List<Task> =
        all.filter { it.isAppointment && it.hasRange() && Clock.dayOf(it.start) == d }

    fun deadlinesOn(all: List<Task>, d: LocalDate): List<Task> =
        all.filter { it.isDeadline && it.reminder > 0 && Clock.dayOf(it.reminder) == d }

    /** Reminder pills: tasks with a reminder on [d] and no time range of their own. */
    fun reminders(all: List<Task>, d: LocalDate): List<Task> =
        all.filter { !it.isDeadline && !it.hasRange() && it.reminder > 0 && Clock.dayOf(it.reminder) == d }

    /** Untimed tasks, today only: top level, not done, no range and no reminder. Most urgent first. */
    fun loose(all: List<Task>, day: LocalDate, today: LocalDate): List<Task> =
        if (day != today) emptyList()
        else all.filter { it.parent == 0L && !it.done && !it.hasRange() && it.reminder == 0L }
            .sortedWith(compareBy<Task>({ it.priority }, { it.position }))

    /** Where the "+" button starts: the next half hour today, 09:00 on any other day. */
    fun fabMinute(day: LocalDate, today: LocalDate, now: Int): Int =
        if (day == today) minOf(1380, (now / 30 + 1) * 30) else 540

    /** [minute], or the minute sleep ends if [minute] is inside sleep. 1440 when sleep lasts to the end of the day. */
    fun freeFrom(guard: Protect, day: LocalDate, minute: Int): Int {
        var m = minute
        repeat(4) {
            val piece = guard.sleepPieces(day).firstOrNull { m >= it[0] && m < it[1] } ?: return m
            m = piece[1]
        }
        return m
    }

    /** Which half hour a tap at [y] lands in. Taps above the first line or below the last stay inside the day. */
    fun slotMinute(y: Float, topPad: Float, hourPx: Float): Int {
        val m = (((y - topPad) / hourPx) * 60).toInt().coerceIn(0, 1439)
        return (m / 30) * 30
    }

    /**
     * Minutes a finger has moved, in whole [step]s. Half a step rounds away from zero,
     * so dragging up and dragging down by the same distance give the same size of move.
     */
    fun snap(px: Float, hourPx: Float, step: Int = STEP): Int {
        val minutes = px / (hourPx / 60f)
        val n = Math.floor(Math.abs(minutes / step).toDouble() + 0.5).toInt() * step
        return if (minutes < 0) -n else n
    }

    /**
     * New start and end for a block dragged by [delta] minutes.
     * Mode 1 moves the top edge, mode 2 the bottom edge, anything else moves the whole block.
     * Never throws, even for a block shorter than one step or one that sits at the edge of the day.
     */
    fun drag(mode: Int, s0: Int, e0: Int, delta: Int, step: Int = STEP): IntArray = when (mode) {
        1 -> intArrayOf((s0 + delta).coerceIn(0, maxOf(0, e0 - step)), e0)
        2 -> intArrayOf(s0, (e0 + delta).coerceIn(minOf(1440, s0 + step), 1440))
        else -> {
            val len = e0 - s0
            val s = (s0 + delta).coerceIn(0, maxOf(0, 1440 - len))
            intArrayOf(s, s + len)
        }
    }
}
