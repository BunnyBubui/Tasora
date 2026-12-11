package th.ogay.tasora

import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Small helpers for views built in code. Sizes follow the v0.6 design file in dp. */
fun Context.px(v: Number): Int = (v.toFloat() * resources.displayMetrics.density).roundToInt()
fun Context.pxf(v: Number): Float = v.toFloat() * resources.displayMetrics.density

val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

/** The design's ease and two damped springs (about 2% and 0.5% overshoot). */
object Curves {
    val EASE = PathInterpolator(0.32f, 0.72f, 0f, 1f)
    val RISE = PathInterpolator(0.2f, 0.8f, 0.3f, 1f)
    val OUT = PathInterpolator(0.4f, 0f, 1f, 1f)
    fun spring(zeta: Float, w: Float, durMs: Long): TimeInterpolator =
        TimeInterpolator { f -> if (f >= 1f) 1f else Motion.spring(f * durMs / 1000f, zeta, w) }
    val MENU = spring(0.78f, 16f, 500)
    val SHEET = spring(0.86f, 13f, 550)
}

fun rounded(color: Int, radius: Float, strokeWidth: Int = 0, strokeColor: Int = Color.TRANSPARENT): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
        if (strokeWidth > 0) setStroke(strokeWidth, strokeColor)
    }

fun Context.text(value: CharSequence, sizeSp: Float, color: Int, medium: Boolean = false): TextView =
    TextView(this).apply {
        text = value
        textSize = sizeSp
        setTextColor(color)
        if (medium) typeface = MEDIUM
    }

fun Context.icon(res: Int, tint: Int, sizeDp: Int): ImageView = ImageView(this).apply {
    setImageResource(res)
    imageTintList = ColorStateList.valueOf(tint)
    scaleType = ImageView.ScaleType.FIT_CENTER
    layoutParams = LinearLayout.LayoutParams(px(sizeDp), px(sizeDp))
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

/** A borderless square icon button (48dp by default) with press motion. */
fun Context.iconButton(res: Int, tint: Int, label: String, w: Int = 48, h: Int = 48, iconDp: Int = 22): FrameLayout =
    FrameLayout(this).apply {
        contentDescription = label
        isClickable = true
        isFocusable = true
        background = rounded(Color.TRANSPARENT, pxf(24))
        addView(ImageView(context).apply {
            setImageResource(res)
            imageTintList = ColorStateList.valueOf(tint)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, FrameLayout.LayoutParams(px(iconDp), px(iconDp), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(px(w), px(h))
        pressable()
    }

/** Drops focus from the current field and hides the keyboard. */
fun Activity.hideKeyboard() {
    val f = currentFocus ?: return
    f.clearFocus()
    (getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(f.windowToken, 0)
}

fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** "วันนี้ 18:00", "พรุ่งนี้ 09:00" or "จ. 7 ธ.ค. 10:30". */
object When {
    private val time = SimpleDateFormat("HH:mm", Locale("th", "TH"))
    private val other = SimpleDateFormat("EEE d MMM HH:mm", Locale("th", "TH"))
    fun short(at: Long): String {
        val day = Calendar.getInstance().apply { timeInMillis = at }
        val today = Calendar.getInstance()
        val tomorrow = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
        fun same(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
        return when {
            same(day, today) -> "วันนี้ " + time.format(Date(at))
            same(day, tomorrow) -> "พรุ่งนี้ " + time.format(Date(at))
            else -> other.format(Date(at))
        }
    }
    /** "วันนี้ 15:00 ถึง 17:00". */
    fun range(start: Long, end: Long): String = short(start) + " ถึง " + time.format(Date(end))
}

/** Check circle from the design: an outlined ring, or an accent disc with a check. */
class CheckDot(c: Context, private val sizeDp: Int) : View(c) {
    var checked = false
        set(v) { if (field != v) { field = v; invalidate() } }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = c.getColor(R.color.muted) }
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.getColor(R.color.accent) }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = c.getColor(R.color.on_accent); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    /** v0.15: an amber ring for a deadline, red once it is overdue. */
    fun tint(ringColor: Int) { ring.color = ringColor; invalidate() }
    override fun onMeasure(w: Int, h: Int) { val s = context.px(sizeDp); setMeasuredDimension(s, s) }
    override fun onDraw(canvas: Canvas) {
        val s = width / 24f
        if (checked) {
            canvas.drawCircle(12 * s, 12 * s, 10 * s, disc)
            tick.strokeWidth = 2.2f * s
            path.reset(); path.moveTo(7.5f * s, 12.5f * s); path.lineTo(10.5f * s, 15.5f * s); path.lineTo(16.5f * s, 9f * s)
            canvas.drawPath(path, tick)
        } else {
            ring.strokeWidth = 1.6f * s
            canvas.drawCircle(12 * s, 12 * s, 9.5f * s, ring)
        }
    }
}

/** Progress ring used on parent tasks (28dp) and the task page summary (72dp). */
class ProgressRing(c: Context, private val sizeDp: Int, strokeDp: Float) : View(c) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = c.getColor(R.color.line); strokeWidth = c.pxf(strokeDp) }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = c.getColor(R.color.accent); strokeWidth = c.pxf(strokeDp); strokeCap = Paint.Cap.ROUND }
    private val box = RectF()
    private var shown = 0f
    private var anim: ValueAnimator? = null
    fun set(value: Float, animate: Boolean) {
        val target = value.coerceIn(0f, 1f)
        anim?.cancel()
        if (!animate || Motion.reduced(context)) { shown = target; invalidate(); return }
        anim = ValueAnimator.ofFloat(shown, target).apply {
            duration = 500; interpolator = Curves.EASE
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }
    override fun onMeasure(w: Int, h: Int) { val s = context.px(sizeDp); setMeasuredDimension(s, s) }
    override fun onDraw(canvas: Canvas) {
        val inset = track.strokeWidth / 2f + width * 0.02f
        box.set(inset, inset, width - inset, height - inset)
        canvas.drawOval(box, track)
        if (shown > 0f) canvas.drawArc(box, -90f, 360f * shown, false, arc)
    }
}

/** Thin rounded progress line. */
class LineBar(c: Context, private val trackColor: Int = c.getColor(R.color.line)) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    var value = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    /** Fill colour; accent unless set (Pomodoro breaks are green). */
    var color = c.getColor(R.color.accent)
        set(v) { field = v; invalidate() }
    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        paint.color = trackColor
        box.set(0f, 0f, width.toFloat(), height.toFloat()); canvas.drawRoundRect(box, r, r, paint)
        if (value > 0f) {
            paint.color = color
            box.set(0f, 0f, max(height.toFloat(), width * value), height.toFloat()); canvas.drawRoundRect(box, r, r, paint)
        }
    }
}

/** Lays children left to right and wraps to the next line, with the same gap both ways. */
class WrapLayout(c: Context, private val gap: Int) : ViewGroup(c) {
    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val maxW = MeasureSpec.getSize(wSpec) - paddingLeft - paddingRight
        var x = 0; var y = 0; var line = 0
        for (i in 0 until childCount) {
            val ch = getChildAt(i)
            if (ch.visibility == GONE) continue
            ch.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            if (x > 0 && x + ch.measuredWidth > maxW) { x = 0; y += line + gap; line = 0 }
            x += ch.measuredWidth + gap
            line = max(line, ch.measuredHeight)
        }
        setMeasuredDimension(MeasureSpec.getSize(wSpec), y + line + paddingTop + paddingBottom)
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxW = r - l - paddingLeft - paddingRight
        var x = 0; var y = 0; var line = 0
        for (i in 0 until childCount) {
            val ch = getChildAt(i)
            if (ch.visibility == GONE) continue
            if (x > 0 && x + ch.measuredWidth > maxW) { x = 0; y += line + gap; line = 0 }
            ch.layout(paddingLeft + x, paddingTop + y, paddingLeft + x + ch.measuredWidth, paddingTop + y + ch.measuredHeight)
            x += ch.measuredWidth + gap
            line = max(line, ch.measuredHeight)
        }
    }
}

/**
 * Segmented control with a pill that slides to the chosen option (P0 to P4, subtask levels).
 * [pillColor] lets P0 use the urgent colour.
 */
class Segmented(
    c: Context,
    private val labels: List<String>,
    selected: Int,
    heightDp: Int,
    radiusDp: Int,
    textSp: Float,
    private val descriptions: List<String> = labels,
    private val pillColor: (Int) -> Int = { c.getColor(R.color.accent) },
    private val onPick: (Int) -> Unit
) : FrameLayout(c) {
    var selected = selected
        private set
    private val pill = View(c)
    private val row = LinearLayout(c)
    private val cells = ArrayList<TextView>()

    init {
        background = rounded(c.getColor(R.color.card), c.pxf(radiusDp + 4))
        setPadding(c.px(4), c.px(4), c.px(4), c.px(4))
        val inner = FrameLayout(c)
        pill.background = rounded(pillColor(selected), c.pxf(radiusDp))
        inner.addView(pill, LayoutParams(0, MATCH))
        labels.forEachIndexed { i, label ->
            val cell = c.text(label, textSp, c.getColor(R.color.ink), true).apply {
                gravity = Gravity.CENTER
                contentDescription = descriptions[i]
                isClickable = true
                isFocusable = true
                setOnClickListener { select(i, true); Haptics.tick(this); onPick(i) }
            }
            cells.add(cell)
            row.addView(cell, lp(0, MATCH, 1f))
        }
        inner.addView(row, LayoutParams(MATCH, MATCH))
        addView(inner, LayoutParams(MATCH, c.px(heightDp)))
        inner.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
            val w = (r - l) / labels.size
            val p = pill.layoutParams
            if (p.width != w) { p.width = w; pill.layoutParams = p }
            pill.translationX = (w * this.selected).toFloat()
        }
        paint()
    }

    fun select(i: Int, animate: Boolean) {
        selected = i
        (pill.background as GradientDrawable).setColor(pillColor(i))
        val w = pill.width.toFloat()
        if (w > 0) {
            pill.animate().cancel()
            if (animate && !Motion.reduced(context)) pill.animate().translationX(w * i).setInterpolator(Curves.SHEET).setDuration(450).start()
            else pill.translationX = w * i
        }
        paint()
    }

    private fun paint() {
        cells.forEachIndexed { i, cell ->
            cell.setTextColor(context.getColor(if (i == selected) R.color.on_accent else R.color.ink))
            cell.isSelected = i == selected
        }
    }
}

/** On/off switch from the design (52 by 30dp, knob slides with the sheet spring). */
class ToggleSwitch(c: Context, on: Boolean) : FrameLayout(c) {
    var on = on
        private set
    private val knob = View(c)
    init {
        background = rounded(c.getColor(if (on) R.color.accent else R.color.line), c.pxf(15))
        knob.background = rounded(c.getColor(R.color.card), c.pxf(12))
        knob.elevation = c.pxf(1.5f)
        addView(knob, LayoutParams(c.px(24), c.px(24), Gravity.START or Gravity.CENTER_VERTICAL).apply { marginStart = c.px(3) })
        knob.translationX = if (on) c.pxf(22) else 0f
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    override fun onMeasure(w: Int, h: Int) {
        super.onMeasure(MeasureSpec.makeMeasureSpec(context.px(52), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(context.px(30), MeasureSpec.EXACTLY))
    }
    fun set(v: Boolean, animate: Boolean) {
        on = v
        (background as GradientDrawable).setColor(context.getColor(if (v) R.color.accent else R.color.line))
        val x = if (v) context.pxf(22) else 0f
        if (animate && !Motion.reduced(context)) knob.animate().translationX(x).setInterpolator(Curves.SHEET).setDuration(400).start() else knob.translationX = x
    }
}

/** Soft ring that spreads out of a stage node while that stage can be worked on. */
class PulseView(c: Context) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.getColor(R.color.accent) }
    private var running = false
    override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; postInvalidateOnAnimation() }
    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }
    override fun onDraw(canvas: Canvas) {
        if (!running || Motion.reduced(context)) return
        val p = (SystemClock.uptimeMillis() % 1800L) / 1800f
        if (p < 0.7f) {
            val f = p / 0.7f
            val base = context.pxf(16)
            paint.alpha = (0.35f * (1f - f) * 255).roundToInt()
            canvas.drawCircle(width / 2f, height / 2f, base + context.pxf(10) * f, paint)
        }
        postInvalidateOnAnimation()
    }
}

/** Dark pill message near the bottom of the screen, like the design's toast. */
object Toaster {
    private var last: View? = null
    fun show(a: Activity, message: String, bottomDp: Int = 112) {
        val content = a.findViewById<ViewGroup>(android.R.id.content) ?: return
        last?.let { content.removeView(it) }
        val nav = navInset(content)
        val v = a.text(message, 14f, a.getColor(R.color.surface)).apply {
            background = rounded(a.getColor(R.color.ink), a.pxf(20))
            setPadding(a.px(18), a.px(12), a.px(18), a.px(12))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        content.addView(v, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply {
            leftMargin = a.px(20); rightMargin = a.px(20); bottomMargin = a.px(bottomDp) + nav
        })
        last = v
        if (!Motion.reduced(a)) {
            v.alpha = 0f; v.translationY = a.pxf(6)
            v.animate().alpha(1f).translationY(0f).setInterpolator(Curves.RISE).setDuration(300).start()
        }
        v.postDelayed({
            v.animate().alpha(0f).setDuration(if (Motion.reduced(a)) 0 else 200).withEndAction {
                content.removeView(v)
                if (last === v) last = null
            }.start()
        }, 2400)
    }
}

@Suppress("DEPRECATION")
fun navInset(v: View): Int {
    val i = v.rootWindowInsets ?: return 0
    return if (Build.VERSION.SDK_INT >= 30) i.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom else i.stableInsetBottom
}

@Suppress("DEPRECATION")
fun statusTop(i: android.view.WindowInsets): Int =
    if (Build.VERSION.SDK_INT >= 30) i.getInsets(android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.displayCutout()).top
    else i.systemWindowInsetTop

@Suppress("DEPRECATION")
fun navBottom(i: android.view.WindowInsets): Int =
    if (Build.VERSION.SDK_INT >= 30) i.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom else i.stableInsetBottom

@Suppress("DEPRECATION")
fun Activity.edgeToEdge() {
    if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
    else window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
}

fun clampF(v: Float, lo: Float, hi: Float) = min(max(v, lo), hi)
