package com.asoft.ios;

/**
 * The hinge's angle as it moves: a finger's or the phone's own hinge is followed at a hand's speed, a tap on a stop plays a sweep
 * that starts and ends slowly. It moves in small steps, at most RATE a second and MAX_STEP degrees each, whatever is asked of it:
 * iOS draws by the angle, and a jump from flat to closed leaves it on the inner screen. Pure; the caller gives the clock.
 */
final class DuoAngle {
    static final float CLOSED = 0f, BOOK = 110f, OPEN = 180f;
    /** Where it likes to stay: closed, half open like a book, flat. */
    static final float[] STOPS = {CLOSED, BOOK, OPEN};
    /** Steps a second (the contract's most), and the longest step in degrees. */
    static final int RATE = 60;
    static final float MAX_STEP = 4f;
    /** A finger this near a stop holds it (degrees). */
    static final float HOLD = 4f;
    private static final double STEP_MS = 1000.0 / RATE;
    /** A sweep's length: this many ms a degree, at least SWEEP_MIN_MS (180 degrees: 1.2 s, 3.9 degrees at its fastest step). */
    private static final float SWEEP_MS = 6.5f, SWEEP_MIN_MS = 260f;

    private float at, target, from;
    private boolean sweeping;
    private double played, length;
    private long last = Long.MIN_VALUE;

    DuoAngle(float start) {
        at = target = clamp(start);
    }

    static float clamp(float a) {
        return a >= CLOSED ? Math.min(OPEN, a) : CLOSED;   // (NaN: closed)
    }

    /** The stop @a is held by, as an index into STOPS; -1 between them. */
    static int stop(float a) {
        for (int i = 0; i < STOPS.length; i++) {
            if (Math.abs(a - STOPS[i]) <= HOLD) {
                return i;
            }
        }
        return -1;
    }

    /** @a, or the stop that holds it. */
    static float held(float a) {
        int s = stop(clamp(a));
        return s < 0 ? clamp(a) : STOPS[s];
    }

    static int centi(float a) {
        return Math.round(clamp(a) * 100f);
    }

    float at() {
        return at;
    }

    int centi() {
        return centi(at);
    }

    /** Where it is going (itself when it stands). */
    float target() {
        return target;
    }

    boolean moving() {
        return at != target;
    }

    /** A finger or a hinge is at @a now. */
    void follow(float a) {
        sweeping = false;
        target = clamp(a);
    }

    /** Goes to @a by itself, as a hand would. */
    void sweep(float a) {
        target = clamp(a);
        from = at;
        played = 0;
        length = Math.max(SWEEP_MIN_MS, Math.abs(target - from) * SWEEP_MS);
        sweeping = at != target;
    }

    /** One look at the clock (@ms, any steady one): true when the angle took a step, which is then to be sent and drawn. */
    boolean tick(long ms) {
        if (!moving()) {
            last = Long.MIN_VALUE;
            return false;
        }
        // (a display's own frames come 16 or 17 ms apart: a step's time less a hair counts as it)
        if (last != Long.MIN_VALUE && ms - last < STEP_MS - 1) {
            return false;
        }
        last = ms;
        float before = at;
        if (sweeping) {
            // by steps and not by the time gone: a stall makes the sweep longer, never a step
            played += STEP_MS;
            double p = Math.min(1, played / length);
            float want = p >= 1 ? target : (float) (from + (target - from) * (p * p * (3 - 2 * p)));
            at = before + Math.max(-MAX_STEP, Math.min(MAX_STEP, want - before));
            if (p >= 1 && at == target) {
                sweeping = false;
            }
        } else {
            // the last bit slows down, so that a finger's jitter is not a hinge's
            float gap = target - before, step = Math.abs(gap) < 0.05f ? gap : gap * 0.55f;
            at = Math.abs(gap) < 0.05f ? target : before + Math.max(-MAX_STEP, Math.min(MAX_STEP, step));
        }
        return at != before;
    }
}
