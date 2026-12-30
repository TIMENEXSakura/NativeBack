package dev.local.nativeback;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.os.Process;
import android.util.Log;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Per-process opt-in at Android's own manifest decision. Activity, ViewRootImpl
 * and the callback registration checker use this same context overload on the
 * supported OS. No view inspection or changes to callback order or targets. */
final class NativeOptIn {
    private final String pkg, key, grant;
    private final int uid;
    private final SharedPreferences prefs;
    private volatile boolean verified, revoked;
    private final SharedPreferences.OnSharedPreferenceChangeListener changed;

    private NativeOptIn(String pkg,int uid,SharedPreferences prefs,String grant){
        this.pkg=pkg;this.uid=uid;this.prefs=prefs;this.grant=grant;
        key=AppPolicy.key(pkg);
        changed=(source, name)->{ if(name==null || key.equals(name))refresh(); };
    }
    private boolean refresh(){
        if(revoked)return false;
        try{if(grant.equals(prefs.getString(key,"")))return true;}
        catch(Throwable ignored){}
        revoked=true;
        return false;
    }
    private boolean allow(Context context){
        try{
            if(context==null || revoked || !pkg.equals(context.getPackageName()))return false;
            ApplicationInfo owner=context.getApplicationInfo();
            if(owner==null || !AppPolicy.ownsWindow(pkg,uid,owner.packageName,owner.uid))return false;
            if(!verified){
                var info=context.getPackageManager().getPackageInfo(pkg,0);
                if(info.applicationInfo==null || info.applicationInfo.uid!=uid ||
                        !AppPolicy.allows(grant,AppPolicy.identity(uid,info.firstInstallTime)))return false;
                verified=true;
            }
            return refresh();
        }catch(Throwable ignored){return false;}
    }

    static void install(Entry module,String pkg,ApplicationInfo app){
        try{
            if(app==null || app.uid!=Process.myUid() || !pkg.equals(app.packageName)
                    || !AppPolicy.selectable(pkg,app.uid,(app.flags & ApplicationInfo.FLAG_SYSTEM)!=0))return;
            SharedPreferences prefs=module.getRemotePreferences(AppPolicy.GROUP);
            String grant=prefs.getString(AppPolicy.key(pkg),"");
            if(!AppPolicy.candidate(grant,app.uid))return;
            Class<?> type=Class.forName("android.window.WindowOnBackInvokedDispatcher");
            Field feature=type.getDeclaredField("ENABLE_PREDICTIVE_BACK");
            feature.setAccessible(true);
            if(!feature.getBoolean(null))return;
            Method check=type.getDeclaredMethod("isOnBackInvokedCallbackEnabled",Context.class);
            if(check.getReturnType()!=boolean.class || !Modifier.isStatic(check.getModifiers()))return;
            var opt=new NativeOptIn(pkg,app.uid,prefs,grant);
            prefs.registerOnSharedPreferenceChangeListener(opt.changed);
            module.hook(check).intercept(chain->{
                Object platform=chain.proceed();
                if(Boolean.FALSE.equals(platform) && chain.getArg(0) instanceof Context context && opt.allow(context))
                    return Boolean.TRUE;
                return platform;
            });
        }catch(Throwable unavailable){
            Log.i("NativeBackApp","Native opt-in unavailable. Android settings retained.");
        }
    }
}
