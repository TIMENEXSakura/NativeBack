package dev.local.nativeback;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorSpace;
import android.graphics.HardwareRenderer;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RenderNode;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.media.ImageReader;
import android.os.Looper;

/**
 * Standalone Android check. Compile this file with GlassRim.java, convert with D8 and run
 * dev.local.nativeback.GlassRimPixels via app_process. No windows or display capture.
 */
public final class GlassRimPixels {
    private static final int CELL = 248;
    // Width, half height, radius at the edge, radius facing the app (in pixels).
    private static final float[][] SHAPES = {
            {42, 72, 18, 18}, {144, 72, 72, 72}, {153, 69, 48, 60},
            {154.58f, 72, 72, 72}, {180, 72, 72, 72}
    };
    private static final float[] SCALES = {.8f, 1.01f, 1.25f};
    private static final int W = CELL * SHAPES.length, H = CELL * (2 * SCALES.length + 1);

    private static void paint(Canvas canvas) {
        GlassRim rim = new GlassRim();
        for (int row = 0; row < H / CELL; row++) {
            boolean left = (row & 1) == 0;
            int opacity = row == H / CELL - 1 ? 0 : 199;
            float scale = opacity == 0 ? 1f : SCALES[row / 2];
            for (int col = 0; col < SHAPES.length; col++) {
                float[] shape = SHAPES[col];
                float w = shape[0], h = shape[1], a = shape[2], b = shape[3];
                Path path = new Path();
                path.addRoundRect(0, -h, w, h, new float[]{a,a,b,b,b,b,a,a}, Path.Direction.CW);
                int save = canvas.save();
                canvas.translate(CELL * (col + .5f), CELL * (row + .5f));
                canvas.scale(left ? scale : -scale, scale);
                canvas.translate(-w / 2, 0f);
                rim.draw(canvas, path, w, h, a, b, left, 3f, opacity);
                canvas.restoreToCount(save);
            }
        }
    }

    private static void check(Bitmap bitmap) {
        int[] pixels = new int[W * H];
        bitmap.getPixels(pixels, 0, W, 0, 0, W, H);
        for (int row = 0; row < H / CELL; row++) {
            boolean off = row == H / CELL - 1;
            float scale = off ? 1f : SCALES[row / 2];
            for (int col = 0; col < SHAPES.length; col++) {
                float[] shape = SHAPES[col];
                int visible = 0;
                for (int y = 0; y < CELL; y++) for (int x = 0; x < CELL; x++) {
                    if (Color.alpha(pixels[(row * CELL + y) * W + col * CELL + x]) == 0) continue;
                    float dx = x + .5f - CELL / 2f, dy = y + .5f - CELL / 2f;
                    boolean edge = (dx < 0) == ((row & 1) == 0);
                    float radius = shape[edge ? 2 : 3] * scale;
                    float qx = Math.abs(dx) - shape[0] * scale / 2 + radius;
                    float qy = Math.abs(dy) - shape[1] * scale + radius;
                    double outside = Math.hypot(Math.max(qx, 0), Math.max(qy, 0))
                            + Math.min(Math.max(qx, qy), 0) - radius;
                    // Allow antialiasing within one physical pixel of the boundary.
                    if (off || outside > 1.1 || outside < -(5.3 * scale + 1.1))
                        throw new AssertionError("Unexpected pixel at " + col + "," + row
                                + " offset " + dx + "," + dy + " distance " + outside);
                    visible++;
                }
                if (!off && visible < 100) throw new AssertionError("Missing rim " + col + "," + row);
            }
        }
    }

    private static Bitmap render() {
        RenderNode root = new RenderNode("GlassRimPixels");
        root.setPosition(0, 0, W, H);
        paint(root.beginRecording(W, H));
        root.endRecording();
        try (ImageReader reader = ImageReader.newInstance(W, H, PixelFormat.RGBA_8888, 3,
                HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)) {
            HardwareRenderer renderer = new HardwareRenderer();
            try {
                renderer.setOpaque(false);
                renderer.setSurface(reader.getSurface());
                renderer.setContentRoot(root);
                renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();
                try (Image image = reader.acquireLatestImage(); HardwareBuffer buffer = image.getHardwareBuffer()) {
                    return Bitmap.wrapHardwareBuffer(buffer, ColorSpace.get(ColorSpace.Named.SRGB))
                            .copy(Bitmap.Config.ARGB_8888, false);
                }
            } finally {
                renderer.destroy();
            }
        }
    }

    public static void main(String[] args) {
        if (Looper.myLooper() == null) Looper.prepare();
        try {
            runChecks();
        } catch (AssertionError | RuntimeException failure) {
            failure.printStackTrace(System.out);
            System.exit(1);
        }
    }

    private static void runChecks() {
        Bitmap soft = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        paint(new Canvas(soft));
        check(soft);
        check(render());
        System.out.println("GlassRimPixels OK, " + (2 * SHAPES.length * (H / CELL)) + " cases");
    }
}
