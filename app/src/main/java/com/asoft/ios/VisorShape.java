package com.asoft.ios;

/**
 * The outline of the headset's visor seen from the front, as numbers: a broad brow, round ends, a lobe under each eye and the
 * nose's cut-out between them (the PC window's drawing has the same curves, ui/gtk-visor.c.inc). Everything that draws it
 * (VisorArt on the home stage, MiniDevice in the strip) takes its points from here. No Android classes: a JVM test checks it.
 */
final class VisorShape {
    /** The glass's width over its height, down to the lobes. A 16:9 picture loses 4% of its height in it. */
    static final float GLASS_ASPECT = 1.86f;
    /** The nose cut-out's top, as a share of the glass's height: on the stage, and (deeper, to be seen) in the strip. */
    static final float NOSE = 0.845f, NOSE_SMALL = 0.70f;
    /** Room around the glass as shares of its height: the frame, the knobs standing on it, the light seal below. */
    static final float FRAME = 0.032f, KNOB = 0.07f, SEAL = 0.055f;
    /** The share of the view's width the framed glass takes; the band leaves through the rest. */
    static final float WIDTH_SHARE = 0.79f;

    /* the curves' handles: x from -1 to 1 about the centre line, y from 0 (the top) to 1 (the lobes) */
    static final float TX = 0.64f, SY = 0.105f, MY = 0.47f, LY = 0.80f, LX1 = 0.86f, LX = 0.56f, AX1 = 0.30f, AX2 = 0.17f;

    /** The glass: its centre line, its top there, half its width, its height down to the lobes, the nose's top. */
    final float cx, top, hw, gh, nose;

    VisorShape(float cx, float top, float hw, float gh, float nose) {
        this.cx = cx;
        this.top = top;
        this.hw = hw;
        this.gh = gh;
        this.nose = nose;
    }

    /** The visor as large as a view of w x h lets it be, with its frame, knobs, seal and band; centred. */
    static VisorShape fit(float w, float h) {
        float across = GLASS_ASPECT + 2 * FRAME, high = KNOB + FRAME + 1f + SEAL;
        float u = Math.max(0f, Math.min(w * WIDTH_SHARE / across, h / high));
        return new VisorShape(w / 2, (h - high * u) / 2 + (KNOB + FRAME) * u, GLASS_ASPECT * u / 2, u, NOSE);
    }

    /** The frame's width, px. */
    float frame() {
        return FRAME * gh;
    }

    float left() {
        return cx - hw;
    }

    float right() {
        return cx + hw;
    }

    float bottom() {
        return top + gh;
    }

    /** The same curves @d px inside (a negative @d: outside), the nose's cut-out as deep again as a rim @d wide needs. */
    VisorShape inset(float d) {
        return new VisorShape(cx, top + d, hw - d, gh - 2 * d, (nose * gh - 2 * d) / (gh - 2 * d));
    }

    /**
     * The outline, clockwise from the top of the centre line: that point, then six cubic curves of three points each
     * (38 numbers, x and y in turn). The last point is the first one.
     */
    float[] outline() {
        float[] u = {
                0, 0,
                TX, 0, 1, SY, 1, MY,
                1, LY, LX1, 1, LX, 1,
                AX1, 1, AX2, nose, 0, nose,
                -AX2, nose, -AX1, 1, -LX, 1,
                -LX1, 1, -1, LY, -1, MY,
                -1, SY, -TX, 0, 0, 0,
        };
        for (int i = 0; i < u.length; i += 2) {
            u[i] = cx + u[i] * hw;
            u[i + 1] = top + u[i + 1] * gh;
        }
        return u;
    }

    /**
     * A point on the top edge and the edge's tilt there: @t of the way from the centre line to the widest point, on side
     * @side (-1 the left, 1 the right), moved @out px away from the glass. {x, y, angle in degrees}.
     */
    float[] onTop(float t, int side, float out) {
        float m = 1 - t;
        float x = 3 * m * m * t * TX + 3 * m * t * t + t * t * t;
        float y = 3 * m * t * t * SY + t * t * t * MY;
        float dx = 3 * m * m * TX + 6 * m * t * (1 - TX);
        float dy = 6 * m * t * SY + 3 * t * t * (MY - SY);
        float tx = dx * hw, ty = dy * gh * side, len = (float) Math.hypot(tx, ty);
        if (len <= 0) {
            return new float[] {cx, top - out, 0};
        }
        return new float[] {cx + side * x * hw + ty / len * out, top + y * gh - tx / len * out,
                (float) Math.toDegrees(Math.atan2(ty, tx))};
    }

    /** The part of a @w x @h picture that fills the glass's box, centred: {left, top, right, bottom}. */
    int[] crop(int w, int h) {
        float want = 2 * hw / gh, have = (float) w / h;
        int cw = w, ch = h;
        if (have > want) {
            cw = Math.round(h * want);
        } else {
            ch = Math.round(w / want);
        }
        return new int[] {(w - cw) / 2, (h - ch) / 2, (w + cw) / 2, (h + ch) / 2};
    }
}
