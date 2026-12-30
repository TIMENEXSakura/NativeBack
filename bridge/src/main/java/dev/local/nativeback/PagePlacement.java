package dev.local.nativeback;

import android.graphics.Rect;
import android.graphics.RectF;
import android.view.SurfaceControl;
import android.view.animation.Transformation;
import android.window.BackEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import io.github.libxposed.api.XposedInterface.Chain;

/**
 * Optional mirror of the stock LEFT rectangles on a RIGHT gesture. Both
 * targets keep the original Shell springs and velocity. Never reflect pixels,
 * input events or the swipeEdge that travels to an application.
 */
final class PagePlacement {
    private final Endpoint link;
    private volatile Object page,task;
    private boolean installed;
    PagePlacement(Endpoint link){this.link=link;}
    void install(Entry e,ClassLoader loader) throws Exception {
        String base="com.android.wm.shell.back.";
        Class<?> parent=loader.loadClass(base+"CrossActivityBackAnimation");
        Class<?> normal=loader.loadClass(base+"DefaultCrossActivityBackAnimation");
        Class<?> other=loader.loadClass(base+"CrossTaskBackAnimation");
        Method closing=Shape.method(normal,"preparePreCommitClosingRectMovement",void.class,int.class);
        Method update=Shape.method(other,"updateGestureBackProgress",void.class,float.class,BackEvent.class);
        Method pageTransform=Shape.method(parent,"applyTransform",void.class,SurfaceControl.class,
                RectF.class,float.class,Transformation.class,loader.loadClass(parent.getName()+"$FlingMode"));
        Method taskTransform=Shape.method(other,"applyTransform",void.class,SurfaceControl.class,RectF.class,float.class);
        Field pageBounds=Shape.field(parent,"backAnimRect",Rect.class);
        Field taskBounds=Shape.field(other,"mStartTaskRect",Rect.class);
        Field right=Shape.field(other,"mIsRightEdge",boolean.class);
        Method resetTask=Shape.method(other,"finishAnimation",void.class);
        // Resolve everything first. A partially installed set always passes through.
        for(Method m:parent.getDeclaredMethods()) if(m.getName().equals("applyTransform$default") ||
                m.getName().equals("startBackAnimation") || m.getName().equals("access$onGestureProgress")) e.deoptimize(m);
        for(Method m:other.getDeclaredMethods()) if(m.getName().startsWith("updatePostCommit")
                || m.getName().equals("onGestureProgress") || m.equals(update)) e.deoptimize(m);
        e.hook(pageTransform).intercept(chain -> transform(chain,page,pageBounds));
        e.hook(taskTransform).intercept(chain -> transform(chain,task,taskBounds));
        e.hook(closing).intercept(chain -> {
            page=null;
            if(!installed || (int)chain.getArg(0)!=1 || !link.mirror()) return chain.proceed();
            Object self=chain.getThisObject();
            Rect r=(Rect)pageBounds.get(self);
            if(r==null || r.isEmpty()) return chain.proceed();
            page=self;
            link.mirroredPages++;
            // Geometry only. The real event and controller both retain EDGE_RIGHT.
            return chain.proceed(new Object[]{0});
        });
        e.hook(resetTask).intercept(chain -> {
            try {return chain.proceed();}
            finally {task=null;}
        });
        e.hook(update).intercept(chain -> {
            Object self=chain.getThisObject();
            if(!installed || !right.getBoolean(self)) {task=null;return chain.proceed();}
            if(task!=self) {
                if(!link.mirror()) return chain.proceed();
                Rect r=(Rect)taskBounds.get(self);
                if(r==null || r.isEmpty()) return chain.proceed();
                task=self;
                link.mirroredTasks++;
            }
            right.setBoolean(self,false);
            try {return chain.proceed();}
            finally {right.setBoolean(self,true);}
        });
        installed=true;
    }
    private Object transform(Chain chain,Object owner,Field bounds) throws Throwable {
        if(!installed || owner==null || owner!=chain.getThisObject()) return chain.proceed();
        Rect r=(Rect)bounds.get(owner);
        RectF frame=(RectF)chain.getArg(1);
        if(r==null || r.isEmpty() || frame==null || frame.isEmpty()) return chain.proceed();
        float l=frame.left, h=frame.right;
        float axis=(float)r.left+r.right;
        if(!Float.isFinite(h) || !Float.isFinite(l) || axis<=0) return chain.proceed();
        // Store the original geometry exactly. The next progress and release
        // both interpolate in the same coordinate space. Mirror only the
        // destination rectangles while Shell writes this frame's transaction.
        frame.left=axis-h;
        frame.right=axis-l;
        link.mirrorFrames++;
        try {return chain.proceed();}
        finally {frame.left=l;frame.right=h;}
    }
}
