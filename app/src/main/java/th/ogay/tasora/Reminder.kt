package th.ogay.tasora
import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

object Reminder {
    const val CHANNEL="task_reminders"
    private fun pending(context:Context,id:Long,early:Boolean=false,slot:Int=-1):PendingIntent {
        val path=if(slot>=0)"dl"+slot else early.toString()
        val intent=Intent(context,ReminderReceiver::class.java).setData(Uri.parse("tasora://reminder/"+id+"/"+path)).putExtra("id",id).putExtra("early",early).putExtra("slot",slot)
        return PendingIntent.getBroadcast(context,0,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    fun cancel(context:Context,id:Long){context.getSystemService(AlarmManager::class.java).apply{
        cancel(pending(context,id));cancel(pending(context,id,true))
        for(i in Deadline.names.indices)cancel(pending(context,id,slot=i))
    }}
    fun schedule(context:Context,task:Task){
        cancel(context,task.id)
        val alarm=context.getSystemService(AlarmManager::class.java)
        val now=System.currentTimeMillis()
        if(task.isDeadline){
            // v0.15: one alarm per chosen alert. Ticking the deadline cancels the rest.
            if(task.done||task.reminder<=0)return
            Deadline.alertTimes(task.reminder,task.allDay,task.advance).forEachIndexed{i,at->
                if(at>now)alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pending(context,task.id,slot=i))
            }
            return
        }
        if(task.done||task.reminder<=now)return
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,task.reminder,pending(context,task.id))
        val early=task.reminder-task.advance*60000L
        if(task.advance>0&&early>now)alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,early,pending(context,task.id,true))
    }
    fun channel(context:Context){context.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL,"Task reminders",NotificationManager.IMPORTANCE_DEFAULT))}
}
class ReminderReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        val id=intent.getLongExtra("id",-1)
        val all=TaskStore(context).use{it.all()}
        val task=all.firstOrNull{t->t.id==id}?:return
        val slot=intent.getIntExtra("slot",-1)
        val now=System.currentTimeMillis()
        val title:String;val body:String;val tagId:Int
        if(slot>=0){
            if(!task.isDeadline||task.done||task.reminder<=0)return
            val at=Deadline.alertTimes(task.reminder,task.allDay,task.advance).getOrNull(slot)?:return
            if(at<=0L||at>now+60000L)return
            val left=FlowPlan.descendants(all,task.id).count{!it.done}
            title=Deadline.alertTitle(task,slot)
            body=task.title+if(left>0)"  งานย่อยยังเหลือ "+left else ""
            tagId=10+slot
        }else{
            if(task.isDeadline)return
            val early=intent.getBooleanExtra("early",false)
            val due=if(early)task.reminder-task.advance*60000L else task.reminder
            if(task.done||task.reminder==0L||due>now||(early&&(task.advance==0||now>=task.reminder)))return
            title=if(early)"ใกล้ถึงเวลา: "+task.title else task.title
            body=task.detail.ifBlank{"ถึงเวลาแล้ว"}
            tagId=if(early)2 else 1
        }
        Reminder.channel(context)
        if(Build.VERSION.SDK_INT>=33&&context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return
        val open=PendingIntent.getActivity(context,0,Intent(context,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification=Notification.Builder(context,Reminder.CHANNEL).setSmallIcon(if(slot>=0)R.drawable.ic_s_hourglass else android.R.drawable.ic_dialog_info).setContentTitle(title).setContentText(body).setContentIntent(open).setAutoCancel(true).build()
        context.getSystemService(NotificationManager::class.java).notify(id.toString(),tagId,notification)
    }
}
class BootReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){if(intent.action==Intent.ACTION_BOOT_COMPLETED || intent.action==Intent.ACTION_MY_PACKAGE_REPLACED){TaskStore(context).use{store->store.all().forEach{Reminder.schedule(context,it)}};FocusAlarm.schedule(context)}}
}
