package dev.local.nativeback;

/** Only the HOME workspace or its overview surface gets the host gesture stream.
 * Package identity alone is not enough. Launcher settings remain SystemUI targets. */
final class LauncherSurface {
    static final int APP=0, HOME=1, OVERVIEW=2;
    private LauncherSurface() {}

    static int resolve(String pkg,String cls,int user,int display,int type,
                       boolean homeComponent,boolean recentsComponent){
        if(user!=0 || display!=0 || !AppPolicy.HOME.equals(pkg) || cls==null
                || GestureRules.launcherSettings(pkg,cls))return APP;
        if(recentsComponent || type==3)return OVERVIEW;
        if(homeComponent || type==2)return HOME;
        return APP;
    }
}
