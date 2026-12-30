package dev.local.nativeback;

/** Geometry in display pixels. Positive y displacement points up. */
final class LiftMotion {
    static final int CANCEL=0,HOME=1,OVERVIEW=2,PREVIOUS=3;
    static int result(float up,float dx,float velocity,float density,boolean paused,boolean horizontal) {
        if(density<=0 || !Float.isFinite(density) || !Float.isFinite(up)
                || !Float.isFinite(dx) || !Float.isFinite(velocity))return CANCEL;
        if(horizontal)return Math.abs(dx)>=56*density && Math.abs(dx)>Math.abs(up)?PREVIOUS:CANCEL;
        if(up<30*density || up<Math.abs(dx)*.48f || velocity>1.05f*density)return CANCEL;
        if(paused && up>=36*density && velocity> -1.1f*density)return OVERVIEW;
        return up>=72*density || velocity<-.55f*density?HOME:CANCEL;
    }
    static float shift(float pixels,int w,int h){
        if(!Float.isFinite(pixels) || w<=0 || h<=0) return 0;
        float t=Math.max(0,pixels)/Math.min(.61f*h,.92f*w);
        return Math.min(1f,t*(1.3f-.3f*Math.min(1,t)));
    }
    final int w,h;
    float scale=1,x,y,alpha=1;
    private float sx,sy,ss;
    LiftMotion(int width,int height){w=width;h=height;}
    void drag(float progress,float dx){
        float q=Math.max(0,Math.min(1,progress));
        scale=1f-.39f*q;
        float room=(w-w*scale)*.5f;
        x=room+Math.max(-room*.82f,Math.min(room*.82f,dx*.42f));
        y=(h-h*scale)*.39f;
        alpha=1;
    }
    void hold(){sx=x;sy=y;ss=scale;}
    void settle(int result,float t) {
        float p=Math.max(0,Math.min(1,t));
        float end=result==HOME?1f/15:result==OVERVIEW?.44f:1f;
        scale=ss+(end-ss)*p;
        x=sx*(1-p)+w*.5f*(1-end)*p;
        y=sy*(1-p)+h*.5f*(1-end)*p;
        alpha=result==CANCEL?1:Math.max(0,1-p*p);
    }
}
