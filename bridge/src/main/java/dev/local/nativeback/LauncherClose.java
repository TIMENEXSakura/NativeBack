package dev.local.nativeback;

import android.animation.ValueAnimator;
import android.content.ComponentName;
import android.graphics.Rect;
import android.os.Handler;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.ArrayMap;
import android.util.Pair;
import android.view.SurfaceControl;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Let Shell schedule the actual committed CLOSE after PREPARE. This is the
 * same transition the launcher can merge a subsequent launch into. There
 * is no fabricated token, no synthetic TaskInfo, and no second back event.
 */
final class LauncherClose {
    private static volatile boolean installed;
    private static volatile Flight pending;
    private static final ArrayMap<IBinder,Flight> playing=new ArrayMap<>();
    private static Field recentsMap,recentsToken,recentsType;
    private static Method inputConsumer;
    private static final String WM="com.android.wm.shell.";
    static void install(Entry module,ClassLoader loader) throws Exception {
        Class<?> trans=loader.loadClass(WM+"transition.Transitions");
        Class<?> recents=loader.loadClass(WM+"recents.RecentsTransitionHandler$RecentsController");
        Class<?> back=loader.loadClass(WM+"back.BackAnimationController$BackTransitionHandler");
        Class<?> cb=loader.loadClass(WM+"transition.Transitions$TransitionFinishCallback");
        Class<?> info=Class.forName("android.window.TransitionInfo");
        Class<?> tx=SurfaceControl.Transaction.class;
        Method merge=Shape.method(back,"mergeAnimation",void.class,IBinder.class,info,tx,tx,IBinder.class,cb);
        Method run=Shape.method(recents,"start",boolean.class,info,tx,tx,cb);
        Method done=Shape.method(trans,"onFinish",void.class,IBinder.class,
                Class.forName("android.window.WindowContainerTransaction"));
        recentsMap=Shape.field(recents,"mLeashMap",ArrayMap.class);
        recentsToken=Shape.field(recents,"mTransition",IBinder.class);
        recentsType=Shape.field(recents,"mRemoteToRecentType",
                loader.loadClass(WM+"recents.RecentsTransitionHandler$RecentsController$RemoteToRecentType"));
        inputConsumer=Shape.method(recents,"setInputConsumerEnabled",void.class,boolean.class);
        Method incoming=Shape.method(recents,"merge",void.class,info,tx,tx,cb);
        module.hook(incoming).intercept(chain->{
            if(!playing.isEmpty())try {
                Flight f=playing.get(recentsToken.get(chain.getThisObject()));
                if(f!=null) f.incoming(chain.getArg(0));
            } catch(Throwable ignored){}
            return chain.proceed();
        });
        // Hooks are limited to these three Shell boundaries. In particular
        // there is no hook on the systemwide SurfaceControl or apply().
        module.hook(run).intercept(chain->{
            Flight f=null;
            StageFrame frame=null;
            try {
                if(!playing.isEmpty()) {
                    Object owner=chain.getThisObject();
                    f=playing.get(recentsToken.get(owner));
                    if(f!=null && f.realInfo==chain.getArg(0) && f.startTx==chain.getArg(1)
                            && !f.retired) frame=f.stage(owner);
                }
            } catch(Throwable error){if(f!=null)f.error("stage",error);}
            if(frame==null)return chain.proceed();
            try {
                return chain.proceed(new Object[]{chain.getArg(0),frame,chain.getArg(2),chain.getArg(3)});
            } finally {
                frame.restore();
            }
        });
        module.hook(done).intercept(chain->{
            try {
                if(!playing.isEmpty()) {
                    Flight f=playing.get(chain.getArg(0));
                    if(f!=null && f.owns(chain.getThisObject())) f.retire(true);
                }
            } catch(Throwable ignored){}
            return chain.proceed();
        });
        module.hook(merge).intercept(chain->{
            Flight f=pending;
            if(f!=null && f.ownsBack(chain.getThisObject(),chain.getArg(4))) {
                try {
                    if(f.queue((IBinder)chain.getArg(0),chain.getArg(1),
                            (SurfaceControl.Transaction)chain.getArg(2),
                            (SurfaceControl.Transaction)chain.getArg(3)))return null;
                } catch(Throwable error){f.error("queue",error);}
                f.keep((SurfaceControl.Transaction)chain.getArg(2));
            }
            return chain.proceed();
        });
        installed=true;
    }

    // RecentsController.start creates its own leashes, resets their alpha,
    // applies the start transaction, then notifies the launcher. Interpose
    // for just this call. Return all unconsumed ops to Shell on a decline.
    private static final class StageFrame extends SurfaceControl.Transaction {
        final Flight flight;
        final Object recents;
        final SurfaceControl.Transaction original;
        boolean applied;
        StageFrame(Flight flight,Object recents,SurfaceControl.Transaction original){
            this.flight=flight;this.recents=recents;this.original=original;
            merge(original);
        }
        @Override public void apply() {
            if(!applied) {
                applied=true;
                try {flight.attach(recents,this);}
                catch(Throwable error){flight.error("attach",error);}
            }
            super.apply();
        }
        void restore(){
            try {if(!applied)original.merge(this);} catch(Throwable ignored){}
            try {close();} catch(Throwable ignored){}
        }
    }

    private final Object back,transitions,remoteHandler;
    private final Field token,openInfo,filters,taskId,userId,base,top;
    private final Field requirements,component,activityType,negative;
    private final Field closeRequested,finishPrep,openCompleted,onFinish,preferred,activeInfo,activeStart;
    private final Method changes,leash,flags,mode,getTask,layerId,layerName,display,kind,window;
    private final Method type,rootCount,startRotation,endRotation,endBounds,setMode,setFlags,match;
    private final Method remoteBinder,runner,override,finishOpen;
    private final Method container,parent,activity,activityTask,endDisplay;
    private final List<?> tracks;
    private final Field activeTransition,readyTransitions;
    private final Method processQueue;
    private volatile int embedded,elements,resumed,enabled,interrupts,reopens;
    private volatile String consumer="idle";
    private volatile String lastDecline="none";
    private final ArrayMap<?,?> known;
    private final Handler handler;
    private final QuickstepLink quick;
    private final HomeSprings springs;
    private final Object controller;
    private final Field maxDuration;
    private volatile int covers,missingWallpaper,skipped,attempts,sent,done,timedOut,failures,lastMs;
    private volatile int blended,blendFallback,passive,aborted,instant;
    private volatile String state="available",route="idle";
    private volatile int mixedHomes,dispatchMs,waitMs,queued,merged,staged,binds;
    private volatile String identity="unset";
    private Flight newest;
    LauncherClose(Object controller,Handler handler,QuickstepLink quick,HomeSprings springs) throws Exception {
        if(!installed)throw new IllegalStateException("hooks");
        this.springs=springs;
        this.controller=controller;
        maxDuration=Shape.field(controller.getClass(),"mMaxAnimationDuration",long.class);
        this.quick=quick;
        this.handler=handler;
        ClassLoader loader=controller.getClass().getClassLoader();
        back=Shell.read(controller,"mBackTransitionHandler");
        transitions=Shell.read(controller,"mTransitions");
        known=(ArrayMap<?,?>)Shell.read(transitions,"mKnownTransitions");
        remoteHandler=Shell.read(transitions,"mRemoteTransitionHandler");
        if(remoteHandler==null || known==null || Shell.read(transitions,"mRecentsTransitionHandler")==null)
            throw new IllegalStateException("no recents");
        filters=Shell.field(remoteHandler,"mFilters");
        token=Shell.field(back,"mPrepareOpenTransition");
        openInfo=Shell.field(back,"mOpenTransitionInfo");
        closeRequested=Shell.field(back,"mCloseTransitionRequested");
        finishPrep=Shell.field(back,"mFinishOpenTransaction");
        openCompleted=Shell.field(back,"mFinishOpenTransitionCallback");
        onFinish=Shell.field(back,"mOnAnimationFinishCallback");
        finishOpen=Shape.method(back.getClass(),"applyFinishOpenTransition",void.class);
        Class<?> ti=Class.forName("android.window.TransitionInfo");
        Class<?> c=Class.forName("android.window.TransitionInfo$Change");
        Class<?> t=Class.forName("android.app.TaskInfo");
        Class<?> remote=Class.forName("android.window.RemoteTransition");
        Class<?> filter=Class.forName("android.window.TransitionFilter");
        Class<?> req=Class.forName("android.window.TransitionFilter$Requirement");
        Class<?> active=loader.loadClass(WM+"transition.Transitions$ActiveTransition");
        preferred=Shape.field(active,"mHandler",loader.loadClass(WM+"transition.Transitions$TransitionHandler"));
        activeInfo=Shape.field(active,"mInfo",ti);
        Class<?> track=loader.loadClass(WM+"transition.Transitions$Track");
        tracks=(List<?>)Shell.read(transitions,"mTracks");
        activeTransition=Shape.field(track,"mActiveTransition",active);
        readyTransitions=Shape.field(track,"mReadyTransitions",java.util.ArrayList.class);
        processQueue=Shape.method(transitions.getClass(),"processReadyQueue",void.class,track);
        activeStart=Shape.field(active,"mStartT",SurfaceControl.Transaction.class);
        override=Shape.method(remoteHandler.getClass(),"overrideRemoteToRecentsIfSet",remote,IBinder.class,ti,boolean.class);
        runner=remote.getMethod("getRecentRunner");
        parent=c.getMethod("getParent");container=c.getMethod("getContainer");
        activity=c.getMethod("getActivityTransitionInfo");
        activityTask=activity.getReturnType().getMethod("getTaskId");
        endDisplay=c.getMethod("getEndDisplayId");
        type=ti.getMethod("getType");rootCount=ti.getMethod("getRootCount");
        changes=ti.getMethod("getChanges");
        mode=c.getMethod("getMode");flags=c.getMethod("getFlags");
        leash=c.getMethod("getLeash");getTask=c.getMethod("getTaskInfo");
        startRotation=c.getMethod("getStartRotation");endRotation=c.getMethod("getEndRotation");
        endBounds=c.getMethod("getEndAbsBounds");
        setMode=c.getMethod("setMode",int.class);
        setFlags=c.getMethod("setFlags",int.class);
        taskId=t.getField("taskId");userId=t.getField("userId");
        base=t.getField("baseActivity");top=t.getField("topActivity");
        display=t.getMethod("getDisplayId");kind=t.getMethod("getActivityType");
        window=t.getMethod("getWindowingMode");
        layerId=SurfaceControl.class.getMethod("getLayerId");
        layerName=SurfaceControl.class.getMethod("getName");
        match=filter.getMethod("matches",ti);
        remoteBinder=remote.getMethod("asBinder");
        requirements=filter.getField("mRequirements");
        component=req.getField("mTopActivity");activityType=req.getField("mActivityType");negative=req.getField("mNot");
    }

    private boolean validTask(Object t,int expectedKind) throws Exception {
        return t!=null && taskId.getInt(t)>0 && userId.getInt(t)==0 && (int)display.invoke(t)==0
                && (int)window.invoke(t)==1 && (int)kind.invoke(t)==expectedKind;
    }
    private boolean launcher(Object home) throws Exception {
        ComponentName front=(ComponentName)top.get(home),first=(ComponentName)base.get(home);
        String visible=front==null?null:front.getPackageName();
        String root=first==null?null:first.getPackageName();
        boolean stock=HomePolicy.stockTarget(visible,root);
        identity=!stock?"other":visible==null?"base":
                root!=null && !visible.equals(root)?"mixed":"stock";
        return stock;
    }
    private Object findRemote(Object close) throws Exception {
        List<?> list=(List<?>)filters.get(remoteHandler);
        Object chosen=null;
        for(int i=list.size()-1;i>=0;i--) {
            if(!(list.get(i) instanceof Pair<?,?> item) || item.first==null || item.second==null) continue;
            Object[] reqs=(Object[])requirements.get(item.first);
            if(reqs==null) continue;
            boolean home=false,app=false;
            for(Object r:reqs) {
                if(r==null || negative.getBoolean(r)) continue;
                int k=activityType.getInt(r);
                ComponentName name=(ComponentName)component.get(r);
                if(k==2 && name!=null && "com.miui.home".equals(name.getPackageName())) home=true;
                if(k==1) app=true;
            }
            if(!home || !app || !(Boolean)match.invoke(item.first,close)) continue;
            IBinder b=(IBinder)remoteBinder.invoke(item.second);
            if(b==null || !b.isBinderAlive()) continue;
            if(chosen!=null && chosen!=item.second) return null;
            chosen=item.second;
        }
        return chosen;
    }
    private Object target(Object prepared,SurfaceControl parent,Object task,boolean opening) throws Exception {
        if(parent==null || !parent.isValid()) return null;
        int layer=LayerMatch.childId((String)layerName.invoke(parent));
        int id=taskId.getInt(task);
        Object found=null;
        for(Object change:(List<?>)changes.invoke(prepared)){
            int m=(int)mode.invoke(change);
            if(opening?(m!=1 && m!=3):m!=6) continue;
            int f=(int)flags.invoke(change);
            if((f&2)!=0 || (!opening && (f&0x20000)==0)) continue;
            SurfaceControl raw=(SurfaceControl)leash.invoke(change);
            if(raw==null || !raw.isValid()) continue;
            Object t=getTask.invoke(change);
            int actual=(int)layerId.invoke(raw);
            if(layer<=0 || layer!=actual || t!=null && taskId.getInt(t)!=id) continue;
            if(found!=null) return null;
            found=change;
        }
        return found;
    }
    void preparePreview(HomeSurfaces surfaces) {
        try {
            Object info=openInfo.get(back);
            if(info==null || !validTask(surfaces.homeInfo,2) || !launcher(surfaces.homeInfo)
                    || !validTask(surfaces.closingInfo,1)) return;
            Object home=target(info,surfaces.home,surfaces.homeInfo,true);
            Object app=target(info,surfaces.app,surfaces.closingInfo,false);
            if(home==null || app==null) {skipped++;return;}
            SurfaceControl child=(SurfaceControl)leash.invoke(home);
            int h=(int)layerId.invoke(child),a=(int)layerId.invoke(leash.invoke(app));
            if(!LayerMatch.disjoint(a,h,(int)layerId.invoke(surfaces.app),
                    (int)layerId.invoke(surfaces.home))) {skipped++;return;}
            for(Object c:(List<?>)changes.invoke(info)) {
                int m=(int)mode.invoke(c),f=(int)flags.invoke(c);
                if(!LayerMatch.wallpaper(m,f)) continue;
                SurfaceControl wallpaper=(SurfaceControl)leash.invoke(c);
                if(wallpaper==null || !wallpaper.isValid()) continue;
                int w=(int)layerId.invoke(wallpaper);
                if(w<=0 || w==a || w==h) continue;
                surfaces.coverRoute(child,quick.activePreview());
                covers++;
                return;
            }
            missingWallpaper++;
            // WM can keep an already visible wallpaper in its original
            // parent. It must never be transformed with the desktop.
            QuickstepLink.Preview preview=quick.activePreview();
            if(preview!=null) {
                surfaces.coverRoute(child,preview);
                covers++;
            }
        } catch(Throwable ignored){skipped++;}
    }

    final class Flight {
        final HomeSurfaces surfaces;
        final Runnable onDone,onDecline,onStart;
        final Runnable expire=this::expire,overdue=()->retire(false);
        final long released;
        private long ticket,startTime;
        private IBinder prep,real;
        private Object prepared,realInfo,heldTrack,heldClose;
        private SurfaceControl.Transaction heldTx;
        private int appId,homeId,appTask,homeTask;
        private SurfaceControl closing,opening;
        private SurfaceControl.Transaction startTx,finishTx;
        private boolean offered,ready,accepted,retired,bound;
        private ValueAnimator reveal;

        Flight(HomeSurfaces surfaces,long released,Runnable onDone,Runnable onDecline,Runnable onStart) {
            this.surfaces=surfaces;this.released=released;
            this.onDone=onDone;this.onDecline=onDecline;this.onStart=onStart;
        }
        boolean owns(Object owner){return transitions==owner;}
        boolean ownsBack(Object owner,Object mergeTarget){
            return back==owner && prep==mergeTarget && prep!=null && !retired;
        }
        boolean accepted(){return accepted;}
        void error(String where,Throwable e) {
            if(e.getCause()!=null)e=e.getCause();
            state=where+"-"+e.getClass().getSimpleName();
            failures++;
        }
        boolean send() throws Exception {
            if(pending!=null){state="busy";return false;}
            CloseDeadline budget=new CloseDeadline(SystemClock.uptimeMillis(),maxDuration.getLong(controller));
            if(budget.remaining(SystemClock.uptimeMillis())<550){state="budget";return false;}
            Object app=surfaces.closingInfo,home=surfaces.homeInfo;
            prep=(IBinder)token.get(back);
            prepared=openInfo.get(back);
            if(prep==null || prepared==null || !closeRequested.getBoolean(back)){state="noPrepare";return false;}
            if(!validTask(app,1) || !validTask(home,2) || !launcher(home)){state="tasks";return false;}
            if("mixed".equals(identity))mixedHomes++;
            Object out=target(prepared,surfaces.app,app,false);
            Object in=target(prepared,surfaces.home,home,true);
            if(out==null || in==null){state="prepareLayers";return false;}
            appId=(int)layerId.invoke(leash.invoke(out));homeId=(int)layerId.invoke(leash.invoke(in));
            appTask=taskId.getInt(app);homeTask=taskId.getInt(home);
            Rect r=surfaces.bounds();
            if(r.width()>=r.height() || !LayerMatch.disjoint(appId,homeId,
                    (int)layerId.invoke(surfaces.app),(int)layerId.invoke(surfaces.home))){
                state="bounds";return false;
            }
            HomeMotion p=surfaces.motion;
            ticket=surfaces.origin>0?surfaces.origin:-(long)appId;
            route="armed";state="waitClose";
            offered=quick.prepareRelease(ticket,p.x,p.y,r.width()*p.scale,r.height()*p.scale,
                    p.radius*p.scale,r.width(),surfaces.screenHeight,appId,surfaces.live(),handler,ok->{
                if(retired || accepted)return;
                waitMs=elapsed(released);
                ready=ok;
                if(!ok){state="notReady";decline();}
                else if(heldTrack!=null){resumed++;resume();}
            });
            if(!offered){state="noChannel";return false;}
            newest=pending=this;
            return handler.postDelayed(expire,235);
        }
        // The first frame acknowledgement may trail WM by a few ms.
        // A decline is legal while a previous transition is still active.
        // Recheck the same head on the Shell looper, without retaining or
        // invoking an Xposed chain or issuing a second back request.
        boolean waitForPose(Object item,SurfaceControl.Transaction st) throws Exception {
            Object prior=known.get(prep);
            if(prior==null)return false;
            for(Object track:tracks){
                if(activeTransition.get(track)!=prior)continue;
                List<?> queue=(List<?>)readyTransitions.get(track);
                if(queue.isEmpty() || queue.get(0)!=item)return false;
                heldTrack=track;heldClose=item;heldTx=st;
                state="waitPose";return true;
            }
            return false;
        }
        void resume(){
            Object track=heldTrack,item=heldClose;
            SurfaceControl.Transaction st=heldTx;
            heldTrack=heldClose=null;heldTx=null;
            if(track==null)return;
            try {
                List<?> queue=(List<?>)readyTransitions.get(track);
                if(!queue.isEmpty() && item==queue.get(0) && activeTransition.get(track)==known.get(prep)){
                    if(!ready)surfaces.preserve(st);
                    processQueue.invoke(transitions,track);
                }
            }catch(Throwable e){error("defer",e);}
        }
        void expire(){
            if(retired || accepted)return;
            if("waitClose".equals(state))state="noClose";
            decline();
        }
        void decline() {
            if(accepted || retired)return;
            aborted++;lastDecline=state;
            close();
            onDecline.run();
        }
        void keep(SurfaceControl.Transaction t) {
            // Even a declined handoff must not reset the held workspace in
            // the merge transaction before the fallback has begun.
            if(retired || accepted)return;
            try {surfaces.preserve(t);}catch(Throwable ignored){}
            handler.post(this::decline);
        }
        boolean queue(IBinder id,Object info,SurfaceControl.Transaction st,
                      SurfaceControl.Transaction ft) throws Exception {
            if(accepted)return id==real && info==realInfo;
            merged++;
            if(retired || pending!=this || id==null || st==null || ft==null || id==prep
                    || token.get(back)!=prep || openInfo.get(back)!=prepared
                    || onFinish.get(back)!=null || openCompleted.get(back)==null
                    || !closeRequested.getBoolean(back) || finishPrep.get(back)==null){
                state="changed";return false;
            }
            List<?> list=(List<?>)changes.invoke(info);
            if(!ExitMatch.full(list.size(),(int)type.invoke(info),(int)rootCount.invoke(info))){
                state="otherTransition"+type.invoke(info)+"_"+list.size()+"_"+rootCount.invoke(info);return false;
            }
            Object active=known.get(id);
            if(active==null || activeInfo.get(active)!=info || activeStart.get(active)!=st){
                state="untracked";return false;
            }
            Object prior=preferred.get(active);
            route=prior==null?"none":prior.getClass().getSimpleName();
            if(prior!=null && prior!=back && prior!=remoteHandler){state="otherHandler";return false;}
            Object a=null,h=null,wall=null,child=null;
            int af=0,hf=0,wm=0,cf=0,extras=0;
            for(Object change:list){
                int m=(int)mode.invoke(change),f=(int)flags.invoke(change);
                Object task=getTask.invoke(change);
                if((f&ExitMatch.WALLPAPER)!=0 && task==null && (m==1 || m==3 || m==6) && wall==null) {
                    wall=change;wm=m;continue;
                }
                SurfaceControl sc=(SurfaceControl)leash.invoke(change);
                if(sc==null || !sc.isValid()){state="badLayer";return false;}
                int actual=(int)layerId.invoke(sc);
                if(task==null) {
                    if(f==0x80000000) {
                        Rect bounds=(Rect)endBounds.invoke(change);
                        if(ExitMatch.element(f,m,actual,appId,homeId,bounds.width(),bounds.height(),
                                surfaces.bounds().width(),surfaces.screenHeight)){
                            extras++;continue;
                        }
                    }
                    if(child!=null || actual<=0 || actual==appId || actual==homeId) {
                        state="otherChild";return false;
                    }
                    child=change;cf=f;continue;
                }
                boolean home=actual==homeId;
                if(!validTask(task,home?2:1) || (home && !launcher(task)) ||
                        !ExitMatch.layer(home,home?homeId:appId,actual,home?homeTask:appTask,
                                taskId.getInt(task),m,f)) {
                    state="wrongLayer"+(home?"H":"A")+m+"_"+Integer.toHexString(f);return false;
                }
                Rect r=(Rect)endBounds.invoke(change);
                int start=(int)startRotation.invoke(change),end=(int)endRotation.invoke(change);
                if(!ExitMatch.bounds(surfaces.bounds().width(),surfaces.screenHeight,
                        r.left,r.top,r.width(),r.height(),start,end)){
                    state="rotate"+r.width()+"x"+r.height()+"_"+start+"_"+end;return false;
                }
                if(home){h=change;hf=f;opening=sc;}else{a=change;af=f;closing=sc;}
            }
            if(child!=null && a!=null){
                Object p=parent.invoke(child),act=activity.invoke(child);
                boolean relation=p!=null && p.equals(container.invoke(a));
                int targetTask=act==null?-1:(int)activityTask.invoke(act);
                Rect r=(Rect)endBounds.invoke(child);
                if(!ExitMatch.embedded(cf,(int)mode.invoke(child),(int)mode.invoke(a),relation,
                        appTask,targetTask,(int)endDisplay.invoke(child)) ||
                        !ExitMatch.bounds(surfaces.bounds().width(),surfaces.screenHeight,r.left,r.top,
                                r.width(),r.height(),(int)startRotation.invoke(child),(int)endRotation.invoke(child))){
                    state="embedded"+Integer.toHexString(cf)+"_"+relation+"_"+(targetTask==appTask)
                            +"_"+r.width()+"x"+r.height();return false;
                }
            }
            if(a==null || h==null){state="pair";return false;}
            if(!ready){
                if(waitForPose(active,st))return true;
                state="earlyMerge";return false;
            }
            try {
                // Keep all task/window identities, timings, bounds, start
                // and finish transactions supplied by WM. Only the owner
                // of the predictive part changes for these two tasks.
                setFlags.invoke(a,af&~ExitMatch.PREDICTIVE);
                setFlags.invoke(h,hf&~ExitMatch.PREDICTIVE);
                if(child!=null)setFlags.invoke(child,cf&~ExitMatch.PREDICTIVE);
                if(wall!=null && wm==6)setMode.invoke(wall,3);
                Object remote=findRemote(info);
                if(remote==null){state="noFilter";return false;}
                IBinder binder=(IBinder)runner.invoke(remote);
                if(binder==null || !binder.isBinderAlive()){state="noRunner";return false;}
                if(override.invoke(remoteHandler,id,info,true)!=remote){state="noRoute";return false;}
                real=id;realInfo=info;startTx=st;finishTx=ft;
                preferred.set(active,remoteHandler);
                onFinish.set(back,(Runnable)this::finishPrepare);
                accepted=true;
            } finally {
                if(!accepted){
                    preferred.set(active,prior);
                    setFlags.invoke(a,af);setFlags.invoke(h,hf);
                    if(child!=null)setFlags.invoke(child,cf);
                    if(wall!=null && wm==6)setMode.invoke(wall,wm);
                }
            }
            if(child!=null)embedded++;
            elements+=extras;
            queued++;
            state="queued";
            playing.put(id,this);
            handler.removeCallbacks(expire);
            // Returning without the merge callback leaves the real close
            // on the track. Only then finish PREPARE through Shell itself.
            if(!handler.post(onDone))onDone.run();
            return true;
        }
        void finishPrepare() {
            if(pending==this)pending=null;
            try {
                SurfaceControl.Transaction prior=(SurfaceControl.Transaction)finishPrep.get(back);
                if(prior!=null && prior!=startTx){
                    // Fold PREPARE cleanup in front of the real CLOSE. No
                    // intermediate traversal can show a full-screen task.
                    try(SurfaceControl.Transaction both=new SurfaceControl.Transaction()) {
                        both.merge(prior).merge(startTx);
                        startTx.merge(both);
                    }
                }
            } catch(Throwable error){error("fold",error);}
            try {
                finishOpen.invoke(back);
            } catch(Throwable error){error("finishPrepare",error);}
            finally {
                try {closeRequested.setBoolean(back,false);} catch(Throwable ignored){}
            }
            if(!retired)handler.postDelayed(overdue,1800);
        }
        StageFrame stage(Object recents) {
            return new StageFrame(this,recents,startTx);
        }
        void attach(Object recents,SurfaceControl.Transaction t) throws Exception {
            if(retired || !accepted || bound)return;
            ArrayMap<?,?> map=(ArrayMap<?,?>)recentsMap.get(recents);
            SurfaceControl app=(SurfaceControl)map.get(closing),home=(SurfaceControl)map.get(opening);
            if(app==null || home==null || !app.isValid() || !home.isValid() ||
                    !LayerMatch.disjoint(appId,homeId,(int)layerId.invoke(app),(int)layerId.invoke(home))){
                state="noWrapper";return;
            }
            staged++;
            surfaces.seed(t,app);
            surfaces.adopt(t,opening,home);
            bound=quick.bindRecents(ticket,appId,(int)layerId.invoke(app));
            if(bound)binds++;
            startTime=SystemClock.uptimeMillis();
            dispatchMs=elapsed(released);
            sent++;
            if(ticket<0) passive++;
            onStart.run();
            state=bound?"recents":"bindLost";
            input(recents);
            if(surfaces.live()) t.addTransactionCommittedListener(handler::post,this::startReveal);
        }
        void incoming(Object info) throws Exception {
            if(retired || !bound)return;
            int k=(int)type.invoke(info);
            if(k!=1 && k!=3)return;
            for(Object ch:(List<?>)changes.invoke(info)){
                Object t=getTask.invoke(ch);
                int m=(int)mode.invoke(ch);
                if((m==1 || m==3) && validTask(t,1)){
                    interrupts++;
                    if(taskId.getInt(t)==appTask)reopens++;
                    break;
                }
            }
        }
        void input(Object recents) {
            if(retired || real==null || playing.get(real)!=this || !bound)return;
            try {
                if(real!=recentsToken.get(recents))return;
                Object value=recentsType.get(recents);
                consumer=value instanceof Enum<?> e?e.name():"unknown";
                if(!"EXIT_TO_HOME".equals(consumer))return;
                // Use Xiaomi's own per-transition input consumer and its
                // focusTopTask path. Shell disables this at the end or merge.
                inputConsumer.invoke(recents,true);
                enabled++;
            }catch(Throwable e){error("consumer",e);}
        }
        void startReveal() {
            if(retired || reveal!=null || !surfaces.live())return;
            try {
                reveal=ValueAnimator.ofFloat(0f,1f);
                reveal.setDuration(springs.duration);
                reveal.setInterpolator(null);
                reveal.addUpdateListener(a->{
                    if(retired || !surfaces.live())return;
                    float ms=a.getAnimatedFraction()*springs.duration;
                    try(SurfaceControl.Transaction frame=new SurfaceControl.Transaction()){
                        surfaces.releaseFrame(frame,springs.workspace.at(ms),springs.blur.at(ms));
                        frame.apply();
                    }catch(Throwable ignored){}
                });
                reveal.start();
                blended++;
            }catch(Throwable e){blendFallback++;error("reveal",e);}
        }
        void retire(boolean finished) {
            if(retired)return;
            retired=true;
            playing.remove(real);
            handler.removeCallbacks(overdue);
            if(reveal!=null){reveal.removeAllUpdateListeners();reveal.cancel();}
            if(newest==this){
                newest=null;quick.retire(ticket);
                lastMs=elapsed(startTime);
                if(finished && bound)state="recentsDone";
            }
            if(finished){done++;if(startTime>0 && elapsed(startTime)<65)instant++;}
            else timedOut++;
            // Never replay a close on an early completion. It can be a
            // real merge into a fresh launch, already managed by Home.
            try {
                if(finished)surfaces.retire(finishTx);
                else try(SurfaceControl.Transaction t=new SurfaceControl.Transaction()){
                    surfaces.retire(t);
                    t.apply();
                }
            }catch(Throwable ignored){}
        }
        void close() {
            if(accepted || retired)return;
            retired=true;
            if(pending==this)pending=null;
            handler.removeCallbacks(expire);
            if(offered && newest==this){newest=null;quick.retire(ticket);}
            if(heldTrack!=null)resume();
        }
    }
    private static int elapsed(long t){return t>0?(int)Math.min(9999,Math.max(0,SystemClock.uptimeMillis()-t)):-1;}
    Flight handoff(HomeSurfaces surfaces,long released,Runnable completed,Runnable fallback,Runnable started) {
        attempts++;
        Flight f=new Flight(surfaces,released,completed,fallback,started);
        try {if(f.send())return f;}
        catch(Throwable e){f.error("send",e);}
        f.close();
        return null;
    }
    String report(){return "exit="+state+" exits="+attempts+","+sent+","+done+","+timedOut+","+failures
                +" dispatchMs="+dispatchMs+","+waitMs+" identity="+identity+" mixedHome="+mixedHomes+" exitMs="+lastMs
                +" wmRoute="+route+" wmClose="+merged+","+queued+","+staged+","+binds
                +" embedded="+embedded+" elements="+elements+" resumed="+resumed+" declineReason="+lastDecline
                +" consumer="+consumer+" interrupt="+enabled+","+interrupts+","+reopens
                +" backdrop="+covers+","+missingWallpaper+","+skipped+" blend="+blended+","+blendFallback
                +" passive="+passive+" skippedExit="+aborted+","+instant;}
}
