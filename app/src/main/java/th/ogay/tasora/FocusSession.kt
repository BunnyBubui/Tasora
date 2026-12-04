package th.ogay.tasora
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.Locale

class FocusSession(private val activity:Activity,private val label:TextView) {
    private val prefs=activity.getSharedPreferences("focus",0)
    private val handler=Handler(Looper.getMainLooper())
    val taskId:Long get()=prefs.getLong("id",0)
    private val started:Long get()=prefs.getLong("started",0)
    private val goal:Long get()=prefs.getLong("goal",0)
    private val tick=object:Runnable{override fun run(){draw();if(taskId>0)handler.postDelayed(this,1000)}}
    init{label.setOnClickListener{if(taskId>0)AlertDialog.Builder(activity).setTitle("สิ้นสุด Focus?").setMessage("ออกได้เสมอหากมีเหตุจำเป็น").setNegativeButton("ทำต่อ",null).setPositiveButton("หยุด"){_,_->stop("หยุดโดยผู้ใช้")}.show()};draw()}
    fun start(task:Task){
        if(taskId>0){Toast.makeText(activity,"หยุด Focus ปัจจุบันก่อน",Toast.LENGTH_SHORT).show();return}
        val modes=arrayOf("จับเวลาเท่านั้น","ล็อกหน้าจอ (Screen Pinning)")
        AlertDialog.Builder(activity).setTitle(task.title).setSingleChoiceItems(modes,if(task.focusLock)1 else 0){d,i->
            d.dismiss()
            val minutes=listOf(0,15,25,45,60)
            AlertDialog.Builder(activity).setTitle("เป้าหมายเวลา").setItems(arrayOf("จับเวลาอิสระ","15 นาที","25 นาที","45 นาที","60 นาที")){_,j->
                prefs.edit().putLong("id",task.id).putLong("started",System.currentTimeMillis()).putLong("goal",minutes[j]*60000L).putString("title",task.title).apply()
                if(i==0 && minutes[j]>0 && android.os.Build.VERSION.SDK_INT>=33 && activity.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)activity.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),2)
                FocusAlarm.schedule(activity)
                resume()
                if(i==1){try{activity.startLockTask()}catch(e:Exception){Toast.makeText(activity,"ล็อกไม่สำเร็จ ใช้ตัวจับเวลาแทน",Toast.LENGTH_LONG).show()}}
            }.setNegativeButton("ยกเลิก",null).show()
        }.setNegativeButton("ยกเลิก",null).show()
    }
    fun stop(reason:String){
        if(taskId<=0)return
        val history=try{JSONArray(prefs.getString("history","[]"))}catch(e:Exception){JSONArray()}
        val out=JSONArray();out.put(JSONObject().put("title",prefs.getString("title","")).put("start",started).put("duration",(System.currentTimeMillis()-started).coerceAtLeast(0)).put("reason",reason))
        for(i in 0 until minOf(99,history.length()))out.put(history.get(i))
        prefs.edit().remove("id").remove("started").remove("goal").remove("title").putString("history",out.toString()).apply()
        FocusAlarm.cancel(activity)
        try{if(activity.getSystemService(ActivityManager::class.java).lockTaskModeState==ActivityManager.LOCK_TASK_MODE_PINNED)activity.stopLockTask()}catch(_:Exception){}
        pause();draw()
    }
    private fun draw(){
        val seconds=((System.currentTimeMillis()-started).coerceAtLeast(0)/1000)
        label.visibility=if(taskId>0)View.VISIBLE else View.GONE
        val remain=(goal/1000-seconds).coerceAtLeast(0)
        val display=if(goal>0)remain else seconds
        label.text=if(taskId>0)"Focus · "+prefs.getString("title","")+" · "+String.format(Locale.ROOT,"%02d:%02d:%02d",display/3600,display/60%60,display%60)+(if(goal>0&&remain==0L)" · ครบเวลาแล้ว" else "")+"  |  หยุด" else ""
    }
    fun resume(){pause();tick.run();if(taskId>0 && goal>0 && System.currentTimeMillis()>=started+goal)FocusAlarm.deliver(activity,started)}
    fun pause(){handler.removeCallbacks(tick)}
    fun dispose(){pause()}
    fun history(){
        val h=try{JSONArray(prefs.getString("history","[]"))}catch(e:Exception){JSONArray()}
        val lines=(0 until h.length()).map{val o=h.getJSONObject(it);o.optString("title")+" · "+(o.optLong("duration")/60000)+" นาที · "+DateFormat.getDateTimeInstance().format(Date(o.optLong("start")))+" · "+o.optString("reason")}
        AlertDialog.Builder(activity).setTitle("Focus · "+h.length()+" ครั้ง · "+((0 until h.length()).sumOf{h.getJSONObject(it).optLong("duration")}/60000)+" นาที").setItems(if(lines.isEmpty())arrayOf("ยังไม่มีประวัติ") else lines.toTypedArray(),null).setPositiveButton("ปิด",null).show()
    }
}
