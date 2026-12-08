package th.ogay.tasora

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class GoalTimeTest {
    private val start = LocalDate.of(2026, 12, 1)
    private val end = LocalDate.of(2027, 3, 31)
    private val g = Goal("ส่งธีสิสฉบับสมบูรณ์", start, end, false)

    @Test fun countsCalendarDaysLeft() {
        val l = g.look(LocalDate.of(2026, 12, 9))
        assertEquals(Goal.Kind.RUN, l.kind)
        assertEquals("112", l.big)
        assertEquals("ผ่านไป 8 จาก 120 วัน", l.mid)
    }

    @Test fun statesAroundTheRange() {
        assertEquals(Goal.Kind.PRE, g.look(LocalDate.of(2026, 11, 25)).kind)
        assertEquals("6", g.look(LocalDate.of(2026, 11, 25)).big)
        assertEquals(Goal.Kind.NEAR, g.look(LocalDate.of(2027, 3, 24)).kind)
        assertEquals(Goal.Kind.TODAY, g.look(end).kind)
        assertEquals(Goal.Kind.LATE, g.look(LocalDate.of(2027, 4, 2)).kind)
        assertEquals("2", g.look(LocalDate.of(2027, 4, 2)).big)
        assertEquals(Goal.Kind.DONE, Goal(g.text, start, end, true).look(LocalDate.of(2027, 1, 1)).kind)
    }

    @Test fun lengthsReadAsThai() {
        assertEquals("45 นาที", Clock.length(45))
        assertEquals("2 ชม.", Clock.length(120))
        assertEquals("1 ชม. 30 นาที", Clock.length(90))
        assertEquals("09:05", Clock.hhmm(545))
    }
}
