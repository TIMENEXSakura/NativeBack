package dev.local.nativeback;
import static org.junit.Assert.*;
import org.junit.Test;
public final class LayerMatchTest {
    @Test public void idOfOriginalLayerNotLeash() {
        assertEquals(13247,LayerMatch.childId("Surface(name=Task=28635#13247)/@0xa99 - animation-leash of predict_back#13263"));
        assertEquals(13140,LayerMatch.childId("Surface(name=ActivityRecord{xx example}#13140)/@0x1 - animation-leash of predict_back#13149"));
    }
    @Test public void unknownOrUnrelated() {
        for(String name:new String[]{null,"Task#9","Surface(name=X#7)/@0x71 - animation-leash of recents_animation#1",
                "Surface(name=Task=#x)/@0x0 - animation-leash of predict_back#1"})
            assertEquals(-1,LayerMatch.childId(name));
    }
    @Test public void avoidSameOrMissingTarget() {
        assertFalse(LayerMatch.unique(-1,4));
        assertFalse(LayerMatch.unique(4,4));
        assertTrue(LayerMatch.unique(3,4));
    }
    @Test public void onlyAppChanges() {
        assertTrue(LayerMatch.canRoute(3,6,0x20000));
        assertTrue(LayerMatch.canRoute(3,3,0x20000));
        assertFalse(LayerMatch.canRoute(3,6,2));
        assertFalse(LayerMatch.canRoute(6,6,0x20000));
        assertFalse(LayerMatch.canRoute(3,1,0x100));
    }
    private static String fragment(int id) {
        return "Surface(name=TaskFragment{ab"+id+" mode=fullscreen}#"+id
                +")/@0x99 - animation-leash of predict_back";
    }
    private static String activity(int id) {
        return "Surface(name=ActivityRecord{"+id+" u0 app/.Detail t74}#"+id
                +")/@0x99 - animation-leash of predict_back";
    }
    @Test public void sameActivityClassAndDifferentInstancesUseCurrentTreeOrder() {
        int f=0x20000;
        for(int i=1;i<=32;i++) {
            String a=activity(400+i),b=activity(401+i);
            assertTrue(LayerMatch.orderActivities(a,b,74,74,2,f,f,i,i+1));
            assertTrue(LayerMatch.orderActivities(b,a,74,74,2,f,f,i,i+7));
            assertFalse(LayerMatch.orderActivities(a,b,74,74,2,f,f,i,i));
            assertFalse(LayerMatch.orderActivities(a,b,74,74,2,f,f,i+1,i));
        }
    }
    @Test public void neverReorderAmbiguousPairs() {
        String a=activity(1),b=activity(2);
        int f=0x20000;
        for(String x:new String[]{null,a,fragment(2),b.replace("predict_back","app_transition"),
                b.replace("}#","} foo#"),b.replace("ActivityRecord","Task")}) {
            assertFalse(LayerMatch.orderActivities(a,x,74,74,2,f,f,1,2));
            assertFalse(LayerMatch.orderActivities(x,a,74,74,2,f,f,1,2));
        }
        for(int wrong:new int[]{0,1,-1,3})assertFalse(LayerMatch.orderActivities(a,b,74,74,wrong,f,f,1,2));
        for(int wrong:new int[]{0,2,f|2,f|32,f|256}) {
            assertFalse(LayerMatch.orderActivities(a,b,74,74,2,wrong,f,1,2));
            assertFalse(LayerMatch.orderActivities(a,b,74,74,2,f,wrong,1,2));
        }
        assertFalse(LayerMatch.orderActivities(a,b,74,79,2,f,f,1,2));
        assertFalse(LayerMatch.orderActivities(a,b,74,74,2,f,f,0,2));
    }
    @Test public void onlyOrderMatchedFullscreenFragmentLeashes() {
        String a=fragment(26816), b=fragment(27447);
        int back=0x20000;
        assertTrue(LayerMatch.orderFragments(a,b,16,16,2,back,back));
        assertTrue(LayerMatch.orderFragments(b+"#27716",a+"#27717",16,16,2,back,back));
        for (String wrong:new String[]{null,a,a.replace("TaskFragment","ActivityRecord"),
                b.replace("fullscreen","multi-window"),b.replace("predict_back","recents_animation"),
                b.replace("}#","} nested#"),b.replace("TaskFragment","Task")}) {
            assertFalse(LayerMatch.orderFragments(a,wrong,16,16,2,back,back));
            assertFalse(LayerMatch.orderFragments(wrong,a,16,16,2,back,back));
        }
    }
    @Test public void neverOrderUnrelatedOrAmbiguousGroups() {
        String a=fragment(16), b=fragment(17);
        int back=0x20000;
        for(int task:new int[]{-1,0,2}) assertFalse(LayerMatch.orderFragments(a,b,task,1,2,back,back));
        assertFalse(LayerMatch.orderFragments(a,b,-1,-1,2,back,back));
        for(int count:new int[]{0,1,3}) assertFalse(LayerMatch.orderFragments(a,b,1,1,count,back,back));
        for(int f:new int[]{0,back|2,back|32,back|256}) {
            assertFalse(LayerMatch.orderFragments(a,b,1,1,2,f,back));
            assertFalse(LayerMatch.orderFragments(a,b,1,1,2,back,f));
        }
    }
    @Test public void onlyRealOpeningWallpaperIsAValidBackdrop(){
        for(int m:new int[]{1,3}) {
            assertTrue(LayerMatch.wallpaper(m,2));
            for(int f:new int[]{0,1,0x20002,258,34}) assertFalse(LayerMatch.wallpaper(m,f));
        }
        for(int m:new int[]{0,2,4,6}) assertFalse(LayerMatch.wallpaper(m,2));
    }
    @Test public void rejectLayerCyclesOrAliasedParents(){
        assertTrue(LayerMatch.disjoint(7,8,9,10));
        for(int i=0;i<4;i++) for(int x:new int[]{-1,0,7,8,9,10}) {
            int[] ids={7,8,9,10};
            if(ids[i]==x) continue;
            ids[i]=x;
            assertFalse(LayerMatch.disjoint(ids[0],ids[1],ids[2],ids[3]));
        }
    }
}
