package com.asoft.ios;

/**
 * The story of a boot screen's picture going to iOS, as numbers: which frames of its pack show at a moment. No Android
 * classes and no clock of its own, so a test covers it. Both the rootless screen (BootView) and the rooted one
 * (RootedBootArt) play one: a pack of ten parts and a last frame.
 *
 * <p>Parts 0 to 8 are the playhead {@code P} (0 to 9), bound to the ring as {@link BootPlay} says (the rooted screen
 * aims ahead of the ring, {@link #targetOf}, as its stages come faster than the ring fills). When the picture is whole
 * it is held for the hold time, then part 9 plays once at its own speed, time-driven (the rootless "after": the robot
 * rolls its eyes; the rooted "away": it goes and the tree stays), and the last frame stays until iOS's first picture
 * opens the round hole. Part 9 is never played twice in one start, whatever the ring does. A frozen story (a failed
 * start) stays where it is.
 */
final class BootStory {
    /** The whole picture is held this long before part 9 plays. */
    static final long ROOTLESS_HOLD_MS = 400, ROOTED_HOLD_MS = 700;
    /** The parts bound to the ring. */
    static final int BUILD_PARTS = 9;
    /** The playhead past which a sleeping robot's "z" letters show (the rooted story). */
    static final double SLEEP_FROM = 0.5;

    private static final long MAX_STEP_MS = BootPlay.MAX_STEP_MS;
    private static final float FALL = 0.02f;

    private final BootPlay play;
    private final BootClip tail;
    private final long holdMs, tailMs;
    private final boolean ahead;

    private boolean began;
    private long lastMs;
    private float lastRing;
    private long holdAcc, tailAcc;
    private boolean tailBegun, tailDone;
    private boolean frozenNow;

    /**
     * {@code pack}: ten parts and a last frame; throws IllegalArgumentException for any other (the screen then keeps its
     * logo or goes without a picture). {@code ahead}: the rooted target.
     */
    BootStory(BootPack pack, long holdMs, boolean ahead) {
        if (pack.parts() != BUILD_PARTS + 1) {
            throw new IllegalArgumentException("not the pack of the story");
        }
        int n = BUILD_PARTS;
        int[] first = new int[n], count = new int[n], ms = new int[n];
        for (int i = 0; i < n; i++) {
            first[i] = pack.firstFrame(i);
            count[i] = pack.frameCount(i);
            ms[i] = pack.durationMs(i);
        }
        int lastPart = n;
        // the end picture of the build is the first frame of part 9: the whole picture
        this.play = new BootPlay(first, count, ms, pack.firstFrame(lastPart) + 1);
        this.tail = new BootClip(0, pack.firstFrame(lastPart), pack.frameCount(lastPart), pack.durationMs(lastPart),
                pack.frames() - 1);
        this.holdMs = holdMs;
        this.tailMs = pack.durationMs(lastPart);
        this.ahead = ahead;
        pickBuild();
    }

    /** The rooted story's aim for a ring value: ahead of the ring, as the rooted stages come faster than it fills. */
    static double targetOf(float ring) {
        if (ring <= 6f) {
            return Math.max(0.0, ring + 1.0);
        }
        if (ring < 7f) {
            return 7.0 + 1.5 * (ring - 6.0);
        }
        return 9.0;
    }

    private double aim(float ring) {
        return ahead ? targetOf(ring) : play.targetOf(ring);
    }

    private int a, b, c;
    private float fraction;

    private void pickBuild() {
        a = BootFrames.id(0, play.frameA());
        b = BootFrames.id(0, play.frameB());
        c = BootFrames.id(0, play.frameAhead());
        fraction = play.fraction();
    }

    /**
     * Moves the story to {@code nowMs} with the ring at {@code ring}. {@code frozen}: a failed start, the picture stays
     * where it is. The first tick moves nothing.
     */
    void tick(long nowMs, float ring, boolean frozen) {
        long dt = began ? Math.max(0, Math.min(MAX_STEP_MS, nowMs - lastMs)) : 0;
        boolean fell = began && ring < lastRing - FALL;
        began = true;
        lastMs = nowMs;
        lastRing = ring;
        frozenNow = frozen;
        if (frozen) {
            play.hold(nowMs);
        } else {
            play.tickTo(nowMs, aim(ring), fell);
            if (!play.whole()) {
                // a new boot while part 9 played ends it for good; otherwise the hold starts again
                if (tailBegun) {
                    tailDone = true;
                }
                holdAcc = 0;
                tailAcc = 0;
                tailBegun = false;
            } else if (!tailDone) {
                if (holdAcc < holdMs) {
                    holdAcc = Math.min(holdMs, holdAcc + dt);
                } else {
                    tailBegun = true;
                    tailAcc = Math.min(tailMs, tailAcc + dt);
                    if (tailAcc >= tailMs) {
                        tailDone = true;
                    }
                }
            }
        }
        choose();
    }

    /** The playhead goes where the ring is at once, no replay (the screen was opened again mid-boot). */
    void snapTo(float ring) {
        play.snapTo(aim(ring));
    }

    private void choose() {
        if (!play.whole()) {
            pickBuild();
            return;
        }
        if (tailDone) {
            tail.set(1.0);
        } else if (holdAcc >= holdMs) {
            tail.set(tailAcc / (double) tailMs);
        } else {
            pickBuild();
            return;
        }
        a = tail.frameA();
        b = tail.frameB();
        c = tail.frameAhead();
        fraction = tail.fraction();
    }

    int frameA() {
        return a;
    }

    int frameB() {
        return b;
    }

    /** The frame after B, to have it ready. */
    int frameAhead() {
        return c;
    }

    float fraction() {
        return fraction;
    }

    /** The playhead in parts, 0 to 9. */
    double position() {
        return play.position();
    }

    /** True once part 9 has played and its last frame is all that shows. */
    boolean finished() {
        return tailDone;
    }

    /** True once part 9 has begun (or has played). */
    boolean tailBegun() {
        return tailBegun || tailDone;
    }

    /** True while the picture moves fast: a part, the hold, or part 9. */
    boolean moving() {
        if (frozenNow) {
            return false;
        }
        return play.playing() || (play.whole() && !tailDone);
    }

    /** True while the playhead only creeps with the ring (about ten pictures a second are enough). */
    boolean creeping() {
        return !frozenNow && !play.whole();
    }

    /** True while the robot sleeps: the playhead is past {@link #SLEEP_FROM} and part 9 has not begun, not frozen. */
    boolean sleeping() {
        return !frozenNow && play.position() > SLEEP_FROM && !tailBegun();
    }
}
