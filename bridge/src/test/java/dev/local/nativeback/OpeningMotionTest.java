package dev.local.nativeback;
import static org.junit.Assert.*;
import org.junit.Test;

public final class OpeningMotionTest {
    @Test public void usesOnlyTheVisiblePartOfAnOpen() {
        // Enter, exit, dim, scale and rounded corners can move in opposite directions.
        for(float start:new float[]{0,1,1200,-20}) for(float end:new float[]{-2608,0,.84f,1,1200}) {
            for(int grab=1;grab<=100;grab++){
                float anchor=start+(end-start)*grab/100f;
                assertEquals(anchor,OpeningMotion.seek(start,anchor,0),0);
                float previous=Math.abs(anchor-start);
                for(int j=1;j<=100;j++){
                    float next=OpeningMotion.seek(start,anchor,j/100f);
                    assertTrue(Math.abs(next-start)<=previous+.001f);
                    previous=Math.abs(next-start);
                }
                assertEquals(start,OpeningMotion.seek(start,anchor,1),0);
                assertEquals(anchor,OpeningMotion.seek(start,anchor,Float.NaN),0);
            }
        }
        assertEquals(900,OpeningMotion.seek(1200,600,.5f),0);
        assertEquals(600,OpeningMotion.seek(1200,600,-.1f),0);
        assertEquals(1200,OpeningMotion.seek(1200,600,1.2f),0);
    }
    @Test public void allowSmallSpringOvershootButRejectReusedPaths() {
        assertTrue(OpeningMotion.usable(1200,500,0));
        assertTrue(OpeningMotion.usable(1200,-6,0));
        assertTrue(OpeningMotion.usable(0,1.04f,1));
        assertFalse(OpeningMotion.usable(0,1.8f,1));
        assertFalse(OpeningMotion.usable(0,Float.MAX_VALUE,1));
        assertFalse(OpeningMotion.usable(0,Float.NaN,1));
        assertFalse(OpeningMotion.usable(1,1,Float.POSITIVE_INFINITY));
    }
    @Test public void uninitializedOpeningIsNotARotationChange(){
        assertTrue(OpeningMotion.stableDisplay(1,0,-1,0,0));
        assertTrue(OpeningMotion.stableDisplay(4,0,1,1,1));
        assertFalse(OpeningMotion.stableDisplay(4,0,-1,1,1));
        assertFalse(OpeningMotion.stableDisplay(1,0,3,1,1));
        assertFalse(OpeningMotion.stableDisplay(1,0,-1,3,1));
        assertFalse(OpeningMotion.stableDisplay(1,1,-1,0,0));
        assertFalse(OpeningMotion.stableDisplay(1,0,-1,-1,0));
    }
    @Test public void requireOrdinaryRunningPair() {
        long t=(1L<<32)+23;
        assertTrue(OpeningMotion.pair(1,4,t,t,2));
        assertTrue(OpeningMotion.pair(1,2,t,0,2));
        assertFalse(OpeningMotion.pair(1,4,t,t+1,2));
        assertFalse(OpeningMotion.pair(1,4,2L<<32,0,2));
        assertFalse(OpeningMotion.pair(1,4,t,0,3));
        assertFalse(OpeningMotion.pair(1,6,t,t,2));
        assertFalse(OpeningMotion.pair(3,4,t,t,2));
    }
    @Test public void boundedEvenIfTheAppConsumesBack() {
        assertTrue(OpeningMotion.ongoing(192,-1));
        assertTrue(OpeningMotion.ongoing(292,100));
        assertFalse(OpeningMotion.ongoing(400,180));
        assertFalse(OpeningMotion.ongoing(2250,-1));
        assertFalse(OpeningMotion.ongoing(-1,0));
    }
}
