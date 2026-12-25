package com.asoft.ios;

/**
 * The apples that fell off the first run's tree, as numbers: discs in a box with a floor and two walls, pulled by the phone's own
 * gravity, in the stage's units (1/1000 of the ring's radius from the picture's middle, y down). They knock into each other, roll,
 * and stand up again when they come to rest, as things that are heavier below do, so their names can be read. A held apple
 * follows the finger and keeps its speed when it is let go. No Android classes: a JVM test covers it.
 */
final class OrchardFall {
    /** The pull of a phone held upright, units per second squared. */
    static final float PULL = 9000f;
    private static final float STEP = 1 / 240f, MOST = 0.05f, BOUNCE = 0.34f, WALL = 0.45f, FAST = 9000f;
    /** A lean below this share of the pull does not start an apple rolling. */
    private static final float STICK = 0.07f;
    /** Slower than this it lies. */
    private static final float SLOW = 26f;

    final float radius;
    final float[] x, y, vx, vy;
    /** The turn of each apple in radians, 0 upright. */
    final float[] turn;
    private final float[] spin, toX, toY;
    /** On the floor or on another apple; on the floor itself, where alone one may lie still: off another it rolls down. */
    private final boolean[] down, ground, low;
    private float half = 1000f, floor = 1000f, left, hit;
    private int held = -1;

    OrchardFall(int apples, float radius) {
        this.radius = radius;
        x = new float[apples];
        y = new float[apples];
        vx = new float[apples];
        vy = new float[apples];
        turn = new float[apples];
        spin = new float[apples];
        toX = new float[apples];
        toY = new float[apples];
        down = new boolean[apples];
        ground = new boolean[apples];
        low = new boolean[apples];
    }

    /** The box: @half its half width, @floor where the ground is. */
    void box(float half, float floor) {
        this.half = Math.max(radius, half);
        this.floor = floor;
    }

    boolean fallen(int i) {
        return down[i];
    }

    /** Apple @i comes off its bough at @x0, @y0 with a push. */
    void drop(int i, float x0, float y0, float push) {
        down[i] = true;
        x[i] = x0;
        y[i] = y0;
        vx[i] = push;
        vy[i] = 0;
        turn[i] = 0;
        spin[i] = push / radius;
    }

    /** Apple @i lies on the ground at once, the @k-th of @of from the left (the system's animations are off). */
    void lay(int i, int k, int of) {
        drop(i, 0, floor - radius, 0);
        float gap = Math.min(2 * half / of, 2.3f * radius);
        x[i] = (k - (of - 1) / 2f) * gap;
        spin[i] = 0;
    }

    void hold(int i, float px, float py) {
        held = i;
        toX[i] = px;
        toY[i] = py;
    }

    void letGo() {
        held = -1;
    }

    /** The hardest knock since the last call, units per second. */
    float knock() {
        float h = hit;
        hit = 0;
        return h;
    }

    /** @seconds go by under the pull @gx, @gy (1 = {@link #PULL}). */
    void step(float seconds, float gx, float gy) {
        left += Math.max(0, Math.min(MOST, seconds));
        while (left >= STEP) {
            left -= STEP;
            for (int i = 0; i < x.length; i++) {
                if (down[i]) {
                    move(i, gx, gy);
                }
            }
            // twice, so that a heap does not sink into itself
            for (int k = 0; k < 2; k++) {
                for (int i = 0; i < x.length; i++) {
                    for (int j = i + 1; j < x.length; j++) {
                        if (down[i] && down[j]) {
                            meet(i, j);
                        }
                    }
                }
                for (int i = 0; i < x.length; i++) {
                    if (down[i]) {
                        walls(i, k == 0);
                    }
                }
            }
        }
    }

    private static float within(float v, float most) {
        return Math.max(-most, Math.min(most, v));
    }

    private void move(int i, float gx, float gy) {
        if (i == held) {
            vx[i] = within((toX[i] - x[i]) * 28f, FAST);
            vy[i] = within((toY[i] - y[i]) * 28f, FAST);
        } else {
            boolean lies = low[i] && Math.abs(gx) < STICK && Math.abs(vx[i]) < SLOW;
            vx[i] = lies ? 0 : vx[i] + gx * PULL * STEP;
            vy[i] += gy * PULL * STEP;
            if (ground[i]) {
                vx[i] -= vx[i] * 1.5f * STEP;
            }
            vx[i] = within(vx[i], FAST);
            vy[i] = within(vy[i], FAST);
        }
        x[i] += vx[i] * STEP;
        y[i] += vy[i] * STEP;
        if (ground[i] && i != held) {
            // fast it rolls, slow its weight stands it up
            float roll = Math.min(1f, Math.abs(vx[i]) / 500f);
            spin[i] += ((vx[i] / radius - spin[i]) * 20f * roll - (float) Math.sin(turn[i]) * 90f * (1f - roll) - spin[i] * 7f * (1f - roll)) * STEP;
        } else {
            spin[i] += (-(float) Math.sin(turn[i]) * 14f - spin[i] * 1.2f) * STEP;
        }
        turn[i] += spin[i] * STEP;
        ground[i] = low[i] = false;
    }

    private void walls(int i, boolean bounce) {
        float side = half - radius, rest = floor - radius;
        if (x[i] < -side || x[i] > side) {
            float s = Math.signum(x[i]);
            x[i] = s * side;
            if (bounce && vx[i] * s > 0) {
                hit = Math.max(hit, Math.abs(vx[i]));
                vx[i] = -vx[i] * WALL;
            }
        }
        if (y[i] >= rest - 0.5f) {
            y[i] = Math.min(y[i], rest);
            ground[i] = low[i] = true;
            if (bounce && vy[i] > 0) {
                hit = Math.max(hit, vy[i]);
                vy[i] = vy[i] < 260f ? 0 : -vy[i] * BOUNCE;
            }
        }
        // thrown up it stays near
        float top = -floor - 2 * radius;
        if (y[i] < top) {
            y[i] = top;
            vy[i] = Math.max(0, vy[i]);
        }
    }

    private void meet(int i, int j) {
        float dx = x[j] - x[i], dy = y[j] - y[i], far = (float) Math.sqrt(dx * dx + dy * dy), in = 2 * radius - far;
        if (in <= 0) {
            return;
        }
        if (far < 0.01f) {
            dx = 1;
            dy = 0;
            far = 1;
        }
        float nx = dx / far, ny = dy / far, share = i == held ? 0f : j == held ? 1f : 0.5f;
        x[i] -= nx * in * share;
        y[i] -= ny * in * share;
        x[j] += nx * in * (1 - share);
        y[j] += ny * in * (1 - share);
        float v = (vx[j] - vx[i]) * nx + (vy[j] - vy[i]) * ny;
        if (v < 0) {
            hit = Math.max(hit, -v);
            float push = -(1 + (v < -300f ? BOUNCE : 0f)) * v;
            vx[i] -= nx * push * share;
            vy[i] -= ny * push * share;
            vx[j] += nx * push * (1 - share);
            vy[j] += ny * push * (1 - share);
        }
        // one that leans on another from above rests too
        ground[ny > 0.5f ? i : j] |= Math.abs(ny) > 0.5f;
    }
}
