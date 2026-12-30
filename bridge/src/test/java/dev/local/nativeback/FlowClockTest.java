package dev.local.nativeback;
import static org.junit.Assert.*;
import org.junit.Test;
public class FlowClockTest {
    @Test public void lightRestPulseAndRecovery() {
        FlowClock f=new FlowClock(false);
        for(int i=0;i<120;i++) f.advance(1./60);
        assertEquals(1.05, f.speed(), 1e-5);
        for(int i=0;i<43;i++) f.advance(1./60);
        assertTrue(f.speed()>1.22 && f.speed()<1.61);
        for(int i=0;i<55;i++) f.advance(1./60);
        assertEquals(1.05,f.speed(),.003);
    }
    @Test public void speedIndependentOfRefreshRate() {
        FlowClock a=new FlowClock(false),b=new FlowClock(false);
        for(int i=0;i<3600;i++) a.advance(1./60);
        for(int i=0;i<7200;i++) b.advance(1./120);
        assertEquals(a.advance(0),b.advance(0),.01);
    }
    @Test public void nightDoesNotPulseAndReverses() {
        FlowClock clock=new FlowClock(true);
        for(int i=0;i<121*60;i++)clock.advance(1./60);
        assertEquals(1.0,clock.speed(),1e-6);
        assertEquals(119,clock.advance(0),.02);
    }
}
