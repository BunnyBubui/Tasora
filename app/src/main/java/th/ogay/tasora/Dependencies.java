package th.ogay.tasora;
import java.util.*;
/** A single optional prerequisite per task. No cycles, missing IDs or recurring prerequisites. */
public final class Dependencies {
    private Dependencies(){}
    public static boolean canLink(List<Task> tasks,long id,long target){
        Map<Long,Task> byId=index(tasks);
        if(!byId.containsKey(id))return false;
        if(target==0)return true;
        Set<Long> seen=new HashSet<>();
        long current=target;
        while(current!=0){
            if(current==id||!seen.add(current))return false;
            Task t=byId.get(current);
            if(t==null||t.repeat>0)return false;
            current=t.prerequisite;
        }
        return true;
    }
    public static boolean blocked(List<Task> tasks,long id){
        return blocked(index(tasks),id);
    }
    private static boolean blocked(Map<Long,Task> byId,long id){
        Task task=byId.get(id);
        if(task==null)return true;
        Set<Long> seen=new HashSet<>();seen.add(id);
        long current=task.prerequisite;
        while(current!=0){
            if(!seen.add(current))return true;
            Task t=byId.get(current);
            if(t==null||!t.done||t.repeat>0)return true;
            current=t.prerequisite;
        }
        return false;
    }
    public static Set<Long> blockedIds(List<Task> tasks){
        Map<Long,Task> byId=index(tasks);Set<Long> out=new HashSet<>();
        for(Task t:tasks)if(blocked(byId,t.id))out.add(t.id);
        return out;
    }
    private static Map<Long,Task> index(List<Task> tasks){
        Map<Long,Task> out=new HashMap<>();for(Task t:tasks)out.put(t.id,t);return out;
    }
}
