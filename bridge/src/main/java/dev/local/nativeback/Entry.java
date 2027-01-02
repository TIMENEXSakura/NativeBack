package dev.local.nativeback;

import android.os.Process;
import android.os.Bundle;
import android.util.Log;

import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import android.animation.Animator;
import android.animation.ValueAnimator;
import io.github.libxposed.api.XposedModule;

/** Separate SystemUI, Home and explicitly enabled app paths. Never hooks system_server. */
public final class Entry extends XposedModule {
    private static final String UI = "com.android.systemui";
    private static final String TAG = "NativeBack";
    private static final String BACK = "com.android.wm.shell.back.";
    private boolean sysui, installed;
    private String process;
    private Endpoint link;

    @Override public void onModuleLoaded(ModuleLoadedParam p) {
        if (p.isSystemServer()) return;
        if (Process.myUid()/100000!=0) return;
        if ("com.miui.home".equals(p.getProcessName()) && Process.is64Bit()) {
            try {System.loadLibrary("nativeback");}
            catch(LinkageError|RuntimeException t) {Log.w(TAG,"Launcher integration unavailable",t);}
        }
        process=p.getProcessName();
        sysui = UI.equals(process);
    }

    @Override public synchronized void onPackageReady(PackageReadyParam pkg) {
        if(installed || process==null)return;
        if(SidebarSearch.PKG.equals(pkg.getPackageName())){
            if(SidebarSearch.matches(process,pkg.getPackageName())){
                installed=true;
                SidebarSearch.install(this,pkg.getClassLoader());
            }
            return;
        }
        if(!process.equals(pkg.getPackageName()))return;
        if(!sysui){
            if(ScreenshotFocus.PACKAGE.equals(process)){
                installed=true;
                ScreenshotFocus.install(this,pkg.getClassLoader());
                return;
            }
            if(!AppPolicy.HOME.equals(process) && pkg.isFirstPackage()){
                installed=true;NativeOptIn.install(this,process,pkg.getApplicationInfo());
            }
            return;
        }
        if(!UI.equals(pkg.getPackageName()))return;
        installed=true;
        try {
            ClassLoader loader=pkg.getClassLoader();
            Class<?> controller = loader.loadClass("com.android.wm.shell.back.BackAnimationController");
            Class<?> edge = loader.loadClass(UI+".navigationbar.gestural.EdgeBackGestureHandler");
            Method dump = controller.getDeclaredMethod("dump", PrintWriter.class, String.class);
            VisualOptions.attach(this);
            try { StatusIconTone.attach(this,loader); }
            catch(Throwable ignored) { /* Screen sampling and theme remain independent. */ }
            link = new Endpoint(loader);
            try {link.overview.install(this,loader);}
            catch(Throwable ignored){Log.w(TAG,"Optional recents commands unavailable");}
            try {link.route.install(this,loader);}
            catch(Throwable t) {link.route.fault("bind",t);Log.w(TAG,"Independent navigation unavailable",t);}
            try {
                LaunchTracker tracking=new LaunchTracker(loader,link.icons);
                hook(tracking.ready).intercept(chain -> {
                    try {tracking.observe(chain.getArgs().get(1));}
                    catch(Throwable ignored){}
                    return chain.proceed();
                });
                link.launcher=tracking;
            } catch(Throwable ignored){Log.w(TAG,"Home icon targets unavailable");}
            try {
                Class<?> receiver=loader.loadClass("com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.MulWinSwitchEventController$EventReceiver");
                Class<?> base=Class.forName("android.view.InputEventReceiver");
                if(!base.isAssignableFrom(receiver)) throw new NoSuchMethodException();
                Shape.field(receiver,"mInputMonitor",Class.forName("android.view.InputMonitor"));
                Method onInput=Shape.method(receiver,"onInputEvent",void.class,android.view.InputEvent.class);
                link.quick.feed.install();
                hook(onInput).intercept(chain->{
                    try {
                        if(chain.getArgs().get(0) instanceof android.view.MotionEvent e) link.quick.feed.event(e);
                    } catch(Throwable ignored) {}
                    return chain.proceed();
                });
            } catch(Throwable error) { link.quick.feed.source="missing-"+error.getClass().getSimpleName(); }
            try {
                Class<?> proxy=loader.loadClass(UI+".shared.recents.ILauncherProxy$Stub$Proxy");
                Method initialize=Shape.method(proxy,"onInitialize",void.class,Bundle.class);
                hook(initialize).intercept(chain -> {
                    try {if(!link.route.separate()) link.quick.offer((Bundle)chain.getArgs().get(0));}
                    catch(Throwable ignored) {}
                    return chain.proceed();
                });
            } catch(Throwable ignored) {Log.w(TAG,"Quickstep initialization unavailable");}
            try {OpeningOrigins.install(this,loader);}
            catch(Throwable unsupported) {Log.w(TAG,"Partial opening unavailable");}
            guardStatusBar(loader);
            TargetRouting routes=new TargetRouting(loader,controller);
            link.routing=routes;
            hook(routes.prepare).intercept(chain -> {
                TargetRouting.Edit edit=null;
                if(link.ownsBack()) {
                    edit=routes.before(chain.getThisObject(),chain.getArgs().get(1),chain.getArgs().get(2));
                }
                boolean accepted=false;
                try {
                    Object result=chain.proceed();
                    accepted=Boolean.TRUE.equals(result);
                    return result;
                } finally {
                    // Shell retains the same TransitionInfo for the close/merge.
                    // It must see one opening page for the entire transaction.
                    if(edit!=null && !accepted) edit.restore();
                }
            });
            for (Method m:routes.prepare.getDeclaringClass().getDeclaredMethods())
                if(m.getName().equals("startAnimation")) deoptimize(m);
            try {new FreeformLayers(this,loader,link);}
            catch(Throwable unsupported) {Log.w(TAG,"Freeform decor unavailable",unsupported);}
            try {new PagePlacement(link).install(this,loader);}
            catch(Throwable unsupported) {link.placement="unavailable";}
            for (String key : new String[]{"onInit", "getBackAnimationImpl"}) {
                hook(controller.getDeclaredMethod(key)).intercept(chain -> {
                    Object result=chain.proceed();
                    link.attach(chain.getThisObject());
                    return result;
                });
            }
            hook(dump).intercept(chain -> {
                Object result=chain.proceed();
                try {
                    link.attach(chain.getThisObject());
                    link.dump((PrintWriter) chain.getArgs().get(0));
                } catch (Throwable ignored) {}
                return result;
            });
            // updateIsEnabled() is a tracing-only stub on the pinned HyperOS build.
            // Keep the OEM object as the source of settings and SysUiState.
            for (Method m : edge.getDeclaredMethods()) {
                if (!m.getName().equals("updateIsEnabled") && !m.getName().equals("setBackAnimation")
                        && !m.getName().equals("updateCurrentUserResources")) continue;
                hook(m).intercept(chain -> {
                    Object result=chain.proceed();
                    link.edge(chain.getThisObject());
                    return result;
                });
            }
            for (var ctor : edge.getDeclaredConstructors()) {
                hook(ctor).intercept(chain -> {
                    Object result=chain.proceed();
                    link.edge(chain.getThisObject());
                    return result;
                });
            }
        } catch (Throwable error) { Log.w(TAG,"Original gestures retained", error); }
    }

    // On this exact build customizeStatusBarAppearance and setStatusBarCustomizer
    // are no-ops. R8 left resetStatusBarCustomization as a literal throw null.
    // Resolve every call site before offering Quickstep a gesture endpoint.
    private void guardStatusBar(ClassLoader loader) throws Exception {
        Class<?> bg=loader.loadClass(BACK+"BackAnimationBackground");
        Class<?> activity=loader.loadClass(BACK+"CrossActivityBackAnimation");
        Class<?> task=loader.loadClass(BACK+"CrossTaskBackAnimation");
        Method reset=bg.getDeclaredMethod("resetStatusBarCustomization");
        if (reset.getReturnType()!=void.class) throw new NoSuchMethodException("reset");
        reset.setAccessible(true);
        hook(reset).intercept(chain -> {
            link.resets.incrementAndGet();
            return null;
        });
        guardCaller(loader.loadClass(activity.getName()+"$onGestureCommitted$1"),
                "onAnimationUpdate",ValueAnimator.class,null,null);
        guardCaller(loader.loadClass(activity.getName()+"$onGestureCommitted$2"),
                "onAnimationEnd",Animator.class,activity,"finishAnimation");
        guardCaller(loader.loadClass(task.getName()+"$1"),
                "onAnimationEnd",Animator.class,task,"finishAnimation");
        guardCaller(task,"lambda$onGestureCommitted$0",ValueAnimator.class,task,"applyTransaction");
        // The task update lambda can itself be inlined through both of these.
        for (Method m:task.getDeclaredMethods()) {
            if (m.getName().startsWith("$r8$lambda$") && m.getParameterCount()==2
                    && m.getParameterTypes()[1]==ValueAnimator.class) deoptimize(m);
        }
        deoptimize(loader.loadClass(task.getName()+"$$ExternalSyntheticLambda0")
                .getDeclaredMethod("onAnimationUpdate",ValueAnimator.class));
        link.reset=reset;
    }

    private void guardCaller(Class<?> target,String name,Class<?> arg,
                             Class<?> owner,String tailName) throws Exception {
        Method caller=target.getDeclaredMethod(name,arg);
        Field outer=owner==null || target==owner ? null : target.getDeclaredField("this$0");
        Method tail=owner==null ? null : owner.getDeclaredMethod(tailName);
        if (outer!=null) outer.setAccessible(true);
        if (tail!=null) tail.setAccessible(true);
        deoptimize(caller);
        final int updateType=arg!=ValueAnimator.class?0:owner==null?2:3;
        hook(caller).intercept(chain -> {
            if(updateType!=0) {
                try {link.onPostCommitFrame((ValueAnimator)chain.getArgs().get(0),updateType);}
                catch(Throwable ignored) {}
            }
            try {
                return chain.proceed();
            } catch (NullPointerException npe) {
                // Only handle the exact known ROM stub if ART still inlined it.
                // Preserve the code following reset, including surface cleanup.
                if (!Session.fromResetStub(npe)) throw npe;
                link.recovered.incrementAndGet();
                if (tail!=null) {
                    Object self=chain.getThisObject();
                    tail.invoke(outer==null ? self : outer.get(self));
                }
                return null;
            }
        });
    }
}
