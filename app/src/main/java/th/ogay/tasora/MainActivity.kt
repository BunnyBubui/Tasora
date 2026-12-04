package th.ogay.tasora
import android.Manifest
import android.app.*
import android.os.*
import android.content.pm.PackageManager
import android.view.*
import android.widget.*
import androidx.recyclerview.widget.*
import java.text.DateFormat
import java.util.*
import java.util.concurrent.Executors

class MainActivity:Activity(){
    private lateinit var store:TaskStore
    private lateinit var adapter:TaskAdapter
    private val worker=Executors.newSingleThreadExecutor()
    private var tasks:List<Task> = emptyList()
    private var filter=0
    private val filters=arrayOf("ทั้งหมด","ยังไม่เสร็จ","เสร็จแล้ว")
    private val prefs by lazy{getSharedPreferences("settings",MODE_PRIVATE)}
    override fun onCreate(state:Bundle?){
        super.onCreate(state);setContentView(R.layout.activity_main)
        store=TaskStore(this);Reminder.channel(this)
        val root=findViewById<View>(R.id.root)
        val left=root.paddingLeft;val right=root.paddingRight
        root.setOnApplyWindowInsetsListener{v,i->
            if(Build.VERSION.SDK_INT>=30){
                val bars=i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout());v.setPadding(left+bars.left,bars.top,right+bars.right,bars.bottom)
            }else if(Build.VERSION.SDK_INT>=26){v.setPadding(left,i.systemWindowInsetTop,right,i.systemWindowInsetBottom)}
            i
        }
        if(Build.VERSION.SDK_INT>=30)window.setDecorFitsSystemWindows(false) else window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        root.requestApplyInsets()
        findViewById<TextView>(R.id.date).text=DateFormat.getDateInstance(DateFormat.FULL).format(Date())
        filter=prefs.getInt("filter",0).coerceIn(0,2)
        adapter=TaskAdapter({t,v->change{store.flag(t.id,"done",v);store.all().firstOrNull{it.id==t.id}?.let{Reminder.schedule(this,it)}}},{edit(it,it.parent)},{edit(null,it.id)},{t->change{store.flag(t.id,"collapsed",!t.collapsed)}},{menu(it)})
        val list=findViewById<RecyclerView>(R.id.tasks)
        list.layoutManager=LinearLayoutManager(this);list.adapter=adapter;list.itemAnimator=null
        ItemTouchHelper(object:ItemTouchHelper.SimpleCallback(0,ItemTouchHelper.LEFT){
            override fun onMove(rv:RecyclerView,a:RecyclerView.ViewHolder,b:RecyclerView.ViewHolder)=false
            override fun onSwiped(h:RecyclerView.ViewHolder,direction:Int){val p=h.bindingAdapterPosition;if(p in adapter.rows.indices){val task=adapter.rows[p].task;adapter.notifyItemChanged(p);menu(task)}else render()}
        }).attachToRecyclerView(list)
        findViewById<View>(R.id.add).setOnClickListener{edit(null,0)}
        findViewById<View>(R.id.filter).setOnClickListener{AlertDialog.Builder(this).setTitle("แสดงงาน").setSingleChoiceItems(filters,filter){d,i->filter=i;prefs.edit().putInt("filter",i).apply();d.dismiss();render()}.setNegativeButton("ยกเลิก",null).show()}
        change{}
    }
    private fun change(action:()->Unit){worker.execute{try{action();val next=store.all();runOnUiThread{if(!isDestroyed){tasks=next;render()}}}catch(e:Exception){runOnUiThread{if(!isDestroyed)Toast.makeText(this,"บันทึกไม่สำเร็จ",Toast.LENGTH_SHORT).show()}}}}
    private fun render(){
        val rows=TaskTree.flatten(tasks,filter);adapter.submit(rows)
        findViewById<View>(R.id.empty).visibility=if(rows.isEmpty())View.VISIBLE else View.GONE
        val done=tasks.count{it.done};findViewById<TextView>(R.id.summary).text="เสร็จแล้ว "+done+" / "+tasks.size+" งาน"
        findViewById<ProgressBar>(R.id.progress).progress=if(tasks.isEmpty())0 else done*100/tasks.size
        findViewById<TextView>(R.id.filter).text=filters[filter]+" ▾"
    }
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun edit(task:Task?,parent:Long){
        var reminder=task?.reminder?:0L
        val layout=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(24),dp(4),dp(24),0)}
        val title=EditText(this).apply{hint="ชื่องาน";setSingleLine();setText(task?.title.orEmpty())}
        val detail=EditText(this).apply{hint="รายละเอียด";minLines=3;gravity=Gravity.TOP;setText(task?.detail.orEmpty())}
        val time=Button(this)
        fun updateTime(){time.text=if(reminder==0L)"ตั้งการแจ้งเตือน" else DateFormat.getDateTimeInstance().format(Date(reminder))}
        updateTime()
        time.setOnClickListener{
            val cal=Calendar.getInstance().apply{timeInMillis=if(reminder>System.currentTimeMillis())reminder else System.currentTimeMillis()+3600000}
            DatePickerDialog(this,{_,y,m,d->
                TimePickerDialog(this,{_,h,min->
                    cal.set(y,m,d,h,min,0);cal.set(Calendar.MILLISECOND,0)
                    if(cal.timeInMillis<=System.currentTimeMillis())Toast.makeText(this,"เลือกเวลาในอนาคต",Toast.LENGTH_SHORT).show() else {reminder=cal.timeInMillis;updateTime()}
                },cal.get(Calendar.HOUR_OF_DAY),cal.get(Calendar.MINUTE),true).show()
            },cal.get(Calendar.YEAR),cal.get(Calendar.MONTH),cal.get(Calendar.DAY_OF_MONTH)).apply{datePicker.minDate=System.currentTimeMillis()}.show()
        }
        val clear=Button(this).apply{text="ลบการแจ้งเตือน";setOnClickListener{reminder=0;updateTime()}}
        layout.addView(title);layout.addView(detail);layout.addView(time);layout.addView(clear)
        val dialog=AlertDialog.Builder(this).setTitle(if(task!=null)"แก้ไขงาน" else if(parent==0L)"งานใหม่" else "งานย่อยใหม่").setView(layout).setNegativeButton("ยกเลิก",null).setPositiveButton("บันทึก",null).create()
        dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val name=title.text.toString().trim();if(name.isEmpty()){title.error="กรอกชื่องาน";return@setOnClickListener}
            val desc=detail.text.toString().trim();val whenAt=reminder
            if(whenAt>System.currentTimeMillis()&&Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),1)
            change{val id=store.save(task?.id,parent,name,desc,whenAt);if(task==null&&parent!=0L)store.flag(parent,"collapsed",false);store.all().firstOrNull{it.id==id}?.let{Reminder.schedule(this,it)}};dialog.dismiss()
        }}
        dialog.show()
    }
    private fun menu(task:Task){
        val options=arrayOf("แก้ไข","เพิ่มงานย่อย","ย้ายขึ้น","ย้ายลง","ย้ายไปยังงานอื่น","ลบงาน")
        AlertDialog.Builder(this).setTitle(task.title).setItems(options){_,i->when(i){
            0->edit(task,task.parent)
            1->edit(null,task.id)
            2,3->{val siblings=tasks.filter{it.parent==task.parent};val at=siblings.indexOfFirst{it.id==task.id};val other=siblings.getOrNull(at+if(i==2)-1 else 1);if(other!=null)change{store.swap(task,other)}}
            4->changeParent(task)
            5->AlertDialog.Builder(this).setTitle("ลบงานและงานย่อยทั้งหมด?").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ"){_,_->change{val ids=store.descendants(task.id);ids.forEach{Reminder.cancel(this,it)};store.delete(ids)}}.show()
        }}.show()
    }
    private fun changeParent(task:Task){
        val blocked=mutableSetOf(task.id)
        do{val before=blocked.size;tasks.filter{it.parent in blocked}.forEach{blocked.add(it.id)}}while(blocked.size!=before)
        val candidates=tasks.filter{it.id !in blocked}
        val names=(listOf("งานหลัก (ไม่มีงานแม่)")+candidates.map{it.title}).toTypedArray()
        AlertDialog.Builder(this).setTitle("ย้ายงานไปที่").setItems(names){_,i->val parent=if(i==0)0L else candidates[i-1].id;change{store.move(task.id,parent);if(parent!=0L)store.flag(parent,"collapsed",false)}}.show()
    }
    override fun onDestroy(){worker.execute{store.close()};worker.shutdown();super.onDestroy()}
}