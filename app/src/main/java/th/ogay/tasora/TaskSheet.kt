package th.ogay.tasora

import android.animation.ValueAnimator
import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.max

/**
 * v0.6 add/edit sheet. It replaces the old AlertDialog form.
 * It stops at three heights: full screen, half screen and closed. Letting go picks the nearest one,
 * counting the finger's speed. Above full it resists (a third of the finger's travel).
 * Half screen shows the title, the reminder chips and the priority; the rest is one swipe up.
 * When full, the body scrolls; dragging down from the top of the body moves the sheet again.
 */
class TaskSheet(
    private val act: Activity,
    private val drop: DropMenu,
    private val task: Task?,
    parent: Long,
    private val categories: List<String>,
    private val startFull: Boolean,
    private val onSave: (Values) -> String?,
    private val onClosed: () -> Unit = {},
    initStart: Long = 0,
    initEnd: Long = 0,
    private val others: List<Task> = emptyList()
) {
    class Values(
        val title: String, val detail: String, val reminder: Long, val priority: Int,
        val category: String, val lock: Boolean, val repeat: Int, val advance: Int,
        val start: Long = 0, val end: Long = 0, val why: String = "", val scene: String = "",
        val kind: Int = Task.TASK, val allDay: Boolean = false
    )

    private enum class Snap { FULL, HALF, CLOSED }

    private val content = act.findViewById<ViewGroup>(android.R.id.content)
    private val layer = FrameLayout(act)
    private val dim = View(act)
    private val sheet = SheetFrame()
    private val grab = LinearLayout(act)
    private val handle = View(act)
    private val divider = View(act)
    private val body = ScrollView(act)
    private val form = LinearLayout(act)
    private val titleField = EditText(act)
    private val errorText = act.text("กรอกชื่องานก่อนบันทึก", 13f, act.getColor(R.color.urgent))
    private val whenText = act.text("", 13f, act.getColor(R.color.muted))
    private val chips = ArrayList<TextView>()
    private val prioName = act.text("", 13f, act.getColor(R.color.ink))
    private val hint = LinearLayout(act)
    private val detailField = EditText(act)
    private lateinit var lockSwitch: ToggleSwitch

    private var snap = Snap.CLOSED
    private var anim: ValueAnimator? = null
    private var topInset = 0
    private var navBottom = 0
    private var imeExtra = 0

    // v0.9 time range and v0.10 why / final scene (top-level tasks only).
    private var rangeStart = if (task?.hasRange() == true) task.start else if (task == null && initEnd > initStart) initStart else 0L
    private var rangeEnd = if (task?.hasRange() == true) task.end else if (task == null && initEnd > initStart) initEnd else 0L
    private var why = task?.why.orEmpty()
    private var scene = task?.scene.orEmpty()
    private val topLevel = (task?.parent ?: parent) == 0L
    private val whyBox = FrameLayout(act)
    private val rangeBox = FrameLayout(act)

    private var reminder = task?.reminder ?: if (rangeStart > 0) rangeStart else 0L
    private var whenIndex = if (rangeStart > 0 && reminder == rangeStart) 5 else if (reminder > 0) 4 else 0
    private var priority = task?.priority ?: 2
    private var category = task?.category ?: "อื่นๆ"
    private var repeatIndex = when (task?.repeat) { 1 -> 1; 7 -> 2; 365 -> 3; else -> 0 }
    private var advanceIndex = listOf(0, 15, 60, 1440).indexOf(task?.advance ?: 0).coerceAtLeast(0)
    private var lock = task?.focusLock ?: false

    private val names = listOf("P0 ด่วนที่สุด", "P1 สูง", "P2 ปกติ", "P3 ต่ำ", "P4 ภายหลัง")
    private val repeats = listOf("ไม่ทำซ้ำ", "ทุกวัน", "ทุกสัปดาห์", "ทุกปี")
    private val repeatIcons = listOf(R.drawable.ic_s_once, R.drawable.ic_s_sun, R.drawable.ic_s_cal, R.drawable.ic_s_repeat)
    private val repeatDays = listOf(0, 1, 7, 365)
    private val advances = listOf("เมื่อถึงเวลา", "ก่อน 15 นาที", "ก่อน 1 ชั่วโมง", "ก่อน 1 วัน")
    private val advanceIcons = listOf(R.drawable.ic_s_bell, R.drawable.ic_s_clock, R.drawable.ic_s_hourglass, R.drawable.ic_s_cal)
    private val parentId = parent

    // v0.11: a top-level item can be a task or an appointment. Parts that only a task has fold away.
    private var kind = task?.kind ?: Task.TASK
    private var allDay = task?.allDay ?: false
    private val canBeAppt = topLevel && (task == null || (others.none { it.parent == task.id } && others.none { it.prerequisite == task.id }))
    private val taskOnly = ArrayList<View>()
    private val apptOnly = ArrayList<View>()
    private lateinit var headingText: TextView
    private lateinit var rangeLabel: TextView
    private lateinit var hintText: TextView
    private lateinit var repValue: TextView
    private lateinit var advValue: TextView
    private lateinit var allDaySwitch: ToggleSwitch
    private val apptWhen = act.text("", 13f, act.getColor(R.color.appt), true)
    private val appt: Boolean get() = kind == Task.APPOINTMENT
    // v0.15 deadline: due time (00:00 of the day when all-day) and the chosen alerts, one bit per Deadline.names entry.
    private val deadline: Boolean get() = kind == Task.DEADLINE
    private var due = if (task?.isDeadline == true) task.reminder else 0L
    private var alerts = if (task?.isDeadline == true) task.advance else Deadline.DEFAULT
    private val deadlineOnly = ArrayList<View>()
    private val notDeadline = ArrayList<View>()
    private val dueBox = FrameLayout(act)
    private val alertChips = ArrayList<TextView>()
    private val alertNote = act.text("ไม่ได้เลือก จะไม่มีการแจ้งเตือน", 13f, act.getColor(R.color.muted))
    private lateinit var allDayRow: View
    private var kindSeg: Segmented? = null
    private fun heading(): String = when {
        deadline -> if (task != null) "แก้ไขเดตไลน์" else "เดตไลน์ใหม่"
        appt -> if (task != null) "แก้ไขนัด" else "นัดใหม่"
        task != null -> "แก้ไขงาน"
        parentId != 0L -> "งานย่อยใหม่"
        else -> "งานใหม่"
    }

    val isOpen: Boolean get() = layer.parent != null && snap != Snap.CLOSED

    private fun dp(n: Number) = act.px(n)

    fun open() {
        if (content == null) return
        build()
        content.addView(layer, FrameLayout.LayoutParams(MATCH, MATCH))
        layer.setOnApplyWindowInsetsListener { _, ins -> readInsets(ins); relayout(); ins }
        layer.requestApplyInsets()
        sheet.translationY = 100000f
        dim.alpha = 0f
        Overlays.add(act, layer, 0f) { if (drop.showing) drop.dismiss(true) else close() }
        layer.post {
            relayout()
            sheet.translationY = layer.height.toFloat()
            settle(if (startFull) Snap.FULL else Snap.HALF)
        }
    }

    /** Back closes a dropdown first, then the sheet. */
    fun back(): Boolean {
        if (!isOpen) return false
        if (drop.showing) drop.dismiss(true) else close()
        return true
    }

    fun close() {
        hideKeyboard()
        settle(Snap.CLOSED)
    }

    // ---------------------------------------------------------------- positions and motion

    private fun yOf(s: Snap): Float {
        val h = layer.height.toFloat()
        val full = (topInset + dp(12)).toFloat()
        return when (s) {
            Snap.FULL -> full
            Snap.HALF -> max(full, h - dp(560) - imeExtra)
            Snap.CLOSED -> h
        }
    }

    @Suppress("DEPRECATION")
    private fun readInsets(ins: WindowInsets) {
        if (Build.VERSION.SDK_INT >= 30) {
            topInset = ins.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top
            navBottom = ins.getInsets(WindowInsets.Type.navigationBars()).bottom
            imeExtra = max(0, ins.getInsets(WindowInsets.Type.ime()).bottom - navBottom)
        } else {
            topInset = ins.systemWindowInsetTop
            navBottom = ins.stableInsetBottom
            imeExtra = max(0, ins.systemWindowInsetBottom - navBottom)
        }
    }

    private fun relayout() {
        val h = layer.height
        if (h == 0) return
        val want = (h - yOf(Snap.FULL)).toInt()
        val p = sheet.layoutParams as FrameLayout.LayoutParams
        if (p.height != want) {
            p.height = want
            sheet.layoutParams = p
        }
        form.setPadding(dp(20), dp(12), dp(20), dp(40) + navBottom + imeExtra)
        if (anim == null && !sheet.dragging && snap != Snap.CLOSED) {
            sheet.translationY = yOf(snap)
            updateDim()
        }
    }

    private var lastDetent = -1

    private fun updateDim() {
        val h = layer.height.toFloat()
        dim.alpha = clampF((h - sheet.translationY) / dp(440), 0f, 1f)
        Overlays.setBlur(act, layer, dim.alpha)
        // A light tick each time a dragged sheet passes one of its stops.
        if (sheet.dragging) {
            val y = sheet.translationY
            val zone = Snap.values().indexOfFirst { abs(yOf(it) - y) < dp(24) }
            if (zone >= 0 && zone != lastDetent) Haptics.detent(sheet)
            lastDetent = zone
        }
    }

    private fun settle(to: Snap) {
        snap = to
        anim?.cancel()
        hint.visibility = if (to == Snap.FULL) View.GONE else View.VISIBLE
        if (to != Snap.FULL) body.scrollTo(0, 0)
        divider.alpha = if (to == Snap.FULL && body.scrollY > dp(4)) 1f else 0f
        dim.isClickable = to != Snap.CLOSED
        val from = sheet.translationY
        val target = yOf(to)
        val finish = {
            anim = null
            sheet.translationY = target
            updateDim()
            if (to == Snap.CLOSED) remove()
        }
        if (Motion.reduced(act) || layer.height == 0) {
            finish()
            return
        }
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 550
            interpolator = Curves.SHEET
            addUpdateListener {
                sheet.translationY = from + (target - from) * (it.animatedValue as Float)
                updateDim()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) { if (!cancelled) finish() }
            })
            start()
        }
    }

    private fun remove() {
        drop.dismiss(false)
        Overlays.remove(act, layer)
        if (layer.parent != null) {
            content?.removeView(layer)
            onClosed()
        }
    }

    private fun hideKeyboard() = act.hideKeyboard()

    /** The sheet itself: it decides when a vertical drag belongs to it rather than to its children. */
    private inner class SheetFrame : LinearLayout(act) {
        private val slop = ViewConfiguration.get(act).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var startY = 0f
        private var tracking = false
        private var inGrab = false
        private var vt: VelocityTracker? = null
        var dragging = false
            private set

        private fun record(e: MotionEvent) {
            val copy = MotionEvent.obtain(e)
            copy.offsetLocation(0f, translationY)
            vt?.addMovement(copy)
            copy.recycle()
        }

        private fun begin(e: MotionEvent) {
            downX = e.rawX
            downY = e.rawY
            startY = translationY
            dragging = false
            tracking = true
            inGrab = e.y < grab.bottom
            vt?.recycle()
            vt = VelocityTracker.obtain()
            record(e)
        }

        private fun shouldStart(e: MotionEvent): Boolean {
            if (dragging) return true
            val dy = e.rawY - downY
            val dx = e.rawX - downX
            if (abs(dy) <= slop || abs(dy) <= abs(dx)) return false
            val allowed = inGrab || snap != Snap.FULL || (dy > 0 && !body.canScrollVertically(-1))
            if (!allowed) {
                tracking = false
                return false
            }
            dragging = true
            // Take over from a running settle without a jump: measure from where the sheet is now.
            if (anim != null) {
                anim?.cancel()
                anim = null
            }
            startY = translationY
            downY = e.rawY
            hideKeyboard()
            if (!Motion.reduced(act)) handle.animate().scaleX(1.4f).setDuration(200).setInterpolator(Curves.EASE).start()
            return true
        }

        private fun drag(e: MotionEvent) {
            val full = yOf(Snap.FULL)
            val raw = startY + (e.rawY - downY)
            translationY = if (raw < full) full - (full - raw) / 3f else raw
            updateDim()
        }

        private fun release() {
            val t = vt
            t?.computeCurrentVelocity(1000)
            val v = t?.yVelocity ?: 0f
            val aim = translationY + v * 0.22f
            val best = Snap.values().minByOrNull { abs(yOf(it) - aim) } ?: Snap.HALF
            handle.animate().scaleX(1f).setDuration(200).setInterpolator(Curves.EASE).start()
            if (best == Snap.CLOSED) hideKeyboard()
            Haptics.fold(this)
            settle(best)
        }

        private fun reset() {
            tracking = false
            dragging = false
            vt?.recycle()
            vt = null
        }

        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    begin(e)
                    return false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!tracking) return false
                    record(e)
                    return shouldStart(e)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (!dragging) reset()
            }
            return dragging
        }

        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> begin(e)
                MotionEvent.ACTION_MOVE -> {
                    if (!tracking) return true
                    record(e)
                    if (shouldStart(e)) drag(e)
                }
                MotionEvent.ACTION_UP -> {
                    record(e)
                    if (dragging) release() else if (anim == null && snap != Snap.CLOSED && sheet.translationY != yOf(snap)) settle(snap)
                    reset()
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (dragging) release()
                    reset()
                }
            }
            return true
        }
    }

    // ---------------------------------------------------------------- building the form

    private fun label(t: String, top: Int = 18): TextView = act.text(t, 13f, act.getColor(R.color.muted)).apply {
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(4), dp(top), dp(4), dp(8)) }
    }

    private fun build() {
        val c = act
        val surface = c.getColor(R.color.surface)
        val card = c.getColor(R.color.card)
        val ink = c.getColor(R.color.ink)
        val muted = c.getColor(R.color.muted)
        val line = c.getColor(R.color.line)
        val accent = c.getColor(R.color.accent)

        dim.setBackgroundColor(c.getColor(R.color.shade))
        dim.setOnClickListener { close() }
        layer.addView(dim, FrameLayout.LayoutParams(MATCH, MATCH))
        layer.isClickable = false

        sheet.orientation = LinearLayout.VERTICAL
        // Glass, no shadow: the page behind dims and blurs instead.
        sheet.background = c.glass(28).apply {
            val r = c.pxf(28)
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
        sheet.isClickable = true
        layer.addView(sheet, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.TOP))

        // Handle and header. The save button stays visible at every height.
        grab.orientation = LinearLayout.VERTICAL
        grab.setPadding(dp(12), dp(8), dp(12), dp(6))
        handle.background = rounded(line, c.pxf(2))
        grab.addView(handle, LinearLayout.LayoutParams(dp(36), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(6) })
        val header = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(c.iconButton(R.drawable.ic_close, ink, "ปิด").apply { setOnClickListener { close() } })
        headingText = c.text(heading(), 18f, ink, true).apply {
            gravity = Gravity.CENTER
            isFocusable = true
        }
        header.addView(headingText, lp(0, WRAP, 1f))
        header.addView(c.text("บันทึก", 15f, c.getColor(R.color.on_accent), true).apply {
            gravity = Gravity.CENTER
            background = rounded(accent, c.pxf(20))
            setPadding(dp(20), 0, dp(20), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener { save() }
            pressable()
        }, lp(WRAP, dp(40)).apply { marginStart = dp(8) })
        grab.addView(header, LinearLayout.LayoutParams(MATCH, dp(48)))
        sheet.addView(grab, LinearLayout.LayoutParams(MATCH, WRAP))
        divider.setBackgroundColor(line)
        divider.alpha = 0f
        sheet.addView(divider, LinearLayout.LayoutParams(MATCH, dp(1)))

        body.isFillViewport = true
        body.overScrollMode = View.OVER_SCROLL_NEVER
        body.isVerticalScrollBarEnabled = false
        body.setOnScrollChangeListener { _, _, y, _, _ ->
            val show = snap == Snap.FULL && y > dp(4)
            if ((divider.alpha > 0.5f) != show) divider.animate().alpha(if (show) 1f else 0f).setDuration(150).start()
        }
        sheet.addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f))
        form.orientation = LinearLayout.VERTICAL
        form.setPadding(dp(20), dp(12), dp(20), dp(40))
        body.addView(form, FrameLayout.LayoutParams(MATCH, WRAP))

        // Title
        titleField.apply {
            hint = "ชื่องาน"
            setHintTextColor(muted)
            setTextColor(ink)
            textSize = 17f
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_DONE
            setText(task?.title.orEmpty())
            setPadding(dp(18), 0, dp(18), 0)
            background = rounded(card, c.pxf(20), dp(1.5f), if (task != null) accent else line)
            contentDescription = "ชื่องาน"
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    errorText.visibility = View.GONE
                    (background as GradientDrawable).setStroke(dp(1.5f), if (s.isNullOrBlank()) line else accent)
                }
            })
        }
        form.addView(titleField, LinearLayout.LayoutParams(MATCH, dp(56)))
        errorText.visibility = View.GONE
        form.addView(errorText, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(18), dp(6), 0, 0) })
        if (topLevel) form.addView(Segmented(c, listOf("งาน", "นัด", "เดตไลน์"), kind.coerceIn(0, 2), 40, 20, 15f,
            listOf("งาน ต้องลงมือทำแล้วติ๊กเมื่อเสร็จ", "นัด แค่ต้องไปให้ถึงตามเวลา", "เดตไลน์ ต้องเสร็จก่อนวันครบกำหนด"),
            pillColor = { i -> c.getColor(when (i) { 1 -> R.color.appt; 2 -> R.color.dl; else -> R.color.accent }) }) { i -> setKind(i) }.also { kindSeg = it },
            LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })

        if (topLevel) {
            val whyLabel = label("ทำไม และภาพปลายทาง", 16)
            form.addView(whyLabel)
            form.addView(whyBox, LinearLayout.LayoutParams(MATCH, WRAP))
            taskOnly.add(whyLabel); taskOnly.add(whyBox)
            paintWhy()
        }
        rangeLabel = label("เวลาทำ", 16)
        form.addView(rangeLabel)
        form.addView(rangeBox, LinearLayout.LayoutParams(MATCH, WRAP))
        notDeadline.add(rangeLabel); notDeadline.add(rangeBox)
        val dueLabel = label("ครบกำหนด", 16)
        form.addView(dueLabel)
        form.addView(dueBox, LinearLayout.LayoutParams(MATCH, WRAP))
        deadlineOnly.add(dueLabel); deadlineOnly.add(dueBox)
        allDaySwitch = ToggleSwitch(c, allDay)
        allDayRow = LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), 0, dp(16), 0)
            background = rounded(card, c.pxf(20))
            isClickable = true
            isFocusable = true
            addView(c.text("ทั้งวัน", 15f, ink), lp(0, WRAP, 1f))
            addView(allDaySwitch)
            setOnClickListener { setAllDay(!allDay); Haptics.toggle(this, allDay) }
        }
        form.addView(allDayRow, LinearLayout.LayoutParams(MATCH, dp(52)).apply { topMargin = dp(8) })
        form.addView(apptWhen, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(4), dp(10), dp(4), 0) })
        apptOnly.add(apptWhen)
        paintRange()

        // v0.15 deadline alerts: any number of chips can be on at once.
        val alertLabel = label("แจ้งเตือน")
        form.addView(alertLabel)
        val alertWrap = WrapLayout(c, dp(8))
        Deadline.names.forEachIndexed { i, t ->
            val chip = c.text(t, 14f, ink).apply {
                gravity = Gravity.CENTER
                setPadding(dp(14), 0, dp(14), 0)
                height = dp(40)
                isClickable = true
                isFocusable = true
                setOnClickListener { v -> alerts = alerts xor (1 shl i); Haptics.toggle(v, (alerts and (1 shl i)) != 0); paintAlerts() }
                pressable()
            }
            alertChips.add(chip)
            alertWrap.addView(chip, ViewGroup.LayoutParams(WRAP, dp(40)))
        }
        form.addView(alertWrap, LinearLayout.LayoutParams(MATCH, WRAP))
        form.addView(alertNote, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(4), dp(8), 0, 0) })
        deadlineOnly.add(alertLabel); deadlineOnly.add(alertWrap)
        paintDue()
        paintAlerts()

        // Reminder chips. "ไม่ตั้ง" replaces the old clear-reminder button.
        val whenLabel = label("แจ้งเตือน")
        form.addView(whenLabel)
        taskOnly.add(whenLabel)
        val wrap = WrapLayout(c, dp(8))
        listOf("ไม่ตั้ง", "อีก 1 ชม.", "เย็นนี้ 18:00", "พรุ่งนี้ 09:00", "เลือกวันเวลา", "ตอนเริ่มงาน").forEachIndexed { i, t ->
            val chip = c.text(t, 14f, ink).apply {
                gravity = Gravity.CENTER
                setPadding(dp(16), 0, dp(16), 0)
                height = dp(40)
                minWidth = 0
                isClickable = true
                isFocusable = true
                setOnClickListener { pickWhen(i) }
                pressable()
            }
            chips.add(chip)
            wrap.addView(chip, ViewGroup.LayoutParams(WRAP, dp(40)))
        }
        form.addView(wrap, LinearLayout.LayoutParams(MATCH, WRAP))
        form.addView(whenText, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(4), dp(8), 0, 0) })
        taskOnly.add(wrap); taskOnly.add(whenText)
        paintWhen()

        // Priority: segmented control with a sliding pill.
        val prioRow = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        prioRow.addView(c.text("ความสำคัญ", 13f, muted), lp(0, WRAP, 1f))
        prioRow.addView(prioName)
        form.addView(prioRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(4), dp(18), dp(4), dp(8)) })
        prioName.text = names[priority]
        val prioSeg = Segmented(c, (0..4).map { "P$it" }, priority, 40, 20, 14f, names,
            pillColor = { i -> c.getColor(if (i == 0) R.color.urgent else R.color.accent) }) { i ->
            priority = i
            prioName.text = names[i]
        }
        form.addView(prioSeg, LinearLayout.LayoutParams(MATCH, WRAP))
        taskOnly.add(prioRow); taskOnly.add(prioSeg)

        // Hint row, only below full height.
        hint.apply {
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setOnClickListener { settle(Snap.FULL) }
            addView(c.icon(R.drawable.ic_chevron, muted, 18).apply { rotation = 180f })
            hintText = c.text("", 13f, muted).apply { setPadding(dp(6), 0, 0, 0) }
            addView(hintText)
        }
        form.addView(hint, LinearLayout.LayoutParams(MATCH, dp(48)).apply { topMargin = dp(10) })

        // Detail
        form.addView(label("รายละเอียด"))
        detailField.apply {
            hint = "โน้ตเพิ่มเติม (ไม่บังคับ)"
            setHintTextColor(muted)
            setTextColor(ink)
            textSize = 15f
            gravity = Gravity.TOP or Gravity.START
            minHeight = dp(96)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setLineSpacing(0f, 1.15f)
            setText(task?.detail.orEmpty())
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = rounded(card, c.pxf(20), dp(1), line)
            contentDescription = "รายละเอียด"
        }
        form.addView(detailField, LinearLayout.LayoutParams(MATCH, WRAP))

        // Options grouped in one card, like a settings list.
        form.addView(label("ตัวเลือก"))
        val group = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(card, c.pxf(24))
            clipToOutline = true
        }
        fun rule() = View(c).apply { setBackgroundColor(line) }
        val catValue = c.text(category, 15f, muted)
        repValue = c.text(repeats[repeatIndex], 15f, muted)
        advValue = c.text(advances[advanceIndex], 15f, muted)
        fun option(name: String, value: TextView, open: (View) -> Unit): View = LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), 0, dp(14), 0)
            isClickable = true
            isFocusable = true
            addView(c.text(name, 15f, ink), lp(0, WRAP, 1f))
            value.maxLines = 1
            value.ellipsize = android.text.TextUtils.TruncateAt.END
            value.maxWidth = dp(150)
            addView(value, lp(WRAP, WRAP).apply { marginEnd = dp(8) })
            addView(c.icon(R.drawable.ic_chevron, muted, 20))
            setOnClickListener { v -> open(v) }
        }
        fun menuFrom(row: View, title: String, items: List<DropMenu.Item>, selected: Int, pick: (Int) -> Unit) {
            hideKeyboard()
            row.setBackgroundColor(c.getColor(R.color.tinted))
            drop.show(row, title, items, selected, widthDp = 232, alignRight = true,
                onClose = { row.setBackgroundColor(Color.TRANSPARENT) }, pick = pick)
        }
        val catRow = option("หมวดหมู่", catValue) { row ->
            val list = (categories + category).distinct()
            menuFrom(row, "หมวดหมู่", list.map { DropMenu.Item(it, R.drawable.ic_s_tag) } + DropMenu.Item("พิมพ์หมวดใหม่", R.drawable.ic_add_line), list.indexOf(category)) { i ->
                if (i < list.size) {
                    category = list[i]
                    catValue.text = category
                } else typeCategory { name -> category = name; catValue.text = name }
            }
        }
        group.addView(catRow, LinearLayout.LayoutParams(MATCH, dp(56)))
        // A deadline has no repeat and no single advance reminder: its alerts are the chips above.
        val repRule = rule()
        group.addView(repRule, LinearLayout.LayoutParams(MATCH, dp(1)))
        val repRow = option("ทำซ้ำ", repValue) { row ->
            val list = if (appt) repeats else repeats.take(3)
            menuFrom(row, "การทำซ้ำ", list.mapIndexed { i, name -> DropMenu.Item(name, repeatIcons[i]) }, repeatIndex) { i -> repeatIndex = i; repValue.text = repeats[i]; paintApptWhen() }
        }
        group.addView(repRow, LinearLayout.LayoutParams(MATCH, dp(56)))
        val advRule = rule()
        group.addView(advRule, LinearLayout.LayoutParams(MATCH, dp(1)))
        val advRow = option("เตือนล่วงหน้า", advValue) { row ->
            menuFrom(row, "การเตือนล่วงหน้า", advances.mapIndexed { i, name -> DropMenu.Item(name, advanceIcons[i]) }, advanceIndex) { i -> advanceIndex = i; advValue.text = advances[i]; paintApptWhen() }
        }
        group.addView(advRow, LinearLayout.LayoutParams(MATCH, dp(56)))
        notDeadline.add(repRule); notDeadline.add(repRow)
        // A task already has its own reminder buttons above, so "เตือนล่วงหน้า" is kept for appointments only.
        apptOnly.add(advRule); apptOnly.add(advRow)
        val lockRule = rule()
        group.addView(lockRule, LinearLayout.LayoutParams(MATCH, dp(1)))
        lockSwitch = ToggleSwitch(c, lock)
        val lockRow = LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), 0, dp(16), 0)
            isClickable = true
            isFocusable = true
            addView(c.text("ล็อกแอปเมื่อเริ่ม Focus", 15f, ink), lp(0, WRAP, 1f))
            addView(lockSwitch)
        }
        fun describeLock() { lockRow.contentDescription = "ล็อกแอปเมื่อเริ่ม Focus, " + if (lock) "เปิด" else "ปิด" }
        describeLock()
        lockRow.setOnClickListener {
            lock = !lock
            lockSwitch.set(lock, true)
            Haptics.toggle(lockRow, lock)
            describeLock()
        }
        group.addView(lockRow, LinearLayout.LayoutParams(MATCH, dp(60)))
        form.addView(group, LinearLayout.LayoutParams(MATCH, WRAP))
        taskOnly.add(lockRule); taskOnly.add(lockRow)
        applyKind(false)
    }

    // ---------------------------------------------------------------- v0.11 task or appointment

    private fun setKind(i: Int) {
        if (i == kind) return
        if (i == Task.APPOINTMENT && !canBeAppt) {
            Haptics.reject(titleField)
            Toaster.show(act, "งานที่มีงานย่อยหรือเป็นเงื่อนไขของงานอื่นเปลี่ยนเป็นนัดไม่ได้")
            kindSeg?.select(kind, true)
            return
        }
        // All-day means a different thing for each kind, so it starts off again.
        if (allDay) {
            allDay = false
            allDaySwitch.set(false, false)
            if (appt) { rangeStart = 0L; rangeEnd = 0L }
            if (deadline && due > 0) due = Clock.at(Clock.dayOf(due), 17 * 60)
        }
        kind = i
        hideKeyboard()
        when (kind) {
            Task.APPOINTMENT -> {
                if (rangeStart == 0L) {
                    val s = minOf(1380, (Clock.nowMinute() / 60 + 1) * 60)
                    val d = java.time.LocalDate.now()
                    rangeStart = Clock.at(d, s); rangeEnd = Clock.at(d, s + 60)
                }
                if (task == null || task.kind != Task.APPOINTMENT) { advanceIndex = 2; advValue.text = advances[advanceIndex] }
            }
            Task.DEADLINE -> {
                if (due == 0L) due = Clock.at(java.time.LocalDate.now().plusDays(1), 17 * 60)
                if (repeatIndex > 0) { repeatIndex = 0; repValue.text = repeats[0] }
            }
            else -> if (repeatIndex == 3) { repeatIndex = 0; repValue.text = repeats[0] }
        }
        applyKind(true)
    }

    private fun setAllDay(on: Boolean) {
        if (deadline) {
            allDay = on
            allDaySwitch.set(on, true)
            val d = if (due > 0) Clock.dayOf(due) else java.time.LocalDate.now().plusDays(1)
            due = if (on) Clock.startOf(d) else Clock.at(d, 17 * 60)
            paintDue()
            return
        }
        allDay = on
        allDaySwitch.set(on, true)
        val d = if (rangeStart > 0) Clock.dayOf(rangeStart) else java.time.LocalDate.now()
        if (on) { rangeStart = Clock.startOf(d); rangeEnd = Clock.startOf(d.plusDays(1)); advanceIndex = 0 }
        else {
            val s = if (d == java.time.LocalDate.now()) minOf(1380, (Clock.nowMinute() / 60 + 1) * 60) else 9 * 60
            rangeStart = Clock.at(d, s); rangeEnd = Clock.at(d, s + 60); advanceIndex = 2
        }
        advValue.text = advances[advanceIndex]
        paintRange()
        paintApptWhen()
    }

    private fun applyKind(animate: Boolean) {
        headingText.text = heading()
        rangeLabel.text = if (appt) "เวลานัด" else "เวลาทำ"
        hintText.text = when { deadline -> "ปัดขึ้นเพื่อใส่รายละเอียดและหมวดหมู่"; appt -> "ปัดขึ้นเพื่อใส่รายละเอียด หมวดหมู่ และการทำซ้ำ"; else -> "ปัดขึ้นเพื่อใส่รายละเอียด หมวดหมู่ และ Focus" }
        titleField.hint = when { deadline -> "ชื่อเดตไลน์"; appt -> "ชื่อนัด"; else -> "ชื่องาน" }
        fun show(v: View, on: Boolean) {
            if ((v.visibility == View.VISIBLE) == on) return
            if (!animate || Motion.reduced(act)) { v.visibility = if (on) View.VISIBLE else View.GONE; return }
            if (on) { v.visibility = View.VISIBLE; v.alpha = 0f; v.translationY = -act.pxf(6); v.animate().alpha(1f).translationY(0f).setInterpolator(Curves.MENU).setDuration(360).start() }
            else v.animate().alpha(0f).setDuration(140).withEndAction { v.visibility = View.GONE; v.alpha = 1f }.start()
        }
        taskOnly.forEach { show(it, kind == Task.TASK) }
        apptOnly.forEach { show(it, appt) }
        notDeadline.forEach { show(it, !deadline) }
        deadlineOnly.forEach { show(it, deadline) }
        show(allDayRow, appt || deadline)
        alertNote.visibility = if (deadline && alerts == 0) View.VISIBLE else View.GONE
        if (animate) Haptics.tick(titleField)
        paintRange()
        paintWhen()
        paintApptWhen()
    }

    private fun apptReminder(): Long = if (rangeStart <= 0) 0L else if (allDay) Clock.at(Clock.dayOf(rangeStart), 8 * 60) else rangeStart

    private fun paintApptWhen() {
        if (!appt) return
        val r = apptReminder()
        val at = r - listOf(0, 15, 60, 1440)[advanceIndex] * 60000L
        apptWhen.text = if (r <= 0) "ยังไม่มีเวลานัด" else "จะเตือน " + When.short(at) + if (repeatIndex > 0) "  " + repeats[repeatIndex] else ""
    }

    private fun typeCategory(done: (String) -> Unit) {
        val field = EditText(act).apply {
            hint = "ชื่อหมวดหมู่"
            setHintTextColor(act.getColor(R.color.muted))
            setTextColor(act.getColor(R.color.ink))
            textSize = 16f
            setSingleLine()
            setPadding(act.px(16), 0, act.px(16), 0)
            background = rounded(act.getColor(R.color.card), act.pxf(20), act.px(1), act.getColor(R.color.line))
            minHeight = act.px(52)
        }
        GlassDialog.ask(act, "หมวดหมู่ใหม่", R.drawable.ic_s_tag, null, "ใช้หมวดนี้", body = field) {
            val name = field.text.toString().trim().take(80)
            if (name.isNotEmpty()) done(name)
            name.isNotEmpty()
        }
        field.post { field.requestFocus(); (act.getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(field, 0) }
    }

    // ---------------------------------------------------------------- v0.15 deadline

    private fun paintDue() {
        val c = act
        dueBox.removeAllViews()
        val row = LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(12), 0)
            background = rounded(c.getColor(R.color.card), c.pxf(20))
            isClickable = true
            isFocusable = true
            setOnClickListener { Haptics.tap(it); chooseDue() }
            pressable(0.985f)
        }
        row.addView(FrameLayout(c).apply {
            background = rounded(c.getColor(R.color.dl_soft), c.pxf(14))
            addView(c.icon(R.drawable.ic_s_hourglass, c.getColor(R.color.dl), 22), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0) }
        if (due > 0) {
            val d = Clock.dayOf(due)
            val big = if (allDay) "ทั้งวัน" else Clock.hhmm(Clock.minuteOf(due))
            col.addView(c.text(Clock.dayLabel(d), 13f, c.getColor(R.color.muted)))
            col.addView(c.text(big, 20f, c.getColor(R.color.ink), true))
            row.addView(col, lp(0, WRAP, 1f))
            val now = System.currentTimeMillis()
            val days = Ahead.days(java.time.LocalDate.now(), d)
            row.addView(AheadUi.pill(c, Ahead.until(now, due, allDay), Ahead.strong(days), AheadTheme.deadline(c)), lp(WRAP, dp(28)))
            row.contentDescription = "ครบกำหนด " + Clock.dayLabel(d) + " " + big
        } else {
            col.addView(c.text("ยังไม่ตั้งวันครบกำหนด", 15f, c.getColor(R.color.ink), true))
            row.addView(col, lp(0, WRAP, 1f))
            row.contentDescription = "ตั้งวันครบกำหนด"
        }
        row.addView(c.icon(R.drawable.ic_chevron, c.getColor(R.color.muted), 18).apply { rotation = -90f })
        dueBox.addView(row, FrameLayout.LayoutParams(MATCH, dp(72)))
    }

    private fun chooseDue() {
        hideKeyboard()
        val d0 = if (due > 0) Clock.dayOf(due) else java.time.LocalDate.now().plusDays(1)
        DatePickerDialog(act, { _, y, m, dd ->
            val d = java.time.LocalDate.of(y, m + 1, dd)
            if (allDay) { due = Clock.startOf(d); paintDue() }
            else {
                val m0 = if (due > 0) Clock.minuteOf(due) else 17 * 60
                TimePickerDialog(act, { _, h, min -> due = Clock.at(d, h * 60 + min); paintDue() }, m0 / 60, m0 % 60, true).show()
            }
        }, d0.year, d0.monthValue - 1, d0.dayOfMonth).show()
    }

    private fun paintAlerts() {
        val c = act
        alertChips.forEachIndexed { i, chip ->
            val on = (alerts and (1 shl i)) != 0
            chip.background = if (on) rounded(c.getColor(R.color.dl_soft), c.pxf(20), dp(1.5f), c.getColor(R.color.dl))
            else rounded(c.getColor(R.color.card), c.pxf(20), dp(1), c.getColor(R.color.line))
            chip.setTextColor(c.getColor(if (on) R.color.dl_txt else R.color.ink))
            chip.typeface = if (on) MEDIUM else android.graphics.Typeface.DEFAULT
            val tick = if (on) c.getDrawable(R.drawable.ic_check)?.mutate()?.apply { setBounds(0, 0, dp(16), dp(16)); setTint(c.getColor(R.color.dl_txt)) } else null
            chip.setCompoundDrawablesRelative(tick, null, null, null)
            chip.compoundDrawablePadding = dp(6)
            chip.isSelected = on
            chip.contentDescription = Deadline.names[i] + if (on) ", เลือกอยู่" else ""
        }
        alertNote.visibility = if (deadline && alerts == 0) View.VISIBLE else View.GONE
    }

    // ---------------------------------------------------------------- why and the time range

    private fun paintWhy() {
        whyBox.removeAllViews()
        whyBox.addView(Why.entryCard(act, why, scene) {
            hideKeyboard()
            WhySheet(act, titleField.text.toString().trim(), why, scene) { w, sc -> why = w; scene = sc; paintWhy() }.open()
        }, FrameLayout.LayoutParams(MATCH, WRAP))
    }

    private fun paintRange() {
        val c = act
        rangeBox.removeAllViews()
        val row = LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(12), 0)
            background = rounded(c.getColor(R.color.card), c.pxf(20))
            isClickable = true
            isFocusable = true
            setOnClickListener { Haptics.tap(it); chooseRange() }
            pressable(0.985f)
        }
        row.addView(Why.tile(c, R.drawable.ic_s_clock))
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0) }
        if (rangeStart > 0) {
            val d = Clock.dayOf(rangeStart)
            val s = Clock.minuteOf(rangeStart)
            val e = Clock.endMinute(rangeStart, rangeEnd)
            col.addView(c.text(Clock.dayLabel(d), 13f, c.getColor(R.color.muted)))
            col.addView(c.text(if (appt && allDay) "ทั้งวัน" else Clock.hhmm(s) + " ถึง " + Clock.hhmm(e), 20f, c.getColor(R.color.ink), true))
            row.addView(col, lp(0, WRAP, 1f))
            if (!(appt && allDay)) row.addView(c.text(Clock.length(e - s), 13f, c.getColor(if (appt) R.color.appt else R.color.accent), true).apply {
                gravity = Gravity.CENTER; setPadding(dp(10), 0, dp(10), 0); background = rounded(c.getColor(if (appt) R.color.appt_soft else R.color.tinted), c.pxf(14))
            }, lp(WRAP, dp(28)))
            row.contentDescription = "เวลาทำ " + Clock.dayLabel(d) + " " + Clock.hhmm(s) + " ถึง " + Clock.hhmm(e)
        } else {
            col.addView(c.text("ยังไม่ตั้งเวลาทำ", 15f, c.getColor(R.color.ink), true))
            col.addView(c.text("แตะเพื่อเลือกวัน เวลาเริ่ม และเวลาสิ้นสุด", 12f, c.getColor(R.color.muted)))
            row.addView(col, lp(0, WRAP, 1f))
            row.contentDescription = "ตั้งเวลาทำ"
        }
        row.addView(c.icon(R.drawable.ic_chevron, c.getColor(R.color.muted), 18).apply { rotation = -90f })
        rangeBox.addView(row, FrameLayout.LayoutParams(MATCH, dp(72)))
    }

    private fun chooseRange() {
        hideKeyboard()
        if (appt && allDay) {
            val d0 = if (rangeStart > 0) Clock.dayOf(rangeStart) else java.time.LocalDate.now()
            DatePickerDialog(act, { _, y, m, dd ->
                val d = java.time.LocalDate.of(y, m + 1, dd)
                rangeStart = Clock.startOf(d); rangeEnd = Clock.startOf(d.plusDays(1))
                paintRange(); paintApptWhen()
            }, d0.year, d0.monthValue - 1, d0.dayOfMonth).show()
            return
        }
        val had = rangeStart > 0
        val day = if (had) Clock.dayOf(rangeStart) else java.time.LocalDate.now()
        val s0 = if (had) Clock.minuteOf(rangeStart) else minOf(1380, (Clock.nowMinute() / 30 + 1) * 30)
        val e0 = if (had) Clock.endMinute(rangeStart, rangeEnd) else s0 + 60
        TimeSheet(act, titleField.text.toString().trim(), priority, day, s0, e0, task?.id ?: -1L, others, had && !appt, { d, s, e ->
            val wasTied = whenIndex == 5
            rangeStart = Clock.at(d, s)
            rangeEnd = Clock.at(d, e)
            // A new range reminds at its start unless another reminder was chosen.
            if (wasTied || (!had && whenIndex == 0)) { reminder = rangeStart; whenIndex = 5 }
            paintRange()
            paintWhen()
            paintApptWhen()
        }, {
            rangeStart = 0L
            rangeEnd = 0L
            if (whenIndex == 5) { whenIndex = 0; reminder = 0L }
            paintRange()
            paintWhen()
        }, guarded = !appt).open()
    }

    // ---------------------------------------------------------------- reminder chips

    private fun eveningPassed(): Boolean = Calendar.getInstance().get(Calendar.HOUR_OF_DAY) >= 18

    private fun pickWhen(i: Int) {
        val cal = Calendar.getInstance().apply { set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        when (i) {
            0 -> { reminder = 0; whenIndex = 0 }
            1 -> { cal.add(Calendar.HOUR_OF_DAY, 1); reminder = cal.timeInMillis; whenIndex = 1 }
            2 -> {
                if (eveningPassed()) { Toaster.show(act, "เลย 18:00 ของวันนี้แล้ว"); return }
                cal.set(Calendar.HOUR_OF_DAY, 18); cal.set(Calendar.MINUTE, 0); reminder = cal.timeInMillis; whenIndex = 2
            }
            3 -> {
                cal.add(Calendar.DAY_OF_YEAR, 1); cal.set(Calendar.HOUR_OF_DAY, 9); cal.set(Calendar.MINUTE, 0)
                reminder = cal.timeInMillis; whenIndex = 3
            }
            4 -> { chooseDateTime(); return }
            5 -> { if (rangeStart == 0L) return; reminder = rangeStart; whenIndex = 5 }
        }
        paintWhen()
    }

    private fun chooseDateTime() {
        hideKeyboard()
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply { timeInMillis = if (reminder > now) reminder else now + 3600000 }
        DatePickerDialog(act, { _, y, m, d ->
            TimePickerDialog(act, { _, h, min ->
                cal.set(y, m, d, h, min, 0)
                cal.set(Calendar.MILLISECOND, 0)
                if (cal.timeInMillis <= System.currentTimeMillis()) Toaster.show(act, "เลือกเวลาในอนาคต")
                else {
                    reminder = cal.timeInMillis
                    whenIndex = 4
                    paintWhen()
                }
            }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show()
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).apply {
            datePicker.minDate = now - 1000
        }.show()
    }

    private fun paintWhen() {
        val c = act
        chips.forEachIndexed { i, chip ->
            val on = i == whenIndex
            chip.background = if (on) rounded(c.getColor(R.color.accent), c.pxf(20), dp(1), c.getColor(R.color.accent))
            else rounded(c.getColor(R.color.card), c.pxf(20), dp(1), c.getColor(R.color.line))
            chip.setTextColor(c.getColor(if (on) R.color.on_accent else R.color.ink))
            chip.typeface = if (on) MEDIUM else android.graphics.Typeface.DEFAULT
            chip.isSelected = on
            chip.alpha = if (i == 2 && eveningPassed() && !on) 0.45f else 1f
            if (i == 5) chip.visibility = if (rangeStart > 0) View.VISIBLE else View.GONE
        }
        if (whenIndex == 0 || reminder == 0L) {
            whenText.text = "ยังไม่ตั้งเวลาเตือน"
            whenText.setTextColor(c.getColor(R.color.muted))
        } else {
            whenText.text = "จะเตือน " + When.short(reminder)
            whenText.setTextColor(c.getColor(R.color.accent))
        }
    }

    // ---------------------------------------------------------------- save

    private fun save() {
        val name = titleField.text.toString().trim()
        if (name.isEmpty()) {
            errorText.visibility = View.VISIBLE
            (titleField.background as GradientDrawable).setStroke(dp(1.5f), act.getColor(R.color.urgent))
            if (!Motion.reduced(act)) {
                val d = act.pxf(6)
                android.animation.ObjectAnimator.ofFloat(titleField, "translationX", 0f, -d, d, -d, d, 0f).setDuration(360).start()
            }
            if (snap == Snap.FULL) body.smoothScrollTo(0, 0)
            return
        }
        val values = if (deadline) Values(
            name, detailField.text.toString().trim(), due, task?.priority ?: 2,
            category.ifBlank { "อื่นๆ" }.take(80), false, 0, alerts,
            0L, 0L, task?.why.orEmpty(), task?.scene.orEmpty(), Task.DEADLINE, allDay
        ) else if (appt) Values(
            name, detailField.text.toString().trim(), apptReminder(), task?.priority ?: 2,
            category.ifBlank { "อื่นๆ" }.take(80), false, repeatDays[repeatIndex], listOf(0, 15, 60, 1440)[advanceIndex],
            rangeStart, rangeEnd, task?.why.orEmpty(), task?.scene.orEmpty(), Task.APPOINTMENT, allDay
        ) else Values(
            name, detailField.text.toString().trim(), if (whenIndex == 0) 0L else reminder, priority,
            category.ifBlank { "อื่นๆ" }.take(80), lock, repeatDays[repeatIndex.coerceAtMost(2)], listOf(0, 15, 60, 1440)[advanceIndex],
            rangeStart, rangeEnd, if (topLevel) why else task?.why.orEmpty(), if (topLevel) scene else task?.scene.orEmpty()
        )
        val problem = onSave(values)
        if (problem != null) {
            Toaster.show(act, problem)
            return
        }
        close()
    }
}
