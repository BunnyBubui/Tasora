package th.ogay.tasora

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.time.LocalDate
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * v0.9 one-day view: week strip, a row of untimed tasks (today only), and an hour axis from 00:00 to 24:00.
 * Tasks with a time range are blocks. Tap a block to select it, then drag it to move or drag its top or bottom
 * handle to resize, in 15-minute steps. Tap an empty slot to add a task there.
 */
class DayActivity : Activity() {
    private lateinit var store: TaskStore
    private val worker = Executors.newSingleThreadExecutor()
    private var all: List<Task> = emptyList()
    private var day: LocalDate = LocalDate.now()
    private val drop = DropMenu()
    private var sheet: TaskSheet? = null
    private lateinit var titleText: TextView
    private lateinit var sub: TextView
    private lateinit var todayBtn: TextView
    private lateinit var week: WeekStrip
    private lateinit var aheadBox: LinearLayout
    private lateinit var looseBox: LinearLayout
    private lateinit var looseRow: View
    private lateinit var allDayBox: LinearLayout
    private lateinit var allDayRow: View
    private lateinit var doneAction: View
    private lateinit var scroll: ScrollView
    private lateinit var line: DayTimeline
    private lateinit var actions: LinearLayout
    private lateinit var doneLabel: TextView
    private lateinit var fab: FrameLayout
    private var firstLoad = true
    private val ticker = object : Runnable {
        override fun run() { if (::line.isInitialized) line.invalidate(); scroll.postDelayed(this, 30000) }
    }

    private fun dp(n: Number) = px(n)
    private companion object { const val WEEK_H = 80 }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        store = TaskStore(this)
        day = (state?.getLong("day") ?: intent.getLongExtra("day", 0L)).takeIf { it != 0L }?.let { LocalDate.ofEpochDay(it) } ?: LocalDate.now()
        val ink = getColor(R.color.ink)
        val muted = getColor(R.color.muted)
        val root = FrameLayout(this).apply { setBackgroundColor(getColor(R.color.surface)) }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))

        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(4), dp(16), 0) }
        bar.addView(iconButton(R.drawable.ic_back, ink, "กลับ", 48, 48, 24).apply {
            background = rounded(getColor(R.color.card), pxf(24)); setOnClickListener { finish() }
        })
        // v0.14: tapping the date opens a month calendar.
        val names = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener { Haptics.tap(it); MonthSheet(this@DayActivity, day, all) { d -> setDay(d) }.open() }
        }
        titleText = text("", 24f, ink, true)
        sub = text("", 13f, muted).apply {
            val d = getDrawable(R.drawable.ic_chevron)?.mutate()
            d?.setBounds(0, 0, dp(16), dp(16))
            d?.setTint(muted)
            setCompoundDrawablesRelative(null, null, d, null)
            compoundDrawablePadding = dp(4)
        }
        names.addView(titleText); names.addView(sub)
        bar.addView(names, lp(0, WRAP, 1f))
        todayBtn = text("วันนี้", 14f, getColor(R.color.accent), true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), 0, dp(14), 0)
            background = rounded(getColor(R.color.tinted), pxf(18))
            isClickable = true
            isFocusable = true
            setOnClickListener { setDay(LocalDate.now()) }
            pressable()
        }
        bar.addView(todayBtn, lp(WRAP, dp(36)))
        column.addView(bar, LinearLayout.LayoutParams(MATCH, dp(68)))

        // v0.14: the week strip follows the finger; letting go past a fifth of the width, or a quick swipe, moves one week.
        week = WeekStrip(this, { monday -> weekPage(monday) }) { dir -> setDay(day.plusDays(7L * dir)) }
        column.addView(week, LinearLayout.LayoutParams(MATCH, dp(WEEK_H)))
        // v0.14 / v0.15: one row each for the next appointment and the next deadline, when they are on another day.
        aheadBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, dp(16), dp(4)) }
        column.addView(aheadBox, LinearLayout.LayoutParams(MATCH, WRAP))

        val loose = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), 0, 0, dp(6)) }
        loose.addView(text("ไม่กำหนด\nเวลา", 11f, muted).apply { setLineSpacing(0f, 0.95f) }, lp(dp(56), WRAP))
        looseBox = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, dp(16), 0) }
        loose.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(looseBox) }, lp(0, dp(44), 1f))
        looseRow = loose
        column.addView(loose, LinearLayout.LayoutParams(MATCH, WRAP))
        // v0.11: all-day appointments sit in their own row above the hours.
        val allDay = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), 0, 0, dp(6)) }
        allDay.addView(text("ทั้งวัน", 11f, getColor(R.color.appt), true), lp(dp(56), WRAP))
        allDayBox = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, dp(16), 0) }
        allDay.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(allDayBox) }, lp(0, dp(44), 1f))
        allDayRow = allDay
        column.addView(allDay, LinearLayout.LayoutParams(MATCH, WRAP))

        line = DayTimeline(this)
        scroll = object : ScrollView(this) {
            override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = if (line.holding) false else super.onInterceptTouchEvent(ev)
        }.apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(line) }
        column.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        line.scroller = scroll
        line.onSelect = { paintActions() }
        line.onTap = { t -> openSheet(t, t.parent, true) }
        line.onToggle = { t -> toggle(t) }
        line.onAdd = { minute -> addAt(minute) }
        line.onRange = { t, s, e ->
            val m = if (t.isAppointment) 0 else Protect.load(this).clash(day, s, e)
            if (m > 0) { Haptics.reject(line); Toaster.show(this, Protect.refusal(m), 96); load() }
            else change { store.setRange(t.id, Clock.at(day, s), Clock.at(day, e)); store.all().firstOrNull { it.id == t.id }?.let { Reminder.schedule(this, it) } }
        }

        actions = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = glass(24)
            setPadding(dp(6), 0, dp(6), 0)
            visibility = View.GONE
        }
        fun action(res: Int, label: TextView, go: () -> Unit) = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(14), 0)
            addView(icon(res, label.currentTextColor, 18))
            addView(label.apply { setPadding(dp(6), 0, 0, 0) })
            isClickable = true
            isFocusable = true
            setOnClickListener { go() }
            pressable()
        }
        actions.addView(action(R.drawable.ic_s_edit, text("แก้ไข", 15f, ink, true)) { line.selectedTask()?.let { openSheet(it, it.parent, true) } }, lp(WRAP, dp(44)))
        doneLabel = text("เสร็จ", 15f, getColor(R.color.accent), true)
        doneAction = action(R.drawable.ic_check, doneLabel) { line.selectedTask()?.let { toggle(it) } }
        actions.addView(doneAction, lp(WRAP, dp(44)))
        root.addView(actions, FrameLayout.LayoutParams(WRAP, dp(48), Gravity.BOTTOM or Gravity.START).apply { leftMargin = dp(16); bottomMargin = dp(28) })

        fab = FrameLayout(this).apply {
            background = rounded(getColor(R.color.accent), pxf(28))
            contentDescription = "เพิ่มงาน"
            isClickable = true
            isFocusable = true
            addView(icon(R.drawable.ic_add, getColor(R.color.on_accent), 24), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            setOnClickListener {
                Haptics.tap(it)
                val now = Clock.nowMinute()
                addAt(if (day == LocalDate.now()) minOf(1380, (now / 30 + 1) * 30) else 540)
            }
            pressable()
        }
        root.addView(fab, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply { rightMargin = dp(16); bottomMargin = dp(24) })
        setContentView(root)
        edgeToEdge()
        root.setOnApplyWindowInsetsListener { _, ins ->
            val nav = navBottom(ins)
            column.setPadding(0, statusTop(ins), 0, 0)
            (fab.layoutParams as FrameLayout.LayoutParams).bottomMargin = dp(24) + nav
            (actions.layoutParams as FrameLayout.LayoutParams).bottomMargin = dp(28) + nav
            line.bottomPad = dp(96) + nav
            fab.requestLayout(); actions.requestLayout(); line.requestLayout()
            ins
        }
        root.requestApplyInsets()
        paintHeader()
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putLong("day", day.toEpochDay()) }
    override fun onResume() { super.onResume(); load(); scroll.removeCallbacks(ticker); scroll.postDelayed(ticker, 30000) }
    override fun onPause() { drop.dismiss(false); scroll.removeCallbacks(ticker); super.onPause() }
    override fun onDestroy() { worker.execute { store.close() }; worker.shutdown(); super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (Overlays.back(this)) return
        if (line.selectedTask() != null) { line.select(0L); return }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    private fun load() {
        worker.execute {
            val next = try { store.all() } catch (_: Exception) { null }
            runOnUiThread { if (!isDestroyed && next != null) { all = next; render() } }
        }
    }

    private fun change(action: () -> Unit) {
        worker.execute {
            try {
                action()
                try { TaskWidget.refresh(this) } catch (_: Exception) {}
            } catch (_: Exception) { runOnUiThread { if (!isDestroyed) Toaster.show(this, "บันทึกไม่สำเร็จ", 96) } }
        }
        load()
    }

    private fun setDay(d: LocalDate) {
        if (d == day) return
        val forward = d.isAfter(day)
        day = d
        line.select(0L)
        Haptics.tick(week)
        render()
        if (!Motion.reduced(this)) {
            line.translationX = if (forward) pxf(48) else -pxf(48)
            line.alpha = 0f
            line.animate().translationX(0f).alpha(1f).setInterpolator(Curves.EASE).setDuration(320).start()
        }
        scrollToStart()
    }

    private fun paintHeader() {
        val today = LocalDate.now()
        titleText.text = if (day == today) "วันนี้" else Clock.weekdays[day.dayOfWeek.value - 1]
        sub.text = (if (day == today) Clock.weekdays[day.dayOfWeek.value - 1] + " " else "") + day.dayOfMonth + " " + Goal.fullMonths[day.monthValue - 1] +
            if (day.year != today.year) " " + (day.year + 543) else ""
        todayBtn.visibility = if (day == today) View.INVISIBLE else View.VISIBLE
    }

    private fun blocksOn(d: LocalDate) = all.filter { it.hasRange() && !it.allDay && Clock.dayOf(it.start) == d }
    private fun apptsOn(d: LocalDate) = all.filter { it.isAppointment && it.hasRange() && Clock.dayOf(it.start) == d }
    private fun deadlinesOn(d: LocalDate) = all.filter { it.isDeadline && it.reminder > 0 && Clock.dayOf(it.reminder) == d }

    /** One week of the strip: day letters, numbers and dots, over the purple band and the amber line. */
    private fun weekPage(monday: LocalDate): View {
        val today = LocalDate.now()
        val now = System.currentTimeMillis()
        val page = FrameLayout(this).apply { setPadding(dp(8), 0, dp(8), 0) }
        page.addView(WeekBand(this, monday, today, Ahead.appointments(all, now).firstOrNull()?.let { Clock.dayOf(it.start) },
            Ahead.deadlines(all).firstOrNull { !Deadline.overdue(it, now) }?.let { Clock.dayOf(it.reminder) }), FrameLayout.LayoutParams(MATCH, MATCH))
        val row = LinearLayout(this)
        for (i in 0 until 7) {
            val d = monday.plusDays(i.toLong())
            val sel = d == day
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(4), 0, 0)
                isClickable = true
                isFocusable = true
                contentDescription = Clock.weekdays[i] + " " + d.dayOfMonth + if (sel) ", เลือกอยู่" else ""
                setOnClickListener { setDay(d) }
            }
            cell.addView(text(Clock.shortDays[i], 11f, getColor(R.color.muted)).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, dp(16)))
            cell.addView(text(d.dayOfMonth.toString(), 16f, getColor(if (sel) R.color.on_accent else R.color.ink), sel).apply {
                gravity = Gravity.CENTER
                background = when {
                    sel -> rounded(getColor(R.color.accent), pxf(19))
                    d == today -> rounded(Color.TRANSPARENT, pxf(19), dp(1.5f), getColor(R.color.accent))
                    else -> null
                }
            }, LinearLayout.LayoutParams(dp(38), dp(38)).apply { topMargin = dp(2) })
            val dots = LinearLayout(this).apply { gravity = Gravity.CENTER }
            val colors = listOfNotNull(
                if (blocksOn(d).any { !it.isAppointment }) R.color.accent else null,
                if (apptsOn(d).isNotEmpty()) R.color.appt else null,
                if (deadlinesOn(d).any { !it.done }) R.color.dl else null)
            colors.forEachIndexed { k, col ->
                dots.addView(View(this).apply { background = rounded(getColor(col), pxf(2)) }, LinearLayout.LayoutParams(dp(4), dp(4)).apply { if (k > 0) marginStart = dp(3) })
            }
            cell.addView(dots, LinearLayout.LayoutParams(WRAP, dp(4)).apply { topMargin = dp(4); gravity = Gravity.CENTER_HORIZONTAL })
            row.addView(cell, lp(0, WRAP, 1f))
        }
        page.addView(row, FrameLayout.LayoutParams(MATCH, WRAP))
        return page
    }

    /** v0.14 rows under the week strip: the next appointment and the next deadline that are not on the day shown. */
    private fun paintAhead() {
        aheadBox.removeAllViews()
        val now = System.currentTimeMillis()
        fun row(th: AheadTheme, label: String, title: String, pill: String, strong: Boolean, target: LocalDate) {
            aheadBox.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), 0, dp(6), 0)
                background = rounded(getColor(R.color.card), pxf(17), dp(1), th.soft)
                isClickable = true
                isFocusable = true
                contentDescription = label + " " + title + " " + pill + " แตะเพื่อไปวันนั้น"
                setOnClickListener { Haptics.tap(it); setDay(target) }
                addView(icon(th.icon, th.solid, 16))
                addView(text(label, 12f, th.txt, true).apply { maxLines = 1; setPadding(dp(6), 0, dp(8), 0) })
                addView(text(title, 14f, getColor(R.color.ink)).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, lp(0, WRAP, 1f))
                addView(text(pill, 12f, if (strong) getColor(R.color.on_accent) else th.txt, true).apply {
                    gravity = Gravity.CENTER; maxLines = 1; setPadding(dp(8), 0, dp(8), 0); background = rounded(if (strong) th.solid else th.soft, pxf(11))
                }, lp(WRAP, dp(22)))
                pressable(0.985f)
            }, LinearLayout.LayoutParams(MATCH, dp(34)).apply { topMargin = dp(4) })
        }
        val today = LocalDate.now()
        Ahead.appointments(all, now).firstOrNull()?.let { t ->
            val d = Clock.dayOf(t.start)
            if (d != day) row(AheadTheme.appt(this), "นัดถัดไป", t.title, Ahead.until(now, t.start, t.allDay), Ahead.strong(Ahead.days(today, d)), d)
        }
        Ahead.deadlines(all).firstOrNull()?.let { t ->
            val d = Clock.dayOf(t.reminder)
            val late = Deadline.overdue(t, now)
            if (d != day) row(if (late) AheadTheme.late(this) else AheadTheme.deadline(this), if (late) "เลยกำหนด" else "เดตไลน์ถัดไป", t.title,
                Ahead.dueIn(now, t), late || Ahead.strong(Ahead.days(today, d)), d)
        }
        aheadBox.visibility = if (aheadBox.childCount == 0) View.GONE else View.VISIBLE
    }

    private fun render() {
        paintHeader()
        val today = LocalDate.now()
        week.show(day.minusDays((day.dayOfWeek.value - 1).toLong()))
        paintAhead()
        // Untimed tasks, today only: top level, not done, no range and no reminder.
        looseBox.removeAllViews()
        val loose = if (day == today) all.filter { it.parent == 0L && !it.done && !it.hasRange() && it.reminder == 0L }
            .sortedWith(compareBy<Task>({ it.priority }, { it.position })) else emptyList()
        loose.forEach { t ->
            looseBox.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), 0, dp(14), 0)
                background = rounded(getColor(R.color.card), pxf(18))
                addView(CheckDot(context, 18))
                addView(text(t.title, 14f, getColor(R.color.ink)).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(180); setPadding(dp(8), 0, 0, 0) })
                isClickable = true
                isFocusable = true
                contentDescription = "ตั้งเวลาให้ " + t.title
                setOnClickListener { Haptics.tap(it); timeFor(t) }
                pressable()
            }, LinearLayout.LayoutParams(WRAP, dp(36)).apply { marginEnd = dp(8) })
        }
        looseRow.visibility = if (loose.isEmpty()) View.GONE else View.VISIBLE
        allDayBox.removeAllViews()
        val whole = apptsOn(day).filter { it.allDay }
        val wholeDl = deadlinesOn(day).filter { it.allDay }
        whole.forEach { t ->
            allDayBox.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), 0, dp(14), 0)
                background = rounded(getColor(R.color.appt_soft), pxf(18))
                addView(icon(R.drawable.ic_s_appt, getColor(R.color.appt), 16))
                addView(text(t.title, 14f, getColor(R.color.ink), true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(200); setPadding(dp(8), 0, 0, 0) })
                isClickable = true
                isFocusable = true
                contentDescription = "นัดทั้งวัน " + t.title
                setOnClickListener { Haptics.tap(it); openSheet(t, t.parent, true) }
                pressable()
            }, LinearLayout.LayoutParams(WRAP, dp(36)).apply { marginEnd = dp(8) })
        }
        wholeDl.forEach { t ->
            val late = Deadline.overdue(t, System.currentTimeMillis())
            allDayBox.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), 0, dp(14), 0)
                background = rounded(getColor(if (late) R.color.urgent_soft else R.color.dl_soft), pxf(18))
                alpha = if (t.done) 0.55f else 1f
                addView(icon(R.drawable.ic_s_hourglass, getColor(if (late) R.color.urgent else R.color.dl), 16))
                addView(text(t.title, 14f, getColor(R.color.ink), true).apply {
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(200); setPadding(dp(8), 0, 0, 0)
                    if (t.done) paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
                })
                isClickable = true
                isFocusable = true
                contentDescription = "เดตไลน์ทั้งวัน " + t.title + if (t.done) " เสร็จแล้ว" else ""
                setOnClickListener { Haptics.tap(it); openSheet(t, t.parent, true) }
                pressable()
            }, LinearLayout.LayoutParams(WRAP, dp(36)).apply { marginEnd = dp(8) })
        }
        allDayRow.visibility = if (whole.isEmpty() && wholeDl.isEmpty()) View.GONE else View.VISIBLE
        val rems = all.filter { !it.isDeadline && !it.hasRange() && it.reminder > 0 && Clock.dayOf(it.reminder) == day }
        line.guard = Protect.load(this)
        line.deadlines = deadlinesOn(day).filter { !it.allDay }
        line.set(day, blocksOn(day), rems, Dependencies.blockedIds(all))
        paintActions()
        if (firstLoad) { firstLoad = false; scroll.post { scrollToStart() } }
    }

    private fun scrollToStart() {
        val first = blocksOn(day).minOfOrNull { Clock.minuteOf(it.start) }
        val m = if (day == LocalDate.now()) Clock.nowMinute() - 60 else (first?.minus(30) ?: 480)
        scroll.post { scroll.scrollTo(0, line.yOf(m.coerceIn(0, 1440)).toInt() - dp(12)) }
    }

    private fun paintActions() {
        val t = line.selectedTask()
        if (t == null) { actions.visibility = View.GONE; return }
        doneLabel.text = if (t.done) "ยังไม่เสร็จ" else "เสร็จ"
        doneAction.visibility = if (t.isAppointment) View.GONE else View.VISIBLE
        if (actions.visibility != View.VISIBLE) {
            actions.visibility = View.VISIBLE
            if (!Motion.reduced(this)) { actions.alpha = 0f; actions.scaleX = 0.9f; actions.scaleY = 0.9f; actions.animate().alpha(1f).scaleX(1f).scaleY(1f).setInterpolator(Curves.MENU).setDuration(420).start() }
        }
    }

    private fun addAt(minute: Int) {
        val s = minute.coerceIn(0, 1380)
        val guard = Protect.load(this)
        if (guard.clash(day, s, s + 1) > 0) {
            Haptics.reject(line); Toaster.show(this, "ช่วงนี้กันไว้สำหรับนอน ตั้งเวลางานทับไม่ได้", 96); return
        }
        // Stop the new hour where sleep starts, so the sheet does not open on a time it would refuse.
        var e = minOf(1440, s + 60)
        guard.sleepPieces(day).filter { it[0] in (s + 1) until e }.minOfOrNull { it[0] }?.let { e = it }
        if (e - s < 15) { Haptics.reject(line); Toaster.show(this, "ใกล้เวลานอนเกินไป เลือกเวลาที่เร็วกว่านี้", 96); return }
        openSheet(null, 0L, false, Clock.at(day, s), Clock.at(day, e))
    }

    private fun timeFor(t: Task) {
        val now = Clock.nowMinute()
        val s = minOf(1380, (now / 30 + 1) * 30)
        TimeSheet(this, t.title, t.priority, day, s, s + 60, t.id, all, false, { d, a, b ->
            change {
                val start = Clock.at(d, a)
                store.setRange(t.id, start, Clock.at(d, b), if (t.reminder == 0L) start else null)
                store.all().firstOrNull { it.id == t.id }?.let { Reminder.schedule(this, it) }
            }
        }).open()
    }

    private fun toggle(t: Task) {
        if (t.isAppointment) { openSheet(t, t.parent, true); return }
        if (!t.done && Dependencies.blocked(all, t.id)) {
            Haptics.reject(line)
            Toaster.show(this, FlowPlan.blockedMessage(all, t), 96)
            return
        }
        if (t.done) Haptics.tick(line) else Haptics.confirm(line)
        change { store.complete(t.id, !t.done); store.all().firstOrNull { it.id == t.id }?.let { Reminder.schedule(this, it) } }
    }

    private fun openSheet(task: Task?, parent: Long, full: Boolean, s: Long = 0, e: Long = 0) {
        if (sheet?.isOpen == true) return
        sheet = TaskSheet(this, drop, task, parent, TaskSaving.categories(all), full, { v ->
            TaskSaving.problem(all, task, v, Protect.load(this)) ?: run {
                TaskSaving.askNotifications(this, v)
                change { TaskSaving.write(this, store, task, parent, v) }
                if (task == null) Toaster.show(this, "เพิ่ม \"" + v.title + "\" แล้ว", 96)
                null
            }
        }, { sheet = null }, s, e, all).also { it.open() }
    }
}

/** The hour axis and its blocks, drawn on one canvas. */
class DayTimeline(c: Context) : View(c) {
    private val hour = c.pxf(72)
    private val topPad = c.pxf(12)
    private val axisX = c.pxf(60)
    private val x0 = c.pxf(64)
    private val rightPad = c.pxf(16)
    var bottomPad = c.px(96)
    var scroller: ScrollView? = null
    var onSelect: () -> Unit = {}
    var onTap: (Task) -> Unit = {}
    var onToggle: (Task) -> Unit = {}
    var onAdd: (Int) -> Unit = {}
    var onRange: (Task, Int, Int) -> Unit = { _, _, _ -> }
    /** v0.12 sleep and meal bands, drawn under the blocks. */
    var guard: Protect = Protect()
    /** v0.15 deadlines with a time on this day: a dashed amber line and a pill at the due time. */
    var deadlines: List<Task> = emptyList()
    /** True while a selected block is held, so the scroll view must not take the gesture. */
    var holding = false
        private set

    private class Block(val task: Task, var s: Int, var e: Int, var col: Int = 0, var cols: Int = 1, val rect: RectF = RectF())

    private var day: LocalDate = LocalDate.now()
    private var blocks: List<Block> = emptyList()
    private var rems: List<Task> = emptyList()
    private var blocked: Set<Long> = emptySet()
    private var selected = 0L

    private val ink = c.getColor(R.color.ink)
    private val muted = c.getColor(R.color.muted)
    private val accent = c.getColor(R.color.accent)
    private val urgent = c.getColor(R.color.urgent)
    private val lineC = c.getColor(R.color.line)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = c.pxf(12); color = muted }
    private val titleP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = c.pxf(14); typeface = MEDIUM }
    private val smallP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = c.pxf(12) }
    private val dash = DashPathEffect(floatArrayOf(c.pxf(5), c.pxf(4)), 0f)
    private val r = RectF()
    private val bell = c.getDrawable(R.drawable.ic_s_bell)?.mutate()?.apply { setTint(accent) }
    private val check = c.getDrawable(R.drawable.ic_check)?.mutate()?.apply { setTint(Color.WHITE) }

    fun yOf(m: Int): Float = topPad + m * hour / 60f

    fun set(d: LocalDate, list: List<Task>, reminders: List<Task>, blockedIds: Set<Long>) {
        if (drag != null) return
        day = d
        blocked = blockedIds
        blocks = list.map { Block(it, Clock.minuteOf(it.start), Clock.endMinute(it.start, it.end)) }.sortedWith(compareBy<Block>({ it.s }, { -it.e }))
        rems = reminders.sortedBy { it.reminder }
        if (blocks.none { it.task.id == selected }) selected = 0L
        layoutBlocks()
        invalidate()
    }

    fun selectedTask(): Task? = blocks.firstOrNull { it.task.id == selected }?.task
    fun select(id: Long) { if (selected != id) { selected = id; invalidate(); onSelect() } }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), (topPad + 24 * hour + bottomPad).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { layoutBlocks() }

    /** Overlapping blocks sit side by side, at most three columns. */
    private fun layoutBlocks() {
        var i = 0
        val list = blocks
        while (i < list.size) {
            var j = i
            var groupEnd = list[i].e
            while (j + 1 < list.size && list[j + 1].s < groupEnd) { j++; groupEnd = maxOf(groupEnd, list[j].e) }
            val colEnds = ArrayList<Int>()
            for (k in i..j) {
                val b = list[k]
                var col = colEnds.indexOfFirst { it <= b.s }
                if (col < 0) { if (colEnds.size < 3) { colEnds.add(b.e); col = colEnds.size - 1 } else { col = colEnds.indices.minByOrNull { colEnds[it] }!!; colEnds[col] = maxOf(colEnds[col], b.e) } }
                else colEnds[col] = b.e
                b.col = col
            }
            for (k in i..j) list[k].cols = colEnds.size
            i = j + 1
        }
        list.forEach { place(it) }
    }

    private fun place(b: Block) {
        val areaW = width - x0 - rightPad
        val gap = context.pxf(4)
        val w = (areaW - gap * (b.cols - 1)) / b.cols
        val left = x0 + b.col * (w + gap)
        val top = yOf(b.s) + 1
        val h = maxOf(context.pxf(28), (b.e - b.s) * hour / 60f - 2)
        b.rect.set(left, top, left + w, top + h)
    }

    // ------------------------------------------------------------ drawing

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        for (h in 0..24) {
            val y = yOf(h * 60)
            paint.color = lineC; paint.strokeWidth = 1f; paint.style = Paint.Style.STROKE; paint.pathEffect = null
            canvas.drawLine(axisX, y, w, y, paint)
            canvas.drawText(Clock.hhmm(h * 60), context.pxf(12), y + label.textSize * 0.35f, label)
        }
        drawBands(canvas)
        val today = LocalDate.now()
        val now = Clock.nowMinute()
        rems.forEach { drawRem(canvas, it) }
        deadlines.forEach { drawDeadlineLine(canvas, it) }
        blocks.forEach { if (it.task.id != selected) drawBlock(canvas, it, today, now) }
        blocks.firstOrNull { it.task.id == selected }?.let { drawBlock(canvas, it, today, now) }
        deadlines.forEach { drawDeadlinePill(canvas, it) }
        if (day == today) {
            val y = yOf(now)
            paint.style = Paint.Style.FILL; paint.color = accent
            canvas.drawRect(axisX, y - 1f, w, y + 1f, paint)
            canvas.drawCircle(axisX, y, context.pxf(4), paint)
            val t = Clock.hhmm(now)
            smallP.color = Color.WHITE; smallP.typeface = MEDIUM
            val tw = smallP.measureText(t)
            r.set(context.pxf(10), y - context.pxf(9), context.pxf(10) + tw + context.pxf(10), y + context.pxf(9))
            canvas.drawRoundRect(r, r.height() / 2, r.height() / 2, paint)
            canvas.drawText(t, r.left + context.pxf(5), y + smallP.textSize * 0.35f, smallP)
            smallP.typeface = null
        }
        drag?.let { d ->
            val b = d.block
            val t = Clock.hhmm(b.s) + " ถึง " + Clock.hhmm(b.e)
            smallP.typeface = MEDIUM; smallP.color = Color.WHITE
            val tw = smallP.measureText(t)
            val cy = maxOf(context.pxf(14), b.rect.top - context.pxf(18))
            r.set(b.rect.left, cy - context.pxf(13), b.rect.left + tw + context.pxf(24), cy + context.pxf(13))
            paint.style = Paint.Style.FILL; paint.color = ink
            canvas.drawRoundRect(r, r.height() / 2, r.height() / 2, paint)
            canvas.drawText(t, r.left + context.pxf(12), cy + smallP.textSize * 0.35f, smallP)
            smallP.typeface = null
            paint.color = accent; paint.alpha = 90
            canvas.drawRect(axisX, yOf(b.s) - 0.5f, width.toFloat(), yOf(b.s) + 0.5f, paint)
            canvas.drawRect(axisX, yOf(b.e) - 0.5f, width.toFloat(), yOf(b.e) + 0.5f, paint)
            paint.alpha = 255
        }
    }

    private val urgentSoft = c.getColor(R.color.urgent_soft)
    private val cardC = c.getColor(R.color.card)
    private val moon = c.getDrawable(R.drawable.ic_s_moon)?.mutate()?.apply { setTint(urgent) }
    private val meal = c.getDrawable(R.drawable.ic_s_meal)?.mutate()?.apply { setTint(muted) }

    /** Sleep: red hatched band. Meals: faint grey band. A night switched off for tonight: dashed outline. */
    private fun drawBands(canvas: Canvas) {
        val left = x0
        val right = width - rightPad
        val rad = context.pxf(14)
        fun hatch(top: Float, bottom: Float, fill: Int, stripe: Int, gap: Float, sw: Float) {
            r.set(left, top, right, bottom)
            paint.pathEffect = null
            paint.style = Paint.Style.FILL; paint.color = fill
            canvas.drawRoundRect(r, rad, rad, paint)
            canvas.save()
            val path = android.graphics.Path().apply { addRoundRect(r, rad, rad, android.graphics.Path.Direction.CW) }
            canvas.clipPath(path)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = sw; paint.color = stripe
            var x = left - (bottom - top)
            while (x < right) { canvas.drawLine(x, bottom, x + (bottom - top), top, paint); x += gap }
            canvas.restore()
        }
        fun tag(icon: android.graphics.drawable.Drawable?, text: String, sub: String?, top: Float, color: Int) {
            val sz = context.px(14)
            val x = left + context.pxf(12)
            val y = top + context.pxf(8)
            icon?.setBounds(x.toInt(), y.toInt(), x.toInt() + sz, y.toInt() + sz); icon?.draw(canvas)
            smallP.color = color; smallP.typeface = MEDIUM
            canvas.drawText(text, x + sz + context.pxf(6), y + sz * 0.85f, smallP)
            smallP.typeface = null
            if (sub != null) { smallP.color = muted; canvas.drawText(sub, x + sz + context.pxf(6), y + sz * 0.85f + context.pxf(16), smallP) }
        }
        guard.mealPieces().forEachIndexed { i, p ->
            val top = yOf(p[0]) + 1; val bottom = yOf(p[1]) - 1
            hatch(top, bottom, Color.argb(140, Color.red(cardC), Color.green(cardC), Color.blue(cardC)), Color.argb(26, Color.red(muted), Color.green(muted), Color.blue(muted)), context.pxf(9), context.pxf(3))
            if (bottom - top > context.pxf(24)) tag(meal, Protect.mealNames.getOrElse(i) { "กินข้าว" }, null, top, muted)
        }
        val real = guard.sleepPieces(day)
        val all = guard.copy(skip = -1L).sleepPieces(day)
        for (p in all) {
            val top = yOf(p[0]) + 1; val bottom = yOf(p[1]) - 1
            val on = real.any { it[0] == p[0] && it[1] == p[1] }
            if (on) {
                hatch(top, bottom, Color.argb(200, Color.red(urgentSoft), Color.green(urgentSoft), Color.blue(urgentSoft)), Color.argb(34, Color.red(urgent), Color.green(urgent), Color.blue(urgent)), context.pxf(12), context.pxf(6))
                if (bottom - top > context.pxf(28)) tag(moon, guard.label(), if (bottom - top > context.pxf(52)) "ช่วงที่กันไว้ ตั้งเวลางานทับไม่ได้" else null, top, urgent)
            } else {
                r.set(left, top, right, bottom)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = context.pxf(1.5f); paint.color = urgent; paint.alpha = 110; paint.pathEffect = dash
                canvas.drawRoundRect(r, rad, rad, paint)
                paint.alpha = 255; paint.pathEffect = null
                if (bottom - top > context.pxf(28)) tag(moon, "ข้ามคืนนี้ ไม่กันเวลาจนถึง " + Clock.hhmm(guard.sleepEnd), null, top, muted)
            }
        }
        paint.style = Paint.Style.FILL; paint.strokeWidth = 1f
    }

    private fun drawRem(canvas: Canvas, t: Task) {
        val m = Clock.minuteOf(t.reminder)
        val cy = yOf(m)
        val txt = Clock.hhmm(m)
        smallP.typeface = MEDIUM
        val tw = smallP.measureText(txt)
        smallP.typeface = null
        val maxW = context.pxf(148)
        val title = TextUtils.ellipsize(t.title, smallP, maxW - tw - context.pxf(40), TextUtils.TruncateAt.END).toString()
        val full = context.pxf(8 + 14 + 6 + 12) + tw + smallP.measureText(title) + context.pxf(6)
        r.set(width - rightPad - full, cy - context.pxf(14), width - rightPad, cy + context.pxf(14))
        paint.style = Paint.Style.FILL; paint.color = context.getColor(R.color.card)
        canvas.drawRoundRect(r, r.height() / 2, r.height() / 2, paint)
        paint.style = Paint.Style.STROKE; paint.color = lineC; paint.strokeWidth = 1f
        canvas.drawRoundRect(r, r.height() / 2, r.height() / 2, paint)
        bell?.setBounds((r.left + context.pxf(8)).toInt(), (cy - context.pxf(7)).toInt(), (r.left + context.pxf(22)).toInt(), (cy + context.pxf(7)).toInt())
        bell?.draw(canvas)
        var x = r.left + context.pxf(28)
        smallP.typeface = MEDIUM; smallP.color = accent
        canvas.drawText(txt, x, cy + smallP.textSize * 0.35f, smallP)
        x += tw + context.pxf(6)
        smallP.typeface = null; smallP.color = ink
        canvas.drawText(title, x, cy + smallP.textSize * 0.35f, smallP)
    }

    private val dlC = c.getColor(R.color.dl)
    private val dlSoftC = c.getColor(R.color.dl_soft)
    private val hourglass = c.getDrawable(R.drawable.ic_s_hourglass)?.mutate()

    private fun dlColor(t: Task) = if (Deadline.overdue(t, System.currentTimeMillis())) urgent else dlC

    private fun drawDeadlineLine(canvas: Canvas, t: Task) {
        val cy = yOf(Clock.minuteOf(t.reminder))
        paint.style = Paint.Style.STROKE; paint.strokeWidth = context.pxf(1.5f); paint.pathEffect = dash
        paint.color = dlColor(t); paint.alpha = if (t.done) 90 else 200
        canvas.drawLine(axisX, cy, width - rightPad, cy, paint)
        paint.pathEffect = null; paint.alpha = 255
    }

    private fun drawDeadlinePill(canvas: Canvas, t: Task) {
        val m = Clock.minuteOf(t.reminder)
        val cy = yOf(m)
        val col = dlColor(t)
        val a = if (t.done) 140 else 255
        val txt = Clock.hhmm(m)
        smallP.typeface = MEDIUM
        val tw = smallP.measureText(txt)
        smallP.typeface = null
        val title = TextUtils.ellipsize(t.title, smallP, context.pxf(170) - tw - context.pxf(40), TextUtils.TruncateAt.END).toString()
        val full = context.pxf(8 + 14 + 6) + tw + context.pxf(6) + smallP.measureText(title) + context.pxf(10)
        r.set(width - rightPad - full, cy - context.pxf(13), width - rightPad, cy + context.pxf(13))
        paint.style = Paint.Style.FILL; paint.color = cardC
        canvas.drawRoundRect(r, r.height() / 2, r.height() / 2, paint)
        paint.color = if (col == urgent) urgentSoft else dlSoftC; paint.alpha = a
        canvas.drawRoundRect(r, r.height() / 2, r.height() / 2, paint)
        paint.style = Paint.Style.STROKE; paint.color = col; paint.alpha = a; paint.strokeWidth = context.pxf(1)
        canvas.drawRoundRect(r, r.height() / 2, r.height() / 2, paint)
        paint.alpha = 255
        hourglass?.setTint(col); hourglass?.alpha = a
        hourglass?.setBounds((r.left + context.pxf(8)).toInt(), (cy - context.pxf(7)).toInt(), (r.left + context.pxf(22)).toInt(), (cy + context.pxf(7)).toInt())
        hourglass?.draw(canvas)
        var x = r.left + context.pxf(28)
        smallP.typeface = MEDIUM; smallP.color = col; smallP.alpha = a
        canvas.drawText(txt, x, cy + smallP.textSize * 0.35f, smallP)
        x += tw + context.pxf(6)
        smallP.typeface = null; smallP.color = ink; smallP.alpha = a; smallP.isStrikeThruText = t.done
        canvas.drawText(title, x, cy + smallP.textSize * 0.35f, smallP)
        smallP.isStrikeThruText = false; smallP.alpha = 255
    }

    private fun stateOf(b: Block, today: LocalDate, now: Int): Int {
        val t = b.task
        return when {
            t.done -> 3
            day.isBefore(today) || (day == today && now >= b.e) -> 2
            day == today && now >= b.s -> 1
            else -> 0
        }
    }

    private val appt = c.getColor(R.color.appt)
    private val apptSoft = c.getColor(R.color.appt_soft)
    private val apptIcon = c.getDrawable(R.drawable.ic_s_appt)?.mutate()?.apply { setTint(appt) }

    /** v0.11: an appointment is a see-through block with a purple edge and no ring. It fades once it is over. */
    private fun drawAppt(canvas: Canvas, b: Block, today: LocalDate, now: Int) {
        val t = b.task
        val rc = b.rect
        val rad = context.pxf(10)
        val past = day.isBefore(today) || (day == today && now >= b.e)
        val sel = t.id == selected
        val a = if (past) 140 else 255
        paint.pathEffect = null; paint.style = Paint.Style.FILL; paint.color = apptSoft; paint.alpha = if (past) 120 else 210
        canvas.drawRoundRect(rc, rad, rad, paint)
        paint.style = Paint.Style.STROKE; paint.color = appt; paint.alpha = a; paint.strokeWidth = context.pxf(if (sel) 2.5f else 1.5f)
        canvas.drawRoundRect(rc, rad, rad, paint)
        paint.alpha = 255
        canvas.save()
        canvas.clipRect(rc)
        val sz = context.px(16)
        val cy = rc.top + minOf(rc.height() / 2, context.pxf(17))
        val ix = rc.left + context.pxf(11)
        apptIcon?.alpha = a
        apptIcon?.setBounds(ix.toInt(), (cy - sz / 2).toInt(), ix.toInt() + sz, (cy + sz / 2).toInt()); apptIcon?.draw(canvas)
        val tx = ix + sz + context.pxf(8)
        titleP.color = ink; titleP.alpha = a; titleP.isStrikeThruText = false
        canvas.drawText(TextUtils.ellipsize(t.title, titleP, rc.right - tx - context.pxf(8), TextUtils.TruncateAt.END).toString(), tx, cy + titleP.textSize * 0.35f, titleP)
        titleP.alpha = 255
        if (rc.height() >= context.pxf(52) && rc.width() >= context.pxf(150)) {
            val time = "นัด " + Clock.hhmm(b.s) + " ถึง " + Clock.hhmm(b.e)
            smallP.color = if (past) muted else appt
            canvas.drawText(time, tx, cy + context.pxf(19), smallP)
            if (day == today && now in b.s until b.e) {
                smallP.typeface = MEDIUM
                canvas.drawText("ถึงเวลานัดแล้ว", tx + smallP.measureText(time) + context.pxf(8), cy + context.pxf(19), smallP)
                smallP.typeface = null
            }
        }
        canvas.restore()
        if (sel) {
            paint.style = Paint.Style.FILL; paint.color = appt
            val hw = context.pxf(14)
            r.set(rc.centerX() - hw, rc.top - context.pxf(3), rc.centerX() + hw, rc.top + context.pxf(3)); canvas.drawRoundRect(r, r.height(), r.height(), paint)
            r.set(rc.centerX() - hw, rc.bottom - context.pxf(3), rc.centerX() + hw, rc.bottom + context.pxf(3)); canvas.drawRoundRect(r, r.height(), r.height(), paint)
        }
    }

    private fun drawBlock(canvas: Canvas, b: Block, today: LocalDate, now: Int) {
        if (b.task.isAppointment) { drawAppt(canvas, b, today, now); return }
        val t = b.task
        val st = stateOf(b, today, now)
        val sel = t.id == selected
        val rc = b.rect
        val rad = context.pxf(10)
        val hot = t.priority <= 1
        val bg = when { st == 3 -> Color.parseColor("#E9EBEF"); hot -> context.getColor(R.color.urgent_soft); else -> context.getColor(R.color.tinted) }
        val barC = when { st == 3 -> Color.parseColor("#9AA3B5"); hot -> urgent; else -> accent }
        paint.pathEffect = null; paint.style = Paint.Style.FILL; paint.color = bg
        canvas.drawRoundRect(rc, rad, rad, paint)
        // Colour bar on the left edge.
        canvas.save()
        canvas.clipRect(rc.left, rc.top, rc.left + context.pxf(3), rc.bottom)
        paint.color = barC
        canvas.drawRoundRect(rc, rad, rad, paint)
        canvas.restore()
        if (st == 1) {
            val pct = ((now - b.s).toFloat() / maxOf(1, b.e - b.s)).coerceIn(0f, 1f)
            paint.color = accent
            canvas.drawRect(rc.left + rad / 2, rc.bottom - context.pxf(3), rc.left + rad / 2 + (rc.width() - rad) * pct, rc.bottom - context.pxf(1), paint)
        }
        paint.style = Paint.Style.STROKE
        when {
            sel -> { paint.color = accent; paint.strokeWidth = context.pxf(2.5f) }
            st == 1 -> { paint.color = accent; paint.strokeWidth = context.pxf(1.5f) }
            st == 2 -> { paint.color = urgent; paint.strokeWidth = context.pxf(1.2f); paint.pathEffect = dash }
            else -> paint.strokeWidth = 0f
        }
        if (paint.strokeWidth > 0f) canvas.drawRoundRect(rc, rad, rad, paint)
        paint.pathEffect = null

        // Ring, title, time line.
        canvas.save()
        canvas.clipRect(rc)
        val ringR = context.pxf(9)
        val cx = rc.left + context.pxf(10) + ringR
        val cy = rc.top + minOf(rc.height() / 2, context.pxf(17))
        if (st == 3) {
            paint.style = Paint.Style.FILL; paint.color = muted
            canvas.drawCircle(cx, cy, ringR, paint)
            check?.setBounds((cx - ringR * 0.7f).toInt(), (cy - ringR * 0.7f).toInt(), (cx + ringR * 0.7f).toInt(), (cy + ringR * 0.7f).toInt()); check?.draw(canvas)
        } else {
            paint.style = Paint.Style.STROKE; paint.strokeWidth = context.pxf(1.5f); paint.color = if (st == 2) urgent else muted
            canvas.drawCircle(cx, cy, ringR, paint)
        }
        val tx = cx + ringR + context.pxf(8)
        val avail = rc.right - tx - context.pxf(8)
        titleP.color = if (st == 3) muted else ink
        titleP.isStrikeThruText = st == 3
        val name = TextUtils.ellipsize(t.title, titleP, avail, TextUtils.TruncateAt.END).toString()
        canvas.drawText(name, tx, cy + titleP.textSize * 0.35f, titleP)
        if (rc.height() >= context.pxf(52) && rc.width() >= context.pxf(150)) {
            val time = Clock.hhmm(b.s) + " ถึง " + Clock.hhmm(b.e)
            smallP.color = muted
            val y2 = cy + context.pxf(19)
            canvas.drawText(time, tx, y2, smallP)
            val status = when (st) { 3 -> "เสร็จแล้ว"; 2 -> "เลยเวลา"; 1 -> "เหลือ " + Clock.length(b.e - now); else -> if (t.id in blocked) "รองานก่อนหน้า" else "" }
            if (status.isNotEmpty()) {
                smallP.color = when (st) { 2 -> urgent; 1 -> accent; else -> muted }
                smallP.typeface = if (st == 1) MEDIUM else null
                canvas.drawText(TextUtils.ellipsize(status, smallP, rc.right - tx - smallP.measureText(time) - context.pxf(20), TextUtils.TruncateAt.END).toString(),
                    tx + smallP.measureText(time) + context.pxf(8), y2, smallP)
                smallP.typeface = null
            }
        }
        canvas.restore()
        if (sel) {
            paint.style = Paint.Style.FILL; paint.color = accent
            val hw = context.pxf(14)
            r.set(rc.centerX() - hw, rc.top - context.pxf(3), rc.centerX() + hw, rc.top + context.pxf(3)); canvas.drawRoundRect(r, r.height(), r.height(), paint)
            r.set(rc.centerX() - hw, rc.bottom - context.pxf(3), rc.centerX() + hw, rc.bottom + context.pxf(3)); canvas.drawRoundRect(r, r.height(), r.height(), paint)
        }
    }

    // ------------------------------------------------------------ touch

    private class Drag(val block: Block, val mode: Int, val s0: Int, val e0: Int)
    private var drag: Drag? = null
    private var pending: Drag? = null
    private var downX = 0f
    private var downRaw = 0f
    private var downScroll = 0
    private var lastRaw = 0f
    private var moved = false
    private val slop = ViewConfiguration.get(c).scaledTouchSlop
    private val step = 15
    private val auto = object : Runnable {
        override fun run() {
            val sv = scroller ?: return
            if (drag == null) return
            val loc = IntArray(2); sv.getLocationOnScreen(loc)
            val edge = context.pxf(56)
            val dy = when { lastRaw < loc[1] + edge -> -context.px(10); lastRaw > loc[1] + sv.height - edge -> context.px(10); else -> 0 }
            if (dy != 0) { sv.scrollBy(0, dy); applyDrag(lastRaw); postOnAnimation(this) }
        }
    }

    private fun hitBlock(x: Float, y: Float): Block? {
        blocks.firstOrNull { it.task.id == selected && it.rect.contains(x, y) }?.let { return it }
        return blocks.lastOrNull { it.rect.contains(x, y) }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downRaw = e.rawY; lastRaw = e.rawY; downScroll = scroller?.scrollY ?: 0; moved = false
                pending = null
                val sel = blocks.firstOrNull { it.task.id == selected }
                if (sel != null) {
                    val rc = sel.rect
                    val grip = context.pxf(16)
                    val inX = e.x >= rc.left && e.x <= rc.right
                    val ringHit = e.x < rc.left + context.pxf(36) && e.y < rc.top + context.pxf(36) && rc.contains(e.x, e.y)
                    val mode = when {
                        inX && abs(e.y - rc.top) < grip -> 1
                        inX && abs(e.y - rc.bottom) < grip -> 2
                        rc.contains(e.x, e.y) && !ringHit -> 3
                        else -> 0
                    }
                    if (mode != 0) { pending = Drag(sel, mode, sel.s, sel.e); holding = true; parent?.requestDisallowInterceptTouchEvent(true) }
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                lastRaw = e.rawY
                if (!moved && (abs(e.rawY - downRaw) > slop || abs(e.x - downX) > slop)) {
                    moved = true
                    pending?.let { drag = it; Haptics.dragStart(this); removeCallbacks(auto); postOnAnimation(auto) }
                }
                if (drag != null) { applyDrag(e.rawY); removeCallbacks(auto); postOnAnimation(auto) }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val d = drag
                holding = false
                removeCallbacks(auto)
                if (d != null) {
                    drag = null
                    if (d.block.s != d.s0 || d.block.e != d.e0) { Haptics.confirm(this); onRange(d.block.task, d.block.s, d.block.e) }
                    else Haptics.dragEnd(this)
                    layoutBlocks(); invalidate()
                } else if (!moved) tap(e.x, e.y)
                pending = null
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                holding = false
                removeCallbacks(auto)
                drag?.let { it.block.s = it.s0; it.block.e = it.e0; layoutBlocks() }
                drag = null; pending = null
                invalidate()
            }
        }
        return true
    }

    private fun applyDrag(raw: Float) {
        val d = drag ?: return
        val px = (raw - downRaw) + ((scroller?.scrollY ?: 0) - downScroll)
        val delta = ((px / (hour / 60f)) / step).roundToInt() * step
        val b = d.block
        val oldS = b.s; val oldE = b.e
        when (d.mode) {
            1 -> b.s = (d.s0 + delta).coerceIn(0, d.e0 - step)
            2 -> b.e = (d.e0 + delta).coerceIn(d.s0 + step, 1440)
            else -> { val len = d.e0 - d.s0; b.s = (d.s0 + delta).coerceIn(0, 1440 - len); b.e = b.s + len }
        }
        if (b.s != oldS || b.e != oldE) { Haptics.tick(this); place(b); invalidate() }
    }

    private fun tap(x: Float, y: Float) {
        val b = hitBlock(x, y)
        if (b != null) {
            val ringHit = x < b.rect.left + context.pxf(36) && y < b.rect.top + context.pxf(36)
            if (ringHit && !b.task.isAppointment) { onToggle(b.task); return }
            Haptics.tap(this)
            if (b.task.id == selected) onTap(b.task) else select(b.task.id)
            return
        }
        // Deadline pills, then reminder pills, on the right.
        deadlines.firstOrNull { t -> abs(y - yOf(Clock.minuteOf(t.reminder))) < context.pxf(16) && x > width - rightPad - context.pxf(190) }?.let { Haptics.tap(this); onTap(it); return }
        rems.firstOrNull { t -> val cy = yOf(Clock.minuteOf(t.reminder)); abs(y - cy) < context.pxf(16) && x > width - rightPad - context.pxf(150) }?.let { Haptics.tap(this); onTap(it); return }
        if (selected != 0L) { Haptics.tap(this); select(0L); return }
        if (x < x0) return
        Haptics.tap(this)
        val m = (((y - topPad) / hour) * 60).toInt()
        onAdd((m / 30) * 30)
    }
}
