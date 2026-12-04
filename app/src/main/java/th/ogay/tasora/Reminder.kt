package th.ogay.tasora
import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

object Reminder {
    const val CHANNEL="task_reminders"
    private fun pending(context:Context,id:Long,early:Boolean=false):PendingIntent {
        val intent=Intent(context,ReminderReceiver::class.java).setData(Uri.parse("tasora://reminder/"+id+"/"+early)).putExtra("id",id).putExtra("early",early)
        return PendingIntent.getBroadcast(context,0,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    fun cancel(context:Context,id:Long){context.getSystemService(AlarmManager::class.java).apply{cancel(pending(context,id));cancel(pending(context,id,true))}}
    fun schedule(context:Context,task:Task){
        cancel(context,task.id)
        if(task.done||task.reminder<=System.currentTimeMillis())return
        val alarm=context.getSystemService(AlarmManager::class.java)
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,task.reminder,pending(context,task.id))
        val early=task.reminder-task.advance*60000L
        if(task.advance>0&&early>System.currentTimeMillis())alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,early,pending(context,task.id,true))
    }
    fun channel(context:Context){context.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL,"Task reminders",NotificationManager.IMPORTANCE_DEFAULT))}
}
class ReminderReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        val id=intent.getLongExtra("id",-1)
        val task=TaskStore(context).use{it.all().firstOrNull{t->t.id==id}}?:return
        val early=intent.getBooleanExtra("early",false)
        val now=System.currentTimeMillis();val due=if(early)task.reminder-task.advance*60000L else task.reminder
        if(task.done||task.reminder==0L||due>now||(early&&(task.advance==0||now>=task.reminder)))return
        Reminder.channel(context)
        if(Build.VERSION.SDK_INT>=33&&context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return
        val open=PendingIntent.getActivity(context,0,Intent(context,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification=Notification.Builder(context,Reminder.CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(if(early)"ใกล้ถึงเวลา: "+task.title else task.title).setContentText(task.detail.ifBlank{"ถึงเวลาแล้ว"}).setContentIntent(open).setAutoCancel(true).build()
        context.getSystemService(NotificationManager::class.java).notify(id.toString(),if(early)2 else 1,notification)
    }
}
class BootReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){if(intent.action==Intent.ACTION_BOOT_COMPLETED || intent.action==Intent.ACTION_MY_PACKAGE_REPLACED){TaskStore(context).use{store->store.all().forEach{Reminder.schedule(context,it)}};FocusAlarm.schedule(context)}}
}