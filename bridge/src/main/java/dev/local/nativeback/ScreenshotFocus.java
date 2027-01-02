package dev.local.nativeback;

import android.util.Log;
import android.view.WindowManager.LayoutParams;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** HyperOS Screenshot 1.6.3.47. Keep keyboard focus in the current foreground app. */
final class ScreenshotFocus {
    static final String PACKAGE="com.miui.screenshot";
    static boolean target(boolean request,int type,CharSequence title) {
        return request && type==2036 && "ScreenshotAnimation".contentEquals(title==null?"":title);
    }

    static void install(XposedModule module,ClassLoader loader) {
        try {
            Class<?> window=loader.loadClass("j1.h");
            Field params=window.getDeclaredField("i");
            if(params.getType()!=LayoutParams.class)return;
            params.setAccessible(true);
            Method focus=window.getDeclaredMethod("p",boolean.class);
            if(focus.getReturnType()!=void.class)return;
            module.hook(focus).intercept(chain->{
                boolean preserve=false;
                try {
                    LayoutParams lp=(LayoutParams)params.get(chain.getThisObject());
                    preserve=lp!=null && target((boolean)chain.getArg(0),lp.type,lp.getTitle());
                } catch(ReflectiveOperationException | RuntimeException ignored) {}
                // Reuse Xiaomi's normal nonfocusable path, keeping touch, HDR and animation intact.
                return preserve ? chain.proceed(new Object[]{false}) : chain.proceed();
            });
            for(Method method:loader.loadClass("com.miui.screenshot.B").getDeclaredMethods())
                if(method.getName().equals("p2"))module.deoptimize(method);
        } catch(Throwable unsupported) {
            Log.w("NativeBack","Screenshot focus adapter unavailable",unsupported);
        }
    }
}
