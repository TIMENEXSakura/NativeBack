package dev.local.nativeback;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.local.nativeback.GestureRules.*;

public final class OverlayEdgeTest {
    @Test public void xiaomiPanelFlags(){
        assertEquals(CONTROLS,expandedPanel(0x1000000010000000L));
        assertEquals(NOTIFICATIONS,expandedPanel(0x2000000050000004L));
        assertEquals(0,expandedPanel(0x10000000L));
        assertEquals(0,expandedPanel(8|4));
        assertEquals(0,expandedPanel(32768|2048));
    }
    @Test public void diagonalCanRecoverFromFirstDownwardSample(){
        assertEquals(WAIT,direction(6,21,18,15,1));
        assertEquals(CLAIM,direction(30,46,18,46,1));
        assertEquals(DROP,direction(10,60,18,48,1));
        assertEquals(DROP,direction(10,-30,18,48,1));
    }
    @Test public void releaseCanCancelEvenIfLastMoveWasOutward(){
        Pullback p=new Pullback();
        p.sample(170,20,15);
        assertTrue(p.cancel(61,55,15));
        assertTrue(new Pullback().cancel(4,30,15));
    }
    @Test public void fastReverseAndDeliberateReactivation(){
        Pullback p=new Pullback();
        p.sample(250,25,16);
        p.sample(164,70,16);
        assertTrue(p.cancel(161,75,16));
        p.sample(196,91,16);
        assertFalse(p.cancel(212,110,16));
    }
    @Test public void ordinaryFlingAndSmallWobble(){
        Pullback p=new Pullback();
        p.sample(90,20,16);
        assertFalse(p.cancel(130,50,16));
        p.sample(150,60,16);
        assertFalse(p.cancel(138,70,16));
    }
}
