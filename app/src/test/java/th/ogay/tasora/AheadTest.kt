package th.ogay.tasora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AheadTest {
    private val today = LocalDate.of(2026, 12, 9)

    private fun deadline(id: Long, reminder: Long, allDay: Boolean = false, done: Boolean = false, alerts: Int = Deadline.DEFAULT) =
        Task(id, 0, "เดตไลน์", "", done, false, reminder, 0, 2, "เรียน", false, 0, alerts, 0L, 0L, 0L, "", "", Task.DEADLINE, allDay)

    private fun appt(id: Long, start: Long, end: Long) =
        Task(id, 0, "นัด", "", false, false, start, 0, 2, "เรียน", false, 0, 0, 0L, start, end, "", "", Task.APPOINTMENT, false)

    @Test fun daysAreCalendarDays() {
        assertEquals(23, Ahead.days(today, LocalDate.of(2027, 1, 1)))
        assertEquals(68, Ahead.days(today, LocalDate.of(2027, 2, 15)))
        // 23:50 today to 00:10 tomorrow is one day, not zero.
        val now = Clock.at(today, 23 * 60 + 50)
        assertEquals("พรุ่งนี้", Ahead.until(now, Clock.at(today.plusDays(1), 10), false))
    }

    @Test fun marksAreDailyThenWeeklyThenMonthly() {
        assertEquals((1..9).toList(), Ahead.ticks(today, 10))
        assertEquals(listOf(7, 14, 21), Ahead.ticks(today, 23))
        // 105 days to 24 Mar 2027: the 1st of Jan, Feb and Mar.
        assertEquals(listOf(23, 54, 82), Ahead.ticks(today, 105))
        assertTrue(Ahead.ticks(today, 1).isEmpty())
    }

    @Test fun pillTurnsSolidWithinAWeek() {
        assertTrue(Ahead.strong(7))
        assertTrue(!Ahead.strong(8))
    }

    @Test fun allDayDeadlineIsDueAtTheEndOfItsDay() {
        val t = deadline(1, Clock.startOf(today), allDay = true)
        assertEquals(Clock.at(today, 23 * 60 + 59), t.dueAt())
        assertTrue(!Deadline.overdue(t, Clock.at(today, 20 * 60)))
        assertTrue(Deadline.overdue(t, Clock.at(today.plusDays(1), 1)))
    }

    @Test fun alertsFireAtTheChosenTimes() {
        val due = Clock.at(LocalDate.of(2026, 12, 16), 17 * 60)
        val all = Deadline.alertTimes(due, false, 31)
        assertEquals(due, all[0])
        assertEquals(due - 3_600_000L, all[1])
        assertEquals(Clock.at(LocalDate.of(2026, 12, 15), 17 * 60), all[2])
        assertEquals(Clock.at(LocalDate.of(2026, 12, 13), 17 * 60), all[3])
        assertEquals(Clock.at(LocalDate.of(2026, 12, 9), 17 * 60), all[4])
        val some = Deadline.alertTimes(due, false, Deadline.DEFAULT)
        assertEquals(0L, some[1]); assertEquals(0L, some[3]); assertEquals(0L, some[4])
        assertEquals(2, Deadline.count(Deadline.DEFAULT))
    }

    @Test fun allDayAlertsCountFromEightInTheMorning() {
        val day = LocalDate.of(2027, 1, 8)
        val all = Deadline.alertTimes(Clock.startOf(day), true, 1 or 4)
        assertEquals(Clock.at(day, 8 * 60), all[0])
        assertEquals(Clock.at(day.minusDays(1), 8 * 60), all[2])
    }

    @Test fun lateAndSoonWords() {
        val due = Clock.at(today.minusDays(1), 17 * 60)
        assertEquals("เลย 16 ชม.", Ahead.dueIn(Clock.at(today, 9 * 60), deadline(1, due)))
        val later = Clock.at(today, 17 * 60)
        assertEquals("อีก 6 ชม.", Ahead.dueIn(Clock.at(today, 11 * 60), deadline(2, later)))
        assertEquals("อีก 7 วัน", Ahead.dueIn(Clock.at(today, 11 * 60), deadline(3, Clock.at(today.plusDays(7), 17 * 60))))
    }

    @Test fun deadlineCountsRealHoursAndMinutes() {
        val now = Clock.at(today, 22 * 60)
        // tomorrow 08:00 is only 10 hours away, not "tomorrow"
        assertEquals("อีก 10 ชม.", Ahead.dueIn(now, deadline(1, Clock.at(today.plusDays(1), 8 * 60))))
        assertEquals("อีก 3 ชม. 20 นาที", Ahead.dueIn(now, deadline(2, now + (3 * 60 + 20) * 60000L)))
        assertEquals("อีก 9 นาที", Ahead.dueIn(now, deadline(3, now + 9 * 60000L)))
        assertEquals("อีก 1 นาที", Ahead.dueIn(now, deadline(4, now + 1000L)))
        assertEquals("อีก 1 ชม.", Ahead.dueIn(now, deadline(5, now + 60 * 60000L)))
    }

    @Test fun deadlineCountsDaysWithHours() {
        val now = Clock.at(today, 9 * 60)
        assertEquals("อีก 1 วัน", Ahead.dueIn(now, deadline(1, now + 24 * 60 * 60000L)))
        assertEquals("อีก 2 วัน 5 ชม.", Ahead.dueIn(now, deadline(2, now + (2 * 24 + 5) * 60 * 60000L)))
        assertEquals("อีก 6 วัน 23 ชม.", Ahead.dueIn(now, deadline(3, now + (6 * 24 + 23) * 60 * 60000L)))
        assertEquals("อีก 7 วัน", Ahead.dueIn(now, deadline(4, now + (7 * 24 + 5) * 60 * 60000L)))
    }

    @Test fun lateDeadlineCountsRealTime() {
        val now = Clock.at(today, 12 * 60)
        assertEquals("เลย 5 นาที", Ahead.dueIn(now, deadline(1, now - 5 * 60000L)))
        assertEquals("เลย 2 ชม. 30 นาที", Ahead.dueIn(now, deadline(2, now - 150 * 60000L)))
        assertEquals("เลย 1 วัน 2 ชม.", Ahead.dueIn(now, deadline(3, now - 26 * 60 * 60000L)))
    }

    @Test fun spanNeverShowsNegative() {
        assertEquals("0 นาที", Ahead.span(0L))
        assertEquals("0 นาที", Ahead.span(-5000L))
        assertEquals("59 นาที", Ahead.span(59 * 60000L))
        assertEquals("1 ชม.", Ahead.span(60 * 60000L))
    }

    @Test fun nextItemsSkipDoneAndEnded() {
        val now = Clock.at(today, 12 * 60)
        val list = listOf(
            deadline(1, Clock.at(today.plusDays(3), 9 * 60), done = true),
            deadline(2, Clock.at(today.plusDays(5), 9 * 60)),
            deadline(3, Clock.at(today.minusDays(1), 9 * 60)),
            appt(4, Clock.at(today, 8 * 60), Clock.at(today, 9 * 60)),
            appt(5, Clock.at(today.plusDays(23), 9 * 60), Clock.at(today.plusDays(23), 10 * 60)))
        assertEquals(listOf(3L, 2L), Ahead.deadlines(list).map { it.id })
        assertEquals(listOf(5L), Ahead.appointments(list, now).map { it.id })
    }

    @Test fun deadlineNeedsADueDate() {
        val v = TaskSheet.Values("ส่งรายงาน", "", 0L, 2, "เรียน", false, 0, Deadline.DEFAULT, 0L, 0L, "", "", Task.DEADLINE, false)
        assertEquals("เดตไลน์ต้องมีวันครบกำหนด", TaskSaving.problem(emptyList(), null, v))
        val ok = TaskSheet.Values("ส่งรายงาน", "", Clock.at(today, 17 * 60), 2, "เรียน", false, 0, Deadline.DEFAULT, 0L, 0L, "", "", Task.DEADLINE, false)
        assertNull(TaskSaving.problem(emptyList(), null, ok))
    }

    private val noon = Clock.at(today, 12 * 60)

    @Test fun everyUpcomingAppointmentIsListedSoonestFirst() {
        val list = listOf(
            appt(1, Clock.at(today.plusDays(9), 600), Clock.at(today.plusDays(9), 660)),
            appt(2, Clock.at(today.plusDays(1), 600), Clock.at(today.plusDays(1), 660)),
            appt(3, Clock.at(today.plusDays(40), 600), Clock.at(today.plusDays(40), 660)),
            appt(4, Clock.at(today.plusDays(3), 600), Clock.at(today.plusDays(3), 660)),
            appt(5, Clock.at(today.plusDays(5), 600), Clock.at(today.plusDays(5), 660)),
            appt(6, Clock.at(today.plusDays(7), 600), Clock.at(today.plusDays(7), 660)),
            appt(7, Clock.at(today.plusDays(2), 600), Clock.at(today.plusDays(2), 660))
        )
        assertEquals(listOf(2L, 7L, 4L, 5L, 6L, 1L, 3L), Ahead.appointments(list, noon).map { it.id })
        assertTrue(list.size > Ahead.HOME_CAP)
    }

    @Test fun anAppointmentThatAlreadyEndedIsNotListed() {
        val past = appt(1, Clock.at(today, 8 * 60), Clock.at(today, 9 * 60))
        val going = appt(2, Clock.at(today, 11 * 60), Clock.at(today, 13 * 60))
        assertEquals(listOf(2L), Ahead.appointments(listOf(past, going), noon).map { it.id })
    }

    @Test fun everyUnfinishedDeadlineIsListedAndOverdueOnesComeFirst() {
        val list = listOf(
            deadline(1, Clock.at(today.plusDays(4), 600)),
            deadline(2, Clock.at(today.minusDays(2), 600)),
            deadline(3, Clock.at(today.plusDays(1), 600)),
            deadline(4, Clock.at(today.plusDays(1), 600), done = true),
            deadline(5, 0L),
            deadline(6, Clock.at(today.plusDays(30), 600)),
            deadline(7, Clock.at(today, 15 * 60))
        )
        assertEquals(listOf(2L, 7L, 3L, 1L, 6L), Ahead.deadlines(list).map { it.id })
    }

    @Test fun deadlinesAndAppointmentsDoNotHideEachOther() {
        val list = listOf(
            appt(1, Clock.at(today.plusDays(2), 600), Clock.at(today.plusDays(2), 660)),
            deadline(2, Clock.at(today.plusDays(2), 600))
        )
        assertEquals(1, Ahead.appointments(list, noon).size)
        assertEquals(1, Ahead.deadlines(list).size)
    }
}
