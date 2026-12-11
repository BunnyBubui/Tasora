package th.ogay.tasora

import android.app.Activity
import android.content.Context
import android.graphics.Rect
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.max
import kotlin.math.min

/** A glass card that takes every touch so the finger can scrub across its rows. */
private class ScrubCard(c: Context) : FrameLayout(c) {
    var scrub = true
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = scrub
}

/**
 * v0.7 dropdown in the Lumora style. It is drawn inside the activity, not in a popup window, so there is no
 * shadow to be clipped: the page behind dims slightly and blurs instead. The card grows from the control like
 * a drop of liquid and sinks back into it when closed. Rows carry icons.
 * While a finger is down the highlight is glued to it; outside the card the highlight fades and lifting there
 * picks nothing (the menu stays open). Lists too long for the screen scroll and are picked by tapping.
 */
class DropMenu {
    class Item(val label: String, val icon: Int = 0, val danger: Boolean = false)

    private var layer: FrameLayout? = null
    private var card: View? = null
    private var tracker: ((Float, Float, Int) -> Unit)? = null
    private var onClosed: (() -> Unit)? = null
    private var activity: Activity? = null

    val showing: Boolean get() = layer != null

    companion object {
        fun rectOf(v: View): Rect {
            val l = IntArray(2)
            v.getLocationOnScreen(l)
            return Rect(l[0], l[1], l[0] + v.width, l[1] + v.height)
        }
    }

    /** Receives a finger that is still down on the control that opened the menu (press, slide, lift). */
    fun track(rawX: Float, rawY: Float, action: Int) { tracker?.invoke(rawX, rawY, action) }

    fun show(
        anchor: View, title: String?, items: List<Item>, selected: Int,
        widthDp: Int = 0, alignRight: Boolean? = null, onClose: (() -> Unit)? = null, pick: (Int) -> Unit
    ) {
        if (!anchor.isAttachedToWindow) return
        show(anchor, rectOf(anchor), title, items, selected, widthDp, alignRight, null, onClose, pick)
    }

    /** [rect] is in screen pixels; [centerX] (screen pixels) moves the point the card grows from. */
    fun show(
        host: View, rect: Rect, title: String?, items: List<Item>, selected: Int,
        widthDp: Int = 0, alignRight: Boolean? = null, centerX: Int? = null, onClose: (() -> Unit)? = null, pick: (Int) -> Unit
    ) {
        dismiss(false)
        val a = host.context.activity() ?: return
        val content = a.findViewById<ViewGroup>(android.R.id.content) ?: return
        if (items.isEmpty() || !host.isAttachedToWindow) return
        fun dp(n: Number) = a.px(n)
        val ins = content.rootWindowInsets
        val padT = (ins?.let { statusTop(it) } ?: 0) + dp(12)
        val padB = (ins?.let { navBottom(it) } ?: 0) + dp(18)
        val cl = IntArray(2)
        content.getLocationOnScreen(cl)
        val ax = rect.left - cl[0]
        val ay = rect.top - cl[1]
        val aw = rect.width()
        val ah = rect.height()
        val W = content.width
        val H = content.height
        val rowH = dp(52)
        val step = rowH + dp(2)
        val pad = dp(8)
        val titleH = if (title.isNullOrBlank()) 0 else dp(30)
        val w = min(if (widthDp > 0) dp(widthDp) else max(dp(232), aw), W - dp(24))
        val x = (when (alignRight) { true -> ax + aw - w; false -> ax; null -> ax + aw / 2 - w / 2 }).coerceIn(dp(12), max(dp(12), W - dp(12) - w))
        val full = 2 * pad + titleH + items.size * step
        val avail = H - padT - padB
        val h = min(full, avail)
        val scrolls = full > avail
        val below = ay + ah + dp(8)
        val up = below + h > H - padB
        val y = (if (up) ay - dp(8) - h else below).coerceIn(padT, max(padT, H - padB - h))

        val ink = a.getColor(R.color.ink)
        val accent = a.getColor(R.color.accent)
        val danger = a.getColor(R.color.urgent)
        val kids = ArrayList<View>()

        val layer = FrameLayout(a)
        val shade = View(a).apply {
            setBackgroundColor(a.getColor(R.color.shade))
            isClickable = true
            contentDescription = "ปิดเมนู"
            setOnClickListener { dismiss(true) }
        }
        layer.addView(shade, FrameLayout.LayoutParams(MATCH, MATCH))
        val box = ScrubCard(a).apply {
            background = a.glass(24)
            setPadding(pad, pad, pad, pad)
            scrub = !scrolls
        }
        val column = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        box.addView(column, FrameLayout.LayoutParams(MATCH, if (scrolls) MATCH else WRAP))
        if (titleH > 0) {
            val t = a.text(title ?: "", 12f, a.getColor(R.color.muted), true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(12), dp(6), dp(12), 0)
                isFocusable = true
            }
            column.addView(t, LinearLayout.LayoutParams(MATCH, titleH))
            kids.add(t)
        }
        val listFrame = FrameLayout(a)
        val hi = View(a).apply {
            background = rounded(a.getColor(R.color.ripple), a.pxf(16), dp(1.5f), accent)
            alpha = 0f
        }
        val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        listFrame.addView(hi, FrameLayout.LayoutParams(MATCH, rowH))
        listFrame.addView(list, FrameLayout.LayoutParams(MATCH, WRAP))
        if (scrolls) {
            column.addView(ScrollView(a).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(listFrame)
            }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        } else column.addView(listFrame, LinearLayout.LayoutParams(MATCH, WRAP))

        var picked = false
        fun choose(i: Int) {
            if (picked) return
            picked = true
            Haptics.confirm(box)
            pick(i)
            box.postDelayed({ if (card === box) dismiss(true) }, 160)
        }

        val rows = items.mapIndexed { i, item ->
            val sel = i == selected
            LinearLayout(a).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, dp(12), 0)
                isClickable = true
                isFocusable = true
                contentDescription = item.label
                isSelected = sel
                if (sel) background = rounded(a.getColor(R.color.tinted), a.pxf(18), dp(1), accent)
                val tone = if (item.danger) danger else if (sel) accent else ink
                if (item.icon != 0) addView(a.icon(item.icon, tone, 22))
                addView(a.text(item.label, 14f, tone, sel).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(if (item.icon != 0) dp(12) else 0, 0, dp(4), 0)
                }, lp(0, WRAP, 1f))
                if (sel) addView(a.icon(R.drawable.ic_check, accent, 18))
                setOnClickListener { choose(i) }
                list.addView(this, LinearLayout.LayoutParams(MATCH, rowH).apply { topMargin = dp(2) })
                kids.add(this)
            }
        }

        // Finger tracking, in the card's layout coordinates (the card is still springing open at first).
        var current = -1
        var pressed = -1
        val listTop = pad + titleH
        val lastTop = (rows.size - 1) * step + dp(2)
        fun press(i: Int) {
            if (i == pressed) return
            rows.getOrNull(pressed)?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(120)?.start()
            rows.getOrNull(i)?.animate()?.scaleX(0.985f)?.scaleY(0.985f)?.setDuration(90)?.start()
            pressed = i
        }
        val layerAt = IntArray(2)
        fun handle(rawX: Float, rawY: Float, action: Int) {
            if (scrolls || picked) return
            layer.getLocationOnScreen(layerAt)
            val lx = rawX - layerAt[0] - box.left
            val ly = rawY - layerAt[1] - box.top
            val inside = lx >= -dp(24) && lx <= box.width + dp(24) && ly >= listTop - dp(4) && ly <= box.height + dp(12)
            if (!inside) {
                if (current != -1 || hi.alpha > 0f) {
                    current = -1
                    press(-1)
                    hi.animate().cancel()
                    hi.animate().alpha(0f).setDuration(160).start()
                }
                return
            }
            val i = ((ly - listTop) / step).toInt().coerceIn(0, rows.size - 1)
            when (action) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    if (i != current) { current = i; Haptics.tick(box) }
                    hi.animate().cancel()
                    hi.alpha = 1f
                    hi.translationY = (ly - listTop - rowH / 2f).coerceIn(dp(2).toFloat(), lastTop.toFloat())
                    press(i)
                }
                MotionEvent.ACTION_UP -> {
                    press(-1)
                    hi.animate().translationY((i * step + dp(2)).toFloat()).setInterpolator(Curves.EASE).setDuration(140).start()
                    choose(i)
                }
                MotionEvent.ACTION_CANCEL -> {
                    press(-1)
                    hi.animate().alpha(0f).setDuration(160).start()
                }
            }
        }
        box.setOnTouchListener { _, e -> handle(e.rawX, e.rawY, e.actionMasked); true }
        tracker = { rx, ry, act -> handle(rx, ry, act) }

        layer.addView(box, FrameLayout.LayoutParams(w, if (scrolls) h else WRAP).apply { leftMargin = x; topMargin = y })
        content.addView(layer, FrameLayout.LayoutParams(MATCH, MATCH))
        this.layer = layer
        this.card = box
        this.activity = a
        this.onClosed = onClose
        Overlays.add(a, layer, 1f) { dismiss(true) }
        shade.alpha = 0f
        shade.animate().alpha(1f).setDuration(320).start()
        box.alpha = 0f
        val growX = ((centerX ?: rect.centerX()) - cl[0] - x).toFloat().coerceIn(0f, w.toFloat())
        box.post {
            if (this.card !== box) return@post
            Liquid.show(box, kids, growX, if (up) box.height.toFloat() else 0f, false, a.pxf(24))
        }
    }

    fun dismiss(animate: Boolean) {
        val l = layer ?: return
        val c = card
        val a = activity
        layer = null
        card = null
        tracker = null
        activity = null
        val cb = onClosed
        onClosed = null
        if (a != null) Overlays.remove(a, l)
        val parent = l.parent as? ViewGroup
        if (!animate || c == null) {
            parent?.removeView(l)
        } else {
            l.getChildAt(0)?.animate()?.alpha(0f)?.setDuration(260)?.start()
            val rows = ArrayList<View>()
            ((c as? ViewGroup)?.getChildAt(0) as? ViewGroup)?.let { col -> for (i in 0 until col.childCount) rows.add(col.getChildAt(i)) }
            Liquid.hide(c, rows, false, c.context.pxf(24)) { parent?.removeView(l) }
        }
        cb?.invoke()
    }
}
