package th.ogay.tasora

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * v0.6 task page. Opens from the flow icon on a card. It shows overall progress, then the direct
 * subtasks as numbered stages ordered by "งานที่ต้องเสร็จก่อน", with one rail on the left:
 * blue up to the stages that can be worked on, grey after. Each stage says whether it is done,
 * workable now, or still waiting; a waiting task shows a lock and what it waits for.
 */
class TaskFlowActivity : Activity() {
    private lateinit var store: TaskStore
    private val worker = Executors.newSingleThreadExecutor()
    private var all: List<Task> = emptyList()
    private var taskId = 0L
    private val drop = DropMenu()
    private var sheet: TaskSheet? = null
    private var hideDone = false
    private val folds = HashMap<Int, Boolean>()
    private val openSubs = HashSet<Long>()
    private var popStage = -1
    private lateinit var column: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var addButton: LinearLayout
    private var navPad = 0

    private fun dp(n: Number) = px(n)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        taskId = intent.getLongExtra("id", 0L)
        store = TaskStore(this)
        val ink = getColor(R.color.ink)
        val root = FrameLayout(this).apply { setBackgroundColor(getColor(R.color.surface)) }
        column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
        }
        bar.addView(iconButton(R.drawable.ic_back, ink, "กลับ", 48, 48, 24).apply { setOnClickListener { finish() } })
        bar.addView(text("รายละเอียดงาน", 16f, ink, true).apply { setPadding(dp(4), 0, 0, 0) }, lp(0, WRAP, 1f))
        bar.addView(FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            contentDescription = "แก้ไขงาน"
            addView(icon(R.drawable.ic_s_edit, getColor(R.color.muted), 22), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            setOnClickListener { all.firstOrNull { it.id == taskId }?.let { openSheet(it, it.parent, true) } }
            pressable()
        }, lp(dp(48), dp(48)))
        column.addView(bar, LinearLayout.LayoutParams(MATCH, dp(56)))
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; clipToPadding = false }
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(16), 0, dp(16), dp(100))
        }
        scroll.addView(list, FrameLayout.LayoutParams(MATCH, WRAP))
        column.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        addButton = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = rounded(getColor(R.color.accent), pxf(28))
            isClickable = true
            isFocusable = true
            contentDescription = "เพิ่มงานย่อย"
            addView(icon(R.drawable.ic_add_line, getColor(R.color.on_accent), 22))
            addView(text("เพิ่มงานย่อย", 16f, getColor(R.color.on_accent), true).apply { setPadding(dp(10), 0, 0, 0) })
            setOnClickListener { addSubtask() }
            pressable()
        }
        root.addView(addButton, FrameLayout.LayoutParams(MATCH, dp(56), Gravity.BOTTOM).apply {
            leftMargin = dp(16); rightMargin = dp(16); bottomMargin = dp(24)
        })
        setContentView(root)

        edgeToEdge()
        root.setOnApplyWindowInsetsListener { _, ins ->
            navPad = navBottom(ins)
            column.setPadding(0, statusTop(ins), 0, 0)
            list.setPadding(dp(16), 0, dp(16), dp(100) + navPad)
            (addButton.layoutParams as FrameLayout.LayoutParams).bottomMargin = dp(24) + navPad
            addButton.requestLayout()
            ins
        }
        root.requestApplyInsets()
        load()
    }

    private fun load(after: ((List<Task>) -> Unit)? = null) {
        worker.execute {
            val next = try { store.all() } catch (_: Exception) { null }
            runOnUiThread {
                if (isDestroyed || next == null) return@runOnUiThread
                val before = all
                all = next
                if (all.none { it.id == taskId }) { finish(); return@runOnUiThread }
                after?.invoke(before)
                render()
                popStage = -1
            }
        }
    }

    private fun change(action: () -> Unit, after: ((List<Task>) -> Unit)? = null) {
        worker.execute {
            try {
                action()
                try { TaskWidget.refresh(this) } catch (_: Exception) {}
            } catch (_: Exception) {
                runOnUiThread { if (!isDestroyed) Toaster.show(this, "บันทึกไม่สำเร็จ", 96) }
            }
        }
        load(after)
    }

    private fun toggle(t: Task) {
        if (!t.done && Dependencies.blocked(all, t.id)) {
            Haptics.reject(list)
            Toaster.show(this, FlowPlan.blockedMessage(all, t), 96)
            return
        }
        val siblings = all.filter { it.parent == t.parent && it.id != t.id }
        val waiting = siblings.filter { !it.done && Dependencies.blocked(all, it.id) }.map { it.id }.toSet()
        if (t.done) Haptics.tick(list) else Haptics.confirm(list)
        change({
            store.complete(t.id, !t.done)
            store.all().firstOrNull { it.id == t.id }?.let { Reminder.schedule(this, it) }
        }) { _ ->
            val freed = all.filter { it.id in waiting && !Dependencies.blocked(all, it.id) }
            if (freed.isNotEmpty()) {
                val kids = all.filter { it.parent == freed[0].parent }.associateBy { it.id }
                popStage = FlowPlan.stageOf(kids, freed[0])
                Haptics.confirm(list)
                Toaster.show(this, "ปลดล็อก " + freed[0].title + " แล้ว", 96)
            }
        }
    }

    /** Adding the first subtask is direct. After that the person says where it goes: the next stage, or beside the last one. */
    private fun addSubtask() {
        val stages = FlowPlan.stages(all, taskId)
        if (stages.isEmpty()) { openSheet(null, taskId, false); return }
        val last = stages.last()
        val tail = last.tasks.lastOrNull { it.repeat == 0 }
        val items = ArrayList<DropMenu.Item>()
        val actions = ArrayList<() -> Unit>()
        if (tail != null) {
            items.add(DropMenu.Item("ต่อเป็นขั้นที่ " + (last.number + 1), R.drawable.ic_flow))
            actions.add { openSheet(null, taskId, false, tail.id) }
        }
        items.add(DropMenu.Item(if (last.number == 1) "ทำได้ทันที (ขั้นที่ 1)" else "ทำพร้อมกันในขั้นที่ " + last.number, R.drawable.ic_add_line))
        actions.add { openSheet(null, taskId, false, last.tasks.first().prerequisite) }
        drop.show(addButton, "เพิ่มงานย่อย", items, -1) { i -> actions[i]() }
    }

    /** [pre] is the sibling a new subtask waits for. It decides which stage the subtask lands in. */
    private fun openSheet(task: Task?, parent: Long, full: Boolean, pre: Long = 0L) {
        if (sheet?.isOpen == true) return
        sheet = TaskSheet(this, drop, task, parent, TaskSaving.categories(all), full, { v ->
            TaskSaving.problem(all, task, v, Protect.load(this)) ?: run {
                TaskSaving.askNotifications(this, v)
                change({
                    val id = TaskSaving.write(this, store, task, parent, v)
                    if (task == null && pre != 0L) try { store.setPrerequisite(id, pre) } catch (_: Exception) {}
                })
                if (task == null) Toaster.show(this, "เพิ่ม \"" + v.title + "\" แล้ว", 96)
                null
            }
        }, { sheet = null }, others = all).also { it.open() }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (Overlays.back(this)) return
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onPause() { drop.dismiss(false); super.onPause() }
    override fun onDestroy() { worker.execute { store.close() }; worker.shutdown(); super.onDestroy() }

    // ---------------------------------------------------------------- page

    private fun chip(label: String, bg: Int, fg: Int, medium: Boolean) = text(label, 12f, fg, medium).apply {
        gravity = Gravity.CENTER
        height = dp(28)
        setPadding(dp(12), 0, dp(12), 0)
        background = rounded(bg, pxf(14))
    }

    private fun render() {
        val task = all.firstOrNull { it.id == taskId } ?: return
        list.removeAllViews()
        val ink = getColor(R.color.ink)
        val muted = getColor(R.color.muted)
        val accent = getColor(R.color.accent)
        val card = getColor(R.color.card)
        val line = getColor(R.color.line)
        val names = listOf("P0 ด่วนที่สุด", "P1 สูง", "P2 ปกติ", "P3 ต่ำ", "P4 ภายหลัง")

        list.addView(text(task.title, 24f, ink, true), LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(4), dp(4), dp(4), dp(8)) })
        val chips = WrapLayout(this, dp(6))
        val hot = task.priority <= 1
        chips.addView(chip(names[task.priority.coerceIn(0, 4)], getColor(if (hot) R.color.urgent_soft else R.color.tinted), getColor(if (hot) R.color.urgent else R.color.accent), true))
        if (task.category.isNotBlank()) chips.addView(chip(task.category, card, ink, false))
        if (task.hasRange()) chips.addView(chip(When.range(task.start, task.end), card, ink, false).apply {
            val d = getDrawable(R.drawable.ic_s_clock)?.mutate()
            d?.setBounds(0, 0, dp(13), dp(13))
            setCompoundDrawablesRelative(d, null, null, null)
            compoundDrawablePadding = dp(4)
            compoundDrawableTintList = android.content.res.ColorStateList.valueOf(muted)
        })
        else if (task.reminder > 0) chips.addView(chip("ส่ง " + When.short(task.reminder), card, ink, false).apply {
            val d = getDrawable(R.drawable.ic_s_clock)?.mutate()
            d?.setBounds(0, 0, dp(13), dp(13))
            setCompoundDrawablesRelative(d, null, null, null)
            compoundDrawablePadding = dp(4)
            compoundDrawableTintList = android.content.res.ColorStateList.valueOf(muted)
        })
        list.addView(chips, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(4), 0, dp(4), dp(14)) })

        // v0.10: why and final scene, for top-level tasks.
        if (task.parent == 0L) {
            list.addView(Why.pageCards(this, task.why, task.scene, Goal.load(this)) {
                WhySheet(this, task.title, task.why, task.scene) { w, sc -> change({ store.setWhy(task.id, w, sc) }) }.open()
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(14) })
        }

        // Summary card: ring, counts and one segment per stage.
        val everything = FlowPlan.descendants(all, taskId)
        val doneN = everything.count { it.done }
        val total = everything.size
        val stages = FlowPlan.stages(all, taskId)
        val summary = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = rounded(card, pxf(24))
        }
        val ringBox = FrameLayout(this)
        ringBox.addView(ProgressRing(this, 72, 7f).apply { set(if (total == 0) 0f else doneN.toFloat() / total, true) })
        val pct = if (total == 0) 0 else (doneN * 100f / total).roundToInt()
        ringBox.addView(text("$pct%", 17f, ink, true).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(MATCH, MATCH))
        summary.addView(ringBox, lp(dp(72), dp(72)))
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        info.addView(text(if (total == 0) "ยังไม่มีงานย่อย" else "เสร็จ $doneN จาก $total งานย่อย", 16f, ink, true))
        val active = stages.filter { it.state == FlowPlan.ACTIVE }.map { it.number }
        val now = when {
            stages.isEmpty() -> "แตะเพิ่มงานย่อยเพื่อเริ่ม"
            active.isNotEmpty() -> "ทำได้ตอนนี้: ขั้นที่ " + active.joinToString(" และ ") + " จาก " + stages.size + " ขั้น"
            stages.all { it.state == FlowPlan.DONE } -> "เสร็จครบทุกขั้นแล้ว"
            else -> "ยังไม่มีงานที่เริ่มได้"
        }
        info.addView(text(now, 13f, muted).apply { setPadding(0, dp(2), 0, 0) })
        if (stages.isNotEmpty()) {
            val segs = LinearLayout(this)
            stages.forEachIndexed { i, s ->
                val color = when (s.state) { FlowPlan.DONE -> accent; FlowPlan.ACTIVE -> getColor(R.color.stage_active); else -> line }
                segs.addView(View(this).apply { background = rounded(color, pxf(3)) }, lp(0, dp(6), 1f).apply { if (i > 0) marginStart = dp(4) })
            }
            info.addView(segs, LinearLayout.LayoutParams(MATCH, dp(6)).apply { topMargin = dp(10) })
        }
        summary.addView(info, lp(0, WRAP, 1f).apply { marginStart = dp(16) })
        list.addView(summary, LinearLayout.LayoutParams(MATCH, WRAP))

        // Section header with the hide-done toggle.
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(text("ขั้นตอนการทำงาน", 18f, ink, true), lp(0, WRAP, 1f))
        head.addView(text("ซ่อนที่เสร็จแล้ว", 13f, if (hideDone) getColor(R.color.on_accent) else ink).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), 0, dp(14), 0)
            background = if (hideDone) rounded(accent, pxf(18), dp(1), accent) else rounded(card, pxf(18), dp(1), line)
            isClickable = true
            isFocusable = true
            isSelected = hideDone
            contentDescription = "ซ่อนที่เสร็จแล้ว, " + if (hideDone) "เปิด" else "ปิด"
            setOnClickListener { hideDone = !hideDone; render() }
            pressable()
        }, lp(WRAP, dp(36)))
        list.addView(head, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(4), dp(22), dp(4), dp(10)) })

        stages.forEachIndexed { i, s ->
            val next = stages.getOrNull(i + 1)
            list.addView(stageBlock(s, next?.state, i == stages.lastIndex), LinearLayout.LayoutParams(MATCH, WRAP))
        }
    }

    private fun stageBlock(s: FlowPlan.Stage, nextState: Int?, last: Boolean): View {
        val ink = getColor(R.color.ink)
        val muted = getColor(R.color.muted)
        val accent = getColor(R.color.accent)
        val n = s.number
        val block = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
            setPadding(0, 0, 0, dp(14))
        }
        if (!last) {
            block.addView(View(this).apply {
                background = rounded(getColor(if (nextState != FlowPlan.LOCKED) R.color.accent else R.color.line), pxf(1))
            }, FrameLayout.LayoutParams(dp(2), MATCH).apply { leftMargin = dp(17); topMargin = dp(38); bottomMargin = -dp(4) })
        }
        if (s.state == FlowPlan.ACTIVE) {
            block.addView(PulseView(this), FrameLayout.LayoutParams(dp(52), dp(52)).apply { leftMargin = -dp(8); topMargin = -dp(6) })
        }
        val node = FrameLayout(this).apply {
            background = when (s.state) {
                FlowPlan.DONE -> rounded(accent, pxf(16), dp(2), accent)
                FlowPlan.ACTIVE -> rounded(getColor(R.color.card), pxf(16), dp(2), accent)
                else -> rounded(getColor(R.color.card), pxf(16), dp(2), getColor(R.color.line))
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        when (s.state) {
            FlowPlan.DONE -> node.addView(icon(R.drawable.ic_check_bold, getColor(R.color.on_accent), 18), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
            FlowPlan.ACTIVE -> node.addView(text(n.toString(), 13f, accent, true).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(MATCH, MATCH))
            else -> node.addView(icon(R.drawable.ic_lock, muted, 15), FrameLayout.LayoutParams(dp(15), dp(15), Gravity.CENTER))
        }
        block.addView(node, FrameLayout.LayoutParams(dp(32), dp(32)).apply { leftMargin = dp(2); topMargin = dp(4) })
        if (popStage == n && !Motion.reduced(this)) {
            node.scaleX = 0.6f
            node.scaleY = 0.6f
            node.animate().scaleX(1f).scaleY(1f).setInterpolator(Curves.MENU).setDuration(500).start()
        }

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val doneCount = s.tasks.count { it.done }
        val folded = folds[n] ?: (s.state == FlowPlan.DONE)
        val stateText = when (s.state) { FlowPlan.DONE -> "เสร็จแล้ว"; FlowPlan.ACTIVE -> "ทำได้ตอนนี้"; else -> "ยังต้องรอ" }
        val sub = if (s.state == FlowPlan.DONE) s.tasks.size.toString() + " งาน เสร็จครบ"
            else (if (s.tasks.size > 1) "ทำพร้อมกันได้ " + s.tasks.size + " งาน " else s.tasks.size.toString() + " งาน ") + "เสร็จ $doneCount จาก ${s.tasks.size}"
        val headRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(40)
            setPadding(dp(4), 0, dp(4), 0)
            isClickable = true
            isFocusable = true
            contentDescription = "ขั้นที่ $n $stateText $sub, " + if (folded) "ย่ออยู่" else "ขยายอยู่"
            val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            line.addView(text("ขั้นที่ $n", 15f, ink, true))
            val (pillBg, pillFg) = when (s.state) {
                FlowPlan.DONE -> getColor(R.color.tinted) to accent
                FlowPlan.ACTIVE -> accent to getColor(R.color.on_accent)
                else -> getColor(R.color.surface) to muted
            }
            line.addView(text(stateText, 12f, pillFg, true).apply {
                gravity = Gravity.CENTER
                height = dp(22)
                setPadding(dp(9), 0, dp(9), 0)
                background = rounded(pillBg, pxf(11))
            }, lp(WRAP, dp(22)).apply { marginStart = dp(8) })
            texts.addView(line)
            texts.addView(text(sub, 12f, muted))
            addView(texts, lp(0, WRAP, 1f))
            addView(icon(R.drawable.ic_chevron, muted, 20).apply { rotation = if (folded) 0f else 180f })
            setOnClickListener { Haptics.fold(this); folds[n] = !folded; render() }
        }
        col.addView(headRow, LinearLayout.LayoutParams(MATCH, WRAP))

        val visible = s.tasks.filter { !(hideDone && it.done) }
        if (!folded && visible.isNotEmpty()) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(getColor(R.color.card), pxf(20))
                clipToOutline = true
            }
            visible.forEachIndexed { i, k ->
                if (i > 0) box.addView(View(this).apply { setBackgroundColor(getColor(R.color.line)) }, LinearLayout.LayoutParams(MATCH, dp(1)))
                box.addView(taskRow(k), LinearLayout.LayoutParams(MATCH, WRAP))
                if (k.id in openSubs) subRows(k, box)
            }
            col.addView(box, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
            if (!Motion.reduced(this) && folds.containsKey(n)) {
                box.alpha = 0f
                box.translationY = pxf(6)
                box.animate().alpha(1f).translationY(0f).setInterpolator(Curves.RISE).setDuration(320).start()
            }
        }
        block.addView(col, FrameLayout.LayoutParams(MATCH, WRAP).apply { leftMargin = dp(48) })
        return block
    }

    private fun taskRow(k: Task): View {
        val ink = getColor(R.color.ink)
        val muted = getColor(R.color.muted)
        val accent = getColor(R.color.accent)
        val locked = !k.done && Dependencies.blocked(all, k.id)
        val subs = FlowPlan.descendants(all, k.id)
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(60)
            setPadding(dp(6), 0, 0, 0)
            alpha = if (locked) 0.7f else 1f
        }
        val check = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            contentDescription = (if (locked) "ยังทำไม่ได้: " else if (k.done) "ยกเลิกเสร็จ: " else "ทำเสร็จ: ") + k.title
            if (locked) addView(icon(R.drawable.ic_lock, muted, 22), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            else addView(CheckDot(context, 24).apply { checked = k.done }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
            setOnClickListener {
                if (!locked && !k.done) getChildAt(0)?.pop()
                toggle(k)
            }
            pressable()
        }
        row.addView(check, lp(dp(44), dp(44)))
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), dp(4), dp(8))
            isClickable = true
            isFocusable = true
            setOnClickListener { openSheet(k, k.parent, true) }
        }
        texts.addView(text(k.title, 15f, if (k.done) muted else ink).apply { strikeIf(this, k.done) })
        val wait = if (locked) FlowPlan.waitingOn(all, k) else null
        val pre = all.firstOrNull { it.id == k.prerequisite }
        val (note, tone) = when {
            locked -> "รอ " + (wait?.title ?: "งานก่อนหน้า") to muted
            subs.isNotEmpty() -> "มีงานย่อย " + subs.size + " งาน" to muted
            pre != null -> "ต่อจาก " + pre.title to muted
            k.done -> "เสร็จแล้ว" to muted
            else -> "เริ่มได้ทันที" to accent
        }
        texts.addView(text(note, 12f, tone).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            if (locked) {
                val d = getDrawable(R.drawable.ic_lock)?.mutate()
                d?.setBounds(0, 0, dp(12), dp(12))
                setCompoundDrawablesRelative(d, null, null, null)
                compoundDrawablePadding = dp(4)
                compoundDrawableTintList = android.content.res.ColorStateList.valueOf(tone)
            }
        })
        row.addView(texts, lp(0, WRAP, 1f))
        if (subs.isNotEmpty()) {
            val open = k.id in openSubs
            val tone2 = if (open) accent else muted
            row.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), 0, dp(6), 0)
                background = rounded(getColor(if (open) R.color.tinted else R.color.surface), pxf(16))
                isClickable = true
                isFocusable = true
                val d = subs.count { it.done }
                contentDescription = (if (open) "ย่องานย่อยของ " else "ขยายงานย่อยของ ") + k.title + " เสร็จ $d จาก ${subs.size}"
                addView(text("$d/${subs.size}", 12f, tone2, true))
                addView(icon(R.drawable.ic_chevron, tone2, 16).apply { rotation = if (open) 180f else 0f })
                setOnClickListener { if (open) openSubs.remove(k.id) else openSubs.add(k.id); render() }
                pressable()
            }, lp(WRAP, dp(32)).apply { marginEnd = dp(8) })
        }
        return row
    }

    /** Subtasks of a stage task, on a soft block inside the stage card. */
    private fun subRows(k: Task, box: LinearLayout) {
        val flat = ArrayList<Pair<Task, Int>>()
        fun walk(p: Long, depth: Int) {
            FlowPlan.children(all, p).forEach { flat.add(it to depth); walk(it.id, depth + 1) }
        }
        walk(k.id, 0)
        val shown = flat.filter { !(hideDone && it.first.done) }
        val soft = getColor(R.color.soft)
        shown.forEachIndexed { j, (c, depth) ->
            val kids = FlowPlan.descendants(all, c.id)
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(46)
                background = GradientDrawable().apply {
                    setColor(soft)
                    val top = if (j == 0) pxf(14) else 0f
                    val bottom = if (j == shown.lastIndex) pxf(14) else 0f
                    cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
                }
            }
            val locked = !c.done && Dependencies.blocked(all, c.id)
            row.addView(FrameLayout(this).apply {
                isClickable = true
                isFocusable = true
                contentDescription = (if (c.done) "ยกเลิกเสร็จ: " else "ทำเสร็จ: ") + c.title
                addView(CheckDot(context, 24).apply { checked = c.done }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
                alpha = if (locked) 0.5f else 1f
                setOnClickListener {
                    if (!c.done && !locked) getChildAt(0)?.pop()
                    toggle(c)
                }
                pressable()
            }, lp(dp(44), dp(44)))
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(6), dp(8), dp(6))
                isClickable = true
                isFocusable = true
                setOnClickListener { openSheet(c, c.parent, true) }
            }
            texts.addView(text(c.title, 15f, getColor(if (c.done) R.color.muted else R.color.ink)).apply { strikeIf(this, c.done) })
            if (kids.isNotEmpty()) texts.addView(text("งานย่อย " + kids.count { it.done } + "/" + kids.size, 12f, getColor(R.color.muted)))
            row.addView(texts, lp(0, WRAP, 1f))
            box.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply {
                setMargins(dp(44 + min(depth, 1) * 14), 0, dp(8), if (j == shown.lastIndex) dp(8) else 0)
            })
        }
    }

    private fun strikeIf(v: TextView, on: Boolean) {
        v.paintFlags = if (on) v.paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
        else v.paintFlags and android.graphics.Paint.STRIKE_THRU_TEXT_FLAG.inv()
    }
}
