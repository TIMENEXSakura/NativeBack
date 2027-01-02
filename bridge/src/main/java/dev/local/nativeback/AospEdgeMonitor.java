/*
 * Copyright (C) 2019 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0.
 * Adapted from Android 17 DisplayBackGestureHandler & InputMonitorCompat.
 */
package dev.local.nativeback;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.view.Choreographer;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.MotionEvent;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.function.Consumer;

/**
 * Keep the platform's InputChannelCompat receiver and its finishInputEvent.
 * Its looper only copies eligible input. No focus, preferences, rendering,
 * sampling, or synchronous wait for the SystemUI main thread on that path.
 */
final class AospEdgeMonitor {
    interface Sink {void input(MotionEvent motion);}
    private final Handler ui=Handler.createAsync(Looper.getMainLooper());
    private final InputHandoff queue=new InputHandoff();
    private volatile Handler reader;
    private volatile boolean closed, active;
    private volatile Bounds bounds;
    private Object compat,monitor,receiver,batched;
    private Method pilfer,disposeReceiver,disposeMonitor,setBatching;
    private long tracking; // receiver looper only
    private InputHandoff.Contact physical; // receiver looper
    private InputHandoff.Contact visible;  // UI looper
    private volatile int superseded;
    private InputHandoff.Move<MotionEvent> tail;
    private boolean firstMove;
    private volatile int merged;
    private Runnable abort;
    private Sink sink;

    private record Bounds(int width,int height,int margin,int top,int bottom) {
        boolean tracks(float x,float y) {
            return x>=0 && x<width && y>=0 && y<height &&
                    (y>=height-bottom || (y>=top && (x<margin || x>=width-margin)));
        }
    }

    void display(int width,int height,int margin,int top,int bottom) {
        bounds=new Bounds(width,height,margin,top,bottom);
    }

    void open(ClassLoader loader,Sink sink,Runnable abort,Consumer<Throwable> ready) {
        this.sink=sink;
        this.abort=abort;
        new HandlerThread("NativeBackInput", Process.THREAD_PRIORITY_DISPLAY) {
            @Override protected void onLooperPrepared() {
                reader=new Handler(Looper.myLooper());
                if(closed){releaseReader();return;}
                try {
                    bind(loader);
                    ui.post(()->{
                        if(closed)return;
                        active=true;
                        ready.accept(null);
                    });
                } catch(Throwable unavailable) {
                    releaseReader();
                    ui.post(()->{if(!closed)ready.accept(unavailable);});
                }
            }
        }.start();
    }

    private void bind(ClassLoader loader) throws Exception {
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
                if(active && args[0] instanceof MotionEvent e) {
                    try { postInput(e); }
                    catch(RuntimeException | LinkageError ignored) { resetQueue(); }
                }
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
    }

    private void postInput(MotionEvent original) {
        if(!original.isFromSource(InputDevice.SOURCE_TOUCHSCREEN))return;
        int action=original.getActionMasked();
        long down=original.getDownTime();
        Bounds area=bounds;
        if(queue.dropping()){tracking=0;tail=null;return;}
        if(action!=MotionEvent.ACTION_MOVE || original.getPointerCount()!=1) {
            tail=null;
            firstMove=true;
        }
        if(action==MotionEvent.ACTION_DOWN){
            // A new DOWN cancels delayed transfers even for a tap outside
            // the gesture areas. Only track subsequent edge/bottom events.
            physical=queue.down(down);
            tracking=area!=null && area.tracks(original.getRawX(),original.getRawY()) ? down : 0;
        } else if(physical==null || physical.down!=down)return;
        InputHandoff.Contact contact=physical;
        if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL ||
                action==MotionEvent.ACTION_POINTER_DOWN)queue.finish(contact);
        if(action!=MotionEvent.ACTION_DOWN && (tracking==0 || tracking!=down))return;
        if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL)tracking=0;
        // Keep the initial direction and every boundary. When several points
        // are already waiting for a frame, only replace the last unconsumed
        // single-finger MOVE from the same stream and display configuration.
        boolean move=action==MotionEvent.ACTION_MOVE && original.getPointerCount()==1;
        boolean mergeable=move && !firstMove && queue.behind();
        if(move)firstMove=false;
        if(!mergeable)tail=null;
        MotionEvent sample=MotionEvent.obtain(original);
        if(mergeable && tail!=null) {
            MotionEvent old=tail.replace(area,down,sample);
            if(old!=null){old.recycle();merged++;return;}
        }
        if(!queue.reserve()){
            sample.recycle();tracking=0;tail=null;resetQueue();return;
        }
        boolean posted=false;
        try {
            if(mergeable) {
                InputHandoff.Move<MotionEvent> pending=new InputHandoff.Move<>(area,down,sample);
                tail=pending;
                posted=ui.post(()->deliver(pending.take(),area,contact));
            } else posted=ui.post(()->deliver(sample,area,contact));
        } finally {
            if(!posted){tail=null;sample.recycle();queue.release();}
        }
    }

    private void deliver(MotionEvent sample, Bounds area, InputHandoff.Contact contact) {
        try{
            if(!active || queue.dropping() || area!=bounds)return;
            int action=sample.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){
                // Never start a gesture that already ended while UI was busy.
                if(!queue.canClaim(contact)){superseded++;return;}
                visible=contact;
            }
            if(visible!=contact)return;
            // There is no age cutoff. A slow MOVE is not a cancellation.
            // Release stays in order behind the most recent pending position.
            sink.input(sample);
            if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL)visible=null;
        } finally {sample.recycle();queue.release();}
    }

    private void resetQueue(){
        if(!queue.reset())return;
        ui.post(()->{
            try {visible=null;if(active)abort.run();}
            finally {queue.resume();}
        });
    }
    boolean claim(MotionEvent event) throws Exception {
        if(!active || !queue.canClaim(visible) || visible.down!=event.getDownTime())return false;
        pilfer.invoke(monitor);
        return true;
    }
    void batching(boolean enabled){
        Handler h=reader;
        if(active && h!=null)h.post(()->{
            if(!active)return;
            try {setBatching.invoke(batched,enabled);}
            catch(Exception ignored){ /* Receiver still owns its default frame batching. */ }
        });
    }
    String report(){return queue.report()+" mergedMoves="+merged+" superseded="+superseded;}

    void close(){
        active=false;
        closed=true;
        Handler h=reader;
        if(h!=null)h.post(this::releaseReader);
    }
    private void releaseReader(){
        try {if(receiver!=null)disposeReceiver.invoke(receiver);} catch(Throwable ignored){}
        try {if(compat!=null)disposeMonitor.invoke(compat);} catch(Throwable ignored){}
        receiver=compat=null;
        Looper.myLooper().quitSafely();
    }
}
