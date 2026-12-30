/*
 * Copyright (C) 2022 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0. See META-INF/NativeBack-Apache-2.0.txt.
 * Adapted from Android 17 LauncherBackAnimationController.
 * Emergency fallback for an unavailable launcher uses a centered close.
 */
package dev.local.nativeback;

/** Screen-space geometry of a single full-screen, non-rotated phone task. */
final class HomeMotion {
    static final float MIN_SCALE=.66f;
    private final float width,height,margin,startRadius,endRadius;
    private float initialY,fromX,fromY,fromScale,fromRadius;
    private int edge;
    float x,y,scale=1f,radius,alpha=1f;
    HomeMotion(int w,int h,float density,float radiusPx) {
        if(w<1 || h<1 || !Float.isFinite(density) || density<=0 ||
                !Float.isFinite(radiusPx) || radiusPx<0) throw new IllegalArgumentException("display");
        width=w;height=h;
        margin=Math.round(10f*density);
        startRadius=radius=radiusPx;
        endRadius=radiusPx>0?Math.round(40f*density):0;
    }
    void begin(int side,float origin) {
        if((side!=0 && side!=1) || !Float.isFinite(origin)) throw new IllegalArgumentException("edge");
        edge=side;
        initialY=origin;
        progress(0,origin);
    }
    void progress(float interpolated,float fingerY) {
        if(!Float.isFinite(fingerY) || !Float.isFinite(interpolated)) return;
        float p=unit(interpolated);
        scale=1f-(1f-MIN_SCALE)*p;
        float available=(height-height*scale)*.5f;
        float distance=fingerY-initialY;
        float f=Math.min(1f,Math.abs(distance)/(height*.5f));
        float offset=(1f-(1f-f)*(1f-f))*Math.max(0f,available-margin);
        y=available+Math.copySign(offset,distance);
        x=edge==1?p*margin:width-p*margin-width*scale;
        radius=startRadius+p*(endRadius-startRadius);
        alpha=1f;
    }
    void beginRelease(){
        fromX=x;fromY=y;fromScale=scale;fromRadius=radius;
    }
    void release(float fraction){release(fraction,fraction,fraction);}
    void release(float size,float travel,float fade) {
        if(!Float.isFinite(size) || !Float.isFinite(travel) || !Float.isFinite(fade))return;
        float p=unit(size),q=unit(travel);
        scale=fromScale*(1-p)+p/15f;
        // Keep the three independent progress values of buildNoSrcRect.
        // Translate the *center*, not the left edge, as scale changes.
        x=fromX+width*.5f*(fromScale-scale)-(fromX-width*.5f*(1-fromScale))*q;
        y=fromY+height*.5f*(fromScale-scale)-(fromY-height*.5f*(1-fromScale))*q;
        alpha=1-unit(fade);
        radius=fromRadius;
    }
    private static float unit(float v){return Math.max(0f,Math.min(1f,v));}
}
