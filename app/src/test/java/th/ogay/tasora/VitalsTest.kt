package th.ogay.tasora

import org.junit.Assert.assertEquals
import org.junit.Test

class VitalsTest {
    @Test fun ringFillsUpToTheGoalAndNoFurther() {
        assertEquals(0f, Vitals.fraction(0, 20), 0.001f)
        assertEquals(0.5f, Vitals.fraction(10, 20), 0.001f)
        assertEquals(1f, Vitals.fraction(20, 20), 0.001f)
        assertEquals(1f, Vitals.fraction(45, 20), 0.001f)
    }

    @Test fun aZeroGoalNeverDivides() {
        assertEquals(0f, Vitals.fraction(5, 0), 0f)
        assertEquals(0f, Vitals.fraction(5, -3), 0f)
        assertEquals(0f, Vitals.fraction(-5, 20), 0f)
    }

    @Test fun nudgeStaysBetweenZeroAndTheTop() {
        assertEquals(0, Vitals.nudge(0, -30, 840))
        assertEquals(30, Vitals.nudge(0, 30, 840))
        assertEquals(840, Vitals.nudge(840, 30, 840))
        assertEquals(810, Vitals.nudge(840, -30, 840))
        assertEquals(0, Vitals.nudge(10, -30, 840))
    }

    @Test fun sleepShowsAsHours() {
        assertEquals("0", Vitals.hours(0))
        assertEquals("7.5", Vitals.hours(450))
        assertEquals("8", Vitals.hours(480))
        assertEquals("6.5", Vitals.hours(390))
        assertEquals("14", Vitals.hours(840))
    }

    @Test fun myTimeAddsRenamesAndRemoves() {
        val start = listOf("เขียนนิยาย", "ฝึกแต่งหน้า")
        assertEquals(listOf("เขียนนิยาย", "ฝึกแต่งหน้า", "ออกไปกินข้าว"), MyTime.edit(start, null, " ออกไปกินข้าว "))
        assertEquals(start, MyTime.edit(start, null, "   "))
        assertEquals(listOf("เขียนนิยาย", "ฝึกวาดรูป"), MyTime.edit(start, 1, "ฝึกวาดรูป"))
        assertEquals(listOf("ฝึกแต่งหน้า"), MyTime.edit(start, 0, ""))
        assertEquals(start, MyTime.edit(start, 5, "x"))
    }

    @Test fun myTimeKeepsAtMostTwentyItems() {
        val full = (1..20).map { "งาน $it" }
        assertEquals(20, MyTime.edit(full, null, "ใหม่").size)
    }
}
