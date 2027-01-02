package dev.local.nativeback;

/** Only the workspace and overview can retain the physical bottom stream.
 * Their side gestures use the same SystemUI path as apps when forced. */
final class LauncherSurface {
    static final int APP=0, HOME=1, OVERVIEW=2;
    private LauncherSurface() {}

    // A previous version of the launcher process may still send surface queries
    // for its side recognizer (source 1) while SystemUI is being reloaded.
    static boolean bottomRequest(int source,long down,long time){
        return source==0 && down>0 && time>=down;
    }
    static boolean systemEdge(int surface,boolean forced,boolean separate){
        return forced && !separate && (surface==HOME || surface==OVERVIEW);
    }

    static boolean canConfirm(boolean forced,boolean separate,long task){
        return forced && !separate && (task >>> 32)==1 && (int)task>=0;
    }

    static int resolve(String pkg,String cls,int user,int display,int type,
                       boolean homeComponent,boolean recentsComponent){
        if(user!=0 || display!=0 || !AppPolicy.HOME.equals(pkg) || cls==null
                || GestureRules.launcherSettings(pkg,cls))return APP;
        if(recentsComponent || type==3)return OVERVIEW;
        if(homeComponent || type==2)return HOME;
        return APP;
    }
}
