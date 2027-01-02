package dev.local.nativeback;

import android.graphics.Rect;
import android.os.Handler;
import android.os.SystemClock;
import android.view.SurfaceControl;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * One short sample per opted-in gesture using the same composition listener
 * as the system bar. No screenshot, task image or window buffer is requested.
 * Frame callbacks and gesture ownership are serialized on the input looper.
 */
final class BallSampling {
    // On this device a regional result can span two compositor sampling
    // periods. Never delay input or recolor a gesture that has already ended.
    private static final long LIMIT_MS = 240;
    private final Handler main;
    private final ClassLoader host;
    private final Consumer<Boolean> apply;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r ->
            new Thread(r, "NativeBackLuma"));
    private volatile Request current;
    private volatile int requests, applied, unavailable, expired;
    private volatile boolean unsupported;
    private Api api; // worker thread only

    BallSampling(Handler main, ClassLoader host, Consumer<Boolean> apply) {
        this.main = main;
        this.host = host;
        this.apply = apply;
    }

    private static final class Api {
        final Constructor<?> listener;
        final Method register, unregister, destroy;
        Api(ClassLoader host) throws ReflectiveOperationException {
            Class<?> base = Class.forName("android.view.CompositionSamplingListener", false, host);
            // Xiaomi's public plugin callback wraps the abstract platform listener.
            Class<?> adapter = Class.forName("com.miui.systemui.plugin.view.PluginCompositionSamplingListener",
                    false, host).asSubclass(base);
            listener = adapter.getConstructor(Executor.class, Consumer.class);
            register = base.getMethod("register", base, int.class, SurfaceControl.class, Rect.class);
            unregister = base.getMethod("unregister", base);
            destroy = base.getMethod("destroy");
        }
    }

    private final class Request {
        final long down;
        final Boolean initial;
        final int width, height;
        final BallTone tone = new BallTone();
        final Object[] listeners = new Object[BallTone.COUNT]; // worker only
        final Runnable timeout = () -> {
            if (current == this) { expired++; stop(); }
        };

        Request(long down, int width, int height, Boolean initial) {
            this.initial = initial;
            this.down = down;
            this.width = width;
            this.height = height;
        }

        void accept(int index, Float value) {
            if (current != this || value == null) return;
            if (SystemClock.uptimeMillis() - down >= LIMIT_MS) { timeout.run(); return; }
            tone.add(index, value);
            Boolean bright = tone.bright();
            if (bright == null && !tone.full()) return;
            // Clear identity before applying. A stale callback cannot recolor the
            // next gesture, even if its DOWN happens on the same side.
            stop();
            if (bright != null) {
                applied++;
                if (!bright.equals(initial)) apply.accept(bright);
            }
        }

        void open() {
            if (current != this) return;
            try {
                if (api == null) api = new Api(host);
                int n = BallTone.GRID;
                // Ignore status/navigation bars and most of the indicator itself.
                int x = width / 12, y = height / 12;
                int w = width - 2*x, h = height - 2*y;
                Executor callback = runnable -> {
                    if (current == this) main.post(runnable);
                };
                for (int i = 0; i < listeners.length && current == this; i++) {
                    final int index = i;
                    int col = index % n, row = index / n;
                    Rect rect = new Rect(x + w*col/n, y + h*row/n,
                            x + w*(col+1)/n, y + h*(row+1)/n);
                    // Keep the same spread but count only the middle of each tile.
                    // This cuts the area scanned by each luma calculation by ~64%.
                    rect.inset(rect.width()/5, rect.height()/5);
                    Consumer<Float> receive = value -> accept(index, value);
                    listeners[i] = api.listener.newInstance(callback, receive);
                    api.register.invoke(null, listeners[i], 0, null, rect);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError problem) {
                // Missing framework integration is optional. Keep manual colors
                // and use the system theme for auto on unsupported hosts.
                if (api == null || problem instanceof LinkageError) unsupported = true;
                main.post(() -> {
                    if (current == this) { unavailable++; stop(); }
                });
            }
        }

        void close() {
            for (Object listener : listeners) if (listener != null) {
                try { api.unregister.invoke(null, listener); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
                try { api.destroy.invoke(listener); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
            }
        }
    }

    void begin(long down, int width, int height, Boolean initial) {
        stop();
        if (unsupported || width < 3 || height < 3 || down <= 0 ||
                SystemClock.uptimeMillis() - down >= LIMIT_MS || worker.isShutdown()) return;
        Request request = new Request(down, width, height, initial);
        current = request;
        requests++;
        main.postAtTime(request.timeout, down + LIMIT_MS);
        worker.execute(request::open);
    }

    void stop() {
        Request old = current;
        current = null;
        if (old != null) {
            main.removeCallbacks(old.timeout);
            worker.execute(old::close);
        }
    }

    void dispose() {
        stop();
        worker.shutdown();
    }

    String report() {
        return "tone=" + requests + "," + applied + "," + expired + "," + unavailable +
                "," + (current == null ? 0 : 1);
    }
}
