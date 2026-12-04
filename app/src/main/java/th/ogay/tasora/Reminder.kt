package th.ogay.tasora
import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

object Reminder {
    const val CHANNEL="task_reminders"
    private fun pending(context:Context,id:Long):PendingIntent {
        val intent=Intent(context,ReminderReceiver::class.java).setData(Uri.parse("tasora://reminder/"+id)).putExtra("id",id)
        return PendingIntent.getBroadcast(context,0,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    fun cancel(context:Context,id:Long){context.getSystemService(AlarmManager::class.java).cancel(pending(context,id))}
    fun schedule(context:Context,task:Task){
        cancel(context,task.id)
        if(task.done||task.reminder<=System.currentTimeMillis())return
        context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,task.reminder,pending(context,task.id))
    }
    fun channel(context:Context){context.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL,"Task reminders",NotificationManager.IMPORTANCE_DEFAULT))}
}
class ReminderReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        val id=intent.getLongExtra("id",-1)
        val task=TaskStore(context).use{it.all().firstOrNull{t->t.id==id}}?:return
        if(task.done||task.reminder==0L||task.reminder>System.currentTimeMillis())return
        Reminder.channel(context)
        if(Build.VERSION.SDK_INT>=33&&context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return
        val open=PendingIntent.getActivity(context,0,Intent(context,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification=Notification.Builder(context,Reminder.CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(task.title).setContentText(task.detail.ifBlank{"ถึงเวลาแล้ว"}).setContentIntent(open).setAutoCancel(true).build()
        context.getSystemService(NotificationManager::class.java).notify(id.toString(),1,notification)
    }
}
class BootReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){if(intent.action==Intent.ACTION_BOOT_COMPLETED)TaskStore(context).use{store->store.all().forEach{Reminder.schedule(context,it)}}}
}