/*
 * Copyright (C) 2017 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0.
 * Modified for NativeBack. Resolve Launcher3's phone overview dimensions against
 * the current display and cutout, without importing its launcher resource ids.
 */
package dev.local.nativeback;

final class OverviewLayout {
    final int left,top,width,height,head,step,actions,actionHeight,center;
    OverviewLayout(int w,int h,float density,int l,int t,int r,int b){
        if(w<1 || h<1 || !(density>0) || !Float.isFinite(density))throw new IllegalArgumentException();
        int safeW=Math.max(1,w-l-r),safeH=Math.max(1,h-t-b);
        center=l+safeW/2;
        boolean wide=w>h;
        int gap=Math.min(Math.round((wide?10:24)*density),safeH/18);
        head=Math.min(Math.round((wide?44:60)*density),safeH/6);
        actionHeight=Math.min(Math.round(48*density),safeH/6);
        int content=Math.max(1,safeH-head-actionHeight-gap*2);
        int room=Math.max(1,safeW-2*Math.min(Math.round(50*density),safeW/6));
        double scale=Math.min(.7,Math.min((double)room/w,(double)content/h));
        width=Math.max(1,(int)Math.round(w*scale));
        height=Math.max(1,(int)Math.round(h*scale));
        step=width+Math.max(1,Math.round(16*density));
        left=l+(safeW-width)/2;
        top=t+Math.max(0,(safeH-head-height-actionHeight-gap)/2);
        actions=top+head+height+gap;
    }
    float position(int page,float offset,int count){
        float range=Math.max(0,count-1);
        float value=page+offset/step;
        float clamp=Math.min(range,Math.max(0f,value));
        return clamp+OverviewMotion.damp((value-clamp)*step,step)/step;
    }
}
