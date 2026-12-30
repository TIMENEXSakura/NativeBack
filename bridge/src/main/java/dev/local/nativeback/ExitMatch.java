package dev.local.nativeback;

/** Pairs the PREPARE and real CLOSE only on the tested full-screen display. */
final class ExitMatch {
    static final int PREDICTIVE=0x20000, WALLPAPER=2;
    private ExitMatch(){}
    static boolean leashes(int inner,int outer){
        return inner>0 && outer>0 && inner!=outer;
    }
    static boolean full(int count,int type,int roots){
        return (count>=2 && count<=8) && (type==2 || type==4) && roots==1;
    }
    static boolean bounds(int w,int h,int left,int top,int width,int height,int start,int end){
        return w>=320 && h>w && h<=16384 && left==0 && top==0 && width==w && height==h
                && (start==-1 || start==0) && (end==-1 || end==0);
    }
    // Xiaomi's element remains in the original transition for its launcher.
    static boolean element(int flags,int mode,int id,int app,int home,int w,int h,int sw,int sh) {
        return flags==0x80000000 && (mode==2 || mode==4) && id>0 && id!=app && id!=home
                && w>0 && h>0 && w<=sw && h<=sh;
    }
    // Keep a full-screen embedded activity with its parent task.
    static boolean embedded(int flags,int mode,int ownerMode,boolean sameParent,
                            int ownerTask,int activityTask,int display) {
        return (flags & (PREDICTIVE|0x600))==(PREDICTIVE|0x600)
                && (flags & (WALLPAPER|32|256|0x40000|0x80000000))==0
                && mode==ownerMode && (mode==2 || mode==4) && display==0
                && ownerTask>0 && (activityTask>0?activityTask==ownerTask:sameParent);
    }
    static boolean layer(boolean home,int expected,int actual,int expectedTask,int task,
                         int mode,int flags) {
        return expected>0 && expected==actual && expectedTask>0 && expectedTask==task
                && (flags&PREDICTIVE)!=0 && (flags&(2|32|256|0x40000|0x80000000))==0
                && (home?(mode==1 || mode==3):(mode==2 || mode==4));
    }
}
