package th.ogay.tasora

import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * v0.12 protected time. Kept as settings, not task rows, so nothing grows each day.
 * A night belongs to the date it starts on, so sleep can cross midnight (22:30 to 06:30).
 * [days] has one bit per weekday the night starts on, Monday = bit 0.
 * [skip] is the epoch day of one night switched off with "ข้ามคืนนี้", or -1.
 */
data class Protect(
    val sleepOn: Boolean = false,
    val sleepStart: Int = 22 * 60 + 30,
    val sleepEnd: Int = 6 * 60 + 30,
    val days: Int = 0x7F,
    val skip: Long = -1L,
    val mealsOn: Boolean = false,
    val meals: List<IntArray> = listOf(intArrayOf(7 * 60, 7 * 60 + 30), intArrayOf(12 * 60, 13 * 60), intArrayOf(18 * 60, 19 * 60)),
    /** One bit per weekday the meal bands show on, Monday = bit 0. */
    val mealDays: Int = 0x7F
) {
    val crosses: Boolean get() = sleepStart > sleepEnd

    private fun nightOn(d: LocalDate): Boolean =
        sleepOn && sleepStart != sleepEnd && (days shr (d.dayOfWeek.value - 1)) and 1 == 1 && d.toEpochDay() != skip

    /** Minutes of [day] that sleep covers, as [start, end) pairs. */
    fun sleepPieces(day: LocalDate): List<IntArray> {
        val out = ArrayList<IntArray>()
        if (crosses) {
            if (nightOn(day.minusDays(1))) out.add(intArrayOf(0, sleepEnd))
            if (nightOn(day)) out.add(intArrayOf(sleepStart, 1440))
        } else if (nightOn(day)) out.add(intArrayOf(sleepStart, sleepEnd))
        return out
    }

    /** Minutes of [s, e) on [day] that fall inside sleep. */
    fun clash(day: LocalDate, s: Int, e: Int): Int =
        sleepPieces(day).sumOf { p -> maxOf(0, minOf(e, p[1]) - maxOf(s, p[0])) }

    fun clash(t: Task): Int =
        if (!t.hasRange()) 0 else clash(Clock.dayOf(t.start), Clock.minuteOf(t.start), Clock.endMinute(t.start, t.end))

    /** The nearest range of the same length on the same day that keeps out of sleep, or null. */
    fun suggest(day: LocalDate, s: Int, e: Int): IntArray? {
        val len = e - s
        if (len <= 0) return null
        val tries = ArrayList<IntArray>()
        for (p in sleepPieces(day)) {
            tries.add(intArrayOf(p[0] - len, p[0]))
            tries.add(intArrayOf(p[1], p[1] + len))
        }
        return tries.filter { it[0] >= 0 && it[1] <= 1440 && clash(day, it[0], it[1]) == 0 }
            .minByOrNull { Math.abs(it[0] - s) }
    }

    /** The night "ข้ามคืนนี้" talks about: still last night while it is before wake-up time. */
    fun tonight(today: LocalDate, minute: Int): LocalDate = if (crosses && minute < sleepEnd) today.minusDays(1) else today

    fun skippedTonight(today: LocalDate, minute: Int): Boolean = skip == tonight(today, minute).toEpochDay()

    fun mealPieces(): List<IntArray> = if (mealsOn) meals.filter { it[1] > it[0] } else emptyList()

    /** The meal bands that show on [day], which is none on a weekday the person has switched off. */
    fun mealPieces(day: LocalDate): List<IntArray> =
        if ((mealDays shr (day.dayOfWeek.value - 1)) and 1 == 1) mealPieces() else emptyList()

    fun label(): String = "นอน " + Clock.hhmm(sleepStart) + " ถึง " + Clock.hhmm(sleepEnd)

    fun json(): JSONObject = JSONObject().put("sleepOn", sleepOn).put("sleepStart", sleepStart).put("sleepEnd", sleepEnd).put("days", days)
        .put("mealsOn", mealsOn).put("meals", JSONArray().apply { meals.forEach { put(JSONArray().put(it[0]).put(it[1])) } })
        .put("mealDays", mealDays)

    companion object {
        val mealNames = arrayOf("ข้าวเช้า", "ข้าวเที่ยง", "ข้าวเย็น")

        fun load(c: Context): Protect {
            val p = c.getSharedPreferences("protect", 0)
            val meals = (0 until 3).map { i ->
                val d = Protect().meals[i]
                intArrayOf(p.getInt("meal${i}s", d[0]), p.getInt("meal${i}e", d[1]))
            }
            return Protect(p.getBoolean("sleepOn", false), p.getInt("sleepStart", 1350), p.getInt("sleepEnd", 390),
                p.getInt("days", 0x7F), p.getLong("skip", -1L), p.getBoolean("mealsOn", false), meals, p.getInt("mealDays", 0x7F))
        }

        fun save(c: Context, v: Protect) {
            val e = c.getSharedPreferences("protect", 0).edit()
                .putBoolean("sleepOn", v.sleepOn).putInt("sleepStart", v.sleepStart).putInt("sleepEnd", v.sleepEnd)
                .putInt("days", v.days).putLong("skip", v.skip).putBoolean("mealsOn", v.mealsOn).putInt("mealDays", v.mealDays)
            v.meals.forEachIndexed { i, m -> e.putInt("meal${i}s", m[0]).putInt("meal${i}e", m[1]) }
            e.apply()
        }

        fun fromJson(o: JSONObject?): Protect? {
            o ?: return null
            val m = o.optJSONArray("meals")
            val d = Protect()
            val meals = (0 until 3).map { i ->
                val a = m?.optJSONArray(i)
                if (a != null) intArrayOf(a.optInt(0).coerceIn(0, 1440), a.optInt(1).coerceIn(0, 1440)) else d.meals[i]
            }
            return Protect(o.optBoolean("sleepOn"), o.optInt("sleepStart", 1350).coerceIn(0, 1439), o.optInt("sleepEnd", 390).coerceIn(0, 1439),
                o.optInt("days", 0x7F) and 0x7F, -1L, o.optBoolean("mealsOn"), meals, o.optInt("mealDays", 0x7F) and 0x7F)
        }

        /** The words shown when a range is refused, with the minutes. */
        fun refusal(minutes: Int): String = "เวลานี้ทับช่วงนอน " + minutes + " นาที ตั้งทับไม่ได้ ลองขยับออกมาสักนิดดีไหม พรุ่งนี้จะได้ไปต่อสบายขึ้น"
    }
}

/** Hour and minute wheels in a glass dialog. Minutes move in 5s. */
fun Activity.pickMinute(title: String, minute: Int, onPick: (Int) -> Unit) {
    val ink = getColor(R.color.ink)
    val hours = NumberPicker(this)
    val mins = NumberPicker(this)
    hours.minValue = 0; hours.maxValue = 23; hours.setFormatter { String.format("%02d", it) }
    mins.minValue = 0; mins.maxValue = 11; mins.displayedValues = Array(12) { String.format("%02d", it * 5) }
    hours.value = minute / 60; mins.value = (minute % 60) / 5
    listOf(hours, mins).forEach { w ->
        w.descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
        w.wrapSelectorWheel = true
        if (Build.VERSION.SDK_INT >= 29) { w.textColor = ink; w.textSize = pxf(24); w.selectionDividerHeight = px(1) }
        w.setOnValueChangedListener { v, _, _ -> Haptics.tick(v) }
    }
    val box = LinearLayout(this).apply { gravity = Gravity.CENTER; background = rounded(getColor(R.color.card), pxf(20)) }
    box.addView(hours, lp(0, px(160), 1f))
    box.addView(text(":", 24f, ink, true).apply { gravity = Gravity.CENTER }, lp(px(24), WRAP))
    box.addView(mins, lp(0, px(160), 1f))
    GlassDialog.ask(this, title, R.drawable.ic_s_clock, null, "ตั้งเวลา", body = box) { onPick(hours.value * 60 + mins.value * 5); true }
}

/** Glass sheet for "ช่วงที่กันไว้": sleep, meals, and a note about exercise. Saves as it changes. */
class ProtectSheet(private val a: Activity, private val changed: () -> Unit) {
    private var v = Protect.load(a)
    private val panel = GlassPanel(a, "ช่วงที่กันไว้", "ใช้ตอนเลือกเวลาให้งาน", R.drawable.ic_s_moon)
    private val sleepBox = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private val mealBox = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }

    fun open() {
        panel.action("เสร็จ") { panel.close() }
        panel.body.addView(a.text("ช่วงนอนขึ้นแดงในมุมมองวัน และตั้งเวลางานทับไม่ได้ งานที่ไม่กำหนดเวลายังจดได้ทุกเวลา แจ้งเตือนในช่วงนอนยังดังตามเดิม", 13f, a.getColor(R.color.muted)).apply {
            setLineSpacing(0f, 1.15f)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(4), a.px(4), a.px(4), a.px(12)) })
        panel.body.addView(sleepBox, LinearLayout.LayoutParams(MATCH, WRAP))
        panel.body.addView(mealBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(10) })
        panel.body.addView(card().apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(tileIcon(R.drawable.ic_s_repeat, a.getColor(R.color.tinted), a.getColor(R.color.accent)))
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(12), 0, 0, 0) }
            col.addView(a.text("ออกกำลังกาย", 15f, a.getColor(R.color.ink), true))
            col.addView(a.text("สร้างเป็นงานทำซ้ำที่มีช่วงเวลา แล้วติ๊กเมื่อทำเสร็จ ไม่ต้องมีช่วงพิเศษ", 12f, a.getColor(R.color.muted)).apply { setLineSpacing(0f, 1.1f) })
            addView(col, lp(0, WRAP, 1f))
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(10) })
        paint()
        panel.open()
    }

    private fun store(next: Protect) { v = next; Protect.save(a, v); paint(); changed() }

    private fun card() = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(a.getColor(R.color.card), a.pxf(20))
        setPadding(a.px(16), a.px(14), a.px(16), a.px(14))
    }

    private fun tileIcon(icon: Int, bg: Int, fg: Int) = android.widget.FrameLayout(a).apply {
        background = rounded(bg, a.pxf(14))
        addView(a.icon(icon, fg, 22), android.widget.FrameLayout.LayoutParams(a.px(22), a.px(22), Gravity.CENTER))
        layoutParams = lp(a.px(40), a.px(40))
    }

    private fun switchRow(icon: Int, title: String, sub: String, on: Boolean, red: Boolean, flip: (Boolean) -> Unit): View {
        val row = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; isClickable = true; isFocusable = true }
        val hue = a.getColor(if (red) R.color.urgent else R.color.accent)
        row.addView(tileIcon(icon, a.getColor(if (red) R.color.urgent_soft else R.color.tinted), hue))
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(12), 0, a.px(8), 0) }
        col.addView(a.text(title, 15f, a.getColor(R.color.ink), true))
        col.addView(a.text(sub, 12f, a.getColor(R.color.muted)))
        row.addView(col, lp(0, WRAP, 1f))
        val sw = ToggleSwitch(a, on)
        if (red) (sw.background as android.graphics.drawable.GradientDrawable).setColor(a.getColor(if (on) R.color.urgent else R.color.line))
        row.addView(sw)
        row.contentDescription = title + if (on) " เปิด" else " ปิด"
        row.setOnClickListener { Haptics.toggle(it, !on); flip(!on) }
        return row
    }

    private fun timeTile(name: String, minute: Int, color: Int, onTap: () -> Unit): View = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(a.getColor(R.color.surface), a.pxf(16))
        setPadding(a.px(14), 0, a.px(14), 0)
        isClickable = true; isFocusable = true
        addView(a.text(name, 12f, a.getColor(R.color.muted)))
        addView(a.text(Clock.hhmm(minute), 22f, color, true))
        contentDescription = name + " " + Clock.hhmm(minute)
        setOnClickListener { Haptics.tap(it); onTap() }
        pressable()
    }

    /** Seven weekday chips. [mask] has one bit per weekday, Monday = bit 0. */
    private fun dayChips(mask: Int, red: Boolean, describe: (Int, Boolean) -> String, flip: (Int) -> Unit): View {
        val chips = LinearLayout(a)
        val hue = a.getColor(if (red) R.color.urgent else R.color.accent)
        val soft = a.getColor(if (red) R.color.urgent_soft else R.color.tinted)
        Clock.shortDays.forEachIndexed { i, d ->
            val on = (mask shr i) and 1 == 1
            chips.addView(a.text(d, 14f, if (on) hue else a.getColor(R.color.muted), on).apply {
                gravity = Gravity.CENTER
                background = rounded(if (on) soft else a.getColor(R.color.surface), a.pxf(18))
                isClickable = true; isFocusable = true
                contentDescription = describe(i, on)
                setOnClickListener { Haptics.tick(it); flip(mask xor (1 shl i)) }
                pressable()
            }, lp(0, a.px(36), 1f).apply { if (i > 0) marginStart = a.px(6) })
        }
        return chips
    }

    private fun paint() {
        val urgent = a.getColor(R.color.urgent)
        sleepBox.removeAllViews()
        val s = card()
        s.addView(switchRow(R.drawable.ic_s_moon, "ช่วงนอน", if (v.sleepOn) v.label() else "ปิดอยู่", v.sleepOn, true) { store(v.copy(sleepOn = it)) })
        if (v.sleepOn) {
            val tiles = LinearLayout(a)
            tiles.addView(timeTile("เข้านอน", v.sleepStart, urgent) { a.pickMinute("เวลาเข้านอน", v.sleepStart) { m -> store(v.copy(sleepStart = m)) } }, lp(0, a.px(64), 1f))
            tiles.addView(timeTile("ตื่น", v.sleepEnd, a.getColor(R.color.ink)) { a.pickMinute("เวลาตื่น", v.sleepEnd) { m -> store(v.copy(sleepEnd = m)) } }, lp(0, a.px(64), 1f).apply { marginStart = a.px(8) })
            s.addView(tiles, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(14) })
            val len = ((v.sleepEnd - v.sleepStart) + 1440) % 1440
            s.addView(a.text("นอน " + Clock.length(len) + if (v.crosses) " ข้ามเที่ยงคืน" else "", 12f, a.getColor(R.color.muted)),
                LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(4), a.px(8), 0, 0) })
            val chips = dayChips(v.days, true, { i, on -> "คืนวัน" + Clock.weekdays[i] + if (on) " กันไว้" else " ไม่กันไว้" }) { m -> store(v.copy(days = m)) }
            s.addView(a.text("คืนที่กันไว้ นับจากวันที่เข้านอน", 12f, a.getColor(R.color.muted)), LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(4), a.px(12), 0, a.px(6)) })
            s.addView(chips, LinearLayout.LayoutParams(MATCH, WRAP))
            s.addView(View(a).apply { setBackgroundColor(a.getColor(R.color.line)) }, LinearLayout.LayoutParams(MATCH, a.px(1)).apply { setMargins(0, a.px(14), 0, a.px(12)) })
            val today = LocalDate.now()
            val minute = Clock.nowMinute()
            val skipped = v.skippedTonight(today, minute)
            s.addView(switchRow(R.drawable.ic_s_undo, "ข้ามคืนนี้", "ปิดเฉพาะคืนนี้ พรุ่งนี้กลับมาเอง", skipped, false) { on ->
                store(v.copy(skip = if (on) v.tonight(today, minute).toEpochDay() else -1L))
            })
        }
        sleepBox.addView(s)

        mealBox.removeAllViews()
        val m = card()
        m.addView(switchRow(R.drawable.ic_s_meal, "กินข้าว", "แถบสีจางในมุมมองวัน ไม่เตือน", v.mealsOn, false) { store(v.copy(mealsOn = it)) })
        if (v.mealsOn) v.meals.forEachIndexed { i, r ->
            val row = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
            row.addView(a.text(Protect.mealNames[i], 15f, a.getColor(R.color.ink)), lp(0, WRAP, 1f))
            fun pill(min: Int, end: Boolean): TextView = a.text(Clock.hhmm(min), 15f, a.getColor(R.color.ink), true).apply {
                gravity = Gravity.CENTER
                background = rounded(a.getColor(R.color.surface), a.pxf(18))
                setPadding(a.px(14), 0, a.px(14), 0)
                isClickable = true; isFocusable = true
                setOnClickListener {
                    Haptics.tap(it)
                    a.pickMinute(Protect.mealNames[i] + if (end) " ถึง" else " เริ่ม", min) { x ->
                        val list = v.meals.map { it.clone() }
                        if (end) list[i][1] = maxOf(x, list[i][0] + 5) else { val len = list[i][1] - list[i][0]; list[i][0] = x; list[i][1] = minOf(1440, x + maxOf(5, len)) }
                        store(v.copy(meals = list))
                    }
                }
                pressable()
            }
            row.addView(pill(r[0], false), lp(WRAP, a.px(36)))
            row.addView(a.text("ถึง", 13f, a.getColor(R.color.muted)).apply { setPadding(a.px(8), 0, a.px(8), 0) })
            row.addView(pill(r[1], true), lp(WRAP, a.px(36)))
            m.addView(row, LinearLayout.LayoutParams(MATCH, a.px(52)).apply { if (i == 0) topMargin = a.px(8) })
        }
        if (v.mealsOn) {
            m.addView(a.text("วันที่ให้แสดงช่วงกินข้าว", 12f, a.getColor(R.color.muted)), LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(4), a.px(12), 0, a.px(6)) })
            m.addView(dayChips(v.mealDays, false, { i, on -> "วัน" + Clock.weekdays[i] + if (on) " แสดงช่วงกินข้าว" else " ไม่แสดงช่วงกินข้าว" }) { x -> store(v.copy(mealDays = x)) },
                LinearLayout.LayoutParams(MATCH, WRAP))
        }
        mealBox.addView(m)
    }
}
