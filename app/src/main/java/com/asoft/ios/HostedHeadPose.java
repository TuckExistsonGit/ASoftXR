package com.asoft.ios;

/**
 * visionOS's head pose out of the phone's rotation sensor: pure math, no Android class, so that JVM tests run it
 * (HostedHeadPoseTest). Quaternions are (w, x, y, z).
 *
 * In: Android's TYPE_GAME_ROTATION_VECTOR (or TYPE_ROTATION_VECTOR) quaternion, which turns device coordinates (x right and y up
 * of the natural screen, z out of it) into Android's world (z up), and the display's rotation (Surface.ROTATION_*, 0 to 3).
 * Out ({@link #w} .. {@link #z}): the quaternion that turns head coordinates into the guest's world, both right-handed, x right,
 * y up, the head looking along -z.
 *
 *   raw = Q_WORLD * q_device * Q_DISPLAY
 *
 * Q_WORLD takes Android's z-up world to a y-up one ((x, y, z) to (x, z, -y): -90 degrees about x). Q_DISPLAY turns the display's
 * axes into the device's, about z: 0, -90, 180, +90 degrees for ROTATION_0, 90, 180, 270. For ROTATION_90,
 * SensorManager.remapCoordinateSystem's documented pair (AXIS_Y, AXIS_MINUS_X) says where the DEVICE's axes go: device x becomes
 * the new y and device y the new -x, so the display's right is the device's -y and its up the device's +x. The screen looks at
 * the user (+z), so the back of the phone looks along -z, as the head does.
 *
 * Recentre keeps the heading and the pitch (within +-60 degrees) of that moment, the yaw and the pitch of the order Y, X, Z, and
 * takes them out of every later sample: yaw-pitch-roll (y - y0, p - p0, r). The roll is always the real one, so the horizon stays
 * level, and a turn of the body is a yaw about the vertical however the phone is tilted. This is done without splitting a sample
 * into three angles (which jumps when the phone looks straight up or down): the pitch is taken out by a turn of -p0 about the
 * horizontal axis to the right of the current heading, then the heading by a turn of -y0 about the vertical. Only the heading is
 * estimated: the horizontal part of the forward vector, and near the vertical, where that says nothing, the heading before it
 * (with none before it: the way the top or the bottom of the picture points).
 *
 * The walking mode (HostedWalk) corrects the sensor's heading with {@link #turn}, and turns its positions with {@link #straight}.
 */
final class HostedHeadPose {
    /** The most pitch a recentre takes out: a phone held flatter than this leaves the rest in the view. */
    static final double MAX_PITCH = Math.toRadians(60);
    /** The forward vector's horizontal length from which it alone is the heading, and under which it is not used. */
    private static final double LEVEL = 0.35, VERTICAL = 0.10;
    private static final double HALF = Math.sqrt(0.5);

    /** The pose of the last {@link #sample} that returned true. */
    double w = 1, x, y, z;

    /** Added to the sensor's heading before anything else (radians about the vertical); 0 without the walking mode. */
    double turn;

    /** The view turned by a controller (PadTurn): radians to the left about the vertical, on top of the recentred pose; 0 without. */
    double look;

    /** The view tilted by a controller: radians up about the heading's right, on top of the recentred pose; 0 without. */
    double lookPitch;

    private boolean recentre = true, haveHeading, havePose;
    private double headingX, headingZ, yaw0, pitch0;
    private double aw, ax, ay, az;

    /** The next sample's heading and pitch become straight ahead (the first sample's do by themselves). */
    void recentre() {
        recentre = true;
    }

    /** The heading (radians to the left, in the sensor's world with {@link #turn} in it) that is straight ahead. */
    double straight() {
        return yaw0;
    }

    /** The scalar part of a rotation vector that came without it (values[3] is missing on some sensors). */
    static float scalar(float x, float y, float z) {
        return (float) Math.sqrt(Math.max(0, 1.0 - (double) x * x - (double) y * y - (double) z * z));
    }

    /**
     * One sensor sample (@dx, @dy, @dz, @dw: values[0..3]) with the display rotated @rotation (0 to 3). False when it is no
     * rotation (not a number, or zero): the pose is then the one before.
     */
    boolean sample(float dx, float dy, float dz, float dw, int rotation) {
        double n = Math.sqrt((double) dx * dx + (double) dy * dy + (double) dz * dz + (double) dw * dw);
        if (!(n > 1e-6) || Double.isInfinite(n)) {
            return false;
        }
        // Q_WORLD * q_device * Q_DISPLAY
        mul(HALF, -HALF, 0, 0, dw / n, dx / n, dy / n, dz / n);
        switch (rotation & 3) {
            case 1:
                mul(aw, ax, ay, az, HALF, 0, 0, -HALF);
                break;
            case 2:
                mul(aw, ax, ay, az, 0, 0, 0, 1);
                break;
            case 3:
                mul(aw, ax, ay, az, HALF, 0, 0, HALF);
                break;
            default:
                break;
        }
        if (turn != 0) {
            mul(Math.cos(turn / 2), 0, Math.sin(turn / 2), 0, aw, ax, ay, az);
        }
        double qw = aw, qx = ax, qy = ay, qz = az;
        // forward = q (0, 0, -1) q*
        double fx = -2 * (qx * qz + qw * qy), fy = -2 * (qy * qz - qw * qx), fz = -(1 - 2 * (qx * qx + qy * qy));
        if (recentre) {
            haveHeading = false;
        }
        heading(qw, qx, qy, qz, fx, fy, fz);
        double yaw = Math.atan2(-headingX, -headingZ);
        if (recentre) {
            recentre = false;
            yaw0 = yaw;
            pitch0 = Math.max(-MAX_PITCH, Math.min(MAX_PITCH, Math.asin(Math.max(-1, Math.min(1, fy)))));
        }
        // the pitch out, about the axis to the heading's right (-headingZ, 0, headingX), then the heading, about y
        double tilt = lookPitch - pitch0;
        double s = Math.sin(tilt / 2);
        mul(Math.cos(tilt / 2), -headingZ * s, 0, headingX * s, qw, qx, qy, qz);
        mul(Math.cos(-yaw0 / 2), 0, Math.sin(-yaw0 / 2), 0, aw, ax, ay, az);
        if (look != 0) {
            mul(Math.cos(look / 2), 0, Math.sin(look / 2), 0, aw, ax, ay, az);
        }
        double len = Math.sqrt(aw * aw + ax * ax + ay * ay + az * az);
        // q and -q are the same turn: the one nearer the pose before (the first: w not negative)
        double near = havePose ? aw * w + ax * x + ay * y + az * z : aw;
        double k = (near < 0 ? -1 : 1) / len;
        w = aw * k;
        x = ax * k;
        y = ay * k;
        z = az * k;
        havePose = true;
        return true;
    }

    /** Keeps headingX, headingZ (a unit vector in the horizontal plane) up to date with a sample. */
    private void heading(double qw, double qx, double qy, double qz, double fx, double fy, double fz) {
        double level = Math.sqrt(fx * fx + fz * fz);
        double rx = headingX, rz = headingZ;
        if (!haveHeading) {
            // up = q (0, 1, 0) q*: looking down, the top of the picture points ahead; looking up, it points back
            double sign = fy > 0 ? -1 : 1;
            rx = sign * 2 * (qx * qy - qw * qz);
            rz = sign * 2 * (qy * qz + qw * qx);
            double l = Math.sqrt(rx * rx + rz * rz);
            if (l > 1e-6) {
                rx /= l;
                rz /= l;
            } else {
                rx = 0;
                rz = -1;
            }
        }
        double t = Math.max(0, Math.min(1, (level - VERTICAL) / (LEVEL - VERTICAL)));
        if (t > 0) {
            double ux = fx / level, uz = fz / level;
            // past the vertical the forward vector points behind the head: the heading does not jump round with it
            if (haveHeading && ux * rx + uz * rz < -0.5) {
                ux = -ux;
                uz = -uz;
            }
            double bx = t * ux + (1 - t) * rx, bz = t * uz + (1 - t) * rz;
            double l = Math.sqrt(bx * bx + bz * bz);
            rx = l > 1e-6 ? bx / l : ux;
            rz = l > 1e-6 ? bz / l : uz;
        }
        headingX = rx;
        headingZ = rz;
        haveHeading = true;
    }

    /** a * b into (aw, ax, ay, az). */
    private void mul(double pw, double px, double py, double pz, double qw, double qx, double qy, double qz) {
        aw = pw * qw - px * qx - py * qy - pz * qz;
        ax = pw * qx + px * qw + py * qz - pz * qy;
        ay = pw * qy - px * qz + py * qw + pz * qx;
        az = pw * qz + px * qy - py * qx + pz * qw;
    }

    /** 16.16 fixed point, to the nearest. */
    static int fixed(double v) {
        return (int) Math.round(v * 65536.0);
    }
}
