package dev.local.nativeback;

/** A single coordinate space for the real workspace during a home preview.
 * Held gestures stop advancing after the live renderer has warmed up. */
final class DesktopMotion {
    float scale=1,alpha,dim=1,blur=1;
    private float heldScale,heldAlpha,heldDim,heldBlur;
    private static float unit(float v) {return Math.max(0f,Math.min(1f,v));}
    // Split the existing shade. The back layer is visible to folder glass.
    // Keep its last sub-percent until the workspace settles to one pixel.
    static float wallpaperDim(float total,float scale) {
        float soft=unit((1f-scale)*132f)/128f;
        return Math.max(.34f*unit(total),soft);
    }
    static float foregroundDim(float total,float lower) {
        return unit((total-lower)/(1f-lower));
    }
    private static float smooth(float v) {
        float t=unit(v);
        return t*t*(3f-2f*t);
    }
    void drag(float progress,long now,long ready) {
        if(!Float.isFinite(progress)) return;
        float p=unit(progress);
        float warm=ready>0 && now>=ready?smooth((now-ready-12)/66f):0;
        float visible=smooth(p/.36f)*warm;
        // Home's normal app-state layer starts at .85. Keep a little room
        // for the workspace to settle after commit.
        scale=.85f+.123f*p;
        alpha=visible;
        dim=(1-.67f*p)*(1-.38f*visible);
        blur=1-.82f*p;
    }
    void hold() {
        heldScale=scale;heldAlpha=alpha;heldDim=dim;heldBlur=blur;
    }
    boolean live(){return heldAlpha>.001f;}
    // Both inputs are outputs of Xiaomi's springs. Do not ease them a
    // second time. The zero sample must reproduce the committed frame.
    void release(float workspace,float backdrop) {
        if(!Float.isFinite(workspace) || !Float.isFinite(backdrop)) return;
        float p=unit(workspace),q=unit(backdrop);
        scale=heldScale+(1-heldScale)*p;
        alpha=heldAlpha+(1-heldAlpha)*p;
        blur=heldBlur*(1-q);
        dim=heldDim*(1-q);
    }
}
