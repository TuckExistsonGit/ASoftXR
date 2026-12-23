package com.asoft.ios;

/**
 * Walking with a controller: how far the head has walked from where it started, in metres over the floor (x right, -z ahead, as
 * the head pose's position). Time decides the way, in steps of a millisecond, so the frame rate does not. It starts and stops
 * softly and ends {@link #LIMIT} from the start: nothing in visionOS stops a head at the room's walls. No Android in here
 * (PadWalkTest).
 */
final class PadWalk {
    /** Metres a second. */
    static final double SPEED = 1.2, FAST = 2.4;
    /** How fast the speed changes, metres a second each second: full speed after a quarter of a second. */
    static final double ACCEL = SPEED / 0.25;
    /** The radius walked at most. The synthetic rooms' sizes are not read: one number for all six. */
    static final double LIMIT = 3.0;
    /** With ARCore's Walking on, the walked way goes back to nothing this fast, metres a second. */
    static final double FADE = 1.5;

    double x, z;
    private double vx, vz;

    /**
     * @dt seconds with the stick at (@right, @ahead), each -1 to 1, looking along (@fx, @fz) on the floor. True when the place
     * changed.
     */
    boolean step(double right, double ahead, boolean fast, double fx, double fz, double dt) {
        double flat = Math.hypot(fx, fz);
        if (flat < 1e-6) {
            fx = 0;
            fz = -1;
            flat = 1;
        }
        fx /= flat;
        fz /= flat;
        double m = Math.hypot(right, ahead);
        if (m > 1) {
            right /= m;
            ahead /= m;
        }
        double speed = fast ? FAST : SPEED;
        // right of (fx, fz) on the floor is (-fz, fx)
        double wantX = (-fz * right + fx * ahead) * speed, wantZ = (fx * right + fz * ahead) * speed;
        double was = x, wasZ = z;
        for (double left = Math.max(0, Math.min(dt, PadPointer.MAX_STEP_S)); left > 1e-9; left -= 0.001) {
            double h = Math.min(left, 0.001);
            double dx = wantX - vx, dz = wantZ - vz, d = Math.hypot(dx, dz), k = d > ACCEL * h ? ACCEL * h / d : 1;
            vx += dx * k;
            vz += dz * k;
            x += vx * h;
            z += vz * h;
            double r = Math.hypot(x, z);
            if (r > LIMIT) {
                x *= LIMIT / r;
                z *= LIMIT / r;
                double out = (vx * x + vz * z) / LIMIT;
                if (out > 0) {              // what pushes outwards stops; along the edge one slides
                    vx -= out * x / LIMIT;
                    vz -= out * z / LIMIT;
                }
            }
        }
        return x != was || z != wasZ;
    }

    /** ARCore walks: the controller's way goes back to nothing over @dt seconds. True when the place changed. */
    boolean fade(double dt) {
        vx = vz = 0;
        double r = Math.hypot(x, z);
        if (r == 0 || !(dt > 0)) {
            return false;
        }
        double to = Math.max(0, r - FADE * Math.min(dt, PadPointer.MAX_STEP_S));
        x *= to / r;
        z *= to / r;
        return true;
    }

    /** Still going, after the stick is back. */
    boolean moving() {
        return vx != 0 || vz != 0;
    }

    boolean away() {
        return x != 0 || z != 0;
    }

    /** Back where it started. True when something changed. */
    boolean reset() {
        boolean changed = away();
        x = z = vx = vz = 0;
        return changed;
    }

    /**
     * The way ahead on the floor, {x, z}, of a head pose {w, x, y, z}: where the head looks, and near straight up or down what
     * its right side says.
     */
    static double[] ahead(double[] q) {
        double w = q[0], x = q[1], y = q[2], z = q[3];
        double fx = -2 * (x * z + w * y), fz = -(1 - 2 * (x * x + y * y));
        if (Math.hypot(fx, fz) < 0.3) {
            double rx = 1 - 2 * (y * y + z * z), rz = 2 * (x * z - w * y);
            fx = rz;
            fz = -rx;
        }
        return new double[] {fx, fz};
    }
}
