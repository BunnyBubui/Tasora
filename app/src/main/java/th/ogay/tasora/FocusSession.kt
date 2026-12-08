package th.ogay.tasora

import android.app.Activity
import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Uses the OS lock state as the source of truth, never a preference as proof of locking. */
class FocusSession(private val activity: Activity, private val label: TextView, private val drop: DropMenu, private val complete: (Long) -> Unit) {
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
    private val tick = object : Runnable {
        override fun run() {
            draw()
            if (taskId > 0) handler.postDelayed(this, 1000)
        }
    }

    init { label.setOnClickListener { controls() }; draw() }

    /** Glass sheet: the task (tap to switch), the length, and whether to pin the screen. */
    fun start(task: Task, choices: List<Task> = listOf(task)) {
        if (taskId > 0) {
            controls()
            return
        }
        val a = activity
        var chosen = task
        var lock = task.focusLock || prefs.getBoolean("lockLast", false)
        val minutes = listOf(25L, 45L, 60L, 90L, 0L)
        val names = listOf("25 นาที", "45 นาที", "60 นาที", "90 นาที", "ไม่จำกัด")
        var pickIndex = 1
        val panel = GlassPanel(a, "เริ่ม Focus", "ทำงานเดียวจนครบเวลา", R.drawable.ic_s_focus)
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
        body.addView(taskRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        body.addView(panel.label("ระยะเวลา"))
        val chips = WrapLayout(a, a.px(8))
        val chipViews = ArrayList<TextView>()
        val start = a.text("", 16f, a.getColor(R.color.on_accent), true)
        fun paint() {
            chipViews.forEachIndexed { i, chip ->
                val on = i == pickIndex
                chip.background = if (on) rounded(a.getColor(R.color.accent), a.pxf(20)) else rounded(a.getColor(R.color.card), a.pxf(20), a.px(1), a.getColor(R.color.line))
                chip.setTextColor(a.getColor(if (on) R.color.on_accent else R.color.ink))
                chip.isSelected = on
            }
            start.text = if (minutes[pickIndex] > 0) "เริ่ม " + names[pickIndex] else "เริ่มจับเวลา"
        }
        names.forEachIndexed { i, n ->
            val chip = a.text(n, 14f, a.getColor(R.color.ink)).apply {
                gravity = Gravity.CENTER
                height = a.px(40)
                setPadding(a.px(16), 0, a.px(16), 0)
                isClickable = true
                isFocusable = true
                setOnClickListener { pickIndex = i; paint() }
                pressable()
            }
            chipViews.add(chip)
            chips.addView(chip, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, a.px(40)))
        }
        body.addView(chips)
        body.addView(panel.label("การล็อก"))
        body.addView(Segmented(a, listOf("ไม่ล็อก", if (managed) "ล็อกเต็มรูปแบบ" else "ปักหมุดหน้าจอ"), if (lock) 1 else 0, 40, 20, 14f) { i -> lock = i == 1 })
        val info = LinearLayout(a).apply { setPadding(a.px(4), a.px(10), a.px(4), 0) }
        info.addView(a.icon(R.drawable.ic_s_info, a.getColor(R.color.muted), 16))
        info.addView(a.text(if (managed) "อุปกรณ์นี้ได้รับอนุญาตจากผู้ดูแลระบบให้ล็อกเต็มรูปแบบ" else "ระบบจะถามก่อนปักหมุดหน้าจอ ถ้ายังไม่ได้เปิดในการตั้งค่า แอปจะบอกตามจริงว่ายังไม่ล็อก ครบเวลาเป็นเพียงการเตือน งานเสร็จหรือหยุด Focus จึงปลดล็อก",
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
                begin(chosen, minutes[pickIndex], lock)
            }
            pressable()
        }
        body.addView(go, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, a.px(56)).apply { topMargin = a.px(20) })
        paint()
        panel.open()
    }

    private fun begin(task: Task, minutes: Long, lock: Boolean) {
        if (taskId > 0) return
        prefs.edit().putLong("id", task.id).putLong("started", System.currentTimeMillis())
            .putLong("goal", minutes * 60000L).putString("title", task.title)
            .putBoolean("lockRequested", lock).putBoolean("lockLast", lock).apply()
        if (!lock && minutes > 0 && android.os.Build.VERSION.SDK_INT >= 33 &&
            activity.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 2)
        }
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
        if (!activity.hasWindowFocus()) {
            if (tries < 8) handler.postDelayed({ checkPinned(tries + 1) }, 1500)
            return
        }
        GlassDialog.ask(activity, "เครื่องยังไม่ปักหมุดหน้าจอ", R.drawable.ic_lock,
            "ปกติระบบจะถามก่อนปักหมุด ถ้าไม่มีอะไรถามขึ้นมา แปลว่าเครื่องปิดการปักหมุดหน้าจอไว้ เปิดได้ที่ ตั้งค่า > ความปลอดภัย > ปักหมุดหน้าจอ แล้วกลับมากด \"ล็อกอีกครั้ง\" จากแถบ Focus",
            "เปิดการตั้งค่า", cancel = "ไว้ทีหลัง") {
            try { activity.startActivity(android.content.Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)) }
            catch (_: Exception) { try { activity.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) } catch (_: Exception) {} }
            true
        }
    }

    private fun modeLabel(): String = when (mode) {
        ActivityManager.LOCK_TASK_MODE_LOCKED -> "Strict Lock"
        ActivityManager.LOCK_TASK_MODE_PINNED -> "Screen Pinning"
        else -> if (wantsLock) "ยังไม่ล็อก แตะเพื่อลองอีกครั้ง" else "จับเวลา"
    }

    fun controls() {
        if (taskId <= 0) return
        val relock = wantsLock && mode == ActivityManager.LOCK_TASK_MODE_NONE
        val items = ArrayList<DropMenu.Item>()
        items.add(DropMenu.Item("ทำงานเสร็จสิ้น", R.drawable.ic_check_bold))
        if (relock) items.add(DropMenu.Item("ล็อกอีกครั้ง", R.drawable.ic_lock))
        items.add(DropMenu.Item("หยุด Focus", R.drawable.ic_close, true))
        drop.show(label, prefs.getString("title", "").orEmpty(), items, -1) { i ->
            when {
                i == 0 -> complete(taskId)
                relock && i == 1 -> requestLock()
                else -> label.postDelayed({
                    GlassDialog.ask(activity, "หยุด Focus", R.drawable.ic_s_focus, "ปลดล็อกทันที โดยไม่เปลี่ยนสถานะงาน", "หยุด", danger = true, cancel = "ทำต่อ") {
                        stop("หยุดโดยผู้ใช้"); true
                    }
                }, 200)
            }
        }
    }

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
        val history = try { JSONArray(prefs.getString("history", "[]")) } catch (_: Exception) { JSONArray() }
        val out = JSONArray()
        out.put(JSONObject().put("title", prefs.getString("title", "")).put("start", started)
            .put("duration", (System.currentTimeMillis()-started).coerceAtLeast(0)).put("reason", reason))
        for (i in 0 until minOf(99, history.length())) out.put(history.get(i))
        prefs.edit().remove("id").remove("started").remove("goal").remove("title")
            .remove("lockRequested").putString("history", out.toString()).apply()
        FocusAlarm.cancel(activity)
        pause()
        draw()
    }

    fun refresh() = draw()
    private fun draw() {
        label.visibility = if (taskId > 0) View.VISIBLE else View.GONE
        if (taskId <= 0) return
        val seconds = (System.currentTimeMillis()-started).coerceAtLeast(0)/1000
        val remain = (goal/1000-seconds).coerceAtLeast(0)
        val display = if (goal>0) remain else seconds
        val clock = String.format(Locale.ROOT, "%02d:%02d:%02d", display/3600, display/60%60, display%60)
        label.text = clock + "   " + modeLabel() + "\n" + prefs.getString("title", "") +
            (if (goal>0 && remain==0L) "   ครบเวลาแล้ว" else "")
        label.contentDescription = "ควบคุม Focus " + label.text
    }
    fun resume() {
        pause(); tick.run()
        if (taskId>0 && goal>0 && System.currentTimeMillis()>=started+goal) FocusAlarm.deliver(activity, started)
    }
    fun pause() { handler.removeCallbacks(tick) }
    fun dispose() = pause()
    /** Glass sheet listing past sessions, newest first. */
    fun history() {
        val a = activity
        val h = try { JSONArray(prefs.getString("history", "[]")) } catch (_: Exception) { JSONArray() }
        val total = (0 until h.length()).sumOf { h.getJSONObject(it).optLong("duration") } / 60000
        val panel = GlassPanel(a, "ประวัติ Focus", h.length().toString() + " ครั้ง รวม " + total + " นาที", R.drawable.ic_s_clock)
        if (h.length() == 0) {
            panel.body.addView(a.text("ยังไม่มีประวัติ", 15f, a.getColor(R.color.muted)).apply { gravity = Gravity.CENTER; setPadding(0, a.px(24), 0, a.px(8)) })
        } else {
            val g = panel.group()
            for (i in 0 until h.length()) {
                val o = h.getJSONObject(i)
                if (i > 0) g.addView(View(a).apply { setBackgroundColor(a.getColor(R.color.line)) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, a.px(1)))
                val row = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(16), a.px(10), a.px(16), a.px(10)) }
                row.addView(a.text(o.optString("title"), 15f, a.getColor(R.color.ink)))
                row.addView(a.text((o.optLong("duration") / 60000).toString() + " นาที   " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(o.optLong("start"))), 12f, a.getColor(R.color.muted)))
                row.addView(a.text(o.optString("reason"), 12f, a.getColor(R.color.muted)))
                g.addView(row)
            }
            panel.body.addView(g, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = a.px(8) })
        }
        panel.open()
    }
}
