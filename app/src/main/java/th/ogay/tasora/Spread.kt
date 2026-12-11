package th.ogay.tasora

import android.content.Context
import android.view.View
import android.view.ViewGroup

/** Places things that overlap in time without letting them cover each other. */
object Spread {
    /** One block on the day timeline, in minutes from midnight. */
    class Span(val start: Int, val end: Int)

    /**
     * Gives each span a column and the number of columns its group needs.
     * [spans] must be sorted by start, then longest first. Spans that touch only at an end do not overlap.
     * A group never uses more than [maxCols] columns; when it needs more, the extra spans share the column that frees up first.
     */
    fun lanes(spans: List<Span>, maxCols: Int): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>(spans.size)
        var i = 0
        while (i < spans.size) {
            var j = i
            var groupEnd = spans[i].end
            while (j + 1 < spans.size && spans[j + 1].start < groupEnd) { j++; groupEnd = maxOf(groupEnd, spans[j].end) }
            val colEnds = ArrayList<Int>()
            val cols = IntArray(j - i + 1)
            for (k in i..j) {
                val s = spans[k]
                var col = colEnds.indexOfFirst { it <= s.start }
                if (col < 0) {
                    if (colEnds.size < maxCols) { colEnds.add(s.end); col = colEnds.size - 1 }
                    else { col = colEnds.indices.minByOrNull { colEnds[it] }!!; colEnds[col] = maxOf(colEnds[col], s.end) }
                } else colEnds[col] = s.end
                cols[k - i] = col
            }
            for (k in i..j) out.add(cols[k - i] to colEnds.size)
            i = j + 1
        }
        return out
    }

    /** Pushes each centre down until it is at least [gap] below the one before. [ys] must be sorted ascending. */
    fun stack(ys: List<Float>, gap: Float): List<Float> {
        val out = ArrayList<Float>(ys.size)
        for (y in ys) out.add(if (out.isEmpty()) y else maxOf(y, out.last() + gap))
        return out
    }
}

/** Lays children out left to right and starts a new line when the next one does not fit. */
class FlowRow(c: Context) : ViewGroup(c) {
    override fun checkLayoutParams(p: LayoutParams?) = p is MarginLayoutParams
    override fun generateDefaultLayoutParams() = MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    override fun generateLayoutParams(p: LayoutParams?) = MarginLayoutParams(p)
    override fun generateLayoutParams(attrs: android.util.AttributeSet?) = MarginLayoutParams(context, attrs)

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val maxW = MeasureSpec.getSize(wSpec) - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var rowH = 0
        var widest = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (v.visibility == View.GONE) continue
            val lp = v.layoutParams as MarginLayoutParams
            measureChildWithMargins(v, wSpec, paddingLeft + paddingRight, hSpec, 0)
            val w = v.measuredWidth + lp.leftMargin + lp.rightMargin
            val h = v.measuredHeight + lp.topMargin + lp.bottomMargin
            if (x > 0 && x + w > maxW) { x = 0; y += rowH; rowH = 0 }
            x += w
            rowH = maxOf(rowH, h)
            widest = maxOf(widest, x)
        }
        setMeasuredDimension(resolveSize(widest + paddingLeft + paddingRight, wSpec), resolveSize(y + rowH + paddingTop + paddingBottom, hSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxW = r - l - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var rowH = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (v.visibility == View.GONE) continue
            val lp = v.layoutParams as MarginLayoutParams
            val w = v.measuredWidth + lp.leftMargin + lp.rightMargin
            val h = v.measuredHeight + lp.topMargin + lp.bottomMargin
            if (x > 0 && x + w > maxW) { x = 0; y += rowH; rowH = 0 }
            val left = paddingLeft + x + lp.leftMargin
            val top = paddingTop + y + lp.topMargin
            v.layout(left, top, left + v.measuredWidth, top + v.measuredHeight)
            x += w
            rowH = maxOf(rowH, h)
        }
    }
}
