package th.ogay.tasora;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
public class FlowPlanTest {
    private Task t(long id,long parent,int position,boolean done,long pre){
        return new Task(id,parent,"T"+id,"",done,false,0,position,2,"งาน",false,0,0,pre);
    }
    // Same example as the design: 11,12 free; 13,14 wait for 11; 15 waits for 13; 16 waits for 15.
    private List<Task> sample(boolean slidesDone){
        return Arrays.asList(t(1,0,0,false,0),
            t(11,1,0,true,0),t(12,1,1,true,0),t(13,1,2,true,11),t(14,1,3,false,11),
            t(15,1,4,slidesDone,13),t(16,1,5,false,15),t(141,14,0,true,0));
    }
    @Test public void stagesFollowPrerequisites(){
        List<FlowPlan.Stage> s=FlowPlan.stages(sample(false),1);
        assertEquals(4,s.size());
        assertEquals(2,s.get(0).tasks.size());
        assertEquals(FlowPlan.DONE,s.get(0).state);
        assertEquals(FlowPlan.ACTIVE,s.get(1).state);
        assertEquals(FlowPlan.ACTIVE,s.get(2).state);
        assertEquals(FlowPlan.LOCKED,s.get(3).state);
        assertEquals(16L,s.get(3).tasks.get(0).id);
    }
    @Test public void finishingUnlocksNextStage(){
        List<FlowPlan.Stage> s=FlowPlan.stages(sample(true),1);
        assertEquals(FlowPlan.DONE,s.get(2).state);
        assertEquals(FlowPlan.ACTIVE,s.get(3).state);
    }
    @Test public void waitingNamesFirstUnfinished(){
        List<Task> all=sample(false);
        Task last=all.get(6);
        assertEquals(15L,FlowPlan.waitingOn(all,last).id);
    }
    @Test public void blockedMessageNamesTheTaskToFinishFirst(){
        List<Task> all=sample(false);
        assertEquals("ต้องทำ \"T15\" ให้เสร็จก่อน",FlowPlan.blockedMessage(all,all.get(6)));
    }
    @Test public void descendantsCoverEveryLevelOnce(){
        List<Task> all=sample(false);
        List<Long> ids=new ArrayList<>();
        for(Task d:FlowPlan.descendants(all,1)) ids.add(d.id);
        assertEquals(7,ids.size());
        assertTrue(ids.contains(141L));
        assertFalse(ids.contains(1L));
    }
    @Test public void prerequisiteOutsideSiblingsStaysStageOne(){
        List<Task> all=Arrays.asList(t(1,0,0,false,0),t(2,0,1,false,0),t(21,2,0,false,1));
        List<FlowPlan.Stage> s=FlowPlan.stages(all,2);
        assertEquals(1,s.size());
        assertEquals(FlowPlan.LOCKED,s.get(0).state);
    }
    @Test public void descendantsIncludeEveryLevel(){
        assertEquals(7,FlowPlan.descendants(sample(false),1).size());
    }
}
