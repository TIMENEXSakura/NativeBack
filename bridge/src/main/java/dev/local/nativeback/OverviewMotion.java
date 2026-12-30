/*
 * Copyright (C) 2012 The Android Open Source Project
 * Copyright (C) 2025 The Android Open Source Project
 * Modified for NativeBack. Extract phone-only selection, snap and dismissal rules.
 * Licensed under the Apache License, Version 2.0.
 * See META-INF/NativeBack-Apache-2.0.txt.
 */
package dev.local.nativeback;

/** Phone page selection from Launcher3 PagedView, overscroll from OverScroll,
 * and the half-way dismissal threshold from RecentsDismissUtils.
 * Coordinates are logical pages, increasing from most to least recent.
 */
final class OverviewMotion {
    private OverviewMotion(){}
    static boolean fresh(long physical,long now){
        return physical>0 && now>=physical && now-physical<=12000;
    }
    // Negative ids are the confirmed HOME task. A genuine launcher release may
    // have already moved focus there. An unrelated newly foregrounded app wins.
    static boolean sameSource(int source,int now){
        return source!=0 && now!=0 && (now==source || source>0 && now<0);
    }
    static int bound(int page,int count){
        return Math.max(0,Math.min(page,count-1));
    }
    static int target(int current,int count,float delta,float velocity,int width,float density){
        if(count<=1 || width<=0 || !(density>0))return 0;
        if(!Float.isFinite(delta) || !Float.isFinite(velocity))return bound(current,count);
        boolean fling=Math.abs(velocity)>500*density;
        if(fling && Math.abs(delta)>width*.33f && Math.signum(delta)!=Math.signum(velocity))
            return bound(current,count);
        if(!fling && Math.abs(delta)<=width*.4f) return bound(current,count);
        return bound(current+((fling?velocity:delta)>0?1:-1),count);
    }
    static float damp(float over,int span){
        if(span<=0 || !Float.isFinite(over) || over==0)return 0;
        return Math.copySign(OverScroll.dampedScroll(Math.min(span,Math.abs(over)),span),over);
    }
    static int snapDuration(float delta,int viewport,float speed,float density){
        if(viewport<=0 || !(density>0f) || !Float.isFinite(speed) || !Float.isFinite(delta)
                || Math.abs(speed)<250*density) return 750;
        float half=viewport*.5f;
        float ratio=Math.min(1f,Math.abs(delta)/viewport);
        float distance=half+half*(float)Math.sin((ratio-.5f)*.3f*Math.PI/2);
        int ms=4*Math.round(1000*Math.abs(distance/Math.max(1500*density,Math.abs(speed))));
        return Math.min(750,Math.max(120,ms));
    }
    static boolean dismiss(float up,float speed,int height,float density){
        if(height<=0 || !(density>0) || !Float.isFinite(up) || !Float.isFinite(speed))return false;
        if(up<=0 || speed< -500*density)return false;
        return up>=height*.50f || up>=36*density && speed>1000*density;
    }
}
