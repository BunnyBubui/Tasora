package th.ogay.tasora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** More checks on what can be saved: sleep, subtasks, prerequisites and the alert times of a deadline. */
class TaskRulesTest {
    private val hour = 3_600_000L
    private val wed = LocalDate.of(2026, 12, 9)
    private val sleep = Protect(sleepOn = true)

    private fun values(reminder: Long, repeat: Int, start: Long, end: Long, kind: Int = Task.TASK) =
        TaskSheet.Values("งาน", "", reminder, 2, "เรียน", false, repeat, 0, start, end, "", "", kind, false)

    private fun plain(id: Long, parent: Long = 0L, prerequisite: Long = 0L, start: Long = 0L, end: Long = 0L) =
        Task(id, parent, "งาน$id", "", false, false, 0L, 0, 2, "เรียน", false, 0, 0, prerequisite, start, end, "", "")

    @Test fun anOldRangeInsideSleepMayStayButCannotMoveInsideSleep() {
        val s = Clock.at(wed, 23 * 60)
        val e = Clock.at(wed, 23 * 60 + 30)
        val old = plain(1, start = s, end = e)
        assertNull(TaskSaving.problem(listOf(old), old, values(0L, 0, s, e), sleep))
        val moved = values(0L, 0, s + 15 * 60_000L, e + 15 * 60_000L)
        assertEquals(Protect.refusal(30), TaskSaving.problem(listOf(old), old, moved, sleep))
    }

    @Test fun movingARangeOutOfSleepIsAllowed() {
        val old = plain(1, start = Clock.at(wed, 23 * 60), end = Clock.at(wed, 23 * 60 + 30))
        val out = values(0L, 0, Clock.at(wed, 10 * 60), Clock.at(wed, 11 * 60))
        assertNull(TaskSaving.problem(listOf(old), old, out, sleep))
    }

    @Test fun aStartWithoutAnEndIsRefused() {
        val msg = "เวลาสิ้นสุดต้องอยู่หลังเวลาเริ่มอย่างน้อย 15 นาที"
        assertEquals(msg, TaskSaving.problem(emptyList(), null, values(0L, 0, 10 * hour, 0L)))
        assertEquals(msg, TaskSaving.problem(emptyList(), null, values(0L, 0, 10 * hour, 10 * hour)))
        assertNull(TaskSaving.problem(emptyList(), null, values(0L, 0, 10 * hour, 10 * hour + 15 * 60_000L)))
    }

    @Test fun aDeadlineNeedsADueDate() {
        assertEquals("เดตไลน์ต้องมีวันครบกำหนด", TaskSaving.problem(emptyList(), null, values(0L, 0, 0L, 0L, Task.DEADLINE)))
        assertNull(TaskSaving.problem(emptyList(), null, values(10 * hour, 0, 0L, 0L, Task.DEADLINE)))
    }

    @Test fun aTaskWithSubtasksCannotBecomeAnAppointment() {
        val parent = plain(1)
        val child = plain(2, parent = 1)
        val v = values(0L, 0, 10 * hour, 11 * hour, Task.APPOINTMENT)
        assertEquals("งานที่มีงานย่อยเปลี่ยนเป็นนัดไม่ได้", TaskSaving.problem(listOf(parent, child), parent, v))
        assertNull(TaskSaving.problem(listOf(parent), parent, v))
    }

    @Test fun aTaskThatOthersWaitForCannotRepeatOrBecomeAnAppointment() {
        val first = plain(1)
        val second = plain(2, prerequisite = 1)
        val all = listOf(first, second)
        assertEquals("งานที่เป็นเงื่อนไขของงานอื่นไม่สามารถทำซ้ำได้", TaskSaving.problem(all, first, values(0L, 7, 10 * hour, 11 * hour)))
        assertEquals("งานที่เป็นเงื่อนไขของงานอื่นเปลี่ยนเป็นนัดไม่ได้", TaskSaving.problem(all, first, values(0L, 0, 10 * hour, 11 * hour, Task.APPOINTMENT)))
    }

    @Test fun anAlertWithNoDueDateFiresNever() {
        assertTrue(Deadline.alertTimes(0L, false, Deadline.DEFAULT).all { it == 0L })
        assertTrue(Deadline.alertTimes(0L, true, 31).all { it == 0L })
    }

    @Test fun noAlertsChosenMeansNoAlertTimes() {
        val due = Clock.at(wed, 17 * 60)
        assertTrue(Deadline.alertTimes(due, false, 0).all { it == 0L })
        assertEquals(0, Deadline.count(0))
        assertEquals(5, Deadline.count(31))
    }

    @Test fun theMarksOnTheTrackChangeKindAtTheirBoundaries() {
        assertEquals((1..13).toList(), Ahead.ticks(wed, 14))
        assertEquals(listOf(7, 14), Ahead.ticks(wed, 15))
        assertEquals(11, Ahead.ticks(wed, 84).size)
        assertEquals(77, Ahead.ticks(wed, 84).last())
        assertEquals(listOf(23, 54, 82), Ahead.ticks(wed, 85))
        assertTrue(Ahead.ticks(wed, 0).isEmpty())
        assertTrue(Ahead.ticks(wed, -5).isEmpty())
    }
}
