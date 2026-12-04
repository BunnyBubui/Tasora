package th.ogay.tasora
import android.graphics.Paint
import android.view.*
import android.widget.*
import androidx.recyclerview.widget.RecyclerView
import java.text.DateFormat
import java.util.Date
class TaskAdapter(private val toggle:(Task,Boolean)->Unit,private val open:(Task)->Unit,private val add:(Task)->Unit,private val expand:(Task)->Unit,private val menu:(Task)->Unit):RecyclerView.Adapter<TaskAdapter.Holder>(){
    var rows:List<TaskTree.Row> = emptyList();private set
    var blockedIds:Set<Long> = emptySet()
    var drag:((Holder)->Unit)?=null
    init{setHasStableIds(true)}
    fun move(from:Int,to:Int){val next=rows.toMutableList();next.add(to,next.removeAt(from));rows=next;notifyItemMoved(from,to)}
    fun submit(next:List<TaskTree.Row>){rows=next;notifyDataSetChanged()}
    override fun getItemId(position:Int)=rows[position].task.id
    override fun getItemCount()=rows.size
    override fun onCreateViewHolder(parent:ViewGroup,viewType:Int)=Holder(LayoutInflater.from(parent.context).inflate(R.layout.row_task,parent,false))
    override fun onBindViewHolder(h:Holder,position:Int){
        val row=rows[position];val task=row.task
        h.branch.bind(row);h.title.text=task.title
        h.title.paintFlags=if(task.done)h.title.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG else h.title.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
        h.detail.text=listOf(if(task.focusLock)"Focus Lock" else "",if(task.id in blockedIds)"รองานก่อนหน้า" else if(task.prerequisite>0)"เงื่อนไขครบ" else "",if(task.repeat==1)"ทุกวัน" else if(task.repeat==7)"ทุกสัปดาห์" else "",if(!task.done && task.reminder>0 && task.reminder<System.currentTimeMillis())"เกินกำหนด" else "",task.detail,if(task.reminder>0)"◷ "+DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(task.reminder)) else "").filter{it.isNotBlank()}.joinToString(" · ")
        h.detail.visibility=if(h.detail.text.isEmpty())View.GONE else View.VISIBLE
        h.check.setOnCheckedChangeListener(null);h.check.isChecked=task.done;h.check.isEnabled=task.done||task.id !in blockedIds;h.check.setOnCheckedChangeListener{_,v->toggle(task,v)}
        h.expand.rotation=if(task.collapsed)-90f else 0f;h.expand.visibility=if(row.hasChildren)View.VISIBLE else View.GONE
        h.more.setOnClickListener{menu(task)}
        h.meta.text="P"+task.priority+"  ·  "+task.category
        h.meta.setTextColor(h.itemView.context.getColor(if(task.priority<=1)R.color.urgent else R.color.accent))
        h.expand.setOnClickListener{expand(task)};h.child.setOnClickListener{add(task)};h.body.setOnClickListener{open(task)}
        h.handle.setOnTouchListener{_,event->if(event.actionMasked==MotionEvent.ACTION_DOWN)drag?.invoke(h);true}
        h.body.setOnLongClickListener{menu(task);true};h.itemView.setOnLongClickListener{menu(task);true}
    }
    class Holder(v:View):RecyclerView.ViewHolder(v){
        val handle=v.findViewById<View>(R.id.drag_handle);val branch=v.findViewById<BranchView>(R.id.branches);val title=v.findViewById<TextView>(R.id.title);val detail=v.findViewById<TextView>(R.id.detail);val check=v.findViewById<CheckBox>(R.id.done);val expand=v.findViewById<ImageButton>(R.id.expand);val child=v.findViewById<ImageButton>(R.id.child);val more=v.findViewById<ImageButton>(R.id.more);val meta=v.findViewById<TextView>(R.id.meta);val body=v.findViewById<View>(R.id.body)
    }
}