package com.asoft.ios;

/**
 * A finger on the Duo's book while it rests in between: which screen it is on, and where on it. "Seen" pixels are the panel's
 * picture as the eye has it (DuoGeometry's COVER_W x COVER_H, INNER_W x INNER_H); the guest takes its frame's. Pure (DuoTouchTest).
 */
final class DuoTouch {
    private DuoTouch() {}

    /** From this angle on the finger is the inner screen's, from that one down the cover's; between them the lit one's. */
    static final float INNER_FROM = 95f, COVER_UNTIL = 85f;

    static int target(float angle, int lit) {
        return angle >= INNER_FROM ? DuoGeometry.INNER : angle <= COVER_UNTIL ? DuoGeometry.COVER : lit;
    }

    /**
     * Where (@x, @y) is on @panel's picture in state @s, into @to (two numbers, seen pixels). False when it is not on that glass;
     * with @held (a finger that came down on it and moved) it is kept on the glass's edge instead, false only if there is no glass.
     */
    static boolean seen(float[] s, int panel, float x, float y, boolean held, float[] to) {
        float[] at = new float[2];
        float hx = s[DuoGeometry.HX], fx = s[DuoGeometry.FX];
        boolean outer = fx > hx;
        float w = panel == DuoGeometry.COVER ? DuoGeometry.COVER_W : DuoGeometry.INNER_W,
                h = panel == DuoGeometry.COVER ? DuoGeometry.COVER_H : DuoGeometry.INNER_H;
        if (panel == DuoGeometry.COVER) {
            if (!outer || !DuoGeometry.onLeaf(s, x, y, at)) {
                return false;
            }
            to[0] = at[0] - DuoGeometry.COVER_U;
            to[1] = at[1] - DuoGeometry.COVER_V;
        } else if (!outer && x < hx) {
            if (!DuoGeometry.onLeaf(s, x, y, at)) {
                return false;
            }
            to[0] = DuoGeometry.HALF_W - at[0];
            to[1] = at[1] - DuoGeometry.INNER_V;
        } else {
            // the leaf, its outer face up, lies before the right page
            if (!held && outer && DuoGeometry.onLeaf(s, x, y, at) && at[0] >= 0 && at[0] <= DuoGeometry.PAGE_W && at[1] >= 0
                    && at[1] <= DuoGeometry.PAGE_H) {
                return false;
            }
            DuoGeometry.onPage(s, x, y, at);
            if (!held && at[0] < 0) {
                return false;
            }
            to[0] = DuoGeometry.HALF_W + at[0];
            to[1] = at[1] - DuoGeometry.INNER_V;
        }
        if (held) {
            to[0] = Math.max(0, Math.min(w - 1, to[0]));
            to[1] = Math.max(0, Math.min(h - 1, to[1]));
            return true;
        }
        return to[0] >= 0 && to[0] < w && to[1] >= 0 && to[1] < h;
    }

    /**
     * The frame pixel {x, y} under the seen (@x, @y) of @panel, for a frame of @w x @h shown turned by @turn (DuoTurn); @band: a
     * finger coming down this near the picture's top or bottom (seen pixels) is put on the edge (HostedTouch.mapDown), 0: nowhere.
     */
    static int[] frame(int panel, float x, float y, int turn, int w, int h, float band) {
        int sw = DuoTurn.shownW(turn, w, h), sh = DuoTurn.shownH(turn, w, h);
        float pw = panel == DuoGeometry.COVER ? DuoGeometry.COVER_W : DuoGeometry.INNER_W,
                ph = panel == DuoGeometry.COVER ? DuoGeometry.COVER_H : DuoGeometry.INNER_H;
        int fx = HostedTouch.map(x * sw / pw, sw, sw), fy = HostedTouch.mapDown(y * sh / ph, sh, sh, band * sh / ph);
        return new int[] {DuoTurn.frameX(turn, fx, fy, w, h), DuoTurn.frameY(turn, fx, fy, w, h)};
    }

    /**
     * A bitmap of a frame (@w x @h) to the seen pixels of @panel: the affine {a, b, c, d, e, f} with X = a x + b y + c and
     * Y = d x + e y + f.
     */
    static float[] toSeen(int panel, int turn, int w, int h) {
        float kx = (float) (panel == DuoGeometry.COVER ? DuoGeometry.COVER_W : DuoGeometry.INNER_W) / DuoTurn.shownW(turn, w, h),
                ky = (float) (panel == DuoGeometry.COVER ? DuoGeometry.COVER_H : DuoGeometry.INNER_H) / DuoTurn.shownH(turn, w, h);
        switch (turn & 3) {
            case 1:
                return new float[] {0, -kx, h * kx, ky, 0, 0};
            case 2:
                return new float[] {-kx, 0, w * kx, 0, -ky, h * ky};
            case 3:
                return new float[] {0, kx, 0, -ky, 0, w * ky};
            default:
                return new float[] {kx, 0, 0, 0, ky, 0};
        }
    }
}
