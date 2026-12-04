package th.ogay.tasora;
public final class Task {
    public final long id, parent, reminder;
    public final String title, detail;
    public final boolean done, collapsed;
    public final int position, priority, repeat, advance;
    public final String category;
    public final boolean focusLock;
    public Task(long id, long parent, String title, String detail, boolean done, boolean collapsed, long reminder, int position, int priority, String category, boolean focusLock, int repeat, int advance) {
        this.id=id; this.parent=parent; this.title=title; this.detail=detail; this.done=done; this.collapsed=collapsed; this.reminder=reminder; this.position=position; this.priority=priority; this.category=category; this.focusLock=focusLock; this.repeat=repeat; this.advance=advance;
    }
}