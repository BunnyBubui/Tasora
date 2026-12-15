package th.ogay.tasora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PeopleTest {
    private val a = Meet(1, "กินข้าวกับเพื่อน", 20000, false)
    private val b = Meet(2, "โทรหาแม่", 19990, false)
    private val c = Meet(3, "ไปเที่ยวกับพี่", People.NO_DAY, false)
    private val d = Meet(4, "เจอรุ่นพี่", 19000, true)

    @Test fun sortedPutsDatedBeforeUndatedAndDoneLast() {
        assertEquals(listOf(2L, 1L, 3L, 4L), People.sorted(listOf(a, b, c, d)).map { it.id })
    }

    @Test fun sortedPutsNewestDoneFirst() {
        val older = d.copy(id = 5)
        assertEquals(listOf(5L, 4L), People.sorted(listOf(d, older)).map { it.id })
    }

    @Test fun jsonRoundTripKeepsThaiTextAndDates() {
        val back = People.parse(People.toJson(listOf(a, c, d)))
        assertEquals(listOf(a, c, d), back)
    }

    @Test fun brokenJsonGivesAnEmptyList() {
        assertTrue(People.parse("").isEmpty())
        assertTrue(People.parse("oops").isEmpty())
        assertTrue(People.parse("""[{"id":1,"t":"  "},5,null]""").isEmpty())
    }

    @Test fun addTrimsRefusesBlankAndKeepsIdsUnique() {
        val one = People.add(emptyList(), "  ดูหนังกับเพื่อน ", 20001, 100)
        assertEquals("ดูหนังกับเพื่อน", one[0].text)
        assertEquals(one, People.add(one, "   ", 5, 101))
        val two = People.add(one, "กินข้าว", People.NO_DAY, 100)
        assertEquals(2, two.map { it.id }.toSet().size)
    }

    @Test fun addStopsAtTheLimit() {
        val full = (1..People.MAX).map { Meet(it.toLong(), "x$it", People.NO_DAY, false) }
        assertEquals(People.MAX, People.add(full, "เกิน", 1, 999).size)
    }

    @Test fun changeUpdatesOneItemAndIgnoresBlank() {
        val next = People.change(listOf(a, b), 1, " ไปหาเพื่อน ", 20005)
        assertEquals(Meet(1, "ไปหาเพื่อน", 20005, false), next[0])
        assertEquals(b, next[1])
        assertEquals(listOf(a, b), People.change(listOf(a, b), 1, "  ", 5))
    }

    @Test fun toggleAndRemoveTouchOnlyTheirItem() {
        val flipped = People.toggle(listOf(a, b), 2)
        assertEquals(listOf(false, true), flipped.map { it.done })
        assertEquals(listOf(b), People.remove(listOf(a, b), 1))
        assertEquals(listOf(a, b), People.remove(listOf(a, b), 99))
    }

    @Test fun clearDoneRemovesOnlyFinishedItems() {
        val list = listOf(Meet(1, "a", People.NO_DAY, true), Meet(2, "b", People.NO_DAY, false), Meet(3, "c", 5L, true))
        assertEquals(listOf(2L), People.clearDone(list).map { it.id })
        assertEquals(listOf(list[1]), People.clearDone(listOf(list[1])))
        assertEquals(emptyList<Meet>(), People.clearDone(emptyList()))
    }
}
