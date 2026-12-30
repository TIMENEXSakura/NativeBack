/*
 * Copyright (C) 2014 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0. See META-INF/NativeBack-Apache-2.0.txt.
 * Modified for NativeBack. Adapted from SystemUI Recents and OverviewProxyRecentsImpl.
 * Use the ROM's registered CommandQueue callback and an in-process phone implementation.
 */
package dev.local.nativeback;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.WindowManager.LayoutParams;
import android.window.OnBackInvokedDispatcher;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Own one short-lived secure overview window. No exported endpoints or other launcher bindings. */
final class OverviewController implements RecentsImplementation, OverviewPager.Host {
    private static final int TYPE=2024;
    private final Endpoint link;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Executor worker=Executors.newSingleThreadExecutor(r->new Thread(()->{
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        r.run();
    },"NativeBackOverview"));
    private volatile NavigationInput.Flags flags;
    private volatile ComponentName host;
    private volatile int epoch;
    private Context window;
    private WindowManager manager;
    private RecentCatalog catalog;
    private volatile OverviewPager pager;
    private int source;
    private boolean choosing;
    private Swipe prepared;
    private List<RecentCatalog.Item> tasks;
    private volatile String phase="idle",error="none";
    private volatile int swipes,agreed,dropped,opened,commands,loaded,images,hidden,drawn,launched,
            removed,kept,errors,back,home;
    private int hooks;
    OverviewController(Endpoint link){this.link=link;}

    String report(){
        OverviewPager view=pager;
        return "overview="+(host==null?"off":phase)+" ovHook="+hooks+" ovGate="+swipes+","+agreed+","+dropped
                +" ovView="+opened+","+commands+","+loaded+","+images+","+drawn+","+hidden
                +" ovAct="+launched+","+removed+","+kept+","+back+","+home
                +" ovPage="+(view==null?"-":view.status())+" ovErr="+errors+","+error;
    }

    void install(Entry module,ClassLoader loader) throws Exception {
        Class<?> cls=loader.loadClass("com.android.systemui.recents.Recents");
        // Exact signatures only. R8 inlines the proxy methods into this callback on HyperOS.
        Method[] handlers={cls.getDeclaredMethod("showRecentApps",boolean.class),
                cls.getDeclaredMethod("hideRecentApps",boolean.class,boolean.class),
                cls.getDeclaredMethod("toggleRecentApps")};
        for(Method m:handlers)if(m.getReturnType()!=void.class)throw new NoSuchMethodException();
        for(int i=0;i<handlers.length;i++){
            final int action=i;
            module.hook(handlers[i]).intercept(chain->{
                try{
                    if(hooks==3 && Looper.myLooper()==Looper.getMainLooper() && host!=null){
                        boolean on=visible();
                        if(action==1 && on){
                            hideRecentApps((boolean)chain.getArgs().get(0),(boolean)chain.getArgs().get(1));
                            return null;
                        }
                        if(action!=1 && (on || allowed(host,true))){
                            if(action==2)toggleRecentApps();
                            else showRecentApps((boolean)chain.getArgs().get(0));
                            if(on || visible()){commands++;return null;}
                        }
                    }
                }catch(Throwable problem){fail("command",problem);}
                return chain.proceed();
            });
            hooks++;
        }
    }
    void attach(NavigationInput.Flags flags){this.flags=flags;}
    @Override public void onStart(Context c){
        if(manager!=null)return;
        try {
            var display=c.getSystemService(DisplayManager.class).getDisplay(0);
            window=c.createDisplayContext(display).createWindowContext(TYPE,null);
            catalog=new RecentCatalog(c);
            manager=window.getSystemService(WindowManager.class);
        }catch(Throwable problem){fail("init",problem);}
    }
    void refresh(){
        try{
            ComponentName next=link.route.overviewHost();
            if(next!=null)onStart(link.shell.context);
            if(manager==null)next=null;
            if(!Objects.equals(next,host)) {reset();host=next;}
            if(visible() && !allowed(host,false))reset();
        }catch(Throwable problem){host=null;fail("update",problem);}
    }
    boolean visible(){return pager!=null;}
    boolean stockSelected(){return host==null && !visible();}
    private boolean allowed(ComponentName h,boolean start){
        try{
            Shell s=link.shell;
            if(h==null || !h.equals(host) || s==null || !s.unlocked() || !s.enabled()
                    || !"enabled".equals(s.mode) || !h.equals(link.route.overviewHost()))return false;
            var r=s.context.getContentResolver();
            if(Settings.Global.getInt(r,Settings.Global.DEVICE_PROVISIONED,0)==0
                    || Settings.Secure.getInt(r,"user_setup_complete",0)==0
                    || s.context.getSystemService(ActivityManager.class).getLockTaskModeState()!=
                            ActivityManager.LOCK_TASK_MODE_NONE)return false;
            return !start || flags!=null && HomePolicy.allowBottom(flags.get()) && s.idle() && !link.active;
        }catch(Throwable ignored){return false;}
    }
    /** Only a physical bottom sequence can receive an agreement from the Xiaomi monitor.
     * The side-return transport and a real finger can never share this ticket. */
    Swipe swipe(long down,int w,int h,float density){
        try {
            ComponentName selected=host;
            if(visible() || selected==null || !HomePolicy.STOCK.equals(selected.getPackageName())
                    || !link.quick.overviewCapable() || !allowed(selected,true))return null;
            int task=link.shell.liftedTask(selected);
            if(task==0)return null;
            swipes++;
            return new Swipe(down,w,h,density,selected,task,epoch);
        }catch(Throwable ignored){return null;}
    }
    final class Swipe {
        final long down;
        final int width,height,task,session;
        final ComponentName selected;
        final float density;
        private boolean warming,ended;
        Swipe(long down,int w,int h,float density,ComponentName home,int task,int generation){
            this.down=down;width=w;height=h;this.density=density;
            selected=home;this.task=task;session=generation;
        }
        private boolean valid(){
            return epoch==session && selected.equals(host) && !visible() && link.quick.agreed(down);
        }
        void prepare(){
            if(warming || ended)return;
            warming=true;
            main.post(()->{
                if(!valid() || !allowed(selected,false))return;
                prepared=this;
                load(selected,session);
                main.postDelayed(()->{if(prepared==this && !visible())reset();},12000);
            });
        }
        void end(boolean commit){
            if(ended)return;
            ended=true;
            main.post(()->{
                if(commit && valid() && sameDisplay(width,height) &&
                        OverviewMotion.fresh(down,SystemClock.uptimeMillis())){
                    agreed++;
                    if(open(selected,task,this))return;
                }
                if(commit)dropped++;
                if(prepared==this)reset();
            });
        }
    }
    private boolean sameDisplay(int w,int h){
        if(window==null)return false;
        var p=new android.graphics.Point();
        window.getDisplay().getRealSize(p);
        return w==p.x && h==p.y;
    }
    boolean separate(ComponentName selected,int id){
        return selected!=null && link.route.separate() && selected.equals(host) && open(selected,id,null);
    }
    @Override public void showRecentApps(boolean altTab){
        if(visible())return;
        try{
            ComponentName h=host;
            int id=link.shell.liftedTask(h);
            if(id!=0)open(h,id,null);
        }catch(Throwable problem){fail("show",problem);}
    }
    @Override public void hideRecentApps(boolean altTab,boolean homeKey){
        if(homeKey)home();
        else if(altTab && pager!=null)pager.openFocused();
        else reset();
    }
    @Override public void toggleRecentApps(){
        if(visible())back();else showRecentApps(false);
    }
    private boolean open(ComponentName h,int task,Swipe ticket){
        if(visible() || !allowed(h,true))return false;
        try{
            int now=link.shell.liftedTask(h);
            if(!OverviewMotion.sameSource(task,now))return false;
            boolean warm=ticket!=null && prepared==ticket;
            if(!warm)reset();
            source=task;
            OverviewPager view=new OverviewPager(window,this);
            LayoutParams p=new LayoutParams(-1,-1,TYPE,LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    |LayoutParams.FLAG_ALT_FOCUSABLE_IM|LayoutParams.FLAG_SECURE
                    |LayoutParams.FLAG_HARDWARE_ACCELERATED,PixelFormat.TRANSLUCENT);
            p.gravity=Gravity.TOP|Gravity.START;
            p.setFitInsetsTypes(0);
            p.layoutInDisplayCutoutMode=LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            p.setTitle("NativeBack-AospOverview");p.windowAnimations=0;
            if(manager.isCrossWindowBlurEnabled()){
                p.flags|=LayoutParams.FLAG_BLUR_BEHIND;
                p.setBlurBehindRadius(Math.round(28*window.getResources().getDisplayMetrics().density));
            }
            pager=view;
            manager.addView(view,p);
            view.requestFocus();
            view.post(()->{
                if(pager!=view)return;
                try {
                    OnBackInvokedDispatcher dispatcher=view.findOnBackInvokedDispatcher();
                    if(dispatcher!=null)dispatcher.registerOnBackInvokedCallback(
                            OnBackInvokedDispatcher.PRIORITY_DEFAULT,()->{if(pager==view)back();});
                }catch(Throwable ignored){}
            });
            opened++;phase="loading";
            if(!warm)load(h,epoch);
            else if(tasks!=null)populate();
            return true;
        }catch(Throwable problem){fail("open",problem);return false;}
    }
    private void load(ComponentName h,int stamp){
        worker.execute(()->{
            try{
                if(stamp!=epoch || !allowed(h,false))return;
                List<RecentCatalog.Item> list=catalog.tasks(h.getPackageName());
                main.post(()->{
                    if(stamp!=epoch)return;
                    if(!allowed(h,false)){reset();return;}
                    tasks=list;loaded++;
                    if(visible())populate();
                });
            }catch(Throwable problem){main.post(()->{if(stamp==epoch)fail("catalog",problem);});}
        });
    }
    private void populate(){
        try{
            pager.bind(tasks,source);
            phase="visible";
        }catch(Throwable problem){fail("bind",problem);}
    }
    @Override public void thumbnail(OverviewPager.Card card,int request){
        int stamp=epoch;ComponentName h=host;
        worker.execute(()->{
            if(stamp!=epoch || request!=card.request || !link.shell.unlocked())return;
            Bitmap photo=catalog.thumbnail(card.item);
            main.post(()->{
                if(stamp!=epoch || request!=card.request || !visible())return;
                if(!allowed(h,false)){reset();return;}
                try{
                    if(photo==null)hidden++;else images++;
                    card.image(photo);
                }catch(Throwable t){fail("image",t);}
            });
        });
    }
    @Override public void onDrawn(){drawn++;}
    @Override public void select(RecentCatalog.Item item){
        if(choosing || !visible() || item==null || tasks==null || !tasks.contains(item))return;
        choosing=true;
        int stamp=epoch;ComponentName h=host;
        worker.execute(()->{
            try{
                boolean ok=stamp==epoch && allowed(h,false) && catalog.launch(item,h.getPackageName());
                if(ok)launched++;
                main.post(()->{
                    if(stamp!=epoch)return;
                    if(ok)reset();else fail("missing",new IllegalStateException());
                });
            }catch(Throwable problem){main.post(()->{if(stamp==epoch)fail("launch",problem);});}
        });
    }
    @Override public void info(RecentCatalog.Item item){
        if(choosing || !visible() || tasks==null || !tasks.contains(item) || !allowed(host,false))return;
        try{
            Intent i=new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package",item.pkg,null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            i.setPackage("com.android.settings");
            link.shell.context.startActivity(i);
            reset();
        }catch(Throwable t){fail("details",t);}
    }
    @Override public void remove(List<RecentCatalog.Item> items){
        if(choosing || !visible() || tasks==null || items.isEmpty() || !tasks.containsAll(items))return;
        choosing=true;
        int stamp=epoch;ComponentName h=host;
        worker.execute(()->{
            ArrayList<RecentCatalog.Item> gone=new ArrayList<>();
            for(var item:items){
                if(stamp!=epoch)break;
                try{
                    if(catalog.dismiss(item,h.getPackageName(),()->stamp==epoch && allowed(h,false))){
                        gone.add(item);removed++;
                    }else kept++;
                }catch(Throwable skip){kept++;}
            }
            main.post(()->{
                if(epoch!=stamp || pager==null)return;
                choosing=false;
                try{
                    tasks.removeAll(gone);
                    pager.removed(gone);
                    if(tasks.isEmpty())home();
                }catch(Throwable t){fail("remove",t);}
            });
        });
    }
    @Override public void back(){
        back++;
        if(pager!=null && pager.cancelConfirmation())return;
        if(source>0 && tasks!=null){
            for(var item:tasks)if(item.id==source){select(item);return;}
        }
        reset();
    }
    @Override public void home(){
        home++;
        try{
            ComponentName h=host;
            if(visible() && allowed(h,false) && link.shell.liftedTask(h)>0){
                link.shell.context.startActivity(LauncherRoute.homeIntent().setComponent(h));
            }
        }catch(Throwable ignored){}
        reset();
    }
    @Override public void lost(OverviewPager view){
        if(pager==view)reset();
    }
    private void fail(String at,Throwable t){
        errors++;error=at+"-"+t.getClass().getSimpleName();
        reset();
    }
    void reset(){
        ++epoch;
        prepared=null;tasks=null;source=0;choosing=false;
        OverviewPager old=pager;pager=null;phase="idle";
        if(old!=null){
            try{old.release();}catch(Throwable ignored){}
            try{manager.removeViewImmediate(old);}catch(Throwable ignored){}
        }
    }
}
