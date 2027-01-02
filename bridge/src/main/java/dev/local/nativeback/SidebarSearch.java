package dev.local.nativeback;

import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** HyperOS SecurityCenter 13.8.6: keep the display in touch mode when opening dock search. */
final class SidebarSearch {
    static final String PKG="com.miui.securitycenter";
    static boolean matches(String process,String pkg) {
        return (PKG+":ui").equals(process) && PKG.equals(pkg);
    }
    static boolean target(Object search,Object touched,int action) {
        return action==0 && search!=null && search==touched;
    }
    static void install(XposedModule module,ClassLoader loader) {
        try {
            Class<?> all=loader.loadClass("com.miui.dock.allapps.w");
            Method touch=all.getDeclaredMethod("k0",all,View.class,MotionEvent.class);
            Field search=all.getDeclaredField("l");
            if(!Modifier.isStatic(touch.getModifiers()) || touch.getReturnType()!=boolean.class
                    || search.getType()!=EditText.class)return;
            search.setAccessible(true);
            ThreadLocal<View> current=new ThreadLocal<>();
            module.hook(View.class.getDeclaredMethod("requestFocusFromTouch")).intercept(chain->{
                View v=current.get();
                if(v!=null && v==chain.getThisObject() && v.isFocusableInTouchMode() && v.isInTouchMode())
                    return v.requestFocus(View.FOCUS_DOWN);
                return chain.proceed();
            });
            module.hook(touch).intercept(chain->{
                View view=(View)chain.getArg(1);
                MotionEvent event=(MotionEvent)chain.getArg(2);
                if(event==null || !target(search.get(chain.getArg(0)),view,event.getAction()))return chain.proceed();
                View last=current.get();
                current.set(view);
                try {return chain.proceed();}
                finally {if(last==null)current.remove();else current.set(last);}
            });
            module.deoptimize(touch);
            module.deoptimize(all.getDeclaredMethod("i",all,View.class,MotionEvent.class));
            for(Method m:loader.loadClass("com.miui.dock.allapps.s").getDeclaredMethods())
                if(m.getName().equals("onTouch"))module.deoptimize(m);
        } catch(Throwable unsupported) {
            Log.w("NativeBack","Dock search adapter unavailable",unsupported);
        }
    }
}
