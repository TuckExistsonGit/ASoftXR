package com.asoft.ios;

/**
 * The story of the rooted mode's boot screen for iOS 27, as numbers: which frames of the two picture packs show at a
 * moment. No Android classes and no clock of its own, so a test covers it.
 *
 * <p>Going to iOS: the playhead {@code P} runs over nine parts as on the rootless screen. Parts 0 to 2 come from the
 * rooted pack (the robot shuts its eyes and the lid lifts, the seed falls, it is buried and the lid closes) and parts 3 to
 * 8 from the other pack (the tree grows), with the robot's shut eyes laid over them (BootFrames.Overlay: the rooted pack's
 * last still is where they are cut from). Rooted starts reach their stages faster than the ring fills, so the story runs
 * ahead of it ({@link #targetOf}). When the picture is whole it is held for {@link #HOLD_MS}, then the rooted pack's
 * "away" plays once at its own speed, time-driven (the robot fades, the tree stays), and the tree alone stays until iOS's
 * first picture opens the round hole.
 *
 * <p>The way back is that in reverse: the tree alone, then after the closing motion "away" backwards (the robot comes
 * back), then a hold with shut eyes, and when the return's last step is reached a cross-fade to the other pack's last frame
 * (eyes open). Nothing in it waits for a picture: it only says what to draw.
 */
final class BootStory {
    /** The whole picture is held this long before the robot goes. */
    static final long HOLD_MS = 700;
    /** The way back's cross-fade from the shut eyes to the open ones. */
    static final long OPEN_EYES_MS = 300;
    /** The return's step after which the eyes open ({@code === [5/5] ===}). */
    static final int LAST_RETURN_STEP = 5;
    /** A gap between two ticks longer than this counts as this much (as {@link BootPlay#MAX_STEP_MS}). */
    private static final long MAX_STEP_MS = BootPlay.MAX_STEP_MS;
    private static final float FALL = 0.02f;

    /** The pack numbers in frame ids: the one with the tree's growth, the rooted one. */
    static final int SEED = 0, ROOTED = 1;
    /** The rooted pack's parts: three build parts and "away". */
    static final int BUILD_PARTS = 3;

    private final BootPlay play;
    private final boolean back;
    // the rooted pack
    private final int awayFirst, awayCount, treeAlone;
    private final long awayMs;
    private final int builtEnd;
    // the other pack
    private final int seedFirstOfPart3, seedFrames;

    private boolean began;
    private long lastMs;
    private float lastRing;
    private long phaseMs;
    private boolean frozenNow;
    private long fadeBegan = -1;
    private boolean fadeStarted;

    private int a, b, c;
    private float fraction;

    /**
     * {@code rooted}: a pack of four parts and two more frames (the tree alone, then the shut-eyed still); {@code seed}: a
     * pack of nine parts and the end picture. {@code back}: the way back's story. Throws IllegalArgumentException for
     * packs that are not those: the screen then keeps the logo.
     */
    BootStory(BootPack rooted, BootPack seed, boolean back) {
        this(intsOf(rooted, 0), intsOf(rooted, 1), intsOf(rooted, 2), rooted.frames(), rooted.side(),
                intsOf(seed, 0), intsOf(seed, 1), intsOf(seed, 2), seed.frames(), seed.side(), back);
    }

    private static int[] intsOf(BootPack p, int what) {
        int[] r = new int[p.parts()];
        for (int i = 0; i < r.length; i++) {
            r[i] = what == 0 ? p.firstFrame(i) : what == 1 ? p.frameCount(i) : p.durationMs(i);
        }
        return r;
    }

    BootStory(int[] rFirst, int[] rCount, int[] rMs, int rFrames, int rSide, int[] sFirst, int[] sCount, int[] sMs,
            int sFrames, int sSide, boolean back) {
        if (rFirst.length != BUILD_PARTS + 1 || sFirst.length != 9 || rSide != sSide
                || rFrames != rFirst[3] + rCount[3] + 2 || sFrames != sFirst[8] + sCount[8] + 1) {
            throw new IllegalArgumentException("not the packs of the story");
        }
        this.back = back;
        this.awayFirst = rFirst[3];
        this.awayCount = rCount[3];
        this.awayMs = rMs[3];
        this.treeAlone = rFrames - 2;
        this.seedFirstOfPart3 = sFirst[3];
        this.seedFrames = sFrames;
        this.builtEnd = rFirst[2] + rCount[2];
        // one numbering for the nine parts: the rooted pack's own frames for 0 to 2, then the other pack's from part 3 on
        int[] first = new int[9];
        int[] count = new int[9];
        int[] ms = new int[9];
        int at = 0;
        for (int i = 0; i < 9; i++) {
            first[i] = at;
            count[i] = i < BUILD_PARTS ? rCount[i] : sCount[i];
            ms[i] = i < BUILD_PARTS ? rMs[i] : sMs[i];
            at += count[i];
        }
        this.virtualFrames = at + 1;
        this.play = new BootPlay(first, count, ms, at + 1);
        a = b = c = virtualId(0);
        if (back) {
            a = b = c = BootFrames.id(ROOTED, treeAlone, false);
        }
    }

    /** The playhead's target for a ring value: ahead of the ring, as the rooted stages come faster than it fills. */
    static double targetOf(float ring) {
        if (ring <= 6f) {
            return Math.max(0.0, ring + 1.0);
        }
        if (ring < 7f) {
            return 7.0 + 1.5 * (ring - 6.0);
        }
        return 9.0;
    }

    private int virtualId(int virtual) {
        if (virtual < builtEnd) {
            return BootFrames.id(ROOTED, virtual, false);
        }
        if (virtual >= virtualFrames - 1) {
            return BootFrames.id(SEED, seedFrames - 1, true);
        }
        return BootFrames.id(SEED, seedFirstOfPart3 + (virtual - builtEnd), true);
    }

    /** The nine parts' frames in one numbering, and the end picture after them. */
    private final int virtualFrames;

    // ---- going to iOS --------------------------------------------------------------------------------------------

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
            if (fell) {
                phaseMs = 0;
            }
            play.tickTo(nowMs, targetOf(ring), fell);
            if (play.whole()) {
                phaseMs = Math.min(HOLD_MS + awayMs, phaseMs + dt);
            } else {
                phaseMs = 0;
            }
        }
        choose();
    }

    private void choose() {
        if (play.whole() && phaseMs > HOLD_MS) {
            awayFrames(Math.min(1.0, (phaseMs - HOLD_MS) / (double) awayMs));
            return;
        }
        int fa = play.frameA(), fb = play.frameB(), fc = play.frameAhead();
        a = virtualId(fa);
        b = virtualId(fb);
        c = virtualId(fc);
        fraction = play.fraction();
    }

    /** The away part at {@code q} (0 to 1): its frames from the start to one step before its end, then the tree alone. */
    private void awayFrames(double q) {
        if (q >= 1.0) {
            a = b = c = BootFrames.id(ROOTED, treeAlone, false);
            fraction = 0f;
            return;
        }
        double at = q * awayCount;
        int k = Math.min(awayCount - 1, (int) Math.floor(at));
        a = BootFrames.id(ROOTED, awayFirst + k, false);
        int next = k + 1 < awayCount ? awayFirst + k + 1 : treeAlone;
        b = BootFrames.id(ROOTED, next, false);
        c = BootFrames.id(ROOTED, Math.min(treeAlone, next + 1), false);
        fraction = (float) (at - Math.floor(at));
    }

    // ---- the way back --------------------------------------------------------------------------------------------

    /**
     * The way back's story {@code shownMs} after the screen came up ({@code nowMs} is the same clock as the ticks'),
     * the return at {@code returnStep} (0 before its first step line).
     */
    void tickBack(long nowMs, long shownMs, int returnStep) {
        began = true;
        lastMs = nowMs;
        long closing = RootedBootMotion.CLOSE_MS;
        long run = shownMs - closing;
        if (run <= 0) {
            awayFrames(1.0);
            return;
        }
        if (run < awayMs) {
            awayFrames(1.0 - run / (double) awayMs);
            return;
        }
        // the robot is back, eyes shut
        if (returnStep >= LAST_RETURN_STEP && !fadeStarted) {
            fadeStarted = true;
            fadeBegan = nowMs;
        }
        if (!fadeStarted) {
            awayFrames(0.0);
            return;
        }
        long t = nowMs - fadeBegan;
        a = BootFrames.id(ROOTED, awayFirst, false);
        int open = BootFrames.id(SEED, seedFrames - 1, false);
        b = c = open;
        if (t >= OPEN_EYES_MS) {
            a = open;
            fraction = 0f;
        } else {
            fraction = Math.max(0f, (float) t / OPEN_EYES_MS);
        }
    }

    // ---- what it says --------------------------------------------------------------------------------------------

    int frameA() {
        return a;
    }

    int frameB() {
        return b;
    }

    /** The frame after B, to have it ready; -1 for none. */
    int frameAhead() {
        return c;
    }

    float fraction() {
        return fraction;
    }

    /** The playhead in parts (going to iOS). */
    double position() {
        return play.position();
    }

    /** True once "away" has played and the tree alone is all that shows. */
    boolean treeAlone() {
        return !back && play.whole() && phaseMs >= HOLD_MS + awayMs;
    }

    /** True while the picture moves fast: a part, the hold, "away", the way back's motion or its cross-fade. */
    boolean moving(long shownMs) {
        if (back) {
            long run = shownMs - RootedBootMotion.CLOSE_MS;
            if (run < awayMs) {
                return true;
            }
            return fadeStarted && lastMs - fadeBegan < OPEN_EYES_MS;
        }
        if (frozenNow) {
            return false;
        }
        return play.playing() || (play.whole() && phaseMs < HOLD_MS + awayMs);
    }

    /** True while the playhead only creeps with the ring (about ten pictures a second are enough). */
    boolean creeping() {
        return !back && !frozenNow && !play.whole();
    }
}
