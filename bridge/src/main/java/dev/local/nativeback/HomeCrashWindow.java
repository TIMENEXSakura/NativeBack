package dev.local.nativeback;

/** A newest-first stream of process exits. Ignore helpers, stop at any normal main-process exit. */
final class HomeCrashWindow {
    static final long WINDOW_MS = 60_000;
    private final long earliest, now;
    private final String target;
    private int pid;
    private long first;
    private boolean ended;

    HomeCrashWindow(long since, long now){this(AppPolicy.HOME,since,now);}
    HomeCrashWindow(String process,long since,long now){
        target=process;
        this.now=now;
        earliest=Math.max(since, now-WINDOW_MS);
    }
    boolean add(String process,int user,int id,long when,boolean crash){
        if(ended || user!=0 || !target.equals(process))return false;
        if(!crash || id<=0 || when<=0 || when<earliest || when>now || (first>0 && when>first)){
            ended=true;
            return false;
        }
        if(first==0){first=when;pid=id;return false;}
        if(id==pid)return false;
        ended=true;
        return true;
    }
}
