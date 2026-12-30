package dev.local.nativeback;

/** Restrict scrubbing to the already visible portion of one real open. */
final class OpeningMotion {
    static final int HOLD_MS=2250,MERGE_MS=180;
    static boolean pair(int entering,int leaving,long task,long other,int count) {
        return count==2 && entering==1 && (leaving==2 || leaving==4)
                && (task>>>32)==1 && (int)task>0 && (other==0 || task==other);
    }
    static boolean stableDisplay(int mode,int display,int start,int end,int current) {
        if(display!=0 || current<0 || current>3 || end!=current)return false;
        // A new activity may have no rotation at the start of OPEN.
        // Never treat a known rotation change as an ordinary page gesture.
        return start==end || (mode==1 && start==-1);
    }
    static float seek(float initial,float visible,float progress) {
        if(!Float.isFinite(progress) || progress<=0) return visible;
        if(progress>=1) return initial;
        return visible+(initial-visible)*progress;
    }
    static boolean ongoing(long age,long afterRelease) {
        return age>=0 && age<HOLD_MS && afterRelease<MERGE_MS;
    }
    static boolean usable(float initial,float visible,float goal) {
        if(!Float.isFinite(initial) || !Float.isFinite(visible) || !Float.isFinite(goal)
                || Math.max(Math.abs(initial),Math.max(Math.abs(visible),Math.abs(goal)))>=65536) return false;
        float span=Math.abs(initial-goal);
        float tolerance=span*.1f+.001f;
        return visible>=Math.min(initial,goal)-tolerance && visible<=Math.max(initial,goal)+tolerance;
    }
}
