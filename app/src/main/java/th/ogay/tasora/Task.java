package th.ogay.tasora;
public final class Task {
    public final long id, parent, reminder;
    public final String title, detail;
    public final boolean done, collapsed;
    public final int position;
    public Task(long id, long parent, String title, String detail, boolean done, boolean collapsed, long reminder, int position) {
        this.id=id; this.parent=parent; this.title=title; this.detail=detail; this.done=done; this.collapsed=collapsed; this.reminder=reminder; this.position=position;
    }
}