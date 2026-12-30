/*
 * Copyright (C) 2022 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0.
 * Adapted from LauncherBackAnimationController, android17-release.
 */
package dev.local.nativeback;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import android.view.animation.Interpolator;
import android.window.BackEvent;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * Only used with an explicitly selected independent HOME. Never register
 * a replacement HOME animation for the Xiaomi launcher.
 */
final class HomeAnimation {
    private static final int HOME=1;
    private final Object controller,runner;
    private final SparseArray<?> definitions;
    private final Context context;
    private final Handler handler;
    private final Interpolator easing;
    private final HomeSurfaces.Api surfaces;
    private volatile int centerCloses;
    private final HomeSprings springs;
    private final LauncherRoute route;
    private final Class<?> progressCallback;
    private final java.lang.reflect.Constructor<?> spring;
    private final Method register,unregister,onStart,onMove,onCancel,reset,getY,getSide,done;
    private final ClassLoader loader;
    private volatile String state="available",targets="none";
    private volatile int started,frames,commits,cancels,errors,watchdogs;
    private Run active;
    private boolean failed;

    HomeAnimation(Object controller,Object registry,Context c,HomeSprings miui,LauncherRoute route) throws Exception {
        this.route=route;
        this.controller=controller;context=c;
        loader=controller.getClass().getClassLoader();
        handler=(Handler)Shell.read(controller,"mHandler");
        definitions=(SparseArray<?>)Shape.field(registry.getClass(),"mAnimationDefinition",
                SparseArray.class).get(registry);
        Class<?> type=loader.loadClass("com.android.wm.shell.back.BackAnimationRunner");
        Class<?> app=Class.forName("android.window.IOnBackInvokedCallback");
        Class<?> remote=Class.forName("android.view.IRemoteAnimationRunner");
        Class<?> finished=Class.forName("android.view.IRemoteAnimationFinishedCallback");
        Class<?> motion=Class.forName("android.window.BackMotionEvent");
        Class<?> animator=Class.forName("android.window.BackProgressAnimator");
        progressCallback=Class.forName("android.window.BackProgressAnimator$ProgressCallback");
        progressCallback.getMethod("onProgressUpdate",BackEvent.class);
        spring=animator.getDeclaredConstructor();spring.setAccessible(true);
        onStart=animator.getMethod("onBackStarted",motion,progressCallback);
        onMove=animator.getMethod("onBackProgressed",motion);
        onCancel=animator.getMethod("onBackCancelled",Runnable.class);
        reset=animator.getMethod("reset");
        getY=motion.getMethod("getTouchY");getSide=motion.getMethod("getSwipeEdge");
        done=finished.getMethod("onAnimationFinished");
        register=Shape.method(controller.getClass(),"registerAnimation",void.class,int.class,type);
        unregister=Shape.method(controller.getClass(),"unregisterAnimation",void.class,int.class);
        Class<?> interpolators=loader.loadClass("com.android.wm.shell.shared.animation.Interpolators");
        easing=(Interpolator)interpolators.getField("BACK_GESTURE").get(null);
        surfaces=new HomeSurfaces.Api();
        springs=miui!=null?miui:HomeSprings.system(easing,
                c.getResources().getInteger(android.R.integer.config_shortAnimTime));
        if(handler==null || easing==null || definitions==null) throw new IllegalStateException("runner");
        var ctor=type.getDeclaredConstructor(app,remote,Context.class,int.class,Handler.class);
        ctor.setAccessible(true);
        runner=ctor.newInstance(proxy(app,this::handle),proxy(remote,this::handle),c,-1,handler);
    }
    void detach() throws Exception {
        if(definitions.get(HOME)==runner) unregister.invoke(controller,HOME);
        if(active!=null) active.end(false);
    }
    void ensure() throws Exception {
        if(failed || !route.separate()) return;
        Object previous=definitions.get(HOME);
        if(previous!=null) {
            if(previous!=runner) state="launcher";
            return;
        }
        register.invoke(controller,HOME,runner);
        if(definitions.get(HOME)!=runner) throw new IllegalStateException("register");
        state="ready";
    }

    private interface Event {void accept(String name,Object[] args);}
    private Object proxy(Class<?> iface,Event receiver) {
        final Binder binder=new Binder();
        return Proxy.newProxyInstance(loader,new Class<?>[]{iface},(self,m,a)->{
            switch(m.getName()){
                case "asBinder": return binder;
                case "toString": return "NativeBack.ReturnToHome";
                case "hashCode": return System.identityHashCode(self);
                case "equals": return self==a[0];
                default:
                    if(Looper.myLooper()==handler.getLooper()) receiver.accept(m.getName(),a);
                    else handler.post(()->receiver.accept(m.getName(),a));
                    return null;
            }
        });
    }

    private void handle(String name,Object[] a) {
        try {
            if("onAnimationStart".equals(name)) {
                if(active!=null) active.end(false);
                Run session=new Run(a[4]);
                active=session;
                started++;
                state="targets";
                session.open((Object[])a[1]);
                return;
            }
            Run s=active;
            if(s==null) return;
            switch(name) {
                case "onBackStarted": s.start(a[0]);break;
                case "onBackProgressed":
                    if(s.running && !s.ending) onMove.invoke(s.animator,a[0]);
                    break;
                case "onBackCancelled": s.cancel();break;
                case "onBackInvoked": s.commit();break;
                case "onAnimationCancelled": s.end(false);break;
                default: break; // setTriggerBack and setHandoffHandler remain with WM Shell.
            }
        } catch(Throwable error){
            fail(name,error);
            if("onAnimationStart".equals(name) && active==null && a!=null && a.length>4) complete(a[4]);
        }
    }
    private void fail(String step,Throwable t){
        if(t.getCause()!=null) t=t.getCause();
        errors++;failed=true;
        state=step+"-"+t.getClass().getSimpleName();
        if(active!=null) active.end(false);
        handler.post(()->{
            try {if(definitions.get(HOME)==runner) unregister.invoke(controller,HOME);}
            catch(Throwable ignored){}
        });
    }
    private void complete(Object callback){
        if(callback==null) return;
        try {done.invoke(callback);} catch(Throwable ignored){errors++;}
    }
    private final class Run {
        final Object callback;
        final Runnable guard=()->{
            if(active==this){watchdogs++;end(false);}
        };
        Object animator;
        HomeSurfaces surface;
        boolean running,ending,committing,finished;
        float p;
        long releasedAt;
        ValueAnimator exit;
        final android.view.Choreographer.FrameCallback warm=new android.view.Choreographer.FrameCallback(){
            @Override public void doFrame(long frameTimeNanos) {
                if(!running || ending || active!=Run.this || surface==null) return;
                try {
                    surface.warmFrame(p);
                    if(surface.warmup(android.os.SystemClock.uptimeMillis()))
                        android.view.Choreographer.getInstance().postFrameCallback(this);
                } catch(Throwable ignored){}
            }
        };
        private final android.content.ComponentName external=route.target();
        Run(Object callback){this.callback=callback;}
        void open(Object[] apps) throws Exception {
            if(!route.valid(external)){end(false);return;}
            surface=new HomeSurfaces(surfaces);
            surface.open(context,apps);
            targets=surface.targets;
            animator=spring.newInstance();
        }
        void start(Object first) throws Exception {
            if(ending || running || active!=this || surface==null) return;
            surface.motion.begin((int)getSide.invoke(first),(float)getY.invoke(first));
            state="drag"; running=true;
            Object consumer=proxy(progressCallback,(name,args)->{
                if(!"onProgressUpdate".equals(name) || !running || active!=this || committing) return;
                try {
                    BackEvent e=(BackEvent)args[0];
                    p=Math.min(1f,Math.max(0f,easing.getInterpolation(e.getProgress())));
                    surface.motion.progress(p,e.getTouchY());
                    surface.draw(p,0f,0f);
                    frames++;
                } catch(Throwable t){fail("progress",t);}
            });
            onStart.invoke(animator,first,consumer);
            if(surface.warmup(android.os.SystemClock.uptimeMillis()))
                android.view.Choreographer.getInstance().postFrameCallback(warm);
        }
        void cancel() throws Exception {
            if(ending || finished) return;
            ending=true;cancels++;state="spring";
            if(!running){end(false);return;}
            handler.postDelayed(guard,950);
            onCancel.invoke(animator,(Runnable)()->end(false));
        }
        void commit() throws Exception {
            if(ending || finished) return;
            committing=ending=true;commits++;state="release";
            if(!running){end(true);return;}
            running=false;
            reset.invoke(animator);
            releasedAt=route.releasedAt();
            if(!route.valid(external)){end(true);return;}
            surface.holdDesktop();
            centerCloses++;
            state="center";
            surface.motion.beginRelease();
            exit=ValueAnimator.ofFloat(0f,1f);
            // Keep the release instant even if the remote declined late.
            // Never jump forward from an already shrunken preview.
            long delay=CloseDeadline.remainingLead(releasedAt,android.os.SystemClock.uptimeMillis());
            long duration=CloseDeadline.VISIBLE_TAIL+delay;
            exit.setDuration(duration);
            exit.setInterpolator(null); // clock only
            exit.addUpdateListener(a->{
                if(active!=this || finished) return;
                try {
                    float ms=a.getAnimatedFraction()*duration;
                    float elapsed=Math.max(0,ms-delay);
                    surface.motion.release(springs.size.at(elapsed),springs.center.at(elapsed),
                            springs.opacity.at(elapsed));
                    surface.draw(p,springs.workspace.at(ms),springs.blur.at(ms));
                    frames++;
                } catch(Throwable t){fail("release",t);}
            });
            exit.addListener(new AnimatorListenerAdapter(){
                @Override public void onAnimationEnd(Animator a) {end(true);}
            });
            handler.postDelayed(guard,950);
            exit.start();
        }
        void end(boolean commit) {
            if(finished) return;
            finished=true;
            running=false;
            if(active==this) active=null;
            handler.removeCallbacks(guard);
            if(exit!=null){
                exit.removeAllUpdateListeners();
                exit.removeAllListeners();
                if(exit.isRunning()) exit.cancel();
            }
            try {if(animator!=null && !committing) reset.invoke(animator);} catch(Throwable ignored){}
            try {
                if(surface!=null) surface.close(commit);
            }
            finally {
                if(!failed) state="ready";
                complete(callback);
            }
        }
    }
    String report(){
        return surfaces.wallpaper.report()+" home="+state+" layers="+targets+" homeFrames="+started+","+frames+","+commits+","+cancels
                +","+errors+","+watchdogs+" independentCloses="+centerCloses;
    }
}
