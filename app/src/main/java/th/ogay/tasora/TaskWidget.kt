package th.ogay.tasora
import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import java.time.LocalDate
class TaskWidget:AppWidgetProvider(){
    override fun onUpdate(context:Context,manager:AppWidgetManager,ids:IntArray){refresh(context)}
    override fun onReceive(context:Context,intent:Intent){
        if(intent.action==MIDNIGHT){refresh(context);return}
        super.onReceive(context,intent)
    }
    companion object{
        const val MIDNIGHT="th.ogay.tasora.WIDGET_MIDNIGHT"
        fun refresh(context:Context,snapshot:List<Task>?=null){
            val manager=AppWidgetManager.getInstance(context);val ids=manager.getAppWidgetIds(ComponentName(context,TaskWidget::class.java));if(ids.isEmpty())return
            val tasks=snapshot?:TaskStore(context).use{it.all()};val pending=tasks.filter{!it.done&&!it.isAppointment}.sortedWith(compareBy<Task>{it.priority}.thenBy{if(it.reminder>0)it.reminder else Long.MAX_VALUE})
            val v=RemoteViews(context.packageName,R.layout.task_widget)
            v.setTextViewText(R.id.widget_summary,"เหลือ "+pending.size+" งาน")
            v.setTextViewText(R.id.widget_tasks,pending.take(3).joinToString("\n"){"P"+it.priority+"  "+it.title}.ifBlank{"ไม่มีงานค้าง"})
            val goal=Goal.load(context)
            if(goal==null)v.setViewVisibility(R.id.widget_goal,View.GONE)
            else{
                val look=goal.look()
                v.setViewVisibility(R.id.widget_goal,View.VISIBLE)
                v.setTextViewText(R.id.widget_goal_text,goal.text)
                v.setTextViewText(R.id.widget_goal_days,if(look.kind==Goal.Kind.DONE)"สำเร็จ" else look.big)
                v.setTextViewText(R.id.widget_goal_unit,look.unit)
                v.setInt(R.id.widget_goal,"setBackgroundResource",if(look.kind==Goal.Kind.LATE)R.drawable.widget_late_bg else R.drawable.widget_goal_bg)
            }
            v.setOnClickPendingIntent(R.id.widget_root,PendingIntent.getActivity(context,4,Intent(context,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            manager.updateAppWidget(ids,v)
            scheduleMidnight(context)
        }
        /** The day count must change at midnight even when the app is closed. */
        private fun scheduleMidnight(context:Context){
            val at=Clock.startOf(LocalDate.now().plusDays(1))+5000L
            val pi=PendingIntent.getBroadcast(context,7,Intent(context,TaskWidget::class.java).setAction(MIDNIGHT),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC,at,pi)
        }
    }
}
