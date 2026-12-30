package dev.local.nativeback;

import android.view.animation.Interpolator;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Use the MIUIX solver already loaded by SystemUI. The paired Home build
 * animates ShortcutMenuLayer and LauncherBlur independently. Its real remote
 * transition continues to animate the app, icon, wallpaper and folders.
 */
final class HomeSprings {
    final Curve workspace,blur,emergency,size,center,opacity;
    final long duration;
    private HomeSprings(Curve workspace,Curve blur,Curve emergency,Curve size,Curve center,Curve opacity) {
        this.size=size;
        this.center=center;
        this.opacity=opacity;
        this.workspace=workspace;
        this.blur=blur;
        this.emergency=emergency;
        duration=Math.max(workspace.ms,blur.ms);
    }
    static HomeSprings bind(ClassLoader loader) throws ReflectiveOperationException {
        Class<? extends Interpolator> cls=loader.loadClass("miuix.animation.utils.SpringInterpolator")
                .asSubclass(Interpolator.class);
        Constructor<? extends Interpolator> spring=cls.getConstructor(float.class,float.class);
        Method duration=Shape.method(cls,"getDuration",long.class);
        // Values reported by Home's two animTo(Home) calls, in damping,
        // response order. Do not use elapsed time from the preview gesture.
        Curve workspace=new Curve(spring.newInstance(1.2f,.5f),duration);
        Curve blur=new Curve(spring.newInstance(.95f,.45f),duration);
        Curve emergency=new Curve(cls.getConstructor().newInstance(),duration);
        // Full-screen Stock probe on 801030338. The observed window, center
        // and alpha are three distinct springs, also when no icon exists.
        Curve size=new Curve(spring.newInstance(.9f,.5f),duration);
        Curve center=new Curve(spring.newInstance(.82f,.5f),duration);
        Curve opacity=new Curve(spring.newInstance(1f,.45f),duration);
        return new HomeSprings(workspace,blur,emergency,size,center,opacity);
    }
    // If the installed MIUIX contract changes, preserve the visible pose
    // and use Shell's own easing. Never restore the app scene on release.
    static HomeSprings system(Interpolator easing,int time) {
        Curve curve=new Curve(easing,Math.max(1,time));
        return new HomeSprings(curve,curve,curve,curve,curve,curve);
    }
    static final class Curve {
        private final Interpolator spring;
        final long ms;
        private Curve(Interpolator spring,int duration){
            this.spring=spring;
            ms=duration;
        }
        Curve(Interpolator spring,Method duration) throws ReflectiveOperationException {
            this.spring=spring;
            ms=(Long)duration.invoke(spring);
            if(ms<50 || ms>3000 || !(Math.abs(spring.getInterpolation(0))<=.001f)
                    || spring.getInterpolation(1)!=1f) throw new IllegalStateException("MIUIX spring");
            float v=at(100);
            if(!(v>0 && v<1)) throw new IllegalStateException("MIUIX clock");
        }
        float at(float elapsedMs) {
            if(elapsedMs<=0) return 0f;
            if(elapsedMs>=ms) return 1f;
            float value=spring.getInterpolation(elapsedMs/ms);
            return Float.isFinite(value)?Math.max(0f,Math.min(1f,value)):1f;
        }
    }
    String report(){return "miuix,"+workspace.ms+","+blur.ms+","+emergency.ms;}
}
