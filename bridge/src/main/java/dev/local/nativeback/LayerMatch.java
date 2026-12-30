package dev.local.nativeback;

/** Match the original layer ID encoded by WindowManager's predictive leash.
 * Do not match task labels, package strings, order in the arrays, or app names. */
final class LayerMatch {
    private LayerMatch() {}
    static int childId(String name) {
        if (name==null || !name.startsWith("Surface(name=") || !name.contains("animation-leash of predict_back")) return -1;
        int end=name.lastIndexOf(")/@0x");
        int hash=name.lastIndexOf('#',end);
        if(hash<13 || end<=hash+1 || end>hash+11) return -1;
        try {
            int id=Integer.parseInt(name.substring(hash+1,end));
            return id>0?id:-1;
        } catch(NumberFormatException ex) {return -1;}
    }
    static boolean unique(int opening,int closing) {
        return opening>0 && closing>0 && opening!=closing;
    }
    private static boolean fullscreenFragment(String name) {
        if (name==null || !name.startsWith("Surface(name=TaskFragment{")) return false;
        int end=name.indexOf('}');
        return end>=0 && name.startsWith(" mode=fullscreen}#",end-" mode=fullscreen".length())
                && end+1==name.lastIndexOf('#',name.lastIndexOf(")/@0x"))
                && name.contains(" - animation-leash of predict_back");
    }
    private static boolean activity(String name) {
        if(name==null || !name.startsWith("Surface(name=ActivityRecord{")) return false;
        int end=name.indexOf('}');
        return end>0 && end+1==name.lastIndexOf('#',name.lastIndexOf(")/@0x"))
                && name.contains(" - animation-leash of predict_back");
    }
    private static boolean pair(int openTask,int closeTask,int count,int openFlags,int closeFlags) {
        return count==2 && openTask>0 && openTask==closeTask
                && (openFlags & closeFlags & 0x20000)!=0
                && ((openFlags|closeFlags)&(2|32|256))==0;
    }
    // Same class can appear many times in one stack. Only the original
    // child ids identify this pair. Prefix indices come from WM's tree.
    static boolean orderActivities(String open,String close,int openTask,int closeTask,
            int count,int openFlags,int closeFlags,int openIndex,int closeIndex) {
        return pair(openTask,closeTask,count,openFlags,closeFlags)
                && activity(open) && activity(close) && unique(childId(open),childId(close))
                && openIndex>0 && closeIndex>openIndex;
    }
    static boolean orderFragments(String open,String close,int openTask,int closeTask,
            int count,int openFlags,int closeFlags) {
        return pair(openTask,closeTask,count,openFlags,closeFlags)
                && fullscreenFragment(open) && fullscreenFragment(close)
                && unique(childId(open),childId(close));
    }
    static boolean wallpaper(int mode,int flags) {
        return (mode==1 || mode==3) && (flags&2)!=0 && (flags&(32|256|0x20000))==0;
    }
    static boolean disjoint(int app,int home,int appParent,int homeParent) {
        return unique(app,home) && unique(appParent,homeParent)
                && app!=appParent && app!=homeParent && home!=appParent && home!=homeParent;
    }
    static boolean canRoute(int openMode,int closingMode,int f) {
        return (openMode==1 || openMode==3)
                && (closingMode==1 || closingMode==3 || closingMode==6)
                && (f & (2|32|256))==0;
    }
}
