package dev.local.nativeback;

import android.app.ActivityManager;
import android.app.role.RoleManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.Settings;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.Executor;

/** Separate the selected HOME activity from the stock recents service.
 * All changes are confined to user 0, the primary display and SystemUI.
 * Never reassign HOME or disable, kill or patch a third-party launcher. */
final class LauncherRoute {
    private static final String MODULE="dev.local.nativeback";
    private static final String KEY="force_fsg_nav_bar";
    private static final String PREFERRED="android.intent.action.ACTION_PREFERRED_ACTIVITY_CHANGED";
    private final Endpoint link;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable refresh=this::check;
    private Context context;
    private volatile Object service;
    private Field recents,bound,client;
    private Method stop,start,roleHolders,primary;
    private Object roleListener;
    private volatile ComponentName destination;
    private boolean installed,ready,watching,protectedSwitch,stockGesture,returning;
    private String lastHolder;
    private long switched=-1;
    private int attempts;
    private volatile int changes,blocked,detached,reconnected,restored,failures;
    private volatile String state="stock";
    private NavigationInput gestures;
    LauncherRoute(Endpoint endpoint){link=endpoint;}
    long releasedAt(){return link.releaseTime;}
    boolean separate(){return destination!=null;}
    ComponentName target(){return destination;}
    String report(){
        NavigationInput n=gestures;
        return "navHost="+state+" navRoute="+changes+","+blocked+","+detached+","+reconnected+","+restored+","+failures
                +" roleWatch="+(roleListener!=null?1:0)+" "+(n==null?"up=off":n.report());
    }
    static boolean flag(Context c,Class<?> name) {
        return c.getPackageManager().getComponentEnabledSetting(new ComponentName(MODULE,name.getName()))
                ==PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }
    static Intent homeIntent(){
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
    }
    private boolean primary() throws Exception {
        return Process.myUid()/100000==0 && (int)primary.invoke(null)==0;
    }
    private ComponentName selected(Context c) throws Exception {
        if(!primary() || !flag(c,Stage.IndependentV5.class) || !flag(c,Stage.VerifiedV4.class)) return null;
        List<?> owners=(List<?>)roleHolders.invoke(c.getSystemService(RoleManager.class),RoleManager.ROLE_HOME);
        if(owners==null || owners.size()!=1) return null;
        ResolveInfo ri=c.getPackageManager().resolveActivity(homeIntent(),PackageManager.MATCH_DEFAULT_ONLY);
        if(ri==null || ri.activityInfo==null || !ri.activityInfo.enabled || !ri.activityInfo.exported
                || ri.activityInfo.applicationInfo.uid/100000!=0) return null;
        String pkg=ri.activityInfo.packageName;
        return HomePolicy.independent(true,true,true,(String)owners.get(0),pkg,true)
                ?new ComponentName(pkg,ri.activityInfo.name):null;
    }
    boolean stock() {
        try {
            if(separate() || !primary() || context==null) return false;
            List<?> owners=(List<?>)roleHolders.invoke(context.getSystemService(RoleManager.class),RoleManager.ROLE_HOME);
            if(owners==null || owners.size()!=1 || !HomePolicy.STOCK.equals(owners.get(0))) return false;
            ResolveInfo ri=context.getPackageManager().resolveActivity(homeIntent(),PackageManager.MATCH_DEFAULT_ONLY);
            return ri!=null && ri.activityInfo!=null && ri.activityInfo.enabled &&
                    ri.activityInfo.applicationInfo.uid/100000==0 && HomePolicy.STOCK.equals(ri.activityInfo.packageName);
        } catch(Throwable unavailable){return false;}
    }
    ComponentName overviewHost(){
        try{
            if(context==null || !ready || gestures==null || !primary() || !"none".equals(link.fault)
                    || !flag(context,Stage.OverviewV7.class) || !flag(context,Stage.VerifiedV4.class))return null;
            ComponentName target=destination;
            if(target!=null)return target.equals(selected(context))?target:null;
            if(!stock())return null;
            var resolved=context.getPackageManager().resolveActivity(homeIntent(),PackageManager.MATCH_DEFAULT_ONLY);
            if(resolved==null || resolved.activityInfo==null || !HomePolicy.STOCK.equals(resolved.activityInfo.packageName))
                return null;
            return new ComponentName(HomePolicy.STOCK,resolved.activityInfo.name);
        }catch(Throwable unavailable){return null;}
    }
    ComponentName stockRecents(){
        try{
            Object current=service;
            if(current==null || recents==null)return null;
            Object component=recents.get(current);
            return component instanceof ComponentName cn && AppPolicy.HOME.equals(cn.getPackageName()) ? cn : null;
        }catch(ReflectiveOperationException unavailable){return null;}
    }
    boolean valid(ComponentName target) {
        try {return target!=null && target.equals(destination) && primary()
                && link.shell.unlocked() && target.equals(selected(context));}
        catch(Throwable lost){return false;}
    }
    private boolean stockService(Object receiver) throws Exception {
        Object value=recents.get(receiver);
        return value instanceof ComponentName n && HomePolicy.STOCK.equals(n.getPackageName());
    }
    void install(Entry module,ClassLoader loader) throws Exception {
        Class<?> proxy=loader.loadClass("com.android.systemui.LauncherProxyService");
        recents=Shape.field(proxy,"mRecentsComponentName",ComponentName.class);
        bound=Shape.field(proxy,"mBound",boolean.class);
        client=Shape.field(proxy,"mLauncherProxy",loader.loadClass("com.android.systemui.shared.recents.ILauncherProxy"));
        stop=Shape.method(proxy,"disconnectFromLauncherService",void.class,String.class);
        start=Shape.method(proxy,"updateEnabledAndBinding",void.class);
        Method bind=Shape.method(proxy,"maybeBindService",void.class);
        primary=ActivityManager.class.getMethod("getCurrentUser");
        roleHolders=RoleManager.class.getMethod("getRoleHolders",String.class);
        module.deoptimize(Shape.method(proxy,"internalConnectToCurrentUser",void.class,String.class));
        module.hook(bind).intercept(chain->{
            try {
                Object receiver=chain.getThisObject();
                service=receiver;
                if(!link.quick.guard.paused() && stockService(receiver) && primary()) {
                    boolean defer=separate();
                    // During startup the gesture monitor can be a little later than
                    // the recents client. Defer only a confirmed third-party role.
                    if(!ready && !defer && "none".equals(link.fault)) {
                        Context c=(Context)Shell.read(receiver,"mContext");
                        if(selected(c)!=null && Settings.Global.getInt(c.getContentResolver(),KEY,0)==1) {
                            defer=true;
                            main.postDelayed(()->{
                                if(!ready && !separate() && service==receiver) {
                                    // Don't keep the binding deferred if the monitor failed.
                                    ready=true;
                                    reconnect();
                                }
                            },3000);
                        }
                    }
                    if(defer){blocked++;return null;}
                }
            } catch(Throwable ignored){}
            return chain.proceed();
        });
        installed=true;
    }
    void attach(NavigationInput input) {
        ready=true;
        if(!installed || input==null) {if(failures==0)state="unavailable";reconnect();return;}
        gestures=input;
        context=link.shell.context;
        // A manual resume reuses the same route and SystemUI context.
        if(watching){check();return;}
        try {
            Class<?> listener=Class.forName("android.app.role.OnRoleHoldersChangedListener");
            Method observe=RoleManager.class.getMethod("addOnRoleHoldersChangedListenerAsUser",Executor.class,
                    listener,UserHandle.class);
            Object sink=Proxy.newProxyInstance(listener.getClassLoader(),new Class<?>[]{listener},(obj,m,args)->{
                switch(m.getName()){
                    case "hashCode":return System.identityHashCode(obj);
                    case "toString":return "NativeBackHomeObserver";
                    case "equals":return obj==args[0];
                    case "onRoleHoldersChanged":
                        if(args!=null && RoleManager.ROLE_HOME.equals(args[0])) changed();
                }
                return null;
            });
            observe.invoke(context.getSystemService(RoleManager.class),context.getMainExecutor(),sink,Process.myUserHandle());
            roleListener=sink;
        } catch(Throwable optional){}
        try {
            IntentFilter filter=new IntentFilter();
            filter.addAction(PREFERRED);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_USER_PRESENT);
            filter.addAction("android.intent.action.USER_SWITCHED");
            context.registerReceiver(events,filter,Context.RECEIVER_NOT_EXPORTED);
            IntentFilter packageChange=new IntentFilter(Intent.ACTION_PACKAGE_CHANGED);
            packageChange.addDataScheme("package");
            packageChange.addDataSchemeSpecificPart(MODULE,android.os.PatternMatcher.PATTERN_LITERAL);
            context.registerReceiver(events,packageChange,Context.RECEIVER_NOT_EXPORTED);
            context.getContentResolver().registerContentObserver(Settings.Global.getUriFor(KEY),false,
                    new ContentObserver(main){@Override public void onChange(boolean selfChange){changed();}});
            watching=true;
            check();
        } catch(Throwable error){fault("watch",error);}
    }
    private final BroadcastReceiver events=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i) {
            String action=i.getAction();
            if(Intent.ACTION_SCREEN_OFF.equals(action) || "android.intent.action.USER_SWITCHED".equals(action)){
                if(gestures!=null) gestures.reset();
                if(Intent.ACTION_SCREEN_OFF.equals(action))return;
            }
            changed();
        }
    };
    private void changed(){
        main.removeCallbacks(refresh);
        main.post(refresh);
        main.postDelayed(refresh,350);
        main.postDelayed(refresh,1260);
    }
    private void disconnect(){
        Object s=service;
        if(s==null) return;
        try {
            if(stockService(s) && (bound.getBoolean(s) || client.get(s)!=null)) {
                stop.invoke(s,"independent-home");
                detached++;
            }
        } catch(Throwable ignored){failures++;}
    }
    private void reconnect(){
        Object s=service;
        if(s==null || separate() || !installed) return;
        try {
            if(stockService(s) && !bound.getBoolean(s) && client.get(s)==null) {
                start.invoke(s);
                reconnected++;
            }
        } catch(Throwable ignored){failures++;}
    }
    private void fsg(int value) {
        ContentResolver r=context.getContentResolver();
        if(Settings.Global.getInt(r,KEY,-1)!=value && !Settings.Global.putInt(r,KEY,value))
            throw new IllegalStateException("gesture setting");
    }
    private void check(){
        if(gestures==null || context==null) return;
        try {
            boolean owner=primary();
            ComponentName next=owner && "none".equals(link.fault) && link.shell.enabled()
                    ?selected(context):null;
            ComponentName old=destination;
            boolean changed=!java.util.Objects.equals(next,old);
            boolean on=Settings.Global.getInt(context.getContentResolver(),KEY,0)==1;
            long now=SystemClock.uptimeMillis();
            if(changed) {
                gestures.reset();
                link.icons.detach();
                destination=next;
                changes++;attempts=0;switched=now;
            }
            if(next!=null) {
                if(changed){
                    protectedSwitch=on || stockGesture || lastHolder==null;
                    returning=false;
                }
                lastHolder=next.getPackageName();
                disconnect();
                if(!on && attempts<3 && HomePolicy.protect(true,changed,protectedSwitch,now-switched)) {
                    attempts++;fsg(1);restored++;on=true;
                }
                if(now-switched>2300)protectedSwitch=on;
                state=on?"systemui":"buttons";
            } else {
                if(owner) {
                    ResolveInfo ri=context.getPackageManager().resolveActivity(homeIntent(),PackageManager.MATCH_DEFAULT_ONLY);
                    String pkg=ri==null || ri.activityInfo==null?null:ri.activityInfo.packageName;
                    boolean stock=HomePolicy.STOCK.equals(pkg);
                    if(changed && old!=null && !stock && old.getPackageName().equals(pkg) && on)
                        fsg(0); // opt-out while stock Quickstep is unavailable
                    if(changed)returning=stock && old!=null && protectedSwitch;
                    if(returning && !stock || now-switched>2300)returning=false;
                    if(stock && returning && !on && attempts<3 &&
                            HomePolicy.protect(true,changed,protectedSwitch,now-switched)){
                        attempts++;
                        fsg(1);
                        restored++;
                        on=true;
                    }
                    if(stock && (on || !stockGesture || old!=null)) stockGesture=on;
                    if(!on && stock && old==null && stockGesture) {
                        // A HOME switch can reset the flag just before the role notification.
                        main.postDelayed(()->{
                            if(!separate() && context!=null &&
                                    Settings.Global.getInt(context.getContentResolver(),KEY,0)==0)stockGesture=false;
                        },1450);
                    }
                    lastHolder=pkg;
                }
                state="stock";
                if(changed || blocked>0 && !lastConnected())reconnect();
            }
        }catch(Throwable error){fault("route",error);}
        link.overview.refresh();
    }
    private boolean lastConnected(){
        try{return service!=null && bound.getBoolean(service);}catch(Throwable ignored){return false;}
    }
    void fault(String step,Throwable error) {
        try {
            if(separate()) {
                destination=null;
                if(gestures!=null)gestures.reset();
                if(primary() && context!=null)fsg(0);
            }
        }catch(Throwable ignored){}
        failures++;
        state=step+"-"+error.getClass().getSimpleName();
        reconnect();
    }
    void dispose(){
        link.overview.reset();
        main.removeCallbacks(refresh);
        if(gestures!=null)gestures.reset();
        if(separate())fault("disabled",new IllegalStateException());
        gestures=null;
    }
}
