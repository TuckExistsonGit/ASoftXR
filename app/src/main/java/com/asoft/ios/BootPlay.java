package com.asoft.ios;

/**
 * The playhead of the rootless boot screen's animation. No Android classes and no clock of its own, so a test covers it.
 *
 * <p>The animation has one part more than the boot has stages: part 0 is the robot's lid lifting (before stage 1), part
 * k (1 to 8) is the motion of boot stage k, and the picture is whole when the playhead {@code P} reaches the number of
 * parts. The boot screen's ring says how far the boot has got: its value {@code v} (0 to
 * {@link RootedBootStage#TOP}, with its slow creep into the next stage). The playhead aims at {@code min(parts, v +
 * 1)}: stage k read means parts 0 to k are to be played.
 *
 * <p>The playhead never goes back, and moves through part i no faster than {@code 1 / durationMs(i)} per ms, so the
 * motion looks as it was drawn however fast the stages come (the ring fills a part in 400 ms). A tick's leftover time
 * goes on into the next part. Where the target creeps, the playhead creeps with it, and
 * consecutive frames are cross-faded by {@link #fraction()}: both pictures are opaque, so that blend is a true lerp.
 */
final class BootPlay {
    /** A gap between two ticks longer than this counts as this much (a stalled screen must not jump the motion). */
    static final long MAX_STEP_MS = 100;
    /** A fall of the ring's value by more than this is a new boot. */
    private static final float FALL = 0.02f;
    private static final double EPS = 1e-9;

    private final int[] first;
    private final int[] count;
    private final int[] durationMs;
    private final int frames;

    private double head;
    private double target;
    private boolean began;
    private long lastMs;
    private float lastRing;
    private boolean playing;

    /**
     * {@code first[i]}, {@code count[i]} and {@code durationMs[i]} of each part, {@code frames} in all (the end picture
     * is the last). The parts' frames follow each other from 0.
     */
    BootPlay(int[] first, int[] count, int[] durationMs, int frames) {
        if (first.length < 1 || first.length != count.length || first.length != durationMs.length) {
            throw new IllegalArgumentException("parts");
        }
        this.first = first.clone();
        this.count = count.clone();
        this.durationMs = durationMs.clone();
        this.frames = frames;
    }

    BootPlay(BootPack pack) {
        this(parts(pack, 0), parts(pack, 1), parts(pack, 2), pack.frames());
    }

    private static int[] parts(BootPack pack, int what) {
        int[] r = new int[pack.parts()];
        for (int i = 0; i < r.length; i++) {
            r[i] = what == 0 ? pack.firstFrame(i) : what == 1 ? pack.frameCount(i) : pack.durationMs(i);
        }
        return r;
    }

    int parts() {
        return first.length;
    }

    /** Where the playhead aims for a ring value {@code ring}: {@code min(parts, ring + 1)}, never below 0. */
    double targetOf(float ring) {
        return Math.max(0.0, Math.min(parts(), (double) ring + 1.0));
    }

    /**
     * Moves the playhead for the time up to {@code nowMs}, with the ring at {@code ring}. The first tick moves nothing.
     * A fall of the ring means a new boot began: the playhead starts again from the new target.
     */
    void tick(long nowMs, float ring) {
        boolean fell = began && ring < lastRing - FALL;
        lastRing = ring;
        tickTo(nowMs, targetOf(ring), fell);
    }

    /**
     * As {@link #tick} with the playhead's target given (parts), for a story that aims otherwise than one part ahead of the
     * ring; {@code restart}: a new boot began, so the playhead starts again from the target.
     */
    void tickTo(long nowMs, double aim, boolean restart) {
        long step = began ? Math.max(0, Math.min(MAX_STEP_MS, nowMs - lastMs)) : 0;
        boolean fell = restart;
        began = true;
        lastMs = nowMs;
        target = Math.max(0.0, Math.min(parts(), aim));
        if (fell) {
            head = target;
            playing = false;
            return;
        }
        double budget = step;
        int n = parts();
        while (head < target - EPS && budget > 0) {
            int i = Math.min(n - 1, (int) Math.floor(head + EPS));
            double toBorder = (i + 1) - head;
            double wanted = target - head;
            double span = Math.min(toBorder, wanted);
            double needMs = span * durationMs[i];
            if (needMs <= budget) {
                head = span == wanted ? target : i + 1;
                budget -= needMs;
            } else {
                head += budget / durationMs[i];
                budget = 0;
            }
        }
        // still behind the target after this tick: the time is the limit, not the stage, so the picture moves fast
        playing = head < target - 1e-6;
    }

    /** The time goes on with the playhead held where it is (a frozen picture): the next tick moves from {@code nowMs}. */
    void hold(long nowMs) {
        began = true;
        lastMs = nowMs;
        playing = false;
    }

    /** The frame after {@link #frameB}, to have it ready; the last frame again at the end. */
    int frameAhead() {
        return Math.min(frames - 1, pick(true) + 1);
    }

    /**
     * Puts the playhead on {@code target} (parts, 0 to {@link #parts()}) with no motion between: for a screen opened
     * again well after the start, which must not replay the boot from zero.
     */
    void snapTo(double target) {
        this.target = Math.max(0.0, Math.min(parts(), target));
        head = this.target;
        playing = false;
    }

    /** The playhead in parts, 0 to {@link #parts()}. */
    double position() {
        return head;
    }

    /** True while the playhead is held back by the part's natural speed (the screen should draw about 30 times a second). */
    boolean playing() {
        return playing;
    }

    /** True once the picture is whole and nothing aims further. */
    boolean whole() {
        return head >= parts() - EPS;
    }

    /** The frame to draw first (opaque). */
    int frameA() {
        return pick(false);
    }

    /** The next frame, to draw over the first with {@link #fraction()} as its opacity. */
    int frameB() {
        return pick(true);
    }

    /** How far from frame A towards frame B the playhead is, 0 up to (not including) 1. */
    float fraction() {
        if (head >= parts() - EPS) {
            return 0f;
        }
        int i = (int) Math.floor(head + EPS);
        double at = (head - i) * count[i];
        if (at < 0) {
            at = 0;
        }
        return (float) (at - Math.floor(at));
    }

    private int pick(boolean next) {
        int n = parts();
        if (head >= n - EPS) {
            return frames - 1;
        }
        int i = Math.min(n - 1, (int) Math.floor(head + EPS));
        double at = Math.max(0.0, (head - i) * count[i]);
        int k = Math.min(count[i] - 1, (int) Math.floor(at));
        if (!next) {
            return first[i] + k;
        }
        if (k + 1 < count[i]) {
            return first[i] + k + 1;
        }
        // the part's last frame leads on to the first frame of the part after it, or to the end picture
        return i + 1 < n ? first[i + 1] : frames - 1;
    }
}
