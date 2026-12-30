package dev.local.nativeback;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** SystemUI. A reconnect schedules an exit-history read. Socket errors are never crash evidence. */
final class HomeCrashGuard {
    private static final ComponentName FORCE=new ComponentName(AppPolicy.MODULE,Stage.ForceV8.class.getName());
    private final ScheduledThreadPoolExecutor reader=new ScheduledThreadPoolExecutor(1,r->{
        Thread t=new Thread(r,"NativeBackHomeExits");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private final QuickstepLink link;
    private volatile Context context;
    private long since, installed;
    private boolean enabled, known;
    private volatile String state="waiting";
    private int generation;

    HomeCrashGuard(QuickstepLink link){
        this.link=link;
        reader.setKeepAliveTime(12,TimeUnit.SECONDS);
        reader.allowCoreThreadTimeOut(true);
    }
    synchronized void attach(Context c,long installation) {
        context=c;
        installed=installation;
        since=installation;
    }
    synchronized void policy(boolean active) {
        if(context==null || (known && active==enabled))return;
        if(known && active)since=System.currentTimeMillis();
        known=true;
        enabled=active;
        generation++;
        if(active){state="watch";changed();}
        else if(!"tripped".equals(state))state="off";
    }
    synchronized void changed() {
        if(context==null || !enabled)return;
        int current=++generation;
        for(long delay:new long[]{220,1700}){
            reader.schedule(()->inspect(current),delay,TimeUnit.MILLISECONDS);
        }
    }
    String state(){return state;}
    private void inspect(int current){
        long cutoff;
        synchronized(this) {
            if(!enabled || current!=generation)return;
            cutoff=since;
        }
        try {
            long manual=VisualOptions.enabledAt();
            long now=System.currentTimeMillis();
            if(manual>0 && manual<=now)cutoff=Math.max(manual,cutoff);
            HomeCrashWindow chain=new HomeCrashWindow(cutoff,now);
            var am=context.getSystemService(ActivityManager.class);
            for(ApplicationExitInfo exit:am.getHistoricalProcessExitReasons(AppPolicy.HOME,0,24)){
                int r=exit.getReason();
                if(!chain.add(exit.getProcessName(),exit.getRealUid()/100000,exit.getPid(),
                        exit.getTimestamp(),r==ApplicationExitInfo.REASON_CRASH ||
                        r==ApplicationExitInfo.REASON_CRASH_NATIVE))continue;
                synchronized(this) {
                    if(!enabled || current!=generation || VisualOptions.enabledAt()!=manual)return;
                    PackageManager pm=context.getPackageManager();
                    if(pm.getPackageInfo(AppPolicy.MODULE,0).lastUpdateTime!=installed ||
                            !LauncherRoute.flag(context,Stage.VerifiedV4.class) ||
                            !LauncherRoute.flag(context,Stage.ForceV8.class))return;
                    pm.setComponentEnabledSetting(FORCE,PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP);
                    state="tripped";
                }
                link.configureEdge(false);
                return;
            }
            synchronized(this){if(current==generation)state="ok";}
        } catch(Exception unavailable) {
            state="read-"+unavailable.getClass().getSimpleName();
        }
    }
}
