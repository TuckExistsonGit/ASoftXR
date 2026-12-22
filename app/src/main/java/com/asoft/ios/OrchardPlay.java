package com.asoft.ios;

/**
 * The time of the first run's tree (boot-orchard.pack) as numbers: which frames show now. The pack's parts are: 0 the seed
 * floats in the open jar (a loop), 1 it is planted, 2 to 5 one per check of the phone, 6 the tree outgrows the jar, 7 it stands
 * (a loop). The playhead only goes forward, each part no faster than it was drawn ({@link BootPlay}), and stops where it is told
 * to aim. With the system's animations off ("still") it stands on its aim at once and nothing loops. No Android classes.
 */
final class OrchardPlay {
    static final int PARTS = 8, PLANTED = 2, JAR = 6, GROWN = 7;
    /** How much faster the waiting loop runs out once the seed is let go: its end is where the planting starts. */
    static final int LET_GO = 6;
    /** How much faster the parts in the jar grow once the tree may grow to its end: the check is over, nobody waits for its picture. */
    static final int HURRY = 2;

    private final BootPlay play;
    private final BootClip wait, stand;
    private final boolean still;
    private double aim;
    private boolean waiting = true;
    private double waitAt;
    private long last = -1, grownAt = -1, growth;

    OrchardPlay(BootPack pack, boolean still) {
        this.still = still;
        play = new BootPlay(pack);
        play.snapTo(1);
        wait = new BootClip(0, pack.firstFrame(0), pack.frameCount(0), pack.durationMs(0), pack.firstFrame(1));
        stand = new BootClip(0, pack.firstFrame(GROWN), pack.frameCount(GROWN), pack.durationMs(GROWN), pack.frames() - 1);
    }

    /** True when @pack has the parts this class plays. */
    static boolean fits(BootPack pack) {
        return pack != null && pack.parts() == PARTS && pack.boxed();
    }

    /** Lets the tree grow up to @parts (1: the seed waits); a smaller number than before is ignored. */
    void aim(double parts) {
        aim = Math.max(aim, Math.min(GROWN, parts));
    }

    /** Puts the tree there without the way to it. */
    void snap(double parts) {
        aim = Math.min(GROWN, parts);
        waiting = aim <= 1;
        play.snapTo(Math.max(1, aim));
    }

    void tick(long now) {
        long step = last < 0 ? 0 : Math.max(0, Math.min(BootPlay.MAX_STEP_MS, now - last));
        last = now;
        if (still) {
            snap(Math.max(1, aim));
            if (!waiting && play.position() >= GROWN) {
                stand.set(0);
            }
            return;
        }
        if (waiting) {
            waitAt += step * (aim > 1 ? LET_GO : 1) / (double) wait.durationMs();
            if (waitAt >= 1) {
                waitAt -= Math.floor(waitAt);
                if (aim > 1) {
                    waiting = false;
                }
            }
            wait.set(waiting ? waitAt : 1);
            play.hold(growth);
            return;
        }
        growth += step * (aim >= GROWN && play.position() < JAR ? HURRY : 1);
        play.tickTo(growth, aim, false);
        if (grown()) {
            if (grownAt < 0) {
                grownAt = now;
            }
            stand.set(((now - grownAt) % stand.durationMs()) / (double) stand.durationMs());
        }
    }

    boolean waiting() {
        return waiting;
    }

    /** The tree stands: its apples can hang. */
    boolean grown() {
        return !waiting && play.position() >= GROWN - 1e-6;
    }

    double position() {
        return waiting ? waitAt : play.position();
    }

    private BootClip clip() {
        return waiting ? wait : grown() ? stand : null;
    }

    int frameA() {
        BootClip c = clip();
        return c != null ? c.frameA() : play.frameA();
    }

    int frameB() {
        BootClip c = clip();
        return c != null ? c.frameB() : play.frameB();
    }

    int frameAhead() {
        BootClip c = clip();
        return c != null ? c.frameAhead() : play.frameAhead();
    }

    float fraction() {
        BootClip c = clip();
        return still ? 0f : c != null ? c.fraction() : play.fraction();
    }

    /** How long after the last look at the clock the tree has stood, ms; -1 while it grows. */
    long grownFor(long now) {
        return !grown() ? -1 : still ? Long.MAX_VALUE / 4 : grownAt < 0 ? 0 : now - grownAt;
    }
}
