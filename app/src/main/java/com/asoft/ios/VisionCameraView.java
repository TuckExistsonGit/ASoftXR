package com.asoft.ios;

import android.content.Context;
import android.hardware.HardwareBuffer;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import android.view.Choreographer;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The phone's camera behind visionOS's picture: a surface under HostedScreenView's, whose frames keep their alpha then. At every other
 * vsync at most 60 times a second it draws the newest camera picture again, turned by what the phone turned since it was taken
 * (VisionCameraWarp), so the world stands still behind visionOS's windows between two pictures. Black where the camera does not see, and all
 * black without a camera. The camera is open only while there is a source (setSource): VisionCameraFeed says which.
 *
 * In phone goggles (setLens) the same picture is drawn once for each eye through the lens's distortion, in the place HostedLens gives
 * the guest's picture: the guest's clear parts then show it, warped and turned as here. Both eyes get the one camera's picture.
 */
final class VisionCameraView extends SurfaceView implements SurfaceHolder.Callback {
    private static final String TAG = "hosted";
    private static final int SENSOR_US = 5_000;
    private static final long FRAME_NS = 1_000_000_000L / 60, STAT_NS = 10_000_000_000L;

    static {
        System.loadLibrary("visioncam");
    }

    private static native long nOpen(Surface surface);
    /** The picture drawn from now on (null: none); when it returns, the GPU no longer reads the one before. */
    private static native boolean nPicture(long handle, HardwareBuffer buffer);
    /** Draws the picture through @matrix (VisionCameraWarp.matrix, rows first), or black with null; @lens (HostedLens.params) or null. */
    private static native boolean nDraw(long handle, float[] matrix, int width, int height, float[] lens);
    private static native void nClose(long handle);

    private final Display display;
    private final File tuneFile;
    private final Consumer<String> gone;
    private final HandlerThread thread = new HandlerThread("vision-camera", android.os.Process.THREAD_PRIORITY_DISPLAY);
    private final Handler handler;
    private final VisionCameraWarp.History history = new VisionCameraWarp.History();
    private final SensorEventListener rotations = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent e) {
            float[] v = e.values;
            history.add(e.timestamp, v.length > 3 ? v[3] : HostedHeadPose.scalar(v[0], v[1], v[2]), v[0], v[1], v[2]);
        }

        @Override
        public void onAccuracyChanged(Sensor s, int accuracy) {
        }
    };
    // the UI thread's
    private Supplier<VisionCameraSource> wanted;
    // the camera thread's
    private Choreographer choreographer;
    private final Choreographer.FrameCallback tick = this::frame;
    private VisionCameraSource source;      // the open one, else null
    private boolean ticking;
    private long egl, lastDraw, statSince, tuneRead;
    private int width, height, drawn, taken;
    private VisionCameraSource.Picture picture, before;
    private float[] lens;                    // the goggles', null: flat
    private boolean fresh;
    private VisionCameraWarp.Tune tune = new VisionCameraWarp.Tune();
    private final double[] matrix = new double[9], shown = new double[4], then = new double[4];
    private final float[] sent = new float[9];

    /** @tuneFile: VisionCameraWarp.Tune's words, for a test by eye; @gone: told on the UI thread why the camera ended. */
    VisionCameraView(Context c, Display display, File tuneFile, Consumer<String> gone) {
        super(c);
        this.display = display;
        this.tuneFile = tuneFile;
        this.gone = gone;
        thread.start();
        handler = new Handler(thread.getLooper());
        setFocusable(false);
        getHolder().addCallback(this);
    }

    /**
     * Where the pictures come from now on; null: nowhere, the camera and the rotation sensor are closed. The same supplier as before
     * changes nothing. The source before is stopped first. The UI thread's.
     */
    void setSource(Supplier<VisionCameraSource> from) {
        if (from == wanted) {
            return;
        }
        boolean was = wanted != null;
        wanted = from;
        if (was != (from != null)) {
            SensorManager m = getContext().getSystemService(SensorManager.class);
            Sensor s = m == null ? null : m.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
            if (s == null && m != null) {
                s = m.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
            }
            if (from == null && m != null) {
                m.unregisterListener(rotations);
            } else if (s != null) {
                m.registerListener(rotations, s, SENSOR_US, handler);
            }
        }
        handler.post(() -> {
            closeCamera();
            if (from != null) {
                openCamera(from);
            }
        });
    }

    /** The goggles' numbers (HostedLens.params) while the picture is in goggles, else null. The UI thread's. */
    void setLens(float[] params) {
        float[] p = params == null ? null : params.clone();
        handler.post(() -> {
            lens = p;
            draw();
        });
    }

    /** The view is going; not used afterwards. */
    void release() {
        setSource(null);
        getHolder().removeCallback(this);
        wait(this::closeEgl);
        thread.quitSafely();
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        Surface s = holder.getSurface();
        handler.post(() -> {
            choreographer = Choreographer.getInstance();
            egl = nOpen(s);
            if (egl == 0) {
                Log.i(TAG, "camera: no GL on the view's surface: it stays black");
            }
        });
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
        handler.post(() -> {
            width = w;
            height = h;
            draw();
            schedule();
        });
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        wait(this::closeEgl);
    }

    // The surface is gone when surfaceDestroyed returns, so the thread that draws on it is waited for.
    private void wait(Runnable r) {
        final Object done = new Object();
        final boolean[] ran = {false};
        if (!handler.post(() -> {
            r.run();
            synchronized (done) {
                ran[0] = true;
                done.notifyAll();
            }
        })) {
            return;
        }
        synchronized (done) {
            while (!ran[0]) {
                try {
                    done.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    // ---- the camera thread ------------------------------------------------------------------------------------------

    private void openCamera(Supplier<VisionCameraSource> sources) {
        if (source != null) {
            return;
        }
        final VisionCameraSource mine = sources.get();
        source = mine;
        mine.start(handler, new VisionCameraSource.Sink() {
            @Override
            public void picture(VisionCameraSource.Picture p) {
                if (source != mine) {
                    p.done.run();
                    return;
                }
                if (fresh && picture != null) {     // never drawn: the GPU does not know it
                    picture.done.run();
                } else {
                    give(before);
                    before = picture;
                }
                picture = p;
                fresh = true;
                taken++;
                schedule();
            }

            @Override
            public void paused() {
                if (source == mine) {
                    dropPictures();
                    draw();
                }
            }

            @Override
            public void ended(String why) {
                if (source != mine) {
                    return;
                }
                Log.i(TAG, "camera: ended: " + why);
                source = null;
                dropPictures();
                draw();
                post(() -> gone.accept(why));
            }
        });
    }

    private void closeCamera() {
        if (source == null) {
            return;
        }
        VisionCameraSource was = source;
        source = null;
        dropPictures();
        was.stop();
        statSince = 0;
        draw();
    }

    private static void give(VisionCameraSource.Picture p) {
        if (p != null) {
            p.done.run();
        }
    }

    // The buffers go back after the context let go of them (nPicture with none waits for the GPU).
    private void dropPictures() {
        if (egl != 0) {
            nPicture(egl, null);
        }
        give(before);
        give(picture);
        before = picture = null;
        fresh = false;
    }

    private void closeEgl() {
        if (egl != 0) {
            nClose(egl);
            egl = 0;
        }
        if (picture != null) {
            fresh = true;       // a new context has to take it again
        }
    }

    private void schedule() {
        if (!ticking && choreographer != null && egl != 0 && picture != null) {
            ticking = true;
            choreographer.postFrameCallback(tick);
        }
    }

    private void frame(long vsyncNs) {
        ticking = false;
        if (vsyncNs - lastDraw >= FRAME_NS - 2_000_000) {       // every vsync of a 60 Hz panel, every second of a 120 Hz one
            lastDraw = vsyncNs;
            draw();
        }
        schedule();
    }

    private void draw() {
        if (egl == 0 || width <= 0 || height <= 0) {
            return;
        }
        long now = SystemClock.elapsedRealtimeNanos();
        readTune(now);
        VisionCameraSource.Picture p = picture;
        if (p != null && fresh) {
            fresh = false;
            if (!nPicture(egl, p.buffer)) {
                Log.i(TAG, "camera: a picture was not taken by GL");
            }
        }
        boolean warp = p != null && history.at(now - (long) (tune.lagMs * 1e6), shown) && history.at(p.timeNs + (long) (tune.midMs * 1e6), then);
        if (p != null && !warp) {       // no rotation sensor: the picture as it came
            shown[0] = then[0] = 1;
            shown[1] = shown[2] = shown[3] = then[1] = then[2] = then[3] = 0;
        }
        if (p != null) {
            // the guest's picture is fitted into this view; the camera goes on past its edges to the view's own. In goggles the
            // shader places each pixel in the guest's picture by the lens: the matrix is then for that picture's own edges
            int[] at = lens == null ? HostedTouch.fit(1920, 1080, width, height) : new int[] {0, 0, width, height};
            VisionCameraWarp.matrix(matrix, VisionCameraWarp.GUEST_TAN_X * width / at[2], VisionCameraWarp.GUEST_TAN_Y * height / at[3], shown, then,
                    display.getRotation(), p.orientation, p.fx * tune.zoom, p.fy * tune.zoom, p.cx, p.cy, p.width, p.height);
            for (int i = 0; i < 9; i++) {
                sent[i] = (float) matrix[i];
            }
        }
        nDraw(egl, p == null ? null : sent, width, height, lens);
        drawn++;
        if (p != null && now - statSince >= STAT_NS) {
            if (statSince != 0) {
                Log.i(TAG, String.format(java.util.Locale.ROOT, "camera: 10 s: %d pictures, %d drawn, the newest %.0f ms old, turned %.2f degrees since, lag %.0f mid %.0f zoom %.3f",
                        taken, drawn, (now - p.timeNs) / 1e6, degrees(shown, then), tune.lagMs, tune.midMs, tune.zoom));
            }
            statSince = now;
            taken = drawn = 0;
        }
    }

    private static double degrees(double[] a, double[] b) {
        double dot = Math.abs(a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3]);
        return Math.toDegrees(2 * Math.acos(Math.min(1, dot)));
    }

    private void readTune(long now) {
        if (now - tuneRead < 1_000_000_000L) {
            return;
        }
        tuneRead = now;
        String text = null;
        if (tuneFile.isFile()) {
            try {
                text = new String(Files.readAllBytes(tuneFile.toPath()), StandardCharsets.UTF_8);
            } catch (java.io.IOException e) {
                // the defaults
            }
        }
        tune = VisionCameraWarp.Tune.of(text);
    }
}
