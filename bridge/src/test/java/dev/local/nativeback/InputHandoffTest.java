package dev.local.nativeback;

import org.junit.Test;
import static org.junit.Assert.*;

public final class InputHandoffTest {
    @Test public void onlyUnconsumedPointsOfOneGestureCanBeReplaced() {
        Object area=new Object();
        InputHandoff.Move<Integer> move=new InputHandoff.Move<>(area,500L,12);
        assertNull(move.replace(new Object(),500L,33));
        assertNull(move.replace(area,501L,34));
        for (int i=13;i<1048;i++) assertEquals(Integer.valueOf(i-1),move.replace(area,500L,i));
        assertEquals(Integer.valueOf(1047),move.take());
        assertNull(move.replace(area,500L,1100));
        assertNull(move.take());
    }
    @Test public void smoothInputDoesNotCoalesce() {
        InputHandoff q=new InputHandoff();
        for(int i=0;i<3;i++){
            assertFalse(q.behind());
            assertTrue(q.reserve());
        }
        assertTrue(q.behind());
        q.release();
        assertFalse(q.behind());
    }
    @Test public void overloadIsBoundedAndCannotClaimAfterTheCancel() {
        InputHandoff queue=new InputHandoff();
        for (int iteration=1; iteration<=100; iteration++) {
            InputHandoff.Contact contact=queue.down(iteration);
            assertTrue(queue.canClaim(contact));
            for(int i=0;i<InputHandoff.LIMIT;i++)assertTrue(queue.reserve());
            for(int k=0;k<400;k++)assertFalse(queue.reserve());
            assertTrue(queue.reset());
            assertFalse(queue.reset());
            assertTrue(queue.dropping());
            assertFalse(queue.canClaim(contact));
            for(int i=0;i<InputHandoff.LIMIT;i++){
                queue.release();
                assertFalse(queue.reserve());
            }
            queue.resume();
            assertFalse(queue.canClaim(contact));
            assertFalse(queue.dropping());
        }
        assertEquals("inputQueue=0,"+InputHandoff.LIMIT+",100",queue.report());
    }

    @Test public void oldSwipesCannotPilferAnotherFingersSequence() {
        InputHandoff queue=new InputHandoff();
        assertFalse(queue.canClaim(null));
        var old=queue.down(461);
        assertTrue(queue.canClaim(old));
        var current=queue.down(548);
        assertFalse(queue.canClaim(old));
        assertTrue(queue.canClaim(current));
        queue.reset();
        assertFalse(queue.canClaim(current));
        queue.resume();
        assertFalse(queue.canClaim(current));
        assertTrue(queue.canClaim(queue.down(839)));
    }

    @Test public void onlyARealReleaseOrReplacementEndsTheContact() {
        InputHandoff queue=new InputHandoff();
        var first=queue.down(700);
        for(int i=0;i<50000;i++)assertTrue(queue.canClaim(first));
        var second=queue.down(700); // even equal timestamps are distinct
        assertFalse(queue.canClaim(first));
        queue.finish(first);
        assertTrue(queue.canClaim(second));
        queue.finish(second);
        assertFalse(queue.canClaim(second));
        assertFalse(queue.canClaim(queue.down(0)));
    }
}
