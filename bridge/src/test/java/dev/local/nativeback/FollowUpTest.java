package dev.local.nativeback;
import static org.junit.Assert.*;
import org.junit.Test;

public final class FollowUpTest {
    private static final long A=(1L<<32)+10,B=A+1;
    private FollowUp.Previous last(int type,boolean commit,long destination) {
        return new FollowUp.Previous(A,destination,1000,type,commit,new Object());
    }
    private FollowUp next() {return new FollowUp(last(2,true,A),1030);}
    @Test public void transitionsAreScopedToTheirOwnTask() {
        assertTrue(last(2,true,A).accepts(A,1010));
        assertFalse(last(2,true,A).accepts(B,1010));
        assertFalse(last(2,true,B).accepts(A,1010));
        assertFalse(last(1,true,A).accepts(A,1010));
        assertTrue(last(1,false,A).accepts(A,1010));
        assertFalse(last(4,true,A).accepts(A,1010));
        assertFalse(last(3,true,0).accepts(A,1030));
        assertFalse(last(3,true,(2L<<32)+11).accepts(A,1030));
        assertFalse(last(3,false,B).accepts(A,1030));
        assertFalse(last(2,false,A).accepts(A,999));
        assertFalse(last(2,true,A).accepts(A,1850));
    }
    @Test public void crossTaskRequiresTheRealDestination() {
        FollowUp.Previous previous=last(3,true,B);
        assertTrue(previous.accepts(A,1010));
        assertTrue(previous.accepts(B,1010));
        assertFalse(previous.accepts(B+1,1010));
        FollowUp s=new FollowUp(previous,1040);
        assertTrue(s.sample(1,2,true));
        assertFalse(s.take(A,1170));
        assertFalse(s.take(B,1171));
    }
    @Test public void latestNotPeakAndOnlyOneTransfer() {
        FollowUp s=next();
        assertTrue(s.sample(1165,500,false));
        assertTrue(s.sample(672,501,true));
        assertTrue(s.sample(1122,499,false));
        assertEquals(1165,s.firstX,0);
        assertEquals(500,s.firstY,0);
        assertEquals(1122,s.x,0);
        assertEquals(499,s.y,0);
        assertFalse(s.selected);
        assertTrue(s.take(A,1210));
        assertFalse(s.take(A,1211));
        assertFalse(s.sample(548,512,true));
        assertFalse(s.release(true));
    }
    @Test public void fastCommitAndEarlyCancel() {
        FollowUp s=next();
        assertTrue(s.sample(1165,500,true));
        assertTrue(s.release(true));
        assertFalse(s.release(true));
        assertFalse(s.sample(1022,50,false));
        assertTrue(s.take(A,1210));
        assertFalse(s.take(A,1211));
        s=next();
        assertTrue(s.sample(35,300,true));
        assertTrue(s.release(false));
        assertFalse(s.take(A,1160));
        assertFalse(s.release(true));
    }
    @Test public void forceQueueCannotEscapeTheOriginalTask(){
        var previous=FollowUp.Previous.waiting(A,1000);
        assertNull(previous.tracker);assertFalse(previous.committed);
        assertFalse(previous.accepts(B,1001));
        assertFalse(previous.accepts(A,999));assertFalse(previous.accepts(A,1850));
        FollowUp pending=new FollowUp(previous,1000);
        pending.sample(60,300,true);pending.release(true);
        assertTrue(pending.take(A,1100));assertFalse(pending.take(A,1101));
        FollowUp stale=new FollowUp(previous,1000);
        stale.sample(55,310,true);assertFalse(stale.take(B,1010));
    }
    @Test public void timeoutAndInvalidSamples() {
        FollowUp s=next();
        assertFalse(s.sample(1,Float.NaN,true));
        assertFalse(s.take(A,1070));
        assertTrue(s.sample(312,766,true));
        assertTrue(s.take(A,18000)); // still held, no wall-clock release
        FollowUp released=next();
        assertTrue(released.sample(322,700,true));
        assertTrue(released.release(true,18000));
        assertFalse(released.take(A,18000+FollowUp.MAX_AGE));
        FollowUp fresh=next();
        assertTrue(fresh.sample(322,700,true));
        assertTrue(fresh.release(true,18000));
        assertTrue(fresh.take(A,18001));
    }
    @Test public void preserveShortAndNonstandardAnimations() {
        assertEquals(90,FollowUp.duration(90,15));
        assertEquals(450,FollowUp.duration(450,368));
        assertEquals(900,FollowUp.duration(900,5));
        assertEquals(450,FollowUp.duration(450,-1));
        for(long total=160;total<=700;total++) for(long played=0;played<=total;played++) {
            long next=FollowUp.duration(total,played);
            assertTrue(next>0 && next<=total);
            if(next<total) {
                assertTrue(next>=total/4);
                assertTrue((double)next*(total-played)/total>=91);
            }
        }
    }
}
