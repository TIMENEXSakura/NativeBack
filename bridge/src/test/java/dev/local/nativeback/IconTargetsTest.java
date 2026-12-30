package dev.local.nativeback;

import static org.junit.Assert.*;
import org.junit.Test;

public final class IconTargetsTest {
    private static float[] icon(){
        return new float[]{125.52555f,585.4717f,183.65866f,643.6048f,0,0,401.67365f,872.9707f};
    }
    private static IconTargets active(){
        IconTargets a=new IconTargets();
        a.opened(45,1200,2608,3800);
        a.observe(2,3860,0,icon());return a;
    }
    static IconTargets.Box check(IconTargets i){return i.resolve(45,0,1200,2608,6000);}
    @Test public void launcherPixelsAreScaledFromItsOwnBounds(){
        IconTargets i=active();IconTargets.Box b=check(i);
        assertNotNull(b);
        assertEquals(462,b.x+b.w/2,.01);
        assertEquals(1836,b.y+b.h/2,.01);
        assertEquals(174,b.w,.01);
        assertNotNull(check(i)); // first preview cancelled
        i.completed(45,5700);
        assertNull(check(i));
    }
    @Test public void cannotMoveBetweenTaskUsersAndDisplays(){
        IconTargets i=active();
        assertNull(i.resolve(45,999,1200,2608,5800));
        assertNull(i.resolve(44,0,1200,2608,5800));
        assertNull(i.resolve(45,0,2608,1200,5800));
        assertNull(i.resolve(45,0,1220,2608,5800));
        i.detach();assertNull(check(i));
    }
    @Test public void rejectNoSourceAndMissingCoordinates(){
        IconTargets i=active();
        i.observe(4,3890,1,icon());assertNull(check(i));
        i.observe(2,3880,0,icon());assertNull(check(i));
        i.observe(6,3890,0,new float[3]);assertNull(check(i));
        i.observe(8,3890,0,null);assertNull(check(i));
    }
    @Test public void noSourceRectAndPartialIconsNeverMatch(){
        IconTargets i=active();
        i.observe(4,3940,0,new float[]{187.45f,261.89f,214.23f,320.09f,0,0,401.67f,872.97f});
        assertNull(check(i));
        for(int j=0;j<8;j++){
            float[] a=icon();a[j]=Float.NaN;
            i.observe(6+2*j,3960,0,a);assertNull(check(i));
        }
        float[] a=icon();a[1]=-1;a[3]=57;i.observe(30,4000,0,a);assertNull(check(i));
        a=icon();a[6]=652;i.observe(32,4000,0,a);assertNull(check(i));
    }
    @Test public void noReuseWhenSecondLaunchRacesTheFirst(){
        IconTargets i=active();
        i.opened(46,1200,2608,3930);
        assertNull(i.resolve(46,0,1200,2608,5900));
        assertNull(check(i));
        i.observe(4,4001,0,icon());
        assertNotNull(i.resolve(46,0,1200,2608,5900));
        i.completed(45,5150);
        assertNotNull(i.resolve(46,0,1200,2608,5900));
        i.clear(5180);assertNull(i.resolve(46,0,1200,2608,5900));
    }
    @Test public void timeoutRotationAndUnrelatedStartDoNotMatch(){
        IconTargets i=active();
        i.observe(4,4700,0,icon());assertNull(check(i));
        i.observe(6,3300,0,icon());assertNull(check(i));
        i.opened(45,2608,1200,3780);assertNull(check(i));
        i=active();i.clear(4100);i.opened(45,1200,2608,4200);
        i.observe(4,4090,0,icon());assertNull(check(i));
    }
}
