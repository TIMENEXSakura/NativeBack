package dev.local.nativeback;

import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import static dev.local.nativeback.LiftMotion.*;

/** Bottom consumer of SystemUI's own AOSP monitor. Active only when a
 * different HOME owns display 0. Never forwards these events to MiuiHome. */
final class NavigationInput {
    interface Flags {long get() throws Exception;}
    private final Endpoint link;
    private final LauncherRoute route;
    private final Shell shell;
    private final AospEdgeMonitor monitor;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final float density,slop;
    private final Flags flags;
    private final TaskShelf shelf;
    private RecentsLift runner;
    private String runnerFailure="off";
    private long down;
    private float x0,y0;
    private int task,width,height;
    private ComponentName home;
    private boolean tracking,horizontal,paused;
    private QuickstepProgress trajectory;
    private VelocityTracker velocity;
    private RecentsLift.Drag live,finishing;
    private int serial;
    private volatile int downs,claims,moves,cancels,homes,recents,previous,passes,errors;
    private volatile String action="idle";
    NavigationInput(Endpoint link,AospEdgeMonitor monitor,Flags flags) throws Exception {
        this.link=link;route=link.route;shell=link.shell;
        this.monitor=monitor;this.flags=flags;
        Context context=shell.context;
        density=context.getResources().getDisplayMetrics().density;
        slop=ViewConfiguration.get(context).getScaledTouchSlop();
        shelf=new TaskShelf(shell,route);
        link.overview.attach(flags);
        try{runner=new RecentsLift(shell,route);}
        catch(Throwable t){runnerFailure=t.getClass().getSimpleName();}
    }
    String report(){
        return "up="+downs+","+claims+","+moves+","+homes+","+recents+","+previous+","+cancels+","+passes+","+errors
                +" upState="+action+" "+(runner==null?"lift="+runnerFailure:runner.report())+" "+shelf.report();
    }
    boolean event(MotionEvent e,int w,int h,boolean allowed) {
        if(link.overview.visible())return true;
        if(!route.separate())return false;
        try {
            int a=e.getActionMasked();
            if(shelf.visible())return true; // The focused task shelf gets its own touch stream.
            if(a==MotionEvent.ACTION_DOWN) {
                if(down!=0)cancel();
                if(e.getRawY()<h-29*density || e.getRawY()>=h)return false;
                if(!allowed || e.getPointerCount()!=1 || !e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)
                        || (e.getToolType(0)!=MotionEvent.TOOL_TYPE_FINGER &&
                            e.getToolType(0)!=MotionEvent.TOOL_TYPE_UNKNOWN)) return true;
                if(finishing!=null || !HomePolicy.allowBottom(flags.get()) || !shell.idle()) {
                    passes++;action="policy";return true;
                }
                home=route.target();
                task=shell.liftedTask(home);
                if(task==0){passes++;action="window";return true;}
                width=w;height=h;x0=e.getRawX();y0=e.getRawY();
                down=e.getDownTime();downs++;serial++;
                trajectory=new QuickstepProgress(w,h,density,slop,h);
                velocity=VelocityTracker.obtain();
                velocity.addMovement(e);
                trajectory.event(down,e.getEventTime(),a,x0,y0,0f);
                monitor.batching(false);
                main.postDelayed(timeout,6400);
                action="pending";return true;
            }
            if(down==0)return false;
            if(e.getDownTime()!=down || e.getPointerCount()!=1 || !allowed ||
                    (a!=MotionEvent.ACTION_UP && a!=MotionEvent.ACTION_MOVE) ||
                    width!=w || height!=h || !home.equals(route.target())) {
                cancel();return true;
            }
            velocity.addMovement(e);velocity.computeCurrentVelocity(1);
            float dx=e.getRawX()-x0,up=y0-e.getRawY(),speed=velocity.getYVelocity();
            if(!tracking) {
                if(a==MotionEvent.ACTION_UP){clear();return true;}
                if(Math.max(Math.abs(dx),Math.abs(up))<=slop)return true;
                horizontal=Math.abs(dx)>Math.abs(up)*1.45f;
                if(!horizontal && (up<=0 || up<=Math.abs(dx))) {passes++;clear();return true;}
                if(!route.valid(home) || shell.liftedTask(home)!=task || !HomePolicy.allowBottom(flags.get())) {
                    passes++;clear();return true;
                }
                if(!monitor.claim(e)){passes++;clear();return true;}
                tracking=true;
                claims++;
                if(!horizontal && task>0 && runner!=null)live=runner.drag(home,task,w,h,down);
                action=horizontal?"switch":"tracking";
            }
            if(!horizontal) {
                int bits=trajectory.event(down,e.getEventTime(),a,e.getRawX(),e.getRawY(),speed);
                if(bits==0){cancel();return true;}
                paused=(bits&QuickstepProgress.PAUSED)!=0;
                if(live!=null)live.move(LiftMotion.shift(up-trajectory.removedSlop,w,h),dx);
                main.removeCallbacks(pause);
                int delay=trajectory.timerDelay(SystemClock.uptimeMillis());
                if(delay>=0 && a==MotionEvent.ACTION_MOVE)main.postDelayed(pause,delay);
                if(paused)action="hold";
                else action="tracking";
            }
            if(a==MotionEvent.ACTION_UP) {
                int result=LiftMotion.result(up,dx,speed,density,paused,horizontal);
                if(!route.valid(home) || !HomePolicy.allowBottom(flags.get())) result=CANCEL;
                end(result);
            } else moves++;
            return true;
        } catch(Throwable error) {
            action="input-"+error.getClass().getSimpleName();
            errors++;reset();
            if(errors>=3)route.fault("input",error);
            return true;
        }
    }
    private final Runnable timeout=()->{if(down!=0)cancel();};
    private final Runnable pause=new Runnable(){
        public void run(){
            if(down==0 || trajectory==null || horizontal)return;
            if(trajectory.tick(SystemClock.uptimeMillis())) {paused=true;action="hold";}
            else {
                int delay=trajectory.timerDelay(SystemClock.uptimeMillis());
                if(delay>0)main.postDelayed(this,delay);
            }
        }
    };
    private void end(int choice){
        int stamp=serial,source=task;
        ComponentName selected=home;
        RecentsLift.Drag current=live;
        clear();
        if(choice==CANCEL){cancels++;action="cancel";}
        if(current==null){complete(stamp,source,selected,choice,false);return;}
        finishing=current;
        current.release(choice,ok->main.post(()->{
            if(finishing!=current)return;
            finishing=null;
            complete(stamp,source,selected,choice,ok);
        }));
    }
    private void complete(int stamp,int source,ComponentName selected,int choice,boolean wentHome){
        if(choice==CANCEL || stamp!=serial || !route.valid(selected))return;
        try {
            if(!HomePolicy.allowBottom(flags.get())){action="policy";return;}
            int now=shell.liftedTask(selected);
            if(!wentHome && now!=source && now>=0){passes++;action="changed";return;}
            if(choice==OVERVIEW) {
                recents++;action="overview";
                if(!link.overview.separate(selected,source))shelf.show(selected);
            } else if(choice==PREVIOUS) {
                previous++;action="previous";shelf.previous(source,selected);
            } else if(choice==HOME) {
                homes++;
                if(!wentHome){
                    action="homeIntent";
                    shell.context.startActivity(LauncherRoute.homeIntent().setComponent(selected));
                } else action="home";
            }
        } catch(Throwable e){errors++;action="complete-"+e.getClass().getSimpleName();}
    }
    private void clear(){
        main.removeCallbacks(pause);main.removeCallbacks(timeout);
        if(velocity!=null)velocity.recycle();
        velocity=null;trajectory=null;live=null;home=null;
        tracking=horizontal=paused=false;down=0;
        try{monitor.batching(true);}catch(Throwable ignored){}
    }
    private void cancel(){
        if(tracking)cancels++;
        if(live!=null)live.cancel();
        clear();
    }
    void interruptInput() {
        if(down!=0)cancel();
    }
    void reset() {
        serial++;
        if(finishing!=null){finishing.cancel();finishing=null;}
        if(down!=0)cancel();
        link.overview.reset();
        shelf.dismiss();
    }
}
