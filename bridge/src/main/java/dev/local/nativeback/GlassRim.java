package dev.local.nativeback;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;

/** Contrast on both light and dark content using the exact animated BackPanel path. */
public final class GlassRim {
    private final Paint shadow = stroke(), shine = stroke();
    private final Matrix matrix = new Matrix();
    private final LinearGradient light = new LinearGradient(0f, 0f, 1f, 1f,
            new int[]{0xffffffff,0xeeffffff,0x83e9f4ff,0xcffbffff,0xffffffff},
            new float[]{0f,.16f,.52f,.80f,1f}, Shader.TileMode.CLAMP);
    private float lastWidth, lastHeight;
    private boolean lastLeft;

    private static Paint stroke(){
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        return p;
    }
    public GlassRim(){
        shadow.setColor(0xff0d172a);
        shine.setShader(light);
    }

    public void draw(Canvas canvas, Path path, float width, float halfHeight, boolean left,
                     float density, int opacity) {
        if(opacity<=0 || !(halfHeight>=1f && width>=2f && density>0))return;
        if(lastWidth!=width || lastHeight!=halfHeight || lastLeft!=left) {
            // Both panels receive light from the upper left of the screen.
            matrix.setScale(left?width:-width,2*halfHeight);
            matrix.postTranslate(left?0:width,-halfHeight);
            light.setLocalMatrix(matrix);
            lastWidth=width;lastHeight=halfHeight;lastLeft=left;
        }
        float px=Math.min(density,Math.min(width*.045f,halfHeight*.09f));
        // A fine translucent dark border stays visible on white pages. Its narrower
        // highlight remains legible on dark pages without changing fill or blur.
        shadow.setStrokeWidth(px*2.26f);
        shadow.setAlpha(Math.round(opacity*.62f));
        int save=canvas.save();
        canvas.clipOutPath(path);
        canvas.drawPath(path,shadow);
        canvas.restoreToCount(save);
        shine.setStrokeWidth(px*.96f);
        shine.setAlpha(opacity);
        canvas.drawPath(path,shine);
    }
}
