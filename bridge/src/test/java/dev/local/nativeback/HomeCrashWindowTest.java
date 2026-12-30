package dev.local.nativeback;
import static org.junit.Assert.*;
import org.junit.Test;

public class HomeCrashWindowTest {
    private final String home="com.miui.home";
    @Test public void twiceAfterInstall() {
        HomeCrashWindow log=new HomeCrashWindow(1000,100000);
        assertFalse(log.add(home,0,4,99990,true));
        assertFalse(log.add(home+":worker",0,6,90000,false));
        assertFalse(log.add(home,999,8,87000,true));
        assertTrue(log.add(home,0,9,40000,true));
        assertFalse(log.add(home,0,10,40000,true));
    }
    @Test public void duplicateAndExpiredAreNotEvidence() {
        HomeCrashWindow log=new HomeCrashWindow(0,100000);
        assertFalse(log.add(home,0,4,99990,true));
        assertFalse(log.add(home,0,4,99989,true));
        assertFalse(log.add(home,0,5,39999,true));
    }
    @Test public void normalExitBreaksChain() {
        HomeCrashWindow log=new HomeCrashWindow(0,100000);
        assertFalse(log.add(home,0,4,99990,true));
        assertFalse(log.add(home,0,5,99900,false));
        assertFalse(log.add(home,0,6,99001,true));
    }
    @Test public void reenableAndClockChanges() {
        HomeCrashWindow log=new HomeCrashWindow(99500,100000);
        assertFalse(log.add(home,0,4,99990,true));
        assertFalse(log.add(home,0,6,99001,true));
        HomeCrashWindow future=new HomeCrashWindow(99500,100000);
        assertFalse(future.add(home,0,4,100040,true));
        assertFalse(future.add(home,0,6,99980,true));
    }
}
