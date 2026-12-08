package th.ogay.tasora

import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.time.YearMonth

/**
 * v0.12 a note written after a task is done. The task title, Final scene and category are copied in,
 * so the note stays readable after the task is renamed or deleted. A repeating task gives one note per round.
 */
class Note(
    @JvmField val id: Long, @JvmField val taskId: Long, @JvmField val title: String, @JvmField val scene: String,
    @JvmField val text: String, @JvmField val category: String, @JvmField val repeat: Boolean, @JvmField val at: Long
)

/** Notes that match [q] in the title, the note or the Final scene, grouped by month, newest month first. */
object Notes {
    fun search(all: List<Note>, q: String): List<Note> {
        val s = q.trim()
        return if (s.isEmpty()) all else all.filter { it.title.contains(s, true) || it.text.contains(s, true) || it.scene.contains(s, true) }
    }

    fun byMonth(list: List<Note>): List<Pair<YearMonth, List<Note>>> =
        list.sortedByDescending { it.at }.groupBy { YearMonth.from(Clock.dayOf(it.at)) }.toList().sortedByDescending { it.first }
}

/**
 * The dark bar that rises after a top-level task is ticked. A blue line under it runs down for six seconds;
 * if nobody taps "จดผล" the bar leaves and nothing is stored.
 */
class ResultBar(private val a: Activity, private val host: FrameLayout) {
    private var bar: View? = null
    private var line: View? = null
    private var timer: ValueAnimator? = null
    private val handler = Handler(Looper.getMainLooper())
    private val hide = Runnable { dismiss(true) }

    fun show(t: Task, onWrite: (Task, Long) -> Unit) {
        dismiss(false)
        val at = System.currentTimeMillis()
        val fg = a.getColor(R.color.surface)
        val root = FrameLayout(a).apply {
            background = rounded(a.getColor(R.color.ink), a.pxf(32))
            clipToOutline = true
            elevation = a.pxf(6)
            isClickable = true
            isFocusable = true
        }
        val row = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(a.px(12), 0, a.px(10), 0) }
        row.addView(FrameLayout(a).apply {
            background = rounded(Color.argb(36, Color.red(fg), Color.green(fg), Color.blue(fg)), a.pxf(20))
            addView(a.icon(R.drawable.ic_s_note, fg, 22), FrameLayout.LayoutParams(a.px(22), a.px(22), Gravity.CENTER))
        }, lp(a.px(40), a.px(40)))
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(12), 0, a.px(10), 0) }
        col.addView(a.text(t.title + (if (t.repeat > 0) " รอบนี้" else "") + " เสร็จแล้ว", 12f, fg).apply {
            alpha = 0.72f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        col.addView(a.text("ได้อะไรจากงานนี้", 15f, fg, true).apply { maxLines = 1 })
        row.addView(col, lp(0, WRAP, 1f))
        val write = a.text("จดผล", 14f, a.getColor(R.color.ink), true).apply {
            gravity = Gravity.CENTER
            background = rounded(fg, a.pxf(20))
            setPadding(a.px(18), 0, a.px(18), 0)
            isClickable = true
            isFocusable = true
            pressable()
        }
        row.addView(write, lp(WRAP, a.px(40)))
        root.addView(row, FrameLayout.LayoutParams(MATCH, MATCH))
        val l = View(a).apply { setBackgroundColor(a.getColor(R.color.accent)); pivotX = 0f }
        root.addView(l, FrameLayout.LayoutParams(MATCH, a.px(3), Gravity.BOTTOM))
        val go = View.OnClickListener { v -> Haptics.tap(v); dismiss(true); onWrite(t, at) }
        write.setOnClickListener(go)
        root.setOnClickListener(go)
        root.contentDescription = t.title + " เสร็จแล้ว ได้อะไรจากงานนี้ แตะเพื่อจดผล"
        host.addView(root, FrameLayout.LayoutParams(MATCH, a.px(64), Gravity.BOTTOM).apply { bottomMargin = a.px(8) })
        bar = root
        line = l
        if (!Motion.reduced(a)) {
            root.translationY = a.pxf(88)
            root.animate().translationY(0f).setInterpolator(Curves.SHEET).setDuration(520).start()
            timer = ValueAnimator.ofFloat(1f, 0f).apply {
                duration = 6000
                interpolator = LinearInterpolator()
                addUpdateListener { l.scaleX = it.animatedValue as Float }
                start()
            }
        }
        root.announceForAccessibility("งานเสร็จแล้ว แตะ จดผล เพื่อบันทึกว่าได้อะไร")
        handler.postDelayed(hide, 6000)
    }

    fun dismiss(animate: Boolean) {
        handler.removeCallbacks(hide)
        timer?.cancel(); timer = null
        val b = bar ?: return
        bar = null; line = null
        if (animate && !Motion.reduced(a)) b.animate().translationY(a.pxf(88)).alpha(0f).setInterpolator(Curves.OUT).setDuration(260)
            .withEndAction { host.removeView(b) }.start()
        else host.removeView(b)
    }
}

/** The sheet that writes the note: the planned Final scene on top, the field for what really came out below. */
class ReflectSheet(private val a: Activity, private val t: Task, private val at: Long, private val onSave: (String) -> Unit) {
    fun open() {
        val panel = GlassPanel(a, "ได้อะไรจากงานนี้", t.title + "  เสร็จ " + When.short(at), R.drawable.ic_s_note)
        val field = EditText(a)
        panel.action("บันทึก") {
            val s = field.text.toString().trim()
            if (s.isEmpty()) { Haptics.reject(field); Toaster.show(a, "ยังไม่ได้จดอะไร"); return@action }
            Haptics.confirm(field)
            a.hideKeyboard()
            onSave(s)
            panel.close()
        }
        panel.body.addView(panel.label("ตั้งไว้ตอนสร้างงาน", 8))
        val card = LinearLayout(a).apply {
            gravity = Gravity.TOP
            background = rounded(a.getColor(R.color.card), a.pxf(20))
            setPadding(a.px(12), a.px(12), a.px(12), a.px(12))
        }
        card.addView(FrameLayout(a).apply {
            background = rounded(a.getColor(R.color.tinted), a.pxf(14))
            addView(a.icon(R.drawable.ic_s_frame, a.getColor(R.color.accent), 22), FrameLayout.LayoutParams(a.px(22), a.px(22), Gravity.CENTER))
        }, lp(a.px(40), a.px(40)))
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(12), 0, 0, 0) }
        col.addView(a.text("ตั้งใจไว้  Final scene", 12f, a.getColor(R.color.muted)))
        col.addView(if (t.scene.isNotBlank()) a.text(t.scene, 15f, a.getColor(R.color.ink)).apply { setLineSpacing(0f, 1.15f) }
                    else a.text("ไม่ได้ตั้งภาพปลายทางไว้", 15f, a.getColor(R.color.muted)))
        card.addView(col, lp(0, WRAP, 1f))
        panel.body.addView(card, LinearLayout.LayoutParams(MATCH, WRAP))
        val head = LinearLayout(a)
        head.addView(a.text("สิ่งที่ได้จริง", 13f, a.getColor(R.color.muted)), lp(0, WRAP, 1f))
        head.addView(a.text("1 ถึง 2 บรรทัดก็พอ", 13f, a.getColor(R.color.muted)))
        panel.body.addView(head, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(4), a.px(18), a.px(4), a.px(8)) })
        field.apply {
            textSize = 16f
            setTextColor(a.getColor(R.color.ink))
            hint = "สิ่งที่ทำได้จริง เทียบกับที่ตั้งใจไว้"
            setHintTextColor(a.getColor(R.color.muted))
            gravity = Gravity.TOP or Gravity.START
            minLines = 3
            maxLines = 6
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(300))
            background = rounded(a.getColor(R.color.card), a.pxf(20), a.px(2), a.getColor(R.color.accent))
            setPadding(a.px(16), a.px(14), a.px(16), a.px(14))
            setLineSpacing(0f, 1.15f)
        }
        panel.body.addView(field, LinearLayout.LayoutParams(MATCH, WRAP))
        panel.body.addView(info(a, "เก็บไว้ที่ ย้อนดู ในเมนูเครื่องมือ ค้นหาได้ และอยู่ในไฟล์สำรอง JSON"))
        panel.open()
        field.postDelayed({
            if (field.isAttachedToWindow) {
                field.requestFocus()
                a.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
            }
        }, 450)
    }
}

/** A tinted box with an info icon, as in the designs. */
fun info(a: Activity, s: String): View = LinearLayout(a).apply {
    background = rounded(a.getColor(R.color.tinted), a.pxf(16))
    setPadding(a.px(14), a.px(12), a.px(14), a.px(12))
    addView(a.icon(R.drawable.ic_s_info, a.getColor(R.color.accent), 18))
    addView(a.text(s, 13f, a.getColor(R.color.ink)).apply { setPadding(a.px(10), 0, 0, 0); setLineSpacing(0f, 1.15f) }, lp(0, WRAP, 1f))
    layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(12) }
}

/** "ย้อนดู": notes grouped by month. This month starts open, older months folded, with a search box. */
class HistorySheet(private val a: Activity, notes: List<Note>, private val onDelete: (Note) -> Unit) {
    private var all = notes
    private val open = HashSet<YearMonth>().apply { add(YearMonth.now()) }
    private val listBox = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private var query = ""
    private val expanded = HashSet<Long>()
    private val panel = GlassPanel(a, "ย้อนดู", notes.size.toString() + " บันทึก", R.drawable.ic_s_history)

    fun open() {
        val search = EditText(a).apply {
            hint = "ค้นหาในบันทึก"; setHintTextColor(a.getColor(R.color.muted)); setTextColor(a.getColor(R.color.ink)); textSize = 15f; setSingleLine()
            background = rounded(a.getColor(R.color.card), a.pxf(24), a.px(1), a.getColor(R.color.line)); setPadding(a.px(16), 0, a.px(16), 0)
            val d = a.getDrawable(R.drawable.ic_s_search)?.mutate(); d?.setBounds(0, 0, a.px(20), a.px(20)); setCompoundDrawablesRelative(d, null, null, null); compoundDrawablePadding = a.px(8)
            compoundDrawableTintList = android.content.res.ColorStateList.valueOf(a.getColor(R.color.muted))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, x: Int, y: Int, z: Int) = Unit
                override fun onTextChanged(s: CharSequence?, x: Int, y: Int, z: Int) = Unit
                override fun afterTextChanged(s: Editable?) { query = s?.toString().orEmpty(); paint() }
            })
        }
        if (all.isNotEmpty()) panel.body.addView(search, LinearLayout.LayoutParams(MATCH, a.px(48)).apply { topMargin = a.px(8) })
        panel.body.addView(listBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(8) })
        paint()
        panel.open()
    }

    private fun paint() {
        listBox.removeAllViews()
        val muted = a.getColor(R.color.muted)
        if (all.isEmpty()) {
            listBox.addView(LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = rounded(a.getColor(R.color.card), a.pxf(20))
                setPadding(a.px(16), a.px(22), a.px(16), a.px(22))
                addView(a.icon(R.drawable.ic_s_history, muted, 28))
                addView(a.text("ยังไม่มีบันทึก", 15f, a.getColor(R.color.ink), true).apply { gravity = Gravity.CENTER; setPadding(0, a.px(8), 0, 0) })
                addView(a.text("ติ๊กงานหลักเสร็จแล้วแตะ จดผล บันทึกจะมาอยู่ที่นี่", 13f, muted).apply { gravity = Gravity.CENTER })
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(4) })
            return
        }
        val found = Notes.search(all, query)
        if (found.isEmpty()) {
            listBox.addView(a.text("ไม่พบบันทึกที่มีคำว่า " + query.trim(), 14f, muted).apply { setPadding(a.px(6), a.px(14), a.px(6), a.px(14)) })
            return
        }
        val searching = query.isNotBlank()
        for ((month, list) in Notes.byMonth(found)) {
            val isOpen = searching || month in open
            val head = LinearLayout(a).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.px(6), 0, a.px(8), 0)
                isClickable = true; isFocusable = true
                addView(a.text(Goal.fullMonths[month.monthValue - 1] + " " + (month.year + 543), 17f, a.getColor(R.color.ink), true), lp(0, WRAP, 1f))
                addView(a.text(list.size.toString() + " บันทึก", 13f, muted).apply {
                    gravity = Gravity.CENTER; background = rounded(a.getColor(R.color.card), a.pxf(13)); setPadding(a.px(10), 0, a.px(10), 0)
                }, lp(WRAP, a.px(26)).apply { marginEnd = a.px(8) })
                addView(a.icon(R.drawable.ic_chevron, muted, 20).apply { rotation = if (isOpen) 180f else 0f })
                contentDescription = Goal.fullMonths[month.monthValue - 1] + " " + list.size + " บันทึก " + if (isOpen) "เปิดอยู่" else "พับอยู่"
                if (!searching) setOnClickListener { Haptics.fold(it); if (!open.remove(month)) open.add(month); paint() }
            }
            listBox.addView(head, LinearLayout.LayoutParams(MATCH, a.px(52)))
            if (isOpen) list.forEach { listBox.addView(entry(it), LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = a.px(8) }) }
        }
        listBox.addView(a.text("แสดงเฉพาะงานที่จดผลไว้ งานที่ข้ามไม่เข้ามาอยู่ที่นี่ แตะค้างที่บันทึกเพื่อลบ", 13f, muted).apply { setLineSpacing(0f, 1.15f) },
            LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(6), a.px(10), a.px(6), 0) })
    }

    private fun entry(n: Note): View = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(a.getColor(R.color.card), a.pxf(20))
        setPadding(a.px(16), a.px(12), a.px(16), a.px(12))
        isClickable = true; isFocusable = true
        val top = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(a.text(n.title, 15f, a.getColor(R.color.ink), true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, lp(0, WRAP, 1f))
        top.addView(a.text(Goal.day(Clock.dayOf(n.at)), 12f, a.getColor(R.color.muted)).apply { setPadding(a.px(8), 0, 0, 0) })
        addView(top)
        val body = a.text(n.text, 14f, a.getColor(R.color.ink)).apply {
            setLineSpacing(0f, 1.1f)
            if (n.id !in expanded) { maxLines = 3; ellipsize = TextUtils.TruncateAt.END }
        }
        addView(body, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(4) })
        val tags = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        if (n.category.isNotBlank()) tags.addView(a.text(n.category, 12f, a.getColor(R.color.muted)).apply { setPadding(0, 0, a.px(10), 0) })
        if (n.repeat) tags.addView(a.text("ทำซ้ำ", 12f, a.getColor(R.color.muted)).apply {
            val d = a.getDrawable(R.drawable.ic_s_repeat)?.mutate(); d?.setBounds(0, 0, a.px(13), a.px(13)); setCompoundDrawablesRelative(d, null, null, null)
            compoundDrawablePadding = a.px(4); compoundDrawableTintList = android.content.res.ColorStateList.valueOf(a.getColor(R.color.muted))
        })
        if (tags.childCount > 0) addView(tags, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(6) })
        contentDescription = n.title + " " + Goal.day(Clock.dayOf(n.at)) + " " + n.text
        setOnClickListener { Haptics.tap(it); if (!expanded.remove(n.id)) expanded.add(n.id); paint() }
        setOnLongClickListener {
            Haptics.longPress(it)
            GlassDialog.ask(a, "ลบบันทึกนี้", R.drawable.ic_s_trash, "บันทึกของ " + n.title + " วันที่ " + Goal.day(Clock.dayOf(n.at)) + " จะถูกลบ งานไม่ถูกลบ", "ลบ", danger = true) {
                all = all.filter { x -> x.id != n.id }
                onDelete(n)
                paint()
                true
            }
            true
        }
    }
}
