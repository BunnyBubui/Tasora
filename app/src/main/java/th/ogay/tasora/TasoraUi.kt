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
fun View.pressable(scale: Float = 0.97f, before: ((MotionEvent) -> Boolean)? = null) {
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
                TapPoint.record(e)
                if (v.isEnabled) Haptics.tap(v)
                v.springBack()
            }
            MotionEvent.ACTION_CANCEL -> v.springBack()
        }
        false
    }
}

private fun View.springBack() {
    animate().scaleX(1f).scaleY(1f).setInterpolator(Motion.SPRING)
        .setDuration(if (Motion.reduced(context)) 0 else 560).start()
}

/** Small bounce used when a check circle turns on. */
fun View.pop() {
    if (Motion.reduced(context)) return
    scaleX = 0.65f
    scaleY = 0.65f
    animate().scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator(3.2f)).setDuration(420).start()
}
