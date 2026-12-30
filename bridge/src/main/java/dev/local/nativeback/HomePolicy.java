package dev.local.nativeback;

/** Only the actual HOME role on user 0 selects a different navigation path. */
final class HomePolicy {
    static final String STOCK="com.miui.home";
    private HomePolicy() {}
    // HOME is a root task. Immediately after changing launchers, its base
    // can still be the old HOME. The registered filter matches topActivity.
    static boolean stockTarget(String top,String base){
        return STOCK.equals(top!=null?top:base);
    }
    static boolean independent(boolean opted,boolean global,boolean primary,
                               String holder,String resolved,boolean healthy) {
        return primary && healthy && global && opted && resolved!=null
                && !resolved.isEmpty() && resolved.equals(holder)
                && !"android".equals(resolved) && !"com.android.settings".equals(resolved)
                && !"com.android.systemui".equals(resolved) && !STOCK.equals(resolved);
    }
    static boolean protect(boolean enabled,boolean justSwitched,boolean wasGestural,long sinceSwitch) {
        return enabled && wasGestural && (justSwitched || (sinceSwitch>=0 && sinceSwitch<=2300));
    }
    static boolean validDisplayTask(int user,int display,int window,int kind,int id) {
        return user==0 && display==0 && window==1 && (kind==1 || kind==2) && id>0;
    }
    static boolean allowBottom(long flags) {
        // QuickStepContract on Android 17. Hidden navigation bars do not
        // suppress the bottom edge in an immersive landscape application.
        final long unavailable=1L|4L|8L|64L|128L|256L|512L|2048L|16384L|
                (1L<<21)|(1L<<27)|(1L<<30)|(1L<<31)|(1L<<35)|(1L<<37);
        return (flags&unavailable)==0;
    }
}
