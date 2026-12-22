package com.asoft.ios;

/**
 * The goggles' lens correction (visionOS in Cardboard goggles, HostedGoggles): pure math, no Android class, so that JVM tests run
 * it (HostedLensTest). cpp/goggles.c does the same per pixel, with the numbers of {@link #params}.
 *
 * A lens with its axis at a point of the panel shows a panel point at distance r from that point (in units of the lens's distance
 * to the panel) under an angle whose tangent is r (1 + k1 r^2 + k2 r^4): the further out, the more it is spread (pincushion). So
 * the panel point is given the picture's point at that tangent, which draws the picture as a barrel, and the eye sees it straight.
 * The guest's picture is flat: its edge is at the tangent of half its field of view, {@link #guestTangents}.
 *
 * The numbers are the Cardboard v2 viewer's, as the public Cardboard code lists them: lens to panel 39 mm, lenses 64 mm apart,
 * k1 0.34, k2 0.55. Both eyes see the same picture, its middle on each lens's axis: a picture far away.
 */
final class HostedLens {
    static final double K1 = 0.34, K2 = 0.55, LENS_TO_PANEL_MM = 39;
    /** The distance between the lenses' axes on the panel, in mm. */
    static final int EYES_MM = 64, EYES_MIN = 54, EYES_MAX = 74;
    /** The picture's size in percent; 100: every angle is the guest's own. */
    static final int SIZE = 100, SIZE_MIN = 60, SIZE_MAX = 140, SIZE_STEP = 5;
    /** How many numbers {@link #params} gives. */
    static final int PARAMS = 20;

    private HostedLens() {
    }

    static int eyes(int mm) {
        return Math.max(EYES_MIN, Math.min(EYES_MAX, mm));
    }

    static int size(int percent) {
        return Math.max(SIZE_MIN, Math.min(SIZE_MAX, percent));
    }

    /** The tangent under which the lens shows a panel point @r lens distances from its axis. */
    static double seen(double r) {
        double q = r * r;
        return r * (1 + K1 * q + K2 * q * q);
    }

    /** {@link #seen} backwards: where on the panel (lens distances from the axis) the tangent @t is seen. */
    static double panel(double t) {
        double a = Math.abs(t), r = Math.min(a, 1);
        // Newton's steps on a rising, convex function: past the first one they come down onto the root
        for (int i = 0; i < 40; i++) {
            double q = r * r, step = (seen(r) - a) / (1 + 3 * K1 * q + 5 * K2 * q * q);
            r -= step;
            if (Math.abs(step) < 1e-12) {
                break;
            }
        }
        return t < 0 ? -r : r;
    }

    /**
     * The tangents of half the guest's field of view, {across, down}: wakeboardd's virtual headset takes 45 degrees to each side
     * and the height from the frame's shape (rt_v201_display_init: tan(pi/4), and that divided by width / height). 1920 x 1080 is
     * 90 by 58.7 degrees.
     */
    static double[] guestTangents(int frameW, int frameH) {
        return new double[] {1, frameW > 0 && frameH > 0 ? (double) frameH / frameW : 9 / 16.0};
    }

    /** A density a phone can have, else @fallback (some phones report nonsense in xdpi / ydpi). */
    static double dpi(double reported, double fallback) {
        return reported >= 120 && reported <= 1000 ? reported : fallback;
    }

    /**
     * What goggles.c draws with, for a view of @w x @h pixels (the whole panel, landscape) of @dpiX, @dpiY dots an inch and a
     * guest frame of @frameW x @frameH: {w, h, the tangents of the picture's right and bottom edge, k1, k2, lens distances a
     * pixel across and down}, then for the left and the right eye {the lens axis x, y, and the rectangle the picture can reach:
     * left, top, right, bottom}. Null when there is nothing to draw on.
     */
    static float[] params(int w, int h, double dpiX, double dpiY, int frameW, int frameH, int eyesMm, int sizePercent) {
        if (w < 2 || h < 1 || !(dpiX > 0) || !(dpiY > 0)) {
            return null;
        }
        double[] t = guestTangents(frameW, frameH);
        double size = size(sizePercent) / 100.0;
        double ax = t[0] * size, ay = t[1] * size;
        double px = 25.4 / dpiX / LENS_TO_PANEL_MM, py = 25.4 / dpiY / LENS_TO_PANEL_MM;
        double apart = eyes(eyesMm) / 25.4 * dpiX / 2, middle = w / 2.0, cy = h / 2.0;
        // the picture's corners are drawn nearer to the axis than its edges' middles are, so these two bound it
        double reachX = panel(ax) / px, reachY = panel(ay) / py;
        float[] p = new float[PARAMS];
        double[] head = {w, h, ax, ay, K1, K2, px, py};
        for (int i = 0; i < head.length; i++) {
            p[i] = (float) head[i];
        }
        for (int eye = 0; eye < 2; eye++) {
            double cx = eye == 0 ? middle - apart : middle + apart;
            double from = eye == 0 ? 0 : Math.floor(middle), to = eye == 0 ? Math.floor(middle) : w;
            int o = 8 + 6 * eye;
            p[o] = (float) cx;
            p[o + 1] = (float) cy;
            p[o + 2] = (float) clamp(Math.floor(cx - reachX), from, to);
            p[o + 3] = (float) clamp(Math.floor(cy - reachY), 0, h);
            p[o + 4] = (float) clamp(Math.ceil(cx + reachX), from, to);
            p[o + 5] = (float) clamp(Math.ceil(cy + reachY), 0, h);
        }
        return p;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /**
     * The point of the guest's picture drawn at the view's pixel (@x, @y), {0..1 across, 0..1 down}, or null where it is black.
     * The shader's own steps, for the tests.
     */
    static double[] pictureAt(float[] p, double x, double y) {
        double[] n = viewAt(p, x, y);
        double u = 0.5 + n[0] / 2, v = 0.5 - n[1] / 2;
        return u < 0 || u > 1 || v < 0 || v > 1 ? null : new double[] {u, v};
    }

    /**
     * The same point in the picture's normalized coordinates, {x, y}: -1 to 1 across it, y up, beyond that past its edges, where the
     * camera behind visionOS goes on (cpp/visioncam.c draws each eye with exactly this).
     */
    static double[] viewAt(float[] p, double x, double y) {
        int o = 8 + 6 * (x < Math.floor(p[0] / 2.0) ? 0 : 1);
        double dx = (x - p[o]) * p[6], dy = (y - p[o + 1]) * p[7], q = dx * dx + dy * dy;
        double f = 1 + p[4] * q + p[5] * q * q;
        return new double[] {dx * f / p[2], -dy * f / p[3]};
    }

    /** A touch anywhere is a click at the pointer, the middle of the picture: {x, y} in the frame's pixels. */
    static int[] click(int frameW, int frameH) {
        return new int[] {Math.max(0, frameW / 2), Math.max(0, frameH / 2)};
    }

    /**
     * What the goggles' button (a finger anywhere on the panel) does, by how long it was down. Nothing reaches the guest while the
     * finger is down, so that leaving or Home is never a held click:
     * shorter than {@link #HOME_MS} and let go: a click; from there to {@link #LEAVE_MS} and let go: Home; still down at
     * {@link #LEAVE_MS}: the goggles are left. With head tracking the first short press, when the phone is in the goggles, is a
     * recentre (HostedHeadSensor says what that is) and no click.
     */
    static final class Button {
        static final int HOME_MS = 700, LEAVE_MS = 2000;

        interface Out {
            void click();

            void home();

            void recentre();

            void leave();
        }

        private final Out out;
        private boolean aim, down;
        private long since;

        /** @aimFirst: the first short press recentres. */
        Button(Out out, boolean aimFirst) {
            this.out = out;
            aim = aimFirst;
        }

        /** The finger went down at @ms (a clock that only goes on). */
        void down(long ms) {
            if (!down) {
                down = true;
                since = ms;
            }
        }

        /** The finger is up at @ms; @cancelled: Android took the touch, it is no press. */
        void up(long ms, boolean cancelled) {
            if (!down) {
                return;
            }
            down = false;
            long held = ms - since;
            if (cancelled) {
                return;
            }
            if (held >= LEAVE_MS) {
                out.leave();
            } else if (held >= HOME_MS) {
                out.home();
            } else if (aim) {
                aim = false;
                out.recentre();
            } else {
                out.click();
            }
        }

        /** The finger has been down for LEAVE_MS. */
        void held() {
            if (down) {
                down = false;
                out.leave();
            }
        }
    }
}
