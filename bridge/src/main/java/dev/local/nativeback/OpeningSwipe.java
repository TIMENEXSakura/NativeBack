package dev.local.nativeback;

import android.content.ComponentName;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.SurfaceControl;
import android.view.animation.Interpolator;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * A real OPEN can still be playing when WM refuses startBackNavigation.
 * Reuse only that transition's two activity containers and their dimmer.
 * The normal animation thread still computes crops, applies transactions
 * and finishes the transition, including Xiaomi's open/close merge.
 */
final class OpeningSwipe {
    private final Executor animation;
    private final Map<?,?> infos,groups;
    private final Object manager;
    private final Method type,changes,mode,task,activityInfo,activityTask,component,bounds,display,
            leash,rotation,endRotation,debugId,layerId,goal,post;
    private final Field container,layer,object,wrappers,meta,tid,merging,spring,owner,property,
            currentValue,velocity,clock,running,force,pending,ending;
    private final Class<?> window,dimmer,auxiliary;
    private final Interpolator easing;
    private volatile Drive current;
    private volatile int found,controlled,frames,commits,cancels,merged,timeout,errors;
    private volatile int anchor,last,count;
    private volatile String state="idle";

    OpeningSwipe(Object controller) throws Exception {
        if(!OpeningOrigins.installed) throw new IllegalStateException("factory");
        ClassLoader loader=controller.getClass().getClassLoader();
        String pkg="com.android.wm.shell.common.transition.";
        String base=OpeningOrigins.BASE;
        Class<?> impl=loader.loadClass(pkg+"MiuiTransitionHandler");
        Object transitions=Shell.read(controller,"mTransitions");
        Object handler=null;
        for(Object h:(List<?>)Shell.read(transitions,"mHandlers")) if(impl.isInstance(h)){
            if(handler!=null) throw new IllegalStateException("ambiguous");
            handler=h;
        }
        if(handler==null) throw new NoSuchFieldException("handler");
        animation=(Executor)Shell.read(handler,"mAnimExecutor");
        infos=(Map<?,?>)Shell.read(handler,"mTransitions");
        Class<?> m=loader.loadClass(base+"MiuiSpringAnimationManager");
        manager=Shape.select(m,"getInstance",true,m).invoke(null);
        groups=(Map<?,?>)Shape.field(m,"mRunningAnimGroupMapByTransition",Map.class).get(manager);
        Class<?> group=loader.loadClass(base+"MiuiSpringAnimationGroup");
        Class<?> wrapper=loader.loadClass(base+"MiuiSpringAnimationWrapper");
        Class<?> data=loader.loadClass(base+"MiuiShellTransitionInfo");
        Class<?> node=loader.loadClass(base+"MiuiAnimationContainer");
        Class<?> dyn=loader.loadClass(base+"spring.MiuiDynamicAnimation");
        Class<?> anim=loader.loadClass(base+"spring.MiuiSpringAnimation");
        Class<?> engine=loader.loadClass(base+"spring.MiuiSpringForce");
        window=loader.loadClass(base+"MiuiAnimationWindowContainer");
        auxiliary=loader.loadClass(base+"MiuiAnimationObject");
        dimmer=loader.loadClass(pkg+"MiuiTransitionDimmer");
        container=Shape.field(group,"mMiuiAnimationContainer",node);
        layer=Shape.field(node,"mLeash",SurfaceControl.class);
        object=Shape.field(auxiliary,"mObject",Object.class);
        wrappers=Shape.field(group,"mMiuiSpringAnimations",List.class);
        meta=Shape.field(group,"mMiuiShellTransitionInfo",data);
        tid=Shape.field(data,"mTransitionId",int.class);
        merging=Shape.field(data,"mIsMergeOtherTransition",boolean.class);
        spring=Shape.field(wrapper,"mMiuiSpringAnimation",anim);
        owner=Shape.field(wrapper,"mMiuiSpringAnimationGroup",group);
        property=Shape.field(wrapper,"mType",int.class);
        currentValue=Shape.field(dyn,"mValue",float.class);
        velocity=Shape.field(dyn,"mVelocity",float.class);
        clock=Shape.field(dyn,"mLastFrameTime",long.class);
        running=Shape.field(dyn,"mRunning",boolean.class);
        force=Shape.field(anim,"mSpring",engine);
        pending=Shape.field(anim,"mPendingPosition",float.class);
        ending=Shape.field(anim,"mEndRequested",boolean.class);
        goal=Shape.method(engine,"getFinalPosition",float.class);
        Class<?> info=Class.forName("android.window.TransitionInfo");
        Class<?> ch=Class.forName("android.window.TransitionInfo$Change");
        type=info.getMethod("getType");changes=info.getMethod("getChanges");
        debugId=info.getMethod("getDebugId");
        mode=ch.getMethod("getMode");task=ch.getMethod("getTaskInfo");
        activityInfo=ch.getMethod("getActivityTransitionInfo");
        activityTask=activityInfo.getReturnType().getMethod("getTaskId");
        component=ch.getMethod("getActivityComponent");
        bounds=ch.getMethod("getEndAbsBounds");display=ch.getMethod("getEndDisplayId");
        rotation=ch.getMethod("getStartRotation");endRotation=ch.getMethod("getEndRotation");
        leash=ch.getMethod("getLeash");layerId=SurfaceControl.class.getMethod("getLayerId");
        post=Choreographer.class.getMethod("postCallback",int.class,Runnable.class,Object.class);
        Class<?> curves=loader.loadClass("com.android.wm.shell.shared.animation.Interpolators");
        easing=(Interpolator)curves.getField("BACK_GESTURE").get(null);
    }
    String report() {
        return "opening="+found+","+controlled+","+frames+","+commits+","+cancels+","+merged+","+timeout+","+errors
                +" onset="+state+" seek="+anchor+","+last+","+count;
    }
    private Drive skip(String why){state=why;return null;}
    private int layerOf(Object value) throws Exception {
        return value instanceof SurfaceControl sc && sc.isValid()?(int)layerId.invoke(sc):-1;
    }
    // Called only on WM Shell's main executor, for a tracker with no existing callback.
    Drive capture(long key,ComponentName focus,int width,int height,int displayRotation) {
        try {
            if(focus==null || (key>>>32)!=1) return skip("focus");
            if(infos.size()!=1) return skip("active-"+infos.size());
            Map.Entry<?,?> entry=infos.entrySet().iterator().next();
            Object info=entry.getValue();
            int kind=(int)type.invoke(info);
            if(kind!=1) return skip("type-"+kind);
            found++;
            List<?> nodes=(List<?>)changes.invoke(info);
            if(nodes.size()!=2) return skip("count-"+nodes.size());
            int enter=-1,leave=-1,opening=0,closing=0;
            for(Object ch:nodes) {
                if(task.invoke(ch)!=null) return skip("task-window");
                int m=(int)mode.invoke(ch);
                Rect rect=(Rect)bounds.invoke(ch);
                if(rect==null || rect.left!=0 || rect.top!=0 || rect.width()!=width || rect.height()!=height)
                    return skip("bounds");
                int d=(int)display.invoke(ch),start=(int)rotation.invoke(ch),end=(int)endRotation.invoke(ch);
                if(!OpeningMotion.stableDisplay(m,d,start,end,displayRotation))
                    return skip("display-"+m+"-"+d+"-"+start+"-"+end+"-"+displayRotation);
                int id=layerOf(leash.invoke(ch));
                if(id<=0) return skip("layer");
                Object parent=activityInfo.invoke(ch);
                if(parent!=null && (int)activityTask.invoke(parent)!=(int)key) return skip("task");
                ComponentName activity=(ComponentName)component.invoke(ch);
                if(activity==null || !focus.getPackageName().equals(activity.getPackageName()))
                    return skip("package");
                if(m==1) {
                    if(!focus.equals(activity)) return skip("activity");
                    opening=m;enter=id;
                } else {closing=m;leave=id;}
            }
            if(enter<=0 || leave<=0 || enter==leave || !OpeningMotion.pair(opening,closing,key,0,nodes.size()))
                return skip("pair-"+opening+"-"+closing);
            int id=(int)debugId.invoke(info);
            if(id<0 || current!=null) return skip("overlap");
            Drive d=new Drive(entry.getKey(),id,enter,leave,focus);
            state="found";current=d;
            try {animation.execute(d::begin);}
            catch(Throwable t) {d.stop("dispatch");throw t;}
            return d;
        } catch(Throwable unsupported) {errors++;return skip("skip-"+unsupported.getClass().getSimpleName());}
    }

    private final class Track {
        final Object group,info,wrapper,value;
        final float start,grab,end;
        Track(Object g,Object data,Object w,Object anim,float initial,float visible,float finish) {
            group=g;info=data;wrapper=w;value=anim;
            start=initial;grab=visible;end=finish;
        }
        boolean active() throws Exception {
            return owner.get(wrapper)==group && !merging.getBoolean(info) && running.getBoolean(value)
                    && !ending.getBoolean(value) && pending.getFloat(value)==Float.MAX_VALUE
                    && (float)goal.invoke(force.get(value))==end;
        }
        void apply(float p) throws Exception {
            // In this ROM a zero frame clock means "publish current value".
            // Its frame callback immediately advances the clock to this vsync.
            // No elapsed time debt, disabled scheduler or custom transaction.
            currentValue.setFloat(value,OpeningMotion.seek(start,grab,p));
            velocity.setFloat(value,0);
            clock.setLong(value,0);
        }
    }

    final class Drive implements Runnable {
        final ComponentName target;
        private final Object token;
        private final int id,enter,leave;
        private final long began=SystemClock.uptimeMillis();
        private final ArrayList<Track> tracks=new ArrayList<>();
        private volatile float progress;
        private volatile long released;
        private volatile boolean stopped;
        private Choreographer choreographer;
        private Track primary;
        Drive(Object token,int id,int enter,int leave,ComponentName target){
            this.token=token;this.id=id;this.enter=enter;this.leave=leave;this.target=target;
        }
        void move(float p) {
            if(!stopped && released==0 && Float.isFinite(p))progress=Math.max(0f,Math.min(1f,p));
        }
        void release(boolean commit) {
            if(stopped || released!=0) return;
            if(!commit) {cancels++;released=-1;}
            else {commits++;released=SystemClock.uptimeMillis();}
        }
        boolean owns(){return !stopped && current==this;}
        private void stop(String why) {
            stopped=true;
            if(current==this){state=why;current=null;}
            tracks.clear();
            primary=null;
        }
        // Snapshot membership under the same locks as the OEM manager. Never
        // hold either lock while calling code on an animation or the scheduler.
        private String collect() throws Exception {
            Object[] snapshot;
            synchronized(manager) {
                if(!(groups.get(id) instanceof Map<?,?> m)) return "missing";
                snapshot=m.values().toArray();
            }
            if(snapshot.length<2 || snapshot.length>6) return "groups-"+snapshot.length;
            int mask=0;
            for(Object g:snapshot) {
                Object data=meta.get(g),node=container.get(g);
                if(tid.getInt(data)!=id || merging.getBoolean(data)) return "merged";
                int l=layerOf(layer.get(node));
                if(l<=0) return "invalid";
                boolean win=window.isInstance(node);
                if(win) {
                    if(l!=enter && l!=leave) return "different";
                } else if(!auxiliary.isInstance(node) || !dimmer.isInstance(object.get(node))) return "other";
                Object[] springs;
                synchronized(g){springs=((List<?>)wrappers.get(g)).toArray();}
                if(springs.length==0 || tracks.size()+springs.length>28) return "properties";
                for(Object w:springs) {
                    int k=property.getInt(w);
                    if(k<0 || k>11 || k==10) return "kind-"+k;
                    Object a=spring.get(w);
                    Float start=OpeningOrigins.initial(a);
                    if(start==null) return "origin";
                    float visible=currentValue.getFloat(a),finish=(float)goal.invoke(force.get(a));
                    if(!OpeningMotion.usable(start,visible,finish)) return "range-"+k;
                    Track track=new Track(g,data,w,a,start,visible,finish);
                    if(!track.active() || clock.getLong(a)<=0) return "inactive-"+k;
                    if(win && k>=1 && k<=8 && Math.abs(start-finish)>.0001f) {
                        mask|=l==enter?1:2;
                        if(l==enter && (primary==null || k==1)) primary=track;
                    }
                    tracks.add(track);
                }
            }
            if(mask!=3 || primary==null) return "motion-"+mask;
            return null;
        }
        void begin() {
            try {
                if(!owns() || released!=0) {stop("late");return;}
                String issue=collect();
                if(issue!=null){stop(issue);return;}
                anchor=Math.round(1000*(primary.grab-primary.start)/(primary.end-primary.start));
                last=anchor;count=tracks.size();
                choreographer=Choreographer.getInstance();
                schedule();
                controlled++;state="scrub";
            } catch(Throwable t) {errors++;stop("start-"+t.getClass().getSimpleName());}
        }
        private void schedule() throws Exception {
            // Input phase on the *animation* looper precedes AnimationHandler
            // and the manager's traversal. Both windows use one progress sample.
            post.invoke(choreographer,0,this,this);
        }
        @Override public void run() {
            try {
                if(!owns()) return;
                long now=SystemClock.uptimeMillis(),up=released;
                if(up<0){stop("resume");return;}
                if(!OpeningMotion.ongoing(now-began,up==0?-1:now-up)) {timeout++;stop("expired");return;}
                if(!infos.containsKey(token)){stop("ended");return;}
                for(int i=0;i<tracks.size();i++) {
                    if(!tracks.get(i).active()) {
                        if(up>0){merged++;stop("merged");}
                        else stop("changed");
                        return;
                    }
                }
                float p=easing.getInterpolation(progress);
                if(!Float.isFinite(p)){stop("curve");return;}
                for(int i=0;i<tracks.size();i++)tracks.get(i).apply(p);
                frames++;last=Math.round(anchor*(1f-p));
                schedule();
            } catch(Throwable t) {errors++;stop("seek-"+t.getClass().getSimpleName());}
        }
    }
}
