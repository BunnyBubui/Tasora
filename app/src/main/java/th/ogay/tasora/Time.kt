package th.ogay.tasora

import android.app.Activity
import android.app.DatePickerDialog
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Minutes and days for v0.9 time ranges. A range lives on one calendar day, from 00:00 to 24:00. */
object Clock {
    const val MIN = 60000L
    private val zone get() = ZoneId.systemDefault()
    val weekdays = arrayOf("จันทร์", "อังคาร", "พุธ", "พฤหัสบดี", "ศุกร์", "เสาร์", "อาทิตย์")
    val shortDays = arrayOf("จ", "อ", "พ", "พฤ", "ศ", "ส", "อา")
    val dotDays = arrayOf("จ.", "อ.", "พ.", "พฤ.", "ศ.", "ส.", "อา.")

    fun dayOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    fun startOf(d: LocalDate): Long = d.atStartOfDay(zone).toInstant().toEpochMilli()
    fun at(d: LocalDate, minute: Int): Long = d.atStartOfDay(zone).plusMinutes(minute.toLong()).toInstant().toEpochMilli()
    fun minuteOf(ms: Long): Int { val z = Instant.ofEpochMilli(ms).atZone(zone); return z.hour * 60 + z.minute }
    /** End minute; 24:00 for a range that ends at the next midnight. */
    fun endMinute(start: Long, end: Long): Int = if (dayOf(end) != dayOf(start)) 1440 else minuteOf(end)
    fun hhmm(m: Int): String = String.format("%02d:%02d", m / 60, m % 60)
    fun length(min: Int): String = when {
        min < 60 -> "$min นาที"
        min % 60 == 0 -> (min / 60).toString() + " ชม."
        else -> (min / 60).toString() + " ชม. " + (min % 60) + " นาที"
    }
    fun nowMinute(): Int = minuteOf(System.currentTimeMillis())
    /** "พ. 9 ธ.ค." */
    fun dayLabel(d: LocalDate): String = dotDays[d.dayOfWeek.value - 1] + " " + Goal.day(d)

    /**
     * The task in [others] on the same day that overlaps [s]..[e] the longest, with the minutes.
     * An all-day appointment is not counted: it covers 00:00 to 24:00, so it would hide every real clash.
     */
    fun overlap(others: List<Task>, self: Long, day: LocalDate, s: Int, e: Int): Pair<Task, Int>? =
        others.filter { it.id != self && it.hasRange() && !it.allDay && dayOf(it.start) == day }
            .map { it to (minOf(e, endMinute(it.start, it.end)) - maxOf(s, minuteOf(it.start))) }
            .filter { it.second > 0 }.maxByOrNull { it.second }
}

/**
 * Glass sheet for a task's time range: day, start and end tiles; length chips; hour and minute wheels.
 * The wheels edit the tile that is selected. Changing the start keeps the length; changing the end changes it.
 * The end must be at least 15 minutes after the start, on the same day.
 */
class TimeSheet(
    private val a: Activity,
    private val title: String,
    private val priority: Int,
    day0: LocalDate,
    start0: Int,
    end0: Int,
    private val selfId: Long,
    private val others: List<Task>,
    private val canClear: Boolean,
    private val onSave: (LocalDate, Int, Int) -> Unit,
    private val onClear: () -> Unit = {},
    /** False for appointments: sleep does not block a time set by someone else. */
    private val guarded: Boolean = true
) {
    private var day = day0
    private var s = start0.coerceIn(0, 1435)
    private var e = end0.coerceIn(s + 5, 1440)
    private var editEnd = false
    private val panel = GlassPanel(a, "เวลาทำงาน", "วัน เวลาเริ่ม และเวลาสิ้นสุด", R.drawable.ic_s_clock)
    private val dayTile = LinearLayout(a)
    private val startTile = LinearLayout(a)
    private val endTile = LinearLayout(a)
    private val lengthText = a.text("", 13f, a.getColor(R.color.accent), true)
    private val chips = ArrayList<TextView>()
    private val hours = NumberPicker(a)
    private val mins = NumberPicker(a)
    private val note = a.text("", 13f, a.getColor(R.color.ink))
    private lateinit var save: TextView
    // v0.12: sleep is a hard block. The range the task already had may be kept as it is.
    private val guard = if (guarded) Protect.load(a) else Protect()
    private val day0 = day0
    private val keep = if (canClear) intArrayOf(start0, end0) else null
    private val fix = a.text("", 14f, a.getColor(R.color.on_accent), true)
    private var refused = false
    private val lengths = listOf(30, 60, 120, 180)

    fun open() {
        val ink = a.getColor(R.color.ink)
        val muted = a.getColor(R.color.muted)
        save = panel.action("บันทึก") { commit() }
        val head = LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(a.getColor(R.color.card), a.pxf(20))
            setPadding(a.px(14), 0, a.px(14), 0)
        }
        head.addView(a.text("P$priority", 12f, a.getColor(if (priority <= 1) R.color.urgent else R.color.muted), true).apply {
            gravity = Gravity.CENTER; setPadding(a.px(7), 0, a.px(7), 0)
            background = rounded(a.getColor(if (priority <= 1) R.color.urgent_soft else R.color.surface), a.pxf(10))
        }, lp(WRAP, a.px(20)))
        head.addView(a.text(title.ifBlank { "งานใหม่" }, 16f, ink, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(a.px(10), 0, 0, 0) }, lp(0, WRAP, 1f))
        panel.body.addView(head, LinearLayout.LayoutParams(MATCH, a.px(52)).apply { topMargin = a.px(6) })

        val tiles = LinearLayout(a)
        tiles.addView(dayTile, lp(0, a.px(74), 1.1f))
        tiles.addView(startTile, lp(0, a.px(74), 1f).apply { marginStart = a.px(8) })
        tiles.addView(endTile, lp(0, a.px(74), 1f).apply { marginStart = a.px(8) })
        panel.body.addView(tiles, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(12) })
        dayTile.setOnClickListener { pickDay() }
        startTile.setOnClickListener { if (editEnd) { editEnd = false; Haptics.tick(it); wheelsFromState(); paint() } }
        endTile.setOnClickListener { if (!editEnd) { editEnd = true; Haptics.tick(it); wheelsFromState(); paint() } }

        val lenRow = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        lenRow.addView(a.text("ระยะเวลา", 13f, muted), lp(0, WRAP, 1f))
        lenRow.addView(lengthText)
        panel.body.addView(lenRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(4), a.px(16), a.px(4), a.px(8)) })
        val chipRow = LinearLayout(a)
        listOf("30 นาที", "1 ชม.", "2 ชม.", "3 ชม.").forEachIndexed { i, t ->
            val c = a.text(t, 14f, ink).apply {
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setOnClickListener { setLength(lengths[i]); Haptics.tick(it) }
                pressable()
            }
            chips.add(c)
            chipRow.addView(c, lp(0, a.px(40), 1f).apply { if (i > 0) marginStart = a.px(8) })
        }
        panel.body.addView(chipRow, LinearLayout.LayoutParams(MATCH, WRAP))

        val wheels = LinearLayout(a).apply {
            gravity = Gravity.CENTER
            background = rounded(a.getColor(R.color.card), a.pxf(20))
        }
        hours.minValue = 0; hours.maxValue = 23
        hours.setFormatter { String.format("%02d", it) }
        mins.minValue = 0; mins.maxValue = 11
        mins.displayedValues = Array(12) { String.format("%02d", it * 5) }
        listOf(hours, mins).forEach { w ->
            w.descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
            w.wrapSelectorWheel = true
            if (Build.VERSION.SDK_INT >= 29) { w.textColor = ink; w.textSize = a.pxf(24); w.selectionDividerHeight = a.px(1) }
            w.setOnValueChangedListener { v, _, _ -> Haptics.tick(v); fromWheels() }
        }
        wheels.addView(hours, lp(0, a.px(180), 1f))
        wheels.addView(a.text(":", 24f, ink, true).apply { gravity = Gravity.CENTER }, lp(a.px(24), WRAP))
        wheels.addView(mins, lp(0, a.px(180), 1f))
        panel.body.addView(wheels, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(14) })

        note.setLineSpacing(0f, 1.15f)
        note.setPadding(a.px(14), a.px(12), a.px(14), a.px(12))
        panel.body.addView(note, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(12) })
        fix.apply {
            gravity = Gravity.CENTER
            background = rounded(a.getColor(R.color.accent), a.pxf(24))
            isClickable = true
            isFocusable = true
            visibility = View.GONE
            pressable()
        }
        panel.body.addView(fix, LinearLayout.LayoutParams(MATCH, a.px(48)).apply { topMargin = a.px(8) })
        if (canClear) panel.body.addView(a.text("ล้างเวลาทำ", 15f, a.getColor(R.color.urgent), true).apply {
            gravity = Gravity.CENTER
            background = rounded(a.getColor(R.color.card), a.pxf(24))
            isClickable = true
            isFocusable = true
            setOnClickListener { Haptics.confirm(it); onClear(); panel.close() }
            pressable()
        }, LinearLayout.LayoutParams(MATCH, a.px(48)).apply { topMargin = a.px(12) })
        wheelsFromState()
        paint()
        panel.open()
    }

    private fun wheelsFromState() {
        val m = if (editEnd) minOf(e, 1435) else s
        hours.value = m / 60
        mins.value = (m % 60) / 5
    }

    private fun fromWheels() {
        val m = hours.value * 60 + mins.value * 5
        if (editEnd) e = m
        else {
            val len = e - s
            s = m
            e = minOf(1440, s + len)
        }
        paint()
    }

    private fun setLength(min: Int) {
        e = minOf(1440, s + min)
        if (editEnd) wheelsFromState()
        paint()
    }

    private fun pickDay() {
        val d = DatePickerDialog(a, { _, y, m, dd -> day = LocalDate.of(y, m + 1, dd); Haptics.tick(dayTile); paint() }, day.year, day.monthValue - 1, day.dayOfMonth)
        d.show()
    }

    private fun tile(t: LinearLayout, icon: Int, name: String, big: String, sub: String?, on: Boolean) {
        t.removeAllViews()
        t.orientation = LinearLayout.VERTICAL
        t.gravity = Gravity.CENTER_VERTICAL
        t.setPadding(a.px(12), 0, a.px(8), 0)
        t.isClickable = true
        t.background = rounded(a.getColor(R.color.card), a.pxf(18), a.px(if (on) 2 else 0), a.getColor(R.color.accent))
        val top = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(a.icon(icon, a.getColor(R.color.muted), 13))
        top.addView(a.text(name, 12f, a.getColor(R.color.muted)).apply { setPadding(a.px(4), 0, 0, 0) })
        t.addView(top)
        t.addView(a.text(big, if (sub == null) 22f else 17f, a.getColor(R.color.ink), true).apply { maxLines = 1 })
        if (sub != null) t.addView(a.text(sub, 11f, a.getColor(R.color.muted)))
        t.contentDescription = name + " " + big + if (on) ", กำลังแก้" else ""
    }

    private fun paint() {
        tile(dayTile, R.drawable.ic_s_cal, "วัน", Goal.day(day), Clock.weekdays[day.dayOfWeek.value - 1], false)
        tile(startTile, R.drawable.ic_s_clock, "เริ่ม", Clock.hhmm(s), null, !editEnd)
        tile(endTile, R.drawable.ic_s_clock, "สิ้นสุด", Clock.hhmm(e), null, editEnd)
        val len = e - s
        val ok = len >= 15
        lengthText.text = if (len > 0) Clock.length(len) else ""
        chips.forEachIndexed { i, c ->
            val on = lengths[i] == len
            c.background = if (on) rounded(a.getColor(R.color.accent), a.pxf(20)) else rounded(a.getColor(R.color.card), a.pxf(20), a.px(1), a.getColor(R.color.line))
            c.setTextColor(a.getColor(if (on) R.color.on_accent else R.color.ink))
            c.typeface = if (on) MEDIUM else android.graphics.Typeface.DEFAULT
        }
        val kept = keep != null && day == day0 && s == keep[0] && e == keep[1]
        val sleep = if (ok && !kept) guard.clash(day, s, e) else 0
        if (sleep > 0 && !refused) Haptics.reject(note)
        refused = sleep > 0
        save.alpha = if (ok && sleep == 0) 1f else 0.4f
        val clash = if (ok) Clock.overlap(others, selfId, day, s, e) else null
        fix.visibility = View.GONE
        when {
            sleep > 0 -> {
                note.text = Protect.refusal(sleep) + " (" + guard.label() + ")"
                note.setTextColor(a.getColor(R.color.urgent)); note.background = rounded(a.getColor(R.color.urgent_soft), a.pxf(16)); note.visibility = View.VISIBLE
                guard.suggest(day, s, e)?.let { r ->
                    fix.text = "ย้ายเป็น " + Clock.hhmm(r[0]) + " ถึง " + Clock.hhmm(r[1])
                    fix.contentDescription = fix.text
                    fix.visibility = View.VISIBLE
                    fix.setOnClickListener { Haptics.confirm(it); s = r[0]; e = r[1]; wheelsFromState(); paint() }
                }
            }
            !ok -> {
                note.text = "เวลาสิ้นสุดต้องอยู่หลังเวลาเริ่มอย่างน้อย 15 นาที และอยู่ในวันเดียวกัน"
                note.setTextColor(a.getColor(R.color.urgent)); note.background = rounded(a.getColor(R.color.urgent_soft), a.pxf(16)); note.visibility = View.VISIBLE
            }
            clash != null -> {
                val o = clash.first
                note.text = "ซ้อนกับ " + o.title + " (" + Clock.hhmm(Clock.minuteOf(o.start)) + " ถึง " + Clock.hhmm(Clock.endMinute(o.start, o.end)) + ") นาน " + clash.second + " นาที แต่บันทึกได้ตามปกติ"
                note.setTextColor(a.getColor(R.color.ink)); note.background = rounded(a.getColor(R.color.tinted), a.pxf(16)); note.visibility = View.VISIBLE
            }
            else -> note.visibility = View.GONE
        }
    }

    private fun commit() {
        if (e - s < 15 || refused) { Haptics.reject(note); return }
        Haptics.confirm(save)
        onSave(day, s, e)
        panel.close()
    }
}
