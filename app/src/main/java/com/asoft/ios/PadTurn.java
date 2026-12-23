package com.asoft.ios;

/**
 * The view turned by a controller: a yaw (radians to the left, as HostedHeadPose counts headings) and, where no sensor moves
 * the head, a pitch (up). With head tracking the yaw is added to the sensor's pose as a term of its own (HostedHeadPose.look);
 * without it {@link #quaternion} is the whole pose. Walking never turns: ARCore and the sensor own the heading then.
 * No Android in here (PadTurnTest).
 */
final class PadTurn {
    static final double SMOOTH_RAD_S = Math.toRadians(90), TILT_RAD_S = Math.toRadians(60), MAX_PITCH = Math.toRadians(60),
            STEP = Math.toRadians(30);
    /** A stick past this turns one step, and has to come back under {@link #REARM} for the next. */
    static final double STEP_AT = 0.7, REARM = 0.35;
    /** A view's width in radians (visionOS's 90 degrees), and how far past the edge the pointer is pushed for one step. */
    static final double FOV = Math.PI / 2, EDGE_STEP = 0.25;

    double yaw, pitch;
    /** The controller's own: the look speed times the normal, the dead zone and the curve (PadMapping). */
    double speed = 1, dead = PadPointer.DEAD, curve = 0.7;

    private double share(double m) {
        double t = Math.max(0, Math.min(1, (m - dead) / (1 - dead)));
        return (1 - curve) * t + curve * t * t * t;
    }
    boolean steps;
    private boolean armed = true;
    private double pushed;

    /** The stick across (@x, right positive) for @dt seconds. True when the yaw changed. */
    boolean stick(double x, double dt) {
        double m = Math.abs(x);
        if (steps) {
            if (m < REARM) {
                armed = true;
                return false;
            }
            if (!armed || m < STEP_AT) {
                return false;
            }
            armed = false;
            yaw = wrap(yaw - Math.signum(x) * STEP);
            return true;
        }
        double s = share(m) * speed;
        if (s <= 0 || !(dt > 0)) {
            return false;
        }
        yaw = wrap(yaw - Math.signum(x) * s * SMOOTH_RAD_S * Math.min(dt, PadPointer.MAX_STEP_S));
        return true;
    }

    /** The pointer pushed @over picture widths past an edge (PadPointer.move). True when the yaw changed. */
    boolean push(double over) {
        if (over == 0) {
            return false;
        }
        if (!steps) {
            yaw = wrap(yaw - over * FOV);
            return true;
        }
        pushed = Math.signum(pushed) == Math.signum(over) ? pushed + over : over;
        if (Math.abs(pushed) < EDGE_STEP) {
            return false;
        }
        yaw = wrap(yaw - Math.signum(pushed) * STEP);
        pushed = 0;
        return true;
    }

    /** The stick down (@y positive) for @dt seconds: up on the stick looks up. True when the pitch changed. */
    boolean tilt(double y, double dt) {
        double s = share(Math.abs(y)) * speed;
        if (s <= 0 || !(dt > 0)) {
            return false;
        }
        double to = Math.max(-MAX_PITCH, Math.min(MAX_PITCH, pitch - Math.signum(y) * s * TILT_RAD_S * Math.min(dt, PadPointer.MAX_STEP_S)));
        boolean changed = to != pitch;
        pitch = to;
        return changed;
    }

    /** Straight ahead again. True when something changed. */
    boolean reset() {
        boolean changed = yaw != 0 || pitch != 0;
        yaw = pitch = pushed = 0;
        armed = true;
        return changed;
    }

    private static double wrap(double a) {
        return Math.IEEEremainder(a, 2 * Math.PI);
    }

    /** {w, x, y, z}: the yaw about the vertical, then the pitch about the head's right. */
    static double[] quaternion(double yaw, double pitch) {
        double cy = Math.cos(yaw / 2), sy = Math.sin(yaw / 2), cp = Math.cos(pitch / 2), sp = Math.sin(pitch / 2);
        return new double[] {cy * cp, cy * sp, sy * cp, -sy * sp};
    }
}
