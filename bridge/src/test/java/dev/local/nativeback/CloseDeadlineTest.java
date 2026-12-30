package dev.local.nativeback;

import static org.junit.Assert.*;
import org.junit.Test;

public class CloseDeadlineTest {
    @Test public void launcherMayFinishLaterThanTheOldGuard() {
        CloseDeadline flight=new CloseDeadline(6000,2000);
        assertTrue(flight.remaining(6000+96+1125)>0);
        assertTrue(flight.remaining(6000+1800)>0);
        assertEquals(0,flight.remaining(6000+1950));
    }
    @Test public void noArtificialDelayOnKnownIconOrLateReply(){
        assertEquals(0,CloseDeadline.dispatchLead(700,700,true));
        assertEquals(0,CloseDeadline.dispatchLead(700,783,false));
        assertEquals(0,CloseDeadline.dispatchLead(0,724,false));
        assertEquals(0,CloseDeadline.dispatchLead(700,675,false));
        assertEquals(30,CloseDeadline.dispatchLead(700,712,false));
        assertEquals(42,CloseDeadline.dispatchLead(700,700,false));
    }
    @Test public void naturalLeadTimeCountsWorkAlreadyDone(){
        assertEquals(104,CloseDeadline.remainingLead(3010,3010));
        assertEquals(8,CloseDeadline.remainingLead(3010,3106));
        assertEquals(0,CloseDeadline.remainingLead(3010,3413));
        assertEquals(0,CloseDeadline.remainingLead(3010,1));
        assertEquals(0,CloseDeadline.remainingLead(0,1));
    }
    @Test public void timeoutsDoNotPoisonOtherGestures() {
        CloseDeadline old=new CloseDeadline(0,2000);
        CloseDeadline next=new CloseDeadline(2030,2000);
        assertEquals(0,old.remaining(2150));
        assertEquals(1700,next.remaining(2150));
        assertEquals(0,new CloseDeadline(2030,10).remaining(2031));
        assertEquals(0,new CloseDeadline(2030,900).remaining(2030+900));
    }
}
