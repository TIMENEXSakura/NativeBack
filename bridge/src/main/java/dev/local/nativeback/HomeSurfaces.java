/*
 * Copyright (C) 2022 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0.
 * Adapted from Launcher3's LauncherBackAnimationController, android17-release.
 */
package dev.local.nativeback;

import android.content.Context;
import android.os.SystemClock;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.view.Choreographer;
import android.view.SurfaceControl;
import android.view.WindowManager;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Uses only the temporary animation leashes supplied by the current Shell runner. */
final class HomeSurfaces {
    static final class Api {
        final WallpaperDim.Resources wallpaper=new WallpaperDim.Resources();
        final Field mode,leash,bounds,insets,task;
        final Method radius,screenRadius;
        Method colorLayer,color,blur,vsync;
        Api() throws Exception {
            Class<?> target=Class.forName("android.view.RemoteAnimationTarget");
            mode=target.getField("mode");
            leash=target.getField("leash");
            bounds=target.getField("localBounds");
            insets=target.getField("contentInsets");
            task=target.getField("taskInfo");
            Class<?> tx=SurfaceControl.Transaction.class;
            radius=tx.getMethod("setCornerRadius",SurfaceControl.class,float.class);
            screenRadius=Class.forName("com.android.internal.policy.ScreenDecorationsUtils")
                    .getMethod("getWindowCornerRadius",Context.class);
            try {vsync=Choreographer.class.getMethod("getVsyncId");}
            catch(ReflectiveOperationException ignored){}
            try {
                colorLayer=SurfaceControl.Builder.class.getMethod("setColorLayer");
                color=tx.getMethod("setColor",SurfaceControl.class,float[].class);
                blur=tx.getMethod("setBackgroundBlurRadius",SurfaceControl.class,int.class);
            } catch(ReflectiveOperationException ignored){}
        }
    }
    private final SurfaceControl.Transaction tx=new SurfaceControl.Transaction();
    private final Rect crop=new Rect();
    private final Api api;
    SurfaceControl app,home;
    Object closingInfo,homeInfo;
    private SurfaceControl shade,route,remainder;
    private QuickstepLink.Preview preview;
    private final DesktopMotion desktop=new DesktopMotion();
    private boolean releasing;
    private long lastProgress;
    private boolean setup,canBlur;
    private int taskId=-1,user=-1;
    long origin;
    int screenHeight;
    private float maxBlur,shadeAlpha;
    int drawn;
    String targets="none";
    HomeMotion motion;
    private final WallpaperDim wallpaper;
    HomeSurfaces(Api api){this.api=api;wallpaper=new WallpaperDim(api.wallpaper);}

    void open(Context context,Object[] apps) throws Exception {
        if(apps==null || apps.length<1 || apps.length>2) throw new IllegalArgumentException("targets");
        int bottom=0;
        for(Object target:apps) {
            if(target==null) throw new IllegalArgumentException("target");
            SurfaceControl surface=(SurfaceControl)api.leash.get(target);
            int mode=api.mode.getInt(target);
            if(surface==null || !surface.isValid()) throw new IllegalStateException("surface");
            if(mode==1 && app==null) {
                app=surface;
                Rect bounds=(Rect)api.bounds.get(target);
                if(bounds==null || bounds.isEmpty()) throw new IllegalArgumentException("bounds");
                crop.set(bounds);
                crop.offsetTo(0,0);
                screenHeight=crop.height();
                try {
                    Object info=closingInfo=api.task.get(target);
                    if(info!=null) {
                        Class<?> k=info.getClass();
                        taskId=k.getField("taskId").getInt(info);
                        user=k.getField("userId").getInt(info);
                    }
                } catch(Throwable ignored) {user=-1;}
                Rect insets=(Rect)api.insets.get(target);
                bottom=insets==null?0:insets.bottom;
            } else if(mode==0 && home==null) {
                home=surface;
                homeInfo=api.task.get(target);
            } else throw new IllegalArgumentException("modes");
        }
        if(app==null || crop.isEmpty() || crop.width()>16384 || crop.height()>16384)
            throw new IllegalStateException("closing");
        if(bottom>0 && bottom<crop.height()/4) crop.bottom-=bottom;
        targets=home==null?"app":"app+home";
        float density=context.getResources().getDisplayMetrics().density;
        float radius=(float)api.screenRadius.invoke(null,context);
        motion=new HomeMotion(crop.width(),crop.height(),density,radius);
        tx.setVisibility(app,true).setCrop(app,crop);
        if(home!=null && home.isValid()) {
            tx.setVisibility(home,true).setAlpha(home,1f);
            addShade(context,density);
        }
        setup=true;
    }

    // The paused launcher may still contain the expanded launch icon. The
    // wallpaper stays separate until the primary renderer has acknowledged
    // this gesture, at which point the real workspace can follow the finger.
    void coverRoute(SurfaceControl layer,QuickstepLink.Preview active) {
        if(layer==null || !layer.isValid()) return;
        tx.setAlpha(layer,0);
        route=layer;
        preview=active;
        if(canBlur && active!=null && home!=null && home.isValid() && user==0)
            wallpaper.open(tx,home,crop.width(),screenHeight);
    }
    void revealRoute(SurfaceControl.Transaction t) {
        if(route!=null && route.isValid())
            t.setAlpha(route,1).setScale(route,1f,1f).setPosition(route,0f,0f);
    }
    boolean warmup(long now) {
        return preview!=null && !releasing && !preview.ended && now-preview.at<280 &&
                (preview.liveAt==0 || now-preview.liveAt<95);
    }
    void holdDesktop() {
        if(releasing) return;
        releasing=true;
        desktop.hold();
    }
    boolean live() {return desktop.live() && route!=null && route.isValid();}
    private void workspace(SurfaceControl.Transaction t) {
        if(route==null || !route.isValid()) return;
        float s=desktop.scale;
        t.setPosition(route,crop.width()*(1f-s)*.5f,screenHeight*(1f-s)*.5f)
                .setScale(route,s,s).setAlpha(route,desktop.alpha);
    }
    private void dim(SurfaceControl.Transaction t,float alpha,float blur) {
        if(shade==null || !shade.isValid()) return;
        t.setAlpha(shade,wallpaper.draw(t,shadeAlpha*alpha,desktop));
        if(canBlur) {
            try {api.blur.invoke(t,shade,Math.max(0,Math.round(maxBlur*blur)));}
            catch(ReflectiveOperationException error){canBlur=false;}
        }
    }
    private void previewFrame(SurfaceControl.Transaction t,float progress) {
        long now=SystemClock.uptimeMillis();
        long ready=preview==null?0:preview.readyTime(now);
        desktop.drag(progress,now,ready);
        if(ready!=0 && route!=null && route.isValid()) {
            workspace(t);
            if(desktop.alpha>0) preview.shown(desktop.scale);
        }
        dim(t,desktop.dim,desktop.blur);
    }
    void warmFrame(float progress) {
        if(!setup || releasing || preview==null || SystemClock.uptimeMillis()-lastProgress<12) return;
        previewFrame(tx,progress);
        tx.apply();
    }
    // Write the held frame to the actual Recents wrapper, after all
    // default setup and before the single Shell transaction is submitted.
    void seed(SurfaceControl.Transaction t,SurfaceControl slot) throws Exception {
        t.setScale(slot,motion.scale,motion.scale).setPosition(slot,motion.x,motion.y)
                .setCrop(slot,crop).setAlpha(slot,motion.alpha);
        api.radius.invoke(t,slot,motion.radius);
    }
    void preserve(SurfaceControl.Transaction t) {
        if(live()) workspace(t);
    }
    void adopt(SurfaceControl.Transaction t,SurfaceControl raw,SurfaceControl parent) throws Exception {
        route=raw;
        if(!live()){revealRoute(t);dismissScrim(t);return;}
        // Only the residue of the preview belongs to this session. Recents
        // can reparent the real task on an interrupt without us modifying it.
        SurfaceControl.Builder b=new SurfaceControl.Builder().setName("NativeBack-Workspace")
                .setParent(parent).setHidden(true);
        SurfaceControl.Builder.class.getMethod("setContainerLayer").invoke(b);
        remainder=b.build();
        revealRoute(t);
        t.setAlpha(parent,1f).setVisibility(parent,true).setLayer(remainder,0)
                .setVisibility(remainder,true).reparent(raw,remainder);
        route=remainder;
        transfer(t,parent);
    }
    void transfer(SurfaceControl.Transaction t,SurfaceControl parent) {
        if(live()) workspace(t);
        else if(route!=null && route.isValid()) t.setAlpha(route,0f);
        // Keep the scrim above the workspace only, never above the closing
        // application or its icon. Reparent once with the two real children.
        if(shade!=null && shade.isValid() && parent!=null && parent.isValid()) {
            t.reparent(shade,parent).setLayer(shade,1000);
            wallpaper.move(t,parent);
        }
    }
    void releaseFrame(SurfaceControl.Transaction t,float scale,float blur) {
        desktop.release(scale,blur);
        if(live()) workspace(t);
        else if(route!=null && route.isValid()) t.setAlpha(route,desktop.alpha);
        dim(t,desktop.dim,desktop.blur);
        if(scale>=1f && blur>=1f) {dismissScrim(t);revealRoute(t);}
    }
    boolean covered(SurfaceControl child){return route==child && child!=null && child.isValid();}
    Rect bounds(){return new Rect(crop);}
    void dismissScrim(SurfaceControl.Transaction t){
        wallpaper.hide(t);
        if(shade!=null && shade.isValid()) t.setVisibility(shade,false);
    }
    boolean takeOrigin(IconTargets icons) {
        if(home==null || !home.isValid() || taskId<=0 || user!=0) return false;
        long now=SystemClock.elapsedRealtime();
        IconTargets.Box box=icons.resolve(taskId,user,crop.width(),screenHeight,now);
        if(box==null) return false;
        origin=box.serial;
        icons.completed(taskId,now);
        return true;
    }

    private void addShade(Context c,float density) {
        if(api.colorLayer==null || api.color==null) return;
        try {
            boolean dark=(c.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)
                    ==Configuration.UI_MODE_NIGHT_YES;
            shadeAlpha=dark?.55f:.22f;
            maxBlur=Math.round(40f*density);
            canBlur=api.blur!=null && c.getSystemService(WindowManager.class).isCrossWindowBlurEnabled();
            SurfaceControl.Builder builder=new SurfaceControl.Builder().setName("NativeBack-HomeScrim")
                    .setParent(home).setOpaque(false).setHidden(true);
            api.colorLayer.invoke(builder);
            shade=builder.build();
            api.color.invoke(tx,shade,new float[]{0,0,0});
            tx.setLayer(shade,1000).setCrop(shade,crop).setVisibility(shade,true);
        } catch(Throwable optional){removeShade();}
    }
    void draw(float progress,float workspace,float backdrop) throws Exception {
        if(!setup || app==null || !app.isValid()) return;
        tx.setScale(app,motion.scale,motion.scale)
                .setPosition(app,motion.x,motion.y).setAlpha(app,motion.alpha);
        api.radius.invoke(tx,app,motion.radius);
        if(!releasing) {
            lastProgress=SystemClock.uptimeMillis();
            previewFrame(tx,progress);
        }
        else if(workspace>0f || backdrop>0f) {
            desktop.release(workspace,backdrop);
            if(live()) workspace(tx);
            dim(tx,desktop.dim,desktop.blur);
        }
        if(api.vsync!=null){
            try {tx.setFrameTimeline((long)api.vsync.invoke(Choreographer.getInstance()));}
            catch(Throwable t) {api.vsync=null;}
        }
        tx.apply();
        drawn++;
    }
    private void removeShade(){removeShade(tx);}
    private void removeShade(SurfaceControl.Transaction tx){
        wallpaper.close(tx);
        if(shade==null) return;
        try {
            if(shade.isValid()) tx.setVisibility(shade,false).reparent(shade,null);
        } catch(Throwable ignored){}
        try {shade.release();} catch(Throwable ignored){}
        shade=null;
    }
    void retire(SurfaceControl.Transaction finish) {
        // The next transition can already own the workspace. No matrix
        // or alpha is written here, only our own two temporary layers.
        removeShade(finish);
        if(remainder!=null){
            // The real WM finish transaction reparents the workspace.
            // Never remove its parent independently during an abort.
            try {remainder.release();} catch(Throwable ignored){}
            remainder=null;
        }
        releaseReferences();
    }
    void close(boolean commit) {
        try {
            removeShade();
            revealRoute(tx);
            if(setup && !commit && app!=null && app.isValid()) {
                tx.setPosition(app,0f,0f).setScale(app,1f,1f).setAlpha(app,1f).setCrop(app,crop);
                api.radius.invoke(tx,app,0f);
            }
            tx.apply();
        } catch(Throwable ignored){}
        releaseReferences();
    }
    private void releaseReferences() {
        try {tx.close();} catch(Throwable ignored){}
        // Same ownership as Shell's CrossTaskBackAnimation.finishAnimation.
        try {if(app!=null) app.release();} catch(Throwable ignored){}
        try {if(home!=null) home.release();} catch(Throwable ignored){}
        app=home=route=null;
        preview=null;
        setup=false;
    }
}
