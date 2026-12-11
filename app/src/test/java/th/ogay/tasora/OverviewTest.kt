package th.ogay.tasora

import org.junit.Assert.assertEquals
import org.junit.Test

class OverviewTest {
    private fun make(id: Long, kind: Int, done: Boolean = false) =
        Task(id, 0, "งาน", "", done, false, 0L, 0, 2, "เรียน", false, 0, 0, 0L, 0L, 0L, "", "", kind, false)

    @Test fun onlyPlainTasksAreCounted() {
        val all = listOf(
            make(1, Task.TASK, done = true), make(2, Task.TASK), make(3, Task.TASK),
            make(4, Task.DEADLINE, done = true), make(5, Task.DEADLINE), make(6, Task.APPOINTMENT))
        val work = Overview.work(all)
        assertEquals(3, work.size)
        assertEquals(1, work.count { it.done })
    }

    @Test fun tickingADeadlineDoesNotMoveTheBar() {
        val before = listOf(make(1, Task.TASK, done = true), make(2, Task.TASK), make(3, Task.DEADLINE))
        val after = listOf(make(1, Task.TASK, done = true), make(2, Task.TASK), make(3, Task.DEADLINE, done = true))
        assertEquals(Overview.work(before).count { it.done }, Overview.work(after).count { it.done })
    }
}
