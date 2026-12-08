package th.ogay.tasora
import org.json.JSONArray
import org.json.JSONObject
object TaskExtras {
    val categories=arrayOf("ประชุม","งาน","นัดหมาย","โปรเจกต์","เรียน","กิจวัตร","อื่นๆ")
    fun export(tasks:List<Task>,goal:JSONObject?=null):String {
        val a=JSONArray()
        tasks.forEach{t->a.put(JSONObject().put("id",t.id).put("parent",t.parent).put("title",t.title).put("detail",t.detail).put("done",t.done).put("collapsed",t.collapsed).put("reminder",t.reminder).put("position",t.position).put("priority",t.priority).put("category",t.category).put("focusLock",t.focusLock).put("repeat",t.repeat).put("advance",t.advance).put("prerequisite",t.prerequisite).put("start",t.start).put("end",t.end).put("why",t.why).put("scene",t.scene))}
        val doc=JSONObject().put("schema",1).put("tasks",a)
        goal?.let{doc.put("goal",it)}
        return doc.toString(2)
    }
}
