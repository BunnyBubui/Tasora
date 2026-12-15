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
    private lateinit var goalView:GoalView
    private lateinit var goalPin:GoalView
    private lateinit var header:View
    private var pinShown=false
    private var goal:Goal?=null
    private lateinit var resultBar:ResultBar
    private lateinit var coins:CoinHub
    private lateinit var updates:UpdateHub
    private lateinit var backup:BackupHub
    private var jarCard:JarCard?=null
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
        val list=findViewById<RecyclerView>(R.id.tasks)
        list.layoutManager=LinearLayoutManager(this)
        header=layoutInflater.inflate(R.layout.home_header,list,false)
        findViewById<TextView>(R.id.date).text=DateFormat.getDateInstance(DateFormat.FULL).format(Date())
        filter=prefs.getInt("filter",0).coerceIn(0,3)
        prioritySort=prefs.getBoolean("prioritySort",false)
        focus=FocusSession(this,header.findViewById(R.id.focus_status),drop){id->tasks.firstOrNull{it.id==id&&!it.done}?.let{toggle(it,true)}}
        findViewById<View>(R.id.tools).menuPress(drop){v,_->tools(v)}
        header.findViewById<View>(R.id.focus_launch).setOnClickListener{if(focus.taskId>0)focus.controls() else chooseFocus()}
        header.findViewById<View>(R.id.today).setOnClickListener{dailyOverview()}
        findViewById<View>(R.id.calendar).setOnClickListener{Haptics.tap(it);startActivity(Intent(this,DayActivity::class.java))}
        findViewById<View>(R.id.calendar).pressable()
        goalView=GoalView(this,{editGoal(false)},{v->goalMenu(v)})
        header.findViewById<FrameLayout>(R.id.goal_slot).addView(goalView,FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,FrameLayout.LayoutParams.WRAP_CONTENT))
        loadGoal()
        listOf(R.id.today,R.id.focus_launch).forEach{header.findViewById<View>(it).pressable()}
        level=prefs.getInt("subLevel",1).coerceIn(0,2)
        prefs.getString("fold","").orEmpty().split(';').forEach{part->val bits=part.split(':');if(bits.size==2)bits[0].toLongOrNull()?.let{overrides[it]=bits[1]=="1"}}
        levels=Segmented(this,listOf("ไม่แสดง","1 ชั้น","2 ชั้น"),level,36,18,13f){i->level=i;overrides.clear();saveFolds();renderAnimated()}
        header.findViewById<FrameLayout>(R.id.levels).addView(levels,FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,FrameLayout.LayoutParams.WRAP_CONTENT))
        header.findViewById<EditText>(R.id.search).addTextChangedListener(object:TextWatcher{override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int)=Unit;override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){query=s.toString();if(::adapter.isInitialized&&loaded)render()};override fun afterTextChanged(s:Editable?)=Unit})
        adapter=TaskCards({t,v->toggle(t,v)},{edit(it,it.parent)},{t,v,_->menu(t,v)},{t->openFlow(t)},{t,open->fold(t,open)},{parent,ids->reorder(parent,ids)},{t,d->step(t,d)})
        adapter.dropMenu=drop
        list.adapter=ConcatAdapter(ConcatAdapter.Config.Builder().setIsolateViewTypes(true).setStableIdMode(ConcatAdapter.Config.StableIdMode.ISOLATED_STABLE_IDS).build(),HeaderAdapter(header),adapter)
        list.itemAnimator=null
        // Cards: drag by the grip (no lifted shadow, a thin accent edge instead); swipe left still opens the menu.
        val helper=ItemTouchHelper(object:ItemTouchHelper.Callback(){
            var moved=false
            override fun isLongPressDragEnabled()=false
            override fun canDropOver(rv:RecyclerView,current:RecyclerView.ViewHolder,target:RecyclerView.ViewHolder)=target is TaskCards.Holder
            override fun getMovementFlags(rv:RecyclerView,h:RecyclerView.ViewHolder):Int{
                if(h !is TaskCards.Holder)return makeMovementFlags(0,0)
                val canDrag=filter==0&&query.isBlank()&&category.isBlank()&&!prioritySort
                return makeMovementFlags(if(canDrag)ItemTouchHelper.UP or ItemTouchHelper.DOWN else 0,ItemTouchHelper.LEFT)
            }
            override fun onMove(rv:RecyclerView,a:RecyclerView.ViewHolder,b:RecyclerView.ViewHolder):Boolean{
                val from=a.bindingAdapterPosition;val to=b.bindingAdapterPosition
                if(from<0||to<0)return false
                adapter.moveCard(from,to);moved=true;Haptics.segment(a.itemView);return true
            }
            override fun onSelectedChanged(h:RecyclerView.ViewHolder?,state:Int){
                super.onSelectedChanged(h,state)
                if(state==ItemTouchHelper.ACTION_STATE_DRAG&&h!=null){moved=false;h.itemView.foreground=rounded(android.graphics.Color.TRANSPARENT,pxf(24),px(1.5f),getColor(R.color.accent));h.itemView.animate().scaleX(1.02f).scaleY(1.02f).setDuration(160).start()}
            }
            override fun onChildDraw(c:android.graphics.Canvas,rv:RecyclerView,h:RecyclerView.ViewHolder,dX:Float,dY:Float,state:Int,active:Boolean){
                // Not calling super: the default lifts the card with an elevation shadow.
                h.itemView.translationX=dX;h.itemView.translationY=dY
                if(active&&state==ItemTouchHelper.ACTION_STATE_DRAG)h.itemView.translationZ=1f
            }
            override fun clearView(rv:RecyclerView,h:RecyclerView.ViewHolder){
                h.itemView.translationX=0f;h.itemView.translationY=0f;h.itemView.translationZ=0f;h.itemView.foreground=null
                h.itemView.animate().scaleX(1f).scaleY(1f).setInterpolator(Motion.SPRING).setDuration(420).start()
                if(moved){moved=false;Haptics.dragEnd(h.itemView);val ids=adapter.cards.map{it.task.id};change{store.reorder(0L,ids)}}
            }
            override fun onSwiped(h:RecyclerView.ViewHolder,direction:Int){
                val v=h.itemView;val p=h.bindingAdapterPosition
                if(p in adapter.cards.indices){val task=adapter.cards[p].task;val at=IntArray(2);list.getLocationOnScreen(at);val rect=Rect(at[0],at[1]+v.top,at[0]+list.width,at[1]+v.bottom);adapter.notifyItemChanged(p);menu(task,list,rect)}else render()
                // The helper parks a swiped row off screen and resets it only after the row is detached from the list. This row stays (the swipe opens a menu),
                // and with no item animator it is rebound in place, so without this it stays invisible and leaves an empty slot until the app is reopened.
                if(Motion.reduced(this@MainActivity))v.translationX=0f else v.animate().translationX(0f).setInterpolator(Motion.SPRING).setDuration(420).start()
            }
        })
        helper.attachToRecyclerView(list)
        // The goal and overview cards are the first row of the list, so they scroll away with it. Once the goal card is out of sight a thin strip stays pinned on top.
        goalPin=GoalView(this,{editGoal(false)},{v->goalMenu(v)}).also{it.setCompact(true,false);it.onStrip={list.smoothScrollToPosition(0)}}
        findViewById<FrameLayout>(R.id.goal_pin).addView(goalPin,FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,FrameLayout.LayoutParams.WRAP_CONTENT))
        goalPin.set(goal)
        list.addOnScrollListener(object:RecyclerView.OnScrollListener(){
            override fun onScrolled(rv:RecyclerView,dx:Int,dy:Int){syncPin()}
        })
        adapter.cardDrag={h->helper.startDrag(h)}
        resultBar=ResultBar(this,findViewById(R.id.list_host))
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
        val filterIcons=listOf(R.drawable.ic_s_list,R.drawable.ic_s_hourglass,R.drawable.ic_check_bold,R.drawable.ic_s_alert)
        header.findViewById<View>(R.id.filter).menuPress(drop){v,_->drop.show(v,"แสดงงาน",filters.mapIndexed{i,f->DropMenu.Item(f,filterIcons[i])},filter){i->filter=i;prefs.edit().putInt("filter",i).apply();renderAnimated()}}
        adapter.animateNext=true;list.postDelayed({adapter.animateNext=false},900)
        // v0.16: the coin jar. The card sits under the appointment strips and is left out while the jar is switched off.
        coins=CoinHub(this,store,worker){s->jarCard?.set(s,coins.settings.coinForm);paintCoins()}
        updates=UpdateHub(this);updates.autoCheck()
        val makeSnapshot:()->(()->String)={val list=tasks;val g=goal?.json();val guard=Protect.load(this).json();val build:()->String={TaskExtras.export(list,g,store.notes(),guard,store.coins(),store.rewards())};build}
        backup=BackupHub(this,makeSnapshot,{raw->change{importRaw(raw,true)}},{k->toolAction(k,window.decorView)});backup.autoRun()
        val card=JarCard(this,{coins.openJar(tasks)},{form->coins.setSettings(coins.settings.copy(coinForm=form));jarCard?.set(coins.state,form)})
        jarCard=card
        header.findViewById<FrameLayout>(R.id.coin_slot).addView(card,FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,FrameLayout.LayoutParams.WRAP_CONTENT))
        val rootBox=findViewById<LinearLayout>(R.id.root);val listHost=findViewById<View>(R.id.list_host);val addBtn=findViewById<View>(R.id.add)
        val peoplePanel=PeoplePanel(this);val selfPanel=SelfPanel(this)
        val domainHost=FrameLayout(this).apply{visibility=View.GONE}
        rootBox.addView(domainHost,rootBox.indexOfChild(addBtn),LinearLayout.LayoutParams(MATCH,0,1f))
        val tabs=Segmented(this,listOf("งาน","คน","ตัวเอง"),0,40,20,14f,pillColor={i->getColor(when(i){0->R.color.domain_work;1->R.color.accent;else->R.color.dl})}){i->
            if(i==0){domainHost.removeAllViews();domainHost.visibility=View.GONE;listHost.visibility=View.VISIBLE;addBtn.visibility=View.VISIBLE}
            else{domainHost.removeAllViews();domainHost.addView(if(i==1)peoplePanel.view() else selfPanel.view());listHost.visibility=View.GONE;addBtn.visibility=View.GONE;domainHost.visibility=View.VISIBLE}
        }
        rootBox.addView(tabs,1,LinearLayout.LayoutParams(MATCH,WRAP).apply{topMargin=px(10)})
        coins.refresh()
        change{}
    }
    /** The jar card only appears when the jar is switched on. Switching it off hides the card and changes nothing else. */
    private fun paintCoins(){
        val slot=header.findViewById<View>(R.id.coin_slot)?:return
        slot.visibility=if(coins.settings.on)View.VISIBLE else View.GONE
    }
    /** Shows the pinned goal strip while the goal card is scrolled out of sight. */
    private fun syncPin(){
        if(!::goalPin.isInitialized)return
        val list=findViewById<RecyclerView>(R.id.tasks)
        val row=(list.layoutManager as LinearLayoutManager).findViewByPosition(0)
        val gone=row==null||row.top+header.findViewById<View>(R.id.goal_slot).bottom<dp(8)
        val show=goal!=null&&gone
        if(show==pinShown)return
        pinShown=show
        val host=findViewById<View>(R.id.goal_pin)
        host.animate().cancel()
        if(show){
            host.visibility=View.VISIBLE;host.alpha=1f;host.translationY=0f
            if(!Motion.reduced(this)){host.alpha=0f;host.translationY=-dp(10).toFloat();host.animate().alpha(1f).translationY(0f).setDuration(220).start()}
        }else if(Motion.reduced(this))host.visibility=View.GONE
        else host.animate().alpha(0f).setDuration(140).withEndAction{if(!pinShown)host.visibility=View.GONE}.start()
    }
    private fun loadGoal(){goal=Goal.load(this);goalView.set(goal);if(::goalPin.isInitialized){goalPin.set(goal);syncPin()}}
    private fun setGoal(g:Goal?){
        Goal.save(this,g);loadGoal()
        worker.execute{try{TaskWidget.refresh(this,tasks)}catch(_:Exception){}}
    }
    private fun editGoal(endFirst:Boolean){GoalSheet(this,goal,endFirst){g->setGoal(g);Toaster.show(this,"บันทึกเป้าหมายแล้ว")}.open()}
    private fun goalMenu(anchor:View){
        val g=goal?:return
        val items=listOf(DropMenu.Item("แก้ไข",R.drawable.ic_s_edit),DropMenu.Item("เลื่อนวันสิ้นสุด",R.drawable.ic_s_cal),
            DropMenu.Item(if(g.done)"ยกเลิกว่าสำเร็จ" else "ทำเครื่องหมายว่าสำเร็จ",R.drawable.ic_check),DropMenu.Item("ล้างเป้าหมาย",R.drawable.ic_s_trash,true))
        drop.show(anchor,"เป้าหมายใหญ่",items,-1){i->when(i){
            0->editGoal(false)
            1->editGoal(true)
            2->{Haptics.confirm(anchor);setGoal(Goal(g.text,g.start,g.end,!g.done))}
            3->GlassDialog.ask(this,"ล้างเป้าหมายใหญ่",R.drawable.ic_s_trash,"เป้าหมาย "+g.text+" จะหายจากหน้าหลักและ widget งานในรายการไม่ถูกลบ","ล้าง",danger=true){setGoal(null);true}
        }}
    }
    private fun change(action:()->Unit){worker.execute{try{action();store.rollAppointments().forEach{id->store.all().firstOrNull{it.id==id}?.let{Reminder.schedule(this,it)}};val next=store.all();try{TaskWidget.refresh(this,next)}catch(_:Exception){};runOnUiThread{if(!isDestroyed){tasks=next;loaded=true;render()}}}catch(e:Exception){runOnUiThread{if(!isDestroyed)Toaster.show(this,"บันทึกไม่สำเร็จ")}}}}
    /** v0.11: a one-off appointment leaves the home list once its day is over. It stays in the day view. */
    private fun gone(t:Task):Boolean=t.isAppointment&&t.hasRange()&&t.end<=Clock.startOf(java.time.LocalDate.now())
    private fun render(){
        val visible=tasks.filter{!gone(it)}
        val flat=filter!=0||query.isNotBlank()||category.isNotBlank()
        val cards=if(!flat){
            val order=if(prioritySort)compareBy<Task>({it.priority},{it.position},{it.id}) else compareBy<Task>({it.position},{it.id})
            visible.filter{it.parent==0L}.sortedWith(order).map{TaskCards.Card(it,true)}
        }else{
            val matched=visible.filter{t->(query.isBlank()||t.title.contains(query,true)||t.detail.contains(query,true))&&(category.isBlank()||t.category==category)}
            val rows=TaskTree.flatten(matched,if(filter==0)1 else filter,prioritySort).let{list->if(filter==0) list+TaskTree.flatten(matched,2,prioritySort) else list}
            rows.map{it.task}.distinctBy{it.id}.map{TaskCards.Card(it,false)}
        }
        header.findViewById<View>(R.id.levels_row).visibility=if(flat)View.GONE else View.VISIBLE
        adapter.blockedIds=Dependencies.blockedIds(tasks)
        adapter.guard=Protect.load(this)
        adapter.sortable=!prioritySort
        adapter.level=level
        adapter.overrides=HashMap(overrides)
        adapter.submit(cards,tasks)
        val rows=cards
        header.findViewById<View>(R.id.empty).visibility=if(rows.isEmpty())View.VISIBLE else View.GONE
        // The card counts plain tasks only. Deadlines and appointments have their own strips above it.
        val work=Overview.work(tasks)
        val done=work.count{it.done};header.findViewById<TextView>(R.id.summary).text="เสร็จแล้ว "+done+" จาก "+work.size+" งาน"
        header.findViewById<ProgressBar>(R.id.progress).setProgress(if(work.isEmpty())0 else done*100/work.size,!Motion.reduced(this))
        header.findViewById<TextView>(R.id.filter).text=filters[filter]
        header.findViewById<TextView>(R.id.pending_count).text=(work.size-done).toString()
        paintAppointments()
        header.findViewById<TextView>(R.id.done_count).text=done.toString()
        findViewById<RecyclerView>(R.id.tasks).post{syncPin()}
        if(::coins.isInitialized){paintCoins();coins.pourIfNeeded(tasks){n->if(n>0)Toaster.show(this,"เทเหรียญจากงานที่เสร็จไปแล้ว "+n+" เหรียญ")}}
        if(focus.taskId>0 && (tasks.none{it.id==focus.taskId&&!it.done} || focus.taskId in adapter.blockedIds))focus.stop("งานเสร็จ ถูกลบ หรือรองานก่อนหน้า")
    }
    /**
     * v0.14 / v0.15: under the goal card, "นัดถัดไป" and "เดตไลน์ถัดไป", the nearer one on top.
     * Each has a track from today to its date. Tapping opens the list of all of them (or the day, when there is only one).
     */
    private fun paintAppointments(){
        val slot=header.findViewById<FrameLayout>(R.id.appt_slot)
        val now=System.currentTimeMillis()
        val appts=Ahead.appointments(tasks,now)
        val dls=Ahead.deadlines(tasks)
        slot.removeAllViews()
        if(appts.isEmpty()&&dls.isEmpty()){slot.visibility=View.GONE;return}
        slot.visibility=View.VISIBLE
        val strips=ArrayList<Pair<Long,View>>()
        val cap=Ahead.HOME_CAP
        appts.take(cap).forEachIndexed{i,a->strips.add(a.start to AheadUi.appointmentStrip(this,a,0,now,i==0){openDay(Clock.dayOf(a.start))})}
        dls.take(cap).forEachIndexed{i,d->strips.add((if(Deadline.overdue(d,now))Long.MIN_VALUE else d.dueAt()) to AheadUi.deadlineStrip(this,d,0,now,i==0){openDay(Clock.dayOf(d.reminder))})}
        val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        fun add(v:View){box.addView(v,LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,if(v is TextView)px(40) else LinearLayout.LayoutParams.WRAP_CONTENT).apply{if(box.childCount>0)topMargin=px(8)})}
        strips.sortedBy{it.first}.forEach{add(it.second)}
        if(appts.size>cap)add(AheadUi.moreRow(this,AheadTheme.appt(this),"ดูนัดทั้งหมด "+appts.size+" รายการ"){AheadSheet(this,false,appts){t->openDay(Clock.dayOf(t.start))}.open()})
        if(dls.size>cap)add(AheadUi.moreRow(this,AheadTheme.deadline(this),"ดูเดตไลน์ทั้งหมด "+dls.size+" รายการ"){AheadSheet(this,true,dls){t->openDay(Clock.dayOf(t.reminder))}.open()})
        slot.addView(box,FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,FrameLayout.LayoutParams.WRAP_CONTENT))
    }
    private fun openDay(d:java.time.LocalDate){startActivity(Intent(this,DayActivity::class.java).putExtra("day",d.toEpochDay()))}
    private fun renderAnimated(){val list=findViewById<RecyclerView>(R.id.tasks);adapter.animateNext=true;render();list.postDelayed({adapter.animateNext=false},700)}
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun edit(task:Task?,parent:Long)=openSheet(task,parent,task!=null)
    private fun openSheet(task:Task?,parent:Long,full:Boolean){
        if(sheet?.isOpen==true)return
        drop.dismiss(false)
        sheet=TaskSheet(this,drop,task,parent,TaskSaving.categories(tasks),full,{v->
            TaskSaving.problem(tasks,task,v,Protect.load(this))?:run{
                TaskSaving.askNotifications(this,v)
                if(task==null&&parent!=0L){overrides[parent]=true;saveFolds()}
                change{TaskSaving.write(this,store,task,parent,v)}
                if(task==null)Toaster.show(this,"เพิ่ม \""+v.title+"\" แล้ว")
                null
            }
        },{sheet=null},others=tasks).also{it.open()}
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
        if(Overlays.back(this))return
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }
    private fun openFlow(t:Task){startActivity(Intent(this,TaskFlowActivity::class.java).putExtra("id",t.id))}
    private fun reorder(parent:Long,ids:List<Long>){
        val now=tasks.filter{it.parent==parent}.sortedWith(compareBy<Task>({it.position},{it.id})).map{it.id}
        if(now==ids||ids.toSet()!=now.toSet())render() else change{store.reorder(parent,ids)}
    }
    private fun step(t:Task,d:Int){
        val siblings=tasks.filter{it.parent==t.parent}.sortedWith(compareBy<Task>({it.position},{it.id}))
        val other=siblings.getOrNull(siblings.indexOfFirst{it.id==t.id}+d)?:return
        change{store.swap(t,other)}
    }
    private fun menu(task:Task,anchor:View,rect:Rect?=null){
        val hasKids=tasks.any{it.parent==task.id}
        val keys=ArrayList<String>();val items=ArrayList<DropMenu.Item>()
        fun add(k:String,label:String,icon:Int,danger:Boolean=false){keys.add(k);items.add(DropMenu.Item(label,icon,danger))}
        if(task.isAppointment){
            // An appointment has no subtasks, Focus or prerequisites.
            drop.show(anchor,rect?:DropMenu.rectOf(anchor),task.title,listOf(DropMenu.Item("แก้ไขนัด",R.drawable.ic_s_edit),DropMenu.Item("เปิดมุมมองวัน",R.drawable.ic_s_cal),DropMenu.Item("ลบนัด",R.drawable.ic_s_trash,true)),-1){i->when(i){
                0->edit(task,task.parent)
                1->startActivity(Intent(this,DayActivity::class.java).putExtra("day",Clock.dayOf(task.start).toEpochDay()))
                2->confirmDelete(task)
            }}
            return
        }
        add("flow",if(hasKids)"ดูขั้นตอนงาน" else "เปิดหน้างาน",R.drawable.ic_flow)
        add("edit","แก้ไข",R.drawable.ic_s_edit)
        add("add","เพิ่มงานย่อย",R.drawable.ic_add_line)
        if(!task.isDeadline)add("move","ย้ายไปยังงานอื่น",R.drawable.ic_s_move)
        add("focus","เริ่ม Focus",R.drawable.ic_s_focus)
        add("pre","งานที่ต้องเสร็จก่อน",R.drawable.ic_s_link)
        add("delete","ลบงาน",R.drawable.ic_s_trash,true)
        drop.show(anchor,rect?:DropMenu.rectOf(anchor),task.title,items,-1){i->when(keys[i]){
            "flow"->openFlow(task)
            "edit"->edit(task,task.parent)
            "add"->edit(null,task.id)
            "move"->findViewById<View>(R.id.tasks).postDelayed({if(anchor.isAttachedToWindow)changeParent(task,anchor,rect)},200)
            "focus"->if(!task.done&&!Dependencies.blocked(tasks,task.id))focus.start(task,focusChoices()) else Toaster.show(this,"งานเสร็จแล้วหรือยังรองานก่อนหน้า")
            "pre"->choosePrerequisite(task)
            "delete"->confirmDelete(task)
        }}
    }
    private fun confirmDelete(task:Task){
        val ids=FlowPlan.descendants(tasks,task.id).map{it.id}.toSet()+task.id
        val more=ids.size-1
        GlassDialog.ask(this,"ลบงานนี้"+(if(more>0)"และงานย่อยทั้งหมด" else ""),R.drawable.ic_s_trash,
            "งาน "+task.title+(if(more>0)" และงานย่อย "+more+" งาน" else "")+" จะถูกลบ กดย้อนกลับล่าสุดในเครื่องมือได้ถ้าเปลี่ยนใจ","ลบ",danger=true){
            if(tasks.any{it.id !in ids&&it.prerequisite in ids}){Toaster.show(this,"ยกเลิกการเชื่อมงานที่พึ่งพางานนี้ก่อนลบ");false}
            else{
                val deleted=tasks.filter{it.id in ids};val json=TaskExtras.export(deleted)
                undo={change{val back=store.importTasks(json,true);store.all().filter{it.id in back}.forEach{Reminder.schedule(this,it)}}}
                change{val all=store.descendants(task.id);store.delete(all);all.forEach{Reminder.cancel(this,it)}}
                true
            }
        }
    }
    /** Glass list of tasks this one can wait for. Tasks that would make a loop or that repeat are left out. */
    private fun choosePrerequisite(task:Task){
        val candidates=tasks.filter{it.id!=task.id&&!it.isAppointment&&Dependencies.canLink(tasks,task.id,it.id)}
        val panel=GlassPanel(this,"งานที่ต้องเสร็จก่อน",task.title+" จะเริ่มได้เมื่องานที่เลือกเสร็จ",R.drawable.ic_s_link)
        val search=EditText(this).apply{
            hint="ค้นหางาน";setHintTextColor(getColor(R.color.muted));setTextColor(getColor(R.color.ink));textSize=15f;setSingleLine()
            background=rounded(getColor(R.color.card),pxf(24),px(1),getColor(R.color.line));setPadding(px(16),0,px(16),0)
            val d=getDrawable(R.drawable.ic_s_search)?.mutate();d?.setBounds(0,0,px(20),px(20));setCompoundDrawablesRelative(d,null,null,null);compoundDrawablePadding=px(8)
            compoundDrawableTintList=android.content.res.ColorStateList.valueOf(getColor(R.color.muted))
        }
        panel.body.addView(search,LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,px(48)).apply{topMargin=px(8)})
        val listBox=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        panel.body.addView(listBox,LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT).apply{topMargin=px(12)})
        panel.body.addView(text("งานที่จะทำให้รอกันเป็นวงหรือเป็นงานทำซ้ำจะไม่แสดงในรายการ",12f,getColor(R.color.muted)),LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT).apply{setMargins(px(4),px(12),px(4),0)})
        val byId=tasks.associateBy{it.id}
        fun row(title:String,caption:String,lead:View,selected:Boolean,pick:()->Unit):View=LinearLayout(this).apply{
            gravity=Gravity.CENTER_VERTICAL;setPadding(px(12),px(6),px(12),px(6));minimumHeight=px(56);isClickable=true;isFocusable=true
            if(selected)background=rounded(getColor(R.color.tinted),pxf(18),px(1),getColor(R.color.accent))
            addView(FrameLayout(context).apply{addView(lead,FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,FrameLayout.LayoutParams.WRAP_CONTENT,Gravity.CENTER))},LinearLayout.LayoutParams(px(28),px(28)))
            val col=LinearLayout(context).apply{orientation=LinearLayout.VERTICAL;setPadding(px(10),0,px(4),0)}
            col.addView(text(title,15f,getColor(if(selected)R.color.accent else R.color.ink),selected))
            if(caption.isNotEmpty())col.addView(text(caption,12f,getColor(R.color.muted)))
            addView(col,LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1f))
            if(selected)addView(icon(R.drawable.ic_check,getColor(R.color.accent),18))
            contentDescription=title+" "+caption
            setOnClickListener{pick()}
            pressable(0.985f)
        }
        fun fill(q:String){
            listBox.removeAllViews()
            listBox.addView(row("ไม่กำหนดเงื่อนไข","เริ่มได้ทันที",icon(R.drawable.ic_close,getColor(R.color.muted),20),task.prerequisite==0L){change{store.setPrerequisite(task.id,0)};panel.close()})
            candidates.filter{q.isBlank()||it.title.contains(q,true)}.forEach{t->
                val caption=if(t.done)"เสร็จแล้ว" else byId[t.parent]?.let{"ในงาน "+it.title}?:"งานหลัก"
                listBox.addView(row(t.title,caption,CheckDot(this,24).apply{checked=t.done},t.id==task.prerequisite){change{store.setPrerequisite(task.id,t.id)};panel.close()},
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT).apply{topMargin=px(4)})
            }
        }
        fill("")
        search.addTextChangedListener(object:TextWatcher{override fun beforeTextChanged(s:CharSequence?,a:Int,b:Int,c:Int)=Unit;override fun onTextChanged(s:CharSequence?,a:Int,b:Int,c:Int)=Unit;override fun afterTextChanged(s:Editable?){fill(s?.toString().orEmpty())}})
        panel.open()
    }
    private fun changeParent(task:Task,anchor:View,rect:Rect?){
        val blocked=mutableSetOf(task.id)
        do{val before=blocked.size;tasks.filter{it.parent in blocked}.forEach{blocked.add(it.id)}}while(blocked.size!=before)
        val candidates=tasks.filter{it.id !in blocked&&!it.isAppointment}
        val names=listOf("ไม่มีงานแม่ (ระดับบนสุด)")+candidates.map{it.title}
        val current=if(task.parent==0L)0 else candidates.indexOfFirst{it.id==task.parent}+1
        drop.show(anchor,rect?:DropMenu.rectOf(anchor),"ย้าย "+task.title+" ไปไว้ใต้",names.mapIndexed{i,n->DropMenu.Item(n,if(i==0)R.drawable.ic_s_upload else R.drawable.ic_s_move)},current,widthDp=260){i->
            val parent=if(i==0)0L else candidates[i-1].id
            if(parent==task.parent)return@show
            if(parent!=0L){overrides[parent]=true;saveFolds()};change{store.move(task.id,parent)}
        }
    }
    override fun onDestroy(){focus.dispose();worker.execute{store.close()};worker.shutdown();super.onDestroy()}

    private fun toggle(t:Task,v:Boolean){
        val anchor=findViewById<View>(R.id.tasks)
        if(v&&Dependencies.blocked(tasks,t.id)){
            Haptics.reject(anchor)
            Toaster.show(this,FlowPlan.blockedMessage(tasks,t));render();return
        }
        if(v)Haptics.confirm(anchor) else Haptics.tick(anchor)
        if(::coins.isInitialized)coins.tick(t,v,jarCard)
        if(v&&t.parent==0L)resultBar.show(t){task,at->writeNote(task,at)} else if(!v)resultBar.dismiss(true)
        undo={change{store.restoreCompletion(t);store.all().firstOrNull{it.id==t.id}?.let{Reminder.schedule(this,it)}}}
        change{store.complete(t.id,v);store.all().firstOrNull{it.id==t.id}?.let{Reminder.schedule(this,it)};if(v)runOnUiThread{if(!isDestroyed&&focus.taskId==t.id)focus.stop("เสร็จสิ้น")}}
    }
    /** v0.12: the sheet that writes what a finished task gave. */
    private fun writeNote(t:Task,at:Long){
        ReflectSheet(this,t,at){text->
            worker.execute{try{store.addNote(t,text,at);runOnUiThread{if(!isDestroyed)Toaster.show(this,"จดผลแล้ว ดูได้ที่ ย้อนดู")}}catch(_:Exception){runOnUiThread{if(!isDestroyed)Toaster.show(this,"บันทึกไม่สำเร็จ")}}}
        }.open()
    }
    private fun showNotes(){
        worker.execute{
            val list=try{store.notes()}catch(_:Exception){emptyList()}
            runOnUiThread{if(!isDestroyed)HistorySheet(this,list){n->worker.execute{try{store.deleteNote(n.id)}catch(_:Exception){}}}.open()}
        }
    }
    private fun tools(anchor:View){
        if(focus.isLocked){focus.controls();return}
        val keys=ArrayList<Int>();val items=ArrayList<DropMenu.Item>()
        fun add(k:Int,label:String,icon:Int){keys.add(k);items.add(DropMenu.Item(label,icon))}
        add(7,"ภาพรวมวันนี้",R.drawable.ic_s_sun)
        add(0,"หมวดหมู่",R.drawable.ic_s_tag)
        add(1,if(prioritySort)"เลิกเรียงตามความสำคัญ" else "เรียงตามความสำคัญ",R.drawable.ic_s_sort)
        add(2,"ย้อนกลับล่าสุด",R.drawable.ic_s_undo)
        add(6,"เริ่ม Focus",R.drawable.ic_s_focus)
        add(14,"เพิ่มเติม",R.drawable.ic_s_more)
        drop.show(anchor,"เครื่องมือ",items,-1){i->toolAction(keys[i],anchor)}
    }
    /** One entry of the tools menu. Keys 3 and 4 are also reached from the backup sheet. */
    private fun toolAction(key:Int,anchor:View){when(key){
            0->{val cats=listOf("ทุกหมวด")+TaskSaving.categories(tasks)
                anchor.postDelayed({if(anchor.isAttachedToWindow)drop.show(anchor,"หมวดหมู่",cats.map{DropMenu.Item(it,R.drawable.ic_s_tag)},if(category.isBlank())0 else cats.indexOf(category).coerceAtLeast(0)){j->category=if(j==0)"" else cats[j];renderAnimated()}},200)}
            1->{prioritySort=!prioritySort;prefs.edit().putBoolean("prioritySort",prioritySort).apply();render()}
            2->{val u=undo;undo=null;if(u!=null)u() else Toaster.show(this,"ไม่มีรายการให้ย้อนกลับ")}
            3->startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"Tasora-backup.json"),20)
            4->GlassDialog.ask(this,"นำเข้างานจากไฟล์",R.drawable.ic_s_download,"งานในไฟล์จะถูกเพิ่มต่อจากงานเดิม งานเดิมไม่ถูกลบ แต่อาจมีงานซ้ำกัน","เลือกไฟล์"){startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE),21);true}
            5->focus.history()
            9->showNotes()
            10->ProtectSheet(this){render()}.open()
            6->chooseFocus()
            7->dailyOverview()
            12->updates.open()
            13->backup.open()
            11->coins.openSettings{paintCoins();jarCard?.set(coins.state,coins.settings.coinForm)}
            8->GlassDialog.ask(this,"การล็อกแอป",R.drawable.ic_lock,"เปิดการปักหมุดหน้าจอ (Screen Pinning) ในการตั้งค่าความปลอดภัยของ OPPO แล้วเลือกปักหมุดหน้าจอตอนเริ่ม Focus ถ้ายังไม่ได้ล็อก แอปจะบอกตามจริง\n\nStrict Lock ใช้ได้เฉพาะเมื่อผู้ดูแลอุปกรณ์อนุญาต Tasora ผ่าน Android DPC","เปิดการตั้งค่า",cancel="ปิด"){
                try{startActivity(Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS))}catch(_:Exception){startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))};true}
            14->anchor.postDelayed({if(anchor.isAttachedToWindow){
                val more=listOf(5 to ("ประวัติ Focus" to R.drawable.ic_s_hourglass),10 to ("ช่วงที่กันไว้" to R.drawable.ic_s_moon),9 to ("ย้อนดู" to R.drawable.ic_s_history),11 to ("โหลเหรียญ" to R.drawable.ic_s_star),13 to ("สำรองข้อมูล" to R.drawable.ic_s_backup),8 to ("วิธีล็อกแอป" to R.drawable.ic_lock),12 to ((updates.waiting?.let{"อัปเดตเป็น $it"}?:"อัปเดตแอป") to R.drawable.ic_s_update))
                drop.show(anchor,"เพิ่มเติม",more.map{DropMenu.Item(it.second.first,it.second.second)},-1){j->toolAction(more[j].first,anchor)}}},220)
        }
    }
    /** Glass sheet with today's counts and three short lists. */
    private fun dailyOverview(){
        val now=System.currentTimeMillis()
        val start=Calendar.getInstance().apply{set(Calendar.HOUR_OF_DAY,0);set(Calendar.MINUTE,0);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0)}
        val end=(start.clone() as Calendar).apply{add(Calendar.DAY_OF_YEAR,1)}
        val tasks=tasks.filter{!it.isAppointment}
        val due=tasks.filter{!it.done&&it.reminder in start.timeInMillis until end.timeInMillis}.sortedBy{it.reminder}
        val late=tasks.filter{!it.done&&it.reminder>0&&it.reminder<start.timeInMillis}.sortedBy{it.reminder}
        val urgent=tasks.filter{!it.done&&it.priority<=1&&it.id !in due.map{d->d.id}&&it.id !in late.map{l->l.id}}.sortedBy{it.priority}
        val panel=GlassPanel(this,"ภาพรวมวันนี้",DateFormat.getDateInstance(DateFormat.FULL).format(Date()),R.drawable.ic_s_sun)
        val stats=LinearLayout(this)
        fun stat(n:Int,label:String,color:Int,first:Boolean){stats.addView(LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;background=rounded(getColor(R.color.card),pxf(20));setPadding(px(14),px(12),px(14),px(12))
            addView(text(n.toString(),24f,color,true));addView(text(label,12f,getColor(R.color.muted)))},LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1f).apply{if(!first)marginStart=px(8)})}
        stat(due.size,"ครบกำหนดวันนี้",getColor(R.color.accent),true);stat(late.size,"เกินกำหนด",getColor(R.color.urgent),false);stat(tasks.count{!it.done&&it.priority<=1},"สำคัญ P0 P1",getColor(R.color.ink),false)
        panel.body.addView(stats,LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT).apply{topMargin=px(8)})
        fun section(title:String,list:List<Task>,late:Boolean){
            if(list.isEmpty())return
            panel.body.addView(panel.label(title))
            val g=panel.group()
            list.forEachIndexed{i,t->
                if(i>0)g.addView(View(this).apply{setBackgroundColor(getColor(R.color.line))},LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,px(1)))
                g.addView(LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;minimumHeight=px(56);setPadding(px(6),0,px(12),0);isClickable=true;isFocusable=true
                    addView(FrameLayout(context).apply{addView(CheckDot(context,24),FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,FrameLayout.LayoutParams.WRAP_CONTENT,Gravity.CENTER))},LinearLayout.LayoutParams(px(44),px(44)))
                    val col=LinearLayout(context).apply{orientation=LinearLayout.VERTICAL}
                    col.addView(text(t.title,15f,getColor(R.color.ink)))
                    val at=if(t.isDeadline)Deadline.dueLabel(t) else When.short(t.reminder)
                    val info=listOfNotNull(if(t.isDeadline)"เดตไลน์" else "P"+t.priority,if(t.reminder>0)(if(late)"เลยกำหนด "+at else at) else null).joinToString("   ")
                    col.addView(text(info,12f,getColor(if(late)R.color.urgent else R.color.muted)))
                    addView(col,LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1f))
                    addView(icon(R.drawable.ic_chevron,getColor(R.color.muted),18).apply{rotation=-90f})
                    contentDescription=t.title+" "+info
                    setOnClickListener{panel.close();edit(t,t.parent)}
                    pressable(0.985f)
                },LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT))
            }
            panel.body.addView(g,LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        section("เกินกำหนด",late,true);section("ครบกำหนดวันนี้",due,false);section("สำคัญ",urgent,false)
        if(due.isEmpty()&&late.isEmpty()&&urgent.isEmpty())panel.body.addView(text("วันนี้ไม่มีงานเร่งด่วน",15f,getColor(R.color.muted)).apply{gravity=Gravity.CENTER;setPadding(0,px(24),0,px(8))})
        panel.open()
    }
    private fun focusChoices()=tasks.filter{!it.done&&!it.isAppointment&&it.id !in adapter.blockedIds}.sortedBy{it.priority}
    private fun chooseFocus(){
        val open=focusChoices()
        if(open.isEmpty()){Toaster.show(this,"ไม่มีงานที่ยังไม่เสร็จ");return}
        focus.start(open.first(),open)
    }
    override fun onActivityResult(request:Int,result:Int,data:Intent?){
        super.onActivityResult(request,result,data)
        if(BackupHub.owns(request)){if(::backup.isInitialized)backup.onResult(request,result,data);return}
        if(result!=RESULT_OK)return
        val uri=data?.data?:return
        if(request==20){val list=tasks;val g=goal?.json();val guard=Protect.load(this).json();worker.execute{try{val snapshot=TaskExtras.export(list,g,store.notes(),guard,store.coins(),store.rewards());contentResolver.openOutputStream(uri,"wt")?.use{it.write(snapshot.toByteArray(Charsets.UTF_8))}?:error("No stream");runOnUiThread{Toaster.show(this,"ส่งออกแล้ว")}}catch(e:Exception){runOnUiThread{Toaster.show(this,"ส่งออกไม่สำเร็จ")}}}}
        if(request==21)change{val raw=contentResolver.openInputStream(uri)?.use{input->val out=java.io.ByteArrayOutputStream();val buf=ByteArray(8192);while(true){val n=input.read(buf);if(n<0)break;out.write(buf,0,n);require(out.size()<=5*1024*1024)};out.toString("UTF-8")}?:error("No stream");importRaw(raw,false)}
    }
    /** Brings a backup file into the app. With [replace] the data already here is removed first, as a restore needs. */
    private fun importRaw(raw:String,replace:Boolean){
        if(replace){val old=store.all();old.forEach{Reminder.cancel(this,it.id)};if(old.isNotEmpty())store.delete(old.map{it.id}.toSet());store.clearCoinData();store.notes().forEach{store.deleteNote(it.id)}}
        val ids=store.importTasks(raw);store.all().filter{it.id in ids}.forEach{Reminder.schedule(this,it)}
        val doc=org.json.JSONObject(raw)
        try{store.importNotes(doc.optJSONArray("notes"))}catch(_:Exception){}
        try{if(store.importCoins(doc.optJSONArray("coins"),doc.optJSONArray("rewards"))>0||replace)CoinSettings.markPoured(this)}catch(_:Exception){}
        runOnUiThread{if(!isDestroyed&&::coins.isInitialized)coins.refresh()}
        val p=Protect.fromJson(doc.optJSONObject("protect"));val here=Protect.load(this)
        if(p!=null&&(replace||(!here.sleepOn&&!here.mealsOn)))Protect.save(this,p)
        val g=try{Goal.fromJson(doc.optJSONObject("goal"))}catch(_:Exception){null}
        if(g!=null&&(replace||Goal.load(this)==null)){Goal.save(this,g);runOnUiThread{if(!isDestroyed)loadGoal()}}
    }
    override fun onWindowFocusChanged(hasFocus:Boolean){super.onWindowFocusChanged(hasFocus);if(hasFocus&&::focus.isInitialized)focus.refresh()}
    override fun onResume(){super.onResume();if(::backup.isInitialized)backup.autoRun();if(::focus.isInitialized)focus.resume();if(::goalView.isInitialized)loadGoal();if(::coins.isInitialized){coins.onResume();coins.refresh()};if(loaded)change{}}
    override fun onPause(){drop.dismiss(false);if(::focus.isInitialized)focus.pause();if(::coins.isInitialized)coins.onPause();super.onPause()}
}
