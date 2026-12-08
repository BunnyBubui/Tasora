package th.ogay.tasora

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * v0.8 big goal: one short text with a start day and an end day (calendar days, no time).
 * Kept in its own preferences file, not as a task.
 */
class Goal(val text: String, val start: LocalDate, val end: LocalDate, val done: Boolean) {
    enum class Kind { PRE, RUN, NEAR, TODAY, LATE, DONE }

    class Look(val kind: Kind, val big: String, val unit: String, val chip: String?, val pct: Float, val mid: String, val strip: String)

    fun look(today: LocalDate = LocalDate.now()): Look {
        val total = ChronoUnit.DAYS.between(start, end).toInt()
        val left = ChronoUnit.DAYS.between(today, end).toInt()
        val gone = ChronoUnit.DAYS.between(start, today).toInt()
        return when {
            done -> Look(Kind.DONE, "", "", "สำเร็จแล้ว", 1f, "ระยะเวลา $total วัน", "สำเร็จแล้ว")
            today.isBefore(start) -> {
                val wait = ChronoUnit.DAYS.between(today, start).toInt()
                Look(Kind.PRE, wait.toString(), "วันก่อนเริ่ม", "ยังไม่เริ่ม", 0f, "ระยะเวลา $total วัน", "อีก $wait วันเริ่ม")
            }
            left == 0 -> Look(Kind.TODAY, "วันนี้", "ครบกำหนด", null, 1f, "ผ่านไป $total จาก $total วัน", "ครบกำหนดวันนี้")
            left < 0 -> Look(Kind.LATE, (-left).toString(), "วันที่เลยกำหนด", "เลยกำหนด", 1f, "เลยมา ${-left} วัน", "เลย ${-left} วัน")
            else -> Look(if (left <= 7) Kind.NEAR else Kind.RUN, left.toString(), "วันที่เหลือ", if (left <= 7) "ใกล้ถึงกำหนด" else null,
                if (total <= 0) 0f else gone.toFloat() / total, "ผ่านไป $gone จาก $total วัน", "$left วัน")
        }
    }

    fun json(): JSONObject = JSONObject().put("text", text).put("start", start.toString()).put("end", end.toString()).put("done", done)

    companion object {
        private val months = arrayOf("ม.ค.", "ก.พ.", "มี.ค.", "เม.ย.", "พ.ค.", "มิ.ย.", "ก.ค.", "ส.ค.", "ก.ย.", "ต.ค.", "พ.ย.", "ธ.ค.")
        val fullMonths = arrayOf("มกราคม", "กุมภาพันธ์", "มีนาคม", "เมษายน", "พฤษภาคม", "มิถุนายน", "กรกฎาคม", "สิงหาคม", "กันยายน", "ตุลาคม", "พฤศจิกายน", "ธันวาคม")

        /** "1 ธ.ค." this year, "31 มี.ค. 2570" in another year (Buddhist era). */
        fun day(d: LocalDate): String = d.dayOfMonth.toString() + " " + months[d.monthValue - 1] +
            if (d.year != LocalDate.now().year) " " + (d.year + 543) else ""

        private fun prefs(c: Context) = c.getSharedPreferences("goal", Context.MODE_PRIVATE)

        fun load(c: Context): Goal? {
            val p = prefs(c)
            val t = p.getString("text", "").orEmpty()
            if (t.isBlank()) return null
            return try {
                Goal(t, LocalDate.ofEpochDay(p.getLong("start", 0)), LocalDate.ofEpochDay(p.getLong("end", 0)), p.getBoolean("done", false))
            } catch (_: Exception) { null }
        }

        fun save(c: Context, g: Goal?) {
            val e = prefs(c).edit().clear()
            if (g != null) e.putString("text", g.text).putLong("start", g.start.toEpochDay()).putLong("end", g.end.toEpochDay()).putBoolean("done", g.done)
            e.apply()
        }

        /** From a backup file. Ignores anything malformed. */
        fun fromJson(o: JSONObject?): Goal? = try {
            if (o == null) null else {
                val t = o.getString("text").trim().take(80)
                val s = LocalDate.parse(o.getString("start")); val e = LocalDate.parse(o.getString("end"))
                if (t.isEmpty() || !e.isAfter(s)) null else Goal(t, s, e, o.optBoolean("done"))
            }
        } catch (_: Exception) { null }
    }
}

/** The home card, its collapsed strip, and the empty card. [compact] swaps card and strip. */
class GoalView(private val a: Activity, private val onEdit: (View) -> Unit, private val onMenu: (View) -> Unit) : FrameLayout(a) {
    private val blue = intArrayOf(Color.parseColor("#1F56D6"), Color.parseColor("#153C9E"))
    private val red = intArrayOf(Color.parseColor("#B3261E"), Color.parseColor("#86190F"))
    private var goal: Goal? = null
    var compact = false
        private set
    /** Runs when the strip is tapped. Without it, a tap unfolds the strip back into the card. */
    var onStrip: (() -> Unit)? = null
    private val card = LinearLayout(a)
    private val strip = LinearLayout(a)

    init {
        addView(card, LayoutParams(MATCH, WRAP))
        addView(strip, LayoutParams(MATCH, a.px(52)))
        strip.visibility = View.GONE
    }

    fun set(g: Goal?) {
        goal = g
        build()
    }

    fun setCompact(on: Boolean, animate: Boolean = true) {
        if (on == compact) return
        compact = on
        val show = if (on) strip else card
        val hide = if (on) card else strip
        if (animate) Haptics.fold(this)
        hide.visibility = View.GONE
        show.visibility = View.VISIBLE
        if (animate && !Motion.reduced(a)) {
            show.alpha = 0f
            show.translationY = -a.pxf(16)
            show.animate().alpha(1f).translationY(0f).setInterpolator(Curves.MENU).setDuration(520).start()
        }
    }

    private fun white(alpha: Float) = Color.argb((alpha * 255).toInt(), 255, 255, 255)

    private fun build() {
        card.removeAllViews()
        strip.removeAllViews()
        val g = goal
        val ink = a.getColor(R.color.ink)
        val muted = a.getColor(R.color.muted)
        val accent = a.getColor(R.color.accent)
        if (g == null) {
            // Empty: a dashed card that opens the sheet.
            card.orientation = LinearLayout.HORIZONTAL
            card.gravity = Gravity.CENTER_VERTICAL
            card.setPadding(a.px(14), a.px(12), a.px(16), a.px(12))
            card.background = GradientDrawable().apply { cornerRadius = a.pxf(24); setStroke(a.px(1.5f), a.getColor(R.color.line), a.pxf(6), a.pxf(5)) }
            card.addView(tile(R.drawable.ic_s_flag, a.getColor(R.color.tinted), accent), lp(a.px(40), a.px(40)))
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(12), 0, a.px(8), 0) }
            col.addView(a.text("ตั้งเป้าหมายใหญ่", 15f, ink, true))
            col.addView(a.text("ข้อความสั้นกับวันเริ่มและวันสิ้นสุด ปักไว้บนหน้านี้", 12f, muted))
            card.addView(col, lp(0, WRAP, 1f))
            card.addView(a.icon(R.drawable.ic_add_line, accent, 20))
            card.contentDescription = "ตั้งเป้าหมายใหญ่"
            card.isClickable = true
            card.setOnClickListener { Haptics.tap(it); onEdit(it) }
            card.pressable(0.985f)
            strip.background = rounded(a.getColor(R.color.card), a.pxf(26))
            strip.gravity = Gravity.CENTER_VERTICAL
            strip.setPadding(a.px(14), 0, a.px(14), 0)
            strip.addView(a.icon(R.drawable.ic_s_flag, accent, 18))
            strip.addView(a.text("ตั้งเป้าหมายใหญ่", 14f, accent, true).apply { setPadding(a.px(8), 0, 0, 0) }, lp(0, WRAP, 1f))
            strip.isClickable = true
            strip.setOnClickListener { Haptics.tap(it); onEdit(it) }
            return
        }
        val look = g.look()
        val done = look.kind == Goal.Kind.DONE
        val late = look.kind == Goal.Kind.LATE
        val fg = if (done) ink else Color.WHITE
        val soft = if (done) muted else white(0.82f)

        card.orientation = LinearLayout.VERTICAL
        card.gravity = Gravity.NO_GRAVITY
        card.setPadding(a.px(20), a.px(14), a.px(10), a.px(16))
        card.background = if (done) rounded(a.getColor(R.color.card), a.pxf(24))
        else GradientDrawable(GradientDrawable.Orientation.TL_BR, if (late) red else blue).apply { cornerRadius = a.pxf(24) }
        card.isClickable = true
        card.setOnClickListener { Haptics.tap(it); onEdit(it) }
        card.pressable(0.985f)
        card.contentDescription = "เป้าหมายใหญ่ " + g.text + " " + look.big + " " + look.unit

        val top = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(a.icon(R.drawable.ic_s_flag, fg, 16))
        top.addView(a.text("เป้าหมายใหญ่", 13f, soft).apply { setPadding(a.px(6), 0, a.px(8), 0) })
        if (look.chip != null && !done) top.addView(a.text(look.chip, 11f, fg, true).apply {
            gravity = Gravity.CENTER
            setPadding(a.px(8), 0, a.px(8), 0)
            background = rounded(white(0.22f), a.pxf(10))
        }, lp(WRAP, a.px(20)))
        top.addView(View(a), lp(0, 1, 1f))
        top.addView(a.iconButton(R.drawable.ic_more_v, fg, "เมนูเป้าหมาย", 40, 40, 20).apply {
            setOnClickListener { Haptics.tap(it); onMenu(it) }
        })
        card.addView(top, LinearLayout.LayoutParams(MATCH, a.px(40)))

        val mid = LinearLayout(a).apply { gravity = Gravity.BOTTOM }
        mid.addView(a.text(g.text, 21f, fg, true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.05f) },
            lp(0, WRAP, 1f).apply { bottomMargin = a.px(2) })
        if (done) {
            mid.addView(CheckDot(a, 40).apply { checked = true; pop() }, lp(a.px(40), a.px(40)).apply { marginEnd = a.px(10); marginStart = a.px(8) })
        } else {
            val right = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END; setPadding(a.px(10), 0, a.px(10), 0) }
            right.addView(a.text(look.big, if (look.big.length > 3) 34f else 44f, fg, true).apply { includeFontPadding = false; gravity = Gravity.END })
            right.addView(a.text(look.unit, 12f, soft).apply { gravity = Gravity.END })
            mid.addView(right)
        }
        card.addView(mid, LinearLayout.LayoutParams(MATCH, WRAP))

        card.addView(TimeBar(a, look.pct, if (done) a.getColor(R.color.line) else white(0.25f), if (done) accent else Color.WHITE),
            LinearLayout.LayoutParams(MATCH, a.px(6)).apply { setMargins(0, a.px(12), a.px(10), a.px(8)) })
        val foot = LinearLayout(a)
        foot.addView(a.text("เริ่ม " + Goal.day(g.start), 12f, soft))
        foot.addView(a.text(look.mid, 12f, soft).apply { gravity = Gravity.CENTER }, lp(0, WRAP, 1f))
        foot.addView(a.text("สิ้นสุด " + Goal.day(g.end), 12f, soft))
        card.addView(foot, LinearLayout.LayoutParams(MATCH, WRAP).apply { marginEnd = a.px(10) })

        // Strip: flag, text, day pill.
        strip.background = rounded(a.getColor(R.color.card), a.pxf(26))
        strip.gravity = Gravity.CENTER_VERTICAL
        strip.setPadding(a.px(14), 0, a.px(8), 0)
        val hue = if (late) a.getColor(R.color.urgent) else accent
        strip.addView(a.icon(R.drawable.ic_s_flag, hue, 18))
        strip.addView(a.text(g.text, 14f, ink, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(a.px(8), 0, a.px(8), 0) }, lp(0, WRAP, 1f))
        strip.addView(a.text(look.strip, 13f, if (done) accent else Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            setPadding(a.px(12), 0, a.px(12), 0)
            background = rounded(if (done) a.getColor(R.color.tinted) else hue, a.pxf(16))
        }, lp(WRAP, a.px(32)))
        strip.isClickable = true
        strip.contentDescription = "เป้าหมายใหญ่ " + g.text + " " + look.strip
        strip.setOnClickListener { val f = onStrip; if (f != null) { Haptics.tap(it); f() } else setCompact(false) }
    }

    private fun tile(icon: Int, bg: Int, fg: Int) = FrameLayout(a).apply {
        background = rounded(bg, a.pxf(14))
        addView(a.icon(icon, fg, 22), LayoutParams(a.px(22), a.px(22), Gravity.CENTER))
    }

    /** Thin bar for the time gone by. It is not progress on the work. */
    private class TimeBar(c: Context, private val pct: Float, private val track: Int, private val fill: Int) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()
        override fun onDraw(canvas: Canvas) {
            val h = height.toFloat()
            p.color = track; r.set(0f, 0f, width.toFloat(), h); canvas.drawRoundRect(r, h / 2, h / 2, p)
            if (pct > 0f) { p.color = fill; r.set(0f, 0f, maxOf(h, width * pct.coerceIn(0f, 1f)), h); canvas.drawRoundRect(r, h / 2, h / 2, p) }
        }
    }
}

/** Glass sheet to set or edit the goal: text, start and end tiles, quick lengths, a range calendar. */
class GoalSheet(private val a: Activity, private val old: Goal?, private val endFirst: Boolean, private val onSave: (Goal) -> Unit) {
    private var start = old?.start ?: LocalDate.now()
    private var end = old?.end ?: LocalDate.now().plusMonths(3)
    private var editingEnd = endFirst
    private val panel = GlassPanel(a, "เป้าหมายใหญ่", "ข้อความสั้นกับช่วงเวลา ปักไว้บนหน้าหลัก", R.drawable.ic_s_flag)
    private val field = EditText(a)
    private val count = a.text("", 12f, a.getColor(R.color.muted))
    private val startTile = LinearLayout(a)
    private val endTile = LinearLayout(a)
    private val error = a.text("วันสิ้นสุดต้องอยู่หลังวันเริ่มอย่างน้อย 1 วัน", 13f, a.getColor(R.color.urgent))
    private lateinit var save: TextView
    private lateinit var cal: RangeCalendar

    fun open() {
        val ink = a.getColor(R.color.ink)
        val muted = a.getColor(R.color.muted)
        save = panel.action("บันทึก") { commit() }
        field.apply {
            hint = "ชื่อเป้าหมายใหญ่"
            setHintTextColor(muted)
            setTextColor(ink)
            textSize = 17f
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_DONE
            filters = arrayOf(InputFilter.LengthFilter(80))
            setText(old?.text.orEmpty())
            setPadding(a.px(18), 0, a.px(18), 0)
            background = rounded(a.getColor(R.color.card), a.pxf(20), a.px(1.5f), a.getColor(R.color.accent))
            contentDescription = "ข้อความเป้าหมาย"
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, x: Int, y: Int, z: Int) = Unit
                override fun onTextChanged(s: CharSequence?, x: Int, y: Int, z: Int) = Unit
                override fun afterTextChanged(s: Editable?) { paint() }
            })
        }
        panel.body.addView(field, LinearLayout.LayoutParams(MATCH, a.px(56)).apply { topMargin = a.px(8) })
        panel.body.addView(count.apply { gravity = Gravity.END }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, a.px(4), a.px(6), 0) })

        panel.body.addView(panel.label("ช่วงเวลา", 10))
        val tiles = LinearLayout(a)
        tiles.addView(startTile, lp(0, a.px(64), 1f))
        tiles.addView(endTile, lp(0, a.px(64), 1f).apply { marginStart = a.px(10) })
        startTile.setOnClickListener { if (editingEnd) { editingEnd = false; Haptics.tick(it); paint() } }
        endTile.setOnClickListener { if (!editingEnd) { editingEnd = true; Haptics.tick(it); paint() } }
        panel.body.addView(tiles, LinearLayout.LayoutParams(MATCH, WRAP))

        val quick = LinearLayout(a)
        listOf(1, 3, 6).forEachIndexed { i, m ->
            quick.addView(a.text("$m เดือน", 14f, ink).apply {
                gravity = Gravity.CENTER
                background = rounded(a.getColor(R.color.card), a.pxf(20), a.px(1), a.getColor(R.color.line))
                isClickable = true
                isFocusable = true
                setOnClickListener { end = start.plusMonths(m.toLong()); editingEnd = true; cal.show(end); Haptics.tick(it); paint() }
                pressable()
            }, lp(0, a.px(40), 1f).apply { if (i > 0) marginStart = a.px(8) })
        }
        panel.body.addView(quick, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(10) })

        cal = RangeCalendar(a) { d ->
            if (editingEnd) end = d else { start = d; editingEnd = true }
            paint()
        }
        cal.show(if (editingEnd) end else start)
        panel.body.addView(cal.view, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(12) })
        panel.body.addView(error, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(4), a.px(8), a.px(4), 0) })
        panel.body.addView(a.text("วันที่นับตามปฏิทิน แถบบนการ์ดบอกเวลาที่ผ่านไปในช่วงนี้ ไม่ได้บอกความคืบหน้าของงาน", 12f, muted),
            LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(4), a.px(10), a.px(4), 0) })
        paint()
        panel.open()
    }

    private fun tileFill(t: LinearLayout, name: String, d: LocalDate, on: Boolean) {
        t.removeAllViews()
        t.orientation = LinearLayout.VERTICAL
        t.gravity = Gravity.CENTER_VERTICAL
        t.setPadding(a.px(14), 0, a.px(10), 0)
        t.isClickable = true
        t.background = rounded(a.getColor(R.color.card), a.pxf(18), a.px(if (on) 2 else 1), a.getColor(if (on) R.color.accent else R.color.line))
        t.addView(a.text(name, 12f, a.getColor(R.color.muted)))
        t.addView(a.text(Goal.day(d), 17f, a.getColor(R.color.ink), true))
        t.contentDescription = name + " " + Goal.day(d) + if (on) ", กำลังเลือก" else ""
    }

    private fun paint() {
        tileFill(startTile, "เริ่ม", start, !editingEnd)
        tileFill(endTile, "สิ้นสุด", end, editingEnd)
        val ok = end.isAfter(start) && field.text.toString().isNotBlank()
        error.visibility = if (end.isAfter(start)) View.GONE else View.VISIBLE
        save.alpha = if (ok) 1f else 0.4f
        count.text = field.text.length.toString() + "/80"
        cal.range(start, end)
    }

    private fun commit() {
        val t = field.text.toString().trim().take(80)
        if (t.isEmpty()) { Haptics.reject(field); Toaster.show(a, "พิมพ์เป้าหมายก่อน"); return }
        if (!end.isAfter(start)) { Haptics.reject(error); return }
        Haptics.confirm(save)
        onSave(Goal(t, start, end, old?.done == true && old.text == t))
        panel.close()
    }
}

/** A month grid for picking a day. Shows the chosen range as a light band; today has a thin ring. */
class RangeCalendar(private val a: Activity, private val pick: (LocalDate) -> Unit) {
    val view = LinearLayout(a)
    private var month = LocalDate.now().withDayOfMonth(1)
    private var start: LocalDate = LocalDate.now()
    private var end: LocalDate = LocalDate.now()
    private val title = a.text("", 16f, a.getColor(R.color.ink), true)
    private val grid = Grid()

    init {
        view.orientation = LinearLayout.VERTICAL
        view.background = rounded(a.getColor(R.color.card), a.pxf(20))
        view.setPadding(a.px(8), a.px(6), a.px(8), a.px(10))
        val head = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(a.iconButton(R.drawable.ic_back, a.getColor(R.color.ink), "เดือนก่อน", 44, 44, 20).apply { setOnClickListener { month = month.minusMonths(1); Haptics.tick(it); paint() } })
        head.addView(title.apply { gravity = Gravity.CENTER }, lp(0, WRAP, 1f))
        head.addView(a.iconButton(R.drawable.ic_back, a.getColor(R.color.ink), "เดือนถัดไป", 44, 44, 20).apply { rotation = 180f; setOnClickListener { month = month.plusMonths(1); Haptics.tick(it); paint() } })
        view.addView(head, LinearLayout.LayoutParams(MATCH, a.px(44)))
        val names = LinearLayout(a)
        listOf("จ", "อ", "พ", "พฤ", "ศ", "ส", "อา").forEach { names.addView(a.text(it, 12f, a.getColor(R.color.muted)).apply { gravity = Gravity.CENTER }, lp(0, a.px(24), 1f)) }
        view.addView(names, LinearLayout.LayoutParams(MATCH, WRAP))
        view.addView(grid, LinearLayout.LayoutParams(MATCH, a.px(6 * 44)))
    }

    fun show(d: LocalDate) { month = d.withDayOfMonth(1); paint() }
    fun range(s: LocalDate, e: LocalDate) { start = s; end = e; grid.invalidate() }
    private fun paint() { title.text = Goal.fullMonths[month.monthValue - 1] + " " + (month.year + 543); grid.invalidate() }

    private inner class Grid : View(a) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = a.pxf(15) }
        private val r = RectF()
        private val first get() = month.minusDays((month.dayOfWeek.value - 1).toLong())

        override fun onDraw(canvas: Canvas) {
            val cw = width / 7f
            val ch = height / 6f
            val today = LocalDate.now()
            val lo = if (end.isBefore(start)) end else start
            val hi = if (end.isBefore(start)) start else end
            for (i in 0 until 42) {
                val d = first.plusDays(i.toLong())
                val cx = (i % 7) * cw + cw / 2
                val cy = (i / 7) * ch + ch / 2
                val inMonth = d.month == month.month
                val rad = minOf(cw, ch) / 2 - a.pxf(3)
                if (!d.isBefore(lo) && !d.isAfter(hi)) {
                    p.color = a.getColor(R.color.tinted); p.style = Paint.Style.FILL
                    val l = if (d == lo) cx else (i % 7) * cw
                    val rr = if (d == hi) cx else (i % 7 + 1) * cw
                    if (l < rr) { r.set(l, cy - rad, rr, cy + rad); canvas.drawRect(r, p) }
                }
                val edge = d == start || d == end
                if (edge) { p.color = a.getColor(R.color.accent); p.style = Paint.Style.FILL; canvas.drawCircle(cx, cy, rad, p) }
                else if (d == today) { p.color = a.getColor(R.color.accent); p.style = Paint.Style.STROKE; p.strokeWidth = a.pxf(1.2f); canvas.drawCircle(cx, cy, rad, p) }
                p.style = Paint.Style.FILL
                p.color = when { edge -> Color.WHITE; inMonth -> a.getColor(R.color.ink); else -> a.getColor(R.color.line) }
                p.typeface = if (edge) MEDIUM else android.graphics.Typeface.DEFAULT
                canvas.drawText(d.dayOfMonth.toString(), cx, cy - (p.descent() + p.ascent()) / 2, p)
            }
        }

        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                val col = (e.x / (width / 7f)).toInt().coerceIn(0, 6)
                val row = (e.y / (height / 6f)).toInt().coerceIn(0, 5)
                val d = first.plusDays((row * 7 + col).toLong())
                Haptics.tick(this)
                if (d.month != month.month) month = d.withDayOfMonth(1)
                pick(d)
                paint()
            }
            return true
        }
    }
}
