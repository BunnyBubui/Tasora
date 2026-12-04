package th.ogay.tasora;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class DependenciesTest {
    private Task t(long id,long prerequisite,boolean done,int repeat){
        return new Task(id,0,"Task","",done,false,0,0,2,"Work",false,repeat,0,prerequisite);
    }
    @Test public void blocksUntilAllPrerequisitesDone(){
        assertTrue(Dependencies.blocked(Arrays.asList(t(1,0,false,0),t(2,1,true,0),t(3,2,false,0)),3));
        assertFalse(Dependencies.blocked(Arrays.asList(t(1,0,true,0),t(2,1,true,0),t(3,2,false,0)),3));
    }
    @Test public void rejectsCyclesAndRecurringTargets(){
        List<Task> tasks=Arrays.asList(t(1,0,false,0),t(2,1,false,0),t(3,0,false,1));
        assertFalse(Dependencies.canLink(tasks,1,2));
        assertFalse(Dependencies.canLink(tasks,1,1));
        assertFalse(Dependencies.canLink(tasks,1,3));
        assertFalse(Dependencies.canLink(tasks,1,99));
        assertTrue(Dependencies.canLink(tasks,2,0));
    }
    @Test public void failsClosedForMissingOrCyclicLink(){
        assertTrue(Dependencies.blocked(Arrays.asList(t(1,2,false,0)),1));
        assertTrue(Dependencies.blocked(Arrays.asList(t(1,2,true,0),t(2,1,true,0)),1));
    }
}
