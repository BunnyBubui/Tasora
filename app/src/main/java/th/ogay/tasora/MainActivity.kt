package th.ogay.tasora
import android.Manifest
import android.content.Intent
import android.text.TextWatcher
import android.text.Editable
import android.app.*
import android.os.*
import android.content.pm.PackageManager
import android.graphics.Rect
import android.view.*
import android.widget.*
import androidx.recyclerview.widget.*
import java.text.DateFormat
import java.util.*
import java.util.concurrent.Executors

class MainActivity:Activity(){
    private lateinit var store:TaskStore
    private lateinit var adapter:TaskCards
    private val worker=Executors.newSingleThreadExecutor()
    private var tasks:List<Task> = emptyList()
    private var filter=0
    private val filters=arrayOf("ทั้งหมด","ยังไม่เสร็จ","เสร็จแล้ว","เกินกำหนด")
    private var query=""
    private var category=""
    private var prioritySort=false
    private var undo:(()->Unit)?=null
    private lateinit var focus:FocusSession
    private var loaded=false
    private var sheet:TaskSheet?=null
    private var level=1
    private val overrides=HashMap<Long,Boolean>()
    private var levels:Segmented?=null
    private val prefs by lazy{getSharedPreferences("settings",MODE_PRIVATE)}
    private val drop=DropMenu()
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
        filter=prefs.getInt("filter",0).coerceIn(0,3)
        prioritySort=prefs.getBoolean("prioritySort",false)
        focus=FocusSession(this,findViewById(R.id.focus_status)){id->tasks.firstOrNull{it.id==id&&!it.done}?.let{toggle(it,true)}}
        findViewById<View>(R.id.tools).setOnClickListener{tools()}
        findViewById<View>(R.id.focus_launch).setOnClickListener{if(focus.taskId>0)focus.controls() else chooseFocus()}
        findViewById<View>(R.id.today).setOnClickListener{dailyOverview()}
        listOf(R.id.tools,R.id.today,R.id.focus_launch,R.id.filter,R.id.focus_status).forEach{findViewById<View>(it).pressable()}
        level=prefs.getInt("subLevel",1).coerceIn(0,2)
        prefs.getString("fold","").orEmpty().split(';').forEach{part->val bits=part.split(':');if(bits.size==2)bits[0].toLongOrNull()?.let{overrides[it]=bits[1]=="1"}}
        levels=Segmented(this,listOf("ไม่แสดง","1 ชั้น","2 ชั้น"),level,36,18,13f){i->level=i;overrides.clear();saveFolds();renderAnimated()}
        findViewById<FrameLayout>(R.id.levels).addView(levels,FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,FrameLayout.LayoutParams.WRAP_CONTENT))
        findViewById<EditText>(R.id.search).addTextChangedListener(object:TextWatcher{override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int)=Unit;override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){query=s.toString();if(::adapter.isInitialized&&loaded)render()};override fun afterTextChanged(s:Editable?)=Unit})
        adapter=TaskCards({t,v->toggle(t,v)},{edit(it,it.parent)},{t,v->menu(t,v)},{t->startActivity(Intent(this,TaskFlowActivity::class.java).putExtra("id",t.id))},{t,open->fold(t,open)})
        val list=findViewById<RecyclerView>(R.id.tasks)
        list.layoutManager=LinearLayoutManager(this);list.adapter=adapter;list.itemAnimator=null
        // Swipe a card left to open its menu (the old drag handle is gone; ย้ายขึ้น/ย้ายลง in the menu reorder).
        ItemTouchHelper(object:ItemTouchHelper.SimpleCallback(0,ItemTouchHelper.LEFT){
            override fun onMove(rv:RecyclerView,a:RecyclerView.ViewHolder,b:RecyclerView.ViewHolder)=false
            override fun onSwiped(h:RecyclerView.ViewHolder,direction:Int){val p=h.bindingAdapterPosition;if(p in adapter.cards.indices){val task=adapter.cards[p].task;val at=IntArray(2);list.getLocationOnScreen(at);val rect=Rect(at[0],at[1]+h.itemView.top,at[0]+list.width,at[1]+h.itemView.bottom);adapter.notifyItemChanged(p);menu(task,list,rect)}else render()}
        }).attachToRecyclerView(list)
        // Tap: half-height sheet. Swipe up on the button: full height.
        val add=findViewById<View>(R.id.add)
        var addStart=-1f;var swiped=false
        add.pressable(0.97f){e->when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{addStart=e.rawY;swiped=false;false}
            MotionEvent.ACTION_MOVE->{if(!swiped&&addStart>=0&&addStart-e.rawY>dp(24)){swiped=true;add.isPressed=false;openSheet(null,0,true)};swiped}
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{addStart=-1f;val was=swiped;swiped=false;was}
            else->swiped
        }}
        add.setOnClickListener{openSheet(null,0,false)}
        findViewById<View>(R.id.filter).setOnClickListener{v->drop.show(v,"แสดงงาน",filters.map{DropMenu.Item(it)},filter){i->filter=i;prefs.edit().putInt("filter",i).apply();renderAnimated()}}
        adapter.animateNext=true;list.postDelayed({adapter.animateNext=false},900)
        change{}
    }
    private fun change(action:()->Unit){worker.execute{try{action();val next=store.all();try{TaskWidget.refresh(this,next)}catch(_:Exception){};runOnUiThread{if(!isDestroyed){tasks=next;loaded=true;render()}}}catch(e:Exception){runOnUiThread{if(!isDestroyed)Toast.makeText(this,"บันทึกไม่สำเร็จ",Toast.LENGTH_SHORT).show()}}}}
    private fun render(){
        val flat=filter!=0||query.isNotBlank()||category.isNotBlank()
        val cards=if(!flat){
            val order=if(prioritySort)compareBy<Task>({it.priority},{it.position},{it.id}) else compareBy<Task>({it.position},{it.id})
            tasks.filter{it.parent==0L}.sortedWith(order).map{TaskCards.Card(it,true)}
        }else{
            val matched=tasks.filter{t->(query.isBlank()||t.title.contains(query,true)||t.detail.contains(query,true))&&(category.isBlank()||t.category==category)}
            val rows=TaskTree.flatten(matched,if(filter==0)1 else filter,prioritySort).let{list->if(filter==0) list+TaskTree.flatten(matched,2,prioritySort) else list}
            rows.map{it.task}.distinctBy{it.id}.map{TaskCards.Card(it,false)}
        }
        findViewById<View>(R.id.levels_row).visibility=if(flat)View.GONE else View.VISIBLE
        adapter.blockedIds=Dependencies.blockedIds(tasks)
        adapter.level=level
        adapter.overrides=HashMap(overrides)
        adapter.submit(cards,tasks)
        val rows=cards
        findViewById<View>(R.id.empty).visibility=if(rows.isEmpty())View.VISIBLE else View.GONE
        val done=tasks.count{it.done};findViewById<TextView>(R.id.summary).text="เสร็จแล้ว "+done+" / "+tasks.size+" งาน"
        findViewById<ProgressBar>(R.id.progress).setProgress(if(tasks.isEmpty())0 else done*100/tasks.size,!Motion.reduced(this))
        findViewById<TextView>(R.id.filter).text=filters[filter]
        findViewById<TextView>(R.id.pending_count).text=(tasks.size-done).toString()
        findViewById<TextView>(R.id.done_count).text=done.toString()
        if(focus.taskId>0 && (tasks.none{it.id==focus.taskId&&!it.done} || focus.taskId in adapter.blockedIds))focus.stop("งานเสร็จ ถูกลบ หรือรองานก่อนหน้า")
    }
    private fun renderAnimated(){val list=findViewById<RecyclerView>(R.id.tasks);adapter.animateNext=true;render();list.postDelayed({adapter.animateNext=false},700)}
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun edit(task:Task?,parent:Long)=openSheet(task,parent,task!=null)
    private fun openSheet(task:Task?,parent:Long,full:Boolean){
        if(sheet?.isOpen==true)return
        drop.dismiss(false)
        sheet=TaskSheet(this,drop,task,parent,TaskSaving.categories(tasks),full,{v->
            TaskSaving.problem(tasks,task,v)?:run{
                TaskSaving.askNotifications(this,v)
                if(task==null&&parent!=0L){overrides[parent]=true;saveFolds()}
                change{TaskSaving.write(this,store,task,parent,v)}
                if(task==null)Toaster.show(this,"เพิ่ม \""+v.title+"\" แล้ว")
                null
            }
        },{sheet=null}).also{it.open()}
    }
    private fun fold(t:Task,open:Boolean){
        overrides[t.id]=open;saveFolds()
        adapter.lastFolded=t.id;render()
        findViewById<View>(R.id.tasks).post{adapter.lastFolded=0L}
    }
    private fun saveFolds(){
        val alive=tasks.map{it.id}.toSet()
        if(loaded)overrides.keys.retainAll(alive)
        prefs.edit().putInt("subLevel",level).putString("fold",overrides.entries.joinToString(";"){it.key.toString()+":"+(if(it.value)"1" else "0")}).apply()
    }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed(){
        if(sheet?.back()==true)return
        if(drop.showing){drop.dismiss(true);return}
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }
    private fun menu(task:Task,anchor:View,rect:Rect?=null){
        val options=arrayOf("แก้ไข","เพิ่มงานย่อย","ย้ายขึ้น","ย้ายลง","ย้ายไปยังงานอื่น","เริ่ม Focus","งานที่ต้องเสร็จก่อน","ลบงาน")
        drop.show(anchor,rect?:DropMenu.rectOf(anchor),task.title,options.map{DropMenu.Item(it,danger=it=="ลบงาน")},-1){i->when(i){
            0->edit(task,task.parent)
            1->edit(null,task.id)
            2,3->{val siblings=tasks.filter{it.parent==task.parent};val at=siblings.indexOfFirst{it.id==task.id};val other=siblings.getOrNull(at+if(i==2)-1 else 1);if(other!=null)change{store.swap(task,other)}}
            4->findViewById<View>(R.id.tasks).postDelayed({if(anchor.isAttachedToWindow)changeParent(task,anchor,rect)},200)
            5->if(!task.done && !Dependencies.blocked(tasks,task.id))focus.start(task) else Toast.makeText(this,"งานเสร็จแล้วหรือยังรอเงื่อนไข",Toast.LENGTH_SHORT).show()
            6->choosePrerequisite(task)
            7->AlertDialog.Builder(this).setTitle("ลบงานและงานย่อยทั้งหมด?").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ"){_,_->val subtreeIds=subtree(task.id);if(tasks.any{it.id !in subtreeIds&&it.prerequisite in subtreeIds}){Toast.makeText(this,"ยกเลิกการเชื่อมงานที่พึ่งพางานนี้ก่อนลบ",Toast.LENGTH_LONG).show();return@setPositiveButton};val deleted=tasks.filter{it.id in subtreeIds};val json=TaskExtras.export(deleted);undo={change{val ids=store.importTasks(json,true);store.all().filter{it.id in ids}.forEach{Reminder.schedule(this,it)}}};change{val ids=store.descendants(task.id);store.delete(ids);ids.forEach{Reminder.cancel(this,it)}}}.show()
        }}
    }
    private fun choosePrerequisite(task:Task){
        val candidates=tasks.filter{Dependencies.canLink(tasks,task.id,it.id)}
        val options=(listOf("ไม่กำหนดเงื่อนไข")+candidates.map{(if(it.done)"✓ " else "○ ")+it.title}).toTypedArray()
        val selected=if(task.prerequisite==0L)0 else candidates.indexOfFirst{it.id==task.prerequisite}+1
        AlertDialog.Builder(this).setTitle("งานที่ต้องเสร็จก่อน").setSingleChoiceItems(options,selected){d,i->
            val id=if(i==0)0L else candidates[i-1].id
            change{store.setPrerequisite(task.id,id)};d.dismiss()
        }.setNegativeButton("ยกเลิก",null).show()
    }
    private fun changeParent(task:Task,anchor:View,rect:Rect?){
        val blocked=mutableSetOf(task.id)
        do{val before=blocked.size;tasks.filter{it.parent in blocked}.forEach{blocked.add(it.id)}}while(blocked.size!=before)
        val candidates=tasks.filter{it.id !in blocked}
        val names=listOf("ไม่มีงานแม่ (ระดับบนสุด)")+candidates.map{it.title}
        val current=if(task.parent==0L)0 else candidates.indexOfFirst{it.id==task.parent}+1
        drop.show(anchor,rect?:DropMenu.rectOf(anchor),"ย้าย \""+task.title+"\" ไปไว้ใต้",names.map{DropMenu.Item(it)},current,widthDp=260,alignRight=true){i->
            val parent=if(i==0)0L else candidates[i-1].id
            if(parent==task.parent)return@show
            if(parent!=0L){overrides[parent]=true;saveFolds()};change{store.move(task.id,parent)}
        }
    }
    override fun onDestroy(){focus.dispose();worker.execute{store.close()};worker.shutdown();super.onDestroy()}

    private fun subtree(id:Long):Set<Long>{val result=mutableSetOf(id);var n:Int;do{n=result.size;tasks.filter{it.parent in result}.forEach{result.add(it.id)}}while(n!=result.size);return result}
    private fun toggle(t:Task,v:Boolean){
        if(v && Dependencies.blocked(tasks,t.id)){Toast.makeText(this,"ทำงานก่อนหน้าให้เสร็จก่อน",Toast.LENGTH_SHORT).show();render();return}
        undo={change{store.restoreCompletion(t);store.all().firstOrNull{it.id==t.id}?.let{Reminder.schedule(this,it)}}}
        change{store.complete(t.id,v);store.all().firstOrNull{it.id==t.id}?.let{Reminder.schedule(this,it)};if(v)runOnUiThread{if(!isDestroyed&&focus.taskId==t.id)focus.stop("เสร็จสิ้น")}}
    }
    private fun tools(){
        if(focus.isLocked){focus.controls();return}
        val options=arrayOf("หมวดหมู่","เรียงความสำคัญ: "+(if(prioritySort)"เปิด" else "ปิด"),"ย้อนกลับล่าสุด","ส่งออก JSON","นำเข้า JSON (เพิ่มงาน)","ประวัติ Focus","เริ่ม Focus","ภาพรวมวันนี้","ตั้งค่าและวิธีล็อกแอป")
        drop.show(findViewById<View>(R.id.tools),"เครื่องมือ",options.map{DropMenu.Item(it)},-1){i->when(i){
            0->{val cats=listOf("ทุกหมวด")+ (TaskExtras.categories.toList()+tasks.map{it.category}).distinct();AlertDialog.Builder(this).setTitle("หมวดหมู่").setItems(cats.toTypedArray()){_,j->category=if(j==0)"" else cats[j];render()}.show()}
            1->{prioritySort=!prioritySort;prefs.edit().putBoolean("prioritySort",prioritySort).apply();render()}
            2->{val u=undo;undo=null;if(u!=null)u()else Toast.makeText(this,"ไม่มีรายการให้ย้อนกลับ",Toast.LENGTH_SHORT).show()}
            3->startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"Tasora-backup.json"),20)
            4->AlertDialog.Builder(this).setMessage("นำเข้าจะเพิ่มงานใหม่โดยไม่ลบงานเดิม อาจเกิดงานซ้ำ").setNegativeButton("ยกเลิก",null).setPositiveButton("เลือกไฟล์"){_,_->startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE),21)}.show()
            5->focus.history()
            6->chooseFocus()
            7->dailyOverview()
            8->AlertDialog.Builder(this).setTitle("การล็อกแอป").setMessage("เปิดการปักหมุดหน้าจอ (Screen Pinning) ในการตั้งค่าความปลอดภัยของ OPPO แล้วเลือกล็อกเมื่อเริ่ม Focus หากยังไม่ได้ล็อก แอปจะแสดงสถานะตามจริง\n\nStrict Lock ใช้ได้เฉพาะเมื่อผู้ดูแลอุปกรณ์อนุญาต Tasora ผ่าน Android DPC").setNegativeButton("ปิด",null).setPositiveButton("เปิดการตั้งค่า"){_,_->try{startActivity(Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS))}catch(_:Exception){startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))}}.show()
        }}
    }
    private fun dailyOverview(){
        val now=System.currentTimeMillis()
        val start=Calendar.getInstance().apply{set(Calendar.HOUR_OF_DAY,0);set(Calendar.MINUTE,0);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0)}
        val end=(start.clone() as Calendar).apply{add(Calendar.DAY_OF_YEAR,1)}
        val due=tasks.filter{!it.done && it.reminder in start.timeInMillis until end.timeInMillis}
        val late=tasks.filter{!it.done && it.reminder>0 && it.reminder<start.timeInMillis}
        val urgent=tasks.filter{!it.done && it.priority<=1}
        val list=(due+late+urgent).distinctBy{it.id}.sortedWith(compareBy<Task>{it.priority}.thenBy{if(it.reminder>0)it.reminder else Long.MAX_VALUE})
        val lines=list.map{"P"+it.priority+" · "+it.title+(if(it.reminder in 1L until now)" · เกินกำหนด" else "")}.toTypedArray()
        AlertDialog.Builder(this).setTitle("วันนี้ "+due.size+" · ค้าง "+late.size+" · สำคัญ "+urgent.size).setItems(if(lines.isEmpty())arrayOf("ไม่มีงานเร่งด่วน")else lines){_,i->if(i in list.indices)edit(list[i],list[i].parent)}.setPositiveButton("ปิด",null).show()
    }
    private fun chooseFocus(){
        val open=tasks.filter{!it.done && it.id !in adapter.blockedIds}.sortedBy{it.priority}
        if(open.isEmpty()){Toast.makeText(this,"ไม่มีงานที่ยังไม่เสร็จ",Toast.LENGTH_SHORT).show();return}
        AlertDialog.Builder(this).setTitle("เลือกงานโฟกัส").setItems(open.map{it.title}.toTypedArray()){_,i->focus.start(open[i])}.show()
    }
    override fun onActivityResult(request:Int,result:Int,data:Intent?){
        super.onActivityResult(request,result,data)
        if(result!=RESULT_OK)return
        val uri=data?.data?:return
        if(request==20){val snapshot=TaskExtras.export(tasks);worker.execute{try{contentResolver.openOutputStream(uri,"wt")?.use{it.write(snapshot.toByteArray(Charsets.UTF_8))}?:error("No stream");runOnUiThread{Toast.makeText(this,"ส่งออกแล้ว",Toast.LENGTH_SHORT).show()}}catch(e:Exception){runOnUiThread{Toast.makeText(this,"ส่งออกไม่สำเร็จ",Toast.LENGTH_SHORT).show()}}}}
        if(request==21)change{val raw=contentResolver.openInputStream(uri)?.use{input->val out=java.io.ByteArrayOutputStream();val buf=ByteArray(8192);while(true){val n=input.read(buf);if(n<0)break;out.write(buf,0,n);require(out.size()<=5*1024*1024)};out.toString("UTF-8")}?:error("No stream");val ids=store.importTasks(raw);store.all().filter{it.id in ids}.forEach{Reminder.schedule(this,it)}}
    }
    override fun onWindowFocusChanged(hasFocus:Boolean){super.onWindowFocusChanged(hasFocus);if(hasFocus&&::focus.isInitialized)focus.refresh()}
    override fun onResume(){super.onResume();if(::focus.isInitialized)focus.resume();if(loaded)change{}}
    override fun onPause(){drop.dismiss(false);if(::focus.isInitialized)focus.pause();super.onPause()}
}
