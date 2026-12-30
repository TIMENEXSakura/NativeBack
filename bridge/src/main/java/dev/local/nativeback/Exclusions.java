package dev.local.nativeback;

import android.graphics.Region;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** Android's system-gesture exclusion listener, with the API 37 wire format.
 * Only the system service can update this in-memory region for display 0. */
final class Exclusions extends Binder {
    private static final String DESCRIPTOR="android.view.ISystemGestureExclusionListener";
    private volatile Region region;
    private Object manager, callback;
    private Method unregister;
    boolean allows(int x,int y) {
        Region r=region;
        return r!=null && !r.contains(x,y);
    }
    boolean ready() { return region!=null; }
    void register() throws Exception {
        Class<?> listener=Class.forName(DESCRIPTOR);
        Class<?> wm=Class.forName("android.view.IWindowManager");
        manager=Class.forName("android.view.WindowManagerGlobal")
                .getMethod("getWindowManagerService").invoke(null);
        callback=Proxy.newProxyInstance(listener.getClassLoader(),new Class<?>[]{listener},(self,m,args)->{
            switch (m.getName()) {
                case "asBinder": return this;
                case "hashCode": return System.identityHashCode(self);
                case "equals": return self==args[0];
                case "toString": return DESCRIPTOR;
                case "onSystemGestureExclusionChanged":
                    if ((int)args[0]==0 && args[1]!=null) region=new Region((Region)args[1]);
                    return null;
                default: throw new UnsupportedOperationException();
            }
        });
        attachInterface(null,DESCRIPTOR);
        unregister=wm.getMethod("unregisterSystemGestureExclusionListener",listener,int.class);
        wm.getMethod("registerSystemGestureExclusionListener",listener,int.class).invoke(manager,callback,0);
    }
    void close() {
        try { if (callback!=null && unregister!=null) unregister.invoke(manager,callback,0); }
        catch (Throwable ignored) {}
        region=null;
    }
    @Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags) throws RemoteException {
        if (code==IBinder.FIRST_CALL_TRANSACTION && Binder.getCallingUid()==1000) {
            data.enforceInterface(DESCRIPTOR);
            int display=data.readInt();
            Region valid=data.readTypedObject(Region.CREATOR);
            data.readTypedObject(Region.CREATOR);
            data.enforceNoDataAvail();
            if (display==0 && valid!=null) region=valid;
            return true;
        }
        return super.onTransact(code,data,reply,flags);
    }
}
