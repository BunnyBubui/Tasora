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
fun View.pressable(scale: Float = 0.95f) {
    val v = this
    setOnTouchListener { _, e ->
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

private class ScrubFrame(c: Context) : FrameLayout(c) {
    var scrub = false
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = scrub
}

/**
 * Dropdown card that grows out of the button that opened it (same spring as Lumora's glass menu).
 * Press and drag over the rows to move a highlight, lift to pick. When there are too many rows for the
 * screen it falls back to a plain scrolling list.
 * It is a PopupWindow, so it also works on top of an AlertDialog.
 */
class DropMenu {
    class Item(val label: String, val note: String = "", val danger: Boolean = false)

    private var popup: PopupWindow? = null
    private var cardView: View? = null
    private var running: Animator? = null
    private var closing = false

    val showing: Boolean get() = popup?.isShowing == true

    companion object {
        fun rectOf(v: View): Rect {
            val l = IntArray(2)
            v.getLocationOnScreen(l)
            return Rect(l[0], l[1], l[0] + v.width, l[1] + v.height)
        }
    }

    fun show(anchor: View, title: String?, items: List<Item>, selected: Int, pick: (Int) -> Unit) {
        if (!anchor.isAttachedToWindow) return
        show(anchor, rectOf(anchor), title, items, selected, pick)
    }

    /** [host] gives the window to attach to; [rect] (screen pixels) is the area the card grows from. */
    fun show(host: View, rect: Rect, title: String?, items: List<Item>, selected: Int, pick: (Int) -> Unit) {
        dismiss(false)
        if (items.isEmpty() || !host.isAttachedToWindow || host.windowToken == null) return
        val c = host.context
        val d = c.resources.displayMetrics.density
        fun dp(n: Int) = (n * d).roundToInt()
        val frame = Rect()
        host.getWindowVisibleDisplayFrame(frame)
        val margin = dp(16)
        val gap = dp(6)
        val shadow = dp(14)
        val pad = dp(8)
        val cardW = min(max(dp(220), rect.width()), min(dp(320), frame.width() - 2 * margin))
        val ink = c.getColor(R.color.ink)
        val muted = c.getColor(R.color.muted)
        val accent = c.getColor(R.color.accent)
        val danger = c.getColor(R.color.urgent)
        val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)

        var picked = false
        fun choose(i: Int) {
            if (picked) return
            picked = true
            pick(i)
            dismiss(true)
        }

        val list = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val kids = ArrayList<View>()
        if (!title.isNullOrBlank()) {
            val heading = TextView(c).apply {
                text = title
                textSize = 12f
                setTextColor(muted)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(14), dp(6), dp(14), dp(4))
            }
            list.addView(heading, LinearLayout.LayoutParams(-1, -2))
            kids.add(heading)
        }
        val rows = items.mapIndexed { i, item ->
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(8), dp(12), dp(8))
                minimumHeight = dp(52)
                isClickable = true
                isFocusable = true
                contentDescription = if (item.note.isEmpty()) item.label else item.label + ", " + item.note
                isSelected = i == selected
                if (i == selected) {
                    background = GradientDrawable().apply {
                        cornerRadius = dp(18).toFloat()
                        setColor(c.getColor(R.color.tinted))
                    }
                }
                val texts = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
                texts.addView(TextView(c).apply {
                    text = item.label
                    textSize = 16f
                    setTextColor(if (item.danger) danger else if (i == selected) accent else ink)
                    if (i == selected) typeface = medium
                })
                if (item.note.isNotEmpty()) {
                    texts.addView(TextView(c).apply {
                        text = item.note
                        textSize = 12f
                        setTextColor(muted)
                    })
                }
                addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
                if (i == selected) {
                    addView(ImageView(c).apply {
                        setImageResource(R.drawable.ic_check)
                        imageTintList = ColorStateList.valueOf(accent)
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, LinearLayout.LayoutParams(dp(20), dp(20)))
                }
                setOnClickListener { choose(i) }
            }
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
            kids.add(row)
            row
        }

        // Lay the list out now so every row has its real height before the card is placed on screen.
        list.measure(
            View.MeasureSpec.makeMeasureSpec(cardW - 2 * pad, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        list.layout(0, 0, list.measuredWidth, list.measuredHeight)
        val full = list.measuredHeight + 2 * pad
        val avail = frame.height() - 2 * margin
        val scrolls = full > avail
        val cardH = if (scrolls) avail else full

        val below = rect.bottom + gap
        val fitsBelow = below + cardH <= frame.bottom - margin
        val fitsAbove = rect.top - gap - cardH >= frame.top + margin
        val up = !fitsBelow && fitsAbove
        val minY = frame.top + margin
        val cardY = (if (up) rect.top - gap - cardH else below).coerceIn(minY, max(minY, frame.bottom - margin - cardH))
        val minX = frame.left + margin
        val rightSide = rect.centerX() > frame.centerX()
        val cardX = (if (rightSide) rect.right - cardW else rect.left).coerceIn(minX, max(minX, frame.right - margin - cardW))

        val box = ScrubFrame(c).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(c.getColor(R.color.card))
                setStroke(dp(1), c.getColor(R.color.line))
            }
            setPadding(pad, pad, pad, pad)
            elevation = 14 * d
        }
        val hi = View(c).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(c.getColor(R.color.ripple))
            }
            alpha = 0f
        }
        if (scrolls) {
            box.addView(ScrollView(c).apply {
                isVerticalScrollBarEnabled = false
                addView(list)
            }, FrameLayout.LayoutParams(-1, -1))
        } else {
            box.addView(hi, FrameLayout.LayoutParams(-1, dp(52)))
            box.addView(list, FrameLayout.LayoutParams(-1, -2))
            var current = -1
            var pressed = -1
            fun moveHi(i: Int) {
                if (i != pressed) {
                    rows.getOrNull(pressed)?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(120)?.start()
                    rows.getOrNull(i)?.animate()?.scaleX(0.985f)?.scaleY(0.985f)?.setDuration(90)?.start()
                    pressed = i
                }
                hi.animate().cancel()
                if (i < 0) {
                    hi.animate().alpha(0f).setDuration(160).start()
                    return
                }
                val r = rows[i]
                val lp = hi.layoutParams as FrameLayout.LayoutParams
                if (lp.height != r.height) {
                    lp.height = r.height
                    hi.layoutParams = lp
                }
                if (hi.alpha < 0.05f) {
                    hi.translationY = r.top.toFloat()
                    hi.animate().alpha(1f).setDuration(90).start()
                } else {
                    hi.animate().alpha(1f).translationY(r.top.toFloat()).setInterpolator(Motion.EASE).setDuration(140).start()
                }
            }
            fun rowAt(y: Float): Int {
                val ly = y - pad
                if (ly < rows.first().top - dp(4) || ly > rows.last().bottom + dp(24)) return -1
                val k = rows.indexOfFirst { ly < it.bottom }
                return if (k < 0) rows.lastIndex else k
            }
            // The rows are clickable children and would swallow the touch, so the card takes it and scrubs instead.
            box.scrub = true
            box.setOnTouchListener { _, e ->
                val i = rowAt(e.y)
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        current = i
                        moveHi(i)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (i != current) {
                            if (i >= 0) Motion.tick(box)
                            current = i
                        }
                        moveHi(i)
                    }
                    MotionEvent.ACTION_UP -> {
                        moveHi(-1)
                        if (i >= 0) choose(i)
                    }
                    MotionEvent.ACTION_CANCEL -> moveHi(-1)
                }
                true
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
            }
        }
        popup = p
        cardView = box
        closing = false

        val pivotX = (rect.centerX() - cardX).coerceIn(0, cardW).toFloat()
        val pivotY = if (up) cardH.toFloat() else 0f
        val open = if (Motion.reduced(c)) null else openAnimator(box, kids, pivotX, pivotY, d)
        val hl = IntArray(2)
        host.getLocationOnScreen(hl)
        val xoff = (cardX - shadow) - hl[0]
        val yoff = (cardY - shadow) - (hl[1] + host.height)
        try {
            p.showAsDropDown(host, xoff, yoff, Gravity.TOP or Gravity.START)
        } catch (_: Exception) {
            popup = null
            cardView = null
            return
        }
        Motion.tick(box, HapticFeedbackConstants.CLOCK_TICK)
        running = open
        open?.start()
    }

    private fun openAnimator(card: View, kids: List<View>, pivotX: Float, pivotY: Float, d: Float): Animator {
        val dur = 520f
        val s0x = 0.3f
        val s0y = 0.2f
        val zeta = 0.68f
        val w = 17f
        val lag = 0.025f
        val lift = 8 * d
        card.pivotX = pivotX
        card.pivotY = pivotY
        card.scaleX = s0x
        card.scaleY = s0y
        card.alpha = 0f
        kids.forEach { it.alpha = 0f; it.translationY = lift }
        return ValueAnimator.ofFloat(0f, 1f).apply {
            duration = dur.toLong()
            interpolator = null
            addUpdateListener {
                val f = it.animatedFraction
                val t = f * dur / 1000f
                val px = Motion.spring(t, zeta, w)
                val py = Motion.spring(max(0f, t - lag), zeta, w)
                card.scaleX = s0x + (1 - s0x) * px
                card.scaleY = s0y + (1 - s0y) * py
                card.alpha = min(1f, f * 5f)
                val cc = ((f - 0.3f) / 0.7f).coerceIn(0f, 1f)
                val ce = 1f - (1f - cc).pow(3)
                kids.forEach { k -> k.alpha = ce; k.translationY = lift * (1f - ce) }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    card.scaleX = 1f
                    card.scaleY = 1f
                    card.alpha = 1f
                    kids.forEach { k -> k.alpha = 1f; k.translationY = 0f }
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
        val s0x = v.scaleX
        val s0y = v.scaleY
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 220
        a.interpolator = Motion.EASE
        a.addUpdateListener {
            val f = it.animatedValue as Float
            val e = f * f
            v.scaleX = s0x + (0.3f - s0x) * e
            v.scaleY = s0y + (0.2f - s0y) * e
            v.alpha = 1f - f
        }
        a.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                finish(p)
            }
        })
        running = a
        a.start()
    }

    private fun finish(p: PopupWindow) {
        if (popup === p) {
            val a = running
            running = null
            popup = null
            cardView = null
            closing = false
            a?.cancel()
        }
        try {
            if (p.isShowing) p.dismiss()
        } catch (_: Exception) {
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
