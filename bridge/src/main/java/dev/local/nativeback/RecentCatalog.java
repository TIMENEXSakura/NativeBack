package dev.local.nativeback;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.provider.Settings;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Worker-thread access to the current user's existing recents. No screen
 * capture, file cache, content export, or launch based on an untrusted intent. */
final class RecentCatalog {
    static final String BLUR="miui_recents_privacy_thumbnail_blur";
    private final Context context;
    private final ActivityManager am;
    private final PackageManager pm;
    private final Object atm;
    private final Field user,locked,display;
    private final Method start,kind;
    private Object manager,security;
    private Method snapshot,bitmap,real,top,access,privacy,protectedContent,remove,locks;
    static final class Item {
        final int id;
        final String pkg;
        final CharSequence name;
        final Drawable icon;
        final boolean privateTask,pinned;
        final ComponentName base;
        Item(int id,ComponentName base,CharSequence name,Drawable icon,boolean hidden,boolean keep) {
            this.id=id;this.base=base;this.pkg=base.getPackageName();
            this.name=name;this.icon=icon;privateTask=hidden;pinned=keep;
        }
    }
    RecentCatalog(Context c) throws Exception {
        context=c;
        am=c.getSystemService(ActivityManager.class);
        pm=c.getPackageManager();
        Class<?> info=Class.forName("android.app.TaskInfo");
        user=info.getField("userId");
        locked=info.getField("isRealActivityAppLockEnabled");
        display=info.getField("displayId");
        kind=info.getMethod("getActivityType");
        atm=Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null);
        start=Class.forName("android.app.IActivityTaskManager")
                .getMethod("startActivityFromRecents",int.class,Bundle.class);
        try {
            locks=Class.forName("miui.process.ProcessManager").getMethod("getLockedApplication",int.class);
            remove=Class.forName("android.app.IActivityTaskManager").getMethod("removeTask",int.class);
        } catch(Throwable unsupported){remove=null;}
        try {
            Class<?> api=Class.forName("android.window.TaskSnapshotManager");
            Class<?> data=Class.forName("android.window.TaskSnapshot");
            snapshot=api.getMethod("getTaskSnapshot",int.class,int.class);
            bitmap=data.getMethod("wrapToBitmap");
            real=data.getMethod("isRealSnapshot");
            protectedContent=data.getMethod("hasProtectedContent");
            top=data.getMethod("getTopActivityComponent");
            security=c.getSystemService("security");
            Class<?> svc=Class.forName("miui.security.SecurityManager");
            access=svc.getMethod("getApplicationAccessControlEnabledAsUser",String.class,int.class);
            privacy=svc.getMethod("isPrivacyApp",String.class,int.class);
            if(svc.isInstance(security))manager=api.getMethod("getInstance").invoke(null);
        }catch(Throwable ignored){manager=null;}
    }
    private boolean include(ActivityManager.RecentTaskInfo t,String home) throws Exception {
        if(t==null || t.persistentId<=0 || user.getInt(t)!=0 || display.getInt(t)!=0 ||
                (int)kind.invoke(t)!=1 || t.baseIntent==null ||
                (t.baseIntent.getFlags()&Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)!=0)return false;
        ComponentName base=t.baseActivity!=null?t.baseActivity:t.baseIntent.getComponent();
        return base!=null && !home.equals(base.getPackageName()) &&
                !HomePolicy.STOCK.equals(base.getPackageName()) &&
                !"com.android.systemui".equals(base.getPackageName());
    }
    private static ComponentName component(ActivityManager.RecentTaskInfo t) {
        return t.baseActivity!=null?t.baseActivity:t.baseIntent.getComponent();
    }
    private List<?> pinned(){
        if(locks==null)return null;
        try{return (List<?>)locks.invoke(null,0);}catch(Throwable unavailable){return null;}
    }
    private boolean protectedApp(String pkg){
        if(manager==null)return true;
        try{
            return (boolean)access.invoke(security,pkg,0) || (boolean)privacy.invoke(security,pkg,0);
        }catch(Throwable unavailable){return true;}
    }
    private List<ActivityManager.RecentTaskInfo> recent(){
        return am.getRecentTasks(48,ActivityManager.RECENT_IGNORE_UNAVAILABLE);
    }
    List<Item> tasks(String home) {
        List<Item> result=new ArrayList<>();
        HashSet<Integer> ids=new HashSet<>();
        List<?> keep=pinned();
        for(ActivityManager.RecentTaskInfo t:recent()) {
            try {
                if(!include(t,home) || !ids.add(t.persistentId))continue;
                ComponentName base=component(t);
                String pkg=base.getPackageName();
                ApplicationInfo app=pm.getApplicationInfo(pkg,0);
                if(app.uid/100000!=0 || !app.enabled)continue;
                boolean hidden=locked.getBoolean(t) ||
                        (t.topActivity!=null && !pkg.equals(t.topActivity.getPackageName()));
                CharSequence title=pm.getApplicationLabel(app);
                result.add(new Item(t.persistentId,base,title==null?pkg:title.toString().replace('\n',' '),
                        pm.getApplicationIcon(app),hidden,keep==null || keep.contains(pkg)));
            }catch(Throwable ignored){}
            if(result.size()>=24)break;
        }
        return result;
    }
    boolean launch(Item item,String home) throws Exception {
        if(am.getLockTaskModeState()!=ActivityManager.LOCK_TASK_MODE_NONE)return false;
        for(ActivityManager.RecentTaskInfo t:recent()){
            if(t.persistentId==item.id && include(t,home) && item.base.equals(component(t)))
                return (int)start.invoke(atm,item.id,null)>=0;
        }
        return false;
    }
    /** Remove only a single, still matching task. Do not kill the app, remove
     * other tasks of the package, or discard invisible profiles. */
    boolean dismiss(Item item,String home,java.util.function.BooleanSupplier active) throws Exception {
        if(remove==null || item.pinned || item.privateTask || !active.getAsBoolean()
                || am.getLockTaskModeState()!=ActivityManager.LOCK_TASK_MODE_NONE)return false;
        for(ActivityManager.RecentTaskInfo t:recent()){
            if(t.persistentId!=item.id)continue;
            if(!include(t,home) || !item.base.equals(component(t)) || locked.getBoolean(t)
                    || t.topActivity!=null && !item.pkg.equals(t.topActivity.getPackageName())
                    || protectedApp(item.pkg))return false;
            List<?> keep=pinned();
            return keep!=null && !keep.contains(item.pkg) && active.getAsBoolean()
                    && (boolean)remove.invoke(atm,item.id);
        }
        return false;
    }
    Bitmap thumbnail(Item item){
        if(item.privateTask || manager==null)return null;
        try {
            String excluded=Settings.System.getString(context.getContentResolver(),BLUR);
            if(excluded!=null && excluded.contains(item.pkg))return null;
            if(protectedApp(item.pkg))return null;
            // RESOLUTION_ANY returns a managed snapshot or null. Never call
            // takeTaskSnapshot or close a buffer shared with the platform cache.
            Object snap=snapshot.invoke(manager,item.id,3);
            if(snap==null || !(boolean)real.invoke(snap) || (boolean)protectedContent.invoke(snap))return null;
            ComponentName seen=(ComponentName)top.invoke(snap);
            if(seen==null || !item.pkg.equals(seen.getPackageName()))return null;
            Bitmap b=(Bitmap)bitmap.invoke(snap);
            return b==null || b.isRecycled() || b.getWidth()<8 || b.getHeight()<8
                    || (long)b.getWidth()*b.getHeight()>9000000?null:b;
        }catch(Throwable unavailable){return null;}
    }
}
