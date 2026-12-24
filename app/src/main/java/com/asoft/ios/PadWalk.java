package com.asoft.ios;

/**
 * Walking with a controller: how far the head has walked from where it started, in metres over the floor (x right, -z ahead, as
 * the head pose's position). Time decides the way, in steps of a millisecond, so the frame rate does not. It starts and stops
 * softly and ends {@link #MARGIN} short of the room's walls, along which it slides: nothing in visionOS stops a head at them.
 * The furniture is not looked at. No Android in here (PadWalkTest).
 */
final class PadWalk {
    /** Metres a second. */
    static final double SPEED = 1.2, FAST = 2.4;
    /** How fast the speed changes, metres a second each second: full speed after a quarter of a second. */
    static final double ACCEL = SPEED / 0.25;
    /** How near a wall the head comes, metres. */
    static final double MARGIN = 0.3;
    /**
     * The floor's outline of visionOS's default synthetic room, the living room (by day and by night the same), {x, z} in
     * metres from where the head starts: read from the walls of LivingRoomDay's USDC scene at 20, 100 and 160 cm height. The
     * head starts at its origin looking -z: the television's wall 5.4 m ahead, the wall behind 0.66 m. The app does not choose
     * the room and cannot read which one is on, so this outline holds for all. It also holds with an immersive environment.
     */
    static final double[][] ROOM = {
            {-2.14, -5.42}, {2.12, -5.42}, {2.12, -0.63}, {0.86, -0.63}, {0.79, -0.56}, {0.79, 0.66}, {-2.13, 0.66},
            {-2.13, 0.11}, {-2.23, 0.04}, {-2.23, -0.75}, {-2.14, -0.82}};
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
            keepInRoom();
        }
        return x != was || z != wasZ;
    }

    /**
     * Pushes the head out to MARGIN from every wall it came nearer to, and stops what goes on into that wall, so that along it
     * one slides. A step is a few millimetres, so the head never gets through one. Twice, for a corner of two walls.
     */
    private void keepInRoom() {
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < ROOM.length; i++) {
                double[] a = ROOM[i], b = ROOM[(i + 1) % ROOM.length];
                double ex = b[0] - a[0], ez = b[1] - a[1];
                double t = Math.max(0, Math.min(1, ((x - a[0]) * ex + (z - a[1]) * ez) / (ex * ex + ez * ez)));
                double cx = a[0] + t * ex, cz = a[1] + t * ez;
                double d = Math.hypot(x - cx, z - cz);
                if (d >= MARGIN || d < 1e-9) {
                    continue;
                }
                double nx = (x - cx) / d, nz = (z - cz) / d;
                x = cx + nx * MARGIN;
                z = cz + nz * MARGIN;
                double into = vx * nx + vz * nz;
                if (into < 0) {
                    vx -= into * nx;
                    vz -= into * nz;
                }
            }
        }
    }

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
