package dev.local.nativeback;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.hardware.HardwareBuffer;
import android.view.SurfaceControl;

/**
 * The launcher's folder glass reads the layers BEHIND its main window.
 * A blur above the workspace alone is invisible to this pass. Give it
 * the wallpaper's own part of the dim animation in the same transaction.
 */
final class WallpaperDim {
    private static final int SIDE=4;
    static final class Resources {
        private final HardwareBuffer[] black=new HardwareBuffer[2];
        volatile int attached,updates,releases,errors;
        boolean init() {
            if(black[0]!=null && black[1]!=null) return true;
            if(errors!=0) return false;
            try {
                for(int i=0;i<2;i++) {
                    Bitmap sw=Bitmap.createBitmap(SIDE,SIDE,Bitmap.Config.ARGB_8888);
                    try {
                        sw.eraseColor(Color.BLACK);
                        Bitmap hw=sw.copy(Bitmap.Config.HARDWARE,false);
                        if(hw==null) throw new IllegalStateException("hardware bitmap");
                        try {black[i]=hw.getHardwareBuffer();}
                        finally {hw.recycle();}
                    } finally {sw.recycle();}
                    if(black[i]==null) throw new IllegalStateException("dim buffer");
                }
                return true;
            } catch(Throwable unsupported) {
                for(int i=0;i<2;i++) {
                    if(black[i]!=null) black[i].close();
                    black[i]=null;
                }
                errors++;
                return false;
            }
        }
        String report(){return "glass="+attached+","+updates+","+releases+","+errors;}
    }
    private final Resources resources;
    private SurfaceControl layer;
    private float lastAlpha=-1f,lastScale=-1f,lastBlur=-1f;
    private int next;
    WallpaperDim(Resources r){resources=r;}

    void open(SurfaceControl.Transaction tx,SurfaceControl parent,int width,int height) {
        if(layer!=null || !resources.init()) return;
        try {
            layer=new SurfaceControl.Builder().setName("NativeBack-WallpaperDim")
                    .setBufferSize(SIDE,SIDE).setOpaque(true).setHidden(true).setParent(parent).build();
            tx.setLayer(layer,-1).setScale(layer,(float)width/SIDE,(float)height/SIDE);
            resources.attached++;
        } catch(Throwable ignored) {resources.errors++;close(tx);}
    }
    void move(SurfaceControl.Transaction tx,SurfaceControl parent) {
        if(layer!=null && layer.isValid()) tx.reparent(layer,parent).setLayer(layer,-1);
    }
    float draw(SurfaceControl.Transaction tx,float total,DesktopMotion state) {
        if(layer==null || !layer.isValid()) return total;
        float alpha=DesktopMotion.wallpaperDim(total,state.scale);
        try {
            // The vendor pass checks the buffer/frame of lower layers.
            // Reuse the same two immutable solids. No screen content, GPU
            // readback, per-frame allocation or redraw loop while stationary.
            if(alpha!=lastAlpha || state.scale!=lastScale || state.blur!=lastBlur) {
                if(alpha>0) {
                    tx.setBuffer(layer,resources.black[next]).setAlpha(layer,alpha).setVisibility(layer,true);
                    next^=1;
                    resources.updates++;
                } else hide(tx);
                lastAlpha=alpha;
                lastScale=state.scale;
                lastBlur=state.blur;
            }
            return DesktopMotion.foregroundDim(total,alpha);
        } catch(Throwable ignored) {resources.errors++;close(tx);return total;}
    }
    void hide(SurfaceControl.Transaction tx) {
        if(layer!=null && layer.isValid()) tx.setVisibility(layer,false);
    }
    void close(SurfaceControl.Transaction tx) {
        if(layer==null) return;
        try {
            if(layer.isValid()) tx.setVisibility(layer,false).reparent(layer,null);
        } catch(Throwable ignored) {}
        try {layer.release();} catch(Throwable ignored) {}
        layer=null;
        resources.releases++;
    }
}
