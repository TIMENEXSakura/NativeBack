package dev.local.nativeback;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

/** Two filled bands strictly inside the animated panel. No inverse clip or outside stroke. */
public final class GlassRim {
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF outer = new RectF(), seam = new RectF(), inner = new RectF();
    private final float[] outerRadii = new float[8], seamRadii = new float[8], innerRadii = new float[8];
    private final Matrix matrix = new Matrix();
    private final LinearGradient light = new LinearGradient(0f, 0f, 1f, 1f,
            new int[]{0xffffffff,0xeeffffff,0x83e9f4ff,0xcffbffff,0xffffffff},
            new float[]{0f,.16f,.52f,.80f,1f}, Shader.TileMode.CLAMP);
    private float lastWidth, lastHeight;
    private boolean lastLeft;

    public GlassRim() {
        shadow.setColor(0xff0d172a);
        shine.setShader(light);
    }

    // Path and drawDoubleRoundRect both take TL, TR, BR, BL. Local x=0 faces the screen edge.
    private static void radii(float[] out, float edge, float far, float inset) {
        out[0] = out[1] = out[6] = out[7] = Math.max(0f, edge - inset);
        out[2] = out[3] = out[4] = out[5] = Math.max(0f, far - inset);
    }

    public void draw(Canvas canvas, Path outline, float width, float halfHeight,
                     float edgeCorner, float farCorner, boolean left, float density, int opacity) {
        if (opacity <= 0 || !(halfHeight >= 1f && width >= 2f && density > 0f) || outline.isEmpty()) return;
        if (lastWidth != width || lastHeight != halfHeight || lastLeft != left) {
            // The right panel is mirrored. Keep the light at the upper left of the screen.
            matrix.setScale(left ? width : -width, 2 * halfHeight);
            matrix.postTranslate(left ? 0 : width, -halfHeight);
            light.setLocalMatrix(matrix);
            lastWidth = width;
            lastHeight = halfHeight;
            lastLeft = left;
        }

        float limit = Math.min(width * .5f, halfHeight);
        float px = Math.min(density, limit * .09f);
        float split = px * .88f;
        float depth = px * 1.74f;
        float edge = Math.min(limit, edgeCorner);
        float far = Math.min(limit, farCorner);
        outer.set(0f, -halfHeight, width, halfHeight);
        seam.set(outer);
        seam.inset(split, split);
        inner.set(outer);
        inner.inset(depth, depth);
        radii(outerRadii, edge, far, 0f);
        radii(seamRadii, edge, far, split);
        radii(innerRadii, edge, far, depth);
        shadow.setAlpha(Math.round(opacity * .62f));
        shine.setAlpha(opacity);
        int save = canvas.save();
        try {
            // Keep the actual AOSP contour as a positive mask even on renderers that
            // specialise rounded rectangles. Neither paint can touch the four corners.
            canvas.clipPath(outline);
            canvas.drawDoubleRoundRect(outer, outerRadii, seam, seamRadii, shadow);
            canvas.drawDoubleRoundRect(seam, seamRadii, inner, innerRadii, shine);
        } finally {
            canvas.restoreToCount(save);
        }
    }
}
