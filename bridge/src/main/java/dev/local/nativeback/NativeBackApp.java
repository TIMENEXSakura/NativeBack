package dev.local.nativeback;

import android.app.Application;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;
import java.util.List;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Configuration process only. LSPosed grants package scope. Preferences
 * hold the separate, explicit user selection and installation identity. */
public final class NativeBackApp extends Application implements XposedServiceHelper.OnServiceListener {
    final ExecutorService worker=Executors.newSingleThreadExecutor(r->new Thread(r,"NativeBackOptions"));
    final Handler main=new Handler(Looper.getMainLooper());
    final CopyOnWriteArraySet<Runnable> listeners=new CopyOnWriteArraySet<>();
    volatile XposedService service;
    private volatile Request waiting;
    @Override public void onCreate(){
        super.onCreate();
        if (AppPolicy.MODULE.equals(getPackageName())) XposedServiceHelper.registerListener(this);
    }
    @Override public void onServiceBind(XposedService s){
        worker.execute(()->{
            try{
                if(s.getApiVersion()<102)return;
                service=s;
                update();
            }catch(Throwable ignored){}
        });
    }
    @Override public void onServiceDied(XposedService s){
        worker.execute(()->{
            if(service!=s)return;
            service=null;
            if(waiting!=null)waiting.finish("框架连接已断开，未开启强制预测性返回");
            update();
        });
    }
    void update(){main.post(()->{for(Runnable r:listeners)r.run();});}
    void toast(String text){main.post(()->Toast.makeText(this,text,Toast.LENGTH_LONG).show());}
    String identity(String name) throws Exception {
        var info=getPackageManager().getPackageInfo(name,0);
        var a=info.applicationInfo;
        if(a==null || !a.enabled || !AppPolicy.selectable(name,a.uid,(a.flags&1)!=0))
            throw new IllegalArgumentException();
        return AppPolicy.identity(a.uid,info.firstInstallTime);
    }
    String waitingFor(){Request r=waiting;return r==null?null:r.pkg;}
    // Called exclusively from the positive confirmation button. No intent,
    // service connection, query result or lifecycle callback can start a request.
    void confirmed(String name,String identity){
        worker.execute(()->{
            XposedService s=service;
            if(s==null){toast("请先在 LSPosed 中启用模块，然后重开模块设置");return;}
            if(waiting!=null){toast("请先处理当前授权申请");return;}
            Request r=new Request(s,name,identity);
            try{
                if(!identity.equals(identity(name)))throw new IllegalStateException();
                waiting=r;
                update();
                if(s.getScope().contains(name)){r.grant(true);return;}
                r.requested=true;
                main.postDelayed(r.expire,120000);
                s.requestScope(List.of(name),r);
            }catch(Throwable failure){
                if(waiting==r)r.finish("未能申请作用域，强开保持关闭");
                else toast("安装信息已变化，请刷新后重试");
            }
        });
    }
    void disable(String name,String id){
        worker.execute(()->{
            XposedService s=service;
            if(s==null){toast("框架未连接，请在 LSPosed 内取消作用域");return;}
            try{
                if(waiting!=null && waiting.pkg.equals(name))waiting.finish("已取消本次申请");
                if(!id.equals(identity(name)))throw new IllegalStateException();
                SharedPreferences p=s.getRemotePreferences(AppPolicy.GROUP);
                String key=AppPolicy.key(name);
                boolean added=p.getBoolean(key+"_owned",false);
                if(!p.edit().remove(key).remove(key+"_owned").commit())throw new IllegalStateException();
                if(added && s.getScope().contains(name)){
                    try{s.removeScope(List.of(name));}
                    catch(Throwable failed){toast("已关闭，请到框架检查该应用的作用域");return;}
                }
                toast(added?"已关闭。请完全退出并重开目标应用以恢复默认行为。":"已关闭，保留手动作用域。请完全退出并重开目标应用。");
            }catch(Throwable failure){toast("未能关闭，请检查 LSPosed 中的作用域");}
            finally{update();}
        });
    }
    private final class Request implements XposedService.OnScopeEventListener {
        final XposedService source;
        final String pkg,id;
        final long began=SystemClock.elapsedRealtime();
        boolean requested;
        final Runnable expire=()->worker.execute(()->finish("申请已超时，未开启强制预测性返回"));
        Request(XposedService source,String pkg,String id){
            this.source=source;this.pkg=pkg;this.id=id;
        }
        void finish(String reason){
            if(waiting!=this)return;
            waiting=null;main.removeCallbacks(expire);
            toast(reason);update();
        }
        void grant(boolean authorized){
            if(waiting!=this)return;
            try{
                if(!AppPolicy.approved(pkg,authorized,source==service && SystemClock.elapsedRealtime()-began<120000,
                        source.getScope().contains(pkg),id,identity(pkg))){
                    finish("申请未通过或安装信息已变化，强开保持关闭");return;
                }
                SharedPreferences p=source.getRemotePreferences(AppPolicy.GROUP);
                String key=AppPolicy.key(pkg);
                if(!p.edit().putString(key,AppPolicy.nativeGrant(id))
                        .putBoolean(key+"_owned",requested||p.getBoolean(key+"_owned",false)).commit())
                    throw new IllegalStateException();
                finish("已开启。请完全退出并重开目标应用，动画效果取决于页面支持。");
            }catch(Throwable failed){finish("未保存强开设置，请检查框架授权状态");}
        }
        @Override public void onScopeRequestApproved(List<String> approved){
            boolean found=approved!=null && approved.contains(pkg);
            worker.execute(()->grant(found));
        }
        @Override public void onScopeRequestFailed(String reason){
            worker.execute(()->finish("框架未批准申请，强开保持关闭"));
        }
    }
}
