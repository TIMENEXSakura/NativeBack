package dev.local.nativeback;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;

/**
 * Read the current main display status icon contrast on demand. Observe only
 * dispatcher construction. Never subscribe to tint changes or write bar state.
 */
final class StatusIconTone {
    private static volatile StatusIconTone main;
    private final WeakReference<Object> dispatcher;
    private final Field intensity;

    private StatusIconTone(Object source, Field intensity) {
        dispatcher = new WeakReference<>(source);
        this.intensity = intensity;
    }

    static void attach(Entry module, ClassLoader host) throws ReflectiveOperationException {
        Class<?> owner = host.loadClass("com.android.systemui.statusbar.phone.DarkIconDispatcherImpl");
        Class<?> contract = host.loadClass("com.android.systemui.plugins.DarkIconDispatcher");
        if (!contract.isAssignableFrom(owner)) return;
        Shape.method(owner, "applyDarkIntensity", void.class, float.class);
        Shape.method(owner, "setIconsDarkArea", void.class, ArrayList.class);
        Field intensity = Shape.field(owner, "mDarkIntensity", float.class);
        Constructor<?> target = null;
        for (Constructor<?> ctor : owner.getDeclaredConstructors()) {
            Class<?>[] args = ctor.getParameterTypes();
            if (ctor.isSynthetic() || args.length < 2 || args[0] != int.class) continue;
            if (target != null) return;
            target = ctor;
        }
        if (target == null) return;
        module.hook(target).intercept(chain -> {
            Object result = chain.proceed();
            try {
                if (Integer.valueOf(0).equals(chain.getArgs().get(0))) {
                    main = new StatusIconTone(chain.getThisObject(), intensity);
                }
            } catch (RuntimeException | LinkageError ignored) { }
            return result;
        });
    }

    static boolean ready() {
        StatusIconTone current = main;
        return current != null && current.dispatcher.get() != null;
    }

    static Boolean bright() {
        StatusIconTone current = main;
        if (current == null) return null;
        Object source = current.dispatcher.get();
        if (source == null) return null;
        try {
            return BallTone.fromDarkIcons(current.intensity.getFloat(source));
        } catch (IllegalAccessException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }
}
