package th.ogay.tasora

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** v0.10: "ทำไม" (Why) and "ภาพปลายทาง" (Final scene) for a task that is not the big goal. Both optional, 200 characters each. */
object Why {
    const val MAX = 200

    fun tile(a: Activity, icon: Int, size: Int = 40): FrameLayout = FrameLayout(a).apply {
        background = rounded(a.getColor(R.color.tinted), a.pxf(if (size >= 40) 14 else 12))
        addView(a.icon(icon, a.getColor(R.color.accent), if (size >= 40) 22 else 20), FrameLayout.LayoutParams(a.px(if (size >= 40) 22 else 20), a.px(if (size >= 40) 22 else 20), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(a.px(size), a.px(size))
    }

    /** The compact card in the add/edit sheet: two rows, one line each, chevron on the right. */
    fun entryCard(a: Activity, why: String, scene: String, open: (View) -> Unit): View {
        val card = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(a.getColor(R.color.card), a.pxf(20))
            setPadding(a.px(12), 0, a.px(12), 0)
            isClickable = true
            isFocusable = true
            contentDescription = "ทำไม และภาพปลายทาง, " + (if (why.isBlank() && scene.isBlank()) "ยังไม่กรอก" else why + " " + scene)
            setOnClickListener { Haptics.tap(it); open(it) }
            pressable(0.985f)
        }
        fun row(icon: Int, name: String, en: String, value: String, ph: String): View = LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(tile(a, icon))
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(12), 0, a.px(8), 0) }
            col.addView(a.text("$name  $en", 12f, a.getColor(R.color.muted)))
            col.addView(a.text(value.ifBlank { ph }, 14f, a.getColor(if (value.isBlank()) R.color.muted else R.color.ink)).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            addView(col, lp(0, WRAP, 1f))
            addView(a.icon(R.drawable.ic_chevron, a.getColor(R.color.muted), 18).apply { rotation = -90f })
        }
        card.addView(row(R.drawable.ic_s_why, "ทำไม", "Why", why, "ช่วยให้ถึงเป้าหมายใหญ่อย่างไร"), LinearLayout.LayoutParams(MATCH, a.px(56)))
        card.addView(View(a).apply { setBackgroundColor(a.getColor(R.color.line)) }, LinearLayout.LayoutParams(MATCH, a.px(1)).apply { marginStart = a.px(52) })
        card.addView(row(R.drawable.ic_s_frame, "ภาพปลายทาง", "Final scene", scene, "ชิ้นงานอะไรวางอยู่ตรงหน้าตอนเสร็จ"), LinearLayout.LayoutParams(MATCH, a.px(56)))
        return card
    }

    /** Cards for the task page. Dashed "add" row when both are empty. */
    fun pageCards(a: Activity, why: String, scene: String, goal: Goal?, open: () -> Unit): View {
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        if (why.isBlank() && scene.isBlank()) {
            box.addView(LinearLayout(a).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.px(14), 0, a.px(14), 0)
                background = GradientDrawable().apply { cornerRadius = a.pxf(24); setStroke(a.px(1.5f), a.getColor(R.color.line), a.pxf(6), a.pxf(5)) }
                addView(tile(a, R.drawable.ic_s_why))
                val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(12), 0, a.px(8), 0) }
                col.addView(a.text("เพิ่มทำไม และภาพปลายทาง", 15f, a.getColor(R.color.ink), true))
                col.addView(a.text("ไม่บังคับ แตะเพื่อกรอก", 13f, a.getColor(R.color.muted)))
                addView(col, lp(0, WRAP, 1f))
                addView(a.icon(R.drawable.ic_add_line, a.getColor(R.color.accent), 20))
                isClickable = true
                isFocusable = true
                contentDescription = "เพิ่มทำไม และภาพปลายทาง"
                setOnClickListener { Haptics.tap(it); open() }
                pressable(0.985f)
            }, LinearLayout.LayoutParams(MATCH, a.px(72)))
            return box
        }
        fun card(icon: Int, name: String, en: String, value: String, extra: View?): View = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(a.getColor(R.color.card), a.pxf(24))
            setPadding(a.px(14), a.px(14), a.px(12), a.px(14))
            val top = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
            top.addView(tile(a, icon, 36))
            top.addView(a.text(name, 15f, a.getColor(R.color.ink), true).apply { setPadding(a.px(10), 0, a.px(6), 0) })
            top.addView(a.text(en, 12f, a.getColor(R.color.muted)), lp(0, WRAP, 1f))
            top.addView(a.icon(R.drawable.ic_s_edit, a.getColor(R.color.muted), 18))
            addView(top)
            addView(a.text(value.ifBlank { "ยังไม่กรอก" }, 15f, a.getColor(if (value.isBlank()) R.color.muted else R.color.ink)).apply { setLineSpacing(0f, 1.2f) },
                LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(2), a.px(10), 0, 0) })
            if (extra != null) addView(extra, LinearLayout.LayoutParams(MATCH, a.px(32)).apply { topMargin = a.px(10) })
            isClickable = true
            isFocusable = true
            contentDescription = "$name $value, แตะเพื่อแก้"
            setOnClickListener { Haptics.tap(it); open() }
            pressable(0.985f)
        }
        val link = if (goal != null && why.isNotBlank()) LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.px(12), 0, a.px(12), 0)
            background = rounded(a.getColor(R.color.tinted), a.pxf(16))
            addView(a.icon(R.drawable.ic_s_flag, a.getColor(R.color.accent), 15))
            addView(a.text("ช่วยเป้าหมายใหญ่  " + goal.text, 13f, a.getColor(R.color.accent), true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(a.px(8), 0, 0, 0) })
        } else null
        box.addView(card(R.drawable.ic_s_why, "ทำไม", "Why", why, link), LinearLayout.LayoutParams(MATCH, WRAP))
        box.addView(card(R.drawable.ic_s_frame, "ภาพปลายทาง", "Final scene", scene, null), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(10) })
        return box
    }
}

/** Full sheet to write both. "เสร็จ" hands the text back; nothing is saved until the caller saves. */
class WhySheet(
    private val a: Activity,
    private val taskTitle: String,
    private val why0: String,
    private val scene0: String,
    private val onDone: (String, String) -> Unit
) {
    private val goal = Goal.load(a)
    private val panel = GlassPanel(a, "ทำไม และภาพปลายทาง", "ไม่บังคับ กรอกทีหลังได้", R.drawable.ic_s_why)
    private lateinit var whyField: EditText
    private lateinit var sceneField: EditText

    fun open() {
        val ink = a.getColor(R.color.ink)
        val muted = a.getColor(R.color.muted)
        panel.action("เสร็จ") {
            hideKeyboard()
            Haptics.confirm(whyField)
            onDone(whyField.text.toString().trim(), sceneField.text.toString().trim())
            panel.close()
        }
        val head = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(a.text("งาน", 13f, muted))
        head.addView(a.text(taskTitle.ifBlank { "งานใหม่" }, 15f, ink, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(a.px(8), 0, 0, 0) })
        panel.body.addView(head, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(4), a.px(6), a.px(4), 0) })
        val g = goal
        if (g != null) {
            val bar = LinearLayout(a).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(a.getColor(R.color.tinted), a.pxf(20))
                setPadding(a.px(12), 0, a.px(12), 0)
            }
            bar.addView(FrameLayout(a).apply {
                background = rounded(a.getColor(R.color.card), a.pxf(12))
                addView(a.icon(R.drawable.ic_s_flag, a.getColor(R.color.accent), 20), FrameLayout.LayoutParams(a.px(20), a.px(20), Gravity.CENTER))
            }, lp(a.px(36), a.px(36)))
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(12), 0, a.px(8), 0) }
            col.addView(a.text("เป้าหมายใหญ่", 12f, muted))
            col.addView(a.text(g.text, 15f, ink, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            bar.addView(col, lp(0, WRAP, 1f))
            val look = g.look()
            if (look.kind != Goal.Kind.DONE) bar.addView(a.text(look.strip, 13f, a.getColor(R.color.on_accent), true).apply {
                gravity = Gravity.CENTER; setPadding(a.px(10), 0, a.px(10), 0); background = rounded(a.getColor(R.color.accent), a.pxf(14))
            }, lp(WRAP, a.px(28)))
            panel.body.addView(bar, LinearLayout.LayoutParams(MATCH, a.px(56)).apply { topMargin = a.px(10) })
        }
        whyField = field("ทำไมต้องทำงานนี้", "Why",
            if (g != null) "งานนี้ช่วยให้ถึง “" + g.text + "” อย่างไร" else "เขียนเหตุผลของงานนี้สั้น ๆ 1 ถึง 2 ประโยค",
            "เช่น บทนี้ต้องผ่านอาจารย์ก่อน จึงเริ่มบทถัดไปได้", why0)
        sceneField = field("ภาพปลายทาง", "Final scene", "ตอนงานนี้เสร็จ มีชิ้นงานแบบไหนวางอยู่ตรงหน้าคุณ",
            "เช่น ไฟล์ PDF 20 หน้า อ้างอิงครบ เปิดค้างในอีเมลพร้อมกดส่ง", scene0)
        panel.body.addView(a.text("ไม่บังคับ กด เสร็จ โดยไม่กรอกก็ได้ และกลับมาแก้ที่หน้างานทีหลังได้", 13f, muted),
            LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(4), a.px(14), a.px(4), 0) })
        panel.open()
        val first = if (why0.isBlank()) whyField else if (scene0.isBlank()) sceneField else null
        if (first != null) first.postDelayed({
            if (first.isAttachedToWindow) { first.requestFocus(); (a.getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(first, 0) }
        }, 600)
    }

    private fun field(name: String, en: String, helper: String, ph: String, value: String): EditText {
        val ink = a.getColor(R.color.ink)
        val muted = a.getColor(R.color.muted)
        val top = LinearLayout(a).apply { gravity = Gravity.BOTTOM }
        top.addView(a.text(name, 15f, ink, true), lp(0, WRAP, 1f))
        top.addView(a.text(en, 12f, muted))
        panel.body.addView(top, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(4), a.px(16), a.px(4), a.px(2)) })
        panel.body.addView(a.text(helper, 13f, muted), LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(4), 0, a.px(4), a.px(8)) })
        val frame = FrameLayout(a)
        val count = a.text("", 12f, muted)
        val edit = EditText(a).apply {
            hint = ph
            setHintTextColor(muted)
            setTextColor(ink)
            textSize = 15f
            gravity = Gravity.TOP or Gravity.START
            minHeight = a.px(112)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(Why.MAX))
            setLineSpacing(0f, 1.2f)
            setText(value)
            setPadding(a.px(16), a.px(14), a.px(16), a.px(30))
            background = rounded(a.getColor(R.color.card), a.pxf(20))
            contentDescription = name
            setOnFocusChangeListener { v, has -> v.background = rounded(a.getColor(R.color.card), a.pxf(20), a.px(if (has) 1.5f else 0f), a.getColor(R.color.accent)) }
        }
        fun paintCount() {
            val n = edit.text.length
            count.text = "$n/${Why.MAX}"
            count.setTextColor(a.getColor(if (Why.MAX - n <= 10) R.color.urgent else R.color.muted))
        }
        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, x: Int, y: Int, z: Int) = Unit
            override fun onTextChanged(s: CharSequence?, x: Int, y: Int, z: Int) = Unit
            override fun afterTextChanged(s: Editable?) { paintCount() }
        })
        paintCount()
        frame.addView(edit, FrameLayout.LayoutParams(MATCH, WRAP))
        frame.addView(count, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, a.px(14), a.px(8)) })
        panel.body.addView(frame, LinearLayout.LayoutParams(MATCH, WRAP))
        return edit
    }

    private fun hideKeyboard() {
        val f = a.currentFocus ?: return
        f.clearFocus()
        (a.getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(f.windowToken, 0)
    }
}
