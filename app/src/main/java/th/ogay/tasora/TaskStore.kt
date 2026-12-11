package th.ogay.tasora
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class TaskStore(context: Context): SQLiteOpenHelper(context.applicationContext,"tasora.db",null,5) {
    override fun onCreate(db:SQLiteDatabase) {
        db.execSQL("CREATE TABLE tasks(id INTEGER PRIMARY KEY AUTOINCREMENT,parent INTEGER NOT NULL DEFAULT 0,title TEXT NOT NULL,detail TEXT NOT NULL DEFAULT '',done INTEGER NOT NULL DEFAULT 0,collapsed INTEGER NOT NULL DEFAULT 0,reminder INTEGER NOT NULL DEFAULT 0,position INTEGER NOT NULL DEFAULT 0,priority INTEGER NOT NULL DEFAULT 2,category TEXT NOT NULL DEFAULT 'อื่นๆ',focus_lock INTEGER NOT NULL DEFAULT 0,repeat_days INTEGER NOT NULL DEFAULT 0,advance_minutes INTEGER NOT NULL DEFAULT 0,prerequisite INTEGER NOT NULL DEFAULT 0,start_at INTEGER NOT NULL DEFAULT 0,end_at INTEGER NOT NULL DEFAULT 0,why TEXT NOT NULL DEFAULT '',scene TEXT NOT NULL DEFAULT '',kind INTEGER NOT NULL DEFAULT 0,all_day INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE INDEX task_parent_position ON tasks(parent,position)")
        createNotes(db)
    }
    private fun createNotes(db:SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS notes(id INTEGER PRIMARY KEY AUTOINCREMENT,task_id INTEGER NOT NULL DEFAULT 0,title TEXT NOT NULL,scene TEXT NOT NULL DEFAULT '',text TEXT NOT NULL,category TEXT NOT NULL DEFAULT '',repeat INTEGER NOT NULL DEFAULT 0,at INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS note_at ON notes(at)")
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int) {
        if(oldVersion<2) {
            db.execSQL("ALTER TABLE tasks ADD COLUMN priority INTEGER NOT NULL DEFAULT 2")
            db.execSQL("ALTER TABLE tasks ADD COLUMN category TEXT NOT NULL DEFAULT 'อื่นๆ'")
            db.execSQL("ALTER TABLE tasks ADD COLUMN focus_lock INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE tasks ADD COLUMN repeat_days INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE tasks ADD COLUMN advance_minutes INTEGER NOT NULL DEFAULT 0")
        }
        if(oldVersion<3) db.execSQL("ALTER TABLE tasks ADD COLUMN prerequisite INTEGER NOT NULL DEFAULT 0")
        if(oldVersion<4) {
            db.execSQL("ALTER TABLE tasks ADD COLUMN start_at INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE tasks ADD COLUMN end_at INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE tasks ADD COLUMN why TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE tasks ADD COLUMN scene TEXT NOT NULL DEFAULT ''")
        }
        if(oldVersion<5) {
            db.execSQL("ALTER TABLE tasks ADD COLUMN kind INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE tasks ADD COLUMN all_day INTEGER NOT NULL DEFAULT 0")
            createNotes(db)
        }
    }

    // ---------------------------------------------------------------- v0.12 notes after a task is done
    fun addNote(t:Task,text:String,at:Long):Long = writableDatabase.insertOrThrow("notes",null,ContentValues().apply{
        put("task_id",t.id);put("title",t.title.take(1000));put("scene",t.scene.take(200));put("text",text.take(300));put("category",t.category.take(80));put("repeat",if(t.repeat>0)1 else 0);put("at",at)})
    fun notes():List<Note> = readableDatabase.rawQuery("SELECT id,task_id,title,scene,text,category,repeat,at FROM notes ORDER BY at DESC,id DESC",null).use{c->
        buildList{while(c.moveToNext())add(Note(c.getLong(0),c.getLong(1),c.getString(2),c.getString(3),c.getString(4),c.getString(5),c.getInt(6)!=0,c.getLong(7)))}
    }
    fun deleteNote(id:Long){writableDatabase.delete("notes","id=?",arrayOf(id.toString()))}
    /** Adds notes from a backup, skipping any with the same time and title as one already here. */
    fun importNotes(a:org.json.JSONArray?):Int {
        a?:return 0
        require(a.length()<=20000)
        val have=notes().map{it.at.toString()+"|"+it.title}.toHashSet()
        var n=0
        val db=writableDatabase;db.beginTransaction()
        try{
            for(i in 0 until a.length()){
                val o=a.optJSONObject(i)?:continue
                val title=o.optString("title").take(1000);val text=o.optString("text").take(300);val at=o.optLong("at")
                if(title.isBlank()||text.isBlank()||at<=0||!have.add(at.toString()+"|"+title))continue
                db.insertOrThrow("notes",null,ContentValues().apply{put("task_id",0L);put("title",title);put("scene",o.optString("scene").take(200));put("text",text);put("category",o.optString("category").take(80));put("repeat",if(o.optBoolean("repeat"))1 else 0);put("at",at)})
                n++
            }
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
        return n
    }
    fun all():List<Task> = readableDatabase.rawQuery("SELECT id,parent,title,detail,done,collapsed,reminder,position,priority,category,focus_lock,repeat_days,advance_minutes,prerequisite,start_at,end_at,why,scene,kind,all_day FROM tasks ORDER BY parent,position,id",null).use { c ->
        buildList { while(c.moveToNext()) add(Task(c.getLong(0),c.getLong(1),c.getString(2),c.getString(3),c.getInt(4)!=0,c.getInt(5)!=0,c.getLong(6),c.getInt(7),c.getInt(8),c.getString(9),c.getInt(10)!=0,c.getInt(11),c.getInt(12),c.getLong(13),c.getLong(14),c.getLong(15),c.getString(16),c.getString(17),c.getInt(18),c.getInt(19)!=0)) }
    }
    fun save(id:Long?, parent:Long,title:String,detail:String,reminder:Long,priority:Int=2,category:String="อื่นๆ",focusLock:Boolean=false,repeat:Int=0,advance:Int=0,start:Long=0,end:Long=0,why:String="",scene:String="",kind:Int=0,allDay:Boolean=false):Long {
        val ok=start>0&&end>start
        val v=ContentValues().apply { put("title",title);put("detail",detail);put("reminder",reminder);put("priority",priority);put("category",category);put("focus_lock",if(focusLock)1 else 0);put("repeat_days",repeat);put("advance_minutes",advance)
            put("start_at",if(ok)start else 0L);put("end_at",if(ok)end else 0L);put("why",why.take(200));put("scene",scene.take(200))
            put("kind",kind.coerceIn(0,2));put("all_day",if((kind==Task.APPOINTMENT&&allDay&&ok)||(kind==Task.DEADLINE&&allDay))1 else 0) }
        if(id!=null){ require(repeat==0 || all().none{it.prerequisite==id}){"Recurring tasks cannot be prerequisites"}; writableDatabase.update("tasks",v,"id=?",arrayOf(id.toString()));return id }
        v.put("parent",parent); v.put("position",nextPosition(parent))
        return writableDatabase.insertOrThrow("tasks",null,v)
    }
    private fun nextPosition(parent:Long):Int = readableDatabase.rawQuery("SELECT COALESCE(MAX(position),-1)+1 FROM tasks WHERE parent=?",arrayOf(parent.toString())).use { it.moveToFirst();it.getInt(0) }
    fun flag(id:Long,column:String,value:Boolean) {
        require(column=="done"||column=="collapsed")
        writableDatabase.update("tasks",ContentValues().apply{put(column,if(value)1 else 0)},"id=?",arrayOf(id.toString()))
    }
    fun descendants(id:Long):Set<Long> {
        val children=all().groupBy{it.parent};val result=mutableSetOf<Long>();val todo=java.util.ArrayDeque<Long>();todo.add(id)
        while(todo.isNotEmpty()){val next=todo.removeFirst();if(result.add(next))children[next].orEmpty().forEach{todo.add(it.id)}}
        return result
    }
    fun delete(ids:Set<Long>) { require(all().none{it.id !in ids && it.prerequisite in ids}){"Remove dependent links before deleting"}; val db=writableDatabase;db.beginTransaction();try{ids.forEach{db.delete("tasks","id=?",arrayOf(it.toString()))};db.setTransactionSuccessful()}finally{db.endTransaction()} }
    fun move(id:Long,parent:Long) { require(parent !in descendants(id));writableDatabase.update("tasks",ContentValues().apply{put("parent",parent);put("position",nextPosition(parent))},"id=?",arrayOf(id.toString())) }
    fun swap(a:Task,b:Task) {
        if(a.parent!=b.parent)return
        val db=writableDatabase;db.beginTransaction()
        try{db.update("tasks",ContentValues().apply{put("position",b.position)},"id=?",arrayOf(a.id.toString()));db.update("tasks",ContentValues().apply{put("position",a.position)},"id=?",arrayOf(b.id.toString()));db.setTransactionSuccessful()}finally{db.endTransaction()}
    }

    fun complete(id:Long, done:Boolean) {
        val t=all().firstOrNull{it.id==id}?:return
        require(!done || !Dependencies.blocked(all(),t.id)){"Prerequisite is incomplete"}
        val anchor=if(t.reminder>0)t.reminder else if(t.hasRange())t.start else 0L
        if(done && t.repeat>0 && anchor>0) {
            val cal=java.util.Calendar.getInstance().apply{timeInMillis=anchor}
            val now=System.currentTimeMillis()
            do { cal.add(java.util.Calendar.DAY_OF_YEAR,t.repeat) } while(cal.timeInMillis<=now)
            val shift=cal.timeInMillis-anchor
            writableDatabase.update("tasks",ContentValues().apply{put("done",0);if(t.reminder>0)put("reminder",t.reminder+shift);if(t.hasRange()){put("start_at",t.start+shift);put("end_at",t.end+shift)}},"id=?",arrayOf(id.toString()))
        } else flag(id,"done",done)
    }
    /** v0.11: a repeating appointment whose day is over moves to its next date. Returns the ids that moved. */
    fun rollAppointments(now:Long=System.currentTimeMillis()):List<Long> {
        val moved=ArrayList<Long>()
        val today=Clock.startOf(Clock.dayOf(now))
        for(t in all()){
            if(!t.isAppointment()||t.repeat<=0||!t.hasRange()||t.end>today)continue
            val cal=java.util.Calendar.getInstance().apply{timeInMillis=t.start}
            var shift:Long
            do {
                if(t.repeat==365)cal.add(java.util.Calendar.YEAR,1) else cal.add(java.util.Calendar.DAY_OF_YEAR,t.repeat)
                shift=cal.timeInMillis-t.start
            } while(t.end+shift<=today)
            writableDatabase.update("tasks",ContentValues().apply{put("start_at",t.start+shift);put("end_at",t.end+shift);if(t.reminder>0)put("reminder",t.reminder+shift)},"id=?",arrayOf(t.id.toString()))
            moved.add(t.id)
        }
        return moved
    }
    fun restoreCompletion(t:Task) {
        writableDatabase.update("tasks",ContentValues().apply{put("done",if(t.done)1 else 0);put("reminder",t.reminder);put("start_at",t.start);put("end_at",t.end)},"id=?",arrayOf(t.id.toString()))
    }
    /** Moves or resizes the time range. A reminder tied to the old start (at it, or up to a day before) moves with it. */
    fun setRange(id:Long,start:Long,end:Long,reminder:Long?=null) {
        val t=all().firstOrNull{it.id==id}?:return
        val ok=start>0&&end>start
        val v=ContentValues().apply{put("start_at",if(ok)start else 0L);put("end_at",if(ok)end else 0L)}
        if(reminder!=null) v.put("reminder",reminder)
        else if(ok&&t.hasRange()&&t.reminder>0&&t.start-t.reminder in 0L..86400000L) v.put("reminder",t.reminder+(start-t.start))
        writableDatabase.update("tasks",v,"id=?",arrayOf(id.toString()))
    }
    fun setWhy(id:Long,why:String,scene:String) {
        writableDatabase.update("tasks",ContentValues().apply{put("why",why.take(200));put("scene",scene.take(200))},"id=?",arrayOf(id.toString()))
    }
    fun setPrerequisite(id:Long, prerequisite:Long) {
        require(Dependencies.canLink(all(),id,prerequisite)){"Invalid prerequisite"}
        writableDatabase.update("tasks",ContentValues().apply{put("prerequisite",prerequisite)},"id=?",arrayOf(id.toString()))
    }
    fun reorder(parent:Long,ids:List<Long>) {
        val db=writableDatabase;db.beginTransaction()
        try{val existing=all().filter{it.parent==parent}.map{it.id}.toSet();require(ids.size==existing.size && ids.toSet()==existing)
            ids.forEachIndexed{i,id->db.update("tasks",ContentValues().apply{put("position",i)},"id=?",arrayOf(id.toString()))};db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
    fun importTasks(raw:String, keepExternalParent:Boolean=false):List<Long> {
        val doc=org.json.JSONObject(raw);require(doc.getInt("schema")==1)
        val a=doc.getJSONArray("tasks");require(a.length()<=5000)
        val input=(0 until a.length()).map{a.getJSONObject(it)}
        require(input.all{it.getLong("id")>0 && it.getString("title").isNotBlank()})
        require(input.map{it.getLong("id")}.toSet().size==input.size)
        val db=writableDatabase;val ids=mutableMapOf<Long,Long>();val original=input.map{it.getLong("id")}.toSet()
        val existing=all().map{it.id}.toSet()
        val pending=input.sortedBy{it.optInt("position")}.toMutableList()
        db.beginTransaction()
        try {
            while(pending.isNotEmpty()){
                val before=pending.size;val iter=pending.iterator()
                while(iter.hasNext()){
                    val o=iter.next();val old=o.optLong("parent");if(old in original && old !in ids)continue
                    val parent=ids[old]?:if(keepExternalParent && old in existing)old else 0L
                    val id=save(null,parent,o.getString("title").take(1000),o.optString("detail").take(20000),o.optLong("reminder").coerceIn(0L,4102444800000L),o.optInt("priority",2).coerceIn(0,4),o.optString("category","อื่นๆ").take(80),o.optBoolean("focusLock"),o.optInt("repeat").takeIf{it==1||it==7||it==365}?:0,o.optInt("advance").coerceIn(0,1440),o.optLong("start").coerceIn(0L,4102444800000L),o.optLong("end").coerceIn(0L,4102444800000L),o.optString("why").take(200),o.optString("scene").take(200),o.optInt("kind").coerceIn(0,2),o.optBoolean("allDay"))
                    flag(id,"done",o.optBoolean("done"));flag(id,"collapsed",o.optBoolean("collapsed"));ids[o.getLong("id")]=id;iter.remove()
                }
                require(pending.size<before){"Invalid task cycle"}
            }
            for(o in input){
                val old=o.optLong("prerequisite")
                if(old==0L)continue
                val target=ids[old]?:if(keepExternalParent && old in existing)old else error("Missing prerequisite in backup")
                setPrerequisite(ids.getValue(o.getLong("id")),target)
            }
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
        return ids.values.toList()
    }
}
