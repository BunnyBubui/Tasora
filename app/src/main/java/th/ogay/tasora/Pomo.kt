package th.ogay.tasora

/**
 * v0.13 Pomodoro rounds, worked out from timestamps only, so the app and the alarm agree even
 * after the app was closed. A focus round that runs out moves to a break on its own; a break that
 * runs out waits, because the next round starts only when the person taps it.
 */
object Pomo {
    const val FOCUS = 0
    const val SHORT = 1
    const val LONG = 2
    const val WAIT = 3
    const val MIN = 60_000L
    /** A set that waits longer than this for its next round ends by itself. */
    const val GIVE_UP = 60 * MIN

    class Cfg(@JvmField val focus: Int, @JvmField val short: Int, @JvmField val long: Int, @JvmField val every: Int) {
        fun len(phase: Int): Long = when (phase) { FOCUS -> focus * MIN; SHORT -> short * MIN; LONG -> long * MIN; else -> 0L }
    }

    val presets = listOf(Cfg(25, 5, 15, 4), Cfg(50, 10, 20, 4))

    /** [start] is when this phase began (for WAIT: when the break ended). [done] counts finished focus rounds. */
    data class State(val phase: Int, val start: Long, val done: Int, val focusMs: Long)

    fun advance(s: State, c: Cfg, now: Long): State {
        var x = s
        while (true) {
            if (x.phase == WAIT) return x
            val end = x.start + c.len(x.phase)
            if (now < end) return x
            x = if (x.phase == FOCUS) {
                val d = x.done + 1
                State(if (d % c.every == 0) LONG else SHORT, end, d, x.focusMs + c.len(FOCUS))
            } else State(WAIT, end, x.done, x.focusMs)
        }
    }

    /** The next moment the phase changes by itself, or 0 while waiting. */
    fun boundary(s: State, c: Cfg): Long = if (s.phase == WAIT) 0L else s.start + c.len(s.phase)

    fun remaining(s: State, c: Cfg, now: Long): Long = if (s.phase == WAIT) 0L else (boundary(s, c) - now).coerceAtLeast(0L)

    /** "ข้ามไปพัก": the round is cut short and does not count, but its minutes do. */
    fun skip(s: State, now: Long): State = State(SHORT, now, s.done, s.focusMs + (now - s.start).coerceAtLeast(0L))

    fun next(s: State, now: Long): State = State(FOCUS, now, s.done, s.focusMs)

    /** Minutes of focus so far, counting the round that is running. */
    fun focusNow(s: State, now: Long): Long = s.focusMs + if (s.phase == FOCUS) (now - s.start).coerceAtLeast(0L) else 0L

    /** Position of the round that is on (FOCUS) or comes next, inside its set: 1..every. */
    fun position(s: State, c: Cfg): Int = s.done % c.every + 1

    /** Finished rounds to fill in the set bar. A long break shows the whole set as done. */
    fun filled(s: State, c: Cfg): Int = if (s.phase == LONG || (s.phase == WAIT && s.done > 0 && s.done % c.every == 0)) c.every else s.done % c.every

    fun label(s: State, c: Cfg): String = when (s.phase) {
        FOCUS -> "โฟกัส  รอบ " + position(s, c) + " จาก " + c.every
        SHORT -> "พักสั้น  ก่อนรอบ " + position(s, c)
        LONG -> "พักยาว  จบชุดที่ " + (s.done / c.every)
        else -> "รอเริ่มรอบ " + position(s, c)
    }
}
