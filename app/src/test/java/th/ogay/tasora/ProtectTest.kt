package th.ogay.tasora

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ProtectTest {
    private val wed = LocalDate.of(2026, 12, 9)
    private val p = Protect(sleepOn = true, sleepStart = 22 * 60 + 30, sleepEnd = 6 * 60 + 30)

    @Test fun nightCrossesMidnight() {
        val pieces = p.sleepPieces(wed)
        assertEquals(2, pieces.size)
        assertArrayEquals(intArrayOf(0, 390), pieces[0])
        assertArrayEquals(intArrayOf(1350, 1440), pieces[1])
    }

    @Test fun clashCountsMinutesInsideSleep() {
        assertEquals(30, p.clash(wed, 21 * 60 + 30, 23 * 60))
        assertEquals(0, p.clash(wed, 21 * 60 + 30, 22 * 60 + 30))
        assertEquals(30, p.clash(wed, 6 * 60, 7 * 60))
    }

    @Test fun suggestsNearestFreeRangeOfSameLength() {
        assertArrayEquals(intArrayOf(1290, 1350), p.suggest(wed, 1350, 1410))
        assertArrayEquals(intArrayOf(390, 450), p.suggest(wed, 360, 420))
        assertNull(Protect().suggest(wed, 0, 0))
    }

    @Test fun nightsFollowTheDayTheyStart() {
        // Only Monday night (bit 0) is kept: Monday evening and Tuesday early morning are covered, Wednesday is not.
        val mon = LocalDate.of(2026, 12, 7)
        val q = p.copy(days = 1)
        assertEquals(1, q.sleepPieces(mon).size)
        assertArrayEquals(intArrayOf(0, 390), q.sleepPieces(mon.plusDays(1))[0])
        assertEquals(0, q.sleepPieces(wed).size)
    }

    @Test fun skipTonightBeforeWakeMeansLastNight() {
        assertEquals(wed.minusDays(1), p.tonight(wed, 5 * 60))
        assertEquals(wed, p.tonight(wed, 9 * 60))
        val skipped = p.copy(skip = wed.toEpochDay())
        assertEquals(1, skipped.sleepPieces(wed).size)
        assertEquals(1, skipped.sleepPieces(wed.plusDays(1)).size)
        assertEquals(0, Protect().clash(wed, 1350, 1440))
    }

    @Test fun notesGroupByMonthNewestFirst() {
        val dec = Clock.at(wed, 600)
        val nov = Clock.at(LocalDate.of(2026, 11, 20), 600)
        val list = listOf(Note(1, 1, "สอบ", "", "ทบทวนครบ", "เรียน", false, nov), Note(2, 2, "ส่งรายงาน", "", "ส่งได้ 10 หน้า", "เรียน", false, dec))
        val groups = Notes.byMonth(list)
        assertEquals(12, groups[0].first.monthValue)
        assertEquals(1, Notes.search(list, "10 หน้า").size)
        assertEquals(2, Notes.search(list, " ").size)
    }
}
