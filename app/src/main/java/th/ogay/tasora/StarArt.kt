package th.ogay.tasora

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sin

/**
 * The crystal star, cut into forty facets: ten around the middle and thirty on the arms. Each facet takes its
 * colour from how far it faces the light, so tilting the phone moves the light and the whole star changes
 * colour at once. The same shape drawn in gold, with the arms pulled in, is the coin.
 *
 * Drawing forty facets for every piece in a full jar would be a hundred stars times forty paths on every frame,
 * which no phone draws at sixty frames a second. So each star is drawn once into a small bitmap, one bitmap per
 * light angle, and the jar stamps those bitmaps. The star repeats every seventy-two degrees, so a star spun by
 * an angle under a light is the same picture as an unspun star under a light turned back by that angle, which
 * is why twelve bitmaps cover every star in the jar at every tilt.
 */
object StarArt {
    /** How many light angles are kept. Twelve covers the seventy-two degrees the shape repeats over. */
    const val VARIANTS = 12
    private const val SYM = 72f
    private const val STEP = SYM / VARIANTS

    /** Which bitmap shows a star spun by [spin] under a light coming from [light]. Both in degrees. */
    fun variant(light: Float, spin: Float): Int {
        var a = (light - spin) % SYM
        if (a < 0f) a += SYM
        return (round(a / STEP).toInt()) % VARIANTS
    }

    // Crystal: a cool blue-grey in shadow through to near white in the light.
    private val DARK = Color.rgb(112, 134, 170)
    private val MID = Color.rgb(184, 205, 234)
    private val LIGHT = Color.rgb(252, 254, 255)
    private val FLASH = Color.rgb(238, 243, 252)
    private val TABLE_DARK = Color.rgb(84, 94, 112)
    private val TABLE_MID = Color.rgb(150, 160, 178)
    private val TABLE_LIGHT = Color.rgb(222, 229, 240)
    private val GOLD_DARK = Color.rgb(150, 96, 14)
    private val GOLD_MID = Color.rgb(238, 170, 40)
    private val GOLD_LIGHT = Color.rgb(255, 232, 150)
    private val RIM = Color.rgb(129, 151, 184)
    private val GOLD_RIM = Color.rgb(185, 119, 14)
    private val AMBER = Color.rgb(242, 176, 58)

    private fun mix(a: Int, b: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt())
    }

    /** The colour of one facet. [b] is how much it faces the light, 0 to 1. */
    private fun facet(b: Float, j: Int, gold: Boolean, table: Boolean): Int {
        val v = b.coerceIn(0f, 1f)
        val d = if (gold) GOLD_DARK else if (table) TABLE_DARK else DARK
        val m = if (gold) GOLD_MID else if (table) TABLE_MID else MID
        val l = if (gold) GOLD_LIGHT else if (table) TABLE_LIGHT else LIGHT
        val c = if (v < 0.5f) mix(d, m, v * 2f) else mix(m, l, (v - 0.5f) * 2f)
        // Neighbouring facets differ a little so the cut stays readable where two of them face the light alike.
        val k = (j % 2) * 4
        return Color.rgb((Color.red(c) - k).coerceIn(0, 255), (Color.green(c) - k / 2).coerceIn(0, 255), Color.blue(c))
    }

    private fun points(r: Float, inner: Float, out: FloatArray) {
        for (k in 0 until 10) {
            val a = Math.toRadians((-90 + 36 * k).toDouble())
            val rad = if (k % 2 == 0) r else inner
            out[k * 2] = (rad * cos(a)).toFloat()
            out[k * 2 + 1] = (rad * sin(a)).toFloat()
        }
    }

    /**
     * Draws one star centred on [cx], [cy]. [light] is where the light comes from in degrees. [round] pulls the
     * inner corners out towards the tips, so 0 is a star and 1 is a disc; [gold] turns the crystal into metal.
     */
    fun draw(canvas: Canvas, cx: Float, cy: Float, r: Float, light: Float, round: Float = 0f, gold: Boolean = false, check: Boolean = false) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; color = Color.argb(115, 255, 255, 255)
            strokeWidth = max(0.6f, r * 0.022f); strokeJoin = Paint.Join.ROUND
        }
        val rin = r * 0.445f
        val innerR = rin + (r - rin) * round.coerceIn(0f, 1f)
        val p = FloatArray(20)
        val q = FloatArray(20)
        points(r, innerR, p)
        points(r * 0.47f, innerR * 0.47f, q)
        val path = Path()
        fun tri(ax: Float, ay: Float, bx: Float, by: Float, cx2: Float, cy2: Float, color: Int) {
            path.reset()
            path.moveTo(cx + ax, cy + ay); path.lineTo(cx + bx, cy + by); path.lineTo(cx + cx2, cy + cy2); path.close()
            fill.color = color
            canvas.drawPath(path, fill)
            canvas.drawPath(path, edge)
        }
        // The thirty facets on the arms.
        for (j in 0 until 10) {
            val th = -90f + 36f * j + 18f
            val a = j; val b = (j + 1) % 10
            fun lit(off: Float) = 0.5f + 0.5f * cos(Math.toRadians((th + off - light).toDouble())).toFloat()
            tri(p[a * 2], p[a * 2 + 1], p[b * 2], p[b * 2 + 1], q[a * 2], q[a * 2 + 1], facet(lit(-10f), j, gold, false))
            tri(q[a * 2], q[a * 2 + 1], p[b * 2], p[b * 2 + 1], q[b * 2], q[b * 2 + 1], facet(lit(10f), j + 1, gold, false))
        }
        // The ten facets of the table, around the centre.
        for (j in 0 until 10) {
            val th = -90f + 36f * j + 18f
            val a = j; val b = (j + 1) % 10
            val lit = 0.5f + 0.5f * cos(Math.toRadians((th - light - 35f).toDouble())).toFloat()
            tri(0f, 0f, q[a * 2], q[a * 2 + 1], q[b * 2], q[b * 2 + 1], facet(lit, j, gold, true))
        }
        // Amber glints where a facet catches the light at just the right angle. Metal has none.
        if (!gold) {
            for (j in 0 until 10) {
                val th = -90f + 36f * j + 18f
                val c0 = cos(Math.toRadians((th - light - 75f).toDouble())).toFloat()
                val gl = if (c0 <= 0f) 0f else c0 * c0 * c0
                if (gl > 0.2f) {
                    val a = j; val b = (j + 1) % 10
                    val m1x = q[a * 2] + (p[a * 2] - q[a * 2]) * 0.35f; val m1y = q[a * 2 + 1] + (p[a * 2 + 1] - q[a * 2 + 1]) * 0.35f
                    val m2x = q[b * 2] + (p[b * 2] - q[b * 2]) * 0.6f; val m2y = q[b * 2 + 1] + (p[b * 2 + 1] - q[b * 2 + 1]) * 0.6f
                    val m3x = (q[a * 2] + p[b * 2]) / 2f; val m3y = (q[a * 2 + 1] + p[b * 2 + 1]) / 2f
                    path.reset()
                    path.moveTo(cx + m1x, cy + m1y); path.lineTo(cx + m2x, cy + m2y); path.lineTo(cx + m3x, cy + m3y); path.close()
                    fill.color = AMBER
                    fill.alpha = (210 * gl).toInt().coerceIn(0, 255)
                    canvas.drawPath(path, fill)
                    fill.alpha = 255
                }
            }
        }
        // A thin rim so the star holds its shape against a pale jar.
        path.reset()
        path.moveTo(cx + p[0], cy + p[1])
        for (k in 1 until 10) path.lineTo(cx + p[k * 2], cy + p[k * 2 + 1])
        path.close()
        edge.color = if (gold) GOLD_RIM else RIM
        edge.strokeWidth = max(0.7f, r * 0.03f)
        canvas.drawPath(path, edge)
        if (check) {
            val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; color = Color.argb(220, 138, 90, 10)
                strokeWidth = max(1.4f, r * 0.15f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
            }
            path.reset()
            path.moveTo(cx - 0.36f * r, cy + 0.02f * r); path.lineTo(cx - 0.08f * r, cy + 0.30f * r); path.lineTo(cx + 0.40f * r, cy - 0.28f * r)
            canvas.drawPath(path, tick)
        }
    }
}

/**
 * The twelve bitmaps for one size of star, drawn once and kept. A jar, a card and a line of text each ask for the
 * size they need; a size already drawn is reused. The whole set for a jar-sized star is a few hundred kilobytes.
 */
class StarSet private constructor(val radius: Float, val gold: Boolean) {
    private val frames = arrayOfNulls<Bitmap>(StarArt.VARIANTS)
    /** Half the bitmap, which is where the star's centre sits. */
    val half: Float = radius + 2f

    fun frame(index: Int): Bitmap {
        val i = ((index % StarArt.VARIANTS) + StarArt.VARIANTS) % StarArt.VARIANTS
        frames[i]?.let { return it }
        val size = Math.ceil((half * 2).toDouble()).toInt().coerceAtLeast(4)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        StarArt.draw(Canvas(bmp), size / 2f, size / 2f, radius, i * (72f / StarArt.VARIANTS), if (gold) 1f else 0f, gold)
        frames[i] = bmp
        return bmp
    }

    /** Stamps one piece: [spin] is how the piece lies in the jar, [light] where the light comes from. */
    fun stamp(canvas: Canvas, x: Float, y: Float, spin: Float, light: Float, paint: Paint?) {
        val bmp = frame(StarArt.variant(light, spin))
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(spin)
        canvas.drawBitmap(bmp, -half, -half, paint)
        canvas.restore()
    }

    companion object {
        private val cache = HashMap<Long, StarSet>()
        /** The set for this radius in pixels, rounded to the nearest pixel so near-equal sizes share one set. */
        fun of(radiusPx: Float, gold: Boolean): StarSet {
            val r = max(3f, round(radiusPx))
            val key = r.toLong() * 2 + (if (gold) 1 else 0)
            return cache.getOrPut(key) { StarSet(r, gold) }
        }
        /** Frees the bitmaps when memory runs short. They are drawn again on demand. */
        fun trim() { cache.clear() }
    }
}

/** One star at a fixed size, for a line of text or a small tile. */
class StarIcon(private val sizePx: Int, private val light: Float = 25f, private val gold: Boolean = false) : Drawable() {
    override fun draw(canvas: Canvas) {
        val b = bounds
        val r = (if (sizePx > 0) sizePx else minOf(b.width(), b.height())) / 2f - 1f
        if (r <= 1f) return
        StarArt.draw(canvas, b.exactCenterX(), b.exactCenterY(), r, light, 0f, gold)
    }
    override fun getIntrinsicWidth(): Int = sizePx
    override fun getIntrinsicHeight(): Int = sizePx
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Where every piece lies in a full jar, in the jar's own 260 by 320 box. The first pieces never move as more arrive. */
object JarPack {
    const val BOX_W = 260f
    const val BOX_H = 320f
    const val FLOOR = 308f
    const val PIECE_R = 11f
    /** The dashed line that marks a full jar. */
    const val FULL_Y = 98f

    /** x, y and spin for each of the hundred places, in rows of ten and nine, the top row filling from the middle. */
    val slots: FloatArray = build()

    private fun build(): FloatArray {
        val rnd = java.util.Random(11)
        val out = FloatArray(CoinSettings.CAP * 3)
        var n = 0
        var k = 0
        while (n < CoinSettings.CAP) {
            val even = k % 2 == 0
            val count = if (even) 10 else 9
            val x0 = if (even) 28.3f else 39.6f
            val y = FLOOR - PIECE_R - k * 19.4f
            // The middle of a row fills first, so the pile keeps a gentle mound instead of a flat edge.
            val order = (0 until count).sortedBy { abs(it - (count - 1) / 2f) + (rnd.nextFloat() - 0.5f) * 1.8f }
            for (i in order) {
                if (n >= CoinSettings.CAP) break
                out[n * 3] = x0 + 22.6f * i + (rnd.nextFloat() - 0.5f) * 2.2f
                out[n * 3 + 1] = y + (rnd.nextFloat() - 0.5f) * 2.6f
                out[n * 3 + 2] = (rnd.nextFloat() - 0.5f) * 56f
                n++
            }
            k++
        }
        return out
    }

    fun x(i: Int) = slots[i * 3]
    fun y(i: Int) = slots[i * 3 + 1]
    fun spin(i: Int) = slots[i * 3 + 2]

    /** How far left and right a piece of radius [r] may sit at height [y]: the neck is narrower than the body. */
    fun leftAt(y: Float, r: Float): Float = if (y >= 104f) 17f + r else if (y <= 52f) 49f + r else 49f - 32f * (y - 52f) / 52f + r
    fun rightAt(y: Float, r: Float): Float = BOX_W - leftAt(y, r)
}
