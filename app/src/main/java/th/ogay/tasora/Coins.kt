package th.ogay.tasora

import android.content.Context
import java.time.LocalDate

/**
 * v0.16 the coin jar. Ticking a task drops crystal stars into a jar on the home screen, and the stars pay for
 * rewards the user writes themselves.
 *
 * Two numbers are kept apart. "ได้มาทั้งหมด" ([earned]) counts every piece ever given and never falls, so the
 * jar itself never empties when a reward is paid for. "ใช้ได้" ([balance]) is what is left to spend.
 *
 * Everything here is plain data and arithmetic so it can be tested without a device. The rows live in the
 * `coins`, `rewards` and `redemptions` tables of [TaskStore]; the settings live in SharedPreferences.
 */

/** One line of the ledger: the task that gave the pieces, when, how many, and where they came from. */
data class CoinRow(val id: Long, val taskId: Long, val at: Long, val amount: Int, val source: Int) {
    companion object {
        /** The user ticked a task while the jar was on. */
        const val TICK = 0
        /** The one-time pour for tasks that were already done before the jar existed. */
        const val BACKFILL = 1
    }
}

/** A reward the user writes: a name, an icon key, how long it lasts (0 for no timer) and what it costs. */
data class Reward(val id: Long, val name: String, val icon: String, val minutes: Int, val price: Int)

/**
 * A reward that has been paid for. [startedAt] is when the timer began and is 0 until the user starts it;
 * [endedAt] is when the ticket was closed, by the user or by its own clock.
 */
data class Redemption(
    val id: Long, val rewardId: Long, val name: String, val icon: String,
    val minutes: Int, val price: Int, val at: Long, val startedAt: Long, val endedAt: Long
) {
    /** When the timer runs out, or 0 for a ticket with no timer or one that has not been started. */
    fun endsAt(): Long = if (startedAt <= 0L || minutes <= 0) 0L else startedAt + minutes * 60000L
    fun open(): Boolean = endedAt <= 0L
    fun left(now: Long): Long = if (endsAt() <= 0L) 0L else (endsAt() - now).coerceAtLeast(0L)
}

/** How the jar behaves. Kept as settings, not rows, so nothing grows with use. */
data class CoinSettings(
    val on: Boolean = true,
    val perP: List<Int> = DEFAULT_PER_P,
    /** false: crystal stars. true: gold coins. */
    val coinForm: Boolean = false,
    /** Stars follow the phone when it is tilted or shaken. Off saves battery. */
    val motion: Boolean = true
) {
    /** What one tick of [t] is worth. An appointment gives nothing: there is nothing to finish. */
    fun value(t: Task): Int = if (t.isAppointment) 0 else perP.getOrElse(t.priority.coerceIn(0, 4)) { 1 }

    companion object {
        /** P0 is worth most. The user can change every number in settings. */
        val DEFAULT_PER_P = listOf(5, 4, 3, 2, 1)
        /** One jar holds this many pieces; the next piece starts the next jar. */
        const val CAP = 100
        const val MAX_PER_P = 50

        private fun prefs(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

        fun load(c: Context): CoinSettings {
            val p = prefs(c)
            val raw = p.getString("coinPerP", "").orEmpty()
            val per = raw.split(',').mapNotNull { it.trim().toIntOrNull() }
            return CoinSettings(
                on = p.getBoolean("coinOn", true),
                perP = if (per.size == 5) per.map { it.coerceIn(0, MAX_PER_P) } else DEFAULT_PER_P,
                coinForm = p.getBoolean("coinForm", false),
                motion = p.getBoolean("coinMotion", true)
            )
        }

        fun save(c: Context, s: CoinSettings) {
            prefs(c).edit().putBoolean("coinOn", s.on).putString("coinPerP", s.perP.joinToString(","))
                .putBoolean("coinForm", s.coinForm).putBoolean("coinMotion", s.motion).apply()
        }

        /** True once the pour for already-finished tasks has run, so it never runs twice. */
        fun poured(c: Context): Boolean = prefs(c).getBoolean("coinPoured", false)
        fun markPoured(c: Context) { prefs(c).edit().putBoolean("coinPoured", true).apply() }
        /** Set back to false by "ล้างข้อมูลโหลเหรียญ", so a cleared jar can fill again from scratch. */
        fun clearPoured(c: Context) { prefs(c).edit().putBoolean("coinPoured", false).apply() }
    }
}

/** Sums over the ledger and the small pieces of arithmetic the screens need. */
object Coins {
    const val CAP = CoinSettings.CAP

    fun earned(rows: List<CoinRow>): Int = rows.sumOf { it.amount }

    /** What is left to spend: everything earned, less every reward paid for, never below zero. */
    fun balance(rows: List<CoinRow>, spent: Int): Int = (earned(rows) - spent).coerceAtLeast(0)

    /** Pieces given between [from] inclusive and [to] exclusive. The pour is left out: it is not work done now. */
    fun between(rows: List<CoinRow>, from: Long, to: Long): Int =
        rows.filter { it.source == CoinRow.TICK && it.at >= from && it.at < to }.sumOf { it.amount }

    /** Full jars finished so far. */
    fun jarsFull(earned: Int): Int = earned / CAP
    /** Pieces in the jar on the shelf right now, 0 to 99. */
    fun inJar(earned: Int): Int = earned % CAP
    /** Pieces still missing before the jar on the bench is full. */
    fun toFull(earned: Int): Int = CAP - inJar(earned)

    /** Pieces a day over the last [days] days, used to tell the user how long a price will take. */
    fun perDay(rows: List<CoinRow>, now: Long, days: Int = 7): Float {
        if (days <= 0) return 0f
        val from = Clock.startOf(Clock.dayOf(now).minusDays((days - 1).toLong()))
        val to = now + 1
        return between(rows, from, to) / days.toFloat()
    }

    /** Days of saving a price needs at the current rate, or -1 when nothing has been earned yet. */
    fun daysToAfford(price: Int, perDay: Float): Int {
        if (price <= 0) return 0
        if (perDay <= 0.01f) return -1
        return Math.ceil(price / perDay.toDouble()).toInt()
    }

    /** A price that would take about [days] days at the current rate, rounded to something readable. */
    fun priceForDays(days: Int, perDay: Float): Int {
        val raw = (days * perDay).toInt()
        if (raw <= 10) return raw.coerceAtLeast(1)
        val step = if (raw < 100) 5 else if (raw < 500) 10 else 50
        return (raw / step) * step
    }

    /** Pieces given on each of the last [days] days, oldest first, for the small week bars. */
    fun lastDays(rows: List<CoinRow>, now: Long, days: Int = 7): List<Int> {
        val today = Clock.dayOf(now)
        return (0 until days).map { i ->
            val d: LocalDate = today.minusDays((days - 1 - i).toLong())
            between(rows, Clock.startOf(d), Clock.startOf(d.plusDays(1)))
        }
    }

    /** Tasks that were already ticked before the jar existed, so the first pour can count them. */
    fun pourable(tasks: List<Task>, s: CoinSettings): List<Task> = tasks.filter { it.done && s.value(it) > 0 }
}

/** Everything the jar screens need, read once off the main thread so no screen touches the database while drawing. */
data class JarState(
    val rows: List<CoinRow>,
    val spent: Int,
    val rewards: List<Reward>,
    val tickets: List<Redemption>,
    val now: Long
) {
    val earned: Int get() = Coins.earned(rows)
    val balance: Int get() = Coins.balance(rows, spent)
    val today: Int get() = Coins.between(rows, Clock.startOf(Clock.dayOf(now)), now + 1)
    val week: Int get() = Coins.between(rows, Clock.startOf(Clock.dayOf(now).minusDays(6)), now + 1)
    val inJar: Int get() = Coins.inJar(earned)
    val jarsFull: Int get() = Coins.jarsFull(earned)
    /** The ticket being used right now, if there is one. */
    val ticket: Redemption? get() = tickets.firstOrNull { it.open() }

    companion object {
        fun read(store: TaskStore, now: Long = System.currentTimeMillis()): JarState =
            JarState(store.coins(), store.spent(), store.rewards(), store.redemptions(), now)
        fun empty(): JarState = JarState(emptyList(), 0, emptyList(), emptyList(), System.currentTimeMillis())
    }
}
