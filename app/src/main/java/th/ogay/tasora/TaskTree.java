package th.ogay.tasora;
import java.util.*;
public final class TaskTree {
    public static final class Row {
        public final Task task;
        public final boolean[] lines;
        public final boolean last, hasChildren;
        Row(Task task, boolean[] lines, boolean last, boolean hasChildren) {
            this.task=task; this.lines=lines; this.last=last; this.hasChildren=hasChildren;
        }
    }
    public static List<Row> flatten(List<Task> tasks, int filter) {
        Map<Long,List<Task>> groups=new HashMap<>();
        for(Task t:tasks) groups.computeIfAbsent(t.parent,k->new ArrayList<>()).add(t);
        for(List<Task> children:groups.values()) children.sort(Comparator.comparingInt((Task t)->t.position).thenComparingLong(t->t.id));
        List<Row> rows=new ArrayList<>();
        if(filter==0) walk(groups,0,new boolean[0],rows);
        else {
            for(Task t:tasks) if(t.done==(filter==2)) rows.add(new Row(t,new boolean[0],true,false));
        }
        return rows;
    }
    private static void walk(Map<Long,List<Task>> groups,long parent,boolean[] lines,List<Row> rows) {
        List<Task> children=groups.get(parent);
        if(children==null)return;
        for(int i=0;i<children.size();i++) {
            Task t=children.get(i); boolean last=i==children.size()-1; boolean has=groups.containsKey(t.id);
            rows.add(new Row(t,lines,last,has));
            if(has&&!t.collapsed) {
                boolean[] next=Arrays.copyOf(lines,lines.length+1);
                next[lines.length]=parent!=0&&!last;
                walk(groups,t.id,next,rows);
            }
        }
    }
}