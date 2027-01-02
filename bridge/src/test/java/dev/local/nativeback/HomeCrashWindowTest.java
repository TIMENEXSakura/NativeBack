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
    @Test public void independentMainProcessesAndProfiles() {
        String ui="com.android.systemui";
        HomeCrashWindow u=new HomeCrashWindow(ui,0,100000);
        HomeCrashWindow h=new HomeCrashWindow(home,0,100000);
        for(HomeCrashWindow log:new HomeCrashWindow[]{u,h}){
            assertFalse(log.add(ui,0,50,99001,true));
            assertFalse(log.add(home,0,11,99000,true));
            assertFalse(log.add(ui+":screenshot",0,65,98999,true));
            assertFalse(log.add(ui,10,73,98001,true));
            assertFalse(log.add(home,10,17,98000,true));
        }
        assertTrue(u.add(ui,0,51,97100,true));
        assertTrue(h.add(home,0,12,97000,true));
    }
    @Test public void onlyJavaOrNativeCrashesCount(){
        assertTrue(HomeCrashGuard.isCrash(android.app.ApplicationExitInfo.REASON_CRASH));
        assertTrue(HomeCrashGuard.isCrash(android.app.ApplicationExitInfo.REASON_CRASH_NATIVE));
        for(int reason:new int[]{android.app.ApplicationExitInfo.REASON_ANR,
                android.app.ApplicationExitInfo.REASON_SIGNALED,
                android.app.ApplicationExitInfo.REASON_EXIT_SELF,
                android.app.ApplicationExitInfo.REASON_USER_REQUESTED,
                android.app.ApplicationExitInfo.REASON_LOW_MEMORY,
                android.app.ApplicationExitInfo.REASON_UNKNOWN}){
            assertFalse(HomeCrashGuard.isCrash(reason));
        }
    }
    @Test public void invalidIdsAndPreviousCrashesCannotTripAfterResume(){
        String ui="com.android.systemui";
        HomeCrashWindow log=new HomeCrashWindow(ui,90000,100000);
        assertFalse(log.add(ui,0,17,98000,true));
        assertFalse(log.add(ui,0,0,97000,true));
        assertFalse(log.add(ui,0,19,96000,true));
        log=new HomeCrashWindow(ui,99000,100000);
        assertFalse(log.add(ui,0,20,99100,true));
        assertFalse(log.add(ui,0,19,98999,true));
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
