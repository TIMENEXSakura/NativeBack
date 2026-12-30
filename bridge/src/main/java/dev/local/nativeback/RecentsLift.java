/*
 * Copyright (C) 2019 The Android Open Source Project
 * Modified for NativeBack from Launcher3 TaskAnimationManager and SystemUiProxy
 * protocol. Apache 2.0, see META-INF/NativeBack-Apache-2.0.txt.
 */
package dev.local.nativeback;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.view.Choreographer;
import android.view.SurfaceControl;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.function.Consumer;

/** An in-process runner for WM Shell's existing recents transition. No
 * launcher proxy, raw Binder codes, task captures or global animation hooks.
 * All controller and borrowed surface access stays on Shell's executor. */
final class RecentsLift {
    private final Shell shell;
    private final LauncherRoute route;
    private final Object recents,thread;
    private final Handler wm;
    private final Class<?> listener,control;
    private final Method start,busy,transientLaunch,source,finish,corner,vsync;
    private final Field taskId,mode,leash,bounds;
    private final float radius;
    private volatile String phase="ready";
    private volatile int attempts,opened,draws,accepted,returned,denied,expired,errors;
    private Drag active;
    RecentsLift(Shell shell,LauncherRoute route) throws Exception {
        this.shell=shell;this.route=route;
        Object transitions=shell.transitions();
        ClassLoader loader=transitions.getClass().getClassLoader();
        String pkg="com.android.wm.shell.recents.";
        Class<?> type=loader.loadClass(pkg+"RecentsTransitionHandler");
        Object handler=null;
        for(Object item:(List<?>)Shell.read(transitions,"mHandlers"))if(type.isInstance(item)){
            if(handler!=null)throw new IllegalStateException("handlers");
            handler=item;
        }
        if(handler==null)throw new NoSuchFieldException("recents");
        recents=handler;
        wm=shell.wmHandler();
        if(wm==null)throw new IllegalStateException("handler");
        listener=loader.loadClass(pkg+"IRecentsAnimationRunner");
        control=loader.loadClass(pkg+"RecentsTransitionHandler$RecentsController");
        Class<?> app=Class.forName("android.app.IApplicationThread");
        thread=Context.class.getMethod("getIApplicationThread").invoke(shell.context);
        if(!app.isInstance(thread))throw new IllegalStateException("caller");
        start=Shape.method(type,"startRecentsTransition",IBinder.class,PendingIntent.class,
                Intent.class,Bundle.class,Class.forName("android.window.WindowContainerTransaction"),app,listener);
        busy=Shape.method(type,"findControllerForDisplay",control,int.class);
        finish=Shape.method(control,"finish",void.class,boolean.class,boolean.class,
                Class.forName("com.android.internal.os.IResultReceiver"));
        transientLaunch=ActivityOptions.class.getMethod("setTransientLaunch");
        source=ActivityOptions.class.getMethod("setSourceInfo",int.class,long.class);
        Class<?> remote=Class.forName("android.view.RemoteAnimationTarget");
        mode=remote.getField("mode");taskId=remote.getField("taskId");
        leash=remote.getField("leash");bounds=remote.getField("localBounds");
        corner=SurfaceControl.Transaction.class.getMethod("setCornerRadius",SurfaceControl.class,float.class);
        vsync=Choreographer.class.getMethod("getVsyncId");
        radius=(float)Class.forName("com.android.internal.policy.ScreenDecorationsUtils")
                .getMethod("getWindowCornerRadius",Context.class).invoke(null,shell.context);
    }
    String report(){
        return "lift="+phase+" countsUp="+attempts+","+opened+","+draws+","+accepted+","+returned
                +","+denied+","+expired+","+errors;
    }
    Drag drag(ComponentName home,int id,int w,int h,long when) {
        Drag d=new Drag(home,id,w,h,when);
        shell.executor.execute(d::begin);
        return d;
    }
    final class Drag {
        final ComponentName home;
        final int task;
        final long down;
        final LiftMotion motion;
        final Binder binder=new Binder();
        final SurfaceControl.Transaction tx=new SurfaceControl.Transaction();
        private volatile float progress,delta;
        private Object controller;
        private SurfaceControl app;
        private boolean done,queued,settling;
        private volatile boolean revoked;
        private int result=-1;
        private ValueAnimator exit;
        private Consumer<Boolean> callback;
        private final Runnable deadline=()->{
            if(!done){expired++;stop("timeout",false);}
        };
        private final Choreographer.FrameCallback frame=nanos->{
            queued=false;
            if(done || app==null || settling)return;
            try{drawProgress();}
            catch(Throwable error){failure("frame",error);}
        };
        Drag(ComponentName target,int id,int w,int h,long stamp) {
            home=target;task=id;down=stamp;motion=new LiftMotion(w,h);
        }
        void move(float shift,float dx) {
            progress=shift;delta=dx;
            shell.executor.execute(()->{
                if(done || app==null || queued || settling || revoked)return;
                try{
                    queued=true;
                    Choreographer.getInstance().postFrameCallback(frame);
                }catch(Throwable error){failure("vsync",error);}
            });
        }
        void release(int which,Consumer<Boolean> next) {
            shell.executor.execute(()->{
                if(done){next.accept(false);return;}
                if(result!=-1)return;
                callback=next;result=which;
                if(controller!=null)settle();
                else if(which==LiftMotion.CANCEL)stop("cancelEarly",false);
            });
        }
        void cancel(){
            revoked=true;
            shell.executor.execute(()->stop("cancel",false));
        }
        private void begin(){
            attempts++;
            try {
                if(revoked || active!=null || !route.valid(home) ||
                        busy.invoke(recents,0)!=null || shell.liftedTask(home)!=task || !shell.idle()){
                    denied++;stop("busy",false);return;
                }
                active=this;
                Object runner=Proxy.newProxyInstance(listener.getClassLoader(),new Class<?>[]{listener},
                        (self,method,args)->{
                    String key=method.getName();
                    switch(key) {
                        case "asBinder":return binder;
                        case "hashCode":return System.identityHashCode(self);
                        case "equals":return self==args[0];
                        case "toString":return "NativeBack.HomeLift";
                        case "onAnimationStart":
                            // Dispatch after the handler has applied its start transaction.
                            wm.post(()->receive(args));break;
                        case "onAnimationCanceled":case "onAnimationCanceledWithToHome":
                        case "onAnimationConsume":
                            wm.post(()->{controller=null;stop("revoked",false);});break;
                        case "onTasksAppeared":
                            wm.post(()->stop("retarget",false));break;
                    }
                    return null;
                });
                ActivityOptions options=ActivityOptions.makeBasic().setLaunchDisplayId(0);
                options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);
                transientLaunch.invoke(options);
                source.invoke(options,4,down);
                Intent intent=LauncherRoute.homeIntent().setComponent(home);
                ActivityOptions creator=ActivityOptions.makeBasic().setLaunchDisplayId(0);
                creator.setPendingIntentCreatorBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                PendingIntent pending=PendingIntent.getActivity(shell.context,0x4e4201,intent,
                        PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_ONE_SHOT|PendingIntent.FLAG_CANCEL_CURRENT,
                        creator.toBundle());
                phase="prepare";
                wm.postDelayed(deadline,1050);
                Object token=start.invoke(recents,pending,new Intent(),options.toBundle(),null,thread,runner);
                if(token==null){denied++;stop("refused",false);}
            } catch(Throwable error){failure("prepare",error);}
        }
        private void receive(Object[] args) {
            try {
                if(args==null || args.length<2 || !control.isInstance(args[0])){stop("contract",false);return;}
                if(done || revoked || active!=this){finish.invoke(args[0],false,false,null);return;}
                if(controller!=null)return;
                controller=args[0];
                if(!route.valid(home)){stop("role",false);return;}
                Object[] apps=(Object[])args[1];
                if(apps==null){stop("missing",false);return;}
                for(Object entry:apps) {
                    if(entry==null || taskId.getInt(entry)!=task || mode.getInt(entry)!=1)continue;
                    if(app!=null){stop("duplicate",false);return;}
                    Rect r=(Rect)bounds.get(entry);
                    if(r==null || r.width()!=motion.w || r.height()!=motion.h){stop("size",false);return;}
                    app=(SurfaceControl)leash.get(entry);
                }
                if(app==null || !app.isValid()){stop("target-"+apps.length,false);return;}
                wm.removeCallbacks(deadline);
                wm.postDelayed(deadline,6200);
                opened++;phase="drag";
                drawProgress();
                if(result!=-1)settle();
            } catch(Throwable error){failure("receive",error);}
        }
        private void drawProgress()throws Exception {
            motion.drag(progress,delta);draw();
        }
        private void draw()throws Exception {
            if(!app.isValid())throw new IllegalStateException("leash");
            tx.setPosition(app,motion.x,motion.y).setScale(app,motion.scale,motion.scale)
                    .setAlpha(app,motion.alpha).setCrop(app,new Rect(0,0,motion.w,motion.h));
            corner.invoke(tx,app,radius/Math.max(.4f,motion.scale));
            try{tx.setFrameTimeline((long)vsync.invoke(Choreographer.getInstance()));}catch(Throwable ignored){}
            tx.apply();
            draws++;
        }
        private void settle(){
            try {
                if(done || settling || controller==null)return;
                if(revoked || !route.valid(home)){stop("role",false);return;}
                settling=true;phase="settle";
                drawProgress();motion.hold();
                exit=ValueAnimator.ofFloat(0,1);
                HomeSprings curves=shell.curves();
                long duration=curves==null?230:curves.emergency.ms;
                exit.setDuration(duration);
                if(curves!=null)exit.setInterpolator(null);
                exit.addUpdateListener(a->{
                    if(done || revoked)return;
                    try {
                        float f=a.getAnimatedFraction();
                        motion.settle(result,curves==null?f:curves.emergency.at(f*duration));
                        draw();
                    }catch(Throwable error){failure("settle",error);}
                });
                exit.addListener(new AnimatorListenerAdapter(){
                    @Override public void onAnimationEnd(Animator a){
                        stop("finish",!revoked && (result==LiftMotion.HOME || result==LiftMotion.OVERVIEW));
                    }
                });
                wm.removeCallbacks(deadline);
                wm.postDelayed(deadline,950);
                exit.start();
            }catch(Throwable error){failure("end",error);}
        }
        private void failure(String where,Throwable error){
            errors++;
            Throwable cause=error.getCause()!=null?error.getCause():error;
            stop(where+"-"+cause.getClass().getSimpleName(),false);
        }
        private void stop(String why,boolean toHome) {
            if(done)return;
            done=true;
            if(active==this)active=null;
            wm.removeCallbacks(deadline);
            boolean success=false;
            phase=why;
            try {
                if(exit!=null){
                    exit.removeAllUpdateListeners();exit.removeAllListeners();exit.cancel();
                }
                if(!toHome && app!=null && app.isValid()){
                    tx.setScale(app,1,1).setPosition(app,0,0).setAlpha(app,1);
                    corner.invoke(tx,app,0f);
                    tx.apply();
                }
            }catch(Throwable ignored){}
            try {
                if(controller!=null) {
                    finish.invoke(controller,toHome,false,null);
                    if(toHome){accepted++;success=true;}else returned++;
                }
            }catch(Throwable e){errors++;phase="finishError";}
            // This is an in-process callback. WM still owns and releases all targets.
            app=null;controller=null;
            try{tx.close();}catch(Throwable ignored){}
            Consumer<Boolean> next=callback;
            callback=null;
            if(next!=null)next.accept(success);
        }
    }
}
