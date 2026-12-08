package th.ogay.tasora

import org.junit.Assert.assertEquals
import org.junit.Test

class PomoTest {
    private val c = Pomo.Cfg(25, 5, 15, 4)
    private val m = Pomo.MIN

    @Test fun focusRunsOutIntoAShortBreak() {
        val s = Pomo.advance(Pomo.State(Pomo.FOCUS, 0, 0, 0), c, 26 * m)
        assertEquals(Pomo.SHORT, s.phase)
        assertEquals(25 * m, s.start)
        assertEquals(1, s.done)
        assertEquals(25 * m, s.focusMs)
    }

    @Test fun aBreakThatRunsOutWaitsForATap() {
        val s = Pomo.advance(Pomo.State(Pomo.FOCUS, 0, 0, 0), c, 40 * m)
        assertEquals(Pomo.WAIT, s.phase)
        assertEquals(30 * m, s.start)
        assertEquals(Pomo.WAIT, Pomo.advance(s, c, 400 * m).phase)
    }

    @Test fun fourthRoundEndsInALongBreak() {
        val s = Pomo.advance(Pomo.State(Pomo.FOCUS, 0, 3, 75 * m), c, 25 * m)
        assertEquals(Pomo.LONG, s.phase)
        assertEquals(4, Pomo.filled(s, c))
        assertEquals("พักยาว  จบชุดที่ 1", Pomo.label(s, c))
    }

    @Test fun skippedRoundDoesNotCountButItsMinutesDo() {
        val s = Pomo.skip(Pomo.State(Pomo.FOCUS, 0, 1, 25 * m), 10 * m)
        assertEquals(Pomo.SHORT, s.phase)
        assertEquals(1, s.done)
        assertEquals(35 * m, s.focusMs)
        assertEquals("พักสั้น  ก่อนรอบ 2", Pomo.label(s, c))
    }

    @Test fun labelsCountInsideTheSet() {
        assertEquals("โฟกัส  รอบ 2 จาก 4", Pomo.label(Pomo.State(Pomo.FOCUS, 0, 1, 0), c))
        assertEquals("รอเริ่มรอบ 1", Pomo.label(Pomo.State(Pomo.WAIT, 0, 4, 0), c))
        assertEquals(18 * m + 32_000, Pomo.remaining(Pomo.State(Pomo.FOCUS, 0, 1, 0), c, 6 * m + 28_000))
    }
}
