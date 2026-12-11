package th.ogay.tasora

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The jar and the pile inside it. Everything is laid out in the jar's own 260 by 320 box and scaled to the view,
 * so the same class draws the small jar on the home card and the big one on the sheet.
 *
 * The pile normally rests in the places [JarPack] fixes, which keeps the jar steady between screens. When the
 * phone is tilted or shaken the pieces come loose and are moved by a small physics step instead, until they
 * settle again. Nothing moves while the view is not live, so a jar on the home screen costs one pass of stamps.
 */
class JarView(c: Context) : View(c) {

    /** Pieces in this jar, 0 to a hundred. */
    var pieces = 0
        set(v) { val n = v.coerceIn(0, CoinSettings.CAP); if (field != n) { field = n; invalidate() } }
    /** How many of them arrived today: those get a warm halo. */
    var fresh = 0
        set(v) { if (field != v) { field = v; invalidate() } }
    /** A full jar is closed with a lid before it goes on the shelf. */
    var lid = false
        set(v) { if (field != v) { field = v; invalidate() } }
    /** The dashed line and the number that mark where a hundred reaches. */
    var mark = false
    /** Small jars skip the shine and the thin strokes, which do not read at that size. */
    var mini = false
    /** A dashed ring on the floor showing where the first piece will land. */
    var ghost = false
        set(v) { if (field != v) { field = v; invalidate() } }
    /** Gold coins instead of crystal stars. Changing it runs the change as a short cross-fade. */
    var coinForm = false
        set(v) { if (field != v) { field = v; morphTo(if (v) 1f else 0f) } }
    /** While live the view runs its own frames: physics, settling and the light following the phone. */
    var live = false
        set(v) { if (field != v) { field = v; if (v) { last = 0L; postInvalidateOnAnimation() } } }

    private var morph = 0f
    private var morphFrom = 0f
    private var morphAt = 0L
    private var light = 40f
    private var targetLight = 40f
    private var gx = 0f
    private var gy = 1f
    private var squashAt = 0L
    private var last = 0L
    private var asleepFor = 0f

    // One entry per piece: where it is now, how fast, and how it lies. Box coordinates.
    private val px = FloatArray(CoinSettings.CAP)
    private val py = FloatArray(CoinSettings.CAP)
    private val vx = FloatArray(CoinSettings.CAP)
    private val vy = FloatArray(CoinSettings.CAP)
    private val spin = FloatArray(CoinSettings.CAP)
    private var loose = false
    private val rnd = java.util.Random()

    private val body = Path()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val stamp = Paint(Paint.FILTER_BITMAP_FLAG)
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private var builtFor = 0f
    private var haloFor = 0f

    init {
        for (i in 0 until CoinSettings.CAP) { px[i] = JarPack.x(i); py[i] = JarPack.y(i); spin[i] = JarPack.spin(i) }
    }

    /** The scale from the jar's own box to pixels. */
    private fun scale(): Float = if (width <= 0) 1f else width / JarPack.BOX_W
    private fun pieceRadius(): Float = JarPack.PIECE_R * scale()

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec)
        setMeasuredDimension(w, Math.round(w * JarPack.BOX_H / JarPack.BOX_W))
    }

    /** Pieces land and the jar gives a little under the weight. */
    fun drop(n: Int) {
        if (n <= 0) return
        pieces = (pieces + n).coerceAtMost(CoinSettings.CAP)
        squashAt = SystemClock.uptimeMillis()
        if (!Motion.reduced(context)) postInvalidateOnAnimation()
    }

    /** Lifts the pieces near the top and throws them about. [strength] is roughly how hard the phone was shaken. */
    fun stir(strength: Float) {
        if (pieces == 0 || Motion.reduced(context)) return
        loose = true
        asleepFor = 0f
        val k = min(pieces, 6 + (strength * 14f).toInt())
        for (i in pieces - k until pieces) {
            if (i < 0) continue
            vx[i] += (rnd.nextFloat() - 0.5f) * 460f * strength
            vy[i] -= (40f + rnd.nextFloat() * 520f) * strength
        }
        last = 0L
        postInvalidateOnAnimation()
    }

    /** Where the light comes from and which way is down, both from the phone's own sensors. */
    fun setTilt(lightDeg: Float, downX: Float, downY: Float) {
        targetLight = lightDeg
        gx = downX
        gy = downY
        invalidate()
    }

    private fun morphTo(target: Float) {
        if (Motion.reduced(context)) { morph = target; morphFrom = target; invalidate(); return }
        morphFrom = morph
        morphAt = SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
    }

    private fun buildBody() {
        val s = scale()
        if (builtFor == s) return
        builtFor = s
        body.reset()
        fun l(x: Float, y: Float) = body.lineTo(x * s, y * s)
        body.moveTo(46f * s, 28f * s)
        l(46f, 52f)
        body.cubicTo(46f * s, 70f * s, 14f * s, 72f * s, 14f * s, 104f * s)
        l(14f, 280f)
        body.cubicTo(14f * s, 300f * s, 28f * s, 312f * s, 48f * s, 312f * s)
        l(212f, 312f)
        body.cubicTo(232f * s, 312f * s, 246f * s, 300f * s, 246f * s, 280f * s)
        l(246f, 104f)
        body.cubicTo(246f * s, 72f * s, 214f * s, 70f * s, 214f * s, 52f * s)
        l(214f, 28f)
    }

    /** One physics step. Pieces fall the way the phone says is down, bounce off the glass and push each other apart. */
    private fun stepPhysics(dt: Float) {
        val n = pieces
        if (n == 0) { loose = false; return }
        val r = JarPack.PIECE_R
        val g = 1100f
        var fastest = 0f
        for (i in 0 until n) {
            vx[i] += gx * g * dt
            vy[i] += gy * g * dt
            vx[i] *= 0.995f
            vy[i] *= 0.995f
            px[i] += vx[i] * dt
            py[i] += vy[i] * dt
        }
        // Push overlapping pieces apart. Two passes keep a hundred of them from stacking into each other.
        for (pass in 0 until 2) {
            for (i in 0 until n) {
                for (j in i + 1 until n) {
                    val dx = px[j] - px[i]
                    val dy = py[j] - py[i]
                    if (abs(dx) > 2 * r || abs(dy) > 2 * r) continue
                    val d2 = dx * dx + dy * dy
                    val min2 = (1.84f * r) * (1.84f * r)
                    if (d2 >= min2 || d2 < 0.0001f) continue
                    val d = sqrt(d2)
                    val push = (1.84f * r - d) * 0.5f
                    val ux = dx / d
                    val uy = dy / d
                    px[i] -= ux * push; py[i] -= uy * push
                    px[j] += ux * push; py[j] += uy * push
                    val rel = (vx[j] - vx[i]) * ux + (vy[j] - vy[i]) * uy
                    if (rel < 0f) {
                        val imp = rel * 0.5f
                        vx[i] += ux * imp; vy[i] += uy * imp
                        vx[j] -= ux * imp; vy[j] -= uy * imp
                    }
                }
            }
        }
        for (i in 0 until n) {
            val lo = JarPack.leftAt(py[i], r)
            val hi = JarPack.rightAt(py[i], r)
            if (px[i] < lo) { px[i] = lo; vx[i] = -vx[i] * 0.3f }
            if (px[i] > hi) { px[i] = hi; vx[i] = -vx[i] * 0.3f }
            val floor = JarPack.FLOOR - r
            if (py[i] > floor) { py[i] = floor; vy[i] = -vy[i] * 0.22f; vx[i] *= 0.84f }
            if (py[i] < 24f) { py[i] = 24f; vy[i] = -vy[i] * 0.3f }
            spin[i] += vx[i] * dt * 0.7f
            fastest = max(fastest, hypot(vx[i], vy[i]))
        }
        // Once nothing is moving the pieces stop being simulated and the jar goes quiet again.
        if (fastest < 6f) asleepFor += dt else asleepFor = 0f
        if (asleepFor > 0.35f) { loose = false; asleepFor = 0f }
    }

    override fun onDraw(canvas: Canvas) {
        buildBody()
        val s = scale()
        val now = SystemClock.uptimeMillis()
        var again = false

        if (morphAt > 0L) {
            val f = ((now - morphAt) / 400f).coerceIn(0f, 1f)
            val target = if (coinForm) 1f else 0f
            morph = morphFrom + (target - morphFrom) * (1f - (1f - f) * (1f - f))
            if (f < 1f) again = true else morphAt = 0L
        }
        if (live) {
            val dt = if (last == 0L) 0f else ((now - last) / 1000f).coerceIn(0f, 0.05f)
            last = now
            val turn = shortestTurn(light, targetLight)
            light += turn * min(1f, dt * 9f)
            if (loose && dt > 0f) stepPhysics(dt)
            // Frames are only asked for while something is actually moving, so a jar sitting still costs nothing.
            if (loose || abs(turn) > 0.2f) again = true else last = 0L
        } else {
            light = targetLight
        }

        // The jar gives a little when pieces land, then springs back.
        var squash = 1f
        if (squashAt > 0L) {
            val t = (now - squashAt) / 1000f
            if (t > 0.9f) squashAt = 0L else { squash = 1f - 0.04f * (1f - Motion.spring(t, 0.3f, 26f)); again = true }
        }
        canvas.save()
        if (squash != 1f) {
            canvas.scale(1f / squash, squash, width / 2f, 312f * s)
        }

        // Shadow, glass, then the pieces behind the front edge.
        fillPaint.shader = null
        fillPaint.color = Color.argb(26, 16, 24, 40)
        box.set(width / 2f - 112f * s, 309f * s, width / 2f + 112f * s, 323f * s)
        canvas.drawOval(box, fillPaint)
        fillPaint.shader = LinearGradient(0f, 100f * s, 0f, 312f * s,
            context.getColor(R.color.jar_glass_top), context.getColor(R.color.jar_glass_bottom), Shader.TileMode.CLAMP)
        canvas.drawPath(body, fillPaint)
        fillPaint.shader = null

        canvas.save()
        canvas.clipPath(body)
        if (mark) {
            strokePaint.color = context.getColor(R.color.gold_dark)
            strokePaint.alpha = 140
            strokePaint.strokeWidth = max(1f, 2f * s)
            strokePaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f * s, 6f * s), 0f)
            canvas.drawLine(0f, JarPack.FULL_Y * s, width.toFloat(), JarPack.FULL_Y * s, strokePaint)
            strokePaint.pathEffect = null
            strokePaint.alpha = 255
        }
        if (ghost && pieces == 0) {
            strokePaint.color = context.getColor(R.color.gold_dark)
            strokePaint.alpha = 190
            strokePaint.strokeWidth = max(1f, 2f * s)
            strokePaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(5f * s, 5f * s), 0f)
            canvas.drawCircle(width / 2f, (JarPack.FLOOR - JarPack.PIECE_R) * s, 12f * s, strokePaint)
            strokePaint.pathEffect = null
            strokePaint.alpha = 255
        }
        drawPieces(canvas, s)
        canvas.restore()

        if (!mini) {
            strokePaint.color = context.getColor(R.color.jar_line)
            strokePaint.strokeWidth = 2.2f * s
            canvas.drawPath(body, strokePaint)
            strokePaint.color = Color.argb(102, 255, 255, 255)
            strokePaint.strokeWidth = 6f * s
            canvas.drawLine(30f * s, 120f * s, 30f * s, 268f * s, strokePaint)
            canvas.drawLine(30f * s, 284f * s, 30f * s, 292f * s, strokePaint)
            strokePaint.strokeWidth = 4f * s
            strokePaint.color = Color.argb(77, 255, 255, 255)
            canvas.drawLine(231f * s, 150f * s, 231f * s, 230f * s, strokePaint)
        } else {
            strokePaint.color = context.getColor(R.color.jar_line)
            strokePaint.strokeWidth = 5f * s
            canvas.drawPath(body, strokePaint)
        }
        if (lid) {
            fillPaint.color = context.getColor(R.color.jar_lid)
            box.set(30f * s, 2f * s, 230f * s, 30f * s)
            canvas.drawRoundRect(box, 10f * s, 10f * s, fillPaint)
            fillPaint.color = Color.argb(56, 255, 255, 255)
            box.set(30f * s, 2f * s, 230f * s, 11f * s)
            canvas.drawRoundRect(box, 4.5f * s, 4.5f * s, fillPaint)
        } else {
            fillPaint.color = Color.argb(191, 255, 255, 255)
            box.set(36f * s, 14f * s, 224f * s, 29f * s)
            canvas.drawRoundRect(box, 7.5f * s, 7.5f * s, fillPaint)
            strokePaint.color = context.getColor(R.color.jar_line)
            strokePaint.strokeWidth = if (mini) 5f * s else 2.2f * s
            canvas.drawRoundRect(box, 7.5f * s, 7.5f * s, strokePaint)
        }
        canvas.restore()
        if (again && !Motion.reduced(context)) postInvalidateOnAnimation()
    }

    private fun drawPieces(canvas: Canvas, s: Float) {
        if (pieces == 0) return
        val r = pieceRadius()
        val crystal = StarSet.of(r, false)
        val gold = if (morph > 0.01f) StarSet.of(r, true) else null
        val firstFresh = pieces - fresh.coerceAtMost(pieces)
        for (i in 0 until pieces) {
            val x: Float; val y: Float; val sp: Float
            if (loose) { x = px[i] * s; y = py[i] * s; sp = spin[i] }
            else { x = JarPack.x(i) * s; y = JarPack.y(i) * s; sp = JarPack.spin(i) }
            if (i >= firstFresh && morph < 0.5f) {
                // Today's pieces glow a little, so what was earned since this morning stands out in the pile.
                if (haloFor != r) {
                    haloFor = r
                    halo.shader = android.graphics.RadialGradient(0f, 0f, r * 1.9f,
                        intArrayOf(context.getColor(R.color.gold), android.graphics.Color.TRANSPARENT), floatArrayOf(0.25f, 1f), Shader.TileMode.CLAMP)
                }
                halo.alpha = ((1f - morph * 2f) * 120).toInt().coerceIn(0, 255)
                canvas.save()
                canvas.translate(x, y)
                canvas.drawCircle(0f, 0f, r * 1.9f, halo)
                canvas.restore()
            }
            if (morph < 0.99f) {
                stamp.alpha = ((1f - morph) * 255).toInt().coerceIn(0, 255)
                crystal.stamp(canvas, x, y, sp, light, stamp)
            }
            if (gold != null) {
                stamp.alpha = (morph * 255).toInt().coerceIn(0, 255)
                gold.stamp(canvas, x, y, sp, light, stamp)
            }
        }
        stamp.alpha = 255
    }

    /** Keeps the light turning the short way round instead of unwinding through a whole circle. */
    private fun shortestTurn(from: Float, to: Float): Float {
        var d = (to - from) % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }

    /** Puts every piece back where [JarPack] says it belongs, for when a sheet is closed. */
    fun settle() {
        loose = false
        for (i in 0 until CoinSettings.CAP) { px[i] = JarPack.x(i); py[i] = JarPack.y(i); vx[i] = 0f; vy[i] = 0f; spin[i] = JarPack.spin(i) }
        invalidate()
    }
}

/**
 * Listens to the phone while a jar is on screen: which way is down, where the light falls and whether the phone
 * was shaken. Nothing is registered until [start] is called and everything stops on [stop], so a jar that is not
 * being looked at costs no battery.
 */
class JarSensors(c: Context, private val jar: JarView) : SensorEventListener {
    private val manager = c.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var lastShake = 0L
    private var smoothX = 0f
    private var smoothY = 9.81f

    fun start() {
        val s = sensor ?: return
        manager?.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() { manager?.unregisterListener(this) }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onSensorChanged(e: SensorEvent) {
        val ax = e.values[0]
        val ay = e.values[1]
        // How hard the reading jumped, which is what a shake looks like from here.
        val jolt = hypot(ax - smoothX, ay - smoothY)
        smoothX += (ax - smoothX) * 0.25f
        smoothY += (ay - smoothY) * 0.25f
        // The sensor reads the way up, so down on screen is the other way: x flips, y does not.
        val m = max(1f, hypot(smoothX, smoothY))
        jar.setTilt(40f - 1.6f * Math.toDegrees(atan2(-smoothX.toDouble(), max(0.5f, smoothY).toDouble())).toFloat(), -smoothX / m, smoothY / m)
        val now = SystemClock.uptimeMillis()
        if (jolt > 11f && now - lastShake > 220L) {
            lastShake = now
            jar.stir(min(1.4f, jolt / 22f))
        }
    }
}
