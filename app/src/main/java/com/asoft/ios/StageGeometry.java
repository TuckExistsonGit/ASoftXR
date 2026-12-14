package com.asoft.ios;

/**
 * Where the devices stand on the home stage (StageView), without Android so a JVM test can check that every box stays inside the
 * stage at any size. Boxes are left, top, width, height in px at the "front" size; a device behind is drawn smaller by BACK_SCALE.
 * One device is centred. Two stand as the mock has them: the first (a phone) low at the left, the second (a MacBook) high at
 * the right, overlapping, whichever of them is in front.
 */
final class StageGeometry {
    private StageGeometry() {}

    /** How much smaller a device behind is drawn, and how much of its brightness it keeps (DESIGN.md: about 55%). */
    static final float BACK_SCALE = 0.88f, BACK_ALPHA = 0.55f;
    /** A phone's width over its height (DeviceView draws 0.488 plus its side buttons). */
    static final float PHONE_ASPECT = 0.50f;

    /** One box: left, top, width, height. */
    static final class Box {
        final float x, y, w, h;

        Box(float x, float y, float w, float h) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }
    }

    /**
     * @param widths aspect (width over height) of each device, in order; one or two
     * @param w the stage's width px, @param h its height px
     */
    static Box[] boxes(float[] aspect, float w, float h) {
        Box[] out = new Box[aspect.length];
        if (aspect.length == 1) {
            out[0] = fit(aspect[0], w * 0.80f, h * 0.84f, (w) / 2, h / 2);
            return out;
        }
        // the first: low at the left; the second: high at the right
        Box a = fit(aspect[0], w * 0.46f, h * 0.88f, 0, 0);
        Box b = fit(aspect[1], w * 0.80f, h * 0.70f, 0, 0);
        float ax = w * 0.03f, ay = h - a.h;
        float bx = w - b.w, by = h * 0.04f;
        out[0] = new Box(ax, ay, a.w, a.h);
        out[1] = new Box(bx, by, b.w, b.h);
        return out;
    }

    /**
     * The glow's reach along one axis: @want, but never past the stage's edge from the centre @c on a stage @size long, so the
     * glow's last ring (alpha 0) lies inside the view. A glow cut by the view's edge shows as a rectangle.
     */
    static float glowRadius(float c, float size, float want) {
        return Math.max(1f, Math.min(want, Math.min(c, size - c)));
    }

    /** The largest box of @aspect inside maxW x maxH, centred on (cx, cy) (the top-left corner when cx and cy are 0). */
    private static Box fit(float aspect, float maxW, float maxH, float cx, float cy) {
        float bw = maxW, bh = bw / aspect;
        if (bh > maxH) {
            bh = maxH;
            bw = bh * aspect;
        }
        return new Box(cx - bw / 2, cy - bh / 2, bw, bh);
    }
}
