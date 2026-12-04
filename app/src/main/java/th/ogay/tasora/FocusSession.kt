package th.ogay.tasora

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Uses the OS lock state as the source of truth, never a preference as proof of locking. */
class FocusSession(private val activity: Activity, private val label: TextView, private val complete: (Long) -> Unit) {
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

    fun start(task: Task) {
        if (taskId > 0) {
            controls()
            return
        }
        if (task.focusLock) {
            duration(task, true)
        } else {
            AlertDialog.Builder(activity).setTitle("เริ่ม Focus")
                .setMessage(task.title)
                .setPositiveButton("ล็อกแอป") { _, _ -> duration(task, true) }
                .setNeutralButton("จับเวลา") { _, _ -> duration(task, false) }
                .setNegativeButton("ยกเลิก", null).show()
        }
    }

    private fun duration(task: Task, lock: Boolean) {
        val choices = arrayOf("จนกว่าจะทำงานเสร็จ", "15 นาที", "25 นาที", "45 นาที", "60 นาที")
        val minutes = longArrayOf(0, 15, 25, 45, 60)
        var selection = 0
        val message = if (lock) {
            if (managed) "Strict Lock: อุปกรณ์ได้รับอนุญาตจากผู้ดูแลระบบแล้ว"
            else "Screen Pinning: ยืนยันหน้าต่างระบบเพื่อจำกัดการสลับแอป ผู้ใช้สามารถออกผ่านระบบได้"
        } else "ตัวจับเวลา ไม่จำกัดการใช้แอปอื่น"
        AlertDialog.Builder(activity).setTitle("ระยะเวลา Focus")
            .setSingleChoiceItems(choices, selection) { _, i -> selection = i }
            .setNegativeButton("ยกเลิก", null)
            .setNeutralButton("รายละเอียด") { _, _ ->
                AlertDialog.Builder(activity).setTitle("รูปแบบการล็อก").setMessage(message +
                    "\n\nครบเวลาเป็นเพียงการเตือน งานเสร็จหรือหยุด Focus จึงปลดล็อก")
                    .setPositiveButton("กลับ") { _, _ -> duration(task, lock) }.show()
            }
            .setPositiveButton(if (lock) "เริ่มล็อก" else "เริ่มจับเวลา") { _, _ ->
                if (taskId > 0) return@setPositiveButton
                prefs.edit().putLong("id", task.id).putLong("started", System.currentTimeMillis())
                    .putLong("goal", minutes[selection]*60000L).putString("title", task.title)
                    .putBoolean("lockRequested", lock).apply()
                if (!lock && minutes[selection] > 0 && android.os.Build.VERSION.SDK_INT >= 33 &&
                    activity.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    activity.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 2)
                }
                FocusAlarm.schedule(activity)
                resume()
                if (lock) requestLock()
            }.show()
    }

    private fun requestLock() {
        if (taskId <= 0 || !wantsLock || mode != ActivityManager.LOCK_TASK_MODE_NONE) return
        try {
            activity.startLockTask()
        } catch (_: Exception) {
            Toast.makeText(activity, "ระบบไม่อนุญาตให้ล็อก ลองอีกครั้งจาก Focus", Toast.LENGTH_LONG).show()
        }
        draw()
    }

    private fun modeLabel(): String = when (mode) {
        ActivityManager.LOCK_TASK_MODE_LOCKED -> "Strict Lock"
        ActivityManager.LOCK_TASK_MODE_PINNED -> "Screen Pinning"
        else -> if (wantsLock) "ยังไม่ล็อก · แตะเพื่อลองอีกครั้ง" else "จับเวลา"
    }

    fun controls() {
        if (taskId <= 0) return
        val builder = AlertDialog.Builder(activity).setTitle(prefs.getString("title", "") + "\n" + modeLabel())
            .setItems(if (wantsLock && mode == ActivityManager.LOCK_TASK_MODE_NONE)
                arrayOf("ทำงานเสร็จสิ้น", "ล็อกอีกครั้ง", "หยุด Focus")
                else arrayOf("ทำงานเสร็จสิ้น", "หยุด Focus")) { _, choice ->
                if (choice == 0) complete(taskId)
                else if (choice == 1 && wantsLock && mode == ActivityManager.LOCK_TASK_MODE_NONE) requestLock()
                else AlertDialog.Builder(activity).setTitle("หยุด Focus?")
                    .setMessage("ปลดล็อกทันที โดยไม่เปลี่ยนสถานะงาน")
                    .setNegativeButton("ทำต่อ", null)
                    .setPositiveButton("หยุด") { _, _ -> stop("หยุดโดยผู้ใช้") }.show()
            }
            .setNegativeButton("ทำต่อ", null)
        builder.show()
    }

    fun stop(reason: String) {
        if (taskId <= 0) return
        if (mode != ActivityManager.LOCK_TASK_MODE_NONE) {
            try { activity.stopLockTask() } catch (_: Exception) {
                Toast.makeText(activity, "ปลดล็อกไม่สำเร็จ ลองหยุดอีกครั้งหรือใช้ทางออกของระบบ", Toast.LENGTH_LONG).show()
                return
            }
        }
        if (mode != ActivityManager.LOCK_TASK_MODE_NONE) {
            Toast.makeText(activity, "ระบบยังล็อกอยู่ ลองหยุดอีกครั้ง", Toast.LENGTH_LONG).show()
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
        label.text = clock + "  ·  " + modeLabel() + "\n" + prefs.getString("title", "") +
            (if (goal>0 && remain==0L) " · ครบเวลาแล้ว" else "")
        label.contentDescription = "ควบคุม Focus " + label.text
    }
    fun resume() {
        pause(); tick.run()
        if (taskId>0 && goal>0 && System.currentTimeMillis()>=started+goal) FocusAlarm.deliver(activity, started)
    }
    fun pause() { handler.removeCallbacks(tick) }
    fun dispose() = pause()
    fun history() {
        val h = try { JSONArray(prefs.getString("history","[]")) } catch (_: Exception) { JSONArray() }
        val lines = (0 until h.length()).map {
            val o = h.getJSONObject(it)
            o.optString("title")+" · "+(o.optLong("duration")/60000)+" นาที · "+
                DateFormat.getDateTimeInstance().format(Date(o.optLong("start")))+" · "+o.optString("reason")
        }
        AlertDialog.Builder(activity).setTitle("Focus · "+h.length()+" ครั้ง · "+
            ((0 until h.length()).sumOf { h.getJSONObject(it).optLong("duration") }/60000)+" นาที")
            .setItems(if(lines.isEmpty()) arrayOf("ยังไม่มีประวัติ") else lines.toTypedArray(),null)
            .setPositiveButton("ปิด",null).show()
    }
}
