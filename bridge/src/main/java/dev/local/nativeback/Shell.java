package dev.local.nativeback;

import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.MotionEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.Executor;

/** Android 17 BackAnimation client. The controller, navigation query, targets and
 * animation runners all remain owned by the SystemUI WM Shell instance. */
final class Shell {
    private static final String MODULE="dev.local.nativeback", UI="com.android.systemui";
    private static final ComponentName VERIFIED=new ComponentName(MODULE,Stage.VerifiedV4.class.getName());
    private static final ComponentName TRIAL=new ComponentName(MODULE,Stage.TrialV4.class.getName());
    private static final ComponentName MIRROR=new ComponentName(MODULE,Stage.MirrorV4.class.getName());
    volatile boolean mirror,interop,force;
    private final LauncherRoute route;
    final Executor executor;
    final Context context;
    private final IconTargets icons;
    private final QuickstepLink quick;
    final Object background;
    private final Object c, api, activityTasks, registry;
    private final Method motion, threshold, trigger, thresholds, isIdle, getProgress;
    private final Method isPrepared, getType, focusedTask, startNavigation, startAnimation;
    private final Method isAnimationCallback, localProgress, disableLocalProgress;
    volatile int appGestures, shellProgress;
    volatile boolean homeRunner;
    private volatile HomeAnimation home;
    private volatile String homeState="waiting";
    private boolean homeUnavailable;
    private final Field receivedNull, dispatched, startThreshold, initialX, activeCallback;
    private final Field info, currentTracker, queuedTracker, adapter, started, committing, supported;
    volatile String mode="checking", reason="initializing";
    private volatile boolean healthy;
    private long installedAt;

    Shell(Object controller,IconTargets icons,QuickstepLink quick,LauncherRoute route) throws ReflectiveOperationException {
        this.route=route;
        this.icons=icons;this.quick=quick;
        c=controller;
        executor=(Executor)read(c,"mShellExecutor");
        context=(Context)read(c,"mContext");
        Class<?> t=Class.forName("android.window.BackTouchTracker");
        currentTracker=Shape.field(c.getClass(),"mCurrentTracker",t);
        queuedTracker=Shape.field(c.getClass(),"mQueuedTracker",t);
        if(currentTracker.equals(queuedTracker)) throw new NoSuchFieldException("duplicate tracker");
        Object tracker=currentTracker.get(c);
        background=read(c,"mAnimationBackground");
        activityTasks=read(c,"mActivityTaskManager");
        focusedTask=Class.forName("android.app.IActivityTaskManager").getMethod("getFocusedRootTaskInfo");
        registry=read(c,"mShellBackAnimationRegistry");
        // Do not consume the dirty bit via getSupportedAnimators().
        supported=field(registry,"mSupportedAnimators");
        adapter=field(c,"mBackAnimationAdapter");
        started=field(c,"mBackGestureStarted");
        committing=field(c,"mPostCommitAnimationInProgress");
        info=Shape.field(c.getClass(),"mBackNavigationInfo",Class.forName("android.window.BackNavigationInfo"));
        isPrepared=info.getType().getMethod("isPrepareRemoteAnimation");
        getType=info.getType().getMethod("getType");
        isAnimationCallback=info.getType().getMethod("isAnimationCallback");
        localProgress=info.getType().getMethod("isAppProgressGenerationAllowed");
        disableLocalProgress=info.getType().getMethod("disableAppProgressGenerationAllowed");
        Class<?> contract=Shape.contract(c.getClass(),"com.android.wm.shell.back.BackAnimation");
        Field implementation=null;
        for (Field f:c.getClass().getDeclaredFields()) {
            if (!contract.isAssignableFrom(f.getType()) || java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            if (implementation!=null) throw new NoSuchFieldException("multiple animation clients");
            implementation=f;
        }
        if (implementation==null) throw new NoSuchFieldException("animation client");
        implementation.setAccessible(true);
        api=implementation.get(c);
        if (!contract.isInstance(api)) throw new NoSuchMethodException("BackAnimationImpl");
        motion=Shape.method(contract,"onBackMotion",void.class,float.class,float.class,int.class,int.class,int.class);
        threshold=Shape.method(contract,"onThresholdCrossed",void.class);
        trigger=Shape.method(contract,"setTriggerBack",void.class,boolean.class);
        thresholds=Shape.method(contract,"setSwipeThresholds",void.class,float.class,float.class,float.class);
        startNavigation=Shape.method(c.getClass(),"startBackNavigation",void.class,t);
        startAnimation=Shape.method(c.getClass(),"startPredictiveBackAnimationIfNeeded",void.class);
        receivedNull=Shape.field(c.getClass(),"mReceivedNullNavigationInfo",boolean.class);
        dispatched=Shape.field(c.getClass(),"mOnBackStartDispatched",boolean.class);
        activeCallback=field(c,"mActiveCallback");
        startThreshold=Shape.field(t,"mStartThresholdX",float.class);
        initialX=Shape.field(t,"mInitTouchX",float.class);
        isIdle=tracker.getClass().getMethod("isInInitialState");
        getProgress=tracker.getClass().getMethod("getProgress",float.class);
    }

    static Field field(Object o,String name) throws ReflectiveOperationException {
        Field f=o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    static Object read(Object o,String name) throws ReflectiveOperationException {
        return field(o,name).get(o);
    }

    private volatile HomeSprings springs;
    private volatile String springStatus="pending";
    private volatile ComponentName registeredHome,registeredOverview;
    private void loadSurfaces(PackageManager pm){
        try{
            var home=pm.resolveActivity(LauncherRoute.homeIntent().setPackage(AppPolicy.HOME),
                    PackageManager.MATCH_DEFAULT_ONLY);
            if(home!=null && home.activityInfo!=null)
                registeredHome=new ComponentName(home.activityInfo.packageName,home.activityInfo.name);
        }catch(RuntimeException unavailable){}
        try{
            var res=context.getResources();
            int key=res.getIdentifier("config_recentsComponentName","string","android");
            if(key!=0)registeredOverview=ComponentName.unflattenFromString(res.getString(key));
        }catch(RuntimeException unavailable){}
    }
    // Classify the very same root-task snapshot that is used for routing. Never
    // infer a launcher surface just from the package (settings are app windows).
    private int surface(Object task,ComponentName top,int kind) throws Exception {
        if(!AppPolicy.HOME.equals(top.getPackageName()))return LauncherSurface.APP;
        Class<?> tc=task.getClass();
        ComponentName recents=route.stockRecents();
        return LauncherSurface.resolve(top.getPackageName(),top.getClassName(),
                tc.getField("userId").getInt(task),(int)tc.getMethod("getDisplayId").invoke(task),
                kind,top.equals(registeredHome),top.equals(recents) || top.equals(registeredOverview));
    }
    // This path is for the physical swipe-up receiver only.
    int launcherSurface(){
        try{
            Object task=focusedTask.invoke(activityTasks);
            if(task==null)return -1;
            Class<?> tc=task.getClass();
            ComponentName top=(ComponentName)tc.getField("topActivity").get(task);
            if(top==null)return -1;
            return surface(task,top,(int)tc.getMethod("getActivityType").invoke(task));
        }catch(Exception unavailable){return -1;}
    }
    void suspendForCrash(){
        healthy=false;
        force=false;
        mode="safe";
        reason=quick.guard.state();
        quick.inputStopped();
    }
    boolean preflight(ClassLoader systemUiLoader,boolean resume) throws Exception {
        PackageManager pm=context.getPackageManager();
        PackageInfo module=pm.getPackageInfo(MODULE,0);
        // Detect a stale module in a still-running host. Host package versions
        // never decide eligibility. Method and field contracts do.
        if (module.getLongVersionCode()!=BuildConfig.VERSION_CODE || module.lastUpdateTime<=0) {
            mode="mismatch";
            return false;
        }
        installedAt=module.lastUpdateTime;
        if(!quick.guard.attach(context,installedAt,resume)){
            suspendForCrash();
            return false;
        }
        // WM Shell is a shared library on this phone. Its parent loader
        // cannot see the MIUIX classes packaged in SystemUI itself.
        try {
            springs=HomeSprings.bind(systemUiLoader);
            springStatus=springs.report();
        } catch(Throwable t) {
            springStatus="shell-"+t.getClass().getSimpleName();
            android.util.Log.w("NativeBack","MIUIX binding unavailable",t);
        }
        loadSurfaces(pm);
        healthy=true;
        return enabled();
    }

    boolean enabled() throws Exception {
        if (!healthy || quick.guard.paused()) return false;
        PackageManager pm=context.getPackageManager();
        PackageInfo pkg=pm.getPackageInfo(MODULE,0);
        if (installedAt!=pkg.lastUpdateTime || pkg.applicationInfo==null || !pkg.applicationInfo.enabled) {
            healthy=false;
            quick.inputStopped();
            mode="changed";
            return false;
        }
        int yes=PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        mirror=pm.getComponentEnabledSetting(MIRROR)==yes;
        interop=LauncherRoute.flag(context,Stage.InteropV5.class);
        mode=pm.getComponentEnabledSetting(VERIFIED)==yes?"enabled":
                pm.getComponentEnabledSetting(TRIAL)==yes?"trial":"probe";
        force="enabled".equals(mode) && LauncherRoute.flag(context,Stage.ForceV8.class);
        quick.configureEdge(force);
        return true;
    }

    boolean keyguardLocked() {
        KeyguardManager km=context.getSystemService(KeyguardManager.class);
        return km!=null && km.isKeyguardLocked();
    }

    // Separate from eligibleFocus: never enable Home, recents, or an unlocked
    // predictive preview while a secure camera or other show-when-locked app is up.
    Focus lockFocus() throws Exception {
        if(!enabled() || !force || !keyguardLocked())return null;
        PowerManager pm=context.getSystemService(PowerManager.class);
        if(pm==null || !pm.isInteractive() ||
                Settings.Global.getInt(context.getContentResolver(),"force_fsg_nav_bar",0)!=1)return null;
        Object t=focusedTask.invoke(activityTasks);
        if(t==null)return null;
        Class<?> tc=t.getClass();
        ComponentName page=(ComponentName)tc.getField("topActivity").get(t);
        if(page==null || !GestureRules.allowed(mode,page.getPackageName(),page.getClassName()))return null;
        int kind=(int)tc.getMethod("getActivityType").invoke(t);
        ComponentName home=route.target();
        boolean desktop=AppPolicy.HOME.equals(page.getPackageName()) || home!=null && home.equals(page);
        if(!GestureRules.lockWindow((int)tc.getMethod("getDisplayId").invoke(t),kind,
                (int)tc.getMethod("getWindowingMode").invoke(t),tc.getField("isVisible").getBoolean(t),
                tc.getField("isFocused").getBoolean(t),desktop,force,pm.isInteractive()))return null;
        long key=taskKey(t);
        return key==0?null:new Focus(key,page);
    }
    boolean unlocked() {
        KeyguardManager km=context.getSystemService(KeyguardManager.class);
        PowerManager pm=context.getSystemService(PowerManager.class);
        return km!=null && !km.isKeyguardLocked() && pm!=null && pm.isInteractive()
                && Settings.Global.getInt(context.getContentResolver(),"force_fsg_nav_bar",0)==1;
    }

    // The current task is sampled twice for a chained gesture. Both lookups
    // include the user id. A recycled task id from another profile cannot win.
    static long taskKey(Object task) throws Exception {
        Class<?> tc=task.getClass();
        int id=tc.getField("taskId").getInt(task),user=tc.getField("userId").getInt(task);
        return user<0 || id<0 ? 0 : ((user+1L)<<32)|id;
    }
    record Focus(long task,ComponentName page,int surface,boolean freeform){
        Focus(long task,ComponentName page){this(task,page,LauncherSurface.APP,false);}
    }
    long eligibleTask() throws Exception {
        Focus focus=eligibleFocus();
        return focus==null?0:focus.task();
    }
    Focus eligibleFocus() throws Exception {
        if (!enabled() || !unlocked()) {reason="unavailable"; return null;}
        Object task=focusedTask.invoke(activityTasks);
        if (task==null) {reason="noTop"; return null;}
        Class<?> tc=task.getClass();
        ComponentName top=(ComponentName)tc.getField("topActivity").get(task);
        if(top==null){reason="noTop";return null;}
        int kind=(int)tc.getMethod("getActivityType").invoke(task);
        int surface=force ? surface(task,top,kind) : LauncherSurface.APP;
        boolean launcher=LauncherSurface.systemEdge(surface,force,route.separate());
        if (!launcher && !GestureRules.allowed(mode,top.getPackageName(),top.getClassName())) {
            reason="outside";return null;
        }
        ComponentName destination=route.target();
        boolean settings=GestureRules.launcherSettings(top.getPackageName(),top.getClassName());
        if(settings && taskKey(task)>>>32!=1) {reason="profile";return null;}
        boolean thirdHome=kind==2 && (settings || destination!=null && destination.getPackageName().equals(top.getPackageName()))
                && "enabled".equals(mode) && (taskKey(task)>>>32)==1;
        int display=(int)tc.getMethod("getDisplayId").invoke(task);
        int windowMode=(int)tc.getMethod("getWindowingMode").invoke(task);
        boolean freeform=windowMode==5 && !launcher && GestureRules.freeformEdge(display,windowMode,kind,
                tc.getField("isFocused").getBoolean(task),tc.getField("isVisible").getBoolean(task));
        if (display!=0 || (windowMode!=1 && !freeform) ||
                (kind!=1 && !thirdHome && !launcher)) {
            reason="window";return null;
        }
        List<?> types=(List<?>)supported.get(registry);
        homeRunner=types.contains(1);
        if (adapter.get(c)==null || !types.contains(2) || !types.contains(3)) {reason="runners";return null;}
        reason=freeform?"freeform":"ok";
        long key=taskKey(task);
        return key==0?null:new Focus(key,top,surface,freeform);
    }

    boolean sameFreeform(long key,ComponentName page) {
        try {
            Focus current=eligibleFocus();
            return current!=null && GestureRules.sameFreeform(key,current.task(),current.freeform(),
                    page.equals(current.page()));
        } catch(Exception unavailable) {return false;}
    }

    ComponentName currentPage(long key) {
        try {
            Object t=focusedTask.invoke(activityTasks);
            return t!=null && taskKey(t)==key?(ComponentName)t.getClass().getField("topActivity").get(t):null;
        } catch(Throwable unavailable){return null;}
    }
    // A pair of spring windows alone doesn't prove the newly opening page
    // accepts predictive back. Remember a single positive WM result, in
    // memory, for this task/component. Never scrub app-managed containers.
    private Focus verifiedPage;
    private long verifiedAt;
    private volatile int protectedOpenings;
    void observed(long key,ComponentName page,int type,boolean prepared){
        if(page==null)return;
        if(type==2 && prepared){
            verifiedPage=new Focus(key,page);verifiedAt=android.os.SystemClock.uptimeMillis();
        }else if(verifiedPage!=null && verifiedPage.task()==key && page.equals(verifiedPage.page())){
            verifiedPage=null;
        }
    }
    private boolean canScrub(long task,ComponentName top){
        String pkg=top.getPackageName();
        if(AppPolicy.PROBE.equals(pkg))return Session.matchesProbe(2,pkg,top.getClassName());
        if(AppPolicy.HOME.equals(pkg))return false;
        if(verifiedPage==null || verifiedPage.task()!=task || !top.equals(verifiedPage.page())
                || android.os.SystemClock.uptimeMillis()-verifiedAt>180000)return false;
        try{
            var ai=context.getPackageManager().getActivityInfo(top,0);
            if((boolean)ai.getClass().getMethod("hasOnBackInvokedCallbackEnabled").invoke(ai))
                return (boolean)ai.getClass().getMethod("isOnBackInvokedCallbackEnabled").invoke(ai);
            return (boolean)ai.applicationInfo.getClass().getMethod("isOnBackInvokedCallbackEnabled").invoke(ai.applicationInfo);
        }catch(Throwable ignored){return false;}
    }
    private volatile OpeningSwipe opening;
    private volatile String availability="standby";
    OpeningSwipe.Drive opening(long task,ComponentName top,int width,int height) {
        // This path requires an existing pair of same-app activity
        // springs. A launcher task or HOME can never enter it.
        if(interop || top==null || availability.startsWith("off")) return null;
        if(!canScrub(task,top)){protectedOpenings++;return null;}
        if(opening==null) {
            try {opening=new OpeningSwipe(c);}
            catch(Throwable t){availability="off-"+t.getClass().getSimpleName();return null;}
        }
        try {
            var screen=context.getSystemService(android.hardware.display.DisplayManager.class).getDisplay(0);
            if(screen==null)return null;
            return opening.capture(task,top,width,height,screen.getRotation());
        }catch(Throwable ignored){return null;}
    }
    String openingReport() {
        OpeningSwipe value=opening;
        return "openingGuard="+protectedOpenings+" "+(value==null?"opening="+availability:value.report());
    }
    boolean idle() throws Exception {
        return !started.getBoolean(c) && !committing.getBoolean(c)
                && (boolean)isIdle.invoke(currentTracker.get(c))
                && (boolean)isIdle.invoke(queuedTracker.get(c));
    }
    boolean finishing(Object tracker) throws Exception {
        return tracker!=null && currentTracker.get(c)==tracker && !started.getBoolean(c)
                && (boolean)isIdle.invoke(queuedTracker.get(c));
    }
    FollowUp.Previous previous(long source,long released,boolean commit) {
        try {
            int type=type();
            if(!prepared() || (type!=2 && type!=3 && !(type==1 && !commit))) return null;
            long dest=source;
            if(commit && type==3) {
                dest=0;
                Object[] apps=(Object[])read(c,"mApps");
                if(apps==null || apps.length!=2) return null;
                for(Object a:apps) {
                    Class<?> t=a.getClass();
                    if(t.getField("mode").getInt(a)!=0) continue;
                    Object task=t.getField("taskInfo").get(a);
                    if(task==null || dest!=0) return null;
                    dest=taskKey(task);
                    if((int)dest!=t.getField("taskId").getInt(a) || dest==source) return null;
                }
                if(dest<=0) return null;
            }
            return new FollowUp.Previous(source,dest,released,type,commit,currentTracker.get(c));
        } catch(Exception ignored) {return null;}
    }
    void whenIdle(Runnable next) throws ReflectiveOperationException {
        Object transitions=read(c,"mTransitions");
        Shape.method(transitions.getClass(),"runOnIdle",void.class,Runnable.class).invoke(transitions,next);
    }

    int bottomSource(int width,int height) throws Exception {
        if(route.separate() || !enabled() || !unlocked()) return 0;
        android.graphics.Point now=new android.graphics.Point();
        context.getSystemService(android.hardware.display.DisplayManager.class).getDisplay(0).getRealSize(now);
        if(now.x!=width || now.y!=height) return 0;
        Object task=focusedTask.invoke(activityTasks);
        if(task==null) return 0;
        Class<?> type=task.getClass();
        ComponentName top=(ComponentName)type.getField("topActivity").get(task);
        if(top==null || (int)type.getMethod("getDisplayId").invoke(task)!=0
                || (int)type.getMethod("getWindowingMode").invoke(task)!=1) return 0;
        int kind=(int)type.getMethod("getActivityType").invoke(task);
        if(kind==2) return "enabled".equals(mode) && AppPolicy.HOME.equals(top.getPackageName())
                && type.getField("userId").getInt(task)==0 ? 2 : 0;
        return kind==1 && GestureRules.allowed(mode,top.getPackageName(),top.getClassName()) ? 1 : 0;
    }

    Object transitions() throws Exception {return read(c,"mTransitions");}
    android.os.Handler wmHandler() throws Exception {return (android.os.Handler)read(c,"mHandler");}
    HomeSprings curves(){return springs;}
    Object foreground(){try{return focusedTask.invoke(activityTasks);}catch(Throwable e){return null;}}
    int liftedTask(ComponentName target) throws Exception {
        if(target==null || !enabled() || !unlocked() || !"enabled".equals(mode)) return 0;
        if(context.getSystemService(ActivityManager.class).getLockTaskModeState()!=ActivityManager.LOCK_TASK_MODE_NONE)
            return 0;
        Object info=foreground();
        if(info==null)return 0;
        Class<?> t=info.getClass();
        int user=t.getField("userId").getInt(info),id=t.getField("taskId").getInt(info);
        int display=(int)t.getMethod("getDisplayId").invoke(info);
        int kind=(int)t.getMethod("getActivityType").invoke(info);
        if(!HomePolicy.validDisplayTask(user,display,(int)t.getMethod("getWindowingMode").invoke(info),kind,id))return 0;
        ComponentName top=(ComponentName)t.getField("topActivity").get(info);
        if(top==null)return 0;
        if(kind==2)return target.getPackageName().equals(top.getPackageName())?-id:0;
        if("android".equals(top.getPackageName()) || UI.equals(top.getPackageName()))return 0;
        return id;
    }

    // Stay on Shell's executor. An existing launcher registration always wins.
    private void ensureHome() {
        if(homeUnavailable) return;
        try {
            if(!route.separate() || !route.valid(route.target())) {
                if(home!=null){home.detach();home=null;}
                homeRunner=((List<?>)supported.get(registry)).contains(1);
                homeState=homeRunner?"launcher":"stock";
                return;
            }
            if(home==null) {
                if(((List<?>)supported.get(registry)).contains(1)) {
                    homeRunner=true;homeState="launcher";return;
                }
                home=new HomeAnimation(c,registry,context,springs,route);
            }
            home.ensure();
            homeRunner=((List<?>)supported.get(registry)).contains(1);
        } catch(Throwable t) {
            homeUnavailable=true;
            homeState="skip-"+t.getClass().getSimpleName();
            android.util.Log.w("NativeBack","Home animation unavailable",t);
        }
    }
    String homeReport(){
        HomeAnimation value=home;
        return "springs="+springStatus+" "+(homeUnavailable || value==null ? "home="+homeState : value.report());
    }

    boolean stockRoot(long task) {
        if(homeRunner || task>>>32!=1 || !unlocked() || !route.stock()) return false;
        ComponentName page=currentPage(task);
        if(page==null || "com.miui.home".equals(page.getPackageName())
                || !GestureRules.allowed(mode,page.getPackageName(),page.getClassName()))return false;
        if("dev.local.backprobe".equals(page.getPackageName()))return "dev.local.backprobe.Root".equals(page.getClassName());
        return LauncherRoute.flag(context,Stage.HomeV6.class);
    }
    void start(float x,float y,int edge,int width,boolean freeform) throws Exception {
        if(!freeform)ensureHome();
        Resources r=context.getResources();
        TypedValue factor=new TypedValue();
        r.getValue(0x1050098,factor,true);
        thresholds.invoke(api,Math.min((float)width,r.getDimension(0x10502af)),(float)width,factor.getFloat());
        motion.invoke(api,x,y,MotionEvent.ACTION_DOWN,edge,0);
    }
    void move(float x,float y,int edge, boolean first) throws Exception {
        motion.invoke(api,x,y,MotionEvent.ACTION_MOVE,edge,0);
        if (first) threshold.invoke(api);
    }
    void setTriggerBack(boolean state) throws Exception {
        // Preserve the original anchor when the arrow deactivates mid-drag.
        // Otherwise BackTouchTracker re-bases progress on the *current* point
        // and a partly open page is sent to zero before the finger is lifted.
        boolean keep=!state && (prepared() && (type()==1 || type()==2 || type()==3) || appAnimation());
        Object tracker=keep?currentTracker.get(c):null;
        trigger.invoke(api,state);
        if (keep && currentTracker.get(c)==tracker && started.getBoolean(c))
            startThreshold.setFloat(tracker,initialX.getFloat(tracker));
    }
    private boolean appAnimation() throws Exception {
        Object v=info.get(c);
        return v!=null && (int)getType.invoke(v)==4 && (boolean)isAnimationCallback.invoke(v);
    }
    void ensureAppProgress() throws Exception {
        if (!appAnimation()) return;
        // AOSP normally lets the app derive progress from the remaining pointer
        // stream. On HyperOS the first target is a launcher GestureStub, and we
        // have already claimed its pointers. The app cannot see any MOVE events.
        // Use the framework's own per-navigation switch. It causes Shell to
        // forward onBackProgressed through the existing callback.
        appGestures++;
        Object v=info.get(c);
        if ((boolean)localProgress.invoke(v)) {
            disableLocalProgress.invoke(v);
            shellProgress++;
        }
    }
    Object retryToken() throws Exception {
        if (info.get(c)!=null || !started.getBoolean(c) || !receivedNull.getBoolean(c)
                || dispatched.getBoolean(c) || activeCallback.get(c)!=null || committing.getBoolean(c)) return null;
        return currentTracker.get(c);
    }
    boolean retry(Object token) throws Exception {
        // Same owner, same active tracker. Never cancel and re-open a valid session.
        if (token==null || token!=retryToken()) return false;
        receivedNull.setBoolean(c,false);
        startNavigation.invoke(c,token);
        if (info.get(c)!=null) startAnimation.invoke(c);
        return true;
    }
    void finish(float x,float y,int edge,boolean commit) throws Exception {
        trigger.invoke(api,commit);
        motion.invoke(api,x,y,commit?MotionEvent.ACTION_UP:MotionEvent.ACTION_CANCEL,edge,0);
    }
    int type() throws Exception {
        Object v=info.get(c);
        return v==null ? -1 : (Integer)getType.invoke(v);
    }
    boolean prepared() throws Exception {
        Object v=info.get(c);
        return v!=null && (Boolean)isPrepared.invoke(v);
    }
    float progress(float x) throws Exception {return (Float)getProgress.invoke(currentTracker.get(c),x);}
}
