package th.ogay.tasora

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import java.time.LocalDate
import kotlin.math.abs

/**
 * v0.14 week strip. Three weeks sit side by side (last, this, next) and follow the finger.
 * Letting go after more than a fifth of the width, or after a quick swipe, moves one week; otherwise it springs back.
 * With reduced motion the week changes at once. A tap still reaches the day under the finger.
 */
class WeekStrip(c: Context, private val page: (LocalDate) -> View, private val onMove: (Int) -> Unit) : FrameLayout(c) {
    private var shift = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var vt: VelocityTracker? = null
    private val slop = ViewConfiguration.get(c).scaledTouchSlop
    private val fling = ViewConfiguration.get(c).scaledMinimumFlingVelocity * 4f
    private var anim: ValueAnimator? = null

    fun show(monday: LocalDate) {
        anim?.cancel()
        anim = null
        shift = 0f
        removeAllViews()
        for (i in -1..1) addView(page(monday.plusWeeks(i.toLong())), LayoutParams(MATCH, MATCH))
        place()
    }

    private fun place() {
        val w = width.toFloat()
        for (i in 0 until childCount) getChildAt(i).translationX = (i - 1) * w + shift
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        place()
    }

    private fun begin(e: MotionEvent) {
        downX = e.x
        downY = e.y
        dragging = false
        vt?.recycle()
        vt = VelocityTracker.obtain()
        vt?.addMovement(e)
    }

    private fun wantsDrag(e: MotionEvent): Boolean {
        val dx = e.x - downX
        val dy = e.y - downY
        if (abs(dx) <= slop || abs(dx) <= abs(dy) * 1.2f || anim != null) return false
        dragging = true
        parent?.requestDisallowInterceptTouchEvent(true)
        Haptics.dragStart(this)
        return true
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> begin(e)
            MotionEvent.ACTION_MOVE -> { vt?.addMovement(e); if (!dragging && wantsDrag(e)) return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (!dragging) { vt?.recycle(); vt = null }
        }
        return dragging
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> begin(e)
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                if (dragging || wantsDrag(e)) { shift = e.x - downX; place() }
            }
            MotionEvent.ACTION_UP -> {
                vt?.addMovement(e)
                vt?.computeCurrentVelocity(1000)
                val v = vt?.xVelocity ?: 0f
                vt?.recycle(); vt = null
                if (dragging) {
                    val w = width.toFloat()
                    val dir = when {
                        shift < -w / 5f || (v < -fling && shift < 0) -> 1
                        shift > w / 5f || (v > fling && shift > 0) -> -1
                        else -> 0
                    }
                    settle(dir)
                }
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> { vt?.recycle(); vt = null; if (dragging) settle(0); dragging = false }
        }
        return true
    }

    private fun settle(dir: Int) {
        if (dir != 0) Haptics.segment(this) else Haptics.dragEnd(this)
        if (Motion.reduced(context) || width == 0) {
            shift = 0f
            place()
            if (dir != 0) onMove(dir)
            return
        }
        val target = -dir * width.toFloat()
        anim = ValueAnimator.ofFloat(shift, target).apply {
            duration = if (dir == 0) 360L else 240L
            interpolator = if (dir == 0) Curves.SHEET else Curves.EASE
            addUpdateListener { shift = it.animatedValue as Float; place() }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    if (cancelled) return
                    anim = null
                    if (dir != 0) onMove(dir) else { shift = 0f; place() }
                }
            })
            start()
        }
    }
}

/**
 * Drawn behind one week of the strip: a soft purple band from today to the last appointment, and a thin amber line
 * from today to the last deadline, with a ring on every appointment day and a dot on every deadline day.
 * Each is cut to the days of this week.
 */
class WeekBand(c: Context, private val monday: LocalDate, private val today: LocalDate,
               private val apptDays: List<LocalDate>, private val dlDays: List<LocalDate>) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val apptSoft = c.getColor(R.color.appt_soft)
    private val apptLine = c.getColor(R.color.appt_line)
    private val dlLine = c.getColor(R.color.dl_line)
    private val dl = c.getColor(R.color.dl)
    private val apptFar = apptDays.maxOrNull()
    private val dlFar = dlDays.maxOrNull()

    /** The days of this week inside today..to, as column numbers 0 to 6, or null when none are. */
    private fun cols(to: LocalDate?): IntRange? {
        if (to == null || !to.isAfter(today)) return null
        val sunday = monday.plusDays(6)
        if (to.isBefore(monday) || today.isAfter(sunday)) return null
        val a = if (today.isBefore(monday)) 0 else Ahead.days(monday, today)
        val b = if (to.isAfter(sunday)) 6 else Ahead.days(monday, to)
        return a..b
    }

    private fun col(d: LocalDate): Int? = if (d.isBefore(monday) || d.isAfter(monday.plusDays(6))) null else Ahead.days(monday, d)

    override fun onDraw(canvas: Canvas) {
        val cw = width / 7f
        val cy = context.pxf(41)
        p.style = Paint.Style.FILL
        cols(apptFar)?.let { range ->
            val h = context.pxf(15)
            p.color = apptSoft
            val first = range.first; val last = range.last
            val startsHere = monday.plusDays(first.toLong()) == today
            val endsHere = monday.plusDays(last.toLong()) == apptFar
            val l = if (startsHere) first * cw + cw / 2 else first * cw
            val rr = if (endsHere) last * cw + cw / 2 else (last + 1) * cw
            if (l < rr) { r.set(l, cy - h, rr, cy + h); canvas.drawRect(r, p) }
            if (startsHere) canvas.drawCircle(first * cw + cw / 2, cy, h, p)
            if (endsHere) canvas.drawCircle(last * cw + cw / 2, cy, h, p)
        }
        apptDays.filter { it.isAfter(today) }.distinct().forEach { d ->
            val k = col(d) ?: return@forEach
            p.style = Paint.Style.STROKE; p.strokeWidth = context.pxf(1.5f); p.color = apptLine
            canvas.drawCircle(k * cw + cw / 2, cy, context.pxf(15) - context.pxf(0.75f), p)
            p.style = Paint.Style.FILL
        }
        cols(dlFar)?.let { range ->
            val y = context.pxf(74)
            val first = range.first; val last = range.last
            val startsHere = monday.plusDays(first.toLong()) == today
            val endsHere = monday.plusDays(last.toLong()) == dlFar
            val l = if (startsHere) first * cw + cw / 2 else first * cw
            val rr = if (endsHere) last * cw + cw / 2 else (last + 1) * cw
            p.color = dlLine
            if (l < rr) { r.set(l, y - context.pxf(1.5f), rr, y + context.pxf(1.5f)); canvas.drawRoundRect(r, context.pxf(1.5f), context.pxf(1.5f), p) }
        }
        dlDays.filter { it.isAfter(today) }.distinct().forEach { d ->
            val k = col(d) ?: return@forEach
            p.color = dl
            canvas.drawCircle(k * cw + cw / 2, context.pxf(74), context.pxf(4), p)
        }
    }
}
