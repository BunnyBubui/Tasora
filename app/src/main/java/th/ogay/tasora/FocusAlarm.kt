package th.ogay.tasora
import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
/**
 * One alarm per focus session, or per Pomodoro phase (v0.13). No polling or persistent service.
 * The time shown in the app is always worked out from timestamps, so a late alarm only delays the sound.
 */
object FocusAlarm {
    private const val CHANNEL="focus_goal"
    private fun pending(context:Context,started:Long)=PendingIntent.getBroadcast(context,71,
        Intent(context,FocusGoalReceiver::class.java).putExtra("started",started),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun cfg(p:SharedPreferences)=Pomo.Cfg(p.getInt("pf",25),p.getInt("ps",5),p.getInt("pl",15),p.getInt("pe",4))
    private fun state(p:SharedPreferences)=Pomo.State(p.getInt("phase",Pomo.FOCUS),p.getLong("phaseStart",p.getLong("started",0)),p.getInt("rounds",0),p.getLong("focusMs",0))
    fun schedule(context:Context){
        val prefs=context.getSharedPreferences("focus",0)
        val start=prefs.getLong("started",0);val goal=prefs.getLong("goal",0)
        val alarm=context.getSystemService(AlarmManager::class.java)
        if(prefs.getLong("id",0)<=0||start<=0)return
        if(prefs.getBoolean("pomo",false)){
            val at=Pomo.boundary(state(prefs),cfg(prefs))
            if(at<=0||prefs.getLong("notified",0)==at){alarm.cancel(pending(context,0));return}
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,maxOf(at,System.currentTimeMillis()+1000),pending(context,start))
            return
        }
        if(goal<=0)return
        if(prefs.getLong("notified",0)==start)return
        val at=start+goal
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,maxOf(at,System.currentTimeMillis()+1000),pending(context,start))
    }
    fun cancel(context:Context){
        context.getSystemService(AlarmManager::class.java).cancel(pending(context,0))
        context.getSystemService(NotificationManager::class.java).cancel("focus",71)
    }
    private fun notify(context:Context,title:String,text:String):Boolean{
        val manager=context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,"Focus goal",NotificationManager.IMPORTANCE_DEFAULT))
        if(Build.VERSION.SDK_INT>=33&&context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return false
        if(!manager.areNotificationsEnabled())return false
        val open=PendingIntent.getActivity(context,71,Intent(context,MainActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.notify("focus",71,Notification.Builder(context,CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(text).setContentIntent(open).setAutoCancel(true).build())
        return true
    }
    fun deliver(context:Context,started:Long){
        val prefs=context.getSharedPreferences("focus",0)
        if(started<=0||prefs.getLong("started",0)!=started||prefs.getLong("id",0)<=0)return
        val title=prefs.getString("title","Tasora").orEmpty()
        if(prefs.getBoolean("pomo",false)){
            val c=cfg(prefs);val old=state(prefs);val now=System.currentTimeMillis()
            val s=Pomo.advance(old,c,now)
            if(s==old){schedule(context);return}
            prefs.edit().putInt("phase",s.phase).putLong("phaseStart",s.start).putInt("rounds",s.done).putLong("focusMs",s.focusMs).apply()
            val head=when(s.phase){
                Pomo.SHORT->"ครบรอบ "+s.done+" แล้ว พัก "+c.short+" นาที"
                Pomo.LONG->"ครบชุดแล้ว พักยาว "+c.long+" นาที"
                else->"พักครบแล้ว เริ่มรอบ "+Pomo.position(s,c)
            }
            notify(context,head,title)
            prefs.edit().putLong("notified",Pomo.boundary(old,c)).apply()
            schedule(context)
            return
        }
        val goal=prefs.getLong("goal",0)
        if(goal<=0||prefs.getLong("notified",0)==started)return
        if(System.currentTimeMillis()<started+goal){schedule(context);return}
        if(notify(context,"ครบเวลา Focus แล้ว",title))prefs.edit().putLong("notified",started).apply()
    }
}
class FocusGoalReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){FocusAlarm.deliver(context,intent.getLongExtra("started",0))}
}
