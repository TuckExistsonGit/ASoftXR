package com.asoft.ios;

import java.util.ArrayList;
import java.util.List;

/**
 * What the fold view's buffers hold (HostedFoldView, fold.sock), for each panel: the newest frame's buffer, the buffers a newer
 * frame replaced and that go back to the engine once the GPU is done with them, whether the panel is on, and how strongly its
 * picture shows on its glass. Pure; the caller gives the clock (DuoFramesTest).
 */
final class DuoFrames {
    static final int PANELS = 2;
    /** A replaced buffer goes back after this many looks at the clock, one a display frame: two further frames have been drawn then. */
    static final int RELEASE_AFTER = 3;
    /** A picture comes onto dark glass, or leaves it, in this long (ms). */
    static final float FADE_MS = 200f;

    /** A buffer to give back: XHVR's words. */
    static final class Back {
        final int panel, index, sequence;
        private int age;

        Back(int panel, int index, int sequence) {
            this.panel = panel;
            this.index = index;
            this.sequence = sequence;
        }
    }

    private static final class Panel {
        Back newest;
        /** The engine's word (XHVP); a frame says on too. */
        boolean on = true;
        /** In this period of wanting: the engine said something about the panel; a frame of it came. */
        boolean known, got;
        /** The picture's strength was @from at @since and goes towards on ? 1 : 0. */
        float from;
        long since;

        float alpha(long now) {
            if (newest == null) {
                return 0f;
            }
            float step = Math.max(0, now - since) / FADE_MS;
            return on ? Math.min(1f, from + step) : Math.max(0f, from - step);
        }

        void turn(boolean to, long now) {
            from = alpha(now);
            since = now;
            on = to;
        }
    }

    private final Panel[] panels = {new Panel(), new Panel()};
    private final List<Back> retired = new ArrayList<>();

    /** Frames are wanted again (XHVW 1): what the panels say from here on counts, a kept picture is not shown before they do. */
    void period() {
        for (Panel p : panels) {
            p.known = p.got = false;
        }
    }

    /** XHVS. */
    void frame(int panel, int index, int sequence, long now) {
        Panel p = panels[panel];
        if (p.newest == null || !p.on) {
            float a = p.alpha(now);
            p.on = true;
            p.from = a;
            p.since = now;
        }
        // (an index the engine took again before it was given back is no longer ours to give)
        for (int i = retired.size() - 1; i >= 0; i--) {
            if (retired.get(i).panel == panel && retired.get(i).index == index) {
                retired.remove(i);
            }
        }
        if (p.newest != null && p.newest.index != index) {
            retired.add(p.newest);
        }
        p.newest = new Back(panel, index, sequence);
        p.known = p.got = true;
    }

    /** XHVP. A panel that comes on again waits for its next frame. */
    void power(int panel, boolean on, long now) {
        Panel p = panels[panel];
        p.known = true;
        if (!on && p.on) {
            p.turn(false, now);
        }
    }

    /** The buffer that holds @panel's picture, -1 without one. */
    int index(int panel) {
        Back b = panels[panel].newest;
        return b == null ? -1 : b.index;
    }

    /** How strongly @panel's picture shows now, 0 (dark glass) to 1. */
    float alpha(int panel, long now) {
        Panel p = panels[panel];
        return p.known ? p.alpha(now) : 0f;
    }

    /** Some picture is on its way in or out. */
    boolean fading(long now) {
        for (Panel p : panels) {
            float a = p.alpha(now);
            if (p.newest != null && (p.on ? a < 1f : a > 0f)) {
                return true;
            }
        }
        return false;
    }

    /** Each panel has said in this period what there is to show: its newest picture, or that it is off. */
    boolean fresh() {
        for (Panel p : panels) {
            if (!p.known || p.on && !p.got) {
                return false;
            }
        }
        return true;
    }

    /** Buffers are waiting to go back, or a dark panel's last picture is still to be dropped. */
    boolean pending() {
        for (Panel p : panels) {
            if (!p.on && p.newest != null) {
                return true;
            }
        }
        return !retired.isEmpty();
    }

    /** One display frame went by: the buffers to give back now. */
    List<Back> tick(long now) {
        List<Back> out = new ArrayList<>();
        for (int i = 0; i < retired.size(); i++) {
            Back b = retired.get(i);
            if (++b.age >= RELEASE_AFTER) {
                out.add(b);
                retired.remove(i--);
            }
        }
        for (Panel p : panels) {
            // a panel that is off and dark drops its last frame
            if (!p.on && p.newest != null && p.alpha(now) == 0f) {
                retired.add(p.newest);
                p.newest = null;
            }
        }
        return out;
    }

    /** The connection is over: nothing is held, nothing is given back. */
    void reset() {
        retired.clear();
        for (int i = 0; i < panels.length; i++) {
            panels[i] = new Panel();
        }
    }
}
