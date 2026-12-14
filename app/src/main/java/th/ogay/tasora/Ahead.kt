package th.ogay.tasora

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.time.LocalDate

/** Colours for one kind of "ahead" item: purple appointments, amber deadlines, red overdue deadlines. */
class AheadTheme(val solid: Int, val txt: Int, val soft: Int, val line: Int, val icon: Int) {
    companion object {
        fun appt(c: Context) = AheadTheme(c.getColor(R.color.appt), c.getColor(R.color.appt), c.getColor(R.color.appt_soft), c.getColor(R.color.appt_line), R.drawable.ic_s_appt)
        fun deadline(c: Context) = AheadTheme(c.getColor(R.color.dl), c.getColor(R.color.dl_txt), c.getColor(R.color.dl_soft), c.getColor(R.color.dl_line), R.drawable.ic_s_hourglass)
        fun late(c: Context) = AheadTheme(c.getColor(R.color.urgent), c.getColor(R.color.urgent), c.getColor(R.color.urgent_soft), c.getColor(R.color.urgent_soft), R.drawable.ic_s_hourglass)
    }
}

/** v0.14 track: a ring for today, a line, a mark per day, week or month, and a dot on the date. */
class TrackView(c: Context, private val th: AheadTheme) : View(c) {
    /** Where the dot sits, from 0 (left) to 1 (right). */
    var end = 1f
    /** Mark positions on the same 0 to 1 scale. */
    var marks: List<Float> = emptyList()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val accent = c.getColor(R.color.accent)
    private val card = c.getColor(R.color.card)

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), context.px(16))

    override fun onDraw(canvas: Canvas) {
        val ringR = context.pxf(4.5f)
        val dotR = context.pxf(5.5f)
        val left = ringR + context.pxf(1.5f)
        val right = width - dotR - context.pxf(1)
        val cy = height / 2f
        val x = left + (right - left) * end.coerceIn(0f, 1f)
        p.style = Paint.Style.STROKE; p.strokeWidth = context.pxf(3); p.color = th.line
        canvas.drawLine(left, cy, x, cy, p)
        p.strokeWidth = context.pxf(1.5f); p.color = th.solid; p.alpha = 130
        val mh = context.pxf(3.5f)
        for (m in marks) if (m > 0f && m < end) { val mx = left + (right - left) * m; canvas.drawLine(mx, cy - mh, mx, cy + mh, p) }
        p.alpha = 255
        p.style = Paint.Style.FILL; p.color = th.solid
        canvas.drawCircle(x, cy, dotR, p)
        p.color = card; canvas.drawCircle(left, cy, ringR, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = context.pxf(2); p.color = accent
        canvas.drawCircle(left, cy, ringR, p)
    }
}

/** Builders for the v0.14 and v0.15 strips on the home screen and the rows in their sheets. */
object AheadUi {
    fun pill(c: Context, text: String, strong: Boolean, th: AheadTheme): TextView =
        c.text(text, 13f, if (strong) c.getColor(R.color.on_accent) else th.txt, true).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(c.px(10), 0, c.px(10), 0)
            background = rounded(if (strong) th.solid else th.soft, c.pxf(14))
        }

    /** A track for something [days] away, drawn on a scale [scale] days long. */
    fun track(c: Context, th: AheadTheme, today: LocalDate, days: Int, scale: Int): TrackView = TrackView(c, th).apply {
        val s = maxOf(1, scale)
        end = days.toFloat() / s
        marks = Ahead.ticks(today, s).map { it.toFloat() / s }
    }

    /** A quiet row under the strips: "ดูนัดทั้งหมด 9 รายการ". */
    fun moreRow(c: Context, th: AheadTheme, text: String, onClick: () -> Unit): View = c.text(text, 13f, th.txt, true).apply {
        gravity = Gravity.CENTER
        background = rounded(th.soft, c.pxf(16))
        isClickable = true
        isFocusable = true
        setOnClickListener { Haptics.tap(it); onClick() }
        pressable(0.985f)
    }

    private fun tile(c: Context, th: AheadTheme): View = FrameLayout(c).apply {
        background = rounded(th.soft, c.pxf(14))
        addView(c.icon(th.icon, th.solid, 22), FrameLayout.LayoutParams(c.px(22), c.px(22), Gravity.CENTER))
    }

    /**
     * Icon tile, small label (and "และอีก N"), title, pill and chevron. When [days] is 2 or more, a second row holds
     * "วันนี้", the track and the date.
     */
    fun strip(a: Activity, th: AheadTheme, label: String, more: String?, title: String, pill: String, strong: Boolean,
              days: Int, right: String, onClick: () -> Unit): View {
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(a.px(12), a.px(10), a.px(10), a.px(10))
            background = rounded(a.getColor(R.color.card), a.pxf(22), a.px(1), th.soft)
            isClickable = true
            isFocusable = true
            contentDescription = label + " " + title + " " + pill + if (more != null) " " + more else ""
            setOnClickListener { Haptics.tap(it); onClick() }
            pressable(0.985f)
        }
        val top = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(tile(a, th), LinearLayout.LayoutParams(a.px(40), a.px(40)))
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(12), 0, a.px(8), 0) }
        val head = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(a.text(label, 12f, th.txt, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        if (more != null) head.addView(a.text(more, 12f, a.getColor(R.color.muted)).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(a.px(8), 0, 0, 0) })
        col.addView(head)
        col.addView(a.text(title, 15f, a.getColor(R.color.ink), true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        top.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(pill(a, pill, strong, th), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, a.px(28)))
        top.addView(a.icon(R.drawable.ic_chevron, a.getColor(R.color.muted), 18).apply { rotation = -90f })
        box.addView(top, LinearLayout.LayoutParams(MATCH, WRAP))
        if (days >= 2) {
            val row = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(a.px(2), a.px(8), a.px(4), 0) }
            row.addView(a.text("วันนี้", 12f, a.getColor(R.color.muted)))
            row.addView(track(a, th, LocalDate.now(), days, days), LinearLayout.LayoutParams(0, a.px(16), 1f).apply { setMargins(a.px(8), 0, a.px(8), 0) })
            row.addView(a.text(right, 12f, a.getColor(R.color.muted)).apply { maxLines = 1 })
            box.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        return box
    }

    private fun timeOf(allDay: Boolean, at: Long) = if (allDay) "ทั้งวัน" else Clock.hhmm(Clock.minuteOf(at))

    /** "นัดถัดไป": the next appointment that has not ended. Today and tomorrow put the time in the label. */
    fun appointmentStrip(a: Activity, next: Task, others: Int, now: Long, first: Boolean = true, onClick: () -> Unit): View {
        val today = Clock.dayOf(now)
        val day = Clock.dayOf(next.start)
        val d = Ahead.days(today, day)
        val label = when (d) {
            0 -> "วันนี้ " + timeOf(next.allDay, next.start)
            1 -> "พรุ่งนี้ " + timeOf(next.allDay, next.start)
            else -> if (first) "นัดถัดไป" else "นัด"
        }
        return strip(a, AheadTheme.appt(a), label, if (others > 0) "และอีก $others นัด" else null, next.title,
            Ahead.until(now, next.start, next.allDay), Ahead.strong(d), d, Clock.dayLabel(day) + " " + timeOf(next.allDay, next.start), onClick)
    }

    /** "เดตไลน์ถัดไป": the soonest unticked deadline. Overdue is red and stays here until it is ticked. */
    fun deadlineStrip(a: Activity, next: Task, others: Int, now: Long, first: Boolean = true, onClick: () -> Unit): View {
        val today = Clock.dayOf(now)
        val day = Clock.dayOf(next.reminder)
        val d = Ahead.days(today, day)
        val late = Deadline.overdue(next, now)
        val label = when {
            late -> "เลยกำหนด " + Deadline.dueLabel(next)
            d == 0 -> "วันนี้ " + timeOf(next.allDay, next.reminder)
            d == 1 -> "พรุ่งนี้ " + timeOf(next.allDay, next.reminder)
            else -> if (first) "เดตไลน์ถัดไป" else "เดตไลน์"
        }
        return strip(a, if (late) AheadTheme.late(a) else AheadTheme.deadline(a), label, if (others > 0) "และอีก $others เดตไลน์" else null,
            next.title, Ahead.dueIn(now, next), late || Ahead.strong(d), if (late) 0 else d, Deadline.dueLabel(next), onClick)
    }
}

/** v0.14 / v0.15 sheet: every upcoming appointment (or deadline) on one shared scale. Tapping a row opens its day. */
class AheadSheet(private val a: Activity, private val deadlines: Boolean, private val list: List<Task>, private val onPick: (Task) -> Unit) {
    fun open() {
        val now = System.currentTimeMillis()
        val today = Clock.dayOf(now)
        val panel = GlassPanel(a, if (deadlines) "เดตไลน์ที่จะถึง" else "นัดที่จะถึง", "เรียงจากใกล้ที่สุด เส้นทุกแถวใช้สเกลเดียวกัน",
            if (deadlines) R.drawable.ic_s_hourglass else R.drawable.ic_s_appt)
        fun dayOf(t: Task) = Clock.dayOf(if (deadlines) t.reminder else t.start)
        val scale = maxOf(1, list.filter { !Deadline.overdue(it, now) }.maxOfOrNull { Ahead.days(today, dayOf(it)) } ?: 1)
        val g = panel.group()
        list.forEachIndexed { i, t ->
            if (i > 0) g.addView(View(a).apply { setBackgroundColor(a.getColor(R.color.line)) }, LinearLayout.LayoutParams(MATCH, a.px(1)).apply { marginStart = a.px(16) })
            val late = Deadline.overdue(t, now)
            val th = when { late -> AheadTheme.late(a); deadlines -> AheadTheme.deadline(a); else -> AheadTheme.appt(a) }
            val d = Ahead.days(today, dayOf(t))
            val pill = if (deadlines) Ahead.dueIn(now, t) else Ahead.until(now, t.start, t.allDay)
            val whenText = if (deadlines) Deadline.dueLabel(t) else Clock.dayLabel(dayOf(t)) + " " + (if (t.allDay) "ทั้งวัน" else Clock.hhmm(Clock.minuteOf(t.start)) + " ถึง " + Clock.hhmm(Clock.endMinute(t.start, t.end)))
            val row = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(a.px(16), a.px(12), a.px(14), a.px(12))
                isClickable = true
                isFocusable = true
                contentDescription = t.title + " " + whenText + " " + pill
                setOnClickListener { Haptics.tap(it); panel.close(); onPick(t) }
                pressable(0.985f)
            }
            val top = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, a.px(8), 0) }
            col.addView(a.text(t.title, 15f, a.getColor(R.color.ink), true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            col.addView(a.text(whenText, 12f, if (late) th.txt else a.getColor(R.color.muted)).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            top.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            top.addView(AheadUi.pill(a, pill, late || Ahead.strong(d), th), LinearLayout.LayoutParams(WRAP, a.px(28)))
            row.addView(top, LinearLayout.LayoutParams(MATCH, WRAP))
            if (!late && d >= 1) row.addView(AheadUi.track(a, th, today, d, scale), LinearLayout.LayoutParams(MATCH, a.px(16)).apply { topMargin = a.px(8) })
            g.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        panel.body.addView(g, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(8) })
        panel.body.addView(a.text(if (deadlines) "เดตไลน์ที่ติ๊กแล้วไม่แสดง เลยกำหนดแล้วอยู่บนสุดจนกว่าจะติ๊ก" else "นัดที่จบไปแล้วไม่นับ นัดที่ทำซ้ำนับจากครั้งถัดไป", 12f, a.getColor(R.color.muted)),
            LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(4), a.px(10), a.px(4), 0) })
        panel.open()
    }
}

/**
 * v0.14 month sheet, opened from the date under the day view's title. A purple band runs from today to the last
 * appointment and an amber line from today to the last deadline, with a ring or dot on every one of them.
 * Tapping a day opens it.
 */
class MonthSheet(private val a: Activity, private val selected: LocalDate, private val tasks: List<Task>, private val onPick: (LocalDate) -> Unit) {
    private var month = selected.withDayOfMonth(1)
    private val title = a.text("", 16f, a.getColor(R.color.ink), true)
    private val now = System.currentTimeMillis()
    private val today = LocalDate.now()
    private val nextAppt = Ahead.appointments(tasks, now).firstOrNull()
    private val nextDl = Ahead.deadlines(tasks).firstOrNull { !Deadline.overdue(it, now) }
    private val apptDay = nextAppt?.let { Clock.dayOf(it.start) }
    private val dlDay = nextDl?.let { Clock.dayOf(it.reminder) }
    private val apptEnds = Ahead.appointments(tasks, now).map { Clock.dayOf(it.start) }.filter { it.isAfter(today) }.toHashSet()
    private val dlEnds = Ahead.deadlines(tasks).filter { !Deadline.overdue(it, now) }.map { Clock.dayOf(it.reminder) }.filter { it.isAfter(today) }.toHashSet()
    private val apptFar = apptEnds.maxOrNull()
    private val dlFar = dlEnds.maxOrNull()
    private val workDays = tasks.filter { it.kind == Task.TASK && it.hasRange() }.map { Clock.dayOf(it.start) }.toHashSet()
    private val apptDays = tasks.filter { it.isAppointment && it.hasRange() }.map { Clock.dayOf(it.start) }.toHashSet()
    private val dlDays = tasks.filter { it.isDeadline && !it.done && it.reminder > 0 }.map { Clock.dayOf(it.reminder) }.toHashSet()
    private lateinit var panel: GlassPanel
    private lateinit var grid: Grid

    fun open() {
        panel = GlassPanel(a, "เลือกวัน", "แตะวันที่เพื่อเปิดวันนั้น", R.drawable.ic_s_cal)
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(a.getColor(R.color.card), a.pxf(20))
            setPadding(a.px(8), a.px(6), a.px(8), a.px(10))
        }
        val head = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(a.iconButton(R.drawable.ic_back, a.getColor(R.color.ink), "เดือนก่อน", 44, 44, 20).apply { setOnClickListener { month = month.minusMonths(1); Haptics.tick(it); paint() } })
        head.addView(title.apply { gravity = Gravity.CENTER }, lp(0, WRAP, 1f))
        head.addView(a.iconButton(R.drawable.ic_back, a.getColor(R.color.ink), "เดือนถัดไป", 44, 44, 20).apply { rotation = 180f; setOnClickListener { month = month.plusMonths(1); Haptics.tick(it); paint() } })
        box.addView(head, LinearLayout.LayoutParams(MATCH, a.px(44)))
        val names = LinearLayout(a)
        Clock.shortDays.forEach { names.addView(a.text(it, 12f, a.getColor(R.color.muted)).apply { gravity = Gravity.CENTER }, lp(0, a.px(24), 1f)) }
        box.addView(names, LinearLayout.LayoutParams(MATCH, WRAP))
        grid = Grid()
        box.addView(grid, LinearLayout.LayoutParams(MATCH, a.px(6 * 48)))
        panel.body.addView(box, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(8) })

        val legend = WrapLayout(a, a.px(14))
        fun key(color: Int, text: String) = LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(View(a).apply { background = rounded(color, a.pxf(3)) }, LinearLayout.LayoutParams(a.px(6), a.px(6)))
            addView(a.text(text, 12f, a.getColor(R.color.muted)).apply { setPadding(a.px(6), 0, 0, 0) })
        }
        legend.addView(key(a.getColor(R.color.accent), "มีงาน"))
        legend.addView(key(a.getColor(R.color.appt), "มีนัด"))
        legend.addView(key(a.getColor(R.color.dl), "เดตไลน์"))
        if (apptFar != null) legend.addView(key(a.getColor(R.color.appt_line), "แถบม่วง ถึงนัดสุดท้าย"))
        if (dlFar != null) legend.addView(key(a.getColor(R.color.dl_line), "เส้นอำพัน ถึงเดตไลน์สุดท้าย"))
        panel.body.addView(legend, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(4), a.px(12), a.px(4), 0) })

        val ad = apptDay
        if (nextAppt != null && ad != null) panel.body.addView(foot(AheadTheme.appt(a), "นัดถัดไป " + Clock.dayLabel(ad), nextAppt.title, Ahead.until(now, nextAppt.start, nextAppt.allDay), Ahead.days(today, ad)) { pick(ad) },
            LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(12) })
        val dd = dlDay
        if (nextDl != null && dd != null) panel.body.addView(foot(AheadTheme.deadline(a), "เดตไลน์ถัดไป " + Clock.dayLabel(dd), nextDl.title, Ahead.dueIn(now, nextDl), Ahead.days(today, dd)) { pick(dd) },
            LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(8) })
        paint()
        panel.open()
    }

    private fun foot(th: AheadTheme, label: String, name: String, pill: String, days: Int, go: () -> Unit): View = LinearLayout(a).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(a.px(14), a.px(10), a.px(12), a.px(10))
        background = rounded(a.getColor(R.color.card), a.pxf(18))
        isClickable = true
        isFocusable = true
        contentDescription = label + " " + name + " " + pill
        setOnClickListener { Haptics.tap(it); go() }
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, a.px(8), 0) }
        col.addView(a.text(label, 12f, th.txt, true))
        col.addView(a.text(name, 15f, a.getColor(R.color.ink), true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
        addView(AheadUi.pill(a, pill, Ahead.strong(days), th), LinearLayout.LayoutParams(WRAP, a.px(28)))
        pressable(0.985f)
    }

    private fun pick(d: LocalDate) { onPick(d); panel.close() }

    private fun paint() { title.text = Goal.fullMonths[month.monthValue - 1] + " " + (month.year + 543); if (::grid.isInitialized) grid.invalidate() }

    private inner class Grid : View(a) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = a.pxf(15) }
        private val r = RectF()
        private val first get() = month.minusDays((month.dayOfWeek.value - 1).toLong())

        private fun between(d: LocalDate, to: LocalDate?) = to != null && !d.isBefore(today) && !d.isAfter(to)

        override fun onDraw(canvas: Canvas) {
            val cw = width / 7f
            val ch = height / 6f
            val rad = minOf(cw, ch) / 2 - a.pxf(7)
            for (i in 0 until 42) {
                val d = first.plusDays(i.toLong())
                val col = i % 7
                val cx = col * cw + cw / 2
                val cy = (i / 7) * ch + ch / 2 - a.pxf(3)
                if (between(d, apptFar)) {
                    p.style = Paint.Style.FILL; p.color = a.getColor(R.color.appt_soft)
                    val l = if (d == today) cx else col * cw
                    val rr = if (d == apptFar) cx else (col + 1) * cw
                    if (l < rr) { r.set(l, cy - rad, rr, cy + rad); canvas.drawRect(r, p) }
                    if (d == today || d == apptFar) canvas.drawCircle(cx, cy, rad, p)
                    if (d in apptEnds) { p.style = Paint.Style.STROKE; p.strokeWidth = a.pxf(1.5f); p.color = a.getColor(R.color.appt_line); canvas.drawCircle(cx, cy, rad - a.pxf(0.75f), p); p.style = Paint.Style.FILL }
                }
                if (between(d, dlFar)) {
                    p.style = Paint.Style.FILL; p.color = a.getColor(R.color.dl_line)
                    val l = if (d == today) cx else col * cw
                    val rr = if (d == dlFar) cx else (col + 1) * cw
                    val y = cy + rad + a.pxf(3)
                    if (l < rr) { r.set(l, y - a.pxf(1.25f), rr, y + a.pxf(1.25f)); canvas.drawRect(r, p) }
                    if (d in dlEnds) { p.color = a.getColor(R.color.dl); canvas.drawCircle(cx, y, a.pxf(3.5f), p) }
                }
                val sel = d == selected
                if (sel) { p.style = Paint.Style.FILL; p.color = a.getColor(R.color.accent); canvas.drawCircle(cx, cy, rad, p) }
                else if (d == today) { p.style = Paint.Style.STROKE; p.strokeWidth = a.pxf(1.5f); p.color = a.getColor(R.color.accent); canvas.drawCircle(cx, cy, rad, p) }
                p.style = Paint.Style.FILL
                p.color = when { sel -> Color.WHITE; d.month == month.month -> a.getColor(R.color.ink); else -> a.getColor(R.color.line) }
                p.typeface = if (sel || d == apptDay || d == dlDay) MEDIUM else android.graphics.Typeface.DEFAULT
                canvas.drawText(d.dayOfMonth.toString(), cx, cy - (p.descent() + p.ascent()) / 2, p)
                // Dots under the number: work, appointment, deadline.
                val dots = listOfNotNull(
                    if (d in workDays) a.getColor(R.color.accent) else null,
                    if (d in apptDays) a.getColor(R.color.appt) else null,
                    if (d in dlDays) a.getColor(R.color.dl) else null)
                if (dots.isNotEmpty() && d.month == month.month) {
                    val gap = a.pxf(6)
                    var x = cx - gap * (dots.size - 1) / 2
                    val y = cy + rad + a.pxf(7)
                    dots.forEach { c -> p.color = c; canvas.drawCircle(x, y, a.pxf(2), p); x += gap }
                }
            }
        }

        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                val col = (e.x / (width / 7f)).toInt().coerceIn(0, 6)
                val row = (e.y / (height / 6f)).toInt().coerceIn(0, 5)
                Haptics.tick(this)
                pick(first.plusDays((row * 7 + col).toLong()))
            }
            return true
        }
    }
}
