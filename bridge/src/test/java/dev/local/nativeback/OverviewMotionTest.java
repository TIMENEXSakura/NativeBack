package dev.local.nativeback;
import static org.junit.Assert.*;
import org.junit.Test;
public class OverviewMotionTest {
    @Test public void releaseSelectsAtMostOnePage(){
        assertEquals(0,OverviewMotion.target(0,6,15,0,100,1));
        assertEquals(1,OverviewMotion.target(0,6,41,0,100,1));
        assertEquals(1,OverviewMotion.target(2,6,-34,-501,100,1));
        assertEquals(1,OverviewMotion.target(1,6,40,-501,100,1));
        assertEquals(3,OverviewMotion.target(2,6,840,3200,100,1));
        assertEquals(2,OverviewMotion.target(2,3,100,1700,100,1));
        assertEquals(0,OverviewMotion.target(1,0,8,2000,100,1));
    }
    @Test public void symmetricEdgeDamping(){
        float last=0;
        for(int n=0;n<10000;n++){
            float x=OverviewMotion.damp(n,1200);
            assertTrue(x>=last && x<=84.01);
            assertEquals(-x,OverviewMotion.damp(-n,1200),.001);
            last=x;
        }
    }
    @Test public void shortOrReversedDragCannotRemove(){
        assertFalse(OverviewMotion.dismiss(820,-1680,1500,3));
        assertFalse(OverviewMotion.dismiss(90,6100,1500,3));
        assertFalse(OverviewMotion.dismiss(749,0,1500,3));
        assertTrue(OverviewMotion.dismiss(752,0,1500,3));
        assertTrue(OverviewMotion.dismiss(231,4200,1500,3));
        assertFalse(OverviewMotion.dismiss(Float.NaN,860,10,1));
    }
    @Test public void velocityCanShortenSnap(){
        assertTrue(OverviewMotion.snapDuration(350,1200,16000,3)<
                OverviewMotion.snapDuration(350,1200,600,3));
    }
}
