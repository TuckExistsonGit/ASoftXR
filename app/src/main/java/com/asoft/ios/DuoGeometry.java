package com.asoft.ios;

/**
 * Where the drawn iPhone Duo and its lit picture are for a hinge angle, in one area of the screen. Numbers only (DuoGeometryTest);
 * DuoPainter draws them.
 *
 * <p>The body is two pages at a hinge, measured in the Duo's own pixels. With the cover lit the right page faces the viewer with the
 * cover on it, and the back half swings out from behind it to the left, seen from its metal side. With the inner screen lit both
 * pages face the viewer, their outer edges nearer while the Duo is not flat. The picture itself is never bent or stretched: it is an
 * upright rectangle with one scale, that of the hinge's edge.
 */
final class DuoGeometry {
    private DuoGeometry() {}

    static final int COVER = 0, INNER = 1;
    /** The panels as they are seen (the inner one is mounted turned, DuoTurn). */
    static final int COVER_W = 1398, COVER_H = 2034, INNER_W = 2853, INNER_H = 2007;
    /** One page of the body, its metal and black rim included, and the hinge's edge beside the closed cover. */
    static final float PAGE_W = 1466f, PAGE_H = 2092f, SPINE = 40f;
    /** The angle at which iOS changes panels when the Duo opens. */
    static final float SWAP = 85f;
    /** How far the back half reaches out at the swap (of a page's width), and how much lower its far edge looks. */
    private static final float OUT = 0.60f, FAR = 0.22f;
    /** How much taller the inner pages' outer edges look at the swap, and how much of that they come sideways. */
    private static final float NEAR = 0.085f, NEAR_X = 0.22f;

    /** The numbers of a state, in screen pixels: the hinge's x and top, the scale, and the two outer edges (x, top, bottom). */
    static final int HX = 0, HY = 1, S = 2, LX = 3, LT = 4, LB = 5, RX = 6, RT = 7, RB = 8, SIZE = 9;

    static float smooth(float x) {
        float q = Math.max(0f, Math.min(1f, x));
        return q * q * (3f - 2f * q);
    }

    /** How far the back half is out, 0 to 1 (the cover lit), and how far the inner pages are from flat, 1 to 0. */
    static float out(float angle) {
        return (float) Math.sin(Math.PI / 2 * Math.max(0f, Math.min(1f, angle / SWAP)));
    }

    static float bent(float angle) {
        return (float) Math.cos(Math.PI / 2 * Math.max(0f, Math.min(1f, (angle - SWAP) / (180f - SWAP))));
    }

    /** The state of @panel lit at @angle, as large as fits (@l, @t, @r, @b) and centred, into @to (SIZE numbers). */
    static void at(int panel, float angle, float l, float t, float r, float b, float[] to) {
        float w = Math.max(1f, r - l), h = Math.max(1f, b - t);
        if (panel == COVER) {
            float o = out(angle), ext = OUT * PAGE_W * o, whole = SPINE + ext + PAGE_W;
            float s = Math.min(w / whole, h / PAGE_H);
            float top = t + (h - PAGE_H * s) / 2, drop = PAGE_H * s * FAR * o / 2;
            float x = l + (w - whole * s) / 2;
            to[S] = s;
            to[HX] = x + (SPINE + ext) * s;
            to[HY] = top;
            to[LX] = x;
            to[LT] = top + drop;
            to[LB] = top + PAGE_H * s - drop;
            to[RX] = to[HX] + PAGE_W * s;
            to[RT] = top;
            to[RB] = top + PAGE_H * s;
        } else {
            float n = NEAR * bent(angle), page = PAGE_W * (1f + n * NEAR_X);
            float s = Math.min(w / (2 * page), h / (PAGE_H * (1f + n)));
            float top = t + (h - PAGE_H * s) / 2, rise = PAGE_H * s * n / 2;
            to[S] = s;
            to[HX] = l + w / 2;
            to[HY] = top;
            to[LX] = to[HX] - page * s;
            to[RX] = to[HX] + page * s;
            to[LT] = to[RT] = top - rise;
            to[LB] = to[RB] = top + PAGE_H * s + rise;
        }
    }

    /** @a on its way to @b, @t 0 to 1. */
    static void between(float[] a, float[] b, float t, float[] to) {
        for (int i = 0; i < SIZE; i++) {
            to[i] = a[i] + (b[i] - a[i]) * t;
        }
    }

    /** The picture of @panel in state @s: left, top, right, bottom. Always the panel's own shape, whatever state (another panel's too). */
    static void picture(int panel, float[] s, float[] to) {
        float k = s[S], w = panel == COVER ? COVER_W : INNER_W, h = panel == COVER ? COVER_H : INNER_H;
        float x = panel == COVER ? s[HX] + (PAGE_W - COVER_W) / 2 * k : s[HX] - INNER_W / 2f * k, y = s[HY] + (PAGE_H - h) / 2 * k;
        to[0] = x;
        to[1] = y;
        to[2] = x + w * k;
        to[3] = y + h * k;
    }

    /** A picture alone (no body drawn): as large as fits and centred. */
    static void alone(int w, int h, float l, float t, float r, float b, float[] to) {
        float s = Math.min(Math.max(1f, r - l) / w, Math.max(1f, b - t) / h);
        to[0] = (l + r - w * s) / 2;
        to[1] = (t + b - h * s) / 2;
        to[2] = to[0] + w * s;
        to[3] = to[1] + h * s;
    }

    /** What the screen is divided into: the body's area and the fold control's; the side bar has the rest. */
    static final class Room {
        final float[] body = new float[4], fold = new float[4];
        /** Upright: the side bar's row begins here (y). Sideways: its column begins here (x). */
        float bar;
    }

    /** The side bar's strip, and the fold control's, in dp: below the body upright, right of it sideways. */
    static final float BAR_DP = 52f, FOLD_DP = 148f, FOLD_SIDE_DP = 176f, GAP_DP = 6f;

    /**
     * The room on a view of @w x @h with @cut (left, top, right, bottom) taken by the cutout; @fold: the control is there. Upright
     * the bar's row is right under the body and the control under it; sideways the control is right of the body and the bar at the
     * far right. The guest is under neither.
     */
    static void room(float w, float h, float[] cut, float dp, boolean fold, Room to) {
        boolean upright = h >= w;
        float gap = GAP_DP * dp, l = cut[0] + gap, t = cut[1] + gap, r = w - cut[2] - (upright ? gap : 0), b = h - cut[3] - (upright ? 0 : gap);
        if (upright) {
            float f = fold ? Math.min(FOLD_DP * dp, h * 0.24f) : 0;
            to.fold[0] = l;
            to.fold[2] = r;
            to.fold[3] = b;
            to.fold[1] = b - f;
            to.bar = b - f - BAR_DP * dp;
            set(to.body, l, t, r, to.bar);
        } else {
            float f = fold ? Math.min(FOLD_SIDE_DP * dp, w * 0.24f) : 0;
            to.bar = r - BAR_DP * dp;
            to.fold[0] = to.bar - f;
            to.fold[1] = t;
            to.fold[2] = to.bar;
            to.fold[3] = b;
            set(to.body, l, t, to.fold[0], b);
        }
    }

    private static void set(float[] a, float l, float t, float r, float b) {
        a[0] = l;
        a[1] = t;
        a[2] = r;
        a[3] = b;
    }
}
