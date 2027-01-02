package dev.local.nativeback;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Runs only in SystemUI. Exit history is read off the UI and gesture loopers.
 * Keep independent consecutive-crash windows for the two main processes.
 * Neither a timeout, ANR, force stop nor a socket error counts as a crash.
 */
final class HomeCrashGuard {
    private final ScheduledThreadPoolExecutor reader=new ScheduledThreadPoolExecutor(1,r->{
        Thread t=new Thread(r,"NativeBackExits");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private final QuickstepLink link;
    private Context context;
    private SharedPreferences stateFile;
    private long since, installed;
    private volatile int reason;
    private volatile String state="waiting";
    private int generation;

    HomeCrashGuard(QuickstepLink link){
        this.link=link;
        reader.setKeepAliveTime(12,TimeUnit.SECONDS);
        reader.allowCoreThreadTimeOut(true);
    }
    int reason(){return reason;}
    boolean paused(){return reason!=0;}
    String state(){return state;}

    // Store the cause, module installation and explicit resume time only.
    // Never edit the user's saved gesture preferences in response to a crash.
    synchronized boolean attach(Context c,long installation,boolean resume){
        context=c;
        generation++;
        installed=installation;
        since=installation;
        int prior=0;
        try {
            if(AppPolicy.UI.equals(c.getPackageName())) {
                stateFile=c.createDeviceProtectedStorageContext()
                        .getSharedPreferences("dev.local.nativeback.input_guard_v1",Context.MODE_PRIVATE);
                if(stateFile.getLong("installation",0)==installation){
                    prior=stateFile.getInt("reason",0)&RuntimeFlags.SAFE;
                    since=Math.max(since,stateFile.getLong("since",0));
                }
            }
        }catch(RuntimeException ignored){stateFile=null;}
        long now=System.currentTimeMillis();
        if(since>now)since=installation;
        if(resume){
            since=Math.max(installation,now);
            prior=0;
        }
        if(prior==0){
            if(crashed(c,AppPolicy.UI,since,now))prior|=RuntimeFlags.SAFE_UI;
            if(crashed(c,AppPolicy.HOME,since,now))prior|=RuntimeFlags.SAFE_HOME;
        }
        record(prior);
        return !paused();
    }
    private void record(int cause){
        reason=cause;
        state=cause==0?"ok":cause==RuntimeFlags.SAFE_UI?"safe-ui":
                cause==RuntimeFlags.SAFE_HOME?"safe-home":"safe-both";
        if(stateFile!=null)try{
            stateFile.edit().putLong("installation",installed).putLong("since",since)
                    .putInt("reason",cause).apply();
        } catch(RuntimeException ignored){}
    }
    static boolean isCrash(int reason){
        return reason==ApplicationExitInfo.REASON_CRASH || reason==ApplicationExitInfo.REASON_CRASH_NATIVE;
    }
    private static boolean crashed(Context context,String process,long since,long now){
        try{
            var am=context.getSystemService(ActivityManager.class);
            HomeCrashWindow chain=new HomeCrashWindow(process,since,now);
            for(ApplicationExitInfo exit:am.getHistoricalProcessExitReasons(process,0,32)){
                if(chain.add(exit.getProcessName(),exit.getRealUid()/100000,exit.getPid(),
                        exit.getTimestamp(),isCrash(exit.getReason())))return true;
            }
        }catch(RuntimeException inaccessible){ /* Missing evidence cannot trip the guard. */ }
        return false;
    }
    synchronized void changed(){
        if(context==null || paused())return;
        int ticket=++generation;
        for(long delay:new long[]{300,1900})reader.schedule(()->inspect(ticket),delay,TimeUnit.MILLISECONDS);
    }
    private void inspect(int ticket){
        long cutoff;
        Context c;
        synchronized(this){
            if(ticket!=generation || paused())return;
            cutoff=since;c=context;
        }
        if(!crashed(c,AppPolicy.HOME,cutoff,System.currentTimeMillis()))return;
        synchronized(this){
            if(ticket!=generation || paused())return;
            record(RuntimeFlags.SAFE_HOME);
        }
        link.pauseForSafety();
    }
}
