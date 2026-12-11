package th.ogay.tasora

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/**
 * v0.7 home list. One card per top-level task with its subtasks inside, so cards keep their width.
 * Header: grip, check, title with small tags, three-dot menu. Tasks with subtasks get a footer row
 * (fold, progress, task page). Subtask rows have their own grip and menu; the grip sorts rows within
 * the same parent. No connecting lines and no separator characters.
 */
class TaskCards(
    private val toggle: (Task, Boolean) -> Unit,
    private val open: (Task) -> Unit,
    private val menu: (Task, View, Boolean) -> Unit,
    private val flow: (Task) -> Unit,
    private val fold: (Task, Boolean) -> Unit,
    private val reorder: (Long, List<Long>) -> Unit,
    private val step: (Task, Int) -> Unit
) : RecyclerView.Adapter<TaskCards.Holder>() {
    class Card(val task: Task, val nested: Boolean)
    class SortUnit(val id: Long, val views: MutableList<View>)

    var cards: List<Card> = emptyList()
        private set
    var blockedIds: Set<Long> = emptySet()
    var level = 1
    var overrides: Map<Long, Boolean> = emptyMap()
    var animateNext = false
    var lastFolded = 0L
    /** Starts dragging a whole card (ItemTouchHelper); null when cards cannot be reordered. */
    var cardDrag: ((RecyclerView.ViewHolder) -> Unit)? = null
    var dropMenu: DropMenu? = null
    /** False while the list is sorted by priority: the stored order would not show. */
    var sortable = true
    /** v0.12 sleep, for the red "ซ้อนช่วงนอน" tag. */
    var guard: Protect = Protect()
    private var children: Map<Long, List<Task>> = emptyMap()
    private var all: List<Task> = emptyList()
    private val upId = View.generateViewId()
    private val downId = View.generateViewId()

    init { setHasStableIds(true) }

    fun submit(next: List<Card>, tasks: List<Task>) {
        children = tasks.groupBy { it.parent }.mapValues { e -> e.value.sortedWith(compareBy<Task>({ it.position }, { it.id })) }
        all = tasks
        cards = next
        notifyDataSetChanged()
    }

    fun moveCard(from: Int, to: Int) {
        val list = cards.toMutableList()
        list.add(to, list.removeAt(from))
        cards = list
        notifyItemMoved(from, to)
    }

    fun isOpen(t: Task, depth: Int): Boolean = overrides[t.id] ?: (depth < level)

    private fun descendants(id: Long): List<Task> {
        val out = ArrayList<Task>()
        fun walk(p: Long) { children[p].orEmpty().forEach { out.add(it); walk(it.id) } }
        walk(id)
        return out
    }

    override fun getItemId(position: Int) = cards[position].task.id
    override fun getItemCount() = cards.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val c = parent.context
        val root = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(c.getColor(R.color.card), c.pxf(24))
            clipToOutline = true
            layoutParams = RecyclerView.LayoutParams(MATCH, WRAP).apply { bottomMargin = c.px(10) }
        }
        return Holder(root)
    }

    override fun onViewAttachedToWindow(h: Holder) {
        super.onViewAttachedToWindow(h)
        val pos = h.bindingAdapterPosition
        if (!animateNext || pos < 0 || pos > 10 || Motion.reduced(h.itemView.context)) return
        val v = h.itemView
        v.animate().cancel()
        v.alpha = 0f
        v.translationY = v.context.pxf(18)
        v.animate().alpha(1f).translationY(0f).setStartDelay(pos * 35L).setDuration(420).setInterpolator(Motion.SPRING)
            .withEndAction { v.animate().setStartDelay(0) }.start()
    }

    override fun onViewRecycled(h: Holder) {
        h.itemView.animate().cancel()
        h.itemView.alpha = 1f
        h.itemView.translationY = 0f
        super.onViewRecycled(h)
    }

    // ---------------------------------------------------------------- small parts

    private fun strike(v: TextView, on: Boolean) {
        v.paintFlags = if (on) v.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG else v.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
    }

    private fun tag(c: Context, text: String, icon: Int = 0, color: Int = c.getColor(R.color.muted), pill: Int = 0): TextView =
        c.text(text, 12f, color, pill != 0).apply {
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            if (pill != 0) {
                background = rounded(pill, c.pxf(10))
                setPadding(c.px(10), 0, c.px(10), 0)
                height = c.px(24)
            }
            if (icon != 0) {
                val d = c.getDrawable(icon)?.mutate()
                d?.setBounds(0, 0, c.px(13), c.px(13))
                setCompoundDrawablesRelative(d, null, null, null)
                compoundDrawablePadding = c.px(4)
                compoundDrawableTintList = ColorStateList.valueOf(color)
            }
        }

    /** v0.11 tags for an appointment: the purple "นัด", its time, and how long until it starts. */
    private fun apptTags(c: Context, t: Task): View {
        val wrap = WrapLayout(c, c.px(8))
        val now = System.currentTimeMillis()
        val ap = c.getColor(R.color.appt)
        val soft = c.getColor(R.color.appt_soft)
        wrap.addView(tag(c, "นัด", color = ap, pill = soft))
        if (t.category.isNotBlank()) wrap.addView(tag(c, t.category))
        if (t.hasRange()) {
            if (t.allDay) wrap.addView(tag(c, Clock.dayLabel(Clock.dayOf(t.start)) + " ทั้งวัน", R.drawable.ic_s_appt))
            else wrap.addView(tag(c, When.range(t.start, t.end), R.drawable.ic_s_clock))
            val today = Clock.dayOf(now) == Clock.dayOf(t.start)
            val days = Ahead.days(Clock.dayOf(now), Clock.dayOf(t.start))
            when {
                t.end <= now -> wrap.addView(tag(c, "ผ่านไปแล้ว"))
                !t.allDay && now >= t.start -> wrap.addView(tag(c, "ถึงเวลานัดแล้ว", color = ap, pill = soft))
                !t.allDay && today -> wrap.addView(tag(c, "อีก " + Clock.length(((t.start - now + 59999) / 60000).toInt()), color = ap, pill = soft))
                // v0.14: an appointment on a later day says how many days are left.
                days >= 1 -> wrap.addView(tag(c, Ahead.until(now, t.start, t.allDay), color = ap, pill = soft))
            }
        }
        when (t.repeat) {
            1 -> wrap.addView(tag(c, "ทุกวัน", R.drawable.ic_s_repeat))
            7 -> wrap.addView(tag(c, "ทุกสัปดาห์", R.drawable.ic_s_repeat))
            365 -> wrap.addView(tag(c, "ทุกปี", R.drawable.ic_s_repeat))
        }
        return wrap
    }

    /** v0.15 tags for a deadline: the amber "เดตไลน์", when it is due, and how long is left (red once it is late). */
    private fun deadlineTags(c: Context, t: Task): View {
        val wrap = WrapLayout(c, c.px(8))
        val now = System.currentTimeMillis()
        val dl = c.getColor(R.color.dl_txt)
        val soft = c.getColor(R.color.dl_soft)
        wrap.addView(tag(c, "เดตไลน์", color = dl, pill = soft))
        if (t.category.isNotBlank()) wrap.addView(tag(c, t.category))
        if (t.reminder > 0) wrap.addView(tag(c, Deadline.dueLabel(t), R.drawable.ic_s_hourglass))
        if (t.done || t.reminder <= 0) return wrap
        if (t.id in blockedIds) wrap.addView(tag(c, "รองานก่อนหน้า", R.drawable.ic_lock))
        val left = Ahead.dueIn(now, t)
        val days = Ahead.days(Clock.dayOf(now), Clock.dayOf(t.reminder))
        when {
            Deadline.overdue(t, now) -> wrap.addView(tag(c, left.replace("เลย ", "เลยกำหนด "), color = c.getColor(R.color.urgent), pill = c.getColor(R.color.urgent_soft)))
            days <= 0 -> wrap.addView(tag(c, left, color = c.getColor(R.color.on_accent), pill = c.getColor(R.color.dl)))
            else -> wrap.addView(tag(c, left, color = dl, pill = soft))
        }
        return wrap
    }

    /** Tags under a card title in place of separator characters. */
    private fun tags(c: Context, t: Task): View {
        if (t.isAppointment) return apptTags(c, t)
        if (t.isDeadline) return deadlineTags(c, t)
        val wrap = WrapLayout(c, c.px(8))
        val now = System.currentTimeMillis()
        val hot = t.priority <= 1
        wrap.addView(tag(c, "P" + t.priority, color = c.getColor(if (hot) R.color.urgent else R.color.muted),
            pill = c.getColor(if (hot) R.color.urgent_soft else R.color.surface)))
        if (t.category.isNotBlank()) wrap.addView(tag(c, t.category))
        if (t.hasRange()) {
            // v0.9: the time range; while it is on, "กำลังทำ" with the minutes left.
            when {
                !t.done && t.end <= now -> wrap.addView(tag(c, "เลยเวลา " + When.range(t.start, t.end), R.drawable.ic_s_alert, c.getColor(R.color.urgent)))
                else -> wrap.addView(tag(c, When.range(t.start, t.end), R.drawable.ic_s_clock))
            }
            if (!t.done && now >= t.start && now < t.end)
                wrap.addView(tag(c, "กำลังทำ เหลือ " + Clock.length(((t.end - now + 59999) / 60000).toInt()), color = c.getColor(R.color.accent), pill = c.getColor(R.color.tinted)))
            val sleep = if (t.done) 0 else guard.clash(t)
            if (sleep > 0) wrap.addView(tag(c, "ซ้อนช่วงนอน " + Clock.length(sleep), R.drawable.ic_s_moon, c.getColor(R.color.urgent), c.getColor(R.color.urgent_soft)))
        } else if (t.reminder > 0) {
            if (!t.done && t.reminder < now) wrap.addView(tag(c, "เกินกำหนด", R.drawable.ic_s_alert, c.getColor(R.color.urgent)))
            else wrap.addView(tag(c, When.short(t.reminder), R.drawable.ic_s_bell))
        }
        if (t.id in blockedIds && !t.done) wrap.addView(tag(c, "รองานก่อนหน้า", R.drawable.ic_lock))
        when (t.repeat) {
            1 -> wrap.addView(tag(c, "ทุกวัน", R.drawable.ic_s_repeat))
            7 -> wrap.addView(tag(c, "ทุกสัปดาห์", R.drawable.ic_s_repeat))
        }
        if (t.focusLock) wrap.addView(tag(c, "Focus Lock", R.drawable.ic_s_pin))
        return wrap
    }

    private fun checkArea(c: Context, t: Task, w: Int, h: Int, dot: Int, ring: Float?): FrameLayout {
        val box = FrameLayout(c).apply {
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(c.px(w), c.px(h))
        }
        if (t.isAppointment) {
            // No tick ring: an appointment is not something to finish. Tapping opens it.
            box.addView(FrameLayout(c).apply {
                background = rounded(c.getColor(R.color.appt_soft), c.pxf(dot / 2f))
                addView(c.icon(R.drawable.ic_s_appt, c.getColor(R.color.appt), (dot * 0.6f).toInt()), FrameLayout.LayoutParams(c.px(dot * 0.6f), c.px(dot * 0.6f), Gravity.CENTER))
            }, FrameLayout.LayoutParams(c.px(dot), c.px(dot), Gravity.CENTER))
            box.contentDescription = "เปิดนัด " + t.title
            box.setOnClickListener { open(t) }
            box.pressable()
            return box
        }
        val waiting = t.id in blockedIds && !t.done
        when {
            ring != null && !t.done -> box.addView(ProgressRing(c, dot, 2.4f).apply { set(ring, false) }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
            waiting && ring == null -> box.addView(c.icon(R.drawable.ic_lock, c.getColor(R.color.muted), 20), FrameLayout.LayoutParams(c.px(20), c.px(20), Gravity.CENTER))
            else -> box.addView(CheckDot(c, dot).apply {
                checked = t.done
                if (t.isDeadline && !t.done) tint(c.getColor(if (Deadline.overdue(t, System.currentTimeMillis())) R.color.urgent else R.color.dl))
            }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        }
        box.contentDescription = (if (t.done) "ยกเลิกเสร็จ " else if (waiting) "ยังทำไม่ได้ " else "ทำเสร็จ ") + t.title
        box.setOnClickListener {
            if (!t.done && !waiting) box.getChildAt(0)?.pop()
            toggle(t, !t.done)
        }
        box.pressable()
        return box
    }

    private fun chevron(c: Context, tint: Int, sizeDp: Int, open: Boolean, animate: Boolean): View =
        c.icon(R.drawable.ic_chevron, tint, sizeDp).apply {
            val target = if (open) 180f else 0f
            if (animate && !Motion.reduced(c)) {
                rotation = 180f - target
                animate().rotation(target).setInterpolator(Motion.SPRING).setDuration(520).start()
            } else rotation = target
        }

    private fun grip(c: Context, w: Int, h: Int, label: String): FrameLayout = FrameLayout(c).apply {
        contentDescription = label
        addView(c.icon(R.drawable.ic_grip, c.getColor(R.color.muted), 16), FrameLayout.LayoutParams(c.px(16), c.px(22), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(c.px(w), c.px(h))
    }

    private fun moreButton(c: Context, t: Task, w: Int, h: Int): View = FrameLayout(c).apply {
        isClickable = true
        isFocusable = true
        contentDescription = "เมนูของ " + t.title
        addView(c.icon(R.drawable.ic_more_v, c.getColor(R.color.muted), 22), FrameLayout.LayoutParams(c.px(22), c.px(22), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(c.px(w), c.px(h))
        val m = dropMenu
        if (m != null) menuPress(m) { v, held -> menu(t, v, held) }
        else {
            setOnClickListener { v -> menu(t, v, false) }
            pressable()
        }
    }

    /** TalkBack can still move a task up or down without dragging. */
    private fun moveActions(v: View, t: Task) {
        v.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(upId, "ย้ายขึ้น"))
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(downId, "ย้ายลง"))
            }
            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                if (action == upId) { step(t, -1); return true }
                if (action == downId) { step(t, 1); return true }
                return super.performAccessibilityAction(host, action, args)
            }
        }
    }

    // ---------------------------------------------------------------- bind

    override fun onBindViewHolder(h: Holder, position: Int) {
        val card = cards[position]
        val t = card.task
        val root = h.root
        val c = root.context
        root.removeAllViews()
        root.foreground = null
        val ink = c.getColor(R.color.ink)
        val muted = c.getColor(R.color.muted)
        val accent = c.getColor(R.color.accent)

        val kids = descendants(t.id)
        val doneN = kids.count { it.done }
        val has = kids.isNotEmpty()
        val opened = card.nested && has && isOpen(t, 0)
        val justFolded = lastFolded == t.id

        val header = LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = c.px(68)
            setPadding(0, c.px(6), c.px(8), c.px(6))
        }
        val g = grip(c, 28, 52, "ลากเพื่อย้ายลำดับ " + t.title).apply { setPadding(c.px(6), 0, 0, 0) }
        if (cardDrag != null && card.nested && sortable) {
            g.setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                    Haptics.dragStart(g)
                    cardDrag?.invoke(h)
                }
                true
            }
        } else g.alpha = 0.35f
        header.addView(g)
        header.addView(checkArea(c, t, 44, 48, 28, if (has) doneN.toFloat() / kids.size else null))
        val texts = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.px(6), c.px(6), c.px(8), c.px(6))
            isClickable = true
            isFocusable = true
            setOnClickListener { open(t) }
        }
        texts.addView(c.text(t.title, 16f, if (t.done) muted else ink, true).apply { strike(this, t.done && !has) })
        root.alpha = if (t.isAppointment && t.hasRange() && t.end <= System.currentTimeMillis()) 0.55f else 1f
        texts.addView(tags(c, t), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = c.px(3) })
        header.addView(texts, lp(0, WRAP, 1f))
        header.addView(moreButton(c, t, 44, 48))
        texts.setOnLongClickListener { menu(t, header, false); true }
        moveActions(header, t)
        root.addView(header, LinearLayout.LayoutParams(MATCH, WRAP))

        if (has) {
            root.addView(View(c).apply { setBackgroundColor(c.getColor(R.color.line)) }, LinearLayout.LayoutParams(MATCH, c.px(1)).apply { marginStart = c.px(16) })
            val foot = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(c.px(16), 0, 0, 0) }
            val area = LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                isClickable = card.nested
                isFocusable = card.nested
                contentDescription = (if (opened) "ย่องานย่อย " else "ขยายงานย่อย ") + "เสร็จ $doneN จาก ${kids.size}"
                if (card.nested) addView(chevron(c, muted, 18, opened, justFolded))
                addView(c.text("งานย่อย เสร็จ $doneN จาก ${kids.size}", 13f, muted).apply {
                    setPadding(if (card.nested) c.px(8) else 0, 0, c.px(8), 0)
                    maxLines = 1
                })
                addView(LineBar(c).apply { value = doneN.toFloat() / kids.size }, lp(0, c.px(4), 1f).apply { marginEnd = c.px(4) })
                if (card.nested) {
                    setOnClickListener { Haptics.fold(this); fold(t, !opened) }
                    pressable(0.99f)
                }
            }
            foot.addView(area, lp(0, c.px(44), 1f))
            foot.addView(c.iconButton(R.drawable.ic_flow, muted, "ดูขั้นตอนของ " + t.title, 44, 44, 20).apply { setOnClickListener { flow(t) } })
            root.addView(foot, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        if (!opened) return

        // Subtasks, two levels at most. Each parent's rows form one sortable group.
        val rows = ArrayList<Pair<Task, Int>>()
        fun walk(list: List<Task>, depth: Int) {
            list.forEach { k ->
                rows.add(k to depth)
                val sub = children[k.id]
                if (sub != null && depth < 2 && isOpen(k, depth)) walk(sub, depth + 1)
            }
        }
        walk(children[t.id].orEmpty(), 1)
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, c.px(8))
            clipChildren = false
        }
        val groups = LinkedHashMap<Long, MutableList<SortUnit>>()
        var lastTop: SortUnit? = null
        val soft = c.getColor(R.color.soft)
        rows.forEachIndexed { i, (k, depth) ->
            val nested = depth >= 2
            val prevN = i > 0 && rows[i - 1].second >= 2
            val nextN = i < rows.size - 1 && rows[i + 1].second >= 2
            val row = LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = c.px(if (nested) 46 else 50)
                background = if (nested) GradientDrawable().apply {
                    setColor(soft)
                    val top = if (prevN) 0f else c.pxf(16)
                    val bottom = if (nextN) 0f else c.pxf(16)
                    cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
                } else null
            }
            val rg = grip(c, 26, 44, "ลากเพื่อย้ายลำดับ " + k.title)
            row.addView(rg)
            row.addView(checkArea(c, k, 40, 44, 22, null))
            val col = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(c.px(6), c.px(6), c.px(8), c.px(6))
                isClickable = true
                isFocusable = true
                setOnClickListener { open(k) }
                setOnLongClickListener { menu(k, row, false); true }
            }
            col.addView(c.text(k.title, 15f, if (k.done) muted else ink).apply { strike(this, k.done) })
            if (k.id in blockedIds && !k.done) {
                val wait = FlowPlan.waitingOn(all, k)
                col.addView(tag(c, "รอ " + (wait?.title ?: "งานก่อนหน้า"), R.drawable.ic_lock).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
            }
            row.addView(col, lp(0, WRAP, 1f))
            val sub = descendants(k.id)
            if (sub.isNotEmpty()) {
                val subDone = sub.count { it.done }
                if (depth < 2) {
                    val kOpen = isOpen(k, depth)
                    val tone = if (kOpen) accent else muted
                    row.addView(LinearLayout(c).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(c.px(12), 0, c.px(8), 0)
                        background = rounded(c.getColor(if (kOpen) R.color.tinted else R.color.surface), c.pxf(16))
                        isClickable = true
                        isFocusable = true
                        contentDescription = (if (kOpen) "ย่องานย่อยของ " else "ขยายงานย่อยของ ") + k.title + " เสร็จ $subDone จาก ${sub.size}"
                        addView(c.text("$subDone/${sub.size}", 12f, tone, true))
                        addView(chevron(c, tone, 16, kOpen, lastFolded == k.id))
                        setOnClickListener { Haptics.fold(this); fold(k, !kOpen) }
                        pressable()
                    }, lp(WRAP, c.px(32)))
                } else {
                    row.addView(c.text("$subDone/${sub.size}", 12f, accent, true).apply {
                        gravity = Gravity.CENTER
                        setPadding(c.px(12), 0, c.px(12), 0)
                        background = rounded(c.getColor(R.color.tinted), c.pxf(16))
                        val d = c.getDrawable(R.drawable.ic_flow)?.mutate()
                        d?.setBounds(0, 0, c.px(14), c.px(14))
                        setCompoundDrawablesRelative(d, null, null, null)
                        compoundDrawablePadding = c.px(4)
                        compoundDrawableTintList = ColorStateList.valueOf(accent)
                        isClickable = true
                        isFocusable = true
                        contentDescription = "งานย่อยของ " + k.title + " เสร็จ $subDone จาก ${sub.size} เปิดหน้าขั้นตอน"
                        setOnClickListener { flow(t) }
                        pressable()
                    }, lp(WRAP, c.px(32)))
                }
            }
            row.addView(moreButton(c, k, 40, 44))
            moveActions(row, k)
            box.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(c.px(if (nested) 30 else 10), 0, c.px(6), 0) })

            // Sorting units: a level-1 row carries its open level-2 rows with it.
            val unit = SortUnit(k.id, mutableListOf(row))
            groups.getOrPut(k.parent) { ArrayList() }.add(unit)
            if (!nested) lastTop = unit else lastTop?.views?.add(row)
            rowDrag(rg, box, groups, k.parent, k.id)
        }
        root.addView(box, LinearLayout.LayoutParams(MATCH, WRAP))
        if (justFolded && !Motion.reduced(c)) {
            box.alpha = 0f
            box.translationY = c.pxf(6)
            box.animate().alpha(1f).translationY(0f).setInterpolator(Curves.RISE).setDuration(320).start()
        }
    }

    /** Drag a subtask row by its grip; rows of the same parent move aside with a spring. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun rowDrag(handle: View, box: LinearLayout, groups: Map<Long, List<SortUnit>>, parent: Long, id: Long) {
        var y0 = 0f
        var from = -1
        var target = -1
        var tops = FloatArray(0)
        var heights = FloatArray(0)
        handle.setOnTouchListener { v, e ->
            val units = groups[parent] ?: return@setOnTouchListener false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    from = units.indexOfFirst { it.id == id }
                    if (from < 0) return@setOnTouchListener false
                    target = from
                    y0 = e.rawY
                    tops = FloatArray(units.size) { units[it].views.first().top.toFloat() }
                    heights = FloatArray(units.size) { (units[it].views.last().bottom - units[it].views.first().top).toFloat() }
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    units[from].views.forEach { r -> r.outlineProvider = null; r.translationZ = 1f }
                    val first = units[from].views.first()
                    val ctx = first.context
                    first.background = rounded(ctx.getColor(R.color.card), ctx.pxf(16), ctx.px(1.5f), ctx.getColor(R.color.accent))
                    Haptics.dragStart(v)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (from < 0) return@setOnTouchListener true
                    val dy = e.rawY - y0
                    units[from].views.forEach { it.translationY = dy }
                    val mid = tops[from] + heights[from] / 2 + dy
                    var t = 0
                    for (j in units.indices) if (j != from && tops[j] + heights[j] / 2 < mid) t++
                    if (t != target) {
                        target = t
                        Haptics.segment(v)
                        for (j in units.indices) {
                            if (j == from) continue
                            val shift = when {
                                from < target && j in (from + 1)..target -> -heights[from]
                                from > target && j in target until from -> heights[from]
                                else -> 0f
                            }
                            units[j].views.forEach { it.animate().translationY(shift).setInterpolator(Curves.SHEET).setDuration(320).start() }
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (from < 0) return@setOnTouchListener true
                    Haptics.dragEnd(v)
                    val f = from
                    val tg = target
                    from = -1
                    val ids = units.map { it.id }.toMutableList()
                    if (tg != f && e.actionMasked == MotionEvent.ACTION_UP) {
                        var offset = 0f
                        if (tg > f) for (j in f + 1..tg) offset += heights[j] else for (j in tg until f) offset -= heights[j]
                        ids.add(tg, ids.removeAt(f))
                        units[f].views.forEach { it.animate().translationY(offset).setInterpolator(Curves.EASE).setDuration(160).start() }
                        box.postDelayed({ reorder(parent, ids) }, 170)
                    } else {
                        units.forEach { u -> u.views.forEach { it.animate().translationY(0f).setInterpolator(Curves.SHEET).setDuration(320).start() } }
                        box.postDelayed({ reorder(parent, ids) }, 330)
                    }
                }
            }
            true
        }
    }

    class Holder(v: View) : RecyclerView.ViewHolder(v) {
        val root = v as LinearLayout
    }
}
