package th.ogay.tasora

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min

/** A star the size of a line of text, for "วันนี้ 14 เหรียญ" and the prices. */
fun Context.starGlyph(sizeDp: Int, gold: Boolean = false): View = View(this).apply {
    background = StarIcon(px(sizeDp), 25f, gold)
    layoutParams = LinearLayout.LayoutParams(px(sizeDp), px(sizeDp))
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

/** Puts a small star in front of a number inside a text view. */
fun TextView.leadingStar(sizeDp: Int) {
    val d = StarIcon(context.px(sizeDp))
    d.setBounds(0, 0, context.px(sizeDp), context.px(sizeDp))
    setCompoundDrawablesRelative(d, null, null, null)
    compoundDrawablePadding = context.px(6)
}

/**
 * The jar card on the home screen: what today gave, what is left to spend, and the jar itself filling up.
 * Tapping it opens the jar sheet; holding it turns the stars into coins and back.
 */
class JarCard(c: Context, private val onOpen: () -> Unit, private val onForm: (Boolean) -> Unit) : LinearLayout(c) {
    private val title = c.text("โหลเหรียญ", 12f, c.getColor(R.color.muted))
    private val big = c.text("", 22f, c.getColor(R.color.ink), true)
    private val sub = c.text("", 12f, c.getColor(R.color.muted)).apply { maxLines = 1 }
    val jar = JarView(c)
    private var state: JarState? = null

    init {
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(c.getColor(R.color.card), c.pxf(24))
        setPadding(c.px(20), c.px(10), c.px(12), c.px(10))
        minimumHeight = c.px(96)
        isClickable = true
        isFocusable = true
        val col = LinearLayout(c).apply { orientation = VERTICAL }
        col.addView(title)
        big.leadingStar(20)
        col.addView(big)
        col.addView(sub)
        addView(col, lp(0, WRAP, 1f))
        jar.mini = true
        addView(jar, lp(c.px(62), WRAP))
        setOnClickListener { onOpen() }
        setOnLongClickListener {
            val next = !jar.coinForm
            jar.coinForm = next
            Haptics.tick(this)
            onForm(next)
            true
        }
        pressable(0.985f)
    }

    fun set(s: JarState, coinForm: Boolean) {
        state = s
        jar.coinForm = coinForm
        jar.pieces = s.inJar
        jar.fresh = min(s.today, s.inJar)
        jar.ghost = s.earned == 0
        big.text = "วันนี้ " + s.today + " เหรียญ"
        sub.text = when {
            s.earned == 0 -> "ติ๊กงานแรก ดาวจะตกลงมาที่นี่"
            Coins.toFull(s.earned) <= 10 -> "ใช้ได้ " + s.balance + "  โหลที่ " + (s.jarsFull + 1) + " อีก " + Coins.toFull(s.earned) + " ดวงจะเต็ม"
            else -> "ใช้ได้ " + s.balance + "  โหลที่ " + (s.jarsFull + 1) + " เต็ม " + s.inJar
        }
        // A jar within ten pieces of full gets a gold edge, so the last stretch is visible without a word of nagging.
        background = if (s.earned > 0 && Coins.toFull(s.earned) <= 10)
            rounded(context.getColor(R.color.card), context.pxf(24), context.px(1.5f), context.getColor(R.color.gold))
        else rounded(context.getColor(R.color.card), context.pxf(24))
        contentDescription = "โหลเหรียญ วันนี้ " + s.today + " เหรียญ ใช้ได้ " + s.balance
    }

    /** Pieces land in the jar on the card. */
    fun drop(n: Int) { jar.drop(n) }
}

/**
 * The stars that fly from a ticked task into the jar. When the jar card is off screen there is nowhere for them
 * to land, so a short pill at the top says what was given instead.
 */
object CoinFly {
    fun play(a: Activity, from: Rect, jarCard: View?, count: Int, todayAfter: Int, coinForm: Boolean, onLanded: () -> Unit) {
        val content = a.findViewById<ViewGroup>(android.R.id.content) ?: return onLanded()
        val target = jarMouth(jarCard, content)
        if (count <= 0) return onLanded()
        if (target == null || Motion.reduced(a)) {
            pill(a, content, count, todayAfter, coinForm)
            onLanded()
            return
        }
        val view = FlyView(a, from.exactCenterX() - locationOf(content).first, from.exactCenterY() - locationOf(content).second,
            target.first, target.second, count, coinForm, onLanded)
        content.addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun locationOf(v: View): Pair<Float, Float> {
        val at = IntArray(2)
        v.getLocationOnScreen(at)
        return at[0].toFloat() to at[1].toFloat()
    }

    /** The mouth of the jar on the card, in the content view's own coordinates, or null when it is off screen. */
    private fun jarMouth(card: View?, content: View): Pair<Float, Float>? {
        val jar = (card as? JarCard)?.jar ?: return null
        if (!jar.isAttachedToWindow || jar.width == 0) return null
        val (cx, cy) = locationOf(content)
        val at = IntArray(2)
        jar.getLocationOnScreen(at)
        val x = at[0] - cx + jar.width / 2f
        val y = at[1] - cy + jar.height * 0.1f
        if (y < -jar.height || y > content.height + jar.height) return null
        return x to y
    }

    private fun pill(a: Activity, content: ViewGroup, count: Int, todayAfter: Int, coinForm: Boolean) {
        val row = LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(a.getColor(R.color.ink), a.pxf(17))
            setPadding(a.px(8), a.px(5), a.px(14), a.px(5))
            addView(a.starGlyph(20, coinForm))
            addView(a.text("+" + count + " เหรียญ  วันนี้ " + todayAfter, 14f, a.getColor(R.color.surface)).apply {
                setPadding(a.px(8), 0, 0, 0)
            })
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        content.addView(row, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = a.px(80) })
        if (!Motion.reduced(a)) {
            row.alpha = 0f; row.translationY = -a.pxf(8)
            row.animate().alpha(1f).translationY(0f).setDuration(220).start()
        }
        row.postDelayed({
            row.animate().alpha(0f).setDuration(if (Motion.reduced(a)) 0 else 180).withEndAction { content.removeView(row) }.start()
        }, 1200)
    }

    /** Draws the pieces on their way: each one leaves a little after the one before and arcs into the jar. */
    private class FlyView(
        c: Context, val x0: Float, val y0: Float, val x1: Float, val y1: Float,
        val count: Int, val coinForm: Boolean, val onLanded: () -> Unit
    ) : View(c) {
        private val start = SystemClock.uptimeMillis()
        private val gap = 60L
        private val travel = 420L
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
        private val cx1 = x0 + (x1 - x0) * 0.1f
        private val cy1 = min(y0, y1) - context.pxf(90)
        private val cx2 = x0 + (x1 - x0) * 0.75f
        private val cy2 = min(y0, y1) - context.pxf(50)

        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

        override fun onDraw(canvas: Canvas) {
            val now = SystemClock.uptimeMillis() - start
            val r = context.pxf(13)
            val set = StarSet.of(r, coinForm)
            var alive = false
            for (i in 0 until count) {
                val t = (now - i * gap).toFloat() / travel
                if (t < 0f) { alive = true; continue }
                if (t >= 1f) continue
                alive = true
                val u = 1 - t
                val x = u * u * u * x0 + 3 * u * u * t * cx1 + 3 * u * t * t * cx2 + t * t * t * x1
                val y = u * u * u * y0 + 3 * u * u * t * cy1 + 3 * u * t * t * cy2 + t * t * t * y1
                val scale = 1.15f - 0.85f * t * t
                halo.color = context.getColor(R.color.gold)
                halo.alpha = (70 * (1f - t)).toInt()
                canvas.drawCircle(x, y, r * 1.6f * scale, halo)
                canvas.save()
                canvas.translate(x, y)
                canvas.scale(scale, scale)
                canvas.rotate(t * 220f + i * 40f)
                val bmp = set.frame(StarArt.variant(40f, t * 220f + i * 40f))
                canvas.drawBitmap(bmp, -set.half, -set.half, paint)
                canvas.restore()
            }
            if (alive) postInvalidateOnAnimation() else finish()
        }

        private var done = false

        /** Leaves the draw pass before taking itself off the screen: a view cannot be removed while it is drawing. */
        private fun finish() {
            if (done) return
            done = true
            post {
                onLanded()
                (parent as? ViewGroup)?.removeView(this)
            }
        }
    }
}

/** A row of thin bars, one per day of the last week, under the numbers on the jar sheet. */
class WeekBars(c: Context, private val values: List<Int>) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labels = arrayOf("จ", "อ", "พ", "พฤ", "ศ", "ส", "อา")
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = c.pxf(10); textAlign = Paint.Align.CENTER; color = c.getColor(R.color.muted) }
    private val today = Clock.dayOf(System.currentTimeMillis())

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), context.px(64))
    }

    override fun onDraw(canvas: Canvas) {
        if (values.isEmpty()) return
        val top = context.pxf(4)
        val bottom = height - context.pxf(16)
        val peak = max(1, values.maxOrNull() ?: 1)
        val slot = width / values.size.toFloat()
        val bw = min(context.pxf(18), slot * 0.5f)
        values.forEachIndexed { i, v ->
            val cx = slot * (i + 0.5f)
            val h = (bottom - top) * (v / peak.toFloat())
            paint.color = context.getColor(if (i == values.size - 1) R.color.gold else R.color.line)
            val y = bottom - max(if (v > 0) context.pxf(4) else 0f, h)
            canvas.drawRoundRect(cx - bw / 2, y, cx + bw / 2, bottom, bw / 2, bw / 2, paint)
            val day = today.minusDays((values.size - 1 - i).toLong()).dayOfWeek.value - 1
            canvas.drawText(labels[day], cx, height - context.pxf(2), text)
        }
    }
}

/** Jar, name and how long it took, for the shelf of jars that are already full. */
fun Context.shelfJar(days: Int): View = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER_HORIZONTAL
    addView(JarView(context).apply { mini = true; lid = true; pieces = CoinSettings.CAP }, lp(px(40), WRAP))
    addView(text(if (days > 0) days.toString() + " วัน" else "เต็ม", 12f, getColor(R.color.muted)))
}

/** The gold pill used for prices and amounts. */
fun Context.goldPill(label: String, strong: Boolean = false): TextView =
    text(label, 13f, getColor(if (strong) R.color.on_accent else R.color.gold_txt), true).apply {
        background = rounded(getColor(if (strong) R.color.gold_dark else R.color.gold_soft), pxf(14))
        setPadding(px(10), px(4), px(10), px(4))
    }
