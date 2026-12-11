package th.ogay.tasora

import android.app.Activity
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.io.File
import java.util.concurrent.Executors

/** Keeps the state of the update check and download, and shows it in a glass sheet. */
class UpdateHub(private val a: Activity) {
    enum class Phase { IDLE, CHECKING, CURRENT, FOUND, LOADING, READY, FAILED }

    var phase = Phase.IDLE
        private set
    var release: Release? = null
        private set
    private var percent = 0
    private var error = ""
    private var file: File? = null
    private var repaint: (() -> Unit)? = null

    private val prefs = a.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val io = Executors.newSingleThreadExecutor()
    val installed: String = Updates.installed(a)

    var auto: Boolean
        get() = prefs.getBoolean("updAuto", true)
        set(v) { prefs.edit().putBoolean("updAuto", v).apply() }

    /** The version found by the last check, when it is newer than the one installed. */
    val waiting: String?
        get() = prefs.getString("updFound", null)?.takeIf { Updates.newer(it, installed) }

    init {
        if (waiting == null) io.execute { Updates.clean(a) }
    }

    /** Checks at most twice a day, quietly. A new version shows as a short message and in the tools menu. */
    fun autoCheck() {
        val last = prefs.getLong("updLast", 0L)
        if (auto && System.currentTimeMillis() - last > 12L * 3600_000L) check(true)
    }

    private fun ui(block: () -> Unit) = a.runOnUiThread { if (!a.isDestroyed) block() }

    private fun set(p: Phase) { phase = p; repaint?.invoke() }

    fun check(silent: Boolean) {
        if (phase == Phase.CHECKING || phase == Phase.LOADING) return
        if (!silent) set(Phase.CHECKING)
        io.execute {
            try {
                val r = Updates.fetchLatest()
                val fresh = Updates.newer(r.version, installed)
                prefs.edit().putLong("updLast", System.currentTimeMillis()).putString("updFound", if (fresh) r.version else null).apply()
                ui {
                    release = r
                    if (phase != Phase.READY) phase = if (fresh) Phase.FOUND else Phase.CURRENT
                    if (silent && fresh) Toaster.show(a, "มีรุ่นใหม่ ${r.version} เปิดดูที่เมนูเครื่องมือ")
                    repaint?.invoke()
                }
            } catch (e: UpdateError) {
                if (!silent) ui { error = e.reason; set(Phase.FAILED) }
            }
        }
    }

    private fun download() {
        val r = release ?: return
        if (phase == Phase.LOADING) return
        percent = 0
        set(Phase.LOADING)
        io.execute {
            try {
                val f = Updates.download(a, r) { p -> ui { percent = p; repaint?.invoke() } }
                ui { file = f; set(Phase.READY) }
            } catch (e: UpdateError) {
                ui { error = e.reason; set(Phase.FAILED) }
            }
        }
    }

    private fun mb(n: Long) = String.format("%.1f MB", n / 1048576.0)

    fun open() {
        val panel = GlassPanel(a, "อัปเดตแอป", "รุ่นที่ติดตั้งอยู่ $installed", R.drawable.ic_s_update) { repaint = null }
        val body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        panel.body.addView(body, LinearLayout.LayoutParams(MATCH, WRAP))
        fun fill() {
            body.removeAllViews()
            val r = release
            val card = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(a.getColor(R.color.card), a.pxf(24))
                setPadding(a.px(16), a.px(14), a.px(16), a.px(14))
            }
            val (title, sub) = when (phase) {
                Phase.IDLE -> "ยังไม่ได้ตรวจ" to "แตะปุ่มด้านล่างเพื่อดูว่ามีรุ่นใหม่หรือไม่"
                Phase.CHECKING -> "กำลังตรวจสอบ" to "ติดต่อ GitHub"
                Phase.CURRENT -> "เป็นรุ่นล่าสุดแล้ว" to "ไม่มีรุ่นที่ใหม่กว่า $installed"
                Phase.FOUND -> "มีรุ่นใหม่ ${r?.version}" to listOfNotNull(r?.size?.takeIf { it > 0 }?.let { mb(it) }, r?.published?.takeIf { it.isNotBlank() }?.let { "ปล่อยเมื่อ $it" }).joinToString("  ")
                Phase.LOADING -> "กำลังดาวน์โหลด ${r?.version}" to "$percent%"
                Phase.READY -> "พร้อมติดตั้ง ${r?.version}" to "ดาวน์โหลดและตรวจไฟล์แล้ว"
                Phase.FAILED -> "ทำไม่สำเร็จ" to error
            }
            card.addView(a.text(title, 17f, a.getColor(R.color.ink), true))
            if (sub.isNotBlank()) card.addView(a.text(sub, 13f, a.getColor(R.color.muted)).apply { setPadding(0, a.px(2), 0, 0) })
            if (phase == Phase.LOADING) {
                val track = FrameLayout(a).apply { background = rounded(a.getColor(R.color.line), a.pxf(4)) }
                val bar = View(a).apply { background = rounded(a.getColor(R.color.accent), a.pxf(4)) }
                track.addView(bar, FrameLayout.LayoutParams(0, MATCH))
                track.post { bar.layoutParams = FrameLayout.LayoutParams(track.width * percent / 100, MATCH) }
                card.addView(track, LinearLayout.LayoutParams(MATCH, a.px(8)).apply { topMargin = a.px(12) })
            }
            body.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(8) })

            val notes = r?.let { Updates.plain(it.notes) }.orEmpty()
            if ((phase == Phase.FOUND || phase == Phase.READY || phase == Phase.LOADING) && notes.isNotBlank()) {
                body.addView(panel.label("มีอะไรใหม่", 14))
                body.addView(a.text(notes, 14f, a.getColor(R.color.ink)).apply {
                    background = rounded(a.getColor(R.color.card), a.pxf(20))
                    setPadding(a.px(16), a.px(12), a.px(16), a.px(12))
                    setLineSpacing(0f, 1.25f)
                }, LinearLayout.LayoutParams(MATCH, WRAP))
            }

            val label = when (phase) {
                Phase.FOUND -> "ดาวน์โหลด" + (r?.size?.takeIf { it > 0 }?.let { " (" + mb(it) + ")" } ?: "")
                Phase.READY -> "ติดตั้ง"
                Phase.CHECKING, Phase.LOADING -> "กรุณารอ"
                else -> "ตรวจอัปเดต"
            }
            val busy = phase == Phase.CHECKING || phase == Phase.LOADING
            val button = a.text(label, 16f, a.getColor(R.color.on_accent), true).apply {
                gravity = Gravity.CENTER
                background = rounded(a.getColor(R.color.accent), a.pxf(24))
                alpha = if (busy) 0.5f else 1f
                isClickable = !busy
                isFocusable = !busy
                setOnClickListener {
                    when (phase) {
                        Phase.FOUND -> download()
                        Phase.READY -> {
                            val f = file
                            if (f != null && f.exists()) {
                                if (!Updates.install(a, f)) Toaster.show(a, "อนุญาตให้ Tasora ติดตั้งแอปก่อน แล้วกลับมากดติดตั้งอีกครั้ง")
                            } else { error = "ไม่พบไฟล์ที่ดาวน์โหลดไว้"; set(Phase.FAILED) }
                        }
                        else -> check(false)
                    }
                }
                pressable()
            }
            body.addView(button, LinearLayout.LayoutParams(MATCH, a.px(52)).apply { topMargin = a.px(14) })

            val row = LinearLayout(a).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(a.getColor(R.color.card), a.pxf(24))
                setPadding(a.px(16), a.px(12), a.px(14), a.px(12))
                isClickable = true
                isFocusable = true
            }
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            col.addView(a.text("ตรวจอัปเดตอัตโนมัติ", 15f, a.getColor(R.color.ink)))
            col.addView(a.text("ตอนเปิดแอป วันละไม่เกินสองครั้ง", 12f, a.getColor(R.color.muted)))
            row.addView(col, lp(0, WRAP, 1f))
            val sw = ToggleSwitch(a, auto)
            row.addView(sw)
            row.setOnClickListener {
                val next = !auto
                auto = next
                sw.set(next, true)
                Haptics.toggle(it, next)
            }
            body.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(10) })

            body.addView(a.text(
                "ก่อนติดตั้งควรส่งออก JSON จากเมนูเครื่องมือไว้ก่อน การติดตั้งทับไม่ลบข้อมูลในแอป " +
                    "แต่ถ้าระบบแจ้งว่าลายเซ็นไม่ตรงกัน ต้องถอนรุ่นเดิมก่อน ซึ่งข้อมูลในเครื่องจะหาย",
                12f, a.getColor(R.color.muted)
            ).apply { setLineSpacing(0f, 1.25f); setPadding(a.px(6), a.px(12), a.px(6), 0) }, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        repaint = { fill() }
        fill()
        panel.open()
        if (phase == Phase.IDLE || phase == Phase.FAILED) check(false)
    }
}
