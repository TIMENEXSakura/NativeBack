package dev.local.nativeback;

import java.lang.reflect.Method;
import java.util.WeakHashMap;

/**
 * Observe the initial property supplied to the OEM spring factory. Keys are
 * weak, and the value contains no references to the animation or its target.
 * Never intercept the hot frame or transaction paths in SystemUI.
 */
final class OpeningOrigins {
    static final String BASE="com.android.wm.shell.common.transition.animation.";
    private static final WeakHashMap<Object,Float> origins=new WeakHashMap<>();
    static volatile boolean installed;
    static void install(Entry module,ClassLoader loader) throws Exception {
        Class<?> factory=loader.loadClass(BASE+"MiuiSpringAnimationHelper");
        Class<?> container=loader.loadClass(BASE+"MiuiAnimationContainer");
        Class<?> spring=loader.loadClass(BASE+"spring.MiuiSpringAnimation");
        Method create=Shape.select(factory,"createSpringAnimation",true,spring,container,
                float.class,float.class,float.class,float.class,float.class,int.class);
        module.hook(create).intercept(chain->{
            Object animation=chain.proceed();
            if(animation!=null) {
                try {
                    Float value=(Float)chain.getArg(1);
                    if(Float.isFinite(value) && Math.abs(value)<65536) {
                        synchronized(origins){origins.put(animation,value);}
                    }
                } catch(Throwable ignored) {}
            }
            return animation;
        });
        installed=true;
    }
    static Float initial(Object animation) {
        synchronized(origins){return origins.get(animation);}
    }
}
