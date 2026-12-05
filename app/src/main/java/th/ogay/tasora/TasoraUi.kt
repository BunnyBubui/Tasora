package th.ogay.tasora

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Shared easing and haptics. Every animation here is skipped when the system turns animations off. */
object Motion {
    val EASE = PathInterpolator(0.32f, 0.72f, 0f, 1f)
    val SPRING = PathInterpolator(0.34f, 1.56f, 0.64f, 1f)

    fun reduced(@Suppress("UNUSED_PARAMETER") c: Context): Boolean = !ValueAnimator.areAnimatorsEnabled()

    fun tick(v: View, type: Int = HapticFeedbackConstants.CLOCK_TICK) {
        v.performHapticFeedback(type)
    }

    /** Damped spring step response, 0 to 1 with overshoot. */
    fun spring(t: Float, zeta: Float, w: Float): Float {
        if (t <= 0f) return 0f
        val wd = w * sqrt(1f - zeta * zeta)
        return 1f - exp(-zeta * w * t) * (cos(wd * t) + zeta * w / wd * sin(wd * t))
    }
}

/** Press feedback: the view shrinks under the finger and springs back on release, with a light haptic tap. */
fun View.pressable(scale: Float = 0.95f, before: ((MotionEvent) -> Boolean)? = null) {
    val v = this
    setOnTouchListener { _, e ->
        if (before?.invoke(e) == true) {
            v.springBack()
            return@setOnTouchListener true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (v.isEnabled && !Motion.reduced(v.context)) {
                v.animate().scaleX(scale).scaleY(scale).setInterpolator(Motion.EASE).setDuration(140).start()
            }
            MotionEvent.ACTION_UP -> {
                if (v.isEnabled) Motion.tick(v, HapticFeedbackConstants.KEYBOARD_TAP)
                v.springBack()
            }
            MotionEvent.ACTION_CANCEL -> v.springBack()
        }
        false
    }
}

private fun View.springBack() {
    animate().scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator(2.4f))
        .setDuration(if (Motion.reduced(context)) 0 else 380).start()
}

/** Small bounce used when a check circle turns on. */
fun View.pop() {
    if (Motion.reduced(context)) return
    scaleX = 0.65f
    scaleY = 0.65f
    animate().scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator(3.2f)).setDuration(420).start()
}

/** List inside the dropdown. It takes every touch so a press-and-drag moves the highlight frame instead of scrolling. */
private class ScrubScroll(c: Context) : ScrollView(c) {
    var onScrub: ((MotionEvent) -> Unit)? = null
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        onScrub?.invoke(ev)
        return true
    }
}

/**
 * v0.6 dropdown. The card grows from the control that opened it with a soft spring (about 2% overshoot).
 * It opens below when it fits, above when that fits, and otherwise on the roomier side as a scrolling list.
 * Press and drag: a framed highlight follows the finger row by row, and the list scrolls by itself when
 * the finger is near its top or bottom edge. Lift to pick, lift outside the card to cancel.
 * It is a PopupWindow, so it also shows on top of dialogs and the task sheet.
 */
class DropMenu {
    class Item(val label: String, val note: String = "", val danger: Boolean = false)

    private var popup: PopupWindow? = null
    private var cardView: View? = null
    private var running: Animator? = null
    private var closing = false
    private var onClosed: (() -> Unit)? = null

    val showing: Boolean get() = popup?.isShowing == true

    companion object {
        fun rectOf(v: View): Rect {
            val l = IntArray(2)
            v.getLocationOnScreen(l)
            return Rect(l[0], l[1], l[0] + v.width, l[1] + v.height)
        }
    }

    fun show(
        anchor: View, title: String?, items: List<Item>, selected: Int,
        widthDp: Int = 0, alignRight: Boolean? = null, onClose: (() -> Unit)? = null, pick: (Int) -> Unit
    ) {
        if (!anchor.isAttachedToWindow) return
        show(anchor, rectOf(anchor), title, items, selected, widthDp, alignRight, null, onClose, pick)
    }

    /**
     * [host] gives the window to attach to; [rect] (screen pixels) is the area the card grows from.
     * [centerX] (screen pixels) moves the growth point, for example to a row's ⋯ button.
     */
    fun show(
        host: View, rect: Rect, title: String?, items: List<Item>, selected: Int,
        widthDp: Int = 0, alignRight: Boolean? = null, centerX: Int? = null, onClose: (() -> Unit)? = null, pick: (Int) -> Unit
    ) {
        dismiss(false)
        if (items.isEmpty() || !host.isAttachedToWindow || host.windowToken == null) return
        val c = host.context
        fun dp(n: Number) = c.px(n)
        val frame = Rect()
        host.getWindowVisibleDisplayFrame(frame)
        val margin = dp(16)
        val gap = dp(8)
        val shadow = dp(14)
        val rowH = dp(48)
        val padTop = dp(2)
        val padBottom = dp(8)
        val titleH = if (title.isNullOrBlank()) dp(8) else dp(34)
        val cardW = min(if (widthDp > 0) dp(widthDp) else min(max(dp(220), rect.width()), dp(320)), frame.width() - 2 * margin)
        val ink = c.getColor(R.color.ink)
        val muted = c.getColor(R.color.muted)
        val accent = c.getColor(R.color.accent)
        val danger = c.getColor(R.color.urgent)
        val card = c.getColor(R.color.card)

        // Placement: below if it fits, else above if it fits, else the roomier side with a scrolling list.
        val full = titleH + padTop + items.size * rowH + padBottom
        val below = frame.bottom - margin - (rect.bottom + gap)
        val above = rect.top - gap - (frame.top + margin)
        val down: Boolean
        var cardH = full
        if (full <= below) down = true
        else if (full <= above) down = false
        else {
            down = below >= above
            cardH = min(max(max(below, above), dp(220)), frame.height() - 2 * margin)
        }
        val scrolls = cardH < full
        val minY = frame.top + margin
        val cardY = (if (down) rect.bottom + gap else rect.top - gap - cardH).coerceIn(minY, max(minY, frame.bottom - margin - cardH))
        val right = alignRight ?: (rect.centerX() > frame.centerX())
        val minX = frame.left + margin
        val cardX = (if (right) rect.right - cardW else rect.left).coerceIn(minX, max(minX, frame.right - margin - cardW))

        var picked = false
        fun choose(i: Int) {
            if (picked) return
            picked = true
            dismiss(true)
            pick(i)
        }

        val box = FrameLayout(c).apply {
            background = rounded(card, c.pxf(24), dp(1), c.getColor(R.color.line))
            elevation = c.pxf(14)
            clipToOutline = true
        }
        val column = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        box.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
        if (!title.isNullOrBlank()) {
            column.addView(c.text(title, 12f, muted).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(22), dp(10), dp(22), 0)
            }, LinearLayout.LayoutParams(MATCH, titleH))
        } else column.addView(View(c), LinearLayout.LayoutParams(MATCH, titleH))

        val body = FrameLayout(c)
        column.addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val scroller = ScrubScroll(c).apply {
            isVerticalScrollBarEnabled = scrolls
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        body.addView(scroller, FrameLayout.LayoutParams(MATCH, MATCH))
        val content = FrameLayout(c).apply { setPadding(dp(8), padTop, dp(8), padBottom) }
        scroller.addView(content, FrameLayout.LayoutParams(MATCH, WRAP))
        val frameDrawable = rounded(c.getColor(R.color.ripple), c.pxf(16), dp(1.5f), accent)
        val hi = View(c).apply { background = frameDrawable; alpha = 0f }
        content.addView(hi, FrameLayout.LayoutParams(MATCH, rowH))
        val list = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        content.addView(list, FrameLayout.LayoutParams(MATCH, WRAP))

        val rows = items.mapIndexed { i, item ->
            LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), 0, dp(12), 0)
                isClickable = true
                isFocusable = true
                contentDescription = if (item.note.isEmpty()) item.label else item.label + ", " + item.note
                isSelected = i == selected
                if (i == selected) background = rounded(c.getColor(R.color.tinted), c.pxf(16))
                addView(c.text(item.label, 16f, if (item.danger) danger else if (i == selected) accent else ink, i == selected).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }, lp(0, WRAP, 1f))
                if (i == selected) addView(c.icon(R.drawable.ic_check, accent, 20))
                setOnClickListener { choose(i) }
                list.addView(this, LinearLayout.LayoutParams(MATCH, rowH))
            }
        }

        fun fade(top: Boolean) = View(c).apply {
            background = GradientDrawable(
                if (top) GradientDrawable.Orientation.TOP_BOTTOM else GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(card, card and 0x00FFFFFF)
            )
            alpha = 0f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val fadeTop = fade(true)
        val fadeBottom = fade(false)
        body.addView(fadeTop, FrameLayout.LayoutParams(MATCH, dp(28), Gravity.TOP))
        body.addView(fadeBottom, FrameLayout.LayoutParams(MATCH, dp(28), Gravity.BOTTOM))
        fun edges() {
            if (!scrolls) return
            val atTop = scroller.scrollY <= 1
            val atBottom = scroller.scrollY + scroller.height >= content.height - 1
            fadeTop.animate().alpha(if (atTop) 0f else 1f).setDuration(150).start()
            fadeBottom.animate().alpha(if (atBottom) 0f else 1f).setDuration(150).start()
        }
        scroller.setOnScrollChangeListener { _, _, _, _, _ -> edges() }

        // The framed highlight. It starts on the selected row and then follows the finger.
        var hiIndex = -1
        fun moveFrame(i: Int) {
            if (i == hiIndex) return
            hiIndex = i
            hi.animate().cancel()
            if (i < 0) {
                hi.animate().alpha(0f).setDuration(150).start()
                return
            }
            frameDrawable.setStroke(dp(1.5f), if (items[i].danger) danger else accent)
            val y = (i * rowH).toFloat()
            if (hi.alpha < 0.05f || Motion.reduced(c)) {
                hi.translationY = y
                hi.animate().alpha(1f).setDuration(150).start()
            } else hi.animate().alpha(1f).translationY(y).setInterpolator(Curves.EASE).setDuration(200).start()
        }
        moveFrame(selected)

        var scrubbing = false
        var fx = 0f
        var fy = 0f
        fun rowAt(x: Float, y: Float): Int {
            if (x < -dp(40) || x > scroller.width + dp(40)) return -1
            val i = ((y + scroller.scrollY - padTop) / rowH).toInt()
            return i.coerceIn(0, rows.size - 1)
        }
        fun track() {
            val i = rowAt(fx, fy)
            if (i != hiIndex && i >= 0) Motion.tick(scroller)
            moveFrame(i)
        }
        val edge = c.pxf(44)
        val autoScroll = object : Runnable {
            override fun run() {
                if (!scrubbing) return
                if (scrolls && rowAt(fx, fy) >= 0) {
                    val speed = when {
                        fy < edge -> -min(c.pxf(16), (edge - fy) * 0.35f)
                        fy > scroller.height - edge -> min(c.pxf(16), (fy - (scroller.height - edge)) * 0.35f)
                        else -> 0f
                    }
                    if (speed != 0f) scroller.scrollBy(0, speed.toInt().let { if (it == 0) (if (speed > 0) 1 else -1) else it })
                }
                track()
                scroller.postOnAnimation(this)
            }
        }
        scroller.onScrub = { e ->
            fx = e.x
            fy = e.y
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    scrubbing = true
                    hi.animate().scaleX(0.985f).scaleY(0.985f).setDuration(120).start()
                    hiIndex = -2
                    track()
                    scroller.postOnAnimation(autoScroll)
                }
                MotionEvent.ACTION_MOVE -> track()
                MotionEvent.ACTION_UP -> {
                    scrubbing = false
                    hi.animate().scaleX(1f).scaleY(1f).setDuration(200).start()
                    val i = rowAt(fx, fy)
                    if (i >= 0) choose(i) else moveFrame(selected)
                }
                MotionEvent.ACTION_CANCEL -> {
                    scrubbing = false
                    hi.animate().scaleX(1f).scaleY(1f).setDuration(200).start()
                    moveFrame(selected)
                }
            }
        }

        // The window is larger than the card so the spring overshoot and the shadow are not clipped.
        val container = FrameLayout(c).apply {
            setPadding(shadow, shadow, shadow, shadow)
            clipChildren = false
            clipToPadding = false
            setOnClickListener { dismiss(true) }
        }
        container.addView(box, FrameLayout.LayoutParams(cardW, cardH))
        val p = PopupWindow(container, cardW + 2 * shadow, cardH + 2 * shadow, true)
        p.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        p.isOutsideTouchable = true
        p.animationStyle = 0
        p.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        p.setTouchInterceptor { v, e ->
            val outside = e.actionMasked == MotionEvent.ACTION_OUTSIDE ||
                (e.actionMasked == MotionEvent.ACTION_DOWN && (e.x < 0 || e.y < 0 || e.x >= v.width || e.y >= v.height))
            if (outside) {
                dismiss(true)
                true
            } else false
        }
        p.setOnDismissListener {
            if (popup === p) {
                running?.cancel()
                running = null
                popup = null
                cardView = null
                closing = false
                val cb = onClosed
                onClosed = null
                cb?.invoke()
            }
        }
        popup = p
        cardView = box
        closing = false
        onClosed = onClose

        val growX = (centerX ?: rect.centerX()) - cardX
        val pivotX = growX.coerceIn(dp(24), cardW - dp(24)).toFloat()
        val pivotY = if (down) 0f else cardH.toFloat()
        val open = if (Motion.reduced(c)) null else openAnimator(box, rows, pivotX, pivotY, c.pxf(6))
        val hl = IntArray(2)
        host.getLocationOnScreen(hl)
        val xoff = (cardX - shadow) - hl[0]
        val yoff = (cardY - shadow) - (hl[1] + host.height)
        try {
            p.showAsDropDown(host, xoff, yoff, Gravity.TOP or Gravity.START)
        } catch (_: Exception) {
            popup = null
            cardView = null
            onClosed = null
            return
        }
        Motion.tick(box, HapticFeedbackConstants.CLOCK_TICK)
        if (scrolls && selected >= 0) scroller.post {
            scroller.scrollTo(0, max(0, padTop + selected * rowH - (scroller.height - rowH) / 2))
            edges()
        } else scroller.post { edges() }
        running = open
        open?.start()
    }

    private fun openAnimator(card: View, rows: List<View>, pivotX: Float, pivotY: Float, lift: Float): Animator {
        card.pivotX = pivotX
        card.pivotY = pivotY
        card.scaleX = 0.82f
        card.scaleY = 0.6f
        card.alpha = 0f
        rows.forEachIndexed { i, r ->
            r.alpha = 0f
            r.translationY = lift
            r.animate().alpha(1f).translationY(0f).setStartDelay(60L + min(i, 7) * 18L)
                .setInterpolator(Curves.RISE).setDuration(320).start()
        }
        return ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 500
            interpolator = null
            addUpdateListener {
                val f = it.animatedFraction
                val s = Curves.MENU.getInterpolation(f)
                card.scaleX = 0.82f + 0.18f * s
                card.scaleY = 0.6f + 0.4f * s
                card.alpha = min(1f, f * 500f / 120f)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    card.scaleX = 1f
                    card.scaleY = 1f
                    card.alpha = 1f
                }
            })
        }
    }

    fun dismiss(animate: Boolean) {
        val p = popup ?: return
        val v = cardView
        if (!animate || v == null || !p.isShowing || Motion.reduced(v.context)) {
            finish(p)
            return
        }
        if (closing) return
        closing = true
        running?.cancel()
        v.animate().scaleX(0.94f).scaleY(0.94f).alpha(0f).setInterpolator(Curves.OUT).setDuration(180)
            .withEndAction { finish(p) }.start()
    }

    private fun finish(p: PopupWindow) {
        if (popup === p) {
            val a = running
            running = null
            a?.cancel()
        }
        try {
            if (p.isShowing) p.dismiss()
        } catch (_: Exception) {
        }
        if (popup === p) {
            popup = null
            cardView = null
            closing = false
            val cb = onClosed
            onClosed = null
            cb?.invoke()
        }
    }
}

/** A form field that looks like a dropdown and opens a [DropMenu]; it replaces the system Spinner. */
class DropField(
    c: Context,
    private val menu: DropMenu,
    private val label: String,
    private val options: List<String>,
    initial: Int
) : TextView(c) {
    var selected: Int = initial.coerceIn(0, options.size - 1)
        private set

    init {
        textSize = 15f
        setTextColor(c.getColor(R.color.ink))
        gravity = Gravity.CENTER_VERTICAL
        compoundDrawablePadding = (8 * c.resources.displayMetrics.density).roundToInt()
        setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_expand, 0)
        compoundDrawableTintList = ColorStateList.valueOf(c.getColor(R.color.muted))
        isClickable = true
        isFocusable = true
        text = options[selected]
        pressable(0.98f)
        setOnClickListener {
            menu.show(this, label, options.map { DropMenu.Item(it) }, selected) { i ->
                selected = i
                text = options[i]
            }
        }
    }
}
