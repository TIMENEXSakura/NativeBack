package dev.local.nativeback;

import android.content.Context;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import java.util.function.Consumer;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;
import android.view.ViewConfiguration;
import java.io.FileDescriptor;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import static dev.local.nativeback.QuickstepProgress.*;

/**
 * A private Quickstep extension. Only the initialized launcher can connect.
 * After a Binder handshake, a local sequenced packet socket carries fixed-length
 * navigation frames. No socket name, networking, saved coordinates or app list.
 * This worker never waits for either UI thread to render a frame.
 */
final class QuickstepLink extends Binder {
    static final String KEY="dev.local.nativeback.quickstep.v3";
    static final String DESCRIPTOR="dev.local.nativeback.IQuickstepProgress";
    private static final int MAGIC=0x4e420203, HELLO=1;
    private static final int SIDE=4, REPORT=5, READY=6, STATE=7, HOLD=8, STUB=9;
    private static final int FRAME=64, MSG_DONTWAIT=0x40; // Linux arm64 socket ABI
    private static final int CAP_STREAM=128, CAP_ICON=256, ICON=10;
    private static final int CAP_RESERVE=512, RESERVE=11;
    private static final int CAP_RELEASE=1024, RELEASE=12, RETIRE=13, BIND_RECENTS=17, CAP_GATE=2048, CAP_WRAPPER=4096;
    private static final int CAP_FRAMES=8192, WAIT_FRAME=16;
    private static final int CAP_PREVIEW=16384, PREVIEW=14, HIDE=0, ARM=1, SAMPLE=2;
    private static final int CAP_OVERVIEW=1<<20, OVERVIEW_ACK=21;
    static final int OVERVIEW_ELIGIBLE=16;
    private volatile long agreedDown;
    private volatile int agreements,appStops,homeStops,sideStops;
    int capabilities(){
        if(streaming==null || streaming!=current)return 0;
        int supported=RuntimeFlags.CONNECTED;
        if((flags&CAP_STOCK)==CAP_STOCK && (flags&(1<<19))!=0)supported|=RuntimeFlags.DRAG;
        if((flags&CAP_OVERVIEW)!=0)supported|=RuntimeFlags.RECENTS;
        if(acceptsExclusive(flags)){
            supported|=RuntimeFlags.EXCLUSIVE;
            if(policyPeer==streaming && policySent && exclusive.startsWith("1,"))supported|=RuntimeFlags.FORCED;
        }
        return supported;
    }
    boolean overviewCapable(){
        return streaming!=null && streaming==current && (flags&CAP_OVERVIEW)!=0;
    }
    boolean agreed(long down){return down>0 && down==agreedDown && overviewCapable();}
    private static final int CAP_STOCK=(1<<17)|(1<<18), STOCK_FRAME=18, STOCK_STATUS=19;
    private volatile String drag="off";
    private volatile String nativeHome="off",homeChoice="off";
    private volatile int beginStock,deliverStock,doneStock,missStock;
    // The receiver snapshots optional bounded tuning on DOWN. Only Home decides
    // the actual translation, crop and destination of its surfaces.
    final class HomeInput {
        final FileDescriptor peer;
        final long down;
        final int side,w,h;
        private final ByteBuffer packet=ByteBuffer.allocate(FRAME).order(ByteOrder.nativeOrder());
        private boolean ended;
        HomeInput(FileDescriptor fd,long d,int edge,int width,int height){
            peer=fd;down=d;side=edge;w=width;h=height;
            GestureStyle style=VisualOptions.active;
            packet.putFloat(40,style.axis()).putFloat(56,style.response()).putFloat(60,style.finish());
        }
        boolean post(int phase,float distance,float deltaY) {
            if(ended || !Float.isFinite(distance) || !Float.isFinite(deltaY) || peer!=streaming || peer!=current || !peer.valid())return false;
            long now=SystemClock.uptimeMillis();
            if(phase==UP || phase==CANCEL) ended=true;
            packet.putInt(4,STOCK_FRAME).putInt(8,phase).putInt(12,side)
                    .putLong(16,down).putLong(24,now).putFloat(32,Math.max(0,Math.min(w,distance)))
                    .putFloat(36,Math.max(0,Math.min(1,distance/w)))
                    // Signed physical displacement from this gesture's DOWN.
                    // Never send a screen-space finger location or a window Y.
                    .putFloat(44,Math.max(-h,Math.min(h,deltaY))).putFloat(48,w).putFloat(52,h);
            try {
                if(Os.sendto(peer,packet.array(),0,FRAME,MSG_DONTWAIT,(java.net.InetAddress)null,0)==FRAME){
                    if(phase==DOWN)beginStock++;else if(phase==MOVE)deliverStock++;else doneStock++;
                    return true;
                }
            } catch(Throwable ignored){}
            missStock++;
            // A failed terminal must not strand the launcher in a drag.
            if(ended) try {Os.shutdown(peer,OsConstants.SHUT_RDWR);}catch(Throwable ignored){}
            return false;
        }
    }
    HomeInput homeInput(long down,int side,int w,int h) {
        FileDescriptor peer=streaming;
        if(peer==null || peer!=current || (flags&CAP_STOCK)!=CAP_STOCK || link.route.separate())return null;
        HomeInput input=new HomeInput(peer,down,side,w,h);
        return input.post(DOWN,0,0)?input:null;
    }
    private volatile Preview preview;
    private volatile int requests,started,ready,painted,previewWait,previewFrames,previewLast;
    private volatile int deferred,permitPass,heldEdges,lateEdges;
    private static final int EDGE_POLICY=23, CAP_EDGE_POLICY=1<<21, CAP_EXCLUSIVE=1<<22;
    private static final int EXCLUSIVE_STATUS=24, SURFACE=25;
    private volatile int homeAllowed,recentsAllowed,appOwned,unknownSurface;
    private int surfaceReply(int which,long down,long time) {
        if(!LauncherSurface.bottomRequest(which,down,time) || link.route.separate())return 0;
        Shell currentShell=link.shell;
        int surface=currentShell!=null ? currentShell.launcherSurface() : -1;
        if(surface==LauncherSurface.HOME)homeAllowed++;
        else if(surface==LauncherSurface.OVERVIEW)recentsAllowed++;
        else {if(surface<0)unknownSurface++;else appOwned++;return 0;}
        // Bit 1 retains the separately requested AOSP overview's observation channel.
        return ACCEPT | (!link.overview.stockSelected() ? 2 : 0);
    }
    private volatile String exclusive="waiting";
    final HomeCrashGuard guard=new HomeCrashGuard(this);
    private static final int CAP_BOTTOM_CONTROL=1<<23;
    private volatile boolean inputReady;
    private volatile boolean requestedPolicy;
    private boolean acceptsExclusive(int caps){
        int required=CAP_STREAM|CAP_EDGE_POLICY|CAP_EXCLUSIVE|CAP_BOTTOM_CONTROL;
        return inputReady && !guard.paused() && "SystemUI".equals(feed.source) && (caps&required)==required;
    }
    void pauseForSafety(){
        inputStopped();
        link.pauseForSafety();
    }
    void inputInstalled(){
        if(guard.paused())return;
        // A matching launcher alone cannot establish that SystemUI can receive gestures.
        inputReady=true;
        sendEdgePolicy();
    }
    void inputStopped(){
        inputReady=false;
        sendEdgePolicy();
    }
    boolean inputReady(){return inputReady;}
    private final Object policyLock=new Object();
    private volatile FileDescriptor policyPeer;
    private volatile boolean policySent;
    void configureEdge(boolean enabled){
        requestedPolicy=enabled;
        sendEdgePolicy();
    }
    // Preference and live input ownership are independent. Do not let a
    // reconnect re-enable a crashed, detached or still-initializing listener.
    private void sendEdgePolicy(){
        synchronized(policyLock){
            FileDescriptor fd=streaming;
            boolean enabled=requestedPolicy && acceptsExclusive(flags);
            if(fd==null || fd!=current || (flags&CAP_EXCLUSIVE)==0
                    || policyPeer==fd && enabled==policySent)return;
            ByteBuffer b=ByteBuffer.allocate(FRAME).order(ByteOrder.nativeOrder());
            b.putInt(4,EDGE_POLICY).putInt(8,enabled?2:0);
            try{
                if(Os.sendto(fd,b.array(),0,FRAME,MSG_DONTWAIT,(java.net.InetAddress)null,0)==FRAME){
                    policySent=enabled;policyPeer=fd;
                    return;
                }
            }catch(Throwable ignored){}
            // A blocked or broken link cannot be allowed to strand input.
            if(!enabled && current==fd)try{Os.shutdown(fd,OsConstants.SHUT_RDWR);}catch(Throwable ignored){}
        }
    }

    // A short-lived permit for the existing Home scene. It contains no
    // package, icon bounds or pixels. Both ends check the gesture and peer.
    final class Preview {
        final FileDescriptor peer=streaming;
        final long down,at=SystemClock.uptimeMillis();
        volatile long began,liveAt;
        volatile boolean ended;
        long next;
        boolean paintedOnce;
        Preview(long down){this.down=down;}
        boolean send(int what) {
            if(peer==null || peer!=current || peer!=streaming) return false;
            ByteBuffer buf=ByteBuffer.allocate(FRAME).order(ByteOrder.nativeOrder());
            buf.putInt(4,PREVIEW).putInt(8,what).putLong(16,down).putLong(24,at);
            try {return Os.sendto(peer,buf.array(),0,FRAME,MSG_DONTWAIT,(java.net.InetAddress)null,0)==FRAME;}
            catch(Throwable ignored){return false;}
        }
        void ack(int what,long stamp,int state) {
            if(ended || this!=preview || peer!=streaming) return;
            if(what==ARM && stamp>=at && stamp-at<=180 && state>0) {
                began=stamp;
                started++;
            } else if(what==SAMPLE && stamp==at && state==2 && began!=0 && liveAt==0) {
                long now=SystemClock.uptimeMillis();
                liveAt=now;
                ready++;
                previewWait=(int)(now-at);
            }
        }
        long readyTime(long now) {
            if(peer!=current || peer!=streaming || this!=preview) return 0;
            long live=liveAt;
            if(live!=0) return live;
            if(!ended && began!=0 && now>=began+18 && now>=next && now-at<250) {
                send(SAMPLE);
                next=now+10;
            }
            return 0;
        }
        void shown(float scale) {
            if(!paintedOnce){painted++;paintedOnce=true;}
            previewFrames++;
            previewLast=Math.round(1000*scale);
        }
        void end() {
            if(!ended) {ended=true;send(HIDE);}
        }
    }
    void requestPreview(long down) {
        int required=CAP_PREVIEW|CAP_FRAMES|CAP_WRAPPER;
        if((flags&required)!=required || down<=0) return;
        synchronized(ownership){
            Candidate c=candidate;
            if(c==null || c.down!=down || !c.claimed || streaming==null) return;
            Preview next=new Preview(down);
            preview=next;
            if(next.send(ARM)) requests++;
            else preview=null;
        }
    }
    Preview activePreview() {
        Preview p=preview;
        return p!=null && !p.ended && p.peer==streaming ? p : null;
    }

    private volatile int frameWaits,frameUnknown,framePaused,frameLive,lastWait;
    private volatile Pending pending;
    private volatile int offeredPose,acceptedPose,usedPose,poseLate,poseMask,poseKind,posePop,poseError;
    private volatile int outerCount,outerLast;
    private volatile int localRuns,localFrames,localFirst,localLast,localRejected;
    private volatile int sceneRuns,sceneMask,noSource;
    private boolean writePose(int action,long serial,long at,int layer,float[] values){
        return writePose(action,serial,at,layer,values,0);
    }
    private boolean writePose(int action,long serial,long at,int layer,float[] values,int inner){
        FileDescriptor fd=streaming;
        if(fd==null || fd!=current || (flags&CAP_RELEASE)==0 || serial==0) return false;
        ByteBuffer b=ByteBuffer.allocate(FRAME).order(ByteOrder.nativeOrder());
        b.putInt(4,action).putInt(8,inner).putInt(12,layer).putLong(16,serial).putLong(24,at);
        if(values!=null) for(int i=0;i<values.length;i++) b.putFloat(32+4*i,values[i]);
        try {
            return Os.sendto(fd,b.array(),0,FRAME,MSG_DONTWAIT,(java.net.InetAddress)null,0)==FRAME;
        } catch(Throwable ignored){return false;}
    }
    // While Home resumes, the current SurfaceControl continues to show the
    // last preview frame. Never park Shell's handler waiting for a reply.
    private final class Pending {
        final long serial,since=SystemClock.uptimeMillis();
        final FileDescriptor peer=streaming;
        final int layer;
        final float[] values;
        final Handler handler;
        final Consumer<Boolean> complete;
        final Runnable again=this::send;
        final Runnable timeout=()->finish(false,true);
        long stamp;
        int waits;
        Pending(long serial,int layer,float[] values,Handler handler,Consumer<Boolean> complete){
            this.serial=serial;this.layer=layer;this.values=values;
            this.handler=handler;this.complete=complete;
        }
        void send(){
            if(pending!=this) return;
            stamp=SystemClock.uptimeMillis();
            if(peer==null || peer!=streaming || stamp-since>=96 ||
                    !writePose(RELEASE,serial,stamp,layer,values)) finish(false,true);
        }
        void response(long at,int result,int scheduler) {
            if(pending!=this || stamp!=at) return;
            if(peer!=streaming) {finish(false,false);return;}
            if(result==WAIT_FRAME) {
                if(waits++==0) frameWaits++;
                if(scheduler==1) framePaused++; else frameUnknown++;
                // Only the same launch and layer can receive the ACK.
                handler.postDelayed(again,3);
                return;
            }
            if(result==ACCEPT && scheduler==2) frameLive++;
            finish(result==ACCEPT && scheduler==2,false);
        }
        void stop() {
            handler.removeCallbacks(again);
            handler.removeCallbacks(timeout);
            if(pending==this) pending=null;
        }
        void finish(boolean ok,boolean late){
            if(pending!=this) return;
            stop();
            lastWait=(int)(SystemClock.uptimeMillis()-since);
            if(late) poseLate++;
            if(ok) acceptedPose++;
            complete.accept(ok);
        }
    }
    boolean prepareRelease(long serial,float x,float y,float w,float h,float radius,
                           int width,int height,int layer,boolean live,Handler handler,Consumer<Boolean> complete) {
        int required=CAP_RELEASE|CAP_WRAPPER|CAP_FRAMES;
        if(serial==0 || layer<=0 || serial<0 && serial!=-(long)layer || (flags&required)!=required || pending!=null ||
                streaming==null) return false;
        offeredPose++;
        Pending p=new Pending(serial,layer,new float[]{x,y,w,h,radius,width,height,live?1f:0f},handler,complete);
        pending=p;
        if(!handler.postDelayed(p.timeout,96) || !handler.post(p.again)){
            p.stop();
            return false;
        }
        return true;
    }
    // Sent on the same ordered channel as RELEASE, before Shell gives
    // the leash to the launcher. Only identifiers cross the process boundary.
    boolean bindRecents(long serial,int inner,int outer){
        if(!ExitMatch.leashes(inner,outer))return false;
        return writePose(BIND_RECENTS,serial,SystemClock.uptimeMillis(),outer,null,inner);
    }
    void retire(long serial){
        Pending p=pending;
        if(p!=null && p.serial==serial) p.stop();
        writePose(RETIRE,serial,SystemClock.uptimeMillis(),0,null);
    }

    private final ByteBuffer sending=ByteBuffer.allocate(FRAME).order(ByteOrder.nativeOrder());
    private final Endpoint link;
    final QuickstepFeed feed;
    private volatile int offers,bound,edges,muted,hits,misses;
    private volatile int proposed,reserved,early;
    private volatile int queries,ceded,declined,late,edgePinned,iconPinned;
    private volatile int flags, received, timedOut, used, holdAck, connections, invalid;
    private volatile String status="unbound";
    private volatile FileDescriptor current;
    private volatile FileDescriptor streaming;
    private volatile int sent,delivered,sendMiss,unmatched;
    private volatile Candidate candidate;
    private final Object ownership=new Object();
    private long rejected;
    void pass(int side,long down) {
        synchronized(ownership){
            if(down>rejected) rejected=down;
            ownership.notifyAll();
        }
        if((flags&CAP_GATE)!=0) sendDecision(side,down,false);
    }

    private static final class Candidate {
        final int edge;
        final long down;
        final float y, tolerance;
        boolean claimed;
        long sampled;
        Candidate(int edge,long down,float y,float tolerance) {
            this.edge=edge;this.down=down;this.y=y;this.tolerance=tolerance;
        }
    }
    void armed(int side,long when,float y,float density) {
        synchronized(ownership){
            candidate=new Candidate(side,when,y,108*density);
            ownership.notifyAll();
        }
        sendDecision(side,when,true);
    }
    private void sendDecision(int side,long when,boolean claim) {
        // EdgeInput calls this after all permission, foreground and exclusion
        // checks, before the panel is laid out. Only send the gesture key.
        FileDescriptor fd=streaming;
        if(fd==null || fd!=current || (flags&CAP_RESERVE)==0 || side<0 || side>1 || when<=0) return;
        ByteBuffer b=ByteBuffer.allocate(FRAME).order(ByteOrder.nativeOrder());
        b.putInt(4,RESERVE).putInt(8,claim?side:side+2).putLong(16,when);
        try {
            if(Os.sendto(fd,b.array(),0,FRAME,MSG_DONTWAIT,(java.net.InetAddress)null,0)==FRAME){
                if(claim) proposed++; else permitPass++;
            }
        } catch(Throwable ignored){}
    }
    void observed(long down,long time,boolean claim) {
        synchronized(ownership){
            Candidate c=candidate;
            if(c==null || c.down!=down || c.claimed) return;
            c.sampled=time;
            c.claimed=claim;
            ownership.notifyAll();
        }
    }
    void disarm(long down) {
        synchronized(ownership){
            Candidate c=candidate;
            if(c!=null && c.down==down) {candidate=null;ownership.notifyAll();}
            Preview p=preview;
            if(p!=null && p.down==down) p.end();
        }
    }
    // A fast move can reach the Home stub while the focus query on DOWN
    // is still running. Wait only on the channel worker for the matching
    // eligibility decision. Never race two recognizers to the first MOVE.
    private boolean handoff(int side,long down,long time) throws InterruptedException {
        if(side<0 || side>1 || down<=0 || time<down || time-down>330) return false;
        synchronized(ownership) {
            long deadline=System.nanoTime()+2800000L;
            for(;;){
                Candidate c=candidate;
                if(down<=rejected || !"none".equals(link.fault)) return false;
                if(c!=null && c.down>=down) return c.down==down && c.edge==side;
                long n=deadline-System.nanoTime();
                if(n<=0) {late++;return false;}
                ownership.wait(n/1000000L,(int)(n%1000000L));
            }
        }
    }
    boolean covers(int side,float y,long now) {
        Candidate c=candidate;
        return c!=null && c.edge==side && now>=c.down && now-c.down<=300
                && Math.abs(y-c.y)<c.tolerance && "none".equals(link.fault);
    }

    QuickstepLink(Endpoint link) {
        this.link=link;
        feed=new QuickstepFeed(link,this);
        attachInterface(null,DESCRIPTOR);
    }
    void offer(Bundle bundle) {
        if(bundle==null) return;
        bundle.putBinder(KEY,this);
        offers++;
    }
    @Override protected boolean onTransact(int op,Parcel data,Parcel reply,int transactFlags)
            throws RemoteException {
        if(op!=HELLO) return super.onTransact(op,data,reply,transactFlags);
        if(reply==null || Binder.getCallingPid()<=0) return false;
        int uid=Binder.getCallingUid();
        long identity=Binder.clearCallingIdentity();
        try {
            data.enforceInterface(DESCRIPTOR);
            if(data.readInt()!=MAGIC) return false;
            int capabilities=data.readInt();
            data.enforceNoDataAvail();
            Context app=link.shell!=null ? link.shell.context : (Context)Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication").invoke(null);
            if(app==null || uid!=app.getPackageManager().getPackageUid(AppPolicy.HOME,0))
                return false;
            return connect(app,reply,capabilities);
        } catch(Throwable t) {
            status="bind-"+t.getClass().getSimpleName();
            return false;
        } finally {Binder.restoreCallingIdentity(identity);}
    }
    private synchronized boolean connect(Context c,Parcel reply,int capabilities) throws Exception {
        // Supply the current policy during the first handshake, before the first gesture.
        requestedPolicy=LauncherRoute.flag(c,Stage.VerifiedV4.class) && LauncherRoute.flag(c,Stage.ForceV8.class);
        FileDescriptor local=new FileDescriptor(), other=new FileDescriptor();
        Point size=new Point();
        c.getSystemService(DisplayManager.class).getDisplay(0).getRealSize(size);
        float density=c.getResources().getDisplayMetrics().density;
        float slop=ViewConfiguration.get(c).getScaledTouchSlop();
        Os.socketpair(OsConstants.AF_UNIX,OsConstants.SOCK_SEQPACKET,0,local,other);
        boolean opened=false;
        try (ParcelFileDescriptor fd=ParcelFileDescriptor.dup(other)) {
            reply.writeInt(MAGIC);
            reply.writeInt(size.x);
            reply.writeInt(size.y);
            reply.writeInt(Math.round(29*density));
            reply.writeTypedObject(fd,0);
            FileDescriptor old=current;
            streaming=null;agreedDown=0;exclusive="waiting";
            current=local;
            if (old!=null) {
                try {Os.shutdown(old,OsConstants.SHUT_RDWR);} catch(Throwable ignored){}
            }
            flags=capabilities;
            bound++;
            status="bound";
            new Thread(()->serve(local,size,density,slop),"NativeBackQuickstep").start();
            opened=true;
            return true;
        } finally {
            Os.close(other);
            if(!opened) Os.close(local);
        }
    }

    private void serve(FileDescriptor fd,Point size,float density,float slop) {
        String stopped="offline";
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY);
            byte[] packet=new byte[FRAME];
            ByteBuffer b=ByteBuffer.wrap(packet).order(ByteOrder.nativeOrder());
            while(current==fd) {
                int n=Os.read(fd,packet,0,FRAME);
                if(n!=FRAME) break;
                int seq=b.getInt(0), action=b.getInt(4), options=b.getInt(8);
                if (action==READY) {
                    flags=options;edgePinned=b.getInt(12);iconPinned=(int)b.getLong(16);
                    link.icons.detach();
                    b.putInt(8,MAGIC).putInt(12,options&(CAP_STREAM|CAP_GATE|CAP_EXCLUSIVE))
                            .putFloat(32,Math.round(21*density)).putFloat(36,Math.round(96*density)).putFloat(40,
                                    requestedPolicy && acceptsExclusive(options) ? 1f : 0f);
                    if(Os.write(fd,packet,0,FRAME)!=FRAME) break;
                    if((flags&CAP_STREAM)!=0 && current==fd) streaming=fd;
                    sendEdgePolicy();
                    connections++;
                    guard.changed();
                    status="connected";
                    continue;
                }
                if(action==EXCLUSIVE_STATUS && seq==0 && current==fd && (flags&CAP_EXCLUSIVE)!=0){
                    exclusive=options+","+b.getInt(12)+","+b.getLong(16)+","+b.getLong(24)+","
                            +(int)b.getFloat(32)+","+(int)b.getFloat(36)+","+(int)b.getFloat(40)+","+(int)b.getFloat(44);
                    continue;
                }
                if(action==22 && seq==0 && current==fd && overviewCapable()){
                    appStops=options;homeStops=b.getInt(12);sideStops=(int)b.getLong(16);continue;
                }
                if(action==OVERVIEW_ACK && seq==0 && current==fd && overviewCapable()){
                    long down=b.getLong(16),at=b.getLong(24),now=SystemClock.uptimeMillis();
                    if(down>agreedDown && down>0 && at>=down && now>=at && now-at<=350){
                        appStops=options;homeStops=b.getInt(12);agreements++;agreedDown=down;
                    }
                    continue;
                }
                if(action==20 && seq==0 && current==fd){
                    drag=options+","+b.getInt(12)+","+b.getLong(16)+","+b.getLong(24)+","+
                         Math.round(b.getFloat(32))+","+Math.round(b.getFloat(36))+","+
                         Math.round(b.getFloat(40))+","+Math.round(b.getFloat(44))+","+
                         Math.round(b.getFloat(48))+","+Math.round(b.getFloat(52))+","+Math.round(b.getFloat(56));
                    continue;
                }
                if(action==STOCK_STATUS && seq==0 && current==fd){
                    homeChoice=b.getInt(48)+","+b.getInt(52)+","+b.getInt(56)+","+b.getInt(60);
                    nativeHome=options+","+b.getInt(12)+","+b.getLong(16)+","+b.getLong(24)
                            +","+b.getInt(32)+","+b.getInt(36)+","+b.getInt(40)+","+b.getInt(44);
                    continue;
                }
                if(action==PREVIEW && seq==0 && current==fd) {
                    Preview p=preview;
                    if(p!=null && p.peer==fd && p.down==b.getLong(16))
                        p.ack(options,b.getLong(24),b.getInt(12));
                    continue;
                }
                if(action==RELEASE && seq==0 && current==fd) {
                    Pending p=pending;
                    if(p!=null && p.peer==fd && p.serial==b.getLong(16)){
                        long at=b.getLong(24);
                        int scheduler=b.getInt(12);
                        p.handler.post(()->p.response(at,options,scheduler));
                    }
                    continue;
                }
                if(action==RETIRE && seq==0 && current==fd) {
                    poseMask=options;
                    poseKind=b.getInt(12);
                    posePop=(int)b.getFloat(32);
                    poseError=(int)b.getFloat(36);
                    outerLast=(int)b.getFloat(40);
                    if(outerLast!=0) outerCount++;
                    sceneMask=(int)b.getFloat(56);
                    if(sceneMask==15) sceneRuns++;
                    if(b.getFloat(60)==1f) noSource++;
                    localRejected=Math.max(0,-(int)b.getFloat(44));
                    if(b.getFloat(44)>0) {
                        localRuns++;
                        localFrames=(int)b.getFloat(44);
                        localFirst=(int)b.getFloat(48);
                        localLast=(int)b.getFloat(52);
                    }
                    if(options==127) usedPose++;
                    continue;
                }
                if(action==REPORT) {
                    used=b.getInt(8);
                    timedOut=b.getInt(12);
                    holdAck=(int)b.getLong(16);
                    received=(int)b.getLong(24);
                    delivered=b.getInt(32);
                    unmatched=b.getInt(36);
                    reserved=b.getInt(40);early=b.getInt(44);
                    if((flags&CAP_GATE)!=0) deferred=b.getInt(48);
                    if((flags&CAP_EDGE_POLICY)!=0){heldEdges=b.getInt(52);lateEdges=b.getInt(56);}
                    continue;
                }
                if(action==STATE) {
                    flags=options;edgePinned=b.getInt(12);iconPinned=(int)b.getLong(16);
                    sendEdgePolicy();
                    continue;
                }
                if(action==ICON) {
                    if(current!=fd || (flags&CAP_ICON)==0 || seq!=0) {invalid++;continue;}
                    float[] bounds=new float[8];
                    for(int i=0;i<bounds.length;i++) bounds[i]=b.getFloat(32+4*i);
                    link.icons.observe(b.getLong(16),b.getLong(24),options,bounds);
                    continue;
                }
                int result=0;
                long down=b.getLong(16), time=b.getLong(24);
                float x=b.getFloat(32), y=b.getFloat(36);
                if(action==SURFACE && seq>0 && (flags&CAP_EXCLUSIVE)!=0) {
                    result=surfaceReply(options,down,time);
                } else if(action==STUB) {
                    queries++;
                    if(handoff(options,down,time)){result=ACCEPT;ceded++;}
                } else if(action==SIDE) {
                    edges++;
                    if(covers(options,y,SystemClock.uptimeMillis())) {muted++;result=ACCEPT;}
                } else if(action>=DOWN && action<=CANCEL) {
                    // Only gesture identifiers travel from Home to SystemUI.
                    // Coordinates and timing come from the SystemUI receiver.
                    if(x!=0 || y!=0) invalid++;
                    else {
                        result=feed.frames.lookup(down,time,action,b,action==DOWN?5400000L:1550000L);
                        if((result&ACCEPT)!=0) hits++;
                        else if (action==DOWN || action==CANCEL) declined++;
                        else misses++;
                    }
                } else invalid++;
                b.putInt(0,seq).putInt(4,action).putInt(8,result);
                if(Os.write(fd,packet,0,FRAME)!=FRAME) break;
            }
        } catch(Throwable t) {
            stopped="socket-"+t.getClass().getSimpleName();
        } finally {
            try {Os.close(fd);} catch(Throwable ignored) {}
            synchronized(this) {
                if (current==fd) {status=stopped;streaming=null;current=null;link.icons.detach();guard.changed();}
            }
        }
    }
    // SystemUI writes on its input looper. No network sockets, binder calls
    // or blocking writes per move. A late frame cannot move a newer sample.
    void publish(long down,long time,int action,int options,QuickstepProgress p) {
        FileDescriptor fd=streaming;
        if(fd==null || fd!=current) {
            // Compatibility with an older, still running Home during an update.
            if(current!=null) feed.frames.publish(down,time,action,options,p);
            return;
        }
        ByteBuffer b=sending;
        b.putInt(4,action).putInt(8,options).putLong(16,down).putLong(24,time);
        if((options&ACCEPT)!=0 && p!=null) QuickstepFrames.fill(b,p);
        try {
            if(Os.sendto(fd,b.array(),0,FRAME,MSG_DONTWAIT,(java.net.InetAddress)null,0)==FRAME) sent++;
            else sendMiss++;
        } catch(Throwable ignored){sendMiss++;}
        finally {java.util.Arrays.fill(b.array(),(byte)0);}
    }
    void display(int width,int height,int band) {
        FileDescriptor fd=streaming;
        if(fd==null || fd!=current) return;
        ByteBuffer b=ByteBuffer.allocate(FRAME).order(ByteOrder.nativeOrder());
        b.putInt(4,STATE).putInt(8,band).putLong(16,width).putLong(24,height);
        try {Os.sendto(fd,b.array(),0,FRAME,MSG_DONTWAIT,(java.net.InetAddress)null,0);}
        catch(Throwable ignored){sendMiss++;}
    }
    void pause(QuickstepProgress p) {
        FileDescriptor fd=current;
        if (fd==null || p.started()<=0) return;
        ByteBuffer b=ByteBuffer.allocate(FRAME).order(ByteOrder.nativeOrder());
        b.putInt(4,HOLD).putInt(8,ACCEPT|TRACKING|PAUSED);
        b.putLong(16,p.started()).putLong(24,SystemClock.uptimeMillis());
        QuickstepFrames.fill(b,p);
        try {Os.sendto(fd,b.array(),0,FRAME,MSG_DONTWAIT,(java.net.InetAddress)null,0);}
        catch(Throwable t) {invalid++;}
    }
    String report(){
        return "quick="+status+" init="+offers+","+bound+","+connections+" cap="+flags
                +" stockFeed="+beginStock+","+deliverStock+","+doneStock+","+missStock+" stockRx="+nativeHome+" choice="+homeChoice+" stockDrag="+drag
                +" holdGate="+agreements+","+appStops+","+homeStops+","+sideStops
                +" "+feed.report()+" lookup="+hits+","+misses
                +" stream="+sent+","+delivered+","+sendMiss+","+unmatched
                +" homeAck="+received+","+used+","+holdAck+","+timedOut+" duel="+edges+","+muted
                +" handoff="+queries+","+ceded+","+late+" pinEdge="+edgePinned+" pinIcon="+iconPinned
                +" pose="+offeredPose+","+acceptedPose+","+usedPose+","+poseLate
                +" poseLast="+poseMask+","+poseKind+","+posePop+","+poseError
                +" outer="+outerCount+","+outerLast
                +" localExit="+localRuns+","+localFrames+","+localFirst+","+localLast+","+localRejected
                +" readyFrames="+frameWaits+","+framePaused+","+frameUnknown+","+frameLive+","+lastWait
                +" live="+requests+","+started+","+ready+","+painted+","+previewFrames+","+previewWait+","+previewLast
                +" scene="+sceneRuns+","+sceneMask+","+noSource
                +" edgeGate="+deferred+","+permitPass
                +" surfaces="+homeAllowed+","+recentsAllowed+","+appOwned+","+unknownSurface
                +" exclusive="+exclusive+" crashGuard="+guard.state()+" edgeQueue="+(policySent && policyPeer==streaming)+","+heldEdges+","+lateEdges
                +" reserved="+proposed+","+reserved+","+early
                +" declined="+declined+" invalid="+invalid;
    }
}
