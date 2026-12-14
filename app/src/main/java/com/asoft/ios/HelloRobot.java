package com.asoft.ios;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Message;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.graphics.Canvas;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

/**
 * The first screen's robot: it waves, looks at its apple and blinks, a 6 s loop played from boot/boot-hello.pack with the
 * frame loader the boot screens use (BootFrames, BootClip, BootScene). It draws and decodes only while the view is shown, and
 * shows one still frame (the first) when the system's animations are off or the pack cannot be used.
 */
final class HelloRobot extends View {
    private static final String TAG = "hello-robot";
    private static final int MSG_LOAD = 1, MSG_DECODE = 2, MSG_RECYCLE = 3;
    /** A bitmap is not written to for this long after it was drawn (the renderer reads it a frame or two later). */
    private static final long RECENT_MS = 80;

    private final BootScene scene = new BootScene();
    private final int sizeDp;
    private HandlerThread thread;
    private Handler bg;
    private volatile BootPack pack;
    private volatile BootFrames frames;
    private volatile BootClip clip;
    private long startedAt;
    private boolean running;

    HelloRobot(Context c, int sizeDp) {
        super(c);
        this.sizeDp = sizeDp;
    }

    /** True when the system's animations are off (the developer option, or "remove animations"). */
    static boolean animationsOff(Context c) {
        try {
            return Settings.Global.getFloat(c.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) <= 0f;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    protected void onMeasure(int w, int h) {
        int px = Ui.dp(getContext(), sizeDp);
        setMeasuredDimension(px, px);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (thread == null) {
            thread = new HandlerThread("asoft-hello", Process.THREAD_PRIORITY_DEFAULT);
            thread.start();
            bg = new Handler(thread.getLooper(), this::handle);
            bg.sendEmptyMessage(MSG_LOAD);
        }
        if (isShown()) {
            begin();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        running = false;
        removeCallbacks(tick);
        Handler h = bg;
        HandlerThread t = thread;
        bg = null;
        thread = null;
        BootFrames f = frames;
        if (f != null) {
            f.stop();
        }
        if (h != null) {
            h.removeCallbacksAndMessages(null);
            // the bitmaps are freed by the thread that writes to them, as its last work
            h.sendEmptyMessage(MSG_RECYCLE);
        }
        if (t != null) {
            t.quitSafely();
        }
        super.onDetachedFromWindow();
    }

    /** Stops when the page is not visible (another page over it, the screen off), goes on when it is back. */
    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        if (isVisible) {
            begin();
        } else {
            running = false;
            removeCallbacks(tick);
        }
    }

    private final Runnable tick = this::invalidate;

    private void begin() {
        if (running) {
            return;
        }
        running = true;
        startedAt = SystemClock.uptimeMillis();
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        BootClip c = clip;
        BootFrames f = frames;
        if (c == null || f == null || f.broken()) {
            return;
        }
        boolean still = animationsOff(getContext());
        long now = SystemClock.uptimeMillis();
        c.set(still ? 0.0 : HelloLoop.position(now - startedAt, c.durationMs()));
        f.choose(c.frameA(), c.frameB(), c.frameAhead(), now, scene, still ? 0f : c.fraction());
        float side = Math.min(getWidth(), getHeight());
        scene.draw(canvas, getWidth() / 2f, getHeight() / 2f, side, 1f);
        if (running && !still) {
            postInvalidateOnAnimation();
        }
    }

    private boolean handle(Message m) {
        if (m.what == MSG_LOAD) {
            load();
        } else if (m.what == MSG_DECODE) {
            BootFrames f = frames;
            if (f != null) {
                f.decode(m.arg1);
            }
        } else if (m.what == MSG_RECYCLE) {
            BootFrames f = frames;
            if (f != null) {
                f.release();
            }
        }
        return true;
    }

    private void load() {
        BootPack p = null;
        AssetManager assets = getContext().getAssets();
        try (AssetFileDescriptor fd = assets.openFd(HelloLoop.ASSET); FileInputStream in = fd.createInputStream()) {
            FileChannel channel = in.getChannel();
            p = BootPack.parse(channel.map(FileChannel.MapMode.READ_ONLY, fd.getStartOffset(), fd.getLength()));
        } catch (IOException | RuntimeException e) {
            Log.i(TAG, "the hello pack could not be mapped: " + e);
        }
        if (p == null) {
            try (InputStream in = assets.open(HelloLoop.ASSET)) {
                p = BootPack.parse(ByteBuffer.wrap(Io.readAll(in)));
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                Log.i(TAG, "the hello pack could not be read: " + e);
            }
        }
        if (!HelloLoop.fits(p)) {
            Log.i(TAG, "no usable hello pack, nothing is drawn");
            return;
        }
        BootFrames made = new BootFrames(new BootPack[] {p}, id -> {
            Handler h = bg;
            if (h != null) {
                h.sendMessage(Message.obtain(h, MSG_DECODE, id, 0));
            }
        }, RECENT_MS, 8);
        made.onLate(this::postInvalidateOnAnimation);
        frames = made;
        pack = p;
        clip = new BootClip(0, p.firstFrame(0), p.frameCount(0), p.durationMs(0), p.frames() - 1);
        postInvalidateOnAnimation();
    }
}
