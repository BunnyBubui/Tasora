package th.ogay.tasora

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** v0.15 deadlines: when the chosen alerts fire, and the words for them. */
object Deadline {
    val names = listOf("ตอนครบกำหนด", "ก่อน 1 ชั่วโมง", "ก่อน 1 วัน", "ก่อน 3 วัน", "ก่อน 1 สัปดาห์")
    /** "ตอนครบกำหนด" and "ก่อน 1 วัน". */
    const val DEFAULT = 1 or 4
    private val backDays = longArrayOf(0, 0, 1, 3, 7)

    /**
     * When each chosen alert fires, as epoch millis; 0 for the alerts not chosen.
     * [alerts] holds one bit per entry of [names]. An all-day deadline counts from 08:00 of its day.
     * Days are calendar days, so a clock change does not move an alert off its hour.
     */
    fun alertTimes(reminder: Long, allDay: Boolean, alerts: Int): LongArray {
        val out = LongArray(names.size)
        if (reminder <= 0) return out
        val zone = ZoneId.systemDefault()
        val base = if (allDay) Clock.dayOf(reminder).atTime(8, 0).atZone(zone) else Instant.ofEpochMilli(reminder).atZone(zone)
        for (i in names.indices) {
            if ((alerts and (1 shl i)) == 0) continue
            val at = if (i == 1) base.minusHours(1) else base.minusDays(backDays[i])
            out[i] = at.toInstant().toEpochMilli()
        }
        return out
    }

    fun count(alerts: Int): Int = names.indices.count { (alerts and (1 shl it)) != 0 }

    fun alertTitle(t: Task, slot: Int): String = when (slot) {
        0 -> if (t.allDay) "วันนี้ครบกำหนด" else "ครบกำหนดแล้ว"
        1 -> "อีก 1 ชั่วโมง ครบกำหนด"
        2 -> "พรุ่งนี้" + (if (t.allDay) "" else " " + Clock.hhmm(Clock.minuteOf(t.reminder))) + " ครบกำหนด"
        3 -> "อีก 3 วัน ครบกำหนด"
        else -> "อีก 1 สัปดาห์ ครบกำหนด"
    }

    fun overdue(t: Task, now: Long): Boolean = t.isDeadline && !t.done && t.reminder > 0 && t.dueAt() < now

    /** "พ. 16 ธ.ค. 17:00" or "ศ. 8 ม.ค. 2570 ทั้งวัน". */
    fun dueLabel(t: Task): String =
        Clock.dayLabel(Clock.dayOf(t.reminder)) + " " + if (t.allDay) "ทั้งวัน" else Clock.hhmm(Clock.minuteOf(t.reminder))
}

/** v0.14 how far away an appointment or a deadline is. Days are counted by calendar day, not by 24 hours. */
object Ahead {
    fun days(today: LocalDate, d: LocalDate): Int = ChronoUnit.DAYS.between(today, d).toInt()

    /**
     * Where the marks go on a track [days] long, as days from today:
     * one a day up to 14 days, one a week up to 12 weeks (84 days), otherwise one on the 1st of each month.
     */
    fun ticks(today: LocalDate, days: Int): List<Int> = when {
        days <= 1 -> emptyList()
        days <= 14 -> (1 until days).toList()
        days <= 84 -> (7 until days step 7).toList()
        else -> {
            val out = ArrayList<Int>()
            var m = today.withDayOfMonth(1).plusMonths(1)
            while (true) {
                val n = days(today, m)
                if (n >= days) break
                out.add(n)
                m = m.plusMonths(1)
            }
            out
        }
    }

    /** A solid pill once it is a week away or closer. */
    fun strong(days: Int): Boolean = days <= 7

    /** "20 นาที", "3 ชม." */
    fun left(ms: Long): String {
        val min = ((ms + 59999) / 60000).toInt()
        return if (min < 60) "$min นาที" else ((min + 30) / 60).toString() + " ชม."
    }

    /** How long until an appointment starts: "อีก 23 วัน", "พรุ่งนี้", "อีก 3 ชม.", "ถึงเวลาแล้ว". */
    fun until(now: Long, start: Long, allDay: Boolean): String {
        val d = days(Clock.dayOf(now), Clock.dayOf(start))
        return when {
            d >= 2 -> "อีก $d วัน"
            d == 1 -> "พรุ่งนี้"
            allDay -> "วันนี้"
            start <= now -> "ถึงเวลาแล้ว"
            else -> "อีก " + left(start - now)
        }
    }

    /**
     * A length of real time for a deadline: "9 นาที", "3 ชม. 20 นาที", "2 วัน 5 ชม.", "9 วัน".
     * Minutes round up, and hours stop mattering once it is a week or more.
     */
    fun span(ms: Long): String {
        val min = ((ms + 59999) / 60000).toInt().coerceAtLeast(0)
        val d = min / 1440
        val h = (min % 1440) / 60
        val m = min % 60
        return when {
            d >= 7 -> "$d วัน"
            d >= 1 -> if (h > 0) "$d วัน $h ชม." else "$d วัน"
            h >= 1 -> if (m > 0) "$h ชม. $m นาที" else "$h ชม."
            else -> "$m นาที"
        }
    }

    /**
     * How long until a deadline, or how late it is, counted in real time:
     * "อีก 3 ชม. 20 นาที", "อีก 2 วัน 5 ชม.", "เลย 1 วัน 2 ชม.". A deadline set for a whole day keeps the day words.
     */
    fun dueIn(now: Long, t: Task): String {
        val due = t.dueAt()
        val today = Clock.dayOf(now)
        if (!t.allDay) return if (due < now) "เลย " + span(now - due) else "อีก " + span(due - now)
        if (due < now) {
            val late = days(Clock.dayOf(due), today)
            return if (late >= 1) "เลย $late วัน" else "เลย " + left(now - due)
        }
        val d = days(today, Clock.dayOf(due))
        return when {
            d >= 2 -> "อีก $d วัน"
            d == 1 -> "พรุ่งนี้"
            else -> "วันนี้"
        }
    }

    /** How many appointments, and how many deadlines, the home screen lists before it offers "see all". */
    const val HOME_CAP = 5

    /** Appointments that have not ended yet, soonest first. */
    fun appointments(tasks: List<Task>, now: Long): List<Task> =
        tasks.filter { it.isAppointment && it.hasRange() && it.end > now }.sortedBy { it.start }

    /** Unticked deadlines, soonest first; overdue ones come first because they are due earliest. */
    fun deadlines(tasks: List<Task>): List<Task> =
        tasks.filter { it.isDeadline && !it.done && it.reminder > 0 }.sortedBy { it.dueAt() }
}
