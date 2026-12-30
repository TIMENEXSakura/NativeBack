package dev.local.nativeback;

import static dev.local.nativeback.QuickstepProgress.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * A short, single-gesture rendezvous between the two Android input loopers.
 * A launcher read supplies only the down time, sample time and action.
 * Never substitute a point from the previous gesture or the opposite terminal.
 */
final class QuickstepFrames {
    static final int BYTES=64, SLOTS=32;
    private final ByteBuffer[] recent=new ByteBuffer[SLOTS];
    private int count,next;
    private long owner;
    QuickstepFrames(){
        for(int i=0;i<SLOTS;i++)
            recent[i]=ByteBuffer.allocate(BYTES).order(ByteOrder.nativeOrder());
    }
    synchronized void clear(){
        for(ByteBuffer frame:recent) Arrays.fill(frame.array(),(byte)0);
        owner=next=count=0;
        notifyAll();
    }
    synchronized void expire(long down){
        if(owner==down) clear();
    }
    synchronized void publish(long down,long time,int action,int flags,QuickstepProgress p){
        if(action==DOWN) {clear();owner=down;}
        if(down<=0 || down!=owner) return;
        ByteBuffer b=recent[next];
        b.putInt(4,action).putInt(8,flags).putLong(16,down).putLong(24,time);
        if((flags&ACCEPT)!=0 && p!=null) fill(b,p);
        next=(next+1)%SLOTS;
        count=Math.min(count+1,SLOTS);
        notifyAll();
    }
    static void fill(ByteBuffer b,QuickstepProgress p){
        b.putFloat(32,p.x0).putFloat(36,p.y0).putFloat(40,p.dx).putFloat(44,p.lift);
        b.putFloat(48,p.shift).putFloat(52,p.length()).putFloat(56,p.removedSlop).putFloat(60,p.hold);
    }
    synchronized int lookup(long down,long time,int action,ByteBuffer out,long budgetNanos)
            throws InterruptedException {
        long end=System.nanoTime()+budgetNanos;
        for(;;){
            if(down==owner && count>0) {
                for(int k=0;k<count;k++) {
                    ByteBuffer b=recent[(next+SLOTS-k-1)%SLOTS];
                    if(b.getInt(4)==action && (action==DOWN || b.getLong(24)==time)) {
                        System.arraycopy(b.array(),32,out.array(),32,32);
                        return b.getInt(8);
                    }
                }
                if(recent[(next+SLOTS-1)%SLOTS].getLong(24)>time) return 0;
            }
            long left=end-System.nanoTime();
            if(left<=0) return 0;
            wait(left/1000000,(int)(left%1000000));
        }
    }
}
