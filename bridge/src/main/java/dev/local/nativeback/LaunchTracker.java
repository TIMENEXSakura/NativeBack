package dev.local.nativeback;

import android.content.ComponentName;
import android.graphics.Rect;
import android.os.IBinder;
import android.os.SystemClock;
import android.view.SurfaceControl;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** Passive observer. Original TransitionInfo and all transactions stay untouched. */
final class LaunchTracker {
    final Method ready;
    private final Method type,changes,mode,taskInfo,endBounds,display,window,kind;
    private final Field id,user,base,top;
    private final IconTargets icons;
    volatile int opening,departures,seen,errors;
    LaunchTracker(ClassLoader loader, IconTargets icons) throws ReflectiveOperationException {
        this.icons=icons;
        Class<?> transitions=loader.loadClass("com.android.wm.shell.transition.Transitions");
        Class<?> info=Class.forName("android.window.TransitionInfo");
        Class<?> ch=Class.forName("android.window.TransitionInfo$Change");
        Class<?> t=Class.forName("android.app.TaskInfo");
        ready=Shape.method(transitions,"onTransitionReady",void.class,IBinder.class,info,
                SurfaceControl.Transaction.class,SurfaceControl.Transaction.class);
        type=info.getMethod("getType");changes=info.getMethod("getChanges");
        taskInfo=ch.getMethod("getTaskInfo");mode=ch.getMethod("getMode");endBounds=ch.getMethod("getEndAbsBounds");
        display=t.getMethod("getDisplayId");window=t.getMethod("getWindowingMode");kind=t.getMethod("getActivityType");
        id=t.getField("taskId");user=t.getField("userId");base=t.getField("baseActivity");top=t.getField("topActivity");
    }
    private boolean launcher(Object t) throws Exception {
        if((int)kind.invoke(t)!=2 || user.getInt(t)!=0) return false;
        ComponentName front=(ComponentName)top.get(t),first=(ComponentName)base.get(t);
        return HomePolicy.stockTarget(front==null?null:front.getPackageName(),
                first==null?null:first.getPackageName());
    }
    void observe(Object info) {
        try {
            int k=(int)type.invoke(info);
            if(k==13 || k==14 || k==15) return; // never lose origin on predictive preview
            long time=SystemClock.elapsedRealtime();
            boolean leaving=false,entering=false,ambiguous=false;
            int task=0;
            Rect bounds=null;
            for(Object ch:(List<?>)changes.invoke(info)) {
                Object t=taskInfo.invoke(ch);
                if(t==null || (int)display.invoke(t)!=0) continue;
                int m=(int)mode.invoke(ch);
                if(m!=1 && m!=2 && m!=3 && m!=4) continue;
                boolean open=m==1 || m==3;
                if(launcher(t)) {
                    if(open) entering=true; else leaving=true;
                } else if(open && (int)kind.invoke(t)==1) {
                    if((int)window.invoke(t)!=1 || user.getInt(t)!=0) {ambiguous=true;continue;}
                    int other=id.getInt(t);
                    if(task!=0 && task!=other) ambiguous=true;
                    task=other;
                    bounds=(Rect)endBounds.invoke(ch);
                }
            }
            if(entering) {icons.clear(time);return;}
            if(task!=0) opening++;
            if(!leaving) return;
            departures++;
            if(ambiguous || task<=0 || bounds==null || bounds.left!=0 || bounds.top!=0) {
                icons.clear(time);return;
            }
            icons.opened(task,bounds.width(),bounds.height(),time);
            seen++;
        } catch(Throwable ignored){errors++;icons.clear(SystemClock.elapsedRealtime());}
    }
    String report(){return "iconWM="+opening+","+departures+","+seen+","+errors;}
}
