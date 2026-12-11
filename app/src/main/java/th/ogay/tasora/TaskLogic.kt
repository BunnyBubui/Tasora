package th.ogay.tasora

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Stages for the task page. A direct subtask with no prerequisite among its siblings is stage 1;
 * one that waits for a stage-n sibling is stage n+1. It uses the existing "งานที่ต้องเสร็จก่อน" link only.
 */
object FlowPlan {
    const val DONE = 0
    const val ACTIVE = 1
    const val LOCKED = 2

    class Stage(@JvmField val number: Int, @JvmField val tasks: List<Task>, @JvmField val state: Int)

    @JvmStatic
    fun children(all: List<Task>, parent: Long): List<Task> =
        all.filter { it.parent == parent }.sortedWith(compareBy<Task>({ it.position }, { it.id }))

    @JvmStatic
    fun descendants(all: List<Task>, id: Long): List<Task> {
        val byParent = all.groupBy { it.parent }
        val out = ArrayList<Task>()
        val seen = HashSet<Long>()
        fun walk(p: Long) {
            byParent[p].orEmpty().sortedWith(compareBy<Task>({ it.position }, { it.id })).forEach {
                if (seen.add(it.id)) {
                    out.add(it)
                    walk(it.id)
                }
            }
        }
        walk(id)
        return out
    }

    @JvmStatic
    fun stageOf(siblings: Map<Long, Task>, task: Task): Int {
        var n = 1
        var p = task.prerequisite
        val seen = HashSet<Long>()
        seen.add(task.id)
        while (p != 0L && seen.add(p)) {
            val t = siblings[p] ?: break
            n++
            p = t.prerequisite
        }
        return n
    }

    @JvmStatic
    fun stages(all: List<Task>, parent: Long): List<Stage> {
        val kids = children(all, parent)
        if (kids.isEmpty()) return emptyList()
        val byId = kids.associateBy { it.id }
        val blocked = Dependencies.blockedIds(all)
        val grouped = kids.groupBy { stageOf(byId, it) }
        return grouped.keys.sorted().map { n ->
            val list = grouped.getValue(n)
            val state = when {
                list.all { it.done } -> DONE
                list.any { !it.done && it.id !in blocked } -> ACTIVE
                else -> LOCKED
            }
            Stage(n, list, state)
        }
    }

    /** What to tell the person when a task cannot be ticked yet. */
    @JvmStatic
    fun blockedMessage(all: List<Task>, task: Task): String {
        val w = waitingOn(all, task)
        return if (w != null) "ต้องทำ \"" + w.title + "\" ให้เสร็จก่อน" else "ทำงานก่อนหน้าให้เสร็จก่อน"
    }

    /** The first unfinished task in this task's prerequisite chain, for "รอ …". */
    @JvmStatic
    fun waitingOn(all: List<Task>, task: Task): Task? {
        val byId = all.associateBy { it.id }
        var p = task.prerequisite
        val seen = HashSet<Long>()
        var last: Task? = null
        while (p != 0L && seen.add(p)) {
            val t = byId[p] ?: return last
            if (!t.done || t.repeat > 0) return t
            last = t
            p = t.prerequisite
        }
        return null
    }
}

/** Checks and writes shared by the home screen and the task page. */
object TaskSaving {
    fun problem(tasks: List<Task>, task: Task?, v: TaskSheet.Values, guard: Protect = Protect()): String? {
        if (task != null && v.repeat > 0 && tasks.any { it.prerequisite == task.id }) return "งานที่เป็นเงื่อนไขของงานอื่นไม่สามารถทำซ้ำได้"
        if (v.repeat > 0 && v.reminder == 0L && v.start == 0L) return "งานทำซ้ำต้องกำหนดเวลา"
        if (v.kind == Task.APPOINTMENT && v.start == 0L) return "นัดต้องมีวันและเวลา"
        if (v.kind == Task.DEADLINE && v.reminder == 0L) return "เดตไลน์ต้องมีวันครบกำหนด"
        if (v.kind == Task.APPOINTMENT && task != null && tasks.any { it.parent == task.id }) return "งานที่มีงานย่อยเปลี่ยนเป็นนัดไม่ได้"
        if (v.kind == Task.APPOINTMENT && task != null && tasks.any { it.prerequisite == task.id }) return "งานที่เป็นเงื่อนไขของงานอื่นเปลี่ยนเป็นนัดไม่ได้"
        if (v.start > 0 && v.end < v.start + 15 * 60000L) return "เวลาสิ้นสุดต้องอยู่หลังเวลาเริ่มอย่างน้อย 15 นาที"
        // v0.12: sleep is a hard block for new or moved ranges. A range saved before sleep was set may stay as it is.
        if (v.kind == Task.TASK && v.start > 0 && (task == null || task.start != v.start || task.end != v.end)) {
            val m = guard.clash(Clock.dayOf(v.start), Clock.minuteOf(v.start), Clock.endMinute(v.start, v.end))
            if (m > 0) return Protect.refusal(m)
        }
        return null
    }

    fun askNotifications(a: Activity, v: TaskSheet.Values) {
        if (v.reminder > System.currentTimeMillis() && Build.VERSION.SDK_INT >= 33 &&
            a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) a.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    /** Runs on the worker thread. */
    fun write(c: Context, store: TaskStore, task: Task?, parent: Long, v: TaskSheet.Values): Long {
        val id = store.save(task?.id, parent, v.title, v.detail, v.reminder, v.priority, v.category, v.lock, v.repeat, v.advance, v.start, v.end, v.why, v.scene, v.kind, v.allDay)
        store.all().firstOrNull { it.id == id }?.let { Reminder.schedule(c, it) }
        return id
    }

    fun categories(tasks: List<Task>): List<String> = (TaskExtras.categories.toList() + tasks.map { it.category }).filter { it.isNotBlank() }.distinct()
}

/** The numbers, the bar and the sentence on the "ภาพรวมงาน" card. Only plain tasks count: deadlines and appointments have their own strips above it. */
object Overview {
    fun work(tasks: List<Task>): List<Task> = tasks.filter { it.kind == Task.TASK }
}
