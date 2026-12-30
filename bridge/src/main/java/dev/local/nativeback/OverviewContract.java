package dev.local.nativeback;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import java.util.List;

/** Verify the platform's explicit Quickstep contract, never a candidate's label.
 * No privileged proxy, remote input, thumbnail, task list or binder is sent. */
final class OverviewContract {
    static final String ACTION="android.intent.action.QUICKSTEP_SERVICE";
    private static final String PERMISSION="android.permission.STATUS_BAR_SERVICE";
    private static final String DESCRIPTOR="com.android.systemui.shared.recents.ILauncherProxy";

    static ComponentName service(Context c,String pkg) {
        if(pkg==null || pkg.isEmpty())return null;
        PackageManager pm=c.getPackageManager();
        List<ResolveInfo> all=pm.queryIntentServices(new Intent(ACTION).setPackage(pkg),0);
        if(all==null || all.size()!=1)return null;
        ServiceInfo si=all.get(0).serviceInfo;
        if(si==null || !pkg.equals(si.packageName) || !si.enabled || !si.exported
                || si.applicationInfo==null || si.applicationInfo.uid/100000!=0
                || !si.applicationInfo.enabled || !PERMISSION.equals(si.permission))return null;
        return new ComponentName(pkg,si.name);
    }

    /** The non-privileged onOverviewShown(false) request from the pinned
     * Android 17 ILauncherProxy.aidl, explicit method id 7. A true return only
     * means a request was queued. It is not evidence that cards appeared. */
    static boolean show(IBinder remote) throws RemoteException {
        if(remote==null || !remote.isBinderAlive() || !DESCRIPTOR.equals(remote.getInterfaceDescriptor()))return false;
        Parcel args=Parcel.obtain(remote);
        try {
            args.writeInterfaceToken(DESCRIPTOR);
            args.writeBoolean(false);
            return remote.transact(IBinder.FIRST_CALL_TRANSACTION+7,args,null,IBinder.FLAG_ONEWAY);
        } finally {
            args.recycle();
        }
    }
}
