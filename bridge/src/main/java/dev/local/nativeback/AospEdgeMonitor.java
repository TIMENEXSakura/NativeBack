/*
 * Copyright (C) 2019 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0.
 * Adapted from Android 17 DisplayBackGestureHandler & InputMonitorCompat.
 */
package dev.local.nativeback;

import android.os.Looper;
import android.view.Choreographer;
import android.view.InputEvent;
import android.view.MotionEvent;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** Use the actual shared SystemUI input classes, including their finishInputEvent. */
final class AospEdgeMonitor {
    interface Sink {void input(MotionEvent motion);}
    private Object compat,monitor,receiver,batched;
    private Method pilfer,disposeReceiver,disposeMonitor,setBatching;
    private boolean active;

    void open(ClassLoader loader,Sink sink) throws Exception {
        String root="com.android.systemui.shared.system.";
        Class<?> type=loader.loadClass(root+"InputMonitorCompat");
        Class<?> listener=loader.loadClass(root+"InputChannelCompat$InputEventListener");
        Class<?> output=loader.loadClass(root+"InputChannelCompat$InputEventReceiver");
        Class<?> im=Class.forName("android.view.InputMonitor");
        Class<?> batch=Class.forName("android.view.BatchedInputEventReceiver");
        pilfer=im.getMethod("pilferPointers");
        disposeReceiver=output.getDeclaredMethod("dispose");
        disposeMonitor=type.getDeclaredMethod("dispose");
        setBatching=batch.getMethod("setBatchingEnabled",boolean.class);
        Method event=Shape.method(listener,"onInputEvent",void.class,InputEvent.class);
        Method receive=Shape.method(type,"getInputReceiver",output,Looper.class,Choreographer.class,listener);
        Object proxy=Proxy.newProxyInstance(loader,new Class<?>[]{listener},(self,method,args)->{
            if(method.equals(event)) {
                if(active && args[0] instanceof MotionEvent e) sink.input(e);
                return null;
            }
            switch(method.getName()){
                case "toString": return "Android 17 edge-swipe";
                case "hashCode": return System.identityHashCode(self);
                case "equals": return self==args[0];
                default: return null;
            }
        });
        compat=type.getConstructor(String.class,int.class).newInstance("edge-swipe",0);
        monitor=Shape.field(type,"mInputMonitor",im).get(compat);
        receiver=receive.invoke(compat,Looper.myLooper(),Choreographer.getInstance(),proxy);
        batched=Shell.read(receiver,"mReceiver");
        if(!batch.isInstance(batched) || !im.isInstance(monitor)) throw new IllegalStateException();
        active=true;
    }
    void claim() throws Exception {pilfer.invoke(monitor);}
    void batching(boolean enabled) throws Exception {setBatching.invoke(batched,enabled);}
    void close(){
        active=false;
        try {if(receiver!=null) disposeReceiver.invoke(receiver);} catch(Throwable ignored){}
        try {if(compat!=null) disposeMonitor.invoke(compat);} catch(Throwable ignored){}
    }
}
