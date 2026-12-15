package th.ogay.tasora

import android.app.Activity
import android.app.DatePickerDialog
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** One thing the person plans to do with other people. It has no coins, no deadline and never turns red. */
data class Meet(val id: Long, val text: String, val day: Long, val done: Boolean)

object People {
    const val MAX = 100
    const val NO_DAY = -1L

    fun parse(raw: String): List<Meet> {
        val arr = try { JSONArray(raw) } catch (_: Exception) { return emptyList() }
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val text = o.optString("t").trim()
            if (text.isBlank()) null else Meet(o.optLong("id"), text, o.optLong("d", NO_DAY), o.optBoolean("x"))
        }
    }

    fun toJson(list: List<Meet>): String =
        JSONArray(list.take(MAX).map { JSONObject().put("id", it.id).put("t", it.text).put("d", it.day).put("x", it.done) }).toString()

    fun load(a: Activity): List<Meet> = parse(a.getSharedPreferences("settings", 0).getString("people", "") ?: "")

    fun save(a: Activity, list: List<Meet>) { a.getSharedPreferences("settings", 0).edit().putString("people", toJson(list)).apply() }

    /** Not done first, dated ones by date and undated after them, then the done ones with the newest on top. */
    fun sorted(list: List<Meet>): List<Meet> {
        val open = list.filter { !it.done }.sortedWith(compareBy<Meet> { it.day == NO_DAY }.thenBy { it.day }.thenBy { it.id })
        val done = list.filter { it.done }.sortedByDescending { it.id }
        return open + done
    }

    fun add(list: List<Meet>, text: String, day: Long, now: Long): List<Meet> {
        val t = text.trim()
        if (t.isBlank() || list.size >= MAX) return list
        var id = now
        while (list.any { it.id == id }) id++
        return list + Meet(id, t, day, false)
    }

    /** Changes the text and date of one item. Blank text leaves it as it was. */
    fun change(list: List<Meet>, id: Long, text: String, day: Long): List<Meet> {
        val t = text.trim()
        if (t.isBlank()) return list
        return list.map { if (it.id == id) it.copy(text = t, day = day) else it }
    }

    fun toggle(list: List<Meet>, id: Long): List<Meet> = list.map { if (it.id == id) it.copy(done = !it.done) else it }

    fun remove(list: List<Meet>, id: Long): List<Meet> = list.filter { it.id != id }

    /** Takes out every item already marked as done. */
    fun clearDone(list: List<Meet>): List<Meet> = list.filter { !it.done }
}

private fun Activity.inputField(value: String, hint: String): EditText = EditText(this).apply {
    setText(value)
    this.hint = hint
    setHintTextColor(getColor(R.color.muted))
    setTextColor(getColor(R.color.ink))
    textSize = 17f
    setSingleLine()
    inputType = InputType.TYPE_CLASS_TEXT
    background = rounded(getColor(R.color.card), pxf(20))
    setPadding(px(16), 0, px(16), 0)
}

private fun Activity.scrolled(content: View): View = ScrollView(this).apply {
    isVerticalScrollBarEnabled = false
    clipToPadding = false
    setPadding(0, px(10), 0, px(16))
    addView(content, FrameLayout.LayoutParams(MATCH, WRAP))
}

private fun Activity.actionRow(label: String, color: Int, click: () -> Unit): View = text(label, 14f, color, true).apply {
    setPadding(px(6), px(10), px(6), px(10))
    isClickable = true
    setOnClickListener { Haptics.tap(it); click() }
}

/** A small pill on the left for adding something. It stays out of the way of the rows above it. */
private fun Activity.addButton(label: String, click: () -> Unit): View = text("+ " + label, 13f, getColor(R.color.accent), true).apply {
    gravity = Gravity.CENTER
    setPadding(px(14), 0, px(14), 0)
    background = rounded(getColor(R.color.tinted), pxf(18))
    isClickable = true; isFocusable = true
    setOnClickListener { Haptics.tap(it); click() }
    pressable(0.985f)
}

private fun Activity.hint(text: String): View = text(text, 13f, getColor(R.color.muted)).apply {
    setLineSpacing(0f, 1.2f); setPadding(px(4), px(2), px(4), px(8))
}

/** The "people" tab: time with other people, kept apart from work. */
class PeoplePanel(private val a: Activity) {
    private lateinit var box: LinearLayout
    private var items = People.load(a)

    fun view(): View {
        items = People.load(a)
        box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        paint()
        return a.scrolled(box)
    }

    private fun set(next: List<Meet>) { items = next; People.save(a, items); paint() }

    private fun paint() {
        box.removeAllViews()
        box.addView(a.hint("เวลาที่ใช้กับคนอื่น ไม่เกี่ยวกับงาน ไม่มีเหรียญ ไม่มีเดตไลน์ และไม่ขึ้นสีแดง"))
        People.sorted(items).forEachIndexed { i, m ->
            box.addView(row(m), LinearLayout.LayoutParams(MATCH, WRAP).apply { if (i > 0) topMargin = a.px(8) })
        }
        box.addView(a.addButton("เพิ่มเวลากับคน") { if (items.size >= People.MAX) Toaster.show(a, "เต็มแล้ว ลบรายการเก่าก่อน") else edit(null) },
            LinearLayout.LayoutParams(WRAP, a.px(36)).apply { topMargin = a.px(12) })
        if (items.any { it.done }) box.addView(a.actionRow("ล้างรายการที่ได้ใช้เวลาแล้ว", a.getColor(R.color.muted)) { confirmClear() },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = a.px(4) })
    }

    private fun confirmRemove(m: Meet) {
        GlassDialog.ask(a, "ลบรายการนี้", R.drawable.ic_s_alert, "ลบ \"" + m.text + "\" ออกจากรายการ", "ลบ", danger = true) { set(People.remove(items, m.id)); true }
    }

    private fun confirmClear() {
        val n = items.count { it.done }
        GlassDialog.ask(a, "ล้างรายการที่ทำแล้ว", R.drawable.ic_s_alert, "ลบรายการที่ติ๊กแล้ว $n รายการ", "ล้าง", danger = true) { set(People.clearDone(items)); true }
    }

    private fun row(m: Meet): View = LinearLayout(a).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(a.getColor(R.color.card), a.pxf(24))
        setPadding(a.px(14), a.px(12), a.px(16), a.px(12))
        isClickable = true; isFocusable = true
        contentDescription = m.text
        val tick = FrameLayout(a).apply {
            background = rounded(if (m.done) a.getColor(R.color.accent) else android.graphics.Color.TRANSPARENT, a.pxf(13), a.px(1.5f), if (m.done) a.getColor(R.color.accent) else a.getColor(R.color.line))
            if (m.done) addView(a.icon(R.drawable.ic_check_bold, a.getColor(R.color.on_accent), 16), FrameLayout.LayoutParams(a.px(16), a.px(16), Gravity.CENTER))
            contentDescription = if (m.done) "ได้ใช้เวลาแล้ว" else "ยังไม่ได้ใช้เวลา"
            setOnClickListener { Haptics.tap(it); set(People.toggle(items, m.id)) }
        }
        addView(tick, LinearLayout.LayoutParams(a.px(26), a.px(26)).apply { marginEnd = a.px(12) })
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(a.text(m.text, 15f, a.getColor(if (m.done) R.color.muted else R.color.ink), true).apply {
            if (m.done) paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
        })
        if (m.day != People.NO_DAY) col.addView(a.text(Clock.dayLabel(LocalDate.ofEpochDay(m.day)), 12f, a.getColor(R.color.muted)))
        addView(col, lp(0, WRAP, 1f))
        setOnClickListener { Haptics.tap(it); edit(m) }
        setOnLongClickListener { confirmRemove(m); true }
        pressable(0.985f)
    }

    private fun edit(m: Meet?) {
        var day = m?.day ?: People.NO_DAY
        val input = a.inputField(m?.text ?: "", "เช่น กินข้าวกับเพื่อน")
        val dayText = a.text("", 15f, a.getColor(R.color.accent), true).apply { setPadding(a.px(6), a.px(12), a.px(6), a.px(4)) }
        fun paintDay() { dayText.text = if (day == People.NO_DAY) "ไม่ระบุวัน แตะเพื่อเลือก" else Clock.dayLabel(LocalDate.ofEpochDay(day)) + " · แตะเพื่อเปลี่ยน" }
        paintDay()
        dayText.setOnClickListener {
            val d = if (day == People.NO_DAY) LocalDate.now() else LocalDate.ofEpochDay(day)
            DatePickerDialog(a, { _, y, mo, dd -> day = LocalDate.of(y, mo + 1, dd).toEpochDay(); paintDay() }, d.year, d.monthValue - 1, d.dayOfMonth).show()
        }
        val clear = a.text("ล้างวัน", 13f, a.getColor(R.color.muted)).apply { setPadding(a.px(6), a.px(4), a.px(6), a.px(4)); setOnClickListener { day = People.NO_DAY; paintDay() } }
        val body = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            addView(input, LinearLayout.LayoutParams(MATCH, a.px(52)))
            addView(dayText); addView(clear)
        }
        var dialog: GlassDialog? = null
        if (m != null) body.addView(a.actionRow("ลบรายการนี้", a.getColor(R.color.urgent)) { dialog?.close(); confirmRemove(m) })
        dialog = GlassDialog.ask(a, if (m == null) "เพิ่มเวลากับคน" else "แก้รายการ", R.drawable.ic_s_cal, null, "ตกลง", body = body) {
            val text = input.text.toString()
            if (text.isBlank()) { Toaster.show(a, "ใส่ชื่อก่อน"); return@ask false }
            set(if (m == null) People.add(items, text, day, System.currentTimeMillis()) else People.change(items, m.id, text, day))
            true
        }
    }
}

/** The "self" tab: the things the person likes to do for themselves. */
class SelfPanel(private val a: Activity) {
    private lateinit var box: LinearLayout

    fun view(): View {
        box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        paint()
        return a.scrolled(box)
    }

    private fun paint() {
        box.removeAllViews()
        box.addView(a.hint("เวลาของตัวเอง ไม่ต้องทำงานให้ครบก่อน ไม่มีเหรียญ ไม่มีเดตไลน์"))
        val mine = MyTime.load(a)
        mine.forEachIndexed { i, name ->
            box.addView(a.text(name, 15f, a.getColor(R.color.ink), true).apply {
                background = rounded(a.getColor(R.color.card), a.pxf(24))
                setPadding(a.px(16), a.px(14), a.px(16), a.px(14))
                isClickable = true; isFocusable = true
                contentDescription = "แก้ไข " + name
                setOnClickListener { Haptics.tap(it); editMine(i, name) }
                setOnLongClickListener { confirmRemove(i, name); true }
                pressable(0.985f)
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { if (i > 0) topMargin = a.px(8) })
        }
        if (mine.isEmpty()) box.addView(a.hint("ใส่สิ่งที่ชอบอยู่แล้ว เช่น เขียนนิยาย ฝึกแต่งหน้า ออกไปกินข้าว"))
        box.addView(a.addButton("เพิ่มเวลาของฉัน") {
            if (MyTime.load(a).size >= MyTime.MAX) Toaster.show(a, "เต็มแล้ว ลบอันเก่าก่อน") else editMine(null, "")
        }, LinearLayout.LayoutParams(WRAP, a.px(36)).apply { topMargin = a.px(12) })
    }

    private fun confirmRemove(index: Int, name: String) {
        GlassDialog.ask(a, "ลบรายการนี้", R.drawable.ic_s_alert, "ลบ \"" + name + "\" ออกจากรายการ", "ลบ", danger = true) {
            MyTime.save(a, MyTime.remove(MyTime.load(a), index))
            paint()
            true
        }
    }

    private fun editMine(index: Int?, current: String) {
        val input = a.inputField(current, "เช่น เขียนนิยาย").apply { layoutParams = LinearLayout.LayoutParams(MATCH, a.px(52)) }
        val body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        body.addView(input)
        var dialog: GlassDialog? = null
        if (index != null) body.addView(a.actionRow("ลบรายการนี้", a.getColor(R.color.urgent)) { dialog?.close(); confirmRemove(index, current) })
        dialog = GlassDialog.ask(a, if (index == null) "เพิ่มเวลาของฉัน" else "แก้เวลาของฉัน", R.drawable.ic_s_star,
            if (index == null) "ใส่สิ่งที่อยากทำเพื่อตัวเอง" else null, "ตกลง", body = body) {
            val text = input.text.toString()
            if (text.isBlank()) { Toaster.show(a, "ใส่ข้อความก่อน"); return@ask false }
            MyTime.save(a, MyTime.edit(MyTime.load(a), index, text))
            paint()
            true
        }
    }
}
