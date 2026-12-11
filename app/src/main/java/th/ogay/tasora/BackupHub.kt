package th.ogay.tasora

import android.accounts.Account
import android.accounts.AccountManager
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import java.util.concurrent.Executors

/**
 * Backs the person's data up to a hidden folder in their own Google Drive.
 * [snapshot] is called on the main thread and returns the work of building the JSON, which then runs off it.
 * [restore] receives a checked backup and replaces the data in the app with it.
 */
class BackupHub(private val a: Activity, private val snapshot: () -> (() -> String), private val restore: (String) -> Unit, private val onTool: (Int) -> Unit) {
    companion object {
        const val REQ = 3417
        const val PICK = 3418
        fun owns(request: Int) = request == REQ || request == PICK
    }

    private val prefs = a.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val io = Executors.newSingleThreadExecutor()
    private var working: String? = null
    private var error = ""
    private var repaint: (() -> Unit)? = null
    private var panelClose: () -> Unit = {}
    private var pending: ((String) -> Unit)? = null
    private var pendingFail: ((String, Boolean) -> Unit)? = null

    private val signedIn get() = prefs.getBoolean("bkOn", false)
    private val photoFile get() = java.io.File(a.filesDir, "bk_photo.png")
    private val name get() = prefs.getString("bkName", "").orEmpty()
    private val email get() = prefs.getString("bkEmail", "").orEmpty()
    private val last get() = prefs.getLong("bkLast", 0L)
    private var auto: Boolean
        get() = prefs.getBoolean("bkAuto", true)
        set(v) { prefs.edit().putBoolean("bkAuto", v).apply() }

    private fun ui(block: () -> Unit) = a.runOnUiThread { if (!a.isDestroyed) block() }
    private fun busy(text: String?) { working = text; if (text != null) error = ""; repaint?.invoke() }
    private fun fail(msg: String) { working = null; error = msg; repaint?.invoke() }

    private fun unmetered(): Boolean {
        val cm = a.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** Backs up quietly when a day has passed. Nothing is uploaded when the data has not changed since the last backup. */
    fun autoRun() {
        if (!signedIn || working != null) return
        if (!Backups.due(System.currentTimeMillis(), last, auto, unmetered())) return
        run(false)
    }

    private fun authorize(interactive: Boolean, ok: (String) -> Unit, bad: (String, Boolean) -> Unit) {
        val b = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(Backups.SCOPE)))
        if (email.isNotBlank()) b.setAccount(Account(email, "com.google"))
        val req = b.build()
        Identity.getAuthorizationClient(a).authorize(req)
            .addOnSuccessListener { r ->
                if (r.hasResolution()) {
                    val sender = r.pendingIntent?.intentSender
                    if (interactive && sender != null) {
                        pending = ok; pendingFail = bad
                        try { a.startIntentSenderForResult(sender, REQ, null, 0, 0, 0) } catch (_: Exception) { bad("เปิดหน้าอนุญาตไม่ได้", false) }
                    } else bad("ต้องอนุญาตอีกครั้ง", true)
                } else accept(r, ok, bad)
            }
            .addOnFailureListener { e -> bad(Backups.explain((e as? ApiException)?.statusCode ?: -1), false) }
    }

    private fun accept(r: AuthorizationResult, ok: (String) -> Unit, bad: (String, Boolean) -> Unit) {
        val token = r.accessToken
        if (token.isNullOrBlank()) { bad("Google ไม่ส่งสิทธิ์กลับมา", false); return }
        val mail = try { r.toGoogleSignInAccount()?.email } catch (_: Exception) { null }
        prefs.edit().putBoolean("bkOn", true).apply { if (!mail.isNullOrBlank() && email.isBlank()) putString("bkEmail", mail) }.apply()
        ok(token)
    }

    /** Opens the phone's own list of Google accounts, so switching is one tap. */
    fun pick() {
        if (working != null) return
        val intent = AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), null, null, null, null)
        try { a.startActivityForResult(intent, PICK) } catch (_: Exception) { fail("เปิดรายชื่อบัญชีไม่ได้") }
    }

    /** Called from the activity when the account list or the consent screen closes. */
    fun onResult(request: Int, result: Int, data: Intent?) {
        if (request == PICK) {
            val chosen = if (result == Activity.RESULT_OK) data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME) else null
            if (chosen.isNullOrBlank()) return
            if (chosen != email) {
                prefs.edit().putString("bkEmail", chosen).remove("bkName").remove("bkLast").remove("bkHash").remove("bkInfo").apply()
                photoFile.delete()
            }
            run(true)
            return
        }
        val ok = pending; val bad = pendingFail
        pending = null; pendingFail = null
        if (ok == null || bad == null) return
        if (result != Activity.RESULT_OK || data == null) { bad("ยกเลิก หรือ Google ไม่รับรหัสแอป (ตรวจการตั้งค่าใน Google Cloud)", false); return }
        try {
            accept(Identity.getAuthorizationClient(a).getAuthorizationResultFromIntent(data), ok, bad)
        } catch (e: ApiException) {
            bad(Backups.explain(e.statusCode), false)
        }
    }

    /** Signs in (choosing the account on first use) and backs up straight away. */
    fun run(manual: Boolean) {
        if (working != null) return
        if (manual && email.isBlank()) { pick(); return }
        busy("กำลังสำรอง")
        authorize(manual, { token -> upload(token, manual) }, { msg, _ -> ui { if (manual) fail(msg) else { working = null; error = msg; repaint?.invoke() } } })
    }

    private fun upload(token: String, manual: Boolean) {
        val make = snapshot()
        io.execute {
            try {
                val api0 = DriveApi(token)
                try { loadProfile(api0) } catch (_: Exception) {}
                val json = make()
                val meta = Backups.check(json)
                val h = Backups.hash(json)
                if (manual || h != prefs.getString("bkHash", "")) {
                    val api = DriveApi(token)
                    api.write(api.find()?.id, json)
                }
                prefs.edit().putLong("bkLast", System.currentTimeMillis()).putString("bkHash", h)
                    .putString("bkInfo", "งาน ${meta.tasks} · ${kb(meta.bytes)}").apply()
                ui { busy(null) }
            } catch (e: BackupError) {
                ui { fail(e.reason) }
            } catch (e: Exception) {
                ui { fail("สำรองไม่สำเร็จ") }
            }
        }
    }

    private fun loadProfile(api: DriveApi) {
        val me = api.about() ?: return
        prefs.edit().putString("bkName", me.name).apply { if (me.email.isNotBlank()) putString("bkEmail", me.email) }.apply()
        val link = me.photo ?: return
        val bytes = DriveApi.download(link.replace(Regex("=s\\d+"), "=s256")) ?: return
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
        val d = minOf(src.width, src.height)
        val out = Bitmap.createBitmap(d, d, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawCircle(d / 2f, d / 2f, d / 2f, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        c.drawBitmap(src, Rect((src.width - d) / 2, (src.height - d) / 2, (src.width + d) / 2, (src.height + d) / 2), Rect(0, 0, d, d), paint)
        photoFile.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun avatar(): android.view.View {
        val size = a.px(48)
        val bmp = if (photoFile.exists()) BitmapFactory.decodeFile(photoFile.path) else null
        if (bmp != null) return ImageView(a).apply { setImageBitmap(bmp); layoutParams = LinearLayout.LayoutParams(size, size) }
        val letter = (name.ifBlank { email }).firstOrNull()?.uppercase() ?: "G"
        return a.text(letter, 20f, a.getColor(R.color.on_accent), true).apply {
            gravity = Gravity.CENTER
            background = rounded(a.getColor(R.color.accent), size / 2f)
            layoutParams = LinearLayout.LayoutParams(size, size)
        }
    }

    fun restoreNow() {
        if (working != null) return
        busy("กำลังดึงไฟล์สำรอง")
        authorize(true, { token ->
            io.execute {
                try {
                    val api = DriveApi(token)
                    val f = api.find() ?: throw BackupError("บัญชีนี้ยังไม่เคยสำรอง จึงไม่มีอะไรให้กู้คืน")
                    val json = api.read(f.id)
                    val meta = Backups.check(json)
                    ui { busy(null); confirmRestore(json, meta, f.modified) }
                } catch (e: BackupError) {
                    ui { fail(e.reason) }
                } catch (e: Exception) {
                    ui { fail("กู้คืนไม่สำเร็จ") }
                }
            }
        }, { msg, _ -> ui { fail(msg) } })
    }

    private fun confirmRestore(json: String, meta: BackupMeta, at: Long) {
        GlassDialog.ask(
            a, "กู้คืนจากสำรอง", R.drawable.ic_s_download,
            "สำรองเมื่อ ${whenText(at)}\nงาน ${meta.tasks} ชิ้น\n\nข้อมูลในเครื่องตอนนี้จะถูกแทนที่ทั้งหมดด้วยชุดนี้ ย้อนกลับไม่ได้",
            "กู้คืน", danger = true
        ) { restore(json); Toaster.show(a, "กำลังกู้คืน"); true }
    }

    private fun forget() {
        photoFile.delete()
        prefs.edit().remove("bkName").remove("bkOn").remove("bkEmail").remove("bkLast").remove("bkHash").remove("bkInfo").apply()
        error = ""
        repaint?.invoke()
    }

    private fun kb(n: Int) = if (n < 1024) "$n B" else "${n / 1024} KB"

    private fun whenText(ms: Long): String {
        if (ms <= 0) return "ไม่ทราบเวลา"
        val d = Clock.dayOf(ms)
        val m = Clock.minuteOf(ms)
        val day = if (d == Clock.dayOf(System.currentTimeMillis())) "วันนี้" else Goal.day(d)
        return day + " " + Clock.hhmm(m)
    }

    private fun card(): LinearLayout = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(a.getColor(R.color.card), a.pxf(24))
        setPadding(a.px(16), a.px(14), a.px(16), a.px(14))
    }

    private fun button(text: String, primary: Boolean, enabled: Boolean = true, click: () -> Unit): TextView =
        a.text(text, 16f, a.getColor(if (primary) R.color.on_accent else R.color.ink), true).apply {
            gravity = Gravity.CENTER
            background = if (primary) rounded(a.getColor(R.color.accent), a.pxf(24)) else rounded(a.getColor(R.color.card), a.pxf(24))
            alpha = if (enabled) 1f else 0.5f
            isClickable = enabled
            isFocusable = enabled
            setOnClickListener { Haptics.tap(it); click() }
            pressable()
        }

    fun open() {
        val panel = GlassPanel(a, "สำรองข้อมูล", "ไปที่ Google Drive ของคุณ", R.drawable.ic_s_upload) { repaint = null }
        val body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        panel.body.addView(body, LinearLayout.LayoutParams(MATCH, WRAP))
        fun fill() {
            body.removeAllViews()
            val w = working
            if (!signedIn) {
                body.addView(a.text("เปลี่ยนเครื่องหรือลบแอปก็ไม่หาย", 17f, a.getColor(R.color.ink), true).apply { setPadding(a.px(4), a.px(8), 0, 0) })
                body.addView(a.text("แตะเลือกบัญชี Google ที่ล็อกอินอยู่ในเครื่อง อนุญาตครั้งเดียว แล้วแอปจะสำรองงาน นัด เดตไลน์ เป้าหมาย เหรียญ และรางวัลให้เอง", 14f, a.getColor(R.color.muted)).apply { setLineSpacing(0f, 1.25f); setPadding(a.px(4), a.px(6), a.px(4), 0) })
                body.addView(card().apply {
                    addView(a.text("ไฟล์อยู่ในโฟลเดอร์ซ่อนของแอปใน Drive ของคุณ ไม่ขึ้นในหน้า Drive ปกติ และแอปอื่นหรือคนอื่นมองไม่เห็น แอปเข้าถึงได้เฉพาะไฟล์ของตัวเอง ไม่แตะไฟล์อื่นใน Drive", 13f, a.getColor(R.color.muted)).apply { setLineSpacing(0f, 1.25f) })
                }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(14) })
                body.addView(a.text("ไม่ใช้ Google? ใช้ไฟล์แทน:", 12f, a.getColor(R.color.muted)).apply { setPadding(a.px(6), a.px(12), 0, 0) })
                val t0 = LinearLayout(a)
                t0.addView(a.text("ส่งออก JSON", 13f, a.getColor(R.color.accent), true).apply { setPadding(a.px(6), a.px(8), a.px(14), a.px(4)); setOnClickListener { panelClose(); onTool(3) } })
                t0.addView(a.text("นำเข้า JSON", 13f, a.getColor(R.color.accent), true).apply { setPadding(a.px(6), a.px(8), a.px(14), a.px(4)); setOnClickListener { panelClose(); onTool(4) } })
                body.addView(t0)
                if (error.isNotBlank()) body.addView(a.text(error, 13f, a.getColor(R.color.urgent)).apply { setPadding(a.px(6), a.px(10), a.px(6), 0) })
                body.addView(button(if (w != null) "กรุณารอ" else "เลือกบัญชี Google", true, w == null) { pick() }, LinearLayout.LayoutParams(MATCH, a.px(52)).apply { topMargin = a.px(14) })
                return
            }
            body.addView(card().apply {
                val row0 = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
                row0.addView(avatar())
                val col0 = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(12), 0, a.px(8), 0) }
                col0.addView(a.text(name.ifBlank { "บัญชี Google" }, 16f, a.getColor(R.color.ink), true))
                if (email.isNotBlank()) col0.addView(a.text(email, 13f, a.getColor(R.color.muted)))
                row0.addView(col0, lp(0, WRAP, 1f))
                row0.addView(a.text("เปลี่ยน", 14f, a.getColor(R.color.accent), true).apply {
                    setPadding(a.px(12), a.px(8), a.px(4), a.px(8))
                    setOnClickListener { Haptics.tap(it); pick() }
                })
                addView(row0)
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(8) })
            val (title, sub) = when {
                w != null -> w to "ครู่เดียว"
                error.isNotBlank() -> "ทำไม่สำเร็จ" to error
                last > 0 -> "สำรองล่าสุด ${whenText(last)}" to prefs.getString("bkInfo", "").orEmpty()
                else -> "ยังไม่เคยสำรอง" to "แตะสำรองตอนนี้เพื่อเริ่ม"
            }
            body.addView(card().apply {
                addView(a.text(title, 16f, a.getColor(if (error.isNotBlank() && w == null) R.color.urgent else R.color.ink), true))
                if (sub.isNotBlank()) addView(a.text(sub, 13f, a.getColor(R.color.muted)).apply { setPadding(0, a.px(2), 0, 0) })
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(10) })
            val row = LinearLayout(a).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(a.getColor(R.color.card), a.pxf(24))
                setPadding(a.px(16), a.px(12), a.px(14), a.px(12))
                isClickable = true
                isFocusable = true
            }
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            col.addView(a.text("สำรองอัตโนมัติ", 15f, a.getColor(R.color.ink)))
            col.addView(a.text("วันละครั้งเมื่อข้อมูลเปลี่ยน ขณะต่อ Wi-Fi", 12f, a.getColor(R.color.muted)))
            row.addView(col, lp(0, WRAP, 1f))
            val sw = ToggleSwitch(a, auto)
            row.addView(sw)
            row.setOnClickListener { val next = !auto; auto = next; sw.set(next, true); Haptics.toggle(it, next) }
            body.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(10) })
            body.addView(button(if (w != null) "กรุณารอ" else "สำรองตอนนี้", true, w == null) { run(true) }, LinearLayout.LayoutParams(MATCH, a.px(52)).apply { topMargin = a.px(14) })
            body.addView(button("กู้คืนจากสำรอง", false, w == null) { restoreNow() }, LinearLayout.LayoutParams(MATCH, a.px(52)).apply { topMargin = a.px(10) })
            val tools = LinearLayout(a).apply { gravity = Gravity.CENTER }
            tools.addView(a.text("ส่งออกไฟล์ JSON", 13f, a.getColor(R.color.accent), true).apply { setPadding(a.px(12), a.px(14), a.px(12), a.px(6)); setOnClickListener { panelClose(); onTool(3) } })
            tools.addView(a.text("นำเข้าไฟล์ JSON", 13f, a.getColor(R.color.accent), true).apply { setPadding(a.px(12), a.px(14), a.px(12), a.px(6)); setOnClickListener { panelClose(); onTool(4) } })
            body.addView(tools, LinearLayout.LayoutParams(MATCH, WRAP))
            body.addView(a.text("ออกจากบัญชีนี้", 13f, a.getColor(R.color.urgent), true).apply {
                gravity = Gravity.CENTER
                setPadding(0, a.px(14), 0, a.px(6))
                setOnClickListener { forget() }
            }, LinearLayout.LayoutParams(MATCH, WRAP))
            body.addView(a.text("ออกจากบัญชีแค่หยุดสำรองในเครื่องนี้ ไฟล์ที่สำรองไว้ใน Drive ยังอยู่ ถ้าจะยกเลิกสิทธิ์ของแอป ทำได้ที่หน้าบัญชี Google ส่วนความปลอดภัย", 12f, a.getColor(R.color.muted)).apply { setLineSpacing(0f, 1.25f); setPadding(a.px(6), 0, a.px(6), 0) })
        }
        panelClose = { panel.close() }
        repaint = { fill() }
        fill()
        panel.open()
    }
}
