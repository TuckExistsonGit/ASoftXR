package com.asoft.ios;

import java.util.ArrayDeque;

/**
 * The inner screen's breaking: full folds are counted (open, closed, open again), and after FOLDS of them within WINDOW_MS the
 * next opening breaks it, as the hinge passes BREAK_AT. It stays broken until it is repaired, the guest is started again or the
 * setting is turned off; nothing of it is kept on disk. Pure, the caller gives the clock (DuoBreakTest).
 */
final class DuoBreak {
    static final int FOLDS = 5;
    static final long WINDOW_MS = 180_000;
    static final float OPEN = 170f, CLOSED = 10f, BREAK_AT = 120f;

    /** The one of this app's guest: it outlives the screen. */
    static final DuoBreak GUEST = new DuoBreak();

    private final ArrayDeque<Long> folds = new ArrayDeque<>();
    /** It was open, closed since (half a fold), and it was closed and has not passed BREAK_AT since. */
    private boolean open, halfway, opening;
    private DuoCrack crack;
    private long brokeAt, run;
    private int last = -1;

    /** The crack, null while the screen is whole. */
    DuoCrack crack() {
        return crack;
    }

    /** Since when it has been broken (ms), on the clock angle() was given. */
    long brokeAt() {
        return brokeAt;
    }

    /** The hinge is at @angle at @now: true when the screen breaks just now, with a crack from @seed. */
    boolean angle(float angle, long now, long seed) {
        boolean breaks = false;
        if (angle <= CLOSED) {
            opening = true;
            halfway = open;
        }
        if (angle >= BREAK_AT && opening) {
            opening = false;
            while (!folds.isEmpty() && now - folds.peekFirst() > WINDOW_MS) {
                folds.removeFirst();
            }
            if (crack == null && folds.size() >= FOLDS) {
                crack = new DuoCrack(seed);
                if (crack.kind == last) {
                    crack = new DuoCrack(seed, (last + 1) % DuoCrack.KINDS);      // never twice the same in a row
                }
                last = crack.kind;
                brokeAt = now;
                folds.clear();
                breaks = true;
            }
        }
        if (angle >= OPEN) {
            if (halfway && crack == null) {
                folds.addLast(now);
                while (folds.size() > FOLDS) {
                    folds.removeFirst();
                }
            }
            halfway = false;
            open = true;
        }
        return breaks;
    }

    /** Whole again, and the count starts again. */
    void repair() {
        crack = null;
        folds.clear();
        open = halfway = opening = false;
    }

    /** The guest's run as it is known (@id, 0: none yet): another one than before has a whole screen. */
    void run(long id) {
        if (id != 0 && id != run) {
            if (run != 0) {
                repair();
            }
            run = id;
        }
    }
}
