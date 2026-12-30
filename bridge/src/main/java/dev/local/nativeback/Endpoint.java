package dev.local.nativeback;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;

/** Connect the two running SystemUI objects after verifying their interfaces. */
final class Endpoint {
    private final ClassLoader systemUiLoader;
    Endpoint(ClassLoader loader){systemUiLoader=loader;}
    private final Handler timer=new Handler(Looper.getMainLooper());
    final AtomicInteger resets=new AtomicInteger(), recovered=new AtomicInteger();
    final IconTargets icons=new IconTargets();
    volatile LaunchTracker launcher;
    final LauncherRoute route=new LauncherRoute(this);
    final QuickstepLink quick=new QuickstepLink(this);
    final OverviewController overview=new OverviewController(this);
    volatile Method reset;
    volatile TargetRouting routing;
    volatile Shell shell;
    volatile String fault="none";
    private volatile Object edge;
    private volatile EdgeInput input;
    private volatile boolean cleared;
    private volatile boolean statusReceiver;
    // Only an app signed with this module's key may query its local capabilities.
    // Return bit flags and module version only. No task, package or input data.
    private void registerStatus(android.content.Context context){
        if(statusReceiver)return;
        String action=AppPolicy.MODULE+".QUERY_STATUS";
        try{
            context.registerReceiver(new android.content.BroadcastReceiver(){
                @Override public void onReceive(android.content.Context c,android.content.Intent request){
                    if(!isOrderedBroadcast() || !action.equals(request.getAction()))return;
                    // Reflect a just-saved setting before the next physical DOWN. This
                    // receiver accepts only callers with the private signature permission.
                    Shell host=shell;
                    if(cleared && host!=null && input!=null && "none".equals(fault)) {
                        try { host.enabled(); } catch(Exception unavailable) { return; }
                    }
                    int bits=quick.capabilities();
                    if(cleared && input!=null && "none".equals(fault))bits|=RuntimeFlags.GESTURE;
                    if(route.separate())bits|=RuntimeFlags.SEPARATE;
                    setResult(BuildConfig.VERSION_CODE,Integer.toString(bits),null);
                }
            },new android.content.IntentFilter(action),AppPolicy.MODULE+".permission.READ_STATUS",
                    timer,android.content.Context.RECEIVER_EXPORTED);
            statusReceiver=true;
        }catch(RuntimeException unsupported){ /* Status reporting is optional. */ }
    }

    volatile int samples,starts,moves,commits,cancels,refused,prepared,actualType=-1,peak,timeouts;
    volatile int left,right;
    volatile int empty, retries, restored, continuity, largestJump;
    volatile boolean active;
    volatile int ownerSide=-1;
    volatile long releaseTime;
    volatile String placement="stock";
    volatile int mirroredPages, mirroredTasks, mirrorFrames;

    boolean ownsBack() {
        if(shell==null || ownerSide<0 || !"none".equals(fault)) return false;
        if(active) return true;
        long elapsed=android.os.SystemClock.uptimeMillis()-releaseTime;
        return releaseTime>0 && elapsed>=0 && elapsed<440 && (actualType==1 || actualType==2 || actualType==3);
    }
    void onPostCommitFrame(android.animation.ValueAnimator animator,int type) {
        EdgeInput current=input;
        if(current!=null) current.onPostCommitFrame(animator,type);
    }
    boolean mirror() {
        return ownsBack() && ownerSide==1 && shell.mirror && !"unavailable".equals(placement);
    }

    synchronized void attach(Object controller) {
        if (shell!=null || controller==null || reset==null || !"none".equals(fault)) return;
        try {
            Shell next=new Shell(controller,icons,quick,route);
            registerStatus(next.context);
            int before=resets.get();
            reset.invoke(next.background);
            if (resets.get()<=before) throw new IllegalStateException("status bar guard");
            shell=next;
            new Thread(() -> {
                try {
                    if (!next.preflight(systemUiLoader)) return;
                    cleared=true;
                    timer.post(this::wire);
                } catch(Throwable t) { failure("preflight",t); }
            },"NativeBackCheck").start();
        } catch (Throwable t) { failure("attach",t); }
    }

    synchronized void edge(Object handler) {
        if (edge!=null || handler==null) return;
        try {
            if (Shell.field(handler,"mMainDisplayId").getInt(handler)!=0) return;
            edge=handler;
            timer.post(this::wire);
        } catch(Throwable t) { failure("edge",t); }
    }

    private void wire() {
        if (!cleared || edge==null || shell==null || input!=null || !"none".equals(fault)) return;
        try {
            input=new EdgeInput(this,edge);
            input.install();
            quick.inputInstalled();
        } catch(Throwable t) { failure("wire",t); }
    }

    void failure(String where,Throwable t) {
        if(t instanceof InvocationTargetException && t.getCause()!=null) t=t.getCause();
        StringBuilder s=new StringBuilder(where).append("-").append(t.getClass().getSimpleName());
        StackTraceElement[] stack=t.getStackTrace();
        for (int i=0;i<Math.min(4,stack.length);i++) {
            s.append("/").append(stack[i].getClassName()).append(".").append(stack[i].getMethodName())
                    .append("@").append(stack[i].getLineNumber());
        }
        fault=s.toString();
        Log.w("NativeBack",fault,t);
        timer.post(() -> { if(input!=null) input.dispose(); });
    }

    void dump(PrintWriter out) {
        Shell current=shell;
        out.println("    NativeBack v"+BuildConfig.VERSION_CODE+" shell="+(current!=null)+" edge="+(edge!=null)
                +" samples="+samples+" starts="+starts+" moves="+moves
                +" committed="+commits+" cancelled="+cancels+" refused="+refused+" timeouts="+timeouts
                +" prepared="+prepared+" actualType="+actualType+" peak="+peak
                +" active="+active+" resets="+resets.get()+" recovered="+recovered.get()
                +" "+route.report()+" "+overview.report()+" interop="+(current!=null && current.interop)+" mode="+(current==null?"off":current.mode)
                +" allowed="+(current==null?"none":current.reason)
                +" sides="+left+","+right+" empty="+empty+" retry="+retries+" restored="+restored
                +" anchors="+continuity+" jump="+largestJump
                +" placement="+placement+" mirrors="+mirroredPages+","+mirroredTasks+","+mirrorFrames
                +" callbacks="+(current==null?"off":current.appGestures+","+current.shellProgress)
                +" homeRunner="+(current!=null && current.homeRunner)
                +" "+(current==null?"home=off":current.homeReport()+" "+current.openingReport())
                +" "+(routing==null?"routes=none":routing.report())
                +" "+quick.report()
                +" "+icons.report()+" "+(launcher==null?"iconWM=unsupported":launcher.report())
                +" matches="+Shape.resolved.get()+"/"+Shape.renamed.get()
                +" "+(input==null?"input=off":input.report())+" fault="+fault);
    }
}
