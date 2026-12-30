/*
 * Copyright (C) 2018 The Android Open Source Project
 * Copyright (C) 2019 The Android Open Source Project
 * Copyright (C) 2020 The Android Open Source Project
 * Modified for NativeBack.
 * Licensed under the Apache License, Version 2.0 (see META-INF/NativeBack-Apache-2.0.txt).
 *
 * Phone-only adaptation of Launcher3's OtherActivityInputConsumer,
 * SwipeUpAnimationLogic and MotionPauseDetector, android17-release.
 */
package dev.local.nativeback;

/** One sequence from the primary Quickstep input channel. Velocities in px/ms. */
final class QuickstepProgress {
    static final int DOWN=0, UP=1, MOVE=2, CANCEL=3;
    static final int ACCEPT=1, TRACKING=2, PAUSED=4, TERMINAL=8;
    static final int FORCE_PAUSE_TIMEOUT=300;
    private static final float RAPID_DECELERATION_FACTOR=.6f;
    private final float density, touchSlop, dragLength;
    private final int width,height;
    private final boolean exclusive;
    private boolean active, tracking, paused, wasPaused, eligible, velocitySet;
    private long down, last, lastMotion;
    private float previousVelocity;
    float x0,y0,dx,lift,shift,removedSlop,hold;
    QuickstepProgress(int width,int height,float density,float slop,float dragLength) {
        this(width,height,density,slop,dragLength,false);
    }
    QuickstepProgress(int width,int height,float density,float slop,float dragLength,boolean exclusive) {
        this.exclusive=exclusive;
        if(width<=0 || height<=0 || !(density>0) || !(slop>0) || !(dragLength>0)
                || dragLength>height) throw new IllegalArgumentException();
        this.width=width;
        this.height=height;
        this.density=density;
        this.touchSlop=slop;
        this.dragLength=dragLength;
    }

    static float getShiftFromDisplacement(float distance,float length,float height) {
        // Launcher3 keeps overscroll beyond 1, up to mDragLengthFactor.
        return length>0 ? Math.min(height,Math.max(0,distance))/length : 0;
    }

    private void detectPause(float velocity) {
        if (!eligible) {
            paused=false;
        } else if (velocitySet) {
            float speed=Math.abs(velocity), prior=Math.abs(previousVelocity);
            if (paused) {
                paused=speed < 1.4f*density || prior < 1.4f*density;
            } else if ((velocity<0)==(previousVelocity<0)) {
                paused=(speed<.0285f*density && prior<.0285f*density)
                        || (!wasPaused && speed<prior*RAPID_DECELERATION_FACTOR
                            && speed<.285f*density);
            }
        }
        if(paused) wasPaused=true;
        previousVelocity=velocity;
        velocitySet=true;
    }

    int event(long id,long time,int action,float x,float y,float velocity) {
        if (action==DOWN) reset();
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(velocity)
                || id<=0 || time<id || time-id>30000 || x< -width || x>width*2f
                || y< -height || y>height*2f) {reset();return 0;}
        if(action==DOWN) {
            if(y<height-29*density || y>=height || x<0 || x>=width) return 0;
            down=id;
            last=lastMotion=time;
            x0=x;
            y0=y;
            active=true;
            return ACCEPT;
        }
        if (!active || id!=down || time<last) return 0;
        if(action==CANCEL) { reset();return TERMINAL; }
        if(action!=UP && action!=MOVE) {reset();return 0;}
        tick(time);
        dx=x-x0;
        lift=y0-y;
        if (!tracking && Math.max(Math.abs(dx),Math.abs(lift))>touchSlop) {
            // Send horizontal quick-switch samples in exclusive mode, without
            // arming a vertical pause or triggering alternate recents.
            if (lift<=Math.abs(dx)) {
                if(!exclusive){reset();return 0;}
            } else tracking=true;
        }
        if (tracking) {
            removedSlop=Math.min(touchSlop,Math.max(0,lift));
            shift=getShiftFromDisplacement(lift-removedSlop,dragLength,height);
            eligible=lift>=36*density && lift>Math.abs(dx);
            if(!eligible) paused=false;
            if (action==MOVE) {
                detectPause(velocity);
                lastMotion=time;
                hold=paused ? 1f:0f;
            }
        }
        last=time;
        int result=ACCEPT | (tracking ? TRACKING : 0) | (paused ? PAUSED : 0);
        if(action==UP) {active=false;result|=TERMINAL;}
        return result;
    }
    float length(){return dragLength;}
    long started(){return down;}
    boolean isPaused(){return paused;}
    boolean isTracking(){return tracking && active;}
    int timerDelay(long now) {
        if(!active || !eligible || paused) return -1;
        return (int)Math.max(0, Math.min(FORCE_PAUSE_TIMEOUT,
                lastMotion+FORCE_PAUSE_TIMEOUT-now));
    }
    boolean tick(long now) {
        if (!active || !eligible || paused || now<lastMotion) return false;
        hold=Math.min(1f,(float)(now-lastMotion)/FORCE_PAUSE_TIMEOUT);
        if(hold<1) return false;
        paused=wasPaused=true;
        return true;
    }
    void reset() {
        active=tracking=paused=wasPaused=eligible=velocitySet=false;
        x0=y0=dx=lift=shift=removedSlop=hold=previousVelocity=0;
        last=lastMotion=down=0;
    }
}
