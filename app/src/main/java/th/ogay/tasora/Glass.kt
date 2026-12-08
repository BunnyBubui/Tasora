package th.ogay.tasora

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Haptics for every press and motion. OPPO has no public haptic API for ordinary apps; ColorOS plays the
 * standard Android feedback constants through its own motor tuning, so each moment uses the closest constant,
 * with an older one on phones below the API level that added it. The system "touch feedback" setting still applies.
 */
object Haptics {
    private fun play(v: View, type: Int) { v.performHapticFeedback(type) }
    fun tap(v: View) = play(v, HapticFeedbackConstants.KEYBOARD_TAP)
    fun tick(v: View) = play(v, HapticFeedbackConstants.CLOCK_TICK)
    fun segment(v: View) = play(v, if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK)
    fun longPress(v: View) = play(v, HapticFeedbackConstants.LONG_PRESS)
    fun confirm(v: View) = play(v, if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
    fun reject(v: View) = play(v, if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS)
    fun fold(v: View) = play(v, HapticFeedbackConstants.CONTEXT_CLICK)
    fun dragStart(v: View) = play(v, if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.DRAG_START else HapticFeedbackConstants.LONG_PRESS)
    fun dragEnd(v: View) = play(v, if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.GESTURE_END else HapticFeedbackConstants.CLOCK_TICK)
    fun detent(v: View) = play(v, if (Build.VERSION.SDK_INT >= 27) HapticFeedbackConstants.TEXT_HANDLE_MOVE else HapticFeedbackConstants.CLOCK_TICK)
    fun toggle(v: View, on: Boolean) = play(v,
        if (Build.VERSION.SDK_INT >= 34) (if (on) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF) else HapticFeedbackConstants.CONTEXT_CLICK)
}

/** Where the last finger lifted, so a dialog can grow out of the button that was pressed. */
object TapPoint {
    var x = 0f
    var y = 0f
    private var at = 0L
    fun record(e: MotionEvent) { x = e.rawX; y = e.rawY; at = SystemClock.uptimeMillis() }
    fun inside(v: View, ms: Long = 900): Pair<Float, Float>? {
        if (at == 0L || SystemClock.uptimeMillis() - at > ms) return null
        val l = IntArray(2)
        v.getLocationOnScreen(l)
        return (x - l[0]) to (y - l[1])
    }
}

fun Context.activity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Frosted glass fill: a light vertical gradient with a hairline edge and no shadow. */
fun Context.glass(radiusDp: Number): GradientDrawable =
    GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(getColor(R.color.glass_top), getColor(R.color.glass_bottom))).apply {
        cornerRadius = pxf(radiusDp)
        setStroke(px(1), getColor(R.color.glass_edge))
    }

/**
 * Lumora's liquid motion. Show: the view grows from its pivot, X and Y spring separately (Y a little later)
 * and the corners swell like a drop before settling; the children fade and lift after 30%.
 * Hide: it sinks back into the pivot with swelling corners and fades in the last part.
 */
object Liquid {
    private val running = WeakHashMap<View, Animator>()

    fun show(v: View, kids: List<View>, pivotX: Float, pivotY: Float, sheet: Boolean, base: Float, end: (() -> Unit)? = null) {
        running[v]?.cancel()
        val g = v.background as? GradientDrawable
        v.visibility = View.VISIBLE
        if (Motion.reduced(v.context)) {
            v.scaleX = 1f; v.scaleY = 1f; v.alpha = 1f; g?.cornerRadius = base
            kids.forEach { it.alpha = 1f; it.translationY = 0f }
            end?.invoke()
            return
        }
        v.pivotX = pivotX
        v.pivotY = pivotY
        val dur = if (sheet) 720f else 520f
        val s0x = if (sheet) 0.14f else 0.3f
        val s0y = if (sheet) 0.066f else 0.2f
        val zeta = if (sheet) 0.6f else 0.68f
        val w = if (sheet) 13.5f else 17f
        val lag = if (sheet) 0.04f else 0.025f
        val swell = if (sheet) 30f else 14f
        val lift = v.context.pxf(8)
        kids.forEach { it.alpha = 0f; it.translationY = lift }
        val a = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = dur.toLong()
            interpolator = null
            addUpdateListener {
                val f = it.animatedFraction
                val t = f * dur / 1000f
                val px = Motion.spring(t, zeta, w)
                val py = Motion.spring(max(0f, t - lag), zeta, w)
                v.scaleX = s0x + (1 - s0x) * px
                v.scaleY = s0y + (1 - s0y) * py
                v.alpha = min(1f, if (sheet) 0.9f + f * 0.4f else f * 5f)
                g?.cornerRadius = base * (1 + swell * max(0f, 1 - px).pow(2.2f))
                val c = ((f - 0.3f) / 0.7f).coerceIn(0f, 1f)
                val ce = 1 - (1 - c).pow(3)
                kids.forEach { k -> k.alpha = ce; k.translationY = lift * (1 - ce) }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(an: Animator) {
                    v.scaleX = 1f; v.scaleY = 1f; v.alpha = 1f; g?.cornerRadius = base
                    kids.forEach { k -> k.alpha = 1f; k.translationY = 0f }
                    end?.invoke()
                }
            })
        }
        running[v] = a
        a.start()
    }

    fun hide(v: View, kids: List<View>, sheet: Boolean, base: Float, end: (() -> Unit)? = null) {
        running[v]?.cancel()
        val g = v.background as? GradientDrawable
        if (Motion.reduced(v.context) || v.visibility != View.VISIBLE) {
            end?.invoke()
            return
        }
        val s1x = if (sheet) 0.14f else 0.3f
        val s1y = if (sheet) 0.066f else 0.2f
        val a = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (sheet) 420 else 280
            interpolator = null
            addUpdateListener {
                val f = it.animatedFraction
                val e = f.pow(1.7f)
                v.scaleX = 1 + (s1x - 1) * e
                v.scaleY = 1 + (s1y - 1) * min(1f, e * 1.08f)
                v.alpha = if (f < 0.55f) 1f else 1 - (f - 0.55f) / 0.45f
                g?.cornerRadius = base * (1 + 12 * e * e)
                kids.forEach { k -> k.alpha = max(0f, 1 - f * 6) }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(an: Animator) { end?.invoke() }
            })
        }
        running[v] = a
        a.start()
    }
}

/**
 * Overlays (menus, dialogs, sheets) live inside the activity's content view, above the page, so nothing is
 * clipped by a separate window. Everything below the top overlay is softly blurred (Android 12+) instead of
 * drawing a shadow. Back closes the top overlay first.
 */
object Overlays {
    private class Entry(val view: View, var blur: Float, val back: () -> Unit)
    private val map = WeakHashMap<Activity, ArrayList<Entry>>()

    fun add(a: Activity, view: View, blur: Float, back: () -> Unit) {
        map.getOrPut(a) { ArrayList() }.add(Entry(view, blur, back))
        apply(a)
    }

    fun setBlur(a: Activity, view: View, blur: Float) {
        map[a]?.firstOrNull { it.view === view }?.let { if (abs(it.blur - blur) > 0.01f) { it.blur = blur; apply(a) } }
    }

    fun remove(a: Activity, view: View) {
        map[a]?.removeAll { it.view === view }
        apply(a)
    }

    fun back(a: Activity): Boolean {
        val top = map[a]?.lastOrNull() ?: return false
        top.back()
        return true
    }

    private fun apply(a: Activity) {
        if (Build.VERSION.SDK_INT < 31) return
        val content = a.findViewById<ViewGroup>(android.R.id.content) ?: return
        val list = map[a].orEmpty()
        for (i in 0 until content.childCount) {
            val child = content.getChildAt(i)
            // Blur each layer by the strongest overlay drawn above it.
            var amount = 0f
            for (e in list) {
                val idx = content.indexOfChild(e.view)
                if (idx > i) amount = max(amount, e.blur)
            }
            val r = a.pxf(6) * amount
            child.setRenderEffect(if (r < 0.5f) null else RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP))
        }
    }
}

/** Press-and-hold for a control that opens a [DropMenu]: a tap opens it; holding 150 ms opens it under the finger, slide and lift to pick. */
fun View.menuPress(menu: DropMenu, open: (View, Boolean) -> Unit) {
    val v = this
    var opened = false
    var sx = 0f
    var sy = 0f
    val slop = ViewConfiguration.get(context).scaledTouchSlop
    val hold = Runnable {
        if (v.isAttachedToWindow) {
            opened = true
            v.isPressed = false
            v.parent?.requestDisallowInterceptTouchEvent(true)
            Haptics.longPress(v)
            open(v, true)
        }
    }
    setOnClickListener { open(it, false) }
    pressable { e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { opened = false; sx = e.rawX; sy = e.rawY; v.postDelayed(hold, 150); false }
            MotionEvent.ACTION_MOVE -> if (opened) { menu.track(e.rawX, e.rawY, MotionEvent.ACTION_MOVE); true } else {
                if (abs(e.rawX - sx) > slop || abs(e.rawY - sy) > slop) v.removeCallbacks(hold)
                false
            }
            MotionEvent.ACTION_UP -> {
                v.removeCallbacks(hold)
                if (opened) { opened = false; menu.track(e.rawX, e.rawY, MotionEvent.ACTION_UP); true } else false
            }
            else -> {
                v.removeCallbacks(hold)
                val was = opened
                opened = false
                if (was) menu.track(e.rawX, e.rawY, MotionEvent.ACTION_CANCEL)
                was
            }
        }
    }
}

/** Glass dialog in the Lumora style: icon tile, title, message, optional content and two buttons. It grows out of the tap point. */
class GlassDialog private constructor(private val a: Activity) {
    private val content = a.findViewById<ViewGroup>(android.R.id.content)
    private val layer = FrameLayout(a)
    private val shade = View(a)
    private val card = LinearLayout(a)
    private val kids = ArrayList<View>()
    private var closing = false

    companion object {
        fun ask(
            a: Activity, title: String, icon: Int, message: String?, ok: String, danger: Boolean = false,
            cancel: String = "ยกเลิก", body: View? = null, onOk: () -> Boolean
        ): GlassDialog = GlassDialog(a).also { it.build(title, icon, message, ok, danger, cancel, body, onOk); it.open() }
    }

    private fun build(title: String, icon: Int, message: String?, ok: String, danger: Boolean, cancel: String, body: View?, onOk: () -> Boolean) {
        val hue = a.getColor(if (danger) R.color.urgent else R.color.accent)
        shade.setBackgroundColor(a.getColor(R.color.shade_dialog))
        shade.setOnClickListener { close() }
        layer.addView(shade, FrameLayout.LayoutParams(MATCH, MATCH))
        card.orientation = LinearLayout.VERTICAL
        card.background = a.glass(28)
        card.setPadding(a.px(20), a.px(20), a.px(20), a.px(16))
        card.isClickable = true
        val head = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(FrameLayout(a).apply {
            background = rounded(a.getColor(if (danger) R.color.urgent_soft else R.color.tinted), a.pxf(14))
            addView(a.icon(icon, hue, 22), FrameLayout.LayoutParams(a.px(22), a.px(22), Gravity.CENTER))
        }, lp(a.px(44), a.px(44)))
        head.addView(a.text(title, 18f, a.getColor(R.color.ink), true).apply { setPadding(a.px(12), 0, 0, 0) }, lp(0, WRAP, 1f))
        card.addView(head, LinearLayout.LayoutParams(MATCH, WRAP)); kids.add(head)
        if (message != null) {
            val m = a.text(message, 14f, a.getColor(R.color.muted)).apply { setLineSpacing(0f, 1.15f) }
            card.addView(m, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(12) }); kids.add(m)
        }
        if (body != null) { card.addView(body, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(14) }); kids.add(body) }
        val row = LinearLayout(a)
        row.addView(a.text(cancel, 15f, a.getColor(R.color.ink), true).apply {
            gravity = Gravity.CENTER
            background = rounded(a.getColor(R.color.surface), a.pxf(24))
            isClickable = true; isFocusable = true
            setOnClickListener { close() }
            pressable()
        }, lp(0, a.px(48), 1f))
        row.addView(a.text(ok, 15f, a.getColor(R.color.on_accent), true).apply {
            gravity = Gravity.CENTER
            background = rounded(hue, a.pxf(24))
            isClickable = true; isFocusable = true
            setOnClickListener { if (onOk()) { Haptics.confirm(this); close() } }
            pressable()
        }, lp(0, a.px(48), 1f).apply { marginStart = a.px(10) })
        card.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = a.px(18) }); kids.add(row)
        layer.addView(card, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER).apply { leftMargin = a.px(16); rightMargin = a.px(16) })
        layer.setOnApplyWindowInsetsListener { v, ins ->
            val imeBottom = if (Build.VERSION.SDK_INT >= 30) ins.getInsets(android.view.WindowInsets.Type.ime()).bottom else 0
            v.setPadding(0, statusTop(ins), 0, max(navBottom(ins), imeBottom))
            ins
        }
    }

    private fun open() {
        content ?: return
        content.addView(layer, FrameLayout.LayoutParams(MATCH, MATCH))
        layer.requestApplyInsets()
        Overlays.add(a, layer, 1f) { close() }
        shade.alpha = 0f
        shade.animate().alpha(1f).setDuration(320).start()
        card.alpha = 0f
        card.post {
            val p = TapPoint.inside(card)
            Liquid.show(card, kids, p?.first?.coerceIn(0f, card.width.toFloat()) ?: card.width / 2f,
                p?.second?.coerceIn(0f, card.height.toFloat()) ?: card.height / 2f, true, a.pxf(28))
        }
    }

    fun close() {
        if (closing) return
        closing = true
        Overlays.remove(a, layer)
        shade.animate().alpha(0f).setDuration(260).start()
        Liquid.hide(card, kids, true, a.pxf(28)) { content?.removeView(layer) }
    }
}

/**
 * Glass sheet from the bottom with a handle, an icon tile, a title and a close button (Today, prerequisites,
 * Focus). Drag the handle or header down to close. [body] is where the caller adds its content.
 */
class GlassPanel(private val a: Activity, title: String, subtitle: String, icon: Int, private val onClosed: () -> Unit = {}) {
    private val content = a.findViewById<ViewGroup>(android.R.id.content)
    private val layer = FrameLayout(a)
    private val shade = View(a)
    private val panel = LinearLayout(a)
    private val header = LinearLayout(a)
    val body = LinearLayout(a)
    private val row = LinearLayout(a)
    private var closing = false
    private var navPad = 0

    init {
        shade.setBackgroundColor(a.getColor(R.color.shade))
        shade.setOnClickListener { close() }
        layer.addView(shade, FrameLayout.LayoutParams(MATCH, MATCH))
        panel.orientation = LinearLayout.VERTICAL
        panel.isClickable = true
        panel.background = a.glass(28).apply {
            val r = a.pxf(28)
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
        header.orientation = LinearLayout.VERTICAL
        header.setPadding(a.px(20), a.px(8), a.px(12), 0)
        header.addView(View(a).apply { background = rounded(a.getColor(R.color.line), a.pxf(2)) },
            LinearLayout.LayoutParams(a.px(36), a.px(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = a.px(10) })
        row.gravity = Gravity.CENTER_VERTICAL
        row.addView(FrameLayout(a).apply {
            background = rounded(a.getColor(R.color.tinted), a.pxf(14))
            addView(a.icon(icon, a.getColor(R.color.accent), 22), FrameLayout.LayoutParams(a.px(22), a.px(22), Gravity.CENTER))
        }, lp(a.px(44), a.px(44)))
        val texts = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.px(12), 0, 0, 0) }
        texts.addView(a.text(title, 18f, a.getColor(R.color.ink), true))
        if (subtitle.isNotEmpty()) texts.addView(a.text(subtitle, 12f, a.getColor(R.color.muted)))
        row.addView(texts, lp(0, WRAP, 1f))
        row.addView(a.iconButton(R.drawable.ic_close, a.getColor(R.color.ink), "ปิด", 44, 44).apply { setOnClickListener { close() } })
        header.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        panel.addView(header, LinearLayout.LayoutParams(MATCH, WRAP))
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(a.px(20), a.px(8), a.px(20), a.px(24))
        panel.addView(ScrollView(a).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(body)
        }, LinearLayout.LayoutParams(MATCH, WRAP, 1f))
        layer.addView(panel, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        layer.setOnApplyWindowInsetsListener { _, ins ->
            val ime = if (Build.VERSION.SDK_INT >= 30) ins.getInsets(android.view.WindowInsets.Type.ime()).bottom else 0
            navPad = max(navBottom(ins), ime)
            body.setPadding(a.px(20), a.px(8), a.px(20), a.px(24) + navPad)
            (panel.layoutParams as FrameLayout.LayoutParams).topMargin = statusTop(ins) + a.px(56)
            panel.requestLayout()
            ins
        }
        dragToClose()
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun dragToClose() {
        var y0 = 0f
        var vt: VelocityTracker? = null
        var passed = false
        header.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { y0 = e.rawY; passed = false; vt?.recycle(); vt = VelocityTracker.obtain(); vt?.addMovement(e) }
                MotionEvent.ACTION_MOVE -> {
                    vt?.addMovement(e)
                    val dy = max(0f, e.rawY - y0)
                    panel.translationY = dy
                    shade.alpha = clampF(1f - dy / max(1f, panel.height.toFloat()), 0f, 1f)
                    val over = dy > a.pxf(120)
                    if (over != passed) { passed = over; Haptics.detent(panel) }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    vt?.addMovement(e)
                    vt?.computeCurrentVelocity(1000)
                    val v = vt?.yVelocity ?: 0f
                    vt?.recycle(); vt = null
                    if (panel.translationY > a.pxf(120) || v > 1500f) close()
                    else {
                        panel.animate().translationY(0f).setInterpolator(Curves.SHEET).setDuration(450).start()
                        shade.animate().alpha(1f).setDuration(200).start()
                    }
                }
            }
            true
        }
    }

    fun open(): GlassPanel {
        content ?: return this
        content.addView(layer, FrameLayout.LayoutParams(MATCH, MATCH))
        layer.requestApplyInsets()
        Overlays.add(a, layer, 1f) { close() }
        shade.alpha = 0f
        shade.animate().alpha(1f).setDuration(320).start()
        panel.visibility = View.INVISIBLE
        panel.post {
            panel.translationY = panel.height.toFloat()
            panel.visibility = View.VISIBLE
            if (Motion.reduced(a)) panel.translationY = 0f
            else panel.animate().translationY(0f).setInterpolator(Curves.SHEET).setDuration(550).start()
        }
        return this
    }

    fun close() {
        if (closing) return
        closing = true
        Overlays.remove(a, layer)
        shade.animate().alpha(0f).setDuration(260).start()
        panel.animate().translationY(panel.height.toFloat()).setInterpolator(Curves.OUT).setDuration(if (Motion.reduced(a)) 0 else 300)
            .withEndAction { content?.removeView(layer); onClosed() }.start()
    }

    /** A pill button in the header, left of the close button (for "บันทึก" or "เสร็จ"). */
    fun action(label: String, onClick: () -> Unit): TextView {
        val b = a.text(label, 15f, a.getColor(R.color.on_accent), true).apply {
            gravity = Gravity.CENTER
            background = rounded(a.getColor(R.color.accent), a.pxf(20))
            setPadding(a.px(18), 0, a.px(18), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            pressable()
        }
        row.addView(b, row.childCount - 1, lp(WRAP, a.px(40)).apply { marginEnd = a.px(4) })
        return b
    }

    /** A rounded white group for rows, as in the design. */
    fun group(): LinearLayout = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(a.getColor(R.color.card), a.pxf(20))
        clipToOutline = true
    }

    fun label(t: String, top: Int = 18): TextView = a.text(t, 13f, a.getColor(R.color.muted)).apply {
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(a.px(4), a.px(top), a.px(4), a.px(8)) }
    }
}
