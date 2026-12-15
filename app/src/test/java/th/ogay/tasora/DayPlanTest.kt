package th.ogay.tasora

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The rules behind the day screen: what appears on a day, where the "+" button starts, and how a dragged block moves. */
class DayPlanTest {
    private val wed = LocalDate.of(2026, 12, 9)
    private val thu = wed.plusDays(1)
    private val sleep = Protect(sleepOn = true)

    private fun task(
        id: Long, start: Long = 0L, end: Long = 0L, reminder: Long = 0L, parent: Long = 0L, done: Boolean = false,
        kind: Int = Task.TASK, allDay: Boolean = false, priority: Int = 2, position: Int = 0
    ) = Task(id, parent, "งาน$id", "", done, false, reminder, position, priority, "เรียน", false, 0, 0, 0L, start, end, "", "", kind, allDay)

    // ------------------------------------------------------------ what appears on a day

    @Test fun aTimedTaskIsABlockOnItsOwnDayOnly() {
        val a = task(1, Clock.at(wed, 600), Clock.at(wed, 660))
        val b = task(2, Clock.at(thu, 600), Clock.at(thu, 660))
        assertEquals(listOf(1L), DayPlan.blocksOn(listOf(a, b), wed).map { it.id })
        assertEquals(listOf(2L), DayPlan.blocksOn(listOf(a, b), thu).map { it.id })
    }

    @Test fun anAllDayAppointmentIsNotABlockButIsAnAppointment() {
        val allDay = task(1, Clock.at(wed, 0), Clock.at(thu, 0), kind = Task.APPOINTMENT, allDay = true)
        val timed = task(2, Clock.at(wed, 540), Clock.at(wed, 600), kind = Task.APPOINTMENT)
        val plain = task(3, Clock.at(wed, 540), Clock.at(wed, 600))
        val all = listOf(allDay, timed, plain)
        assertEquals(listOf(2L, 3L), DayPlan.blocksOn(all, wed).map { it.id })
        assertEquals(listOf(1L, 2L), DayPlan.apptsOn(all, wed).map { it.id })
    }

    @Test fun aTaskWithoutARangeIsNeverABlock() {
        assertTrue(DayPlan.blocksOn(listOf(task(1), task(2, reminder = Clock.at(wed, 600))), wed).isEmpty())
    }

    @Test fun deadlinesAppearOnTheirDueDayAndPlainRemindersDoNot() {
        val dl = task(1, reminder = Clock.at(wed, 17 * 60), kind = Task.DEADLINE)
        val later = task(2, reminder = Clock.at(thu, 17 * 60), kind = Task.DEADLINE)
        val plain = task(3, reminder = Clock.at(wed, 17 * 60))
        assertEquals(listOf(1L), DayPlan.deadlinesOn(listOf(dl, later, plain), wed).map { it.id })
    }

    @Test fun reminderPillsSkipDeadlinesAndTasksThatHaveARange() {
        val pill = task(1, reminder = Clock.at(wed, 540))
        val deadline = task(2, reminder = Clock.at(wed, 540), kind = Task.DEADLINE)
        val ranged = task(3, Clock.at(wed, 600), Clock.at(wed, 660), reminder = Clock.at(wed, 590))
        val otherDay = task(4, reminder = Clock.at(thu, 540))
        assertEquals(listOf(1L), DayPlan.reminders(listOf(pill, deadline, ranged, otherDay), wed).map { it.id })
    }

    @Test fun untimedTasksShowOnlyTodayMostUrgentFirst() {
        val calm = task(1, priority = 3, position = 0)
        val urgentLater = task(2, priority = 1, position = 5)
        val urgentFirst = task(3, priority = 1, position = 2)
        val done = task(4, done = true)
        val timed = task(5, Clock.at(wed, 600), Clock.at(wed, 660))
        val reminded = task(6, reminder = Clock.at(wed, 600))
        val sub = task(7, parent = 1)
        val all = listOf(calm, urgentLater, urgentFirst, done, timed, reminded, sub)
        assertEquals(listOf(3L, 2L, 1L), DayPlan.loose(all, wed, wed).map { it.id })
        assertTrue(DayPlan.loose(all, thu, wed).isEmpty())
        assertTrue(DayPlan.loose(all, wed.minusDays(1), wed).isEmpty())
    }

    // ------------------------------------------------------------ the "+" button

    @Test fun plusStartsAtTheNextHalfHourToday() {
        assertEquals(630, DayPlan.fabMinute(wed, wed, 10 * 60 + 10))
        assertEquals(660, DayPlan.fabMinute(wed, wed, 10 * 60 + 30))
        assertEquals(30, DayPlan.fabMinute(wed, wed, 0))
    }

    @Test fun plusNeverStartsAfterElevenAtNight() {
        assertEquals(1380, DayPlan.fabMinute(wed, wed, 23 * 60 + 50))
        assertEquals(1380, DayPlan.fabMinute(wed, wed, 22 * 60 + 40))
    }

    @Test fun plusStartsAtNineOnOtherDays() {
        assertEquals(540, DayPlan.fabMinute(thu, wed, 15 * 60))
        assertEquals(540, DayPlan.fabMinute(wed.minusDays(3), wed, 15 * 60))
    }

    @Test fun aTimeInsideSleepMovesToWakeUpTime() {
        // Sleep is 22:30 to 06:30. At 05:00 the next half hour is 05:30, which is still asleep.
        assertEquals(390, DayPlan.freeFrom(sleep, wed, DayPlan.fabMinute(wed, wed, 5 * 60)))
        assertEquals(390, DayPlan.freeFrom(sleep, wed, 0))
        assertEquals(390, DayPlan.freeFrom(sleep, wed, 389))
    }

    @Test fun aTimeOutsideSleepStaysWhereItIs() {
        assertEquals(390, DayPlan.freeFrom(sleep, wed, 390))
        assertEquals(630, DayPlan.freeFrom(sleep, wed, 630))
        assertEquals(1349, DayPlan.freeFrom(sleep, wed, 1349))
        assertEquals(330, DayPlan.freeFrom(Protect(), wed, 330))
        assertEquals(330, DayPlan.freeFrom(sleep.copy(days = 0), wed, 330))
    }

    @Test fun whenSleepRunsToTheEndOfTheDayNothingIsFree() {
        // At 22:10 the next half hour is 22:30, the minute sleep starts. Nothing is left today.
        val start = DayPlan.fabMinute(wed, wed, 22 * 60 + 10)
        assertEquals(1350, start)
        assertEquals(1440, DayPlan.freeFrom(sleep, wed, start))
    }

    @Test fun aShortNapIsSkippedToo() {
        val nap = Protect(sleepOn = true, sleepStart = 13 * 60, sleepEnd = 14 * 60)
        assertEquals(840, DayPlan.freeFrom(nap, wed, 13 * 60 + 15))
        assertEquals(780 - 30, DayPlan.freeFrom(nap, wed, 780 - 30))
    }

    // ------------------------------------------------------------ taps and drags

    @Test fun aTapLandsInTheHalfHourItIsIn() {
        // 12 px of padding above 00:00 and 72 px per hour, so 09:30 starts at 12 + 9.5 * 72 = 696.
        assertEquals(570, DayPlan.slotMinute(696f + 5f, 12f, 72f))
        assertEquals(600, DayPlan.slotMinute(12f + 72f * 10.4f, 12f, 72f))
        assertEquals(0, DayPlan.slotMinute(12f + 5f, 12f, 72f))
    }

    @Test fun aTapAboveOrBelowTheAxisStaysInsideTheDay() {
        assertEquals(0, DayPlan.slotMinute(0f, 12f, 72f))
        assertEquals(0, DayPlan.slotMinute(-300f, 12f, 72f))
        assertEquals(1410, DayPlan.slotMinute(5000f, 12f, 72f))
    }

    @Test fun halfAStepRoundsAwayFromZeroInBothDirections() {
        // 60 px per hour is one pixel per minute.
        assertEquals(15, DayPlan.snap(7.5f, 60f))
        assertEquals(-15, DayPlan.snap(-7.5f, 60f))
        assertEquals(0, DayPlan.snap(7.4f, 60f))
        assertEquals(0, DayPlan.snap(-7.4f, 60f))
        assertEquals(30, DayPlan.snap(22.5f, 60f))
        assertEquals(-30, DayPlan.snap(-22.5f, 60f))
        assertEquals(0, DayPlan.snap(0f, 60f))
    }

    @Test fun dragMovesKeepTheLength() {
        assertArrayEquals(intArrayOf(630, 690), DayPlan.drag(3, 600, 660, 30))
        assertArrayEquals(intArrayOf(570, 630), DayPlan.drag(3, 600, 660, -30))
    }

    @Test fun aMovedBlockStopsAtMidnightOnBothEnds() {
        assertArrayEquals(intArrayOf(0, 60), DayPlan.drag(3, 30, 90, -100))
        assertArrayEquals(intArrayOf(1380, 1440), DayPlan.drag(3, 1350, 1410, 100))
    }

    @Test fun resizingTheTopEdgeKeepsAtLeastOneStep() {
        assertArrayEquals(intArrayOf(570, 660), DayPlan.drag(1, 600, 660, -30))
        assertArrayEquals(intArrayOf(645, 660), DayPlan.drag(1, 600, 660, 100))
        assertArrayEquals(intArrayOf(0, 660), DayPlan.drag(1, 600, 660, -5000))
    }

    @Test fun resizingTheBottomEdgeKeepsAtLeastOneStep() {
        assertArrayEquals(intArrayOf(600, 690), DayPlan.drag(2, 600, 660, 30))
        assertArrayEquals(intArrayOf(600, 615), DayPlan.drag(2, 600, 660, -100))
        assertArrayEquals(intArrayOf(600, 1440), DayPlan.drag(2, 600, 660, 2000))
    }

    @Test fun shortBlocksAtTheEdgeOfTheDayCanBeDraggedWithoutCrashing() {
        // Kotlin's coerceIn throws when the lower limit is above the upper one. A 10-minute block
        // that ends before 00:15, or starts after 23:45, used to hit exactly that.
        val top = DayPlan.drag(1, 0, 10, 5)
        assertTrue(top[0] in 0 until top[1])
        val bottom = DayPlan.drag(2, 1430, 1440, -5)
        assertEquals(1440, bottom[1])
        assertTrue(bottom[0] < bottom[1])
        val tiny = DayPlan.drag(2, 1435, 1440, 30)
        assertTrue(tiny[0] < tiny[1] && tiny[1] <= 1440)
    }

    @Test fun noDragEverLeavesTheDayOrCollapsesABlock() {
        for (mode in 1..3) for (s0 in 0..1435 step 5) for (len in listOf(5, 10, 15, 30, 60, 240, 1440 - s0)) {
            val e0 = s0 + len
            if (len < 5 || e0 > 1440) continue
            for (delta in -1500..1500 step 15) {
                val r = DayPlan.drag(mode, s0, e0, delta)
                assertTrue("mode $mode $s0-$e0 by $delta gave ${r[0]}-${r[1]}", r[0] >= 0 && r[0] < r[1] && r[1] <= 1440)
                if (mode == 3) assertEquals("a move changed the length", len, r[1] - r[0])
            }
        }
    }
}
