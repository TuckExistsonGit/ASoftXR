package com.asoft.ios;

/**
 * The story of a boot screen's picture going to iOS, as numbers: which frames of its pack show at a moment. No Android
 * classes and no clock of its own, so a test covers it. Both the rootless screen (BootView) and the rooted one
 * (RootedBootArt) play one: a pack of ten parts and a last frame.
 *
 * <p>The picture runs by the clock, not by the boot's stages: parts 0 to 8 play one after the other at the speed they were
 * drawn at, with no rest between two ({@link #REST_MS}), whatever the ring says. The ring and the line under the title
 * are what tell how far the boot is; a boot that stands in one stage for minutes no longer leaves the picture on one frame
 * of the middle of its motion, and a fast one no longer hurries it. When the picture is whole it is held for the hold time,
 * then part 9 plays at its own speed. Without root that is the "after" (the robot looks down and lifts its lid), right away,
 * and where the pack's part ends as it began (iOS 27's) it plays again every {@link #LOOP_EVERY_MS} for as long as the boot
 * takes, so the screen is never still. A pack with an eleventh part (the box stories of macOS, watchOS and iOS 16, whose
 * part 9 changes the picture for good) brings its wait with it: part 10 ends as it began and plays again every
 * {@link #WAIT_EVERY_MS} after part 9. With root part 9 is the "away" (the robot goes and the tree stays), which belongs to
 * the boot's end: it waits for the ring to say so ({@link #atEnd}), the robot asleep with its letters until then, and a
 * boot that ends before the picture is whole plays the parts left without their rests. A pack with a twelfth part (iOS 7)
 * has a wait that plays without a break, ending on its own first picture, and brings the opening: part 11, which
 * {@link #open} plays from the moment the guest drew. A ring that falls is a new boot:
 * the story starts again, and a part 9 that had begun is not played twice. A frozen story (a failed start) stays where it is.
 */
final class BootStory {
    /** The whole picture is held this long before part 9 plays. */
    static final long ROOTLESS_HOLD_MS = 400, ROOTED_HOLD_MS = 700;
    /** The parts of the picture's making. */
    static final int BUILD_PARTS = 9;
    /**
     * The rest between two parts of the making: none. With 500 ms here the robot's arm went up in nine short moves with a stop
     * after each, which read as a picture that stutters (seen in a recording of watchOS's boot on the S25, 2026-12-21).
     */
    static final long REST_MS = 0;
    /** Where part 9 plays again (a pack whose part 9 ends as it began): the time its last frame stays between two plays. */
    static final long LOOP_EVERY_MS = 6000;
    /** The same for a pack with a part 10, the wait's own loop (it has its rests in it). */
    static final long WAIT_EVERY_MS = 1500;
    /** The picture that showed fades into the opening's first one in this time. */
    static final long OPEN_CROSS_MS = 150;
    /** The playhead past which a sleeping robot's "z" letters show (the rooted story). */
    static final double SLEEP_FROM = 0.5;

    private static final long MAX_STEP_MS = BootPlay.MAX_STEP_MS;
    private static final float FALL = 0.02f;

    private final BootPlay play;
    private final BootClip tail, wait, opening;
    private final long openMs;
    /** The frame that showed when the opening began; -1 before. */
    private int openFrom = -1;
    private final long holdMs, tailMs, waitMs, everyMs;
    private final boolean ahead, loop;
    private final long[] partAt = new long[BUILD_PARTS];
    private final int[] partMs = new int[BUILD_PARTS];
    private long storyMs, idleAcc;
    private boolean again;

    private boolean began;
    private long lastMs;
    private float lastRing;
    private long holdAcc, tailAcc;
    private boolean tailBegun, tailDone;
    private boolean frozenNow;

    /**
     * {@code pack}: ten parts (or eleven, the last one the wait's loop, or twelve, the last one the opening) and a last frame; throws IllegalArgumentException for any other (the screen then keeps its
     * logo or goes without a picture). {@code ahead}: the rooted story, whose part 9 waits for the boot's end.
     */
    BootStory(BootPack pack, long holdMs, boolean ahead) {
        this(pack, holdMs, ahead, false);
    }

    /** {@code loop}: part 9 plays again every {@link #LOOP_EVERY_MS} (never with {@code ahead}). */
    BootStory(BootPack pack, long holdMs, boolean ahead, boolean loop) {
        boolean opens = pack.parts() == BUILD_PARTS + 3;
        boolean own = pack.parts() == BUILD_PARTS + 2 || opens;
        if (pack.parts() != BUILD_PARTS + 1 && !own) {
            throw new IllegalArgumentException("not the pack of the story");
        }
        int n = BUILD_PARTS;
        int[] first = new int[n], count = new int[n], ms = new int[n];
        for (int i = 0; i < n; i++) {
            first[i] = pack.firstFrame(i);
            count[i] = pack.frameCount(i);
            ms[i] = pack.durationMs(i);
            partMs[i] = Math.max(1, ms[i]);
            partAt[i] = i == 0 ? 0 : partAt[i - 1] + partMs[i - 1] + REST_MS;
        }
        int lastPart = n;
        // the end picture of the build is the first frame of part 9: the whole picture
        this.play = new BootPlay(first, count, ms, pack.firstFrame(lastPart) + 1);
        this.tail = new BootClip(0, pack.firstFrame(lastPart), pack.frameCount(lastPart), pack.durationMs(lastPart),
                own ? pack.firstFrame(lastPart + 1) : pack.frames() - 1);
        this.holdMs = holdMs;
        this.tailMs = pack.durationMs(lastPart);
        this.ahead = ahead;
        this.loop = (loop || own) && !ahead;
        // what plays again while the boot goes on: the pack's own wait, else part 9
        this.wait = own ? new BootClip(0, pack.firstFrame(lastPart + 1), pack.frameCount(lastPart + 1),
                pack.durationMs(lastPart + 1), opens ? pack.firstFrame(lastPart + 1) : pack.frames() - 1) : tail;
        this.opening = opens ? new BootClip(0, pack.firstFrame(lastPart + 2), pack.frameCount(lastPart + 2),
                pack.durationMs(lastPart + 2), pack.frames() - 1) : null;
        this.openMs = opens ? Math.max(1, pack.durationMs(lastPart + 2)) : 1;
        this.waitMs = own ? Math.max(1, pack.durationMs(lastPart + 1)) : tailMs;
        this.everyMs = opens ? 0 : own ? WAIT_EVERY_MS : LOOP_EVERY_MS;
        pickBuild();
    }

    /** The ring's value from which the rooted boot is at its end: the robot may go. */
    static final float END_RING = 7f;

    /** True where the ring says the boot is at its end (the rooted story's part 9 waits for this). */
    static boolean atEnd(float ring) {
        return ring >= END_RING;
    }

    /** The playhead (parts, 0 to 9) of the making {@code ms} after its start: each part at its own speed, a rest after it. */
    double aimAt(long ms) {
        for (int i = BUILD_PARTS - 1; i >= 0; i--) {
            if (ms >= partAt[i]) {
                return i + Math.min(1.0, (ms - partAt[i]) / (double) partMs[i]);
            }
        }
        return 0.0;
    }

    /** How long the making takes, rests and all. */
    long buildMs() {
        return partAt[BUILD_PARTS - 1] + partMs[BUILD_PARTS - 1];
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
            if (fell) {
                storyMs = 0;
            } else {
                storyMs += dt;
            }
            idleAcc = fell ? 0 : idleAcc;
            again = again && !fell;
            // a rooted boot at its end with the picture not whole: the parts left play on without their rests
            play.tickTo(nowMs, ahead && atEnd(ring) ? BUILD_PARTS : aimAt(storyMs), fell);
            if (!play.whole()) {
                // a new boot while part 9 played ends it for good; otherwise the hold starts again
                if (tailBegun) {
                    tailDone = true;
                }
                holdAcc = 0;
                tailAcc = 0;
                tailBegun = false;
            } else if (tailDone) {
                // the last frame stays; where part 9 ends as it began it plays again after a while, for as long as the boot takes
                if (loop) {
                    idleAcc += dt;
                    again = idleAcc >= everyMs;
                    if (idleAcc >= everyMs + waitMs) {
                        idleAcc = 0;
                        again = false;
                    }
                }
            } else if (ahead && !atEnd(ring) && !tailBegun) {
                // the rooted "away" is the boot's end: until the ring says so the robot sleeps on
                holdAcc = 0;
            } else {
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

    /** True for a pack that brings its opening (part 11). */
    boolean hasOpening() {
        return opening != null;
    }

    /**
     * The guest drew its first picture {@code sinceMs} ago: the opening plays, from whatever picture showed (it fades into it).
     * The story does not go on after this.
     */
    void open(long sinceMs) {
        if (opening == null) {
            return;
        }
        if (openFrom < 0) {
            openFrom = a;
        }
        opening.set(sinceMs / (double) openMs);
        if (sinceMs < OPEN_CROSS_MS) {
            a = openFrom;
            b = opening.frameA();
            c = opening.frameB();
            fraction = Math.max(0f, sinceMs / (float) OPEN_CROSS_MS);
        } else {
            a = opening.frameA();
            b = opening.frameB();
            c = opening.frameAhead();
            fraction = opening.fraction();
        }
    }

    /** The story stands where it is {@code ageMs} after the boot's start, no replay (the screen was opened again mid-boot). */
    void snapToAge(long ageMs) {
        storyMs = Math.max(0, ageMs);
        play.snapTo(aimAt(storyMs));
    }

    private void choose() {
        if (!play.whole()) {
            pickBuild();
            return;
        }
        BootClip clip = tail;
        if (tailDone && again) {
            clip = wait;
            clip.set((idleAcc - everyMs) / (double) waitMs);
        } else if (tailDone) {
            tail.set(1.0);
        } else if (holdAcc >= holdMs) {
            tail.set(tailAcc / (double) tailMs);
        } else {
            pickBuild();
            return;
        }
        a = clip.frameA();
        b = clip.frameB();
        c = clip.frameAhead();
        fraction = clip.fraction();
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

    /** True while the picture moves fast: the making, the hold, or part 9 (also when it plays again). */
    boolean moving() {
        if (openFrom >= 0) {
            return true;
        }
        if (frozenNow) {
            return false;
        }
        return !play.whole() || again || (!tailDone && (holdAcc > 0 || tailBegun || !ahead));
    }

    /**
     * True while nothing moves but the story still counts time (about ten pictures a second are enough): the last frame
     * between two plays of part 9. A tick counts at most {@link BootPlay#MAX_STEP_MS}, so a screen that drew once a second
     * here would make the wait ten times as long.
     */
    boolean creeping() {
        return !frozenNow && loop && tailDone && !again;
    }

    /** True while the robot sleeps: the playhead is past {@link #SLEEP_FROM} and part 9 has not begun, not frozen. */
    boolean sleeping() {
        return !frozenNow && play.position() > SLEEP_FROM && !tailBegun();
    }
}
