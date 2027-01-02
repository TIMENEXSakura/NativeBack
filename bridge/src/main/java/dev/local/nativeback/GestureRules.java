package dev.local.nativeback;

/** Pure portion of the AOSP edge gesture entry test. */
final class GestureRules {
    private GestureRules() {}
    static final int WAIT=0, CLAIM=1, DROP=2;

    // The caller supplies the focused root task, never the list of visible windows.
    static boolean freeformEdge(int display,int windowMode,int kind,boolean focused,boolean visible) {
        return display==0 && windowMode==5 && kind==1 && focused && visible;
    }

    static boolean sameFreeform(long initial,long current,boolean stillFreeform,boolean samePage) {
        return initial!=0 && initial==current && stillFreeform && samePage;
    }

    // HyperOS QuickStepContract: 512 = keyguard occluded, 64 = keyguard visible.
    static boolean lockEdgeFlags(long flags) {
        return (flags & 512L)!=0 && (flags & (1L|4L|8L|2048L|32768L))==0;
    }
    static boolean lockWindow(int display,int kind,int mode,boolean visible,boolean focused,
                              boolean launcher,boolean forced,boolean interactive) {
        return display==0 && kind==1 && mode==1 && visible && focused && !launcher && forced && interactive;
    }
    static final int NOTIFICATIONS=1,CONTROLS=2;
    static int expandedPanel(long state){
        // On this ROM Control Center lacks the AOSP QS bit. The two Xiaomi
        // expansion bits were observed independently on the installed build.
        if((state & (8L|32768L))!=0)return 0;
        if((state & ((1L<<60)|2048L))!=0)return CONTROLS;
        if((state & ((1L<<61)|4L))!=0)return NOTIFICATIONS;
        return 0;
    }
    static int direction(float inward, float vertical, float slop, long age, int pointers) {
        if (!Float.isFinite(inward) || !Float.isFinite(vertical) || slop<=0
                || pointers!=1 || age<0 || age>250 || inward < -slop) return DROP;
        // Match the panel's 2:1 vertical limit with some headroom. A small
        // initial downward wobble should not permanently veto a later pull.
        if(vertical>0){
            if(inward>slop && vertical<=1.6f*inward)return CLAIM;
            if(vertical>2.25f*slop && vertical>1.9f*Math.max(0f,inward))return DROP;
            return WAIT;
        }
        if(-vertical>slop && -vertical>inward)return DROP;
        return inward>slop && inward> -vertical ? CLAIM : WAIT;
    }

    // QuickStepContract on the pinned build treats a hidden navigation bar
    // as a blanket denial. Immersive landscape still has real side edges.
    static long edgeFlags(long flags,int width,int height) {
        final long navBarHidden=2L;
        return width>height && height>0 ? flags & ~navBarHidden : flags;
    }
    static long edgeFlags(long flags,int width,int height,boolean force) {
        return force && width>0 && height>0 ? flags & ~2L : edgeFlags(flags,width,height);
    }
    static boolean sameReleaseTarget(long original,long bound,long current,boolean samePage,
                                     boolean sameWindowMode,boolean forced) {
        return forced && original>0 && original==bound && bound==current && samePage && sameWindowMode;
    }
    static boolean launcherSettings(String pkg,String cls) {
        if(!"com.miui.home".equals(pkg) || cls==null || !cls.endsWith("Activity"))return false;
        if(cls.contains("Tutorial") || cls.contains("Demo"))return false;
        return cls.startsWith("com.miui.home.settings.")
                || cls.startsWith("com.miui.home.launcher.allapps.settings.")
                || cls.startsWith("com.miui.home.recents.settings.");
    }
    static boolean allowed(String stage,String pkg,String cls) {
        if("com.miui.home".equals(pkg))return "enabled".equals(stage) && launcherSettings(pkg,cls);
        if (pkg==null || cls==null
                || "com.android.systemui".equals(pkg) || "android".equals(pkg)) return false;
        if ("dev.local.backprobe".equals(pkg)) {
            return Session.matchesProbe(2,pkg,cls) || Session.matchesProbe(3,pkg,cls)
                    || "dev.local.backprobe.Root".equals(cls)
                    || "dev.local.backprobe.Legacy".equals(cls)
                    || "dev.local.backprobe.LegacyDetail".equals(cls)
                    || "dev.local.backprobe.LegacyPanel".equals(cls)
                    || "dev.local.backprobe.Observer".equals(cls);
        }
        return "enabled".equals(stage) || ("trial".equals(stage) && "com.coolapk.market".equals(pkg));
    }
}
