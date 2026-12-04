package th.ogay.tasora;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
public class TaskTreeTest {
    private Task task(long id,long parent,int position,int priority,boolean done,boolean collapsed,long reminder){
        return new Task(id,parent,"Task "+id,"",done,collapsed,reminder,position,priority,"งาน",false,0,0);
    }
    @Test public void treeKeepsNestedOrder(){
        List<Task> tasks=Arrays.asList(task(1,0,0,3,false,false,0),task(2,1,0,1,false,false,0),task(3,0,1,0,false,false,0));
        List<TaskTree.Row> rows=TaskTree.flatten(tasks,0);
        assertEquals(3,rows.size());assertEquals(1L,rows.get(0).task.id);assertEquals(2L,rows.get(1).task.id);assertEquals(3L,rows.get(2).task.id);
    }
    @Test public void priorityOrdersSiblingsNotChildren(){
        List<Task> tasks=Arrays.asList(task(1,0,0,3,false,false,0),task(2,1,0,0,false,false,0),task(3,0,1,1,false,false,0));
        List<TaskTree.Row> rows=TaskTree.flatten(tasks,0,true);
        assertEquals(3L,rows.get(0).task.id);assertEquals(1L,rows.get(1).task.id);assertEquals(2L,rows.get(2).task.id);
    }
    @Test public void collapsedHidesDescendants(){
        List<Task> tasks=Arrays.asList(task(1,0,0,3,false,true,0),task(2,1,0,0,false,false,0));
        assertEquals(1,TaskTree.flatten(tasks,0).size());
    }
    @Test public void overdueExcludesCompletedAndUndated(){
        List<Task> tasks=Arrays.asList(task(1,0,0,3,false,false,1),task(2,0,1,1,true,false,1),task(3,0,2,2,false,false,0));
        List<TaskTree.Row> rows=TaskTree.flatten(tasks,3,true);
        assertEquals(1,rows.size());assertEquals(1L,rows.get(0).task.id);
    }
}