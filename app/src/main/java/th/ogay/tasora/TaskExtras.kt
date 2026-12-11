package th.ogay.tasora
import org.json.JSONArray
import org.json.JSONObject
object TaskExtras {
    val categories=arrayOf("ประชุม","งาน","นัดหมาย","โปรเจกต์","เรียน","กิจวัตร","อื่นๆ")
    fun export(tasks:List<Task>,goal:JSONObject?=null,notes:List<Note> = emptyList(),protect:JSONObject?=null,coins:List<CoinRow> = emptyList(),rewards:List<Reward> = emptyList()):String {
        val a=JSONArray()
        tasks.forEach{t->a.put(JSONObject().put("id",t.id).put("parent",t.parent).put("title",t.title).put("detail",t.detail).put("done",t.done).put("collapsed",t.collapsed).put("reminder",t.reminder).put("position",t.position).put("priority",t.priority).put("category",t.category).put("focusLock",t.focusLock).put("repeat",t.repeat).put("advance",t.advance).put("prerequisite",t.prerequisite).put("start",t.start).put("end",t.end).put("why",t.why).put("scene",t.scene).put("kind",t.kind).put("allDay",t.allDay))}
        val doc=JSONObject().put("schema",1).put("tasks",a)
        goal?.let{doc.put("goal",it)}
        if(notes.isNotEmpty())doc.put("notes",JSONArray().apply{notes.forEach{n->put(JSONObject().put("title",n.title).put("scene",n.scene).put("text",n.text).put("category",n.category).put("repeat",n.repeat).put("at",n.at))}})
        protect?.let{doc.put("protect",it)}
        // v0.16: the jar travels with the backup, so reinstalling does not lose what was earned.
        if(coins.isNotEmpty())doc.put("coins",JSONArray().apply{coins.forEach{r->put(JSONObject().put("at",r.at).put("amount",r.amount).put("source",r.source))}})
        if(rewards.isNotEmpty())doc.put("rewards",JSONArray().apply{rewards.forEach{r->put(JSONObject().put("name",r.name).put("icon",r.icon).put("minutes",r.minutes).put("price",r.price))}})
        return doc.toString(2)
    }
}
