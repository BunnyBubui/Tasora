package th.ogay.tasora
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
class TaskWidget:AppWidgetProvider(){
    override fun onUpdate(context:Context,manager:AppWidgetManager,ids:IntArray){refresh(context)}
    companion object{
        fun refresh(context:Context,snapshot:List<Task>?=null){
            val manager=AppWidgetManager.getInstance(context);val ids=manager.getAppWidgetIds(ComponentName(context,TaskWidget::class.java));if(ids.isEmpty())return
            val tasks=snapshot?:TaskStore(context).use{it.all()};val pending=tasks.filter{!it.done}.sortedWith(compareBy<Task>{it.priority}.thenBy{if(it.reminder>0)it.reminder else Long.MAX_VALUE})
            val v=RemoteViews(context.packageName,R.layout.task_widget)
            v.setTextViewText(R.id.widget_summary,"เหลือ "+pending.size+" งาน")
            v.setTextViewText(R.id.widget_tasks,pending.take(3).joinToString("\n"){"P"+it.priority+"  "+it.title}.ifBlank{"ไม่มีงานค้าง"})
            v.setOnClickPendingIntent(R.id.widget_root,PendingIntent.getActivity(context,4,Intent(context,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            manager.updateAppWidget(ids,v)
        }
    }
}
