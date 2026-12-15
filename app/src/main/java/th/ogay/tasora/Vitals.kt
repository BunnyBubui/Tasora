package th.ogay.tasora

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import org.json.JSONArray
import java.time.LocalDate

/** What the person did today for sleep, meals and exercise. Typed in by hand, never paid in coins. */
data class VitalsDay(val day: Long, val sleepMin: Int, val meals: Int, val exerciseMin: Int)

object Vitals {
    const val SLEEP_GOAL = 8 * 60
    const val MEALS_GOAL = 3
    const val EXERCISE_GOAL = 20
    const val SLEEP_STEP = 30
    const val EXERCISE_STEP = 5
    const val SLEEP_MAX = 14 * 60
    const val EXERCISE_MAX = 300

    /** How full a ring is, from 0 to 1. A goal of zero or less never divides. */
    fun fraction(value: Int, goal: Int): Float = if (goal <= 0) 0f else (value.toFloat() / goal).coerceIn(0f, 1f)

    /** Moves a value by a step and keeps it between 0 and the top. */
    fun nudge(value: Int, delta: Int, top: Int): Int = (value + delta).coerceIn(0, top)

    /** Sleep as hours, for example 450 minutes is "7.5". Whole hours drop the decimal. */
    fun hours(min: Int): String = if (min % 60 == 0) (min / 60).toString() else (min / 60).toString() + "." + (min % 60 * 10 / 60)

    private fun prefs(c: Context) = c.getSharedPreferences("vitals", Context.MODE_PRIVATE)

    /** Today's entry. A new day starts from zero, and yesterday's numbers are left behind. */
    fun load(c: Context, today: Long = LocalDate.now().toEpochDay()): VitalsDay {
        val p = prefs(c)
        if (p.getLong("day", -1L) != today) return VitalsDay(today, 0, 0, 0)
        return VitalsDay(today, p.getInt("sleep", 0), p.getInt("meals", 0), p.getInt("exercise", 0))
    }

    fun save(c: Context, v: VitalsDay) {
        prefs(c).edit().putLong("day", v.day).putInt("sleep", v.sleepMin).putInt("meals", v.meals).putInt("exercise", v.exerciseMin).apply()
    }
}

/** Hobby time the person keeps for themselves. It costs no coins and does not have to be earned. */
object MyTime {
    private fun prefs(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load(c: Context): List<String> {
        val raw = prefs(c).getString("myTime", "") ?: ""
        val arr = try { JSONArray(raw) } catch (_: Exception) { return emptyList() }
        return (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
    }

    fun save(c: Context, items: List<String>) {
        prefs(c).edit().putString("myTime", JSONArray(items.map { it.trim() }.filter { it.isNotBlank() }.take(20)).toString()).apply()
    }

    /** Adds, renames (index given) or removes (blank text) one item, and returns the new list. */
    fun edit(items: List<String>, index: Int?, text: String): List<String> {
        val t = text.trim()
        val list = items.toMutableList()
        if (index == null) { if (t.isNotBlank()) list.add(t) }
        else if (index in list.indices) { if (t.isBlank()) list.removeAt(index) else list[index] = t }
        return list.take(20)
    }
}

/** A ring that fills as the day's number nears its goal, with the number in the middle. */
class RingView(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val r = RectF()
    var fill = 0f
    var center = ""
    fun set(f: Float, text: String) { fill = f; center = text; invalidate() }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.px(60), context.px(60))

    override fun onDraw(canvas: Canvas) {
        val sw = context.pxf(6)
        p.strokeWidth = sw
        val m = sw / 2 + context.pxf(1)
        r.set(m, m, width - m, height - m)
        p.color = context.getColor(R.color.line)
        canvas.drawArc(r, 0f, 360f, false, p)
        if (fill > 0f) { p.color = context.getColor(R.color.accent); canvas.drawArc(r, -90f, 360f * fill, false, p) }
        t.color = context.getColor(R.color.ink)
        t.textSize = context.pxf(14)
        canvas.drawText(center, width / 2f, height / 2f - (t.descent() + t.ascent()) / 2, t)
    }
}

/** The home card with the three rings. Tapping it opens the check-in sheet. */
class VitalsStrip(private val a: Activity, private val onOpen: () -> Unit) : LinearLayout(a) {
    private val sleep = RingView(a)
    private val meals = RingView(a)
    private val move = RingView(a)

    init {
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(a.getColor(R.color.card), a.pxf(24))
        setPadding(a.px(12), a.px(12), a.px(12), a.px(10))
        isClickable = true
        isFocusable = true
        contentDescription = "วันนี้ของฉัน เช็กอินนอน มื้ออาหาร และออกกำลัง"
        fun cell(ring: RingView, label: String) = LinearLayout(a).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(ring, LayoutParams(a.px(60), a.px(60)))
            addView(a.text(label, 12f, a.getColor(R.color.muted)).apply { setPadding(0, a.px(4), 0, 0) })
        }
        addView(cell(sleep, "นอน (ชม.)"), lp(0, WRAP, 1f))
        addView(cell(meals, "มื้ออาหาร"), lp(0, WRAP, 1f))
        addView(cell(move, "ออกกำลัง (นาที)"), lp(0, WRAP, 1f))
        setOnClickListener { Haptics.tap(it); onOpen() }
        pressable(0.985f)
        refresh()
    }

    fun refresh() {
        val v = Vitals.load(a)
        sleep.set(Vitals.fraction(v.sleepMin, Vitals.SLEEP_GOAL), Vitals.hours(v.sleepMin))
        meals.set(Vitals.fraction(v.meals, Vitals.MEALS_GOAL), v.meals.toString() + "/" + Vitals.MEALS_GOAL)
        move.set(Vitals.fraction(v.exerciseMin, Vitals.EXERCISE_GOAL), v.exerciseMin.toString())
    }
}

/** The sheet where the person types in today's sleep, meals and exercise. */
class VitalsSheet(private val a: Activity, private val changed: () -> Unit) {
    private var v = Vitals.load(a)
    private lateinit var body: LinearLayout

    fun open() {
        val panel = GlassPanel(a, "วันนี้ของฉัน", "เช็กอินเอง ไม่ใช้เหรียญ", R.drawable.ic_s_sun)
        body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        panel.body.addView(body, LinearLayout.LayoutParams(MATCH, WRAP))
        paint()
        panel.open()
    }

    private fun store(next: VitalsDay) { v = next; Vitals.save(a, v); paint(); changed() }

    private fun button(label: String, enabled: Boolean, click: () -> Unit): View = a.text(label, 20f, a.getColor(R.color.ink), true).apply {
        gravity = Gravity.CENTER
        background = rounded(a.getColor(R.color.card), a.pxf(18))
        alpha = if (enabled) 1f else 0.4f
        contentDescription = if (label == "+") "เพิ่ม" else "ลด"
        isClickable = true
        setOnClickListener { Haptics.tap(it); click() }
        pressable()
    }

    private fun row(title: String, sub: String, value: String, minus: () -> Unit, plus: () -> Unit, canMinus: Boolean, canPlus: Boolean): View = LinearLayout(a).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(a.getColor(R.color.card), a.pxf(24))
        setPadding(a.px(16), a.px(10), a.px(10), a.px(10))
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(a.text(title, 15f, a.getColor(R.color.ink), true))
        col.addView(a.text(sub, 12f, a.getColor(R.color.muted)))
        addView(col, lp(0, WRAP, 1f))
        addView(button("−", canMinus, minus), LinearLayout.LayoutParams(a.px(44), a.px(44)))
        addView(a.text(value, 16f, a.getColor(R.color.ink), true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(a.px(64), WRAP))
        addView(button("+", canPlus, plus), LinearLayout.LayoutParams(a.px(44), a.px(44)))
    }

    private fun paint() {
        body.removeAllViews()
        fun add(view: View) = body.addView(view, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(8) })
        add(row("นอนเมื่อคืน", "เป้า " + Vitals.hours(Vitals.SLEEP_GOAL) + " ชม.", Vitals.hours(v.sleepMin) + " ชม.",
            { store(v.copy(sleepMin = Vitals.nudge(v.sleepMin, -Vitals.SLEEP_STEP, Vitals.SLEEP_MAX))) },
            { store(v.copy(sleepMin = Vitals.nudge(v.sleepMin, Vitals.SLEEP_STEP, Vitals.SLEEP_MAX))) },
            v.sleepMin > 0, v.sleepMin < Vitals.SLEEP_MAX))
        add(row("มื้ออาหาร", "นับว่ากินเป็นเวลากี่มื้อ ไม่นับปริมาณ", v.meals.toString() + "/" + Vitals.MEALS_GOAL,
            { store(v.copy(meals = Vitals.nudge(v.meals, -1, Vitals.MEALS_GOAL))) },
            { store(v.copy(meals = Vitals.nudge(v.meals, 1, Vitals.MEALS_GOAL))) },
            v.meals > 0, v.meals < Vitals.MEALS_GOAL))
        add(row("ออกกำลัง", "เป้า " + Vitals.EXERCISE_GOAL + " นาที", v.exerciseMin.toString() + " นาที",
            { store(v.copy(exerciseMin = Vitals.nudge(v.exerciseMin, -Vitals.EXERCISE_STEP, Vitals.EXERCISE_MAX))) },
            { store(v.copy(exerciseMin = Vitals.nudge(v.exerciseMin, Vitals.EXERCISE_STEP, Vitals.EXERCISE_MAX))) },
            v.exerciseMin > 0, v.exerciseMin < Vitals.EXERCISE_MAX))
        body.addView(a.text("สามอย่างนี้ไม่ให้เหรียญ ใช้ดูว่าวันนี้แรงเหลือเท่าไหร่เท่านั้น", 12f, a.getColor(R.color.muted)).apply {
            setLineSpacing(0f, 1.2f); setPadding(a.px(4), a.px(12), a.px(4), 0)
        }, LinearLayout.LayoutParams(MATCH, WRAP))
    }
}
