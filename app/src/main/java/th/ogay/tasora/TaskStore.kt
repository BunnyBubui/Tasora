package th.ogay.tasora
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class TaskStore(context: Context): SQLiteOpenHelper(context.applicationContext,"tasora.db",null,1) {
    override fun onCreate(db:SQLiteDatabase) {
        db.execSQL("CREATE TABLE tasks(id INTEGER PRIMARY KEY AUTOINCREMENT,parent INTEGER NOT NULL DEFAULT 0,title TEXT NOT NULL,detail TEXT NOT NULL DEFAULT '',done INTEGER NOT NULL DEFAULT 0,collapsed INTEGER NOT NULL DEFAULT 0,reminder INTEGER NOT NULL DEFAULT 0,position INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE INDEX task_parent_position ON tasks(parent,position)")
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int) = Unit
    fun all():List<Task> = readableDatabase.rawQuery("SELECT id,parent,title,detail,done,collapsed,reminder,position FROM tasks ORDER BY parent,position,id",null).use { c ->
        buildList { while(c.moveToNext()) add(Task(c.getLong(0),c.getLong(1),c.getString(2),c.getString(3),c.getInt(4)!=0,c.getInt(5)!=0,c.getLong(6),c.getInt(7))) }
    }
    fun save(id:Long?, parent:Long,title:String,detail:String,reminder:Long):Long {
        val v=ContentValues().apply { put("title",title);put("detail",detail);put("reminder",reminder) }
        if(id!=null){ writableDatabase.update("tasks",v,"id=?",arrayOf(id.toString()));return id }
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
    fun delete(ids:Set<Long>) { val db=writableDatabase;db.beginTransaction();try{ids.forEach{db.delete("tasks","id=?",arrayOf(it.toString()))};db.setTransactionSuccessful()}finally{db.endTransaction()} }
    fun move(id:Long,parent:Long) { require(parent !in descendants(id));writableDatabase.update("tasks",ContentValues().apply{put("parent",parent);put("position",nextPosition(parent))},"id=?",arrayOf(id.toString())) }
    fun swap(a:Task,b:Task) {
        if(a.parent!=b.parent)return
        val db=writableDatabase;db.beginTransaction()
        try{db.update("tasks",ContentValues().apply{put("position",b.position)},"id=?",arrayOf(a.id.toString()));db.update("tasks",ContentValues().apply{put("position",a.position)},"id=?",arrayOf(b.id.toString()));db.setTransactionSuccessful()}finally{db.endTransaction()}
    }
}