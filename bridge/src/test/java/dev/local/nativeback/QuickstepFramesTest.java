package dev.local.nativeback;

import static dev.local.nativeback.QuickstepProgress.*;
import static org.junit.Assert.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.Test;

public final class QuickstepFramesTest {
    private final QuickstepFrames frames=new QuickstepFrames();
    private final QuickstepProgress p=new QuickstepProgress(1200,2608,3,24,2608);
    private final ByteBuffer out=ByteBuffer.allocate(64).order(ByteOrder.nativeOrder());
    private void send(long id,long time,int action,float y){
        int flags=p.event(id,time,action,600,y,-2);
        frames.publish(id,time,action,flags,p);
    }
    private int read(long id,long time,int action) throws Exception {
        return frames.lookup(id,time,action,out,0);
    }
    @Test public void distinguishTerminalsAndDuplicateTimes() throws Exception {
        send(123,123,DOWN,2602);
        send(123,149,MOVE,2101);
        send(123,149,MOVE,2100);
        send(123,149,UP,2099);
        assertEquals(ACCEPT|TRACKING,read(123,149,MOVE));
        assertEquals(502,out.getFloat(44),.01);
        assertEquals(ACCEPT|TRACKING|TERMINAL,read(123,149,UP));
        assertEquals(503,out.getFloat(44),.01);
        assertEquals(0,read(123,149,CANCEL));
        assertEquals(0,read(123,148,MOVE));
    }
    @Test public void expireOnlySpecificGesture() throws Exception {
        send(100,100,DOWN,2603);
        send(100,172,MOVE,2170);
        send(180,180,DOWN,2583);
        frames.expire(100);
        assertEquals(0,read(100,172,MOVE));
        assertEquals(ACCEPT,read(180,180,DOWN));
        assertEquals(2583,out.getFloat(36),0);
        frames.expire(180);
        assertEquals(0,read(180,180,DOWN));
    }
    @Test public void boundedHistoryAndLateInput() throws Exception {
        send(100,100,DOWN,2600);
        for(int i=1;i<=72;i++) send(100,100+i,MOVE,2200-i);
        assertEquals(0,read(100,140,MOVE));
        assertEquals(ACCEPT|TRACKING,read(100,141,MOVE));
        assertEquals(441,out.getFloat(44),0);
        assertEquals(ACCEPT|TRACKING,read(100,172,MOVE));
        assertEquals(472,out.getFloat(44),0);
        assertEquals(0,read(100,173,MOVE));
        assertEquals(0,read(101,172,MOVE));
    }
    @Test public void rejectUnownedAndOutOfBand() throws Exception {
        frames.publish(88,92,MOVE,ACCEPT|TRACKING,p);
        assertEquals(0,read(88,92,MOVE));
        send(89,89,DOWN,1300);
        assertEquals(0,read(89,89,DOWN));
        assertEquals(0,read(89,89,UP));
        frames.clear();
        assertEquals(0,read(89,89,DOWN));
    }
}
