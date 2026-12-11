package th.ogay.tasora

import android.app.Activity
import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** A progress ring with an icon, or with the time written in the middle when it is large. */
class PhaseRing(c: Context, private val sizeDp: Int, strokeDp: Float) : View(c) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = c.pxf(strokeDp) }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = c.pxf(strokeDp); strokeCap = Paint.Cap.ROUND }
    private val big = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = MEDIUM; color = c.getColor(R.color.ink); textSize = c.pxf(sizeDp * 0.24f); fontFeatureSettings = "tnum" }
    private val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = c.getColor(R.color.muted); textSize = c.pxf(13) }
    private val box = RectF()
    private var pct = 0f
    private var icon: Drawable? = null
    private var time = ""
    private var caption = ""

    fun update(value: Float, color: Int, soft: Int, iconRes: Int, timeText: String = "", captionText: String = "") {
        pct = value.coerceIn(0f, 1f)
        arc.color = color
        track.color = soft
        icon = if (iconRes != 0) context.getDrawable(iconRes)?.mutate()?.apply { setTint(color) } else null
        time = timeText
        caption = captionText
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) { val s = context.px(sizeDp); setMeasuredDimension(s, s) }
    override fun onDraw(canvas: Canvas) {
        val inset = track.strokeWidth / 2f + 1f
        box.set(inset, inset, width - inset, height - inset)
        canvas.drawOval(box, track)
        if (pct > 0.002f) canvas.drawArc(box, -90f, 360f * pct, false, arc)
        val cx = width / 2f
        val cy = height / 2f
        if (time.isNotEmpty()) {
            canvas.drawText(time, cx, cy + big.textSize * 0.3f, big)
            if (caption.isNotEmpty()) canvas.drawText(caption, cx, cy + big.textSize * 0.3f + context.pxf(26), small)
        } else icon?.let {
            val s = (width * 0.42f).toInt()
            it.setBounds((cx - s / 2).toInt(), (cy - s / 2).toInt(), (cx + s / 2).toInt(), (cy + s / 2).toInt())
            it.draw(canvas)
        }
    }
}

/**
 * Focus on one task, once or in Pomodoro rounds (v0.13). Uses the OS lock state as the source of truth,
 * never a preference as proof of locking. The strip on the home page opens a sheet with the big timer.
 */
class FocusSession(private val activity: Activity, private val host: FrameLayout, private val drop: DropMenu, private val complete: (Long) -> Unit) {
    private val prefs = activity.getSharedPreferences("focus", 0)
    private val manager = activity.getSystemService(ActivityManager::class.java)
    private val policy = activity.getSystemService(DevicePolicyManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    val taskId: Long get() = prefs.getLong("id", 0)
    private val started: Long get() = prefs.getLong("started", 0)
    private val goal: Long get() = prefs.getLong("goal", 0)
    private val wantsLock: Boolean get() = prefs.getBoolean("lockRequested", mode != ActivityManager.LOCK_TASK_MODE_NONE)
    private val mode: Int get() = manager.lockTaskModeState
    val isLocked: Boolean get() = mode != ActivityManager.LOCK_TASK_MODE_NONE
    private val managed: Boolean get() = policy.isLockTaskPermitted(activity.packageName)
    private val pomo: Boolean get() = prefs.getBoolean("pomo", false)
    private val unlockBreak: Boolean get() = prefs.getBoolean("unlockBreak", true)
    private val tick = object : Runnable {
        override fun run() {
            step()
            if (taskId > 0) handler.postDelayed(this, 1000)
        }
    }

    // The strip on the home page.
    private val a = activity
    private val ring = PhaseRing(a, 48, 5f)
    private val line1 = a.text("", 12f, a.getColor(R.color.muted))
    private val lockMark = a.icon(R.drawable.ic_lock, a.getColor(R.color.muted), 12)
    private val stripTitle = a.text("", 16f, a.getColor(R.color.ink), true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val stripTime = a.text("", 22f, a.getColor(R.color.accent), true).apply { fontFeatureSettings = "tnum" }
    private val stripGo = a.text("", 14f, a.getColor(R.color.on_accent), true).apply {
        gravity = Gravity.CENTER; background = rounded(a.getColor(R.color.accent), a.pxf(20)); setPadding(a.px(18), 0, a.px(18), 0)
        isClickable = true; isFocusable = true
    }
    private val stripChev = a.icon(R.drawable.ic_chevron, a.getColor(R.color.muted), 18).apply { rotation = -90f }

    init {
        val row = LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(a.getColor(R.color.card), a.pxf(24))
            setPadding(a.px(12), a.px(12), a.px(14), a.px(12))
            minimumHeight = a.px(72)
            isClickable = true; isFocusable = true
        }
        row.addView(ring)
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(12), 0, a.px(8), 0) }
        val top = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(line1)
        top.addView(lockMark, LinearLayout.LayoutParams(a.px(12), a.px(12)).apply { marginStart = a.px(6) })
        col.addView(top)
        col.addView(stripTitle)
        row.addView(col, lp(0, WRAP, 1f))
        row.addView(stripTime)
        row.addView(stripGo, lp(WRAP, a.px(40)))
        row.addView(stripChev)
        row.setOnClickListener { Haptics.tap(it); controls() }
        stripGo.setOnClickListener { Haptics.confirm(it); nextRound() }
        stripGo.pressable()
        host.removeAllViews()
        host.addView(row, FrameLayout.LayoutParams(MATCH, WRAP))
        draw()
    }

    // ---------------------------------------------------------------- Pomodoro state

    private fun cfg() = Pomo.Cfg(prefs.getInt("pf", 25), prefs.getInt("ps", 5), prefs.getInt("pl", 15), prefs.getInt("pe", 4))
    private fun state() = Pomo.State(prefs.getInt("phase", Pomo.FOCUS), prefs.getLong("phaseStart", started), prefs.getInt("rounds", 0), prefs.getLong("focusMs", 0))
    private fun save(s: Pomo.State) {
        prefs.edit().putInt("phase", s.phase).putLong("phaseStart", s.start).putInt("rounds", s.done).putLong("focusMs", s.focusMs).apply()
    }

    /** Catches the phase up with the clock, and acts on a change: haptic, unlock for a break, the next alarm. */
    private fun step() {
        if (taskId > 0 && pomo) {
            val now = System.currentTimeMillis()
            val old = state()
            val s = Pomo.advance(old, cfg(), now)
            if (s != old) {
                save(s)
                Haptics.confirm(host)
                if (s.phase != Pomo.FOCUS && unlockBreak && isLocked) unlock()
                FocusAlarm.schedule(activity)
                built = -1
            }
            if (s.phase == Pomo.WAIT && now - s.start > Pomo.GIVE_UP) { stop("รอเริ่มรอบถัดไปนานเกิน 1 ชั่วโมง"); return }
        }
        draw()
    }

    private fun unlock() {
        try { activity.stopLockTask() } catch (_: Exception) {}
    }

    private fun nextRound() {
        if (taskId <= 0 || !pomo) return
        save(Pomo.next(Pomo.advance(state(), cfg(), System.currentTimeMillis()), System.currentTimeMillis()))
        FocusAlarm.schedule(activity)
        built = -1
        draw()
        if (wantsLock) requestLock()
    }

    private fun skipToBreak() {
        if (taskId <= 0 || !pomo) return
        save(Pomo.skip(state(), System.currentTimeMillis()))
        if (unlockBreak && isLocked) unlock()
        FocusAlarm.schedule(activity)
        built = -1
        draw()
    }

    // ---------------------------------------------------------------- the start sheet

    /** Glass sheet: the task (tap to switch), once or Pomodoro, the length or the rounds, and whether to pin the screen. */
    fun start(task: Task, choices: List<Task> = listOf(task)) {
        if (taskId > 0) { controls(); return }
        var chosen = task
        var lock = task.focusLock || prefs.getBoolean("lockLast", false)
        var usePomo = prefs.getBoolean("pomoLast", false)
        var preset = prefs.getInt("presetLast", 0).coerceIn(0, 2)
        val custom = intArrayOf(prefs.getInt("cf", 35), prefs.getInt("cs", 5), prefs.getInt("cl", 20), prefs.getInt("ce", 4))
        var breakFree = prefs.getBoolean("unlockBreakLast", true)
        val minutes = listOf(25L, 45L, 60L, 90L, 0L)
        val names = listOf("25 นาที", "45 นาที", "60 นาที", "90 นาที", "ไม่จำกัด")
        var pickIndex = 1
        val panel = GlassPanel(a, "เริ่ม Focus", "ทำงานเดียว ครั้งเดียวหรือเป็นรอบโฟกัสกับพัก", R.drawable.ic_s_focus)
        val body = panel.body
        body.addView(panel.label("งาน", 8))
        val taskTitle = a.text(task.title, 15f, a.getColor(R.color.ink)).apply { maxLines = 2 }
        val taskRow = LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.px(14), 0, a.px(14), 0)
            background = rounded(a.getColor(R.color.card), a.pxf(20))
            minimumHeight = a.px(56)
            isClickable = true
            isFocusable = true
            addView(CheckDot(a, 24))
            addView(taskTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = a.px(10) })
            if (choices.size > 1) addView(a.icon(R.drawable.ic_chevron, a.getColor(R.color.muted), 20))
        }
        if (choices.size > 1) taskRow.setOnClickListener { v ->
            drop.show(v, "เลือกงานโฟกัส", choices.map { DropMenu.Item(it.title, R.drawable.ic_s_focus) }, choices.indexOfFirst { it.id == chosen.id }) { i ->
                chosen = choices[i]
                taskTitle.text = chosen.title
            }
        }
        taskRow.pressable(0.985f)
        body.addView(taskRow, LinearLayout.LayoutParams(MATCH, WRAP))

        val start = a.text("", 16f, a.getColor(R.color.on_accent), true)
        val once = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val rounds = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val summary = LinearLayout(a)
        val customBox = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; background = rounded(a.getColor(R.color.card), a.pxf(20)) }
        val setNote = a.text("", 13f, a.getColor(R.color.ink))
        val breakRow = LinearLayout(a)
        lateinit var breakSwitch: ToggleSwitch

        fun current(): Pomo.Cfg = if (preset < 2) Pomo.presets[preset] else Pomo.Cfg(custom[0], custom[1], custom[2], custom[3])
        val presetChips = ArrayList<TextView>()
        val chipViews = ArrayList<TextView>()
        fun chipStyle(chip: TextView, on: Boolean) {
            chip.background = if (on) rounded(a.getColor(R.color.accent), a.pxf(20)) else rounded(a.getColor(R.color.card), a.pxf(20), a.px(1), a.getColor(R.color.line))
            chip.setTextColor(a.getColor(if (on) R.color.on_accent else R.color.ink))
            chip.isSelected = on
        }
        lateinit var paint: () -> Unit
        fun paintSummary() {
            val c = current()
            summary.removeAllViews()
            fun col(n: String, v: Int, first: Boolean) {
                if (!first) summary.addView(View(a).apply { setBackgroundColor(a.getColor(R.color.line)) }, LinearLayout.LayoutParams(a.px(1), MATCH).apply { setMargins(0, a.px(6), 0, a.px(6)) })
                summary.addView(LinearLayout(a).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    addView(a.text(n, 12f, a.getColor(R.color.muted)))
                    addView(a.text(v.toString() + " นาที", 20f, a.getColor(R.color.ink), true))
                }, lp(0, WRAP, 1f))
            }
            col("โฟกัส", c.focus, true); col("พักสั้น", c.short, false); col("พักยาว", c.long, false)
            val set = c.focus * c.every + c.short * (c.every - 1)
            setNote.text = "1 ชุด คือ " + c.every + " รอบโฟกัสกับพักสั้น " + (c.every - 1) + " ครั้ง ใช้ " + Clock.length(set) + " แล้วพักยาว " + c.long + " นาที"
        }
        fun paintCustom() {
            customBox.removeAllViews()
            val rows = listOf(Triple("โฟกัส  นาที", listOf(15, 25, 35, 50), 0), Triple("พักสั้น  นาที", listOf(3, 5, 10), 1),
                Triple("พักยาว  นาที", listOf(15, 20, 30), 2), Triple("พักยาวทุก", listOf(3, 4), 3))
            rows.forEachIndexed { r, (name, opts, idx) ->
                val row = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(a.px(16), 0, a.px(12), 0) }
                row.addView(a.text(name, 14f, a.getColor(R.color.ink)), lp(0, WRAP, 1f))
                opts.forEach { o ->
                    val on = custom[idx] == o
                    row.addView(a.text(if (idx == 3) "$o รอบ" else o.toString(), 14f, a.getColor(if (on) R.color.on_accent else R.color.ink), on).apply {
                        gravity = Gravity.CENTER
                        background = rounded(a.getColor(if (on) R.color.accent else R.color.surface), a.pxf(18))
                        setPadding(a.px(10), 0, a.px(10), 0); minWidth = a.px(44)
                        isClickable = true; isFocusable = true
                        setOnClickListener { Haptics.tick(it); custom[idx] = o; paintCustom(); paintSummary() }
                        pressable()
                    }, lp(WRAP, a.px(36)).apply { marginStart = a.px(6) })
                }
                customBox.addView(row, LinearLayout.LayoutParams(MATCH, a.px(52)))
                if (r < rows.size - 1) customBox.addView(View(a).apply { setBackgroundColor(a.getColor(R.color.line)) }, LinearLayout.LayoutParams(MATCH, a.px(1)))
            }
        }
        paint = {
            once.visibility = if (usePomo) View.GONE else View.VISIBLE
            rounds.visibility = if (usePomo) View.VISIBLE else View.GONE
            chipViews.forEachIndexed { i, chip -> chipStyle(chip, i == pickIndex) }
            presetChips.forEachIndexed { i, chip -> chipStyle(chip, i == preset) }
            summary.visibility = if (preset < 2) View.VISIBLE else View.GONE
            customBox.visibility = if (preset == 2) View.VISIBLE else View.GONE
            breakRow.visibility = if (usePomo && lock) View.VISIBLE else View.GONE
            start.text = when { usePomo -> "เริ่มรอบ 1"; minutes[pickIndex] > 0 -> "เริ่ม " + names[pickIndex]; else -> "เริ่มจับเวลา" }
            paintSummary()
        }

        body.addView(panel.label("แบบจับเวลา"))
        body.addView(Segmented(a, listOf("ครั้งเดียว", "Pomodoro"), if (usePomo) 1 else 0, 40, 20, 14f,
            listOf("ครั้งเดียว ทำจนครบเวลา", "Pomodoro โฟกัสเป็นรอบสลับกับพัก")) { i -> Haptics.tick(body); usePomo = i == 1; paint() })

        once.addView(panel.label("ระยะเวลา"))
        val chips = WrapLayout(a, a.px(8))
        names.forEachIndexed { i, n ->
            val chip = a.text(n, 14f, a.getColor(R.color.ink)).apply {
                gravity = Gravity.CENTER; height = a.px(40); setPadding(a.px(16), 0, a.px(16), 0)
                isClickable = true; isFocusable = true
                setOnClickListener { pickIndex = i; paint() }
                pressable()
            }
            chipViews.add(chip)
            chips.addView(chip, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, a.px(40)))
        }
        once.addView(chips)
        body.addView(once)

        rounds.addView(panel.label("รูปแบบ"))
        val pchips = WrapLayout(a, a.px(8))
        listOf("คลาสสิก 25 / 5", "ยาว 50 / 10", "กำหนดเอง").forEachIndexed { i, n ->
            val chip = a.text(n, 14f, a.getColor(R.color.ink)).apply {
                gravity = Gravity.CENTER; height = a.px(40); setPadding(a.px(16), 0, a.px(16), 0)
                isClickable = true; isFocusable = true
                setOnClickListener { Haptics.tick(it); preset = i; paint() }
                pressable()
            }
            presetChips.add(chip)
            pchips.addView(chip, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, a.px(40)))
        }
        rounds.addView(pchips)
        summary.apply { background = rounded(a.getColor(R.color.card), a.pxf(20)); setPadding(a.px(8), a.px(12), a.px(8), a.px(12)) }
        rounds.addView(summary, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(12) })
        rounds.addView(customBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(12) })
        paintCustom()
        rounds.addView(setNote.apply { setTextColor(a.getColor(R.color.muted)); textSize = 12f; setLineSpacing(0f, 1.15f) },
            LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(4), a.px(8), a.px(4), 0) })
        body.addView(rounds)

        body.addView(panel.label("การล็อก"))
        body.addView(Segmented(a, listOf("ไม่ล็อก", if (managed) "ล็อกเต็มรูปแบบ" else "ปักหมุดหน้าจอ"), if (lock) 1 else 0, 40, 20, 14f) { i -> lock = i == 1; paint() })
        breakSwitch = ToggleSwitch(a, breakFree)
        breakRow.apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(a.getColor(R.color.card), a.pxf(20))
            setPadding(a.px(16), a.px(10), a.px(16), a.px(10))
            isClickable = true; isFocusable = true
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            col.addView(a.text("ปลดล็อกตอนพัก", 15f, a.getColor(R.color.ink), true))
            col.addView(a.text("เริ่มรอบถัดไป ระบบจะถามปักหมุดอีกครั้ง", 12f, a.getColor(R.color.muted)))
            addView(col, lp(0, WRAP, 1f))
            addView(breakSwitch)
            setOnClickListener { breakFree = !breakFree; breakSwitch.set(breakFree, true); Haptics.toggle(this, breakFree) }
        }
        body.addView(breakRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(10) })
        val info = LinearLayout(a).apply { setPadding(a.px(4), a.px(10), a.px(4), 0) }
        info.addView(a.icon(R.drawable.ic_s_info, a.getColor(R.color.muted), 16))
        info.addView(a.text(if (managed) "อุปกรณ์นี้ได้รับอนุญาตจากผู้ดูแลระบบให้ล็อกเต็มรูปแบบ" else "ปักหมุดหน้าจอทำให้ออกจาก Tasora ไม่ได้จนกว่าจะหยุด ต้องเปิดก่อนที่ ตั้งค่า > ความปลอดภัย > ปักหมุดหน้าจอ ถ้ายังไม่ได้เปิด แอปจะบอกตามจริงว่ายังไม่ล็อก",
            12f, a.getColor(R.color.muted)).apply { setPadding(a.px(8), 0, 0, 0); setLineSpacing(0f, 1.15f) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(info)
        val go = LinearLayout(a).apply {
            gravity = Gravity.CENTER
            background = rounded(a.getColor(R.color.accent), a.pxf(28))
            isClickable = true
            isFocusable = true
            addView(a.icon(R.drawable.ic_s_play, a.getColor(R.color.on_accent), 20))
            addView(start, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = a.px(10) })
            setOnClickListener {
                panel.close()
                prefs.edit().putBoolean("pomoLast", usePomo).putInt("presetLast", preset).putBoolean("unlockBreakLast", breakFree)
                    .putInt("cf", custom[0]).putInt("cs", custom[1]).putInt("cl", custom[2]).putInt("ce", custom[3]).apply()
                begin(chosen, if (usePomo) 0L else minutes[pickIndex], lock, if (usePomo) current() else null, breakFree)
            }
            pressable()
        }
        body.addView(go, LinearLayout.LayoutParams(MATCH, a.px(56)).apply { topMargin = a.px(20) })
        paint()
        panel.open()
    }

    private fun begin(task: Task, minutes: Long, lock: Boolean, rounds: Pomo.Cfg?, breakFree: Boolean) {
        if (taskId > 0) return
        val now = System.currentTimeMillis()
        val e = prefs.edit().putLong("id", task.id).putLong("started", now)
            .putLong("goal", minutes * 60000L).putString("title", task.title)
            .putBoolean("lockRequested", lock).putBoolean("lockLast", lock)
            .putBoolean("pomo", rounds != null).remove("notified")
        if (rounds != null) e.putInt("pf", rounds.focus).putInt("ps", rounds.short).putInt("pl", rounds.long).putInt("pe", rounds.every)
            .putInt("phase", Pomo.FOCUS).putLong("phaseStart", now).putInt("rounds", 0).putLong("focusMs", 0L).putBoolean("unlockBreak", breakFree)
        e.apply()
        if ((rounds != null || (!lock && minutes > 0)) && android.os.Build.VERSION.SDK_INT >= 33 &&
            activity.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 2)
        }
        built = -1
        FocusAlarm.schedule(activity)
        resume()
        if (lock) requestLock()
    }

    private fun requestLock() {
        if (taskId <= 0 || !wantsLock || mode != ActivityManager.LOCK_TASK_MODE_NONE) return
        try {
            activity.startLockTask()
        } catch (_: Exception) {
            Toaster.show(activity, "ระบบไม่อนุญาตให้ล็อก ลองอีกครั้งจาก Focus")
            return
        }
        draw()
        handler.postDelayed({ checkPinned(0) }, 1500)
    }

    /**
     * startLockTask() fails silently when the phone has screen pinning switched off. If the phone
     * neither locked nor put its own question on screen, say so and offer the settings page.
     */
    private fun checkPinned(tries: Int) {
        if (taskId <= 0 || !wantsLock || mode != ActivityManager.LOCK_TASK_MODE_NONE || activity.isDestroyed) return
        if (pomo && state().phase != Pomo.FOCUS) return
        if (!activity.hasWindowFocus()) {
            if (tries < 8) handler.postDelayed({ checkPinned(tries + 1) }, 1500)
            return
        }
        GlassDialog.ask(activity, "เครื่องยังไม่ปักหมุดหน้าจอ", R.drawable.ic_lock,
            "ปกติระบบจะถามก่อนปักหมุด ถ้าไม่มีอะไรถามขึ้นมา แปลว่าเครื่องปิดการปักหมุดหน้าจอไว้ เปิดได้ที่ ตั้งค่า > ความปลอดภัย > ปักหมุดหน้าจอ แล้วกลับมากด \"ล็อกอีกครั้ง\" ในแผ่น Focus",
            "เปิดการตั้งค่า", cancel = "ไว้ทีหลัง") {
            try { activity.startActivity(android.content.Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)) }
            catch (_: Exception) { try { activity.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) } catch (_: Exception) {} }
            true
        }
    }

    // ---------------------------------------------------------------- the running sheet

    private var sheet: GlassPanel? = null
    private var built = -1
    private lateinit var bigRing: PhaseRing
    private lateinit var phasePill: TextView
    private lateinit var subText: TextView
    private lateinit var bar: LinearLayout
    private lateinit var barCaption: TextView
    private lateinit var lockPill: TextView
    private lateinit var acts: LinearLayout

    /** Opens the sheet with the big timer and the buttons for this moment. */
    fun controls() {
        if (taskId <= 0 || sheet != null) return
        val panel = GlassPanel(a, prefs.getString("title", "").orEmpty(), if (pomo) "Pomodoro" else "Focus ครั้งเดียว", R.drawable.ic_s_focus) { sheet = null }
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        phasePill = a.text("", 14f, a.getColor(R.color.accent), true).apply { gravity = Gravity.CENTER; setPadding(a.px(14), 0, a.px(14), 0) }
        col.addView(phasePill, LinearLayout.LayoutParams(WRAP, a.px(32)).apply { topMargin = a.px(4) })
        bigRing = PhaseRing(a, 224, 14f)
        col.addView(bigRing, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = a.px(14) })
        subText = a.text("", 13f, a.getColor(R.color.muted)).apply { gravity = Gravity.CENTER }
        col.addView(subText, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(14) })
        bar = LinearLayout(a)
        col.addView(bar, LinearLayout.LayoutParams(MATCH, a.px(6)).apply { setMargins(a.px(28), a.px(16), a.px(28), 0) })
        barCaption = a.text("", 13f, a.getColor(R.color.muted)).apply { gravity = Gravity.CENTER }
        col.addView(barCaption, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(8) })
        lockPill = a.text("", 13f, a.getColor(R.color.muted), true).apply { gravity = Gravity.CENTER; setPadding(a.px(14), 0, a.px(14), 0); compoundDrawablePadding = a.px(6) }
        col.addView(lockPill, LinearLayout.LayoutParams(WRAP, a.px(32)).apply { topMargin = a.px(12) })
        acts = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(acts, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(22) })
        panel.body.addView(col, LinearLayout.LayoutParams(MATCH, WRAP))
        sheet = panel
        built = -1
        draw()
        panel.open()
    }

    private fun primary(text: String, icon: Int, go: () -> Unit) = LinearLayout(a).apply {
        gravity = Gravity.CENTER
        background = rounded(a.getColor(R.color.accent), a.pxf(28))
        isClickable = true; isFocusable = true
        addView(a.icon(icon, a.getColor(R.color.on_accent), 20))
        addView(a.text(text, 16f, a.getColor(R.color.on_accent), true).apply { setPadding(a.px(10), 0, 0, 0) })
        setOnClickListener { Haptics.confirm(it); go() }
        pressable()
    }

    private fun ghost(text: String, icon: Int, danger: Boolean, go: () -> Unit) = LinearLayout(a).apply {
        val col = a.getColor(if (danger) R.color.urgent else R.color.ink)
        gravity = Gravity.CENTER
        background = rounded(a.getColor(R.color.card), a.pxf(24))
        isClickable = true; isFocusable = true
        addView(a.icon(icon, col, 20))
        addView(a.text(text, 15f, col, true).apply { setPadding(a.px(8), 0, 0, 0) })
        setOnClickListener { Haptics.tap(it); go() }
        pressable()
    }

    private fun askStop() {
        val s = if (pomo) state() else null
        val msg = if (s != null && s.phase == Pomo.FOCUS) "ปลดล็อกทันที โดยไม่เปลี่ยนสถานะงาน รอบที่ทำอยู่ไม่นับเป็นรอบที่เสร็จ แต่เวลาที่ทำไปจะถูกบันทึกในประวัติ"
                  else "ปลดล็อกทันที โดยไม่เปลี่ยนสถานะงาน เวลาที่ทำไปจะถูกบันทึกในประวัติ"
        GlassDialog.ask(activity, "หยุด Focus", R.drawable.ic_s_stop, msg, "หยุด", danger = true, cancel = "ทำต่อ") { stop("หยุดโดยผู้ใช้"); sheet?.close(); true }
    }

    private fun paintActions(key: Int, s: Pomo.State?, relock: Boolean) {
        if (built == key) return
        built = key
        acts.removeAllViews()
        fun row(vararg v: View) {
            val r = LinearLayout(a)
            v.forEachIndexed { i, x -> r.addView(x, lp(0, a.px(48), 1f).apply { if (i > 0) marginStart = a.px(10) }) }
            acts.addView(r, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(10) })
        }
        val finish: () -> Unit = { complete(taskId); sheet?.close() }
        val pos = if (s != null) Pomo.position(s, cfg()) else 0
        when {
            s == null -> {
                acts.addView(primary("ทำงานเสร็จสิ้น", R.drawable.ic_check_bold, finish), LinearLayout.LayoutParams(MATCH, a.px(56)))
                row(ghost("หยุด Focus", R.drawable.ic_s_stop, true) { askStop() })
            }
            s.phase == Pomo.FOCUS -> {
                acts.addView(primary("ทำงานเสร็จสิ้น", R.drawable.ic_check_bold, finish), LinearLayout.LayoutParams(MATCH, a.px(56)))
                row(ghost("ข้ามไปพัก", R.drawable.ic_s_skip, false) { skipToBreak() }, ghost("หยุด Focus", R.drawable.ic_s_stop, true) { askStop() })
            }
            s.phase == Pomo.WAIT -> {
                acts.addView(primary("เริ่มรอบ $pos", R.drawable.ic_s_play) { nextRound() }, LinearLayout.LayoutParams(MATCH, a.px(56)))
                row(ghost("จบตรงนี้", R.drawable.ic_s_stop, true) { stop("จบหลังพัก"); sheet?.close() })
            }
            else -> {
                acts.addView(primary("เริ่มรอบ $pos เลย", R.drawable.ic_s_play) { nextRound() }, LinearLayout.LayoutParams(MATCH, a.px(56)))
                row(ghost("ทำงานเสร็จสิ้น", R.drawable.ic_check_bold, false, finish), ghost("หยุด Focus", R.drawable.ic_s_stop, true) { askStop() })
            }
        }
        if (relock) row(ghost("ล็อกอีกครั้ง", R.drawable.ic_lock, false) { requestLock() })
    }

    // ---------------------------------------------------------------- stop and history

    fun stop(reason: String) {
        if (taskId <= 0) return
        if (mode != ActivityManager.LOCK_TASK_MODE_NONE) {
            try { activity.stopLockTask() } catch (_: Exception) {
                Toaster.show(activity, "ปลดล็อกไม่สำเร็จ ลองหยุดอีกครั้งหรือใช้ทางออกของระบบ")
                return
            }
        }
        if (mode != ActivityManager.LOCK_TASK_MODE_NONE) {
            Toaster.show(activity, "ระบบยังล็อกอยู่ ลองหยุดอีกครั้ง")
            return
        }
        val now = System.currentTimeMillis()
        val history = try { JSONArray(prefs.getString("history", "[]")) } catch (_: Exception) { JSONArray() }
        val out = JSONArray()
        val entry = JSONObject().put("title", prefs.getString("title", "")).put("start", started).put("reason", reason)
        if (pomo) {
            val s = Pomo.advance(state(), cfg(), now)
            entry.put("duration", Pomo.focusNow(s, now)).put("pomo", true).put("rounds", s.done).put("every", cfg().every)
        } else entry.put("duration", (now - started).coerceAtLeast(0))
        out.put(entry)
        for (i in 0 until minOf(99, history.length())) out.put(history.get(i))
        prefs.edit().remove("id").remove("started").remove("goal").remove("title").remove("lockRequested")
            .remove("pomo").remove("phase").remove("phaseStart").remove("rounds").remove("focusMs").remove("notified")
            .putString("history", out.toString()).apply()
        FocusAlarm.cancel(activity)
        pause()
        draw()
    }

    fun refresh() = draw()

    private fun clock(ms: Long): String {
        val t = ms / 1000
        return if (t >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", t / 3600, t / 60 % 60, t % 60) else String.format(Locale.ROOT, "%02d:%02d", t / 60, t % 60)
    }

    private fun draw() {
        host.visibility = if (taskId > 0) View.VISIBLE else View.GONE
        if (taskId <= 0) { sheet?.close(); return }
        val now = System.currentTimeMillis()
        val title = prefs.getString("title", "").orEmpty()
        val accent = a.getColor(R.color.accent); val tinted = a.getColor(R.color.tinted)
        val brk = a.getColor(R.color.brk); val brkSoft = a.getColor(R.color.brk_soft)
        val locked = isLocked
        val relock = wantsLock && !locked
        stripTitle.text = title
        lockMark.visibility = if (locked) View.VISIBLE else View.GONE
        var pct: Float
        var color = accent; var soft = tinted; var icon = R.drawable.ic_s_focus
        var timeText: String
        var caption: String
        var sub: String
        var pill: String
        var waiting = false
        val s = if (pomo) Pomo.advance(state(), cfg(), now) else null
        if (s != null) {
            val c = cfg()
            val left = Pomo.remaining(s, c, now)
            val len = c.len(s.phase)
            pct = if (s.phase == Pomo.WAIT) 1f else 1f - left.toFloat() / maxOf(1L, len)
            if (s.phase != Pomo.FOCUS) { color = brk; soft = brkSoft; icon = if (s.phase == Pomo.WAIT) R.drawable.ic_s_play else R.drawable.ic_s_cup }
            pill = Pomo.label(s, c)
            waiting = s.phase == Pomo.WAIT
            timeText = if (waiting) "พักครบ" else clock(left)
            caption = if (waiting) "รอมา " + Clock.length(((now - s.start) / 60000).toInt()) else "จาก " + (len / 60000) + " นาที  " + (if (s.phase == Pomo.FOCUS) "ครบ " else "พักจบ ") + Clock.hhmm(Clock.minuteOf(Pomo.boundary(s, c)))
            sub = when (s.phase) {
                Pomo.FOCUS -> "รอบนี้เริ่ม " + Clock.hhmm(Clock.minuteOf(s.start))
                Pomo.WAIT -> "นาฬิกายังไม่เดินจนกว่าจะแตะ เริ่มรอบ " + Pomo.position(s, c)
                else -> "ลุกเดิน ดื่มน้ำ พักสายตาจากหน้าจอ"
            }
            line1.text = pill
            stripTime.text = if (waiting) "" else clock(left)
            stripGo.text = "เริ่มรอบ " + Pomo.position(s, c)
        } else {
            val elapsed = (now - started).coerceAtLeast(0)
            val remain = (goal - elapsed).coerceAtLeast(0)
            pct = if (goal > 0) elapsed.toFloat() / goal else 0f
            timeText = clock(if (goal > 0) remain else elapsed)
            caption = if (goal > 0) (if (remain == 0L) "ครบเวลาแล้ว" else "จาก " + (goal / 60000) + " นาที") else "จับเวลา ไม่จำกัด"
            sub = "เริ่ม " + Clock.hhmm(Clock.minuteOf(started))
            pill = if (goal > 0) "ครั้งเดียว " + (goal / 60000) + " นาที" else "ครั้งเดียว ไม่จำกัด"
            line1.text = pill + if (goal > 0 && remain == 0L) "  ครบเวลาแล้ว" else ""
            stripTime.text = timeText
        }
        ring.update(pct, color, soft, icon)
        stripTime.setTextColor(color)
        stripTime.visibility = if (waiting) View.GONE else View.VISIBLE
        stripChev.visibility = if (waiting) View.GONE else View.VISIBLE
        stripGo.visibility = if (waiting) View.VISIBLE else View.GONE
        host.getChildAt(0)?.contentDescription = "ควบคุม Focus " + line1.text + " " + title + " " + stripTime.text

        if (sheet == null) return
        phasePill.text = pill
        phasePill.setTextColor(color)
        phasePill.background = rounded(soft, a.pxf(16))
        bigRing.update(pct, color, soft, 0, timeText, caption)
        subText.text = sub
        bar.removeAllViews()
        if (s != null) {
            val c = cfg()
            val filled = Pomo.filled(s, c)
            for (i in 0 until c.every) {
                val f = when { i < filled -> 1f; i == filled && s.phase == Pomo.FOCUS -> pct; else -> 0f }
                bar.addView(LineBar(a).apply { value = f; setColorOf(this, color) }, lp(0, a.px(6), 1f).apply { if (i > 0) marginStart = a.px(6) })
            }
            barCaption.text = "ทำเสร็จ " + s.done + " รอบ  โฟกัสรวม " + Clock.length((Pomo.focusNow(s, now) / 60000).toInt())
            bar.visibility = View.VISIBLE; barCaption.visibility = View.VISIBLE
        } else { bar.visibility = View.GONE; barCaption.visibility = View.GONE }
        val lockText = when {
            locked && s != null && s.phase == Pomo.FOCUS && unlockBreak -> "ปักหมุดหน้าจออยู่  ตอนพักจะปลดให้"
            locked -> "ปักหมุดหน้าจออยู่"
            wantsLock && s != null && s.phase != Pomo.FOCUS -> "ปลดล็อกหน้าจอแล้ว"
            wantsLock -> "ยังไม่ล็อก แตะ ล็อกอีกครั้ง"
            else -> "ไม่ล็อกหน้าจอ"
        }
        lockPill.text = lockText
        lockPill.setTextColor(a.getColor(if (locked) R.color.accent else R.color.muted))
        lockPill.background = rounded(a.getColor(if (locked) R.color.tinted else R.color.card), a.pxf(16))
        val d = a.getDrawable(if (locked) R.drawable.ic_lock else R.drawable.ic_s_unlock)?.mutate()
        d?.setBounds(0, 0, a.px(16), a.px(16)); d?.setTint(a.getColor(if (locked) R.color.accent else R.color.muted))
        lockPill.setCompoundDrawablesRelative(d, null, null, null)
        val showRelock = relock && (s == null || s.phase == Pomo.FOCUS)
        paintActions((s?.phase ?: 9) * 10 + (if (showRelock) 1 else 0) + Pomo.position(s ?: Pomo.State(0, 0, 0, 0), cfg()) * 100, s, showRelock)
    }

    private fun setColorOf(b: LineBar, color: Int) { b.color = color }

    fun resume() {
        pause(); tick.run()
        if (taskId > 0 && !pomo && goal > 0 && System.currentTimeMillis() >= started + goal) FocusAlarm.deliver(activity, started)
    }
    fun pause() { handler.removeCallbacks(tick) }
    fun dispose() = pause()

    /** Glass sheet listing past sessions, newest first. A Pomodoro set is one row with its rounds. */
    fun history() {
        val h = try { JSONArray(prefs.getString("history", "[]")) } catch (_: Exception) { JSONArray() }
        val total = (0 until h.length()).sumOf { h.getJSONObject(it).optLong("duration") } / 60000
        val panel = GlassPanel(a, "ประวัติ Focus", h.length().toString() + " ครั้ง รวม " + Clock.length(total.toInt()), R.drawable.ic_s_clock)
        if (h.length() == 0) {
            panel.body.addView(a.text("ยังไม่มีประวัติ", 15f, a.getColor(R.color.muted)).apply { gravity = Gravity.CENTER; setPadding(0, a.px(24), 0, a.px(8)) })
        } else {
            val g = panel.group()
            for (i in 0 until h.length()) {
                val o = h.getJSONObject(i)
                if (i > 0) g.addView(View(a).apply { setBackgroundColor(a.getColor(R.color.line)) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, a.px(1)))
                val row = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(16), a.px(10), a.px(16), a.px(10)) }
                row.addView(a.text(o.optString("title"), 15f, a.getColor(R.color.ink)))
                val mins = Clock.length((o.optLong("duration") / 60000).toInt())
                val head = if (o.optBoolean("pomo")) "Pomodoro " + o.optInt("rounds") + " รอบ  โฟกัส " + mins else mins
                row.addView(a.text(head + "   " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(o.optLong("start"))), 12f, a.getColor(R.color.muted)))
                if (o.optBoolean("pomo")) {
                    val every = o.optInt("every", 4).coerceIn(1, 8)
                    val done = o.optInt("rounds")
                    val segs = LinearLayout(a)
                    for (k in 0 until every) segs.addView(LineBar(a).apply { value = if (k < done) 1f else 0f }, lp(a.px(26), a.px(5)).apply { if (k > 0) marginStart = a.px(5) })
                    row.addView(segs, LinearLayout.LayoutParams(WRAP, a.px(5)).apply { setMargins(0, a.px(6), 0, a.px(2)) })
                }
                row.addView(a.text(o.optString("reason"), 12f, a.getColor(R.color.muted)))
                g.addView(row)
            }
            panel.body.addView(g, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = a.px(8) })
        }
        panel.open()
    }
}
