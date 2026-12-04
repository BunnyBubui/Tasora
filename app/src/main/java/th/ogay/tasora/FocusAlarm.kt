package th.ogay.tasora
import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
/** One alarm per focus session. No polling or persistent service. */
object FocusAlarm {
    private const val CHANNEL="focus_goal"
    private fun pending(context:Context,started:Long)=PendingIntent.getBroadcast(context,71,
        Intent(context,FocusGoalReceiver::class.java).putExtra("started",started),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun schedule(context:Context){
        val prefs=context.getSharedPreferences("focus",0)
        val start=prefs.getLong("started",0);val goal=prefs.getLong("goal",0)
        val alarm=context.getSystemService(AlarmManager::class.java)
        if(prefs.getLong("id",0)<=0||start<=0||goal<=0)return
        if(prefs.getLong("notified",0)==start)return
        val at=start+goal
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,maxOf(at,System.currentTimeMillis()+1000),pending(context,start))
    }
    fun cancel(context:Context){
        context.getSystemService(AlarmManager::class.java).cancel(pending(context,0))
        context.getSystemService(NotificationManager::class.java).cancel("focus",71)
    }
    fun deliver(context:Context,started:Long){
        val prefs=context.getSharedPreferences("focus",0)
        val goal=prefs.getLong("goal",0)
        if(started<=0||prefs.getLong("started",0)!=started||prefs.getLong("id",0)<=0||goal<=0||prefs.getLong("notified",0)==started)return
        if(System.currentTimeMillis()<started+goal){schedule(context);return}
        val manager=context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,"Focus goal",NotificationManager.IMPORTANCE_DEFAULT))
        if(Build.VERSION.SDK_INT>=33&&context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return
        if(!manager.areNotificationsEnabled())return
        val open=PendingIntent.getActivity(context,71,Intent(context,MainActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.notify("focus",71,Notification.Builder(context,CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("ครบเวลา Focus แล้ว").setContentText(prefs.getString("title","Tasora"))
            .setContentIntent(open).setAutoCancel(true).build())
        prefs.edit().putLong("notified",started).apply()
    }
}
class FocusGoalReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){FocusAlarm.deliver(context,intent.getLongExtra("started",0))}
}
