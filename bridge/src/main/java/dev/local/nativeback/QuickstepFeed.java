package dev.local.nativeback;

import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import java.lang.reflect.Method;
import static dev.local.nativeback.QuickstepProgress.*;

/** Runs on the looper of the primary SystemUI gesture receiver. */
final class QuickstepFeed {
    private final Endpoint link;
    private final QuickstepLink bridge;
    final QuickstepFrames frames=new QuickstepFrames();
    private volatile int downs,moves,home,held,cancels,pauses,errors,passes;
    volatile String source="pending";
    private Method eventDisplay;
    private Handler handler;
    private QuickstepProgress progress;
    private OverviewController.Swipe overview;
    private volatile int duplicates;
    private VelocityTracker velocity;
    private long current;
    private int band,height,width;
    private volatile long bounds;
    private final Point size=new Point();
    private long alarmAt;
    private final Runnable pauseAlarm=this::onAlarm;
    QuickstepFeed(Endpoint link,QuickstepLink bridge){this.link=link;this.bridge=bridge;}
    void display(int x,int y,int pixels) {
        if(x<320 || y<320 || x>16384 || y>16384 || pixels<20 || pixels>200) return;
        long value=((long)x<<32)|((long)y<<16)|pixels;
        if(value==bounds) return;
        bounds=value;
        bridge.display(x,y,pixels);
    }

    void install() throws Exception {
        eventDisplay=android.view.InputEvent.class.getMethod("getDisplayId");
        source="SystemUI";
    }
    private void onAlarm() {
        alarmAt=0;
        try {
            QuickstepProgress p=progress;
            if(p==null || current==0) return;
            if(bridge.guard.paused()){stop(current,true);return;}
            if(p.tick(SystemClock.uptimeMillis())) {
                pauses++;bridge.pause(p);
                if(overview!=null)overview.prepare();
            }
            else scheduleAlarm();
        } catch(Throwable t){errors++;}
    }
    private void scheduleAlarm() {
        long now=SystemClock.uptimeMillis();
        int delay=progress.timerDelay(now);
        if(delay<0 || alarmAt!=0) return;
        alarmAt=now+delay;
        handler.postAtTime(pauseAlarm,alarmAt);
    }
    private void stop(long time,boolean expired) {
        if(overview!=null){overview.end(false);overview=null;}
        current=0;
        alarmAt=0;
        if(handler!=null) {
            handler.removeCallbacks(pauseAlarm);
            if(expired) handler.postDelayed(()->frames.expire(time),110);
        }
        if(velocity!=null) {velocity.recycle();velocity=null;}
        if(progress!=null) progress.reset();
    }
    /** Filter before obtaining a tracker. Do not keep MotionEvent instances. */
    void event(MotionEvent e) {
        try {
            if(link.shell==null || eventDisplay==null || !"none".equals(link.fault)) return;
            if(bridge.guard.paused() || link.route.separate()) {
                if(current!=0)stop(current,true);
                return;
            }
            int action=e.getActionMasked();
            if(action!=DOWN && current==0) return;
            long id=e.getDownTime();
            if(action!=DOWN && current!=id) return;
            if(!e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) || (int)eventDisplay.invoke(e)!=0) return;
            if(action==DOWN) {
                if(current!=0 && current==id){duplicates++;return;}
                if(current!=0) {
                    bridge.publish(current,e.getEventTime(),CANCEL,QuickstepProgress.TERMINAL,null);
                    stop(current,true);
                }
                if(e.getPointerCount()!=1 || (e.getToolType(0)!=MotionEvent.TOOL_TYPE_FINGER
                        && e.getToolType(0)!=MotionEvent.TOOL_TYPE_UNKNOWN)) return;
                Shell shell=link.shell;
                var dm=shell.context.getResources().getDisplayMetrics();
                long screen=bounds;
                if(screen==0) {
                    shell.context.getSystemService(DisplayManager.class).getDisplay(0).getRealSize(size);
                    display(size.x,size.y,Math.round(29*dm.density));
                    screen=bounds;
                }
                width=(int)(screen>>>32);
                height=(int)(screen>>>16)&65535;
                band=(int)screen&65535;
                if(e.getRawY()<height-band || e.getRawY()>=height) return;
                int origin=shell.bottomSource(width,height);
                if(origin==0) {
                    bridge.publish(id,e.getEventTime(),DOWN,0,null);
                    passes++;
                    if(handler==null) handler=new Handler(Looper.myLooper());
                    handler.postDelayed(()->frames.expire(id),100);
                    return;
                }
                if(handler==null || handler.getLooper()!=Looper.myLooper()) handler=new Handler(Looper.myLooper());
                int slop=ViewConfiguration.get(shell.context).getScaledTouchSlop();
                progress=new QuickstepProgress(width,height,dm.density,slop,height,shell.force);
                velocity=VelocityTracker.obtain();
                current=id;
                overview=link.overview.swipe(id,width,height,dm.density);
                downs++;
            }
            if(progress==null || current!=id) return;
            if(e.getPointerCount()!=1 || (action!=DOWN && action!=MOVE && action!=UP)) action=CANCEL;
            velocity.addMovement(e);
            velocity.computeCurrentVelocity(1);
            // InputEventReceiver and Quickstep's batched receiver can consume
            // the same hardware sample on different vsync boundaries.
            if(action==MOVE) {
                float offsetX=e.getRawX()-e.getX(),offsetY=e.getRawY()-e.getY();
                for(int i=0;i<e.getHistorySize();i++)
                    point(id,e.getHistoricalEventTime(i),MOVE,e.getHistoricalX(i)+offsetX,
                            e.getHistoricalY(i)+offsetY,velocity.getYVelocity());
            }
            int flags=point(id,e.getEventTime(),action,e.getRawX(),e.getRawY(),velocity.getYVelocity());
            if(action==UP || action==CANCEL || flags==0) stop(id,true);
            else scheduleAlarm();
        } catch(Throwable t){
            errors++;
            source="feed-"+t.getClass().getSimpleName();
            try {
                if(current!=0)bridge.publish(current,e.getEventTime(),CANCEL,QuickstepProgress.TERMINAL,null);
                stop(current,true);
            } catch(Throwable ignored) {}
        }
    }
    private int point(long id,long time,int action,float x,float y,float speed) {
        boolean was=progress.isPaused();
        int flags=progress.event(id,time,action,x,y,speed);
        boolean alternate=overview!=null && action==MOVE && (flags&TRACKING)!=0;
        bridge.publish(id,time,action,alternate?flags|QuickstepLink.OVERVIEW_ELIGIBLE:flags,progress);
        if(!was && progress.isPaused()) {
            pauses++;bridge.pause(progress);
            if(overview!=null)overview.prepare();
        }
        if(overview!=null && (action==UP || action==CANCEL || flags==0)){
            boolean open=action==UP && (flags&PAUSED)!=0 &&
                    LiftMotion.result(progress.lift,progress.dx,speed,overview.density,true,false)==LiftMotion.OVERVIEW;
            overview.end(open);overview=null;
        }
        if(action==MOVE && (flags&TRACKING)!=0) moves++;
        if(action==UP && (flags&TRACKING)!=0) {
            if((flags&PAUSED)!=0) held++; else home++;
        }
        if(action==CANCEL) cancels++;
        return flags;
    }
    String report(){
        return "feed="+source+" bottom="+downs+","+moves+","+home+","+held+","+cancels
                +" duplicateDowns="+duplicates
                +" paused="+pauses+" passed="+passes+" feedErrors="+errors;
    }
}
