package com.asoft.ios;

/**
 * visionOS's walking mode: where the head is, out of ARCore's poses (30 a second, some 50 ms old) and the rotation sensor's samples
 * (100 a second, now). Pure math, no Android class and no ARCore class, so that JVM tests run it (HostedWalkTest). Everything here is
 * called on one thread, the sensor's. Quaternions are (w, x, y, z), lengths metres, times nanoseconds of one clock.
 *
 * THE WORLD. Android's game rotation vector and ARCore each have a world with y up (the sensor's after HostedHeadPose's Q_WORLD), but
 * their headings begin anywhere. An ARCore pose is the device's axes too (Frame.getAndroidSensorPose), so
 *     q_arcore(t) = turn about y by d * q_sensor(t)
 * and d is read from every pose against the sensor's sample of the same moment (they are kept for half a second). The first d is the
 * reference: positions are turned by -d into the sensor's world, so switching the mode on changes nothing in the view.
 *
 * THE ROTATION stays the sensor's, with its own rate and delay. What d changes later is the sensor's drift, seen by the camera:
 * {@link #turn} follows it, slowly (half of what is left a second, at most 10 degrees a second), and HostedHeadPose adds it.
 *
 * THE POSITION. An alpha-beta filter keeps the place and the speed of the last pose, with less trust in a pose while the head stands
 * still, so that the poses' noise does not tremble in the view. {@link #at} is asked with a sensor sample's time
 * and goes on from there with that speed, so that the position and the rotation of one message are of the same moment: in full for
 * 100 ms, then fading, so a camera that stops cannot carry the head away (15 cm at 1 m/s in all). A new pose never makes a step: what
 * the last answer and the new line differ by is taken off within some 30 ms, and at most at 0.6 m/s, so a correction of ARCore's own
 * (it found the room again) is a slow slide. While ARCore does not track, the position stands still and the rotation goes on.
 *
 * RECENTRE. The place of that moment becomes 0 on all three axes: visionOS's floor on this kernel is a fixed 1.6 m below its 0, so
 * the eyes are again at 1.6 m however high the phone is held. The head never comes closer to that floor than 15 cm. Positions are
 * turned with the recentred heading only and not with its pitch: a walk on the floor stays level however the phone is tilted.
 */
final class HostedWalk {
    /** The filter's shares of a new pose for a moving head; one that stands still (well under MOVING m/s) takes half and a fifth of them. */
    private static final double ALPHA = 0.9, BETA = 0.9, MOVING = 0.15;
    /** The filter begins again after a gap this long. */
    private static final double GAP = 0.25;
    /** How far the speed is trusted past the last pose, and the time constant with which it fades then (seconds). */
    static final double AHEAD = 0.10, FADE = 0.05;
    private static final double SETTLE = 0.03, SETTLE_SPEED = 0.6;
    /** The lowest place of the head under its 0: visionOS's floor is at -1.6. */
    static final double LOWEST = -1.45;
    static final double FARTHEST = 99;
    /** Turning slower than this (rad/s) a pose says the heading well; faster, the two clocks' difference shows. */
    private static final double STILL = 0.5;
    private static final double MAX_TURN_SPEED = Math.toRadians(10);
    /** The first heading is taken from any pose once this many came while the phone kept turning. */
    private static final int PATIENCE = 30;
    /** Two worlds that both have y up cannot differ by more than this about a level axis: such a pose is not used for the heading. */
    private static final double MAX_TILT = Math.toRadians(20);
    private static final int KEPT = 64;
    private static final double HALF = Math.sqrt(0.5);

    // the sensor's last samples, in the y-up world, without the display's rotation
    private final long[] times = new long[KEPT];
    private final double[][] turns = new double[KEPT][4];
    private int samples;

    private boolean haveReference;
    private double reference, wanted, turn;
    private int waited;

    private boolean have, lost = true;
    private long poseTime;
    private final double[] place = new double[3], speed = new double[3];

    private boolean answered, recentre = true;
    private long answerTime;
    private final double[] answer = new double[3], left = new double[3], origin = new double[3];
    /** A new ARCore world: its first pose is put where the head is. */
    private boolean joining;
    private final double[] shift = new double[3];

    /** The head's place of the last {@link #at}, in the guest's axes: x right, y up, -z ahead at the last recentre. */
    double x, y, z;

    /** All as at the beginning: the sensor or the camera starts (again). */
    void reset() {
        samples = 0;
        haveReference = false;
        reference = wanted = turn = 0;
        waited = 0;
        have = answered = false;
        lost = recentre = true;
        x = y = z = 0;
        for (int i = 0; i < 3; i++) {
            speed[i] = left[i] = origin[i] = answer[i] = shift[i] = 0;
        }
        joining = false;
    }

    /** ARCore begins again with a world of its own (the camera was started again): the head stays where it is, and goes on from there. */
    void newWorld() {
        haveReference = have = false;
        waited = 0;
        lost = joining = true;
    }

    /** The place of the next {@link #at} is 0. */
    void recentre() {
        recentre = true;
    }

    /** The turn about the vertical (radians) that HostedHeadPose adds to the sensor's heading: its drift, as the camera sees it. */
    double turn() {
        return turn;
    }

    /** ARCore tracks, and the position is its. */
    boolean placed() {
        return have && !lost;
    }

    /** A sample of the rotation sensor (values[0..3]) of the time @t. */
    void sensor(long t, float dx, float dy, float dz, float dw) {
        double n = Math.sqrt((double) dx * dx + (double) dy * dy + (double) dz * dz + (double) dw * dw);
        if (!(n > 1e-6) || Double.isInfinite(n)) {
            return;
        }
        long before = samples == 0 ? t : times[(samples - 1) % KEPT];
        if (samples > 0 && t <= before) {
            return;
        }
        int at = samples++ % KEPT;
        times[at] = t;
        // Q_WORLD * q: Android's z up to y up, as HostedHeadPose does it
        mul(turns[at], HALF, -HALF, 0, 0, dw / n, dx / n, dy / n, dz / n);
        double dt = Math.min(0.1, (t - before) * 1e-9), off = wrap(wanted - turn);
        double step = off * (1 - Math.exp(-0.5 * dt)), most = MAX_TURN_SPEED * dt;
        turn = wrap(turn + Math.max(-most, Math.min(most, step)));
    }

    /** ARCore does not track (now): the position stands still. */
    void lost() {
        lost = true;
    }

    /**
     * A pose of ARCore's while it tracks: the device's axes (Android's sensor axes) in its world, @q as (w, x, y, z), of the camera
     * picture taken at @t. Older than the last one, or no pose at all: not used.
     */
    void camera(long t, double qw, double qx, double qy, double qz, double px, double py, double pz) {
        double n = qw * qw + qx * qx + qy * qy + qz * qz + px + py + pz;
        if (Double.isNaN(n) || Double.isInfinite(n) || have && t <= poseTime) {
            return;
        }
        heading(t, qw, qx, qy, qz);
        if (!haveReference) {
            return;
        }
        // into the sensor's world: turned by -reference about y
        double c = Math.cos(reference), s = Math.sin(reference);
        double[] p = {px * c - pz * s, py, px * s + pz * c};
        for (int i = 0; i < 3; i++) {
            if (joining) {
                shift[i] = answered ? answer[i] - p[i] : 0;
            }
            p[i] += shift[i];
        }
        joining = false;
        double dt = have ? (t - poseTime) * 1e-9 : 0;
        boolean again = !have || lost || dt > GAP;
        double[] off = new double[3];
        for (int i = 0; i < 3; i++) {
            place[i] = again ? p[i] : place[i] + speed[i] * dt;
            speed[i] = again ? 0 : speed[i];
            off[i] = p[i] - place[i];
        }
        if (!again) {
            double moving = Math.min(1, Math.max(length(speed), length(off) / dt / 2) / MOVING);
            double a = ALPHA * (0.5 + 0.5 * moving), b = BETA * (0.2 + 0.8 * moving);
            for (int i = 0; i < 3; i++) {
                place[i] += a * off[i];
                speed[i] += b * off[i] / dt;
            }
        }
        have = true;
        lost = false;
        poseTime = t;
        if (answered) {
            // no step: the difference at the last answer is taken off by and by
            double h = reach((answerTime - poseTime) * 1e-9);
            for (int i = 0; i < 3; i++) {
                left[i] = answer[i] - (place[i] + speed[i] * h);
            }
        }
    }

    /**
     * The place at @t (a sensor sample's time, never before the one of the last call) into x, y, z, with @yaw0 the heading that is
     * straight ahead (HostedHeadPose.straight). Before the first pose it is 0.
     */
    void at(long t, double yaw0) {
        if (!have && !answered) {
            return;
        }
        if (have && (!lost || !answered)) {
            double dt = answered ? Math.max(0, (t - answerTime) * 1e-9) : 0;
            double size = length(left);
            double off = Math.min(size * (1 - Math.exp(-dt / SETTLE)), SETTLE_SPEED * dt), keep = size > 1e-9 ? 1 - off / size : 0;
            double h = reach((t - poseTime) * 1e-9);
            for (int i = 0; i < 3; i++) {
                left[i] *= keep;
                answer[i] = place[i] + speed[i] * h + left[i];
            }
            answered = true;
        }
        answerTime = t;
        if (recentre) {
            recentre = false;
            System.arraycopy(answer, 0, origin, 0, 3);
        }
        double rx = answer[0] - origin[0], ry = answer[1] - origin[1], rz = answer[2] - origin[2];
        double c = Math.cos(yaw0), s = Math.sin(yaw0);
        x = within(rx * c - rz * s, -FARTHEST);
        y = within(ry, LOWEST);
        z = within(rx * s + rz * c, -FARTHEST);
    }

    private static double length(double[] v) {
        return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    }

    private static double within(double v, double least) {
        return Math.max(least, Math.min(FARTHEST, v));
    }

    /** The seconds the speed counts for @h seconds after the pose (a time before it counts as it is). */
    static double reach(double h) {
        return h <= AHEAD ? Math.max(-AHEAD, h) : AHEAD + FADE * (1 - Math.exp(-(h - AHEAD) / FADE));
    }

    /** What a pose says about the heading between the two worlds. */
    private void heading(long t, double qw, double qx, double qy, double qz) {
        int newest = samples - 1, oldest = Math.max(0, samples - KEPT);
        int i = newest;
        while (i > oldest && times[i % KEPT] > t) {
            i--;
        }
        if (newest < oldest || times[i % KEPT] > t || i == newest && t - times[i % KEPT] > 30_000_000L) {
            return;             // no sample of that moment
        }
        double[] a = turns[i % KEPT], b = turns[Math.min(newest, i + 1) % KEPT];
        double span = (times[Math.min(newest, i + 1) % KEPT] - times[i % KEPT]) * 1e-9, f = span > 0 ? (t - times[i % KEPT]) * 1e-9 / span : 0;
        double dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3], sign = dot < 0 ? -1 : 1;
        double[] s = new double[4], d = new double[4];
        for (int k = 0; k < 4; k++) {
            s[k] = a[k] * (1 - f) + sign * b[k] * f;
        }
        double fast = span > 0 ? 2 * Math.acos(Math.min(1, Math.abs(dot))) / span : 0;
        // d = q_arcore * conjugate(q_sensor), its turn about y and what is left
        mul(d, qw, qx, qy, qz, s[0], -s[1], -s[2], -s[3]);
        double len = Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2] + d[3] * d[3]), upright = Math.sqrt(d[0] * d[0] + d[2] * d[2]);
        waited++;
        if (!(len > 1e-6) || 2 * Math.acos(Math.min(1, upright / len)) > MAX_TILT) {
            return;
        }
        double yaw = wrap(2 * Math.atan2(d[2], d[0]));
        if (!haveReference) {
            if (fast < STILL || waited >= PATIENCE) {
                haveReference = true;
                reference = wrap(yaw - wanted);      // (wanted is 0 but in a later world)
            }
            return;
        }
        double slow = fast / STILL;
        wanted = wrap(wanted + 0.1 / (1 + slow * slow) * wrap(yaw - reference - wanted));
    }

    private static double wrap(double a) {
        return a - 2 * Math.PI * Math.rint(a / (2 * Math.PI));
    }

    /** a * b into @out. */
    private static void mul(double[] out, double pw, double px, double py, double pz, double qw, double qx, double qy, double qz) {
        out[0] = pw * qw - px * qx - py * qy - pz * qz;
        out[1] = pw * qx + px * qw + py * qz - pz * qy;
        out[2] = pw * qy - px * qz + py * qw + pz * qx;
        out[3] = pw * qz + px * qy - py * qx + pz * qw;
    }

    /**
     * A camera's or sensor's time stamp on the clock of @boot (SystemClock.elapsedRealtimeNanos): phones stamp with that clock or with
     * @mono (System.nanoTime), which stands still in sleep. It is the one of the two on which the stamp is at most a second old; when
     * it is neither, @age nanoseconds ago.
     */
    static long onBootClock(long stamp, long boot, long mono, long age) {
        if (boot - stamp >= -2_000_000L && boot - stamp < 1_000_000_000L) {
            return stamp;
        }
        if (mono - stamp >= -2_000_000L && mono - stamp < 1_000_000_000L) {
            return stamp + (boot - mono);
        }
        return boot - age;
    }

    /**
     * The camera configuration for the pose alone: each of @sizes is {CPU picture's width, height, GPU picture's width, height}. The
     * smallest CPU picture (the one ARCore tracks with), then the smallest GPU picture at least @minHeight high, or the largest when
     * none is. -1: there is none.
     */
    static int smallestCamera(int[][] sizes, int minHeight) {
        int best = -1;
        for (int i = 0; i < sizes.length; i++) {
            if (best < 0 || better(sizes[i], sizes[best], minHeight)) {
                best = i;
            }
        }
        return best;
    }

    private static boolean better(int[] a, int[] b, int minHeight) {
        boolean ea = Math.min(a[2], a[3]) >= minHeight, eb = Math.min(b[2], b[3]) >= minHeight;
        if (ea != eb) {
            return ea;
        }
        long ga = (long) a[2] * a[3], gb = (long) b[2] * b[3], ca = (long) a[0] * a[1], cb = (long) b[0] * b[1];
        if (!ea && ga != gb) {
            return ga > gb;
        }
        return ca != cb ? ca < cb : ga < gb;
    }
}
