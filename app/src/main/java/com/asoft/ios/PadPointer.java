package com.asoft.ios;

/**
 * The pointer a controller moves over visionOS's picture: a place, {u across, v down} from 0 to 1, and how a stick moves it.
 * Time decides the way it goes, not how often it is asked. No Android in here (PadPointerTest).
 */
final class PadPointer {
    /** A stick this close to the middle is at rest (radial). */
    static final double DEAD = 0.18;
    /** Full deflection, picture widths a second: slow, normal, fast. */
    static final double[] SPEEDS = {0.35, 0.55, 0.85};
    /** A step of time longer than this is a stall, not a movement. */
    static final double MAX_STEP_S = 0.1;

    double u = 0.5, v = 0.5;
    /** The picture's width over its height: a stick is as fast down as across. */
    double aspect = 16.0 / 9;
    private int speed = 1;

    void speed(int index) {
        speed = Math.max(0, Math.min(SPEEDS.length - 1, index));
    }

    /** The share of full speed at a deflection of @m (0 to 1): nothing in the dead zone, soft near it, all of it at the rim. */
    static double curve(double m) {
        double t = Math.max(0, Math.min(1, (m - DEAD) / (1 - DEAD)));
        return 0.3 * t + 0.7 * t * t * t;
    }

    /**
     * The stick at (@x right, @y down) for @dt seconds. The result is how far across the pointer would have gone past the
     * picture's left (negative) or right edge: a controller without a second stick turns the view with it.
     */
    double stick(double x, double y, double dt) {
        double m = Math.hypot(x, y);
        double s = curve(Math.min(1, m));
        if (s <= 0 || !(dt > 0)) {
            return 0;
        }
        double way = s * SPEEDS[speed] * Math.min(dt, MAX_STEP_S) / m;
        return move(x * way, y * way * aspect);
    }

    /** Moves by (@du, @dv), kept on the picture; the result as {@link #stick}. */
    double move(double du, double dv) {
        double to = u + du;
        double over = to < 0 ? to : to > 1 ? to - 1 : 0;
        u = clamp(to);
        v = clamp(v + dv);
        return over;
    }

    void at(double x, double y) {
        u = clamp(x);
        v = clamp(y);
    }

    void middle() {
        u = 0.5;
        v = 0.5;
    }

    private static double clamp(double a) {
        return a > 0 ? Math.min(1, a) : 0;
    }
}
