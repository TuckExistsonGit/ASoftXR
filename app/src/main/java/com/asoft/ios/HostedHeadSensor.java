package com.asoft.ios;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;
import android.view.Display;

/**
 * The phone's rotation sensor as visionOS's head (HostedHeadPose does the math): the game rotation vector (no compass), else the
 * rotation vector, at 100 Hz on its own thread. HostedScreenActivity says when it runs: only while its screen is resumed, not the
 * small window, and head tracking is on. Every time it starts to run, the first sample is straight ahead (HostedHeadPose.recentre):
 * the phone may be held otherwise than before, and the game rotation vector's heading need not be the one it had.
 * The public methods are the UI thread's.
 */
final class HostedHeadSensor implements SensorEventListener, DisplayManager.DisplayListener {
    private static final String TAG = "hosted";
    private static final int PERIOD_US = 10_000;

    /** Where a pose goes, in 16.16 fixed point (HostedInputLink.postPose); never blocks. */
    interface Sink {
        void pose(int w, int x, int y, int z);
    }

    private final SensorManager sensors;
    private final DisplayManager displays;
    private final Sensor sensor;
    private final Display display;
    private final Sink sink;
    private final HandlerThread thread = new HandlerThread("hosted-head");
    private final Handler handler;
    // only touched on the sensor's thread
    private final HostedHeadPose pose = new HostedHeadPose();
    private volatile boolean running, recentre;
    private volatile int rotation;

    /** Null when the phone has neither sensor: there is then no head tracking. */
    static HostedHeadSensor create(Context c, Display display, Sink sink) {
        SensorManager m = c.getSystemService(SensorManager.class);
        if (m == null) {
            return null;
        }
        Sensor s = m.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        if (s == null) {
            s = m.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        }
        if (s == null) {
            Log.i(TAG, "head: the phone has no rotation sensor: no head tracking");
            return null;
        }
        return new HostedHeadSensor(c, m, s, display, sink);
    }

    private HostedHeadSensor(Context c, SensorManager sensors, Sensor sensor, Display display, Sink sink) {
        this.sensors = sensors;
        this.sensor = sensor;
        this.display = display;
        this.sink = sink;
        displays = c.getSystemService(DisplayManager.class);
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    /** Registers or unregisters the sensor; nothing when it already is as asked. */
    void setRunning(boolean run) {
        if (run == running) {
            return;
        }
        if (run) {
            // a turn from one landscape to the other changes no configuration: the display says so
            displays.registerDisplayListener(this, new Handler(Looper.getMainLooper()));
            rotation = display.getRotation();
            recentre = true;
            running = true;
            if (!sensors.registerListener(this, sensor, PERIOD_US, handler)) {
                running = false;
                displays.unregisterDisplayListener(this);
                Log.i(TAG, "head: the sensor could not be registered");
                return;
            }
        } else {
            running = false;
            sensors.unregisterListener(this);
            displays.unregisterDisplayListener(this);
        }
        Log.i(TAG, "head: tracking " + (run ? "runs (" + sensor.getName() + ")" : "stopped"));
    }

    /** The next sample is straight ahead. */
    void recentre() {
        recentre = true;
    }

    /** One identity pose, straight ahead: after tracking was turned off. On the sensor's thread, so no sample comes after it. */
    void sendIdentity() {
        handler.post(() -> sink.pose(HostedHeadPose.fixed(1), 0, 0, 0));
    }

    /** The view is going: the sensor and the thread end. */
    void release() {
        setRunning(false);
        thread.quitSafely();
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (!running) {
            return;
        }
        if (recentre) {
            recentre = false;
            pose.recentre();
        }
        float[] v = e.values;
        if (pose.sample(v[0], v[1], v[2], v.length > 3 ? v[3] : HostedHeadPose.scalar(v[0], v[1], v[2]), rotation)) {
            sink.pose(HostedHeadPose.fixed(pose.w), HostedHeadPose.fixed(pose.x), HostedHeadPose.fixed(pose.y), HostedHeadPose.fixed(pose.z));
        }
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) {
    }

    @Override
    public void onDisplayAdded(int id) {
    }

    @Override
    public void onDisplayRemoved(int id) {
    }

    @Override
    public void onDisplayChanged(int id) {
        if (id == display.getDisplayId()) {
            rotation = display.getRotation();
        }
    }
}
