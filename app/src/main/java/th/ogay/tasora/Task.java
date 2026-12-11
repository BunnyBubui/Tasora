package th.ogay.tasora;
public final class Task {
    public final long id, parent, reminder, prerequisite;
    public final String title, detail;
    public final boolean done, collapsed;
    public final int position, priority, repeat, advance;
    public final String category;
    public final boolean focusLock;
    /** v0.9: the time range to work on it, epoch millis on one day. 0 when not set. */
    public final long start, end;
    /** v0.10: why it matters for the big goal, and what will be in front of you when it is done. */
    public final String why, scene;
    /** v0.11: 0 is a task to do and tick; 1 is an appointment, which you only have to be at.
     *  v0.15: 2 is a deadline: ticked like a task, due at [reminder], with the chosen alerts as bits in [advance]. */
    public final int kind;
    /** v0.11: an all-day appointment, stored as 00:00 to the next 00:00. v0.15: an all-day deadline, due at 23:59 of its day. */
    public final boolean allDay;
    public static final int TASK = 0, APPOINTMENT = 1, DEADLINE = 2;
    public Task(long id, long parent, String title, String detail, boolean done, boolean collapsed, long reminder, int position, int priority, String category, boolean focusLock, int repeat, int advance) {
        this(id,parent,title,detail,done,collapsed,reminder,position,priority,category,focusLock,repeat,advance,0L);
    }
    public Task(long id, long parent, String title, String detail, boolean done, boolean collapsed, long reminder, int position, int priority, String category, boolean focusLock, int repeat, int advance, long prerequisite) {
        this(id,parent,title,detail,done,collapsed,reminder,position,priority,category,focusLock,repeat,advance,prerequisite,0L,0L,"","");
    }
    public Task(long id, long parent, String title, String detail, boolean done, boolean collapsed, long reminder, int position, int priority, String category, boolean focusLock, int repeat, int advance, long prerequisite, long start, long end, String why, String scene) {
        this(id,parent,title,detail,done,collapsed,reminder,position,priority,category,focusLock,repeat,advance,prerequisite,start,end,why,scene,TASK,false);
    }
    public Task(long id, long parent, String title, String detail, boolean done, boolean collapsed, long reminder, int position, int priority, String category, boolean focusLock, int repeat, int advance, long prerequisite, long start, long end, String why, String scene, int kind, boolean allDay) {
        this.kind=kind; this.allDay=allDay;
        this.prerequisite=prerequisite;
        this.id=id; this.parent=parent; this.title=title; this.detail=detail; this.done=done; this.collapsed=collapsed; this.reminder=reminder; this.position=position; this.priority=priority; this.category=category; this.focusLock=focusLock; this.repeat=repeat; this.advance=advance;
        this.start=start; this.end=end; this.why=why==null?"":why; this.scene=scene==null?"":scene;
    }
    public boolean hasRange() { return start > 0 && end > start; }
    public boolean isAppointment() { return kind == APPOINTMENT; }
    public boolean isDeadline() { return kind == DEADLINE; }
    /** v0.15: when a deadline is due. An all-day deadline is due at 23:59 of its day. */
    public long dueAt() {
        if (!allDay || reminder <= 0) return reminder;
        java.time.ZoneId z = java.time.ZoneId.systemDefault();
        return java.time.Instant.ofEpochMilli(reminder).atZone(z).toLocalDate().atTime(23, 59).atZone(z).toInstant().toEpochMilli();
    }
}
