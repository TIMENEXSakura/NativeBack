package dev.local.nativeback;

import android.graphics.Rect;
import android.view.SurfaceControl;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** The ROM places these two color layers in display space, outside the scaled task. */
final class FreeformLayers {
    private final Field closing,entering,transaction,scrim,background,color,taskInfo,taskId,leash,crop;
    private final Method mode,display;
    private final Method radius;
    private final Endpoint link;
    private SurfaceControl last;

    static boolean applies(int displayId,int windowMode,int openId,int closeId) {
        return displayId==0 && windowMode==5 && openId>=0 && openId==closeId;
    }

    FreeformLayers(Entry entry,ClassLoader loader,Endpoint link) throws Exception {
        this.link=link;
        radius=SurfaceControl.Transaction.class.getMethod("setCornerRadius",SurfaceControl.class,float.class);
        Class<?> animation=loader.loadClass("com.android.wm.shell.back.CrossActivityBackAnimation");
        Class<?> bg=loader.loadClass("com.android.wm.shell.back.BackAnimationBackground");
        Class<?> target=Class.forName("android.view.RemoteAnimationTarget");
        crop=Shape.field(animation,"cropRect",Rect.class);
        closing=Shape.field(animation,"closingTarget",target);
        entering=Shape.field(animation,"enteringTarget",target);
        transaction=Shape.field(animation,"transaction",SurfaceControl.Transaction.class);
        scrim=Shape.field(animation,"scrimLayer",SurfaceControl.class);
        background=Shape.field(animation,"background",bg);
        color=Shape.field(bg,"mBackgroundSurface",SurfaceControl.class);
        taskInfo=target.getField("taskInfo");
        taskId=target.getField("taskId");
        leash=target.getField("leash");
        mode=taskInfo.getType().getMethod("getWindowingMode");
        display=taskInfo.getType().getMethod("getDisplayId");
        Method apply=Shape.method(animation,"applyTransaction",void.class);
        entry.deoptimize(animation.getDeclaredMethod("startBackAnimation",Class.forName("android.window.BackMotionEvent")));
        entry.hook(apply).intercept(chain->{
            try {beforeApply(chain.getThisObject());}
            catch(ReflectiveOperationException | RuntimeException | LinkageError e){link.layerErrors++;}
            return chain.proceed();
        });
        link.layerReady=true;
    }

    private void beforeApply(Object animation) throws ReflectiveOperationException {
        Object from=closing.get(animation),to=entering.get(animation);
        if(from==null || to==null)return;
        Object task=taskInfo.get(from);
        if(task==null || !applies((int)display.invoke(task),(int)mode.invoke(task),
                taskId.getInt(to),taskId.getInt(from)))return;
        SurfaceControl parent=(SurfaceControl)leash.get(to);
        SurfaceControl.Transaction tx=(SurfaceControl.Transaction)transaction.get(animation);
        if(parent==null || !parent.isValid() || tx==null)return;
        // Shell reapplies the display radius every frame. The freeform task
        // already clips both pages, including the one moving out.
        radius.invoke(tx,parent,0f);
        SurfaceControl moving=(SurfaceControl)leash.get(from);
        boolean valid=moving!=null && moving.isValid() && moving!=parent;
        if(valid)radius.invoke(tx,moving,0f);
        SurfaceControl shade=(SurfaceControl)scrim.get(animation);
        if(shade==null || shade==last || !shade.isValid())return;
        SurfaceControl fill=(SurfaceControl)color.get(background.get(animation));
        // Back transparent pixels with Shell's own task color. Use local
        // coordinates so the fill follows the outgoing transform and alpha.
        if(fill!=null && fill.isValid()){
            tx.setVisibility(fill,false);
            Rect bounds=(Rect)crop.get(animation);
            if(valid && bounds!=null && !bounds.isEmpty()){
                radius.invoke(tx,fill,0f);
                tx.reparent(fill,moving).setLayer(fill,-1).setPosition(fill,0f,0f)
                        .setCrop(fill,bounds).setVisibility(fill,true);
            }
        }
        tx.reparent(shade,parent).setLayer(shade,1);
        last=shade;
        link.layerFixes++;
    }
}
