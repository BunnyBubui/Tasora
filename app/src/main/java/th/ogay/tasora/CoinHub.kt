package th.ogay.tasora

import android.app.Activity
import android.graphics.Rect
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.ExecutorService
import kotlin.math.max
import kotlin.math.min

/**
 * Everything the coin jar does on screen: the sheets, paying for a reward, the ticket timer and the settings.
 * It is one class so the home screen only has to hand it a tick and ask it to open a sheet.
 *
 * Every read and write goes through [worker], never the main thread, and the screens are drawn from the
 * snapshot [state] that the last read returned.
 */
class CoinHub(
    private val a: Activity,
    private val store: TaskStore,
    private val worker: ExecutorService,
    private val onState: (JarState) -> Unit
) {
    var settings: CoinSettings = CoinSettings.load(a)
        private set
    var state: JarState = JarState.empty()
        private set
    private var jarSheet: GlassPanel? = null
    private var jarView: JarView? = null
    private var sensors: JarSensors? = null
    private var walletBody: LinearLayout? = null
    private var pouring = false

    /** Reads the ledger again and hands the fresh snapshot to the home screen. */
    fun refresh(then: ((JarState) -> Unit)? = null) {
        worker.execute {
            val next = try { JarState.read(store) } catch (_: Exception) { JarState.empty() }
            a.runOnUiThread {
                if (a.isDestroyed) return@runOnUiThread
                state = next
                onState(next)
                then?.invoke(next)
            }
        }
    }

    fun setSettings(s: CoinSettings) {
        settings = s
        CoinSettings.save(a, s)
        onState(state)
    }

    // ---------------------------------------------------------------- earning
    /**
     * A task was ticked or unticked. Ticking writes a line of the ledger and sends the stars flying into the jar;
     * unticking takes back the newest line that task gave.
     */
    fun tick(task: Task, done: Boolean, jarCard: View?) {
        if (!settings.on) return
        val amount = settings.value(task)
        if (amount <= 0) return
        if (!done) {
            worker.execute {
                try { store.removeNewestCoins(task.id) } catch (_: Exception) {}
                a.runOnUiThread { if (!a.isDestroyed) refresh() }
            }
            return
        }
        val at = System.currentTimeMillis()
        val todayAfter = state.today + amount
        val from = TapPoint.inside(a.findViewById(android.R.id.content), 1500L)?.let {
            val cx = it.first; val cy = it.second
            Rect((cx - 12).toInt(), (cy - 12).toInt(), (cx + 12).toInt(), (cy + 12).toInt())
        } ?: Rect(a.px(60), a.px(300), a.px(84), a.px(324))
        // TapPoint is in the content view's own coordinates; CoinFly wants the screen, so shift it back.
        val at0 = IntArray(2)
        a.findViewById<View>(android.R.id.content).getLocationOnScreen(at0)
        from.offset(at0[0], at0[1])
        worker.execute {
            try { store.addCoins(task.id, amount, at) } catch (_: Exception) {}
            a.runOnUiThread {
                if (a.isDestroyed) return@runOnUiThread
                CoinFly.play(a, from, jarCard, amount, todayAfter, settings.coinForm) {
                    (jarCard as? JarCard)?.drop(amount)
                    refresh()
                }
            }
        }
    }

    /** The one-time pour for tasks that were finished before the jar existed. */
    fun pourIfNeeded(tasks: List<Task>, then: (Int) -> Unit) {
        if (!settings.on || pouring || CoinSettings.poured(a)) return then(0)
        pouring = true
        val s = settings
        worker.execute {
            val poured = try { store.pourCoins(tasks, s, System.currentTimeMillis()) } catch (_: Exception) { 0 }
            CoinSettings.markPoured(a)
            a.runOnUiThread { if (!a.isDestroyed) refresh { then(poured) } }
        }
    }

    // ---------------------------------------------------------------- the jar sheet
    fun openJar(tasks: List<Task>) {
        pourIfNeeded(tasks) { }
        val panel = GlassPanel(a, "โหลเหรียญ", "ได้มาทั้งหมด " + state.earned + " เหรียญ", R.drawable.ic_s_star) {
            sensors?.stop(); sensors = null; jarView?.settle(); jarSheet = null; jarView = null
        }
        jarSheet = panel
        val jar = JarView(a).apply {
            mark = true
            live = settings.motion
            coinForm = settings.coinForm
            pieces = state.inJar
            fresh = min(state.today, state.inJar)
            setOnLongClickListener {
                val next = !coinForm
                coinForm = next
                setSettings(settings.copy(coinForm = next))
                Haptics.tick(this)
                true
            }
        }
        jarView = jar
        val holder = FrameLayout(a)
        holder.addView(jar, FrameLayout.LayoutParams(a.px(232), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        panel.body.addView(holder, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(6) })

        if (settings.motion) {
            panel.body.addView(hintPill(), LinearLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = a.px(6) })
            sensors = JarSensors(a, jar).also { it.start() }
        }

        val stats = LinearLayout(a)
        stats.addView(stat("ใช้ได้", state.balance, true), lp(0, WRAP, 1f))
        stats.addView(stat("วันนี้", state.today, false), lp(0, WRAP, 1f).apply { marginStart = a.px(8) })
        stats.addView(stat("สัปดาห์นี้", state.week, false), lp(0, WRAP, 1f).apply { marginStart = a.px(8) })
        panel.body.addView(stats, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(10) })

        panel.body.addView(panel.label("เจ็ดวันที่ผ่านมา"))
        panel.body.addView(WeekBars(a, Coins.lastDays(state.rows, state.now)).apply {
            background = rounded(a.getColor(R.color.card), a.pxf(20))
            setPadding(a.px(8), a.px(8), a.px(8), 0)
        }, LinearLayout.LayoutParams(MATCH, WRAP))

        if (state.jarsFull > 0) {
            panel.body.addView(panel.label("โหลที่เต็มแล้ว " + state.jarsFull + " ใบ"))
            val shelf = LinearLayout(a).apply {
                background = rounded(a.getColor(R.color.card), a.pxf(20))
                setPadding(a.px(8), a.px(12), a.px(8), a.px(8))
            }
            repeat(min(state.jarsFull, 5)) { shelf.addView(a.shelfJar(0), lp(0, WRAP, 1f)) }
            panel.body.addView(shelf, LinearLayout.LayoutParams(MATCH, WRAP))
        }

        panel.body.addView(bigButton("แลกรางวัล", R.drawable.ic_s_gift, a.getColor(R.color.accent), a.getColor(R.color.on_accent)) {
            panel.close(); openWallet()
        }, LinearLayout.LayoutParams(MATCH, a.px(52)).apply { topMargin = a.px(14) })
        panel.body.addView(a.text("โหลแสดงยอดที่ได้มาทั้งหมด จึงไม่ลดลงเมื่อแลกรางวัล ยอดที่ลดคือยอดใช้ได้", 12f, a.getColor(R.color.muted)).apply {
            setLineSpacing(0f, 1.2f)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(4), a.px(12), a.px(4), 0) })
        if (state.earned > 0) {
            panel.body.addView(a.text("ล้างเหรียญสะสม", 14f, a.getColor(R.color.urgent), true).apply {
                gravity = Gravity.CENTER
                isClickable = true; isFocusable = true
                setOnClickListener { Haptics.tap(it); panel.close(); confirmClearCoins { } }
                pressable(0.98f)
            }, LinearLayout.LayoutParams(MATCH, a.px(44)).apply { topMargin = a.px(8) })
        }
        panel.open()
    }

    private fun hintPill(): View = LinearLayout(a).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(a.getColor(R.color.card), a.pxf(14))
        setPadding(a.px(12), a.px(6), a.px(12), a.px(6))
        addView(a.text("เอียงหรือเขย่าเครื่อง ดาวจะขยับตาม", 12f, a.getColor(R.color.muted)))
    }

    private fun stat(label: String, n: Int, strong: Boolean): View = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(a.getColor(if (strong) R.color.gold_soft else R.color.card), a.pxf(20))
        setPadding(a.px(14), a.px(10), a.px(14), a.px(10))
        addView(a.text(label, 12f, a.getColor(R.color.muted)))
        addView(a.text(n.toString(), 22f, a.getColor(R.color.ink), true))
    }

    private fun bigButton(label: String, icon: Int, bg: Int, fg: Int, onClick: () -> Unit): View = LinearLayout(a).apply {
        gravity = Gravity.CENTER
        background = rounded(bg, a.pxf(26))
        isClickable = true
        isFocusable = true
        addView(a.icon(icon, fg, 20))
        addView(a.text(label, 16f, fg, true).apply { setPadding(a.px(8), 0, 0, 0) })
        contentDescription = label
        setOnClickListener { onClick() }
        pressable()
    }

    // ---------------------------------------------------------------- rewards
    fun openWallet() {
        val panel = GlassPanel(a, "แลกรางวัล", "ใช้ได้ " + state.balance + " เหรียญ", R.drawable.ic_s_gift)
        val body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        walletBody = body
        panel.body.addView(body, LinearLayout.LayoutParams(MATCH, WRAP))
        fillWallet(panel)
        panel.open()
    }

    private fun fillWallet(panel: GlassPanel) {
        val body = walletBody ?: return
        body.removeAllViews()
        state.ticket?.let { body.addView(ticketCard(it, panel), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(8) }) }
        body.addView(panel.label("เวลาของฉัน · ไม่ใช้เหรียญ"))
        val mine = MyTime.load(a)
        mine.forEachIndexed { i, name ->
            body.addView(a.text(name, 15f, a.getColor(R.color.ink), true).apply {
                background = rounded(a.getColor(R.color.card), a.pxf(24))
                setPadding(a.px(16), a.px(14), a.px(16), a.px(14))
                isClickable = true; isFocusable = true
                contentDescription = "แก้ไข " + name
                setOnClickListener { editMine(i, name, panel) }
                pressable()
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { if (i > 0) topMargin = a.px(8) })
        }
        if (mine.isEmpty()) body.addView(a.text("เวลาสำหรับสิ่งที่ชอบอยู่แล้ว เช่น เขียนนิยาย ฝึกแต่งหน้า ออกไปกินข้าว ไม่ต้องทำงานให้ครบก่อนและไม่ต้องใช้เหรียญ", 13f, a.getColor(R.color.muted)).apply {
            setLineSpacing(0f, 1.2f); setPadding(a.px(4), 0, a.px(4), a.px(4))
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        body.addView(a.text("เพิ่มเวลาของฉัน", 14f, a.getColor(R.color.accent), true).apply {
            setPadding(a.px(6), a.px(10), a.px(6), a.px(10))
            isClickable = true
            setOnClickListener { editMine(null, "", panel) }
        }, LinearLayout.LayoutParams(WRAP, WRAP))
        body.addView(panel.label("ความสุขแบบเร็ว · ใช้เหรียญแลก"), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(10) })
        if (state.rewards.isEmpty()) {
            body.addView(a.text("ยังไม่มีรางวัล ลองตั้งสักอย่างที่อยากได้จริง เช่น เล่นเกม 1 ชั่วโมง แล้วกำหนดราคาเอง", 14f, a.getColor(R.color.muted)).apply {
                setLineSpacing(0f, 1.2f); setPadding(a.px(4), 0, a.px(4), a.px(4))
            }, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        state.rewards.forEachIndexed { i, r ->
            body.addView(rewardCard(r, panel), LinearLayout.LayoutParams(MATCH, WRAP).apply { if (i > 0) topMargin = a.px(8) })
        }
        body.addView(LinearLayout(a).apply {
            gravity = Gravity.CENTER
            background = rounded(android.graphics.Color.TRANSPARENT, a.pxf(24), a.px(1.5f), a.getColor(R.color.line))
            isClickable = true; isFocusable = true
            addView(a.icon(R.drawable.ic_add_line, a.getColor(R.color.ink), 20))
            addView(a.text("เพิ่มรางวัล", 15f, a.getColor(R.color.ink), true).apply { setPadding(a.px(8), 0, 0, 0) })
            contentDescription = "เพิ่มรางวัล"
            setOnClickListener { editReward(null, panel) }
            pressable()
        }, LinearLayout.LayoutParams(MATCH, a.px(48)).apply { topMargin = a.px(10) })
        body.addView(a.text("แลกแล้วหักจากยอดใช้ได้เท่านั้น โหลไม่ลดลง ตั๋วเป็นการนับเวลาให้ตัวเอง แอปไม่ได้ล็อกเกมหรือแอปอื่น", 12f, a.getColor(R.color.muted)).apply {
            setLineSpacing(0f, 1.2f)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(4), a.px(14), a.px(4), 0) })
    }

    /** Adds one hobby (index null) or changes one. Leaving the text empty removes it. */
    private fun editMine(index: Int?, current: String, panel: GlassPanel) {
        val input = field(current, "เช่น เขียนนิยาย", false).apply { layoutParams = LinearLayout.LayoutParams(MATCH, a.px(52)) }
        GlassDialog.ask(a, if (index == null) "เพิ่มเวลาของฉัน" else "แก้เวลาของฉัน", R.drawable.ic_s_star,
            if (index == null) "ใส่สิ่งที่อยากทำเพื่อตัวเอง" else "ลบข้อความทั้งหมดแล้วกดตกลงเพื่อลบ", "ตกลง", body = input) {
            MyTime.save(a, MyTime.edit(MyTime.load(a), index, input.text.toString()))
            fillWallet(panel)
            true
        }
    }

    private fun iconFor(key: String): Int = when (key) {
        "game" -> R.drawable.ic_s_game
        "tv" -> R.drawable.ic_s_tv
        "cup" -> R.drawable.ic_s_cup
        "moon" -> R.drawable.ic_s_moon
        else -> R.drawable.ic_s_gift
    }

    private fun tile(key: String, size: Int, bg: Int): View = FrameLayout(a).apply {
        background = rounded(bg, a.pxf(size / 3f))
        addView(a.icon(iconFor(key), a.getColor(R.color.gold_txt), (size * 0.5f).toInt()),
            FrameLayout.LayoutParams(a.px((size * 0.5f).toInt()), a.px((size * 0.5f).toInt()), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(a.px(size), a.px(size))
    }

    private fun rewardCard(r: Reward, panel: GlassPanel): View {
        val afford = state.balance >= r.price
        val card = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(a.getColor(R.color.card), a.pxf(20))
            setPadding(a.px(14), a.px(12), a.px(14), a.px(12))
            isClickable = true; isFocusable = true
        }
        val row = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(tile(r.icon, 40, a.getColor(R.color.gold_soft)))
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(12), 0, a.px(8), 0) }
        col.addView(a.text(r.name, 16f, a.getColor(R.color.ink), true).apply { maxLines = 1 })
        val meta = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        if (r.minutes > 0) meta.addView(a.text(Clock.length(r.minutes), 12f, a.getColor(R.color.muted), true).apply {
            background = rounded(a.getColor(R.color.surface), a.pxf(10)); setPadding(a.px(8), a.px(2), a.px(8), a.px(2))
        })
        meta.addView(a.text(r.price.toString(), 13f, a.getColor(R.color.gold_txt), true).apply {
            leadingStar(14); setPadding(a.px(8), 0, 0, 0)
        })
        col.addView(meta, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = a.px(2) })
        row.addView(col, lp(0, WRAP, 1f))
        if (afford) {
            row.addView(a.text("แลก", 14f, a.getColor(R.color.on_accent), true).apply {
                gravity = Gravity.CENTER
                background = rounded(a.getColor(R.color.gold_dark), a.pxf(18))
                setPadding(a.px(16), 0, a.px(16), 0)
                isClickable = true; isFocusable = true
                setOnClickListener { confirmRedeem(r, panel) }
                pressable()
            }, lp(WRAP, a.px(36)))
        } else {
            row.addView(a.text("ขาดอีก " + (r.price - state.balance), 12f, a.getColor(R.color.muted)).apply { gravity = Gravity.END })
        }
        card.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        if (!afford) {
            card.addView(LineBar(a).apply { value = state.balance / max(1f, r.price.toFloat()); color = a.getColor(R.color.gold) },
                LinearLayout.LayoutParams(MATCH, a.px(6)).apply { topMargin = a.px(10); marginStart = a.px(52) })
        }
        card.contentDescription = r.name + " ราคา " + r.price + " เหรียญ"
        card.setOnLongClickListener { editReward(r, panel); true }
        card.pressable(0.99f)
        return card
    }

    private fun confirmRedeem(r: Reward, panel: GlassPanel) {
        val left = state.balance - r.price
        GlassDialog.ask(a, "แลก " + r.name, iconFor(r.icon),
            "ใช้ " + r.price + " เหรียญ เหลือใช้ได้ " + left + " เหรียญ โหลกับยอดได้มาทั้งหมดไม่ลดลง" +
                (if (r.minutes > 0) "  ตั๋วจะจับเวลา " + Clock.length(r.minutes) + " เมื่อกดเริ่ม" else ""), "แลก") {
            if (state.balance < r.price) { Toaster.show(a, "เหรียญไม่พอ"); return@ask false }
            worker.execute {
                try { store.redeem(r, System.currentTimeMillis()) } catch (_: Exception) {}
                a.runOnUiThread { if (!a.isDestroyed) refresh { fillWallet(panel) } }
            }
            true
        }
    }

    private fun ticketCard(t: Redemption, panel: GlassPanel): View {
        val card = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(a.getColor(R.color.gold_soft), a.pxf(24), a.px(1.5f), a.getColor(R.color.gold))
            setPadding(a.px(14), a.px(14), a.px(14), a.px(14))
        }
        val row = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(tile(t.icon, 44, a.getColor(R.color.card)))
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(12), 0, a.px(8), 0) }
        col.addView(a.text("ตั๋วที่ใช้อยู่", 12f, a.getColor(R.color.gold_txt)))
        col.addView(a.text(t.name + if (t.minutes > 0) "  " + Clock.length(t.minutes) else "", 16f, a.getColor(R.color.ink), true).apply { maxLines = 1 })
        row.addView(col, lp(0, WRAP, 1f))
        val clock = a.text(if (t.startedAt > 0) "" else "พร้อมใช้", 22f, a.getColor(R.color.ink), true)
        row.addView(clock)
        card.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        val bar = LineBar(a, a.getColor(R.color.card)).apply { color = a.getColor(R.color.gold_dark) }
        if (t.minutes > 0) card.addView(bar, LinearLayout.LayoutParams(MATCH, a.px(6)).apply { topMargin = a.px(12) })
        val buttons = LinearLayout(a)
        val startLabel = if (t.startedAt > 0) "เลิกใช้ตั๋ว" else "เริ่มจับเวลา"
        buttons.addView(a.text(startLabel, 14f, a.getColor(if (t.startedAt > 0) R.color.urgent else R.color.ink), true).apply {
            gravity = Gravity.CENTER
            background = rounded(a.getColor(R.color.card), a.pxf(20))
            isClickable = true; isFocusable = true
            setOnClickListener {
                worker.execute {
                    val now = System.currentTimeMillis()
                    try { if (t.startedAt > 0) store.endTicket(t.id, now) else store.startTicket(t.id, now) } catch (_: Exception) {}
                    a.runOnUiThread {
                        if (a.isDestroyed) return@runOnUiThread
                        if (t.startedAt <= 0L && t.minutes > 0) TicketAlarm.schedule(a, t.id, t.name, now + t.minutes * 60000L)
                        else TicketAlarm.cancel(a, t.id)
                        refresh { fillWallet(panel) }
                    }
                }
            }
            pressable()
        }, lp(0, a.px(40), 1f))
        if (t.startedAt > 0) buttons.addView(a.text("ซ่อน", 14f, a.getColor(R.color.ink), true).apply {
            gravity = Gravity.CENTER
            background = rounded(a.getColor(R.color.card), a.pxf(20))
            isClickable = true; isFocusable = true
            setOnClickListener { panel.close() }
            pressable()
        }, lp(0, a.px(40), 1f).apply { marginStart = a.px(8) })
        card.addView(buttons, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(12) })
        // The clock counts down while the sheet is open; the alarm takes over when the app is closed.
        if (t.startedAt > 0 && t.minutes > 0) {
            val tickDown = object : Runnable {
                override fun run() {
                    if (!card.isAttachedToWindow) return
                    val left = t.left(System.currentTimeMillis())
                    val secs = (left / 1000L).toInt()
                    clock.text = String.format("%d:%02d", secs / 60, secs % 60)
                    bar.value = 1f - left.toFloat() / max(1f, (t.minutes * 60000L).toFloat())
                    if (left > 0L) card.postDelayed(this, 1000L) else {
                        worker.execute { try { store.endTicket(t.id, System.currentTimeMillis()) } catch (_: Exception) {} }
                        a.runOnUiThread { if (!a.isDestroyed) refresh { fillWallet(panel) } }
                    }
                }
            }
            card.post(tickDown)
        }
        return card
    }

    private fun field(value: String, hint: String, number: Boolean): EditText = EditText(a).apply {
        setText(value)
        this.hint = hint
        setHintTextColor(a.getColor(R.color.muted))
        setTextColor(a.getColor(R.color.ink))
        textSize = 17f
        setSingleLine()
        if (number) inputType = InputType.TYPE_CLASS_NUMBER
        background = rounded(a.getColor(R.color.card), a.pxf(20))
        setPadding(a.px(16), 0, a.px(16), 0)
    }

    private fun editReward(existing: Reward?, wallet: GlassPanel?) {
        var icon = existing?.icon ?: "game"
        var minutes = existing?.minutes ?: 60
        var price = existing?.price ?: max(10, Coins.priceForDays(3, Coins.perDay(state.rows, state.now)))
        val panel = GlassPanel(a, if (existing == null) "รางวัลใหม่" else "แก้ไขรางวัล", "ตั้งชื่อ เวลา และราคาเอง", R.drawable.ic_s_gift)
        val name = field(existing?.name ?: "", "เช่น เล่นเกม", false)
        panel.body.addView(name, LinearLayout.LayoutParams(MATCH, a.px(56)).apply { topMargin = a.px(8) })

        panel.body.addView(panel.label("ไอคอน"))
        val iconRow = LinearLayout(a)
        val keys = listOf("game", "tv", "cup", "moon", "gift")
        val tiles = ArrayList<View>()
        keys.forEachIndexed { i, key ->
            val t = FrameLayout(a).apply {
                isClickable = true; isFocusable = true
                contentDescription = key
                addView(a.icon(iconFor(key), a.getColor(R.color.gold_txt), 22), FrameLayout.LayoutParams(a.px(22), a.px(22), Gravity.CENTER))
                pressable()
            }
            tiles.add(t)
            iconRow.addView(t, lp(a.px(48), a.px(48)).apply { if (i > 0) marginStart = a.px(8) })
        }
        fun paintIcons() {
            keys.forEachIndexed { i, key ->
                tiles[i].background = if (key == icon) rounded(a.getColor(R.color.gold_soft), a.pxf(16), a.px(1.5f), a.getColor(R.color.gold_dark))
                else rounded(a.getColor(R.color.card), a.pxf(16), a.px(1), a.getColor(R.color.line))
            }
        }
        keys.forEachIndexed { i, key -> tiles[i].setOnClickListener { icon = key; paintIcons(); Haptics.tick(it) } }
        paintIcons()
        panel.body.addView(iconRow, LinearLayout.LayoutParams(MATCH, WRAP))

        panel.body.addView(panel.label("เวลาที่ได้"))
        val times = listOf(0, 30, 60, 120)
        val timeRow = WrapLayout(a, a.px(8))
        val chips = ArrayList<TextView>()
        times.forEach { m ->
            val chip = a.text(if (m == 0) "ไม่กำหนด" else Clock.length(m), 14f, a.getColor(R.color.ink)).apply {
                gravity = Gravity.CENTER
                setPadding(a.px(14), a.px(9), a.px(14), a.px(9))
                isClickable = true; isFocusable = true
                pressable()
            }
            chips.add(chip)
            timeRow.addView(chip)
        }
        fun paintTimes() {
            times.forEachIndexed { i, m ->
                val on = m == minutes
                chips[i].background = if (on) rounded(a.getColor(R.color.gold_soft), a.pxf(20), a.px(1.5f), a.getColor(R.color.gold_dark))
                else rounded(a.getColor(R.color.card), a.pxf(20), a.px(1), a.getColor(R.color.line))
                chips[i].setTextColor(a.getColor(if (on) R.color.gold_txt else R.color.ink))
            }
        }
        times.forEachIndexed { i, m -> chips[i].setOnClickListener { minutes = m; paintTimes(); Haptics.tick(it) } }
        paintTimes()
        panel.body.addView(timeRow, LinearLayout.LayoutParams(MATCH, WRAP))

        panel.body.addView(panel.label("ราคา"))
        val priceCard = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(a.getColor(R.color.card), a.pxf(20))
            setPadding(a.px(14), a.px(14), a.px(14), a.px(14))
        }
        val priceText = a.text(price.toString(), 30f, a.getColor(R.color.ink), true).apply { gravity = Gravity.CENTER; leadingStar(24) }
        val advice = a.text("", 13f, a.getColor(R.color.gold_txt)).apply {
            background = rounded(a.getColor(R.color.gold_soft), a.pxf(14))
            setPadding(a.px(12), a.px(10), a.px(12), a.px(10))
            setLineSpacing(0f, 1.2f)
        }
        fun paintPrice() {
            priceText.text = price.toString()
            val rate = Coins.perDay(state.rows, state.now)
            val days = Coins.daysToAfford(price, rate)
            advice.text = if (days < 0) "ยังไม่มีสถิติพอจะบอกว่าต้องเก็บกี่วัน ติ๊กงานสักสองสามวันก่อน"
            else "เฉลี่ยเจ็ดวันที่ผ่านมาได้วันละ " + String.format("%.1f", rate) + " เหรียญ ราคานี้ต้องเก็บราว " + days + " วัน"
        }
        val stepRow = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        fun step(label: String, delta: Int): View = a.text(label, 20f, a.getColor(R.color.ink), true).apply {
            gravity = Gravity.CENTER
            background = rounded(android.graphics.Color.TRANSPARENT, a.pxf(22), a.px(1.5f), a.getColor(R.color.line))
            isClickable = true; isFocusable = true
            contentDescription = if (delta > 0) "เพิ่มราคา" else "ลดราคา"
            setOnClickListener {
                val stepBy = if (price >= 200) 50 else if (price >= 50) 10 else 5
                price = (price + delta * stepBy).coerceIn(1, 1000000)
                paintPrice(); Haptics.tick(this)
            }
            pressable()
        }
        stepRow.addView(step("−", -1), lp(a.px(44), a.px(44)))
        stepRow.addView(priceText, lp(0, WRAP, 1f))
        stepRow.addView(step("+", 1), lp(a.px(44), a.px(44)))
        priceCard.addView(stepRow, LinearLayout.LayoutParams(MATCH, WRAP))
        priceCard.addView(advice, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(10) })
        val quick = LinearLayout(a)
        listOf(3, 7, 14).forEach { d ->
            quick.addView(a.text("ประมาณ " + d + " วัน", 13f, a.getColor(R.color.ink)).apply {
                gravity = Gravity.CENTER
                background = rounded(android.graphics.Color.TRANSPARENT, a.pxf(16), a.px(1), a.getColor(R.color.line))
                isClickable = true; isFocusable = true
                setOnClickListener {
                    val rate = Coins.perDay(state.rows, state.now)
                    if (rate <= 0.01f) Toaster.show(a, "ยังไม่มีสถิติพอจะแนะนำราคา")
                    else { price = Coins.priceForDays(d, rate); paintPrice(); Haptics.tick(this) }
                }
                pressable()
            }, lp(0, a.px(32), 1f).apply { if (quick.childCount > 0) marginStart = a.px(8) })
        }
        priceCard.addView(quick, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(10) })
        paintPrice()
        panel.body.addView(priceCard, LinearLayout.LayoutParams(MATCH, WRAP))

        if (existing != null) {
            panel.body.addView(a.text("ลบรางวัลนี้", 15f, a.getColor(R.color.urgent), true).apply {
                gravity = Gravity.CENTER
                background = rounded(a.getColor(R.color.card), a.pxf(24))
                isClickable = true; isFocusable = true
                setOnClickListener {
                    worker.execute {
                        try { store.deleteReward(existing.id) } catch (_: Exception) {}
                        a.runOnUiThread { if (!a.isDestroyed) { panel.close(); refresh { wallet?.let { w -> fillWallet(w) } } } }
                    }
                }
                pressable()
            }, LinearLayout.LayoutParams(MATCH, a.px(48)).apply { topMargin = a.px(16) })
        }

        panel.action("บันทึก") {
            val title = name.text.toString().trim()
            if (title.isBlank()) { Toaster.show(a, "ตั้งชื่อรางวัลก่อน"); return@action }
            val m = minutes
            val p = price
            worker.execute {
                try { store.saveReward(existing?.id, title, icon, m, p) } catch (_: Exception) {}
                a.runOnUiThread { if (!a.isDestroyed) { panel.close(); refresh { wallet?.let { w -> fillWallet(w) } } } }
            }
        }
        panel.open()
    }

    // ---------------------------------------------------------------- settings
    fun openSettings(onChanged: () -> Unit) {
        val panel = GlassPanel(a, "ตั้งค่าโหลเหรียญ", "เปิดปิด รูปแบบ และจำนวนเหรียญ", R.drawable.ic_s_star)
        val body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        panel.body.addView(body, LinearLayout.LayoutParams(MATCH, WRAP))
        fun fill() {
            body.removeAllViews()
            // The main switch.
            val main = LinearLayout(a).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(a.getColor(R.color.card), a.pxf(24))
                setPadding(a.px(14), a.px(12), a.px(14), a.px(12))
                isClickable = true; isFocusable = true
            }
            main.addView(tile("gift", 40, a.getColor(R.color.gold_soft)))
            val mainCol = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(12), 0, a.px(8), 0) }
            mainCol.addView(a.text("โหลเหรียญ", 17f, a.getColor(R.color.ink), true))
            mainCol.addView(a.text(if (settings.on) "เปิดอยู่" else "ปิดอยู่ ข้อมูลยังอยู่ครบ", 13f, a.getColor(R.color.muted)))
            main.addView(mainCol, lp(0, WRAP, 1f))
            val sw = ToggleSwitch(a, settings.on)
            main.addView(sw)
            main.setOnClickListener {
                val next = !settings.on
                sw.set(next, true)
                Haptics.toggle(it, next)
                setSettings(settings.copy(on = next))
                onChanged()
                fill()
            }
            body.addView(main, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(8) })

            if (!settings.on) {
                body.addView(a.text("ปิดอยู่ ไม่มีอะไรถูกลบ เหรียญ " + state.earned + " ดวง รางวัล " + state.rewards.size +
                    " รายการ และประวัติยังอยู่ครบ เปิดกลับมาเมื่อไรก็ใช้ต่อได้ ระหว่างปิด ติ๊กงานไม่ได้เหรียญ และหน้าหลักไม่มีการ์ดโหล",
                    13f, a.getColor(R.color.muted)).apply {
                    background = rounded(a.getColor(R.color.tinted), a.pxf(18))
                    setPadding(a.px(14), a.px(12), a.px(14), a.px(12))
                    setLineSpacing(0f, 1.25f)
                }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(10) })
            } else {
                // Form and motion.
                val look = LinearLayout(a).apply {
                    orientation = LinearLayout.VERTICAL
                    background = rounded(a.getColor(R.color.card), a.pxf(24))
                    setPadding(a.px(14), a.px(12), a.px(14), a.px(6))
                }
                look.addView(a.text("รูปแบบ", 13f, a.getColor(R.color.muted)))
                look.addView(Segmented(a, listOf("ดาวคริสตัล", "เหรียญ"), if (settings.coinForm) 1 else 0, 40, 20, 15f) { i ->
                    setSettings(settings.copy(coinForm = i == 1)); onChanged()
                }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(6) })
                val motionRow = LinearLayout(a).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, a.px(12), 0, a.px(12))
                    isClickable = true; isFocusable = true
                }
                val mcol = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
                mcol.addView(a.text("ขยับตามเซนเซอร์", 15f, a.getColor(R.color.ink)))
                mcol.addView(a.text("เอียงหรือเขย่าเครื่อง ดาวขยับตาม", 12f, a.getColor(R.color.muted)))
                motionRow.addView(mcol, lp(0, WRAP, 1f))
                val msw = ToggleSwitch(a, settings.motion)
                motionRow.addView(msw)
                motionRow.setOnClickListener {
                    val next = !settings.motion
                    msw.set(next, true); Haptics.toggle(it, next)
                    setSettings(settings.copy(motion = next)); onChanged()
                }
                look.addView(motionRow, LinearLayout.LayoutParams(MATCH, WRAP))
                body.addView(look, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(8) })

                // How many pieces each level of P gives.
                val perP = LinearLayout(a).apply {
                    orientation = LinearLayout.VERTICAL
                    background = rounded(a.getColor(R.color.card), a.pxf(24))
                    setPadding(a.px(14), a.px(12), a.px(14), a.px(8))
                }
                perP.addView(a.text("จำนวนเหรียญต่อระดับ P", 15f, a.getColor(R.color.ink), true))
                perP.addView(a.text("นับตอนติ๊กงานเสร็จ", 12f, a.getColor(R.color.muted)))
                for (p in 0..4) {
                    val row = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = a.px(44) }
                    row.addView(a.text("P$p", 13f, a.getColor(if (p <= 1) R.color.urgent else R.color.muted), true).apply {
                        background = rounded(a.getColor(if (p <= 1) R.color.urgent_soft else R.color.surface), a.pxf(10))
                        setPadding(a.px(9), a.px(3), a.px(9), a.px(3))
                    })
                    row.addView(View(a), lp(0, 1, 1f))
                    val n = a.text(settings.perP[p].toString(), 16f, a.getColor(R.color.ink), true).apply { gravity = Gravity.CENTER }
                    fun bump(d: Int): View = a.text(if (d > 0) "+" else "−", 18f, a.getColor(R.color.ink), true).apply {
                        gravity = Gravity.CENTER
                        background = rounded(android.graphics.Color.TRANSPARENT, a.pxf(16), a.px(1), a.getColor(R.color.line))
                        isClickable = true; isFocusable = true
                        contentDescription = (if (d > 0) "เพิ่มเหรียญของ P" else "ลดเหรียญของ P") + p
                        setOnClickListener {
                            val next = settings.perP.toMutableList()
                            next[p] = (next[p] + d).coerceIn(0, CoinSettings.MAX_PER_P)
                            setSettings(settings.copy(perP = next))
                            n.text = next[p].toString()
                            Haptics.tick(this)
                        }
                        pressable()
                    }
                    row.addView(bump(-1), lp(a.px(32), a.px(32)))
                    row.addView(n, lp(a.px(36), WRAP))
                    row.addView(bump(1), lp(a.px(32), a.px(32)))
                    perP.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
                }
                body.addView(perP, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(8) })

                body.addView(linkRow("จัดการรางวัล", state.rewards.size.toString() + " รางวัล") { panel.close(); openWallet() },
                    LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(8) })
            }

            body.addView(LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(a.getColor(R.color.card), a.pxf(24))
                setPadding(a.px(14), a.px(12), a.px(14), a.px(12))
                isClickable = true; isFocusable = true
                addView(a.text("ล้างเหรียญสะสม", 15f, a.getColor(R.color.urgent), true))
                addView(a.text("ตั้งเหรียญกลับเป็น 0 เก็บรางวัลที่ตั้งไว้ ย้อนกลับไม่ได้", 12f, a.getColor(R.color.muted)))
                setOnClickListener { confirmClearCoins { onChanged(); fill() } }
                pressable(0.99f)
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(8) })
            // Clearing is always available, and says what the gentler option is first.
            body.addView(LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(a.getColor(R.color.card), a.pxf(24))
                setPadding(a.px(14), a.px(12), a.px(14), a.px(12))
                isClickable = true; isFocusable = true
                addView(a.text("ล้างข้อมูลโหลเหรียญ", 15f, a.getColor(R.color.urgent), true))
                addView(a.text("ลบเหรียญ รางวัล และประวัติทั้งหมด ย้อนกลับไม่ได้", 12f, a.getColor(R.color.muted)))
                setOnClickListener { confirmClear(panel, onChanged) }
                pressable(0.99f)
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(8) })
        }
        fill()
        panel.open()
    }

    private fun linkRow(title: String, sub: String, onClick: () -> Unit): View = LinearLayout(a).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(a.getColor(R.color.card), a.pxf(24))
        setPadding(a.px(14), a.px(12), a.px(14), a.px(12))
        isClickable = true; isFocusable = true
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(a.text(title, 15f, a.getColor(R.color.ink)))
        col.addView(a.text(sub, 12f, a.getColor(R.color.muted)))
        addView(col, lp(0, WRAP, 1f))
        addView(a.icon(R.drawable.ic_chevron, a.getColor(R.color.muted), 18).apply { rotation = -90f })
        contentDescription = "$title $sub"
        setOnClickListener { onClick() }
        pressable(0.99f)
    }

    private fun confirmClear(panel: GlassPanel, onChanged: () -> Unit) {
        GlassDialog.ask(a, "ล้างข้อมูลโหลเหรียญ", R.drawable.ic_s_trash,
            "จะลบเหรียญ " + state.earned + " ดวง รางวัล " + state.rewards.size + " รายการ และประวัติการแลกทั้งหมด ย้อนกลับไม่ได้ " +
                "ถ้าแค่ไม่อยากเห็น ให้ปิดระบบแทน ข้อมูลจะไม่หาย", "ลบทั้งหมด", danger = true) {
            worker.execute {
                try { store.clearCoinData() } catch (_: Exception) {}
                CoinSettings.markPoured(a)
                a.runOnUiThread { if (!a.isDestroyed) { panel.close(); refresh { onChanged() }; Toaster.show(a, "ล้างข้อมูลโหลเหรียญแล้ว") } }
            }
            true
        }
    }

    /** Sets the coins to zero after a confirmation. Rewards stay. Tasks that were already done do not pour back in. */
    fun confirmClearCoins(onDone: () -> Unit) {
        GlassDialog.ask(a, "ล้างเหรียญสะสม", R.drawable.ic_s_trash,
            "เหรียญที่ได้มา " + state.earned + " ดวง และยอดใช้ได้ " + state.balance + " ดวง จะกลับเป็น 0 โหลจะว่าง และประวัติการแลกจะถูกลบ " +
                "รางวัลที่ตั้งไว้ " + state.rewards.size + " รายการยังอยู่ งานที่เสร็จไปแล้วจะไม่ถูกนับเป็นเหรียญอีก ย้อนกลับไม่ได้", "ล้างเหรียญ", danger = true) {
            worker.execute {
                try { store.clearCoins() } catch (_: Exception) {}
                CoinSettings.markPoured(a)
                a.runOnUiThread { if (!a.isDestroyed) { refresh { onDone() }; Toaster.show(a, "ล้างเหรียญสะสมแล้ว") } }
            }
            true
        }
    }

    fun onPause() { sensors?.stop() }
    fun onResume() { if (jarSheet != null && settings.motion) sensors?.start() }
}
