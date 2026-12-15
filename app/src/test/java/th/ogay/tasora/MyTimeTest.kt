package th.ogay.tasora

import org.junit.Assert.assertEquals
import org.junit.Test

class MyTimeTest {
    private val start = listOf("เขียนนิยาย", "ฝึกแต่งหน้า")

    @Test fun addTrimsAndIgnoresBlank() {
        assertEquals(listOf("เขียนนิยาย", "ฝึกแต่งหน้า", "ออกไปกินข้าว"), MyTime.edit(start, null, " ออกไปกินข้าว "))
        assertEquals(start, MyTime.edit(start, null, "   "))
    }

    @Test fun renameChangesOnlyThatItem() {
        assertEquals(listOf("เขียนนิยาย", "ฝึกวาดรูป"), MyTime.edit(start, 1, "ฝึกวาดรูป"))
        assertEquals(start, MyTime.edit(start, 5, "x"))
    }

    @Test fun blankTextNeverDeletes() {
        // Deleting has its own button now, so an empty box must not remove anything by accident.
        assertEquals(start, MyTime.edit(start, 0, ""))
        assertEquals(start, MyTime.edit(start, 1, "  "))
    }

    @Test fun removeTakesOutOneItem() {
        assertEquals(listOf("ฝึกแต่งหน้า"), MyTime.remove(start, 0))
        assertEquals(listOf("เขียนนิยาย"), MyTime.remove(start, 1))
        assertEquals(start, MyTime.remove(start, 2))
        assertEquals(start, MyTime.remove(start, -1))
        assertEquals(emptyList<String>(), MyTime.remove(listOf("a"), 0))
    }

    @Test fun keepsAtMostTwentyItems() {
        val full = (1..20).map { "งาน $it" }
        assertEquals(20, MyTime.edit(full, null, "ใหม่").size)
    }
}
