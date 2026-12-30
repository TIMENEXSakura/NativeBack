package dev.local.nativeback;
import static dev.local.nativeback.QuickstepProgress.*;
import static org.junit.Assert.*;
import org.junit.Test;
public final class QuickstepProgressTest {
    private QuickstepProgress begin(){
        QuickstepProgress p=new QuickstepProgress(1200,2608,3,24,800);
        assertEquals(ACCEPT,p.event(100,100,DOWN,600,2604,0));
        return p;
    }
    @Test public void keepFingerCoordinatesAndOverscroll(){
        QuickstepProgress p=begin();
        assertEquals(ACCEPT|TRACKING,p.event(100,200,MOVE,571,1513,-6));
        assertTrue(p.shift>1);
        assertEquals(1513,p.y0-(p.shift*p.length()+p.removedSlop),.001);
        assertEquals(571,p.x0+p.dx,.001);
        assertEquals(ACCEPT|TRACKING|TERMINAL,p.event(100,201,UP,571,1513,-5));
        assertEquals(0,p.event(100,202,UP,571,1513,0));
    }
    @Test public void detectStationaryFingerAndResume(){
        QuickstepProgress p=begin();
        p.event(100,250,MOVE,600,1820,-2);
        assertEquals(10,p.timerDelay(540));
        assertFalse(p.tick(549));
        assertTrue(p.tick(550));
        assertFalse(p.tick(900));
        assertTrue(p.isPaused());
        p.event(100,921,MOVE,600,1690,-6);
        assertTrue(p.isPaused());
        p.event(100,940,MOVE,600,1550,-6);
        assertFalse(p.isPaused());
    }
    @Test public void doNotLoseHoldOnUp(){
        QuickstepProgress p=begin();
        p.event(100,250,MOVE,600,1620,-2);
        assertEquals(ACCEPT|TRACKING|PAUSED|TERMINAL,p.event(100,650,UP,600,1620,0));
        assertEquals(-1,p.timerDelay(770));
    }
    @Test public void distinguishPauseFromReversal(){
        QuickstepProgress p=begin();
        p.event(100,200,MOVE,600,1900,-5);
        p.event(100,217,MOVE,600,1904,.14f);
        assertFalse(p.isPaused());
        p.event(100,228,MOVE,600,1905,.02f);
        assertTrue(p.isPaused());
        p.event(100,264,MOVE,600,2550,6);
        assertFalse(p.isPaused());
        assertEquals(-1,p.timerDelay(800));
    }
    @Test public void restrictDownBandAndSequence(){
        QuickstepProgress p=begin();
        assertEquals(0,p.event(101,215,MOVE,600,2300,-2));
        assertEquals(0,p.event(210,210,DOWN,600,2300,0));
        assertEquals(0,p.event(100,300,MOVE,600,2200,-2));
        p=begin();
        assertEquals(0,p.event(100,200,MOVE,130,2490,-3));
        assertEquals(0,p.event(100,220,MOVE,600,1600,-8));
        p=begin();
        assertEquals(TERMINAL,p.event(100,200,CANCEL,600,2602,0));
        assertEquals(0,p.event(100,210,MOVE,600,1800,-3));
    }
    @Test public void exclusiveRetainsHorizontalSamplesWithoutOverview(){
        QuickstepProgress p=new QuickstepProgress(1200,2608,3,24,800,true);
        assertEquals(ACCEPT,p.event(100,100,DOWN,600,2604,0));
        assertEquals(ACCEPT,p.event(100,200,MOVE,130,2490,-3));
        assertEquals(-470,p.dx,0);
        assertEquals(114,p.lift,0);
        assertFalse(p.tick(650));
        assertEquals(ACCEPT|TERMINAL,p.event(100,700,UP,101,2510,0));
        assertEquals(0,p.event(100,710,MOVE,111,1922,0));
    }
    @Test public void exclusiveMayTurnVerticalAndCancel(){
        QuickstepProgress p=new QuickstepProgress(1200,2608,3,24,800,true);
        assertEquals(0,p.event(99,99,DOWN,600,2450,0));
        assertEquals(ACCEPT,p.event(100,100,DOWN,600,2604,0));
        assertEquals(ACCEPT,p.event(100,150,MOVE,510,2580,0));
        assertEquals(ACCEPT|TRACKING,p.event(100,200,MOVE,500,2170,-4));
        assertTrue(p.tick(500));
        assertEquals(TERMINAL,p.event(100,510,CANCEL,500,2170,0));
        assertFalse(p.tick(999));
        assertEquals(0,p.event(100,511,UP,501,2170,0));
    }
    @Test public void badInputAndShortDrags(){
        QuickstepProgress p=begin();
        assertEquals(ACCEPT,p.event(100,127,MOVE,600,2595,-.2f));
        p.event(100,182,MOVE,600,2540,-.55f);
        assertFalse(p.tick(1780));
        assertEquals(0,p.event(100,1840,MOVE,600,Float.NaN,0));
        assertEquals(0,getShiftFromDisplacement(-1,500,2500),0);
        assertEquals(0,getShiftFromDisplacement(300,0,2500),0);
        assertEquals(5,getShiftFromDisplacement(2900,500,2500),0);
    }
}
