package th.ogay.tasora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskSavingTest {
    private val hour = 3_600_000L
    private fun values(reminder: Long, repeat: Int, start: Long, end: Long) =
        TaskSheet.Values("งาน", "", reminder, 2, "เรียน", false, repeat, 0, start, end)

    @Test fun repeatNeedsSomeTime() {
        assertEquals("งานทำซ้ำต้องกำหนดเวลา", TaskSaving.problem(emptyList(), null, values(0L, 1, 0L, 0L)))
    }

    @Test fun repeatIsAllowedWithJustATimeRange() {
        assertNull(TaskSaving.problem(emptyList(), null, values(0L, 7, 10 * hour, 11 * hour)))
    }

    @Test fun rangeShorterThanFifteenMinutesIsRefused() {
        assertEquals("เวลาสิ้นสุดต้องอยู่หลังเวลาเริ่มอย่างน้อย 15 นาที", TaskSaving.problem(emptyList(), null, values(0L, 0, 10 * hour, 10 * hour + 10 * 60_000L)))
    }
}
