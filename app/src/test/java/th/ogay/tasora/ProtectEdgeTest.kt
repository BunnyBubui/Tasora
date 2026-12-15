package th.ogay.tasora

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Edge cases for protected time: odd sleep hours, saving and loading, and what "no room" looks like. */
class ProtectEdgeTest {
    private val wed = LocalDate.of(2026, 12, 9)
    private val thu = wed.plusDays(1)
    private val night = Protect(sleepOn = true)

    @Test fun equalStartAndEndMeansNoSleepAtAll() {
        val p = Protect(sleepOn = true, sleepStart = 600, sleepEnd = 600)
        assertTrue(p.sleepPieces(wed).isEmpty())
        assertEquals(0, p.clash(wed, 0, 1440))
    }

    @Test fun anAfternoonNapStaysOnItsOwnDay() {
        val nap = Protect(sleepOn = true, sleepStart = 13 * 60, sleepEnd = 14 * 60)
        assertFalse(nap.crosses)
        val pieces = nap.sleepPieces(wed)
        assertEquals(1, pieces.size)
        assertArrayEquals(intArrayOf(780, 840), pieces[0])
        assertEquals(20, nap.clash(wed, 12 * 60 + 40, 13 * 60 + 20))
        assertEquals(wed, nap.tonight(wed, 100))
    }

    @Test fun sleepFromMidnightToMorningIsOnePieceOnTheSameDay() {
        val p = Protect(sleepOn = true, sleepStart = 0, sleepEnd = 6 * 60)
        assertFalse(p.crosses)
        assertEquals(360, p.clash(wed, 0, 600))
        assertEquals(1, p.sleepPieces(wed).size)
    }

    @Test fun waitingUntilMidnightLeavesNoMorningPiece() {
        // 22:30 to 00:00: the morning piece is empty, so a task at 00:00 is free.
        val p = Protect(sleepOn = true, sleepStart = 22 * 60 + 30, sleepEnd = 0)
        assertEquals(0, p.clash(wed, 0, 60))
        assertEquals(90, p.clash(wed, 22 * 60 + 30, 1440))
    }

    @Test fun noNightsKeptMeansNoSleep() {
        val p = night.copy(days = 0)
        assertTrue(p.sleepPieces(wed).isEmpty())
        assertEquals(0, p.clash(wed, 1350, 1440))
    }

    @Test fun skippingTonightKeepsLastNightsMorningAndTomorrowsEvening() {
        val p = night.copy(skip = wed.toEpochDay())
        // Wednesday morning still belongs to Tuesday night, so it stays; Wednesday evening is skipped.
        assertEquals(listOf(listOf(0, 390)), p.sleepPieces(wed).map { it.toList() })
        // Thursday morning belongs to the skipped Wednesday night; Thursday evening is back.
        assertEquals(listOf(listOf(1350, 1440)), p.sleepPieces(thu).map { it.toList() })
    }

    @Test fun aRangeThatRunsPastMidnightIsCheckedUntilMidnight() {
        val late = Task(1, 0, "ดึก", "", false, false, 0L, 0, 2, "เรียน", false, 0, 0, 0L, Clock.at(wed, 21 * 60), Clock.at(thu, 60), "", "")
        assertEquals(90, night.clash(late))
        val noRange = Task(2, 0, "ไม่กำหนด", "", false, false, 0L, 0, 2, "เรียน", false, 0, 0)
        assertEquals(0, night.clash(noRange))
    }

    @Test fun noRoomMeansNoSuggestion() {
        // Free time is 06:30 to 22:30, 960 minutes. A 1000-minute range fits nowhere.
        assertNull(night.suggest(wed, 0, 1000))
        assertNull(night.suggest(wed, 600, 600))
        assertNull(night.suggest(wed, 700, 600))
    }

    @Test fun aSuggestionNeverTouchesSleep() {
        for (s in 0..1380 step 30) {
            val r = night.suggest(wed, s, s + 60) ?: continue
            assertEquals("suggestion for $s clashes", 0, night.clash(wed, r[0], r[1]))
            assertEquals(60, r[1] - r[0])
            assertTrue(r[0] >= 0 && r[1] <= 1440)
        }
    }

    @Test fun settingsSurviveSavingAndLoading() {
        val p = Protect(sleepOn = true, sleepStart = 23 * 60, sleepEnd = 7 * 60, days = 0b0011111, mealsOn = true,
            meals = listOf(intArrayOf(420, 450), intArrayOf(720, 780), intArrayOf(1080, 1140)))
        val back = Protect.fromJson(JSONObject(p.json().toString()))!!
        assertEquals(p.sleepOn, back.sleepOn)
        assertEquals(p.sleepStart, back.sleepStart)
        assertEquals(p.sleepEnd, back.sleepEnd)
        assertEquals(p.days, back.days)
        assertEquals(p.mealsOn, back.mealsOn)
        assertEquals(p.meals.map { it.toList() }, back.meals.map { it.toList() })
        // "ข้ามคืนนี้" is for one night only, so a backup never carries it.
        assertEquals(-1L, Protect.fromJson(JSONObject(p.copy(skip = 5L).json().toString()))!!.skip)
    }

    @Test fun anImportedBackupCannotBreakTheLimits() {
        val raw = JSONObject("""{"sleepOn":true,"sleepStart":5000,"sleepEnd":-30,"days":255,"mealsOn":true,"meals":[[-5,9999]]}""")
        val p = Protect.fromJson(raw)!!
        assertEquals(1439, p.sleepStart)
        assertEquals(0, p.sleepEnd)
        assertEquals(0x7F, p.days)
        assertEquals(0, p.meals[0][0])
        assertEquals(1440, p.meals[0][1])
        assertEquals(3, p.meals.size)
        assertNull(Protect.fromJson(null))
    }

    @Test fun mealsOnlyCountWhenSwitchedOnAndWellFormed() {
        val list = listOf(intArrayOf(420, 450), intArrayOf(800, 700), intArrayOf(1080, 1140))
        assertTrue(Protect(mealsOn = false, meals = list).mealPieces().isEmpty())
        assertEquals(2, Protect(mealsOn = true, meals = list).mealPieces().size)
    }

    @Test fun theLabelReadsAsStartAndWake() {
        assertEquals("นอน 22:30 ถึง 06:30", Protect().label())
    }

    @Test fun mealBandsShowOnlyOnTheChosenWeekdays() {
        // Wednesday is bit 2 (Monday = bit 0). Keep Monday to Friday and drop the weekend.
        val p = Protect(mealsOn = true, mealDays = 0b0011111)
        assertEquals(3, p.mealPieces(wed).size)
        assertEquals(3, p.mealPieces(LocalDate.of(2026, 12, 11)).size)
        assertTrue(p.mealPieces(LocalDate.of(2026, 12, 12)).isEmpty())
        assertTrue(p.mealPieces(LocalDate.of(2026, 12, 13)).isEmpty())
        assertTrue(Protect(mealsOn = false).mealPieces(wed).isEmpty())
        assertTrue(Protect(mealsOn = true, mealDays = 0).mealPieces(wed).isEmpty())
    }

    @Test fun mealDaysSurviveSavingAndOldBackupsKeepEveryDay() {
        val p = Protect(mealsOn = true, mealDays = 0b1100001)
        assertEquals(0b1100001, Protect.fromJson(JSONObject(p.json().toString()))!!.mealDays)
        // A backup written before this setting existed has no "mealDays", so every day stays on.
        assertEquals(0x7F, Protect.fromJson(JSONObject("""{"mealsOn":true}"""))!!.mealDays)
        // Bits beyond the seven weekdays are dropped: 9999 keeps only its low seven bits.
        assertEquals(9999 and 0x7F, Protect.fromJson(JSONObject("""{"mealDays":9999}"""))!!.mealDays)
    }

    @Test fun theSleepRefusalIsGentleAndSaysTheMinutes() {
        val msg = Protect.refusal(45)
        assertTrue(msg.contains("45 นาที"))
        assertTrue(msg.contains("ตั้งทับไม่ได้"))
    }
}
