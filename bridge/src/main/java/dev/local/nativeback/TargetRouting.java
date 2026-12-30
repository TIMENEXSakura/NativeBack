package dev.local.nativeback;

import android.graphics.Rect;
import android.os.IBinder;
import android.view.SurfaceControl;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Reconcile TRANSIT_PREPARE_BACK_NAVIGATION changes with the two animation
 * targets in the controller. Apply the Android 17 CHANGE classification only
 * for a positively identified closing surface. No persistent WM state changes.
 */
final class TargetRouting {
    final Method prepare;
    private final Field owner, apps, leash, mode, taskId;
    private final Method getType,getChanges,getLeash,getMode,getFlags,setMode,setFlags,layerId,name;
    private final int prepType,change,backFlag;
    private final ActivityOrder activityOrder;
    volatile int inspected, fixes, errors, groups, pages, orderErrors;
    private volatile String order="idle";

    /** Keep optional fields independent of the core routing hook. */
    private static final class ActivityOrder {
        final Field prefix,rect,translucent,task;
        final Method windowMode,display;
        private ActivityOrder(Class<?> remote) throws ReflectiveOperationException {
            prefix=remote.getField("prefixOrderIndex");
            rect=remote.getField("screenSpaceBounds");
            translucent=remote.getField("isTranslucent");
            task=remote.getField("taskInfo");
            windowMode=task.getType().getMethod("getWindowingMode");
            display=task.getType().getMethod("getDisplayId");
        }
        static ActivityOrder resolve(Class<?> remote) {
            try { return new ActivityOrder(remote); }
            catch(ReflectiveOperationException ignored) { return null; }
        }
        boolean fullscreen(Object a,Object b) throws ReflectiveOperationException {
            Rect r=(Rect)rect.get(a);
            if(r==null || r.left!=0 || r.top!=0 || r.isEmpty() || !r.equals(rect.get(b))
                    || translucent.getBoolean(a) || translucent.getBoolean(b)) return false;
            Object ta=task.get(a),tb=task.get(b);
            return ta!=null && tb!=null && (int)windowMode.invoke(ta)==1 && (int)windowMode.invoke(tb)==1
                    && (int)display.invoke(ta)==0 && (int)display.invoke(tb)==0;
        }
    }
    volatile String state="idle";

    TargetRouting(ClassLoader l,Class<?> controller) throws ReflectiveOperationException {
        Class<?> handler=l.loadClass(controller.getName()+"$BackTransitionHandler");
        Class<?> info=Class.forName("android.window.TransitionInfo");
        Class<?> ch=Class.forName("android.window.TransitionInfo$Change");
        Class<?> remote=Class.forName("android.view.RemoteAnimationTarget");
        Class<?> finish=l.loadClass("com.android.wm.shell.transition.Transitions$TransitionFinishCallback");
        Class<?> tx=SurfaceControl.Transaction.class;
        prepare=Shape.method(handler,"handlePrepareTransition",boolean.class,IBinder.class,info,tx,tx,finish);
        owner=Shape.field(handler,"this$0",controller);
        apps=Shape.field(controller,"mApps",Array.newInstance(remote,0).getClass());
        leash=remote.getField("leash");
        mode=remote.getField("mode");
        taskId=remote.getField("taskId");
        activityOrder=ActivityOrder.resolve(remote);
        getType=info.getMethod("getType");
        getChanges=info.getMethod("getChanges");
        getLeash=ch.getMethod("getLeash");
        getMode=ch.getMethod("getMode");
        getFlags=ch.getMethod("getFlags");
        setMode=ch.getMethod("setMode",int.class);
        setFlags=ch.getMethod("setFlags",int.class);
        layerId=SurfaceControl.class.getMethod("getLayerId");
        name=SurfaceControl.class.getMethod("getName");
        Class<?> wm=Class.forName("android.view.WindowManager");
        prepType=wm.getField("TRANSIT_PREPARE_BACK_NAVIGATION").getInt(null);
        change=wm.getField("TRANSIT_CHANGE").getInt(null);
        backFlag=info.getField("FLAG_BACK_GESTURE_ANIMATED").getInt(null);
        if (prepType!=13 || change!=6 || backFlag!=0x20000) throw new NoSuchFieldException("unexpected transition ABI");
    }

    final class Edit {
        private final Object target;
        private final int oldMode,oldFlags;
        private Edit(Object target,int oldMode,int oldFlags) {
            this.target=target;this.oldMode=oldMode;this.oldFlags=oldFlags;
        }
        void restore() {
            try {setMode.invoke(target,oldMode);} catch(Throwable t) {errors++;}
            try {setFlags.invoke(target,oldFlags);} catch(Throwable t) {errors++;}
        }
    }

    Edit before(Object handler,Object info,Object transaction) {
        Edit edit=null;
        try {
            if ((int)getType.invoke(info)!=prepType) return null;
            inspected++;
            Object[] targets=(Object[])apps.get(owner.get(handler));
            List<?> changes=(List<?>)getChanges.invoke(info);
            int count=changes.size();
            if(targets==null || targets.length!=2) {
                state="targets-"+(targets==null?-1:targets.length)+"-n"+count;
                return null;
            }
            int open=-1,close=-1;
            SurfaceControl openingParent=null,closingParent=null;
            String openName=null,closeName=null;
            Object openTarget=null,closeTarget=null;
            int openTask=-1,closeTask=-1;
            for (Object target:targets) {
                if (target==null) return null;
                SurfaceControl parent=(SurfaceControl)leash.get(target);
                if(parent==null || !parent.isValid()) {state="invalid";return null;}
                String label=(String)name.invoke(parent);
                if(mode.getInt(target)==0) {
                    open=LayerMatch.childId(label); openingParent=parent; openTarget=target;
                    openName=label; openTask=taskId.getInt(target);
                } else if(mode.getInt(target)==1) {
                    close=LayerMatch.childId(label); closingParent=parent; closeTarget=target;
                    closeName=label; closeTask=taskId.getInt(target);
                }
            }
            if (!LayerMatch.unique(open,close)) {state="unmatched-n"+count;return null;}
            Object opening=null,closing=null;
            StringBuilder summary=new StringBuilder().append(count);
            for (Object c:changes) {
                SurfaceControl child=(SurfaceControl)getLeash.invoke(c);
                if(child==null || !child.isValid()) continue;
                int id=(int)layerId.invoke(child);
                if (id==open) {
                    if (opening!=null) return null;
                    opening=c;
                } else if(id==close) {
                    if (closing!=null) return null;
                    closing=c;
                }
                if(summary.length()<68) summary.append('-').append(id==open?"o":id==close?"c":"u")
                        .append(getMode.invoke(c)).append(((int)getFlags.invoke(c)&backFlag)!=0?"b":"n");
            }
            state=summary.toString();
            if(opening==null || closing==null || openingParent==null || closingParent==null) return null;
            int from=(int)getMode.invoke(closing),flags=(int)getFlags.invoke(closing);
            if(!LayerMatch.canRoute((int)getMode.invoke(opening),from,flags)) return null;
            edit=new Edit(closing,from,flags);
            setFlags.invoke(closing,flags|backFlag);
            setMode.invoke(closing,change);
            SurfaceControl child=(SurfaceControl)getLeash.invoke(closing);
            // setupStartState has already made a TO_FRONT layer transparent.
            // An actual CHANGE starts with the existing opaque page in view.
            // Correct this in Shell's start transaction, never a later frame.
            SurfaceControl.Transaction start=(SurfaceControl.Transaction)transaction;
            start.reparent(child,closingParent).setAlpha(child,1f);
            fixes++;
            // Shell's opaque background is relative to the entering leash.
            // If WM assigns equal Z, it can cover the current page as well.
            // Order only the two disposable parents, in the SAME transaction
            // that Shell applies. No finish-time writes to real activities.
            order="skip";
            if(!LayerMatch.disjoint(open,close,(int)layerId.invoke(openingParent),
                    (int)layerId.invoke(closingParent))) return edit;
            int openFlags=(int)getFlags.invoke(opening);
            if (LayerMatch.orderFragments(openName,closeName,openTask,closeTask,count,openFlags,flags)) {
                start.setLayer(openingParent,1).setLayer(closingParent,2);
                groups++;
                order="fragment";
            } else if(activityOrder!=null) {
                try {
                    int low=activityOrder.prefix.getInt(openTarget),high=activityOrder.prefix.getInt(closeTarget);
                    if(LayerMatch.orderActivities(openName,closeName,openTask,closeTask,
                            count,openFlags,flags,low,high)) {
                        if(activityOrder.fullscreen(openTarget,closeTarget)) {
                            start.setLayer(openingParent,low).setLayer(closingParent,high);
                            pages++;
                            order="activity";
                        } else order="window";
                    } else order="pair";
                } catch(ReflectiveOperationException ignored) { orderErrors++;order="unavailable"; }
            } else order="unsupported";
            return edit;
        } catch(Throwable t) {
            if(edit!=null) edit.restore();
            errors++;
            state="skip-"+t.getClass().getSimpleName();
            return null;
        }
    }
    String report() {return "routes="+inspected+","+fixes+","+errors+" groups="+groups+" pages="+pages+","+orderErrors+","+order+" flow="+state;}
}
