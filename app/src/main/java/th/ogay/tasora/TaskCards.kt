package th.ogay.tasora

import android.content.Context
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/**
 * v0.6 home list. One card per top-level task; its subtasks sit inside the same card, so the card never
 * gets narrower. No connecting lines: level 1 is indented 20dp, level 2 sits on a soft block one step
 * further in, and deeper levels become a count chip that opens the task page.
 * In filter or search results every match is its own card without children.
 */
class TaskCards(
    private val toggle: (Task, Boolean) -> Unit,
    private val open: (Task) -> Unit,
    private val menu: (Task, View) -> Unit,
    private val flow: (Task) -> Unit,
    private val fold: (Task, Boolean) -> Unit
) : RecyclerView.Adapter<TaskCards.Holder>() {
    class Card(val task: Task, val nested: Boolean)

    var cards: List<Card> = emptyList()
        private set
    var blockedIds: Set<Long> = emptySet()
    var level = 1
    var overrides: Map<Long, Boolean> = emptyMap()
    var animateNext = false
    /** The task whose fold state just changed; its chevron turns and its rows rise in. */
    var lastFolded = 0L
    private var children: Map<Long, List<Task>> = emptyMap()

    init { setHasStableIds(true) }

    fun submit(next: List<Card>, tasks: List<Task>) {
        children = tasks.groupBy { it.parent }.mapValues { e -> e.value.sortedWith(compareBy<Task>({ it.position }, { it.id })) }
        cards = next
        notifyDataSetChanged()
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

    private fun meta(t: Task, done: Int, total: Int): String {
        val now = System.currentTimeMillis()
        return listOfNotNull(
            "P" + t.priority,
            t.category.ifBlank { null },
            if (t.reminder > 0) (if (!t.done && t.reminder < now) "เกินกำหนด" else When.short(t.reminder)) else null,
            if (t.id in blockedIds && !t.done) "รองานก่อนหน้า" else null,
            when (t.repeat) { 1 -> "ทุกวัน"; 7 -> "ทุกสัปดาห์"; else -> null },
            if (t.focusLock) "Focus Lock" else null,
            if (total > 0) "เสร็จ $done/$total" else null
        ).joinToString(" · ")
    }

    private fun strike(v: TextView, on: Boolean) {
        v.paintFlags = if (on) v.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG else v.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
    }

    /** 48dp (or 44dp) touch area holding a check circle; P-tasks with subtasks show a progress ring until done. */
    private fun checkArea(c: Context, t: Task, sizeDp: Int, dotDp: Int, ring: Float?): FrameLayout {
        val box = FrameLayout(c).apply {
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(c.px(sizeDp), c.px(sizeDp))
        }
        val blocked = t.id in blockedIds && !t.done
        if (ring != null && !t.done) {
            box.addView(ProgressRing(c, dotDp, 2.4f).apply { set(ring, false) }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        } else {
            box.addView(CheckDot(c, dotDp).apply { checked = t.done }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        }
        box.alpha = if (blocked) 0.5f else 1f
        box.contentDescription = (if (t.done) "ยกเลิกเสร็จ: " else if (blocked) "ยังทำไม่ได้: " else "ทำเสร็จ: ") + t.title
        box.setOnClickListener {
            if (!t.done) box.getChildAt(0)?.pop()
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
                animate().rotation(target).setInterpolator(Curves.MENU).setDuration(450).start()
            } else rotation = target
        }

    override fun onBindViewHolder(h: Holder, position: Int) {
        val card = cards[position]
        val t = card.task
        val root = h.root
        val c = root.context
        root.removeAllViews()
        val ink = c.getColor(R.color.ink)
        val muted = c.getColor(R.color.muted)
        val accent = c.getColor(R.color.accent)

        val kids = descendants(t.id)
        val doneN = kids.count { it.done }
        val has = kids.isNotEmpty()
        val opened = card.nested && has && isOpen(t, 0)
        val justFolded = lastFolded == t.id

        // Header row
        val header = LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = c.px(68)
            setPadding(c.px(6), c.px(6), c.px(4), c.px(6))
        }
        header.addView(checkArea(c, t, 48, 28, if (has) doneN.toFloat() / kids.size else null))
        val texts = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, c.px(4), c.px(4), c.px(4))
            isClickable = true
            isFocusable = true
            setOnClickListener { open(t) }
            setOnLongClickListener { menu(t, header); true }
        }
        texts.addView(c.text(t.title, 16f, if (t.done) muted else ink, true).apply {
            strike(this, t.done && !has)
        })
        texts.addView(c.text(meta(t, doneN, kids.size), 12f, muted).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        header.addView(texts, lp(0, WRAP, 1f))
        if (has) {
            header.addView(c.iconButton(R.drawable.ic_flow, muted, "ดูขั้นตอนของ " + t.title, 44, 48).apply {
                setOnClickListener { flow(t) }
            })
            if (card.nested) {
                val chev = FrameLayout(c).apply {
                    isClickable = true
                    isFocusable = true
                    contentDescription = (if (opened) "ย่องานย่อยของ " else "ขยายงานย่อยของ ") + t.title
                    addView(chevron(c, muted, 22, opened, justFolded), FrameLayout.LayoutParams(c.px(22), c.px(22), Gravity.CENTER))
                    setOnClickListener { fold(t, !opened) }
                    pressable()
                }
                header.addView(chev, lp(c.px(44), c.px(48)))
            }
        }
        header.setOnLongClickListener { menu(t, header); true }
        root.addView(header, LinearLayout.LayoutParams(MATCH, WRAP))

        if (has && !opened) {
            root.addView(LineBar(c).apply { value = doneN.toFloat() / kids.size }, LinearLayout.LayoutParams(MATCH, c.px(4)).apply {
                setMargins(c.px(60), 0, c.px(18), c.px(10))
            })
        }
        if (!opened) return

        // Subtasks, two levels at most.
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
        }
        val soft = c.getColor(R.color.soft)
        rows.forEachIndexed { i, (k, depth) ->
            val nested = depth >= 2
            val prevN = i > 0 && rows[i - 1].second >= 2
            val nextN = i < rows.size - 1 && rows[i + 1].second >= 2
            val row = LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = c.px(if (nested) 46 else 50)
                setPadding(c.px(if (nested) 2 else 24), 0, 0, 0)
                if (nested) background = GradientDrawable().apply {
                    setColor(soft)
                    val top = if (prevN) 0f else c.pxf(16)
                    val bottom = if (nextN) 0f else c.pxf(16)
                    cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
                }
            }
            row.addView(checkArea(c, k, 44, 22, null))
            row.addView(c.text(k.title, 15f, if (k.done) muted else ink).apply {
                strike(this, k.done)
                setPadding(0, c.px(6), c.px(4), c.px(6))
                isClickable = true
                isFocusable = true
                setOnClickListener { open(k) }
                setOnLongClickListener { menu(k, row); true }
            }, lp(0, WRAP, 1f))
            val sub = descendants(k.id)
            if (sub.isNotEmpty()) {
                val subDone = sub.count { it.done }
                if (depth < 2) {
                    val kOpen = isOpen(k, depth)
                    row.addView(LinearLayout(c).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(c.px(10), 0, c.px(6), 0)
                        background = rounded(c.getColor(if (kOpen) R.color.tinted else R.color.surface), c.pxf(16))
                        isClickable = true
                        isFocusable = true
                        contentDescription = (if (kOpen) "ย่องานย่อยของ " else "ขยายงานย่อยของ ") + k.title + " เสร็จ $subDone จาก ${sub.size}"
                        val tone = if (kOpen) accent else muted
                        addView(c.text("$subDone/${sub.size}", 12f, tone, true))
                        addView(chevron(c, tone, 16, kOpen, lastFolded == k.id).apply { (layoutParams as LinearLayout.LayoutParams).marginStart = c.px(2) })
                        setOnClickListener { fold(k, !kOpen) }
                        pressable()
                    }, lp(WRAP, c.px(32)).apply { marginEnd = c.px(6) })
                } else {
                    row.addView(c.text("$subDone/${sub.size} ›", 12f, accent, true).apply {
                        gravity = Gravity.CENTER
                        setPadding(c.px(10), 0, c.px(10), 0)
                        background = rounded(c.getColor(R.color.tinted), c.pxf(16))
                        isClickable = true
                        isFocusable = true
                        contentDescription = "งานย่อยของ " + k.title + " เสร็จ $subDone จาก ${sub.size} เปิดหน้าขั้นตอน"
                        setOnClickListener { flow(t) }
                        pressable()
                    }, lp(WRAP, c.px(32)).apply { marginEnd = c.px(6) })
                }
            }
            row.setOnLongClickListener { menu(k, row); true }
            box.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply {
                setMargins(if (nested) c.px(52) else 0, 0, c.px(8), 0)
            })
        }
        root.addView(box, LinearLayout.LayoutParams(MATCH, WRAP))
        if (justFolded && !Motion.reduced(c)) {
            box.alpha = 0f
            box.translationY = c.pxf(6)
            box.animate().alpha(1f).translationY(0f).setInterpolator(Curves.RISE).setDuration(320).start()
        }
    }

    class Holder(v: View) : RecyclerView.ViewHolder(v) {
        val root = v as LinearLayout
    }
}
