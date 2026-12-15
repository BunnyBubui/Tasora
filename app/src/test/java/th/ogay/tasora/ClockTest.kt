package th.ogay.tasora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ClockTest {
    private val wed = LocalDate.of(2026, 12, 9)
    private val thu = wed.plusDays(1)

    private fun task(id: Long, day: LocalDate, from: Int, to: Int, allDay: Boolean = false, kind: Int = Task.TASK) =
        Task(id, 0, "งาน$id", "", false, false, 0L, 0, 2, "เรียน", false, 0, 0, 0L, Clock.at(day, from), Clock.at(day, to), "", "", kind, allDay)

    @Test fun midnightAtTheEndOfADayIsTheStartOfTheNext() {
        assertEquals(Clock.startOf(thu), Clock.at(wed, 1440))
        assertEquals(wed, Clock.dayOf(Clock.at(wed, 1439)))
        assertEquals(thu, Clock.dayOf(Clock.at(wed, 1440)))
    }

    @Test fun anEndAtMidnightCountsAs2400() {
        val start = Clock.at(wed, 22 * 60)
        assertEquals(690, Clock.endMinute(Clock.at(wed, 600), Clock.at(wed, 690)))
        assertEquals(1440, Clock.endMinute(start, Clock.at(thu, 0)))
        assertEquals(1440, Clock.endMinute(start, Clock.at(thu.plusDays(1), 30)))
        assertEquals(615, Clock.minuteOf(Clock.at(wed, 615)))
    }

    @Test fun clockWordsAreTwoDigitsAndLengthsReadAsThai() {
        assertEquals("00:00", Clock.hhmm(0))
        assertEquals("01:15", Clock.hhmm(75))
        assertEquals("23:59", Clock.hhmm(1439))
        assertEquals("24:00", Clock.hhmm(1440))
        assertEquals("45 นาที", Clock.length(45))
        assertEquals("1 ชม.", Clock.length(60))
        assertEquals("1 ชม. 30 นาที", Clock.length(90))
        assertEquals("2 ชม.", Clock.length(120))
    }

    @Test fun overlapReportsTheLongestClashWithMinutes() {
        val a = task(1, wed, 9 * 60, 10 * 60)
        val b = task(2, wed, 9 * 60 + 30, 12 * 60)
        val r = Clock.overlap(listOf(a, b), 0L, wed, 9 * 60 + 45, 10 * 60 + 15)!!
        assertEquals(2L, r.first.id)
        assertEquals(30, r.second)
    }

    @Test fun rangesThatOnlyTouchDoNotClash() {
        val a = task(1, wed, 9 * 60, 10 * 60)
        assertNull(Clock.overlap(listOf(a), 0L, wed, 10 * 60, 11 * 60))
        assertNull(Clock.overlap(listOf(a), 0L, wed, 8 * 60, 9 * 60))
    }

    @Test fun aTaskNeverClashesWithItselfOrWithAnotherDay() {
        val a = task(1, wed, 9 * 60, 10 * 60)
        val b = task(2, thu, 9 * 60, 10 * 60)
        assertNull(Clock.overlap(listOf(a), 1L, wed, 9 * 60, 10 * 60))
        assertNull(Clock.overlap(listOf(b), 0L, wed, 9 * 60, 10 * 60))
    }

    @Test fun anAllDayAppointmentDoesNotHideARealClash() {
        // The all-day birthday covers 24 hours, so it used to win "the longest clash" and the note
        // told the person about the birthday instead of the meeting that really overlaps.
        val birthday = task(9, wed, 0, 1440, allDay = true, kind = Task.APPOINTMENT)
        val meeting = task(1, wed, 9 * 60 + 30, 10 * 60)
        val r = Clock.overlap(listOf(birthday, meeting), 0L, wed, 9 * 60, 11 * 60)!!
        assertEquals(1L, r.first.id)
        assertEquals(30, r.second)
        assertNull(Clock.overlap(listOf(birthday), 0L, wed, 9 * 60, 11 * 60))
    }

    @Test fun aRangeThatRunsPastMidnightClashesUntilMidnight() {
        val late = Task(1, 0, "ดึก", "", false, false, 0L, 0, 2, "เรียน", false, 0, 0, 0L, Clock.at(wed, 23 * 60), Clock.at(thu, 60), "", "")
        val r = Clock.overlap(listOf(late), 0L, wed, 23 * 60 + 30, 1440)!!
        assertEquals(30, r.second)
    }
}
