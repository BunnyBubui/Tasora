package th.ogay.tasora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpreadTest {
    private fun s(a: Int, b: Int) = Spread.Span(a, b)

    @Test fun separateBlocksUseTheWholeWidth() {
        val r = Spread.lanes(listOf(s(60, 120), s(120, 180), s(300, 360)), 6)
        assertEquals(listOf(0 to 1, 0 to 1, 0 to 1), r)
    }

    @Test fun twoOverlappingBlocksShareTheRowSideBySide() {
        val r = Spread.lanes(listOf(s(60, 120), s(90, 150)), 6)
        assertEquals(listOf(0 to 2, 1 to 2), r)
    }

    @Test fun aBlockStartingWhenAnotherEndsReusesItsColumn() {
        val r = Spread.lanes(listOf(s(60, 120), s(90, 150), s(120, 180)), 6)
        assertEquals(listOf(0 to 2, 1 to 2, 0 to 2), r)
    }

    @Test fun fourAtTheSameTimeGetFourColumnsInsteadOfStacking() {
        val r = Spread.lanes(List(4) { s(60, 120) }, 6)
        assertEquals(listOf(0, 1, 2, 3), r.map { it.first })
        assertTrue(r.all { it.second == 4 })
    }

    @Test fun neverMoreColumnsThanTheLimit() {
        val r = Spread.lanes(List(9) { s(60, 120) }, 6)
        assertTrue(r.all { it.first in 0..5 && it.second == 6 })
    }

    @Test fun aLongBlockKeepsItsColumnWhileShortOnesPassBeside() {
        val r = Spread.lanes(listOf(s(60, 300), s(70, 100), s(110, 140), s(150, 180)), 6)
        assertEquals(0, r[0].first)
        assertEquals(listOf(1, 1, 1), r.drop(1).map { it.first })
        assertTrue(r.all { it.second == 2 })
    }

    @Test fun groupsAreCountedSeparately() {
        val r = Spread.lanes(listOf(s(60, 120), s(70, 130), s(300, 360)), 6)
        assertEquals(listOf(0 to 2, 1 to 2, 0 to 1), r)
    }

    @Test fun nothingGivesNothing() {
        assertTrue(Spread.lanes(emptyList(), 6).isEmpty())
    }

    @Test fun pillsFarApartStayWhereTheyAre() {
        assertEquals(listOf(10f, 100f, 300f), Spread.stack(listOf(10f, 100f, 300f), 30f))
    }

    @Test fun pillsAtTheSameTimeStackDownward() {
        assertEquals(listOf(100f, 130f, 160f), Spread.stack(listOf(100f, 100f, 100f), 30f))
    }

    @Test fun aPushedPillPushesTheNextOne() {
        // 100 and 110 collide; 110 moves to 130; 140 is then too close to 130 and moves to 160.
        assertEquals(listOf(100f, 130f, 160f), Spread.stack(listOf(100f, 110f, 140f), 30f))
    }

    @Test fun aPillThatClearsThePushedOneKeepsItsSpot() {
        assertEquals(listOf(100f, 130f, 400f), Spread.stack(listOf(100f, 110f, 400f), 30f))
    }

    @Test fun noPillsNoWork() {
        assertTrue(Spread.stack(emptyList(), 30f).isEmpty())
    }
}
