package com.asoft.ios;

/**
 * Where the device stands on the home stage (StageView) and how the stage follows a swipe, without Android so a JVM test can
 * check it. The stage shows ONE device, the selected system, centred and large; the others wait at the sides, a whole stage
 * width away, and come in as the finger pulls. All of it is one number, the stage's position: the (fractional) index of the
 * system in the middle. At rest it is a whole number. A drag moves it, a release lets it settle on the nearer system (or the
 * next one on a fling); before the first and after the last it gives way with resistance, never wraps.
 * Boxes are left, top, width, height in px at full size.
 */
final class StageGeometry {
    private StageGeometry() {}

    /** A device away from the middle is drawn this much smaller and dimmer at one stage width away (it is out of sight there). */
    static final float SIDE_SCALE = 0.88f, SIDE_ALPHA = 0.45f;
    /** A phone's width over its height (DeviceView draws 0.488 plus its side buttons). */
    static final float PHONE_ASPECT = 0.50f;
    /** How far past the first or last system a finger can pull, in stage widths, however far it goes. */
    static final float RUBBER_MAX = 0.40f;
    /** A release faster than this (dp per second) moves on to the next system even when the drag was short. */
    static final float FLING_DP_PER_S = 500f;

    /** The height a device takes of the stage; one with versions leaves more above and below, where the next version shows. */
    static final float TALL = 0.84f, TALL_VERSIONS = 0.76f;
    /** The brightness of the version above or below: seen, but behind the one in the middle. */
    static final float VERSION_ALPHA = 0.7f;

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

    /** Where a device stands for a given stage position: its sideways move from the middle, its scale and its brightness. */
    static final class Pose {
        final float dx, scale, alpha;
        final boolean visible;

        Pose(float dx, float scale, float alpha, boolean visible) {
            this.dx = dx;
            this.scale = scale;
            this.alpha = alpha;
            this.visible = visible;
        }
    }

    /**
     * The box of each device at rest in the middle: all of them are centred (a swipe moves them sideways by their pose).
     * @param aspect aspect (width over height) of each device, in order
     * @param w the stage's width px, @param h its height px
     */
    static Box[] boxes(float[] aspect, float w, float h) {
        return boxes(aspect, new boolean[aspect.length], w, h);
    }

    /** @param versions which devices have another version above or below them */
    static Box[] boxes(float[] aspect, boolean[] versions, float w, float h) {
        Box[] out = new Box[aspect.length];
        for (int i = 0; i < aspect.length; i++) {
            out[i] = fit(aspect[i], w * 0.80f, h * (versions[i] ? TALL_VERSIONS : TALL), w / 2, h / 2);
        }
        return out;
    }

    /**
     * Device @index when the stage is at @pos on a stage @w px wide: it moves by its distance from the middle times the stage's
     * width, and is smaller and dimmer the further it is; a whole width away (or more) it is not drawn.
     */
    static Pose pose(int index, float pos, float w) {
        float p = index - pos;
        float a = Math.min(1f, Math.abs(p));
        return new Pose(p * w, 1f - (1f - SIDE_SCALE) * a, 1f - (1f - SIDE_ALPHA) * a, Math.abs(p) < 1f);
    }

    /**
     * How far apart two versions of a device stand (their middles), for a device @boxH high: at rest the next one, drawn smaller,
     * begins @gap under the one in the middle, so its top shows at the stage's bottom.
     */
    static float versionStep(float boxH, float gap) {
        return boxH * (1f + SIDE_SCALE) / 2f + gap;
    }

    /** Version @rank when the stage is at version @at: moved up or down by @step a version; the ones next to it stay in sight. */
    static Pose versionPose(int rank, float at, float step) {
        float p = rank - at;
        float a = Math.min(1f, Math.abs(p));
        return new Pose(p * step, 1f - (1f - SIDE_SCALE) * a, 1f - (1f - VERSION_ALPHA) * a, Math.abs(p) < 1.7f);
    }

    /** How much of its glow a device shows at the stage position @pos: full in the middle, none a whole index away. */
    static float glow(int index, float pos) {
        return Math.max(0f, 1f - Math.abs(index - pos));
    }

    /**
     * The stage's position while a finger has dragged @dx px sideways (positive: to the right) since the drag began at
     * @startPos, on a stage @w px wide with @count systems. Past either end it gives way: it follows the finger ever less and
     * never further than RUBBER_MAX of a stage width.
     */
    static float dragPos(float startPos, float dx, float w, int count) {
        float raw = startPos - dx / Math.max(1f, w);
        float max = Math.max(0, count - 1);
        if (raw < 0f) {
            return -rubber(-raw);
        }
        if (raw > max) {
            return max + rubber(raw - max);
        }
        return raw;
    }

    /** The pull past an end, in stage widths: about half the finger's at first, then ever less, at most RUBBER_MAX. */
    static float rubber(float over) {
        return RUBBER_MAX * (1f - 1f / (over * 1.4f + 1f));
    }

    /**
     * The system the stage settles on when the finger lifts at @pos, having started at @startPos, moving @velocity px per second
     * (negative: to the left, towards the next system). A fling of at least @flingPx per second moves one system on from where
     * the drag began; else the nearer system wins. Never past the first or last.
     */
    static int settle(float startPos, float pos, float velocity, float flingPx, int count) {
        if (count <= 0) {
            return 0;
        }
        int last = count - 1;
        int from = clamp(Math.round(startPos), last);
        int to = clamp(Math.round(pos), last);
        if (Math.abs(velocity) >= flingPx) {
            // finger to the left shows the next system; but not against a drag that has already gone the other way past the middle
            int step = velocity < 0 ? 1 : -1;
            int want = clamp(from + step, last);
            boolean against = step > 0 ? pos < from - 0.5f : pos > from + 0.5f;
            return against ? to : want;
        }
        return to;
    }

    private static int clamp(int i, int last) {
        return Math.max(0, Math.min(last, i));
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
