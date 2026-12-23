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
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;

/**
 * The phone's rotation sensor as visionOS's head (HostedHeadPose does the math): the game rotation vector (no compass), else the
 * rotation vector, at 100 Hz on its own thread. HostedScreenActivity says when it runs: only while its screen is resumed, not the
 * small window, and head tracking is on. Every time it starts to run, the first sample is straight ahead (HostedHeadPose.recentre):
 * the phone may be held otherwise than before, and the game rotation vector's heading need not be the one it had.
 *
 * It is also who joins the walking mode's two sources (setWalking): ARCore's poses come from HostedWalkTracker to this thread, and
 * every sensor sample goes out as one message with the position of the same moment (HostedWalk). Seated, no camera is opened, no
 * ARCore class is touched, and the messages are those without a position.
 * The public methods are the UI thread's.
 *
 * RECENTRE has one meaning, whoever asks ({@link #recentre}): the way the phone looks now is straight ahead (heading and pitch;
 * the horizon stays level), and where the head is now is the position 0, the eyes at visionOS's 1.6 m again (without Walking the
 * position is always 0). Its askers: the bar's head button, the goggles' first press, and every start of the sensor (the screen
 * comes back, or head tracking is turned on). ARCore starting its camera again is not one: the head stays where it is. visionOS's
 * own recentre (the Digital Crown held) is another thing: it moves the windows to the head and leaves the head.
 */
final class HostedHeadSensor implements SensorEventListener, DisplayManager.DisplayListener {
    private static final String TAG = "hosted";
    private static final int PERIOD_US = 10_000;

    /** Where a pose goes, in 16.16 fixed point (HostedInputLink.postPose); never blocks. */
    interface Sink {
        void pose(int w, int x, int y, int z);

        /** The same with the head's position in 1/65536 metre: x right, y up, -z ahead (HostedInputLink.postPose). */
        default void pose(int w, int x, int y, int z, int px, int py, int pz) {
            pose(w, x, y, z);
        }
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
    private final HostedWalk walk = new HostedWalk();
    private boolean placing;          // the walking mode's camera is wanted: positions go out
    // the UI thread's
    private final Context context;
    private HostedWalkTracker tracker;
    private boolean walking, walkFailed;
    private int walkPicture;
    private Runnable whenWalkFails;
    private volatile boolean running, recentre;
    private volatile int rotation;
    /** A controller's turn of the view (HostedHeadPose.look, lookPitch); any thread. */
    private volatile double look, lookPitch;
    /** Where a controller walked the head to, {x, z} in metres (PadWalk); any thread. */
    private volatile double[] walked = {0, 0};
    /** The last pose {w, x, y, z} and when it came (System.nanoTime); null while there is none. */
    private volatile Pose newestPose;

    private static final class Pose {
        final double[] turn;
        final long at;

        Pose(double[] turn, long at) {
            this.turn = turn;
            this.at = at;
        }
    }

    /** Older than this, a pose says nothing of the head now. */
    private static final long SILENT_NS = 200_000_000L;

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
        context = c;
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
            newestPose = null;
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
        updateWalk();
        Log.i(TAG, "head: tracking " + (run ? "runs (" + sensor.getName() + ")" : "stopped"));
    }

    /** The head's pose now {w, x, y, z} (HostedHeadPose), for the goggles' drag; null when the sensor does not run or is silent. */
    double[] pose() {
        Pose p = newestPose;
        return running && p != null && System.nanoTime() - p.at < SILENT_NS ? p.turn : null;
    }

    /** The walking mode: the camera is open while this and the sensor run. The setting and the permission are the caller's to ask. */
    void setWalking(boolean on) {
        walking = on;
        updateWalk();
    }

    /** The camera's picture while the walking mode runs; null when it is off, or ARCore gave up (and closed the camera). */
    HostedWalkCamera walkCamera() {
        return walkFailed ? null : tracker;
    }

    /** ARCore gave up in this run of the walking mode. */
    boolean walkFailed() {
        return walkFailed;
    }

    /** The least height of the GPU picture the Room will ask ARCore for, 0: none is; before {@link #setWalking}. */
    void setWalkPicture(int minTextureHeight) {
        walkPicture = minTextureHeight;
    }

    /** @r runs on the UI thread when ARCore gave up while the mode runs: the camera is free then. */
    void onWalkFails(Runnable r) {
        whenWalkFails = r;
    }

    private void updateWalk() {
        if (walking && running) {
            if (tracker == null) {
                handler.post(() -> {
                    walk.reset();
                    pose.turn = 0;
                    placing = true;
                });
                Walked walked = new Walked();
                tracker = new HostedWalkTracker(context, display, walked);
                walked.its = tracker;
                walkFailed = false;
                tracker.wantPicture(walkPicture);
                tracker.start();
            }
        } else if (tracker != null) {
            tracker.release();
            tracker = null;
            handler.post(() -> placing = false);
        }
    }

    /** The tracker's answers, taken to the sensor's thread. */
    private final class Walked implements HostedWalkTracker.Listener {
        /** The UI thread's. */
        private HostedWalkTracker its;

        private boolean of(HostedWalkTracker.Listener l) {
            return l == latest;
        }

        Walked() {
            handler.post(() -> latest = this);
        }

        @Override
        public void began() {
            handler.post(() -> {
                if (of(this)) {
                    walk.newWorld();
                }
            });
        }

        @Override
        public void pose(long bootNs, float[] q, float[] p) {
            handler.post(() -> {
                if (of(this)) {
                    walk.camera(bootNs, q[3], q[0], q[1], q[2], p[0], p[1], p[2]);
                }
            });
        }

        @Override
        public void lost() {
            handler.post(() -> {
                if (of(this)) {
                    walk.lost();
                }
            });
        }

        @Override
        public void failed() {
            new Handler(Looper.getMainLooper()).post(() -> {
                if (its != null && its == tracker) {
                    walkFailed = true;
                    if (whenWalkFails != null) {
                        whenWalkFails.run();
                    }
                }
            });
            handler.post(() -> {
                if (of(this)) {
                    placing = false;
                }
            });
        }
    }

    /** Whose poses count: a tracker that is closing may still have some in the queue. The sensor thread's. */
    private Walked latest;

    /** Counts sendStill's poses. */
    private volatile int still;

    /** The next sample is straight ahead, and here is the position 0. */
    void recentre() {
        recentre = true;
    }

    /**
     * One still pose after tracking was turned off: straight ahead, or where a controller's turn (@yaw, @pitch: PadTurn) left the
     * view. On the sensor's thread, so no sample comes after it.
     */
    void sendStill(double yaw, double pitch, double wx, double wz) {
        double[] q = PadTurn.quaternion(yaw, pitch);
        final int px = HostedHeadPose.fixed(wx), pz = HostedHeadPose.fixed(wz);
        final int turn = ++still;
        // Said again twice: on the S25 (2026-12-23) one alone was lost and the room stayed tilted as the phone last was. A newer still pose
        // or a sensor that runs again ends the older one's.
        for (long after : new long[] {0, 150, 500}) {
            handler.postDelayed(() -> {
                if (turn == still && !running) {
                    send(HostedHeadPose.fixed(q[0]), HostedHeadPose.fixed(q[1]), HostedHeadPose.fixed(q[2]), HostedHeadPose.fixed(q[3]), px, pz);
                }
            }, after);
        }
    }

    /** The controller's turn of the view, added to every sample from now on; 0 with Walking. */
    void look(double yaw, double pitch) {
        look = yaw;
        lookPitch = pitch;
    }

    /** Where the controller walked the head to, sent with every sample from now on. */
    void walked(double x, double z) {
        walked = new double[] {x, z};
    }

    /** A pose at where the controller walked to (@px, @pz, 1/65536 m); at 0 one without a position, which means 0. */
    private void send(int w, int x, int y, int z, int px, int pz) {
        if (px != 0 || pz != 0) {
            sink.pose(w, x, y, z, px, 0, pz);
        } else {
            sink.pose(w, x, y, z);
        }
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
            walk.recentre();
        }
        float[] v = e.values;
        float scalar = v.length > 3 ? v[3] : HostedHeadPose.scalar(v[0], v[1], v[2]);
        long t = 0;
        if (placing) {
            t = HostedWalk.onBootClock(e.timestamp, SystemClock.elapsedRealtimeNanos(), System.nanoTime(), 0);
            walk.sensor(t, v[0], v[1], v[2], scalar);
            pose.turn = walk.turn();
        }
        pose.look = placing ? 0 : look;
        pose.lookPitch = placing ? 0 : lookPitch;
        if (!pose.sample(v[0], v[1], v[2], scalar, rotation)) {
            return;
        }
        newestPose = new Pose(new double[] {pose.w, pose.x, pose.y, pose.z}, System.nanoTime());
        int w = HostedHeadPose.fixed(pose.w), x = HostedHeadPose.fixed(pose.x), y = HostedHeadPose.fixed(pose.y), z = HostedHeadPose.fixed(pose.z);
        double[] by = walked;       // with Walking on this is on its way back to nothing
        if (placing) {
            walk.at(t, pose.straight());
            sink.pose(w, x, y, z, HostedHeadPose.fixed(walk.x + by[0]), HostedHeadPose.fixed(walk.y), HostedHeadPose.fixed(walk.z + by[1]));
        } else {
            send(w, x, y, z, HostedHeadPose.fixed(by[0]), HostedHeadPose.fixed(by[1]));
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
