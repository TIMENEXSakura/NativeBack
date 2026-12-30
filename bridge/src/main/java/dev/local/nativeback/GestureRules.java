package dev.local.nativeback;

/** Pure portion of the AOSP edge gesture entry test. */
final class GestureRules {
    private GestureRules() {}
    static final int WAIT=0, CLAIM=1, DROP=2;

    static int direction(float inward, float vertical, float slop, long age, int pointers) {
        if (!Float.isFinite(inward) || !Float.isFinite(vertical) || slop<=0
                || pointers!=1 || age<0 || age>250 || inward < -slop) return DROP;
        if (Math.abs(vertical)>slop && Math.abs(vertical)>inward) return DROP;
        return inward>slop && inward>Math.abs(vertical) ? CLAIM : WAIT;
    }

    // QuickStepContract on the pinned build treats a hidden navigation bar
    // as a blanket denial. Immersive landscape still has real side edges.
    static long edgeFlags(long flags,int width,int height) {
        final long navBarHidden=2L;
        return width>height && height>0 ? flags & ~navBarHidden : flags;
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
