package th.ogay.tasora
import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
class BranchView(context:Context,attrs:AttributeSet?):View(context,attrs){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=context.getColor(R.color.line);strokeWidth=resources.displayMetrics.density*1.5f;style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND}
    private var lines=booleanArrayOf()
    private var last=true
    private val step=resources.displayMetrics.density*15
    fun bind(row:TaskTree.Row){
        lines=row.lines;last=row.last
        val p=layoutParams;p.width=(lines.size.coerceAtMost(10)*step).toInt();layoutParams=p;invalidate()
    }
    override fun onDraw(canvas:Canvas){
        super.onDraw(canvas)
        if(lines.isEmpty())return
        val visible=lines.takeLast(10)
        for(i in 0 until visible.lastIndex) if(visible[i+1]){val x=(i+.5f)*step;canvas.drawLine(x,0f,x,height.toFloat(),paint)}
        val x=(visible.size-.5f)*step;val mid=height/2f
        val path=Path().apply{moveTo(x,0f);lineTo(x,mid-4);quadTo(x,mid,x+4,mid);lineTo(width.toFloat(),mid)}
        canvas.drawPath(path,paint)
        if(!last)canvas.drawLine(x,mid,x,height.toFloat(),paint)
    }
}