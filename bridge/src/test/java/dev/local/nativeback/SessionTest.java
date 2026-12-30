package dev.local.nativeback;

import org.junit.Test;
import static org.junit.Assert.*;

public final class SessionTest {
    private static Session gesture() {return new Session(7,0,2,3,900);}
    @Test public void windowsAndEdges() {
        for(int type: new int[]{2,3}) for(int edge=0;edge<2;edge++)
            assertTrue(Session.valid(type,edge,15,1250));
    }
    @Test public void bypassCallbacksHomeAndSplit() {
        for(int type: new int[]{-1,0,1,4,5,6,7,8})
            assertFalse(Session.valid(type,0,8,900));
    }
    @Test public void rejectBadData() {
        assertFalse(Session.valid(3,2,8,910));
        assertFalse(Session.valid(2,0,Float.NaN,5));
        assertFalse(Session.valid(2,0,1,Float.POSITIVE_INFINITY));
    }
    @Test public void reversal() {
        Session s=gesture();
        assertTrue(s.receive(7,Session.MOVE,316,897));
        assertTrue(s.receive(7,Session.MOVE,81,900));
        assertEquals(81,s.x,0.1);
        assertEquals(2,s.moves);
        assertTrue(s.receive(7,Session.CANCEL,0,0));
        assertFalse(s.receive(7,Session.COMMIT,0,0));
    }
    @Test public void fastCommit() {
        Session s=gesture();
        assertTrue(s.receive(7,Session.COMMIT,0,0));
        assertFalse(s.receive(7,Session.COMMIT,0,0));
        assertFalse(s.receive(7,Session.MOVE,33,444));
    }
    @Test public void oldGestureIgnored() {
        Session s=gesture();
        assertFalse(s.receive(6,Session.CANCEL,0,0));
        assertFalse(s.receive(8,Session.MOVE,90,100));
        assertEquals(0,s.terminal);
        assertTrue(s.receive(7,Session.COMMIT,0,0));
    }
    @Test public void probeModeAcceptsOnlyKnownPages() {
        String pkg="dev.local.backprobe";
        assertTrue(Session.matchesProbe(2,pkg,pkg+".Detail"));
        assertTrue(Session.matchesProbe(3,pkg,pkg+".Task"));
        assertFalse(Session.matchesProbe(2,pkg,pkg+".Task"));
        assertFalse(Session.matchesProbe(3,pkg,pkg+".Detail"));
        assertFalse(Session.matchesProbe(2,"other",pkg+".Detail"));
        assertFalse(Session.matchesProbe(2,pkg,pkg+".Demo"));
        assertFalse(Session.matchesProbe(4,pkg,pkg+".Observer"));
        assertFalse(Session.matchesProbe(2,null,null));
    }
    @Test public void protectOnlyKnownStub() {
        String bg="com.android.wm.shell.back.BackAnimationBackground";
        StackTraceElement stub=new StackTraceElement(bg,"resetStatusBarCustomization",null,1);
        StackTraceElement other=new StackTraceElement(bg,"ensureBackground",null,1);
        NullPointerException error=new NullPointerException();
        error.setStackTrace(new StackTraceElement[]{stub,other});
        assertTrue(Session.fromResetStub(error));
        error.setStackTrace(new StackTraceElement[]{other,stub});
        assertFalse(Session.fromResetStub(error));
        error.setStackTrace(new StackTraceElement[0]);
        assertFalse(Session.fromResetStub(error));
    }
}
