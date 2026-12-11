package th.ogay.tasora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CoinsTest {
    private val today: LocalDate = LocalDate.of(2026, 12, 11)
    private val now = Clock.at(today, 14 * 60)
    private val s = CoinSettings()

    private fun task(id: Long, priority: Int, kind: Int = Task.TASK, done: Boolean = false) =
        Task(id, 0, "งาน", "", done, false, 0L, 0, priority, "เรียน", false, 0, 0, 0L, 0L, 0L, "", "", kind, false)

    private fun row(amount: Int, dayOffset: Long, source: Int = CoinRow.TICK) =
        CoinRow(0, 1, Clock.at(today.minusDays(dayOffset), 9 * 60), amount, source)

    @Test fun priorityDecidesTheAmount() {
        assertEquals(5, s.value(task(1, 0)))
        assertEquals(3, s.value(task(2, 2)))
        assertEquals(1, s.value(task(3, 4)))
    }

    @Test fun aDeadlineGivesCoinsAndAnAppointmentDoesNot() {
        assertEquals(3, s.value(task(1, 2, Task.DEADLINE)))
        assertEquals(0, s.value(task(2, 2, Task.APPOINTMENT)))
    }

    @Test fun settingsCanChangeEveryAmount() {
        val mine = CoinSettings(perP = listOf(20, 10, 5, 2, 1))
        assertEquals(20, mine.value(task(1, 0)))
        assertEquals(5, mine.value(task(2, 2)))
    }

    @Test fun earnedNeverFallsWhenARewardIsPaidFor() {
        val rows = listOf(row(5, 2), row(3, 1), row(6, 0))
        assertEquals(14, Coins.earned(rows))
        assertEquals(4, Coins.balance(rows, 10))
        // Spending more than was earned cannot push the balance below zero.
        assertEquals(0, Coins.balance(rows, 99))
        // The jar shows what was earned, so it is untouched by spending.
        assertEquals(14, Coins.inJar(Coins.earned(rows)))
    }

    @Test fun theJarFillsAtAHundredAndTheNextOneStarts() {
        assertEquals(0, Coins.jarsFull(99))
        assertEquals(99, Coins.inJar(99))
        assertEquals(1, Coins.toFull(99))
        assertEquals(1, Coins.jarsFull(100))
        assertEquals(0, Coins.inJar(100))
        assertEquals(4, Coins.jarsFull(438))
        assertEquals(38, Coins.inJar(438))
    }

    @Test fun todayCountsTicksOnlyAndLeavesThePourOut() {
        val rows = listOf(row(40, 0, CoinRow.BACKFILL), row(5, 0), row(9, 0), row(7, 1))
        val from = Clock.startOf(today)
        assertEquals(14, Coins.between(rows, from, now + 1))
        // The pour still counts towards the lifetime total and the spendable balance.
        assertEquals(61, Coins.earned(rows))
    }

    @Test fun theWeekBarsHaveOneNumberPerDayOldestFirst() {
        val bars = Coins.lastDays(listOf(row(4, 6), row(2, 6), row(9, 0)), now, 7)
        assertEquals(7, bars.size)
        assertEquals(6, bars.first())
        assertEquals(9, bars.last())
    }

    @Test fun aPriceIsTurnedIntoDaysOfSaving() {
        val rows = (0..6).map { row(14, it.toLong()) }
        val rate = Coins.perDay(rows, now)
        assertEquals(14f, rate, 0.01f)
        assertEquals(143, Coins.daysToAfford(2000, rate))
        assertEquals(3, Coins.daysToAfford(40, rate))
        // With nothing earned yet there is no honest answer, so the screens say so instead of printing a number.
        assertEquals(-1, Coins.daysToAfford(40, 0f))
    }

    @Test fun aSuggestedPriceMatchesTheDaysAsked() {
        assertEquals(40, Coins.priceForDays(3, 14f))
        assertEquals(1, Coins.priceForDays(1, 0.4f))
        assertTrue(Coins.priceForDays(30, 14f) % 10 == 0)
    }

    @Test fun thePourTakesFinishedTasksAndLeavesAppointmentsOut() {
        val all = listOf(
            task(1, 2, done = true), task(2, 0, done = true), task(3, 1),
            task(4, 2, Task.DEADLINE, done = true), task(5, 2, Task.APPOINTMENT, done = true))
        val list = Coins.pourable(all, s)
        assertEquals(listOf(1L, 2L, 4L), list.map { it.id })
        assertEquals(11, list.sumOf { s.value(it) })
    }

    @Test fun aTicketRunsUntilItsMinutesAreUp() {
        val start = Clock.at(today, 10 * 60)
        val t = Redemption(1, 1, "เล่นเกม", "game", 60, 40, start, start, 0L)
        assertEquals(start + 3600000L, t.endsAt())
        assertEquals(1800000L, t.left(start + 1800000L))
        assertEquals(0L, t.left(start + 7200000L))
        assertTrue(t.open())
        // A ticket that has not been started yet has no clock running.
        assertEquals(0L, t.copy(startedAt = 0L).endsAt())
    }

    @Test fun clearingCoinsAlsoClearsWhatWasSpent() {
        val rows = listOf(CoinRow(1, 1, 0, 5, CoinRow.TICK), CoinRow(2, 2, 0, 3, CoinRow.TICK))
        assertEquals(8, Coins.earned(rows))
        assertEquals(5, Coins.balance(rows, 3))
        // After the clear both lists are empty, so nothing old is subtracted from what comes next.
        val after = listOf(CoinRow(9, 9, 0, 2, CoinRow.TICK))
        assertEquals(0, Coins.balance(emptyList(), 0))
        assertEquals(2, Coins.balance(after, 0))
    }

    @Test fun anEmptyJarHasNoFullJarsAndNothingToSpend() {
        assertEquals(0, Coins.earned(emptyList()))
        assertEquals(0, Coins.balance(emptyList(), 0))
    }
}
