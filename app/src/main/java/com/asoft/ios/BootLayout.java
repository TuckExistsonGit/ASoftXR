package com.asoft.ios;

/**
 * Where the boot screen puts its parts for the stories of the box packs (BootPack version 2): the ring (one or two), the
 * picture's anchor, the texts and the opening's start, as numbers in pixels for a panel of {@code width} x {@code height}. No
 * Android classes, so a test covers it. iOS 27's screen has no layout of its own: BootPainter keeps its own numbers for it.
 *
 * <p>Three kinds. {@link #lock} is iOS 7's, whose picture is the whole screen. {@link #story} is the portrait picture of watchOS and iOS 16: the ring as iOS 27's, the texts under it; the
 * watch's arm reaches below the ring, so the texts go down by a share of the ring's radius that the pack says per frame.
 * {@link #mac} is the notebook: wide, the draft's own composition of 1920 x 1080 units scaled into the panel, the round ring
 * round the robot until the display widens, then a small ring in the column of texts at the right; not wide, the same
 * picture scaled to the width with the small ring and the texts under it. {@link #vision} is the notebook's composition for the
 * headset's story: its picture (an orchard round the robot) is wider than the 1920 units and runs off the panel's edges.
 */
final class BootLayout {
    /** The drafts' frame is 1920 x 1080 (wide) and the ring round the robot has a radius of 450 of its pixels. */
    private static final float COMP_W = 1920f, COMP_H = 1080f, COMP_R = 450f;
    /** The drafts' ring at the text column: its middle, its radius (58 units of 3 pixels), the column's middle. */
    private static final float RING2_X = 1510f, RING2_Y = 300f, RING2_R = 174f, TEXT_X = 1510f, TITLE_Y = 588f;
    /** The watch's texts go down by this many ring radii when its arm is up (the draft: 115 of its 150 units). */
    static final float DROP_RADII = 0.765f;
    /** iOS 7's composition: 1320 x 2640 units, the ring's middle at (660, 990), its radius 450. */
    private static final float LOCK_W = 1320f, LOCK_H = 2640f, LOCK_Y = 990f, LOCK_R = 450f;

    float unit;
    /** iOS 7: the screen slides out instead of opening from a disc. */
    boolean slide;
    /** 0 to 1: how far the ring and the texts have turned thin and white, for the light sky (iOS 7). */
    float white;
    /** The picture's measure: where the round ring round the robot is, whether it is drawn or not, and its radius. */
    float anchorX, anchorY, anchorR;
    float ringAlpha = 1f;
    boolean ring2;
    float ring2X, ring2Y, ring2R, ring2Alpha;
    boolean texts = true;
    /** The texts' scale (the macOS column has smaller ones), the unit they are made of, their centre and baselines. */
    float textK = 1f, textUnit;
    float textX, titleBase, lineStart, foldWidth;
    float hintX, hintBase, hintWidth;
    /** The opening starts from this rectangle (left, top, right, bottom) of the panel and corner, or from a disc at the anchor. */
    float[] hole;
    float holeCorner;

    private BootLayout() {}

    static float smooth(float x) {
        float q = Math.max(0f, Math.min(1f, x));
        return q * q * (3f - 2f * q);
    }

    /** watchOS and iOS 16: iOS 27's ring and texts, the picture over the ring, the texts {@code drop} (0 to 1) down. */
    static BootLayout story(int width, int height, boolean small, float drop) {
        BootLayout l = new BootLayout();
        l.unit = RootedBootFrame.unit(width, height);
        l.textUnit = l.unit;
        l.anchorX = width / 2f;
        if (small) {
            l.anchorR = BootPainter.ringRadius(width, height, true);
            l.anchorY = BootPainter.ringCentreShare(true) * height;
            l.texts = false;
        } else {
            l.anchorR = BootPainter.sceneRingRadius(width, height);
            l.anchorY = BootPainter.ringCentreShare(false) * height;
        }
        l.titleBase = l.anchorY + l.anchorR + 56f * l.unit + Math.max(0f, Math.min(1f, drop)) * DROP_RADII * l.anchorR;
        l.lineStart = l.titleBase + 34f * l.unit;
        l.textX = width / 2f;
        l.foldWidth = width - 48f * l.unit;
        l.hintX = width / 2f;
        l.hintBase = height - 56f * l.unit;
        l.hintWidth = width - 56f * l.unit;
        return l;
    }

    /**
     * iOS 7: the ring and the texts where {@link #story} has them, but the radius grows until the picture covers a panel
     * that is upright; {@code flat} (the pack's layout value) is how light the world has become.
     */
    static BootLayout lock(int width, int height, boolean small, float flat) {
        BootLayout l = story(width, height, small, 0f);
        if (height >= width) {
            float cover = Math.max(width * LOCK_R / LOCK_W, Math.max(l.anchorY * LOCK_R / LOCK_Y,
                    (height - l.anchorY) * LOCK_R / (LOCK_H - LOCK_Y)));
            if (cover > l.anchorR) {
                l.titleBase += cover - l.anchorR;
                l.lineStart += cover - l.anchorR;
                l.anchorR = cover;
            }
        }
        // a near square panel (an unfolded fold): the three lines and the seconds stay on it
        float over = l.lineStart + 2f * 23f * l.unit + 22f * l.unit + 16f * l.unit - height;
        if (over > 0f && !small) {
            l.titleBase -= over;
            l.lineStart -= over;
        }
        l.slide = true;
        l.white = Math.max(0f, Math.min(1f, flat));
        return l;
    }

    /**
     * macOS. {@code change} (0 to 1) is the pack's layout value: how far the picture has gone from the round robot to the
     * notebook. {@code box} and {@code holeBox} are the pack's (1/1000 of the ring's radius from the anchor; the hole may be null).
     */
    static BootLayout mac(int width, int height, boolean small, float change, int[] box, int[] holeBox, boolean landscapeGuest) {
        return wide(width, height, small, change, box, holeBox, landscapeGuest, 0.05f);
    }

    /** The robot with its arms, without the place round it, in 1/1000 of the ring's radius from the anchor: what must fit a panel that is not wide. */
    private static final int[] VISION_ROBOT = {-1000, -1000, 1000, 1000};

    /**
     * visionOS: the notebook's composition and its steps ({@code change}: how far the orchard has left the round ring), whose
     * picture is larger than the panel by design, so its box measures nothing here. {@code holeBox} is the headset's glass, round
     * at its ends.
     */
    static BootLayout vision(int width, int height, boolean small, float change, int[] holeBox) {
        return wide(width, height, small, change, VISION_ROBOT, holeBox, false, 0.45f);
    }

    /** {@code corner}: the opening's corner as a share of its height. */
    private static BootLayout wide(int width, int height, boolean small, float change, int[] box, int[] holeBox, boolean landscapeGuest,
            float corner) {
        BootLayout l = new BootLayout();
        float c = Math.max(0f, Math.min(1f, change));
        l.ring2 = true;
        l.ringAlpha = 1f - smooth(c / 0.35f);
        l.ring2Alpha = smooth((c - 0.55f) / 0.45f);
        l.textK = 0.8f;
        if (width > height) {
            float s = Math.min(width / COMP_W, height / COMP_H);
            float ox = (width - COMP_W * s) / 2f, oy = (height - COMP_H * s) / 2f;
            l.unit = 3f * s;
            l.textUnit = l.unit;
            l.anchorX = ox + 620f * s;
            l.anchorY = oy + 540f * s;
            l.anchorR = COMP_R * s;
            l.ring2X = ox + RING2_X * s;
            l.ring2Y = oy + RING2_Y * s;
            l.ring2R = RING2_R * s;
            l.textX = ox + TEXT_X * s;
            l.titleBase = oy + TITLE_Y * s;
            l.lineStart = l.titleBase + 34f * l.textK * l.unit;
            l.foldWidth = 700f * s;
            l.hintX = l.textX;
            l.hintBase = oy + 1020f * s;
            l.hintWidth = 640f * s;
        } else {
            l.unit = RootedBootFrame.unit(width, height);
            l.textUnit = l.unit;
            float half = 1.3f;
            float top = -1.1f, bottom = 1.5f;
            if (box != null) {
                half = Math.max(1f, Math.max(Math.abs(box[0]), Math.abs(box[2])) / 1000f);
                top = box[1] / 1000f;
                bottom = box[3] / 1000f;
            }
            l.anchorR = Math.min(0.4f * width, 0.47f * width / half);
            l.anchorX = width / 2f;
            // a landscape guest is shown in the middle of the portrait window (letterboxed): the notebook stands a little lower
            l.anchorY = (landscapeGuest ? 0.38f : 0.30f) * height - (top + bottom) / 2f * l.anchorR;
            l.ring2R = 0.387f * l.anchorR;
            l.ring2X = width / 2f;
            l.ring2Y = l.anchorY + bottom * l.anchorR + 18f * l.unit + l.ring2R;
            l.textK = 1f;
            l.textX = width / 2f;
            l.titleBase = l.ring2Y + l.ring2R + 44f * l.unit;
            l.lineStart = l.titleBase + 34f * l.unit;
            l.foldWidth = width - 48f * l.unit;
            l.hintX = width / 2f;
            l.hintBase = height - 56f * l.unit;
            l.hintWidth = width - 56f * l.unit;
            // never lower than the three lines and the seconds can stand on the panel (a short phone)
            float over = l.lineStart + 2f * 23f * l.unit + 22f * l.unit + 16f * l.unit - height;
            if (over > 0f) {
                l.anchorY -= over;
                l.ring2Y -= over;
                l.titleBase -= over;
                l.lineStart -= over;
            }
        }
        if (small) {
            l.texts = false;
        }
        if (holeBox != null) {
            float r = l.anchorR / 1000f;
            l.hole = new float[] {l.anchorX + holeBox[0] * r, l.anchorY + holeBox[1] * r, l.anchorX + holeBox[2] * r,
                    l.anchorY + holeBox[3] * r};
            l.holeCorner = corner * (l.hole[3] - l.hole[1]);
        }
        return l;
    }

    /**
     * iPhone Duo: the notebook's composition for the open book. A foldable's inner panel held upright is nearly square: there the
     * picture is made as small as it must be for the small ring and the texts to stand under it.
     */
    static BootLayout duo(int width, int height, boolean small, float change, int[] box, int[] holeBox) {
        if (!small && height > width) {
            // upright the screen's own buttons stand under the picture: all of it a little higher, so that the words end over them
            height = Math.round(height * 0.92f);
        }
        int[] b = box;
        if (box != null && width <= height) {
            // what stands under the picture (the gaps, the title, three lines and the seconds, 180 units) and 12 over it
            float room = height - 192f * RootedBootFrame.unit(width, height);
            float radius = Math.max(1f, room / ((box[3] - box[1]) / 1000f + 2f * 0.387f));
            int half = (int) Math.ceil(1000f * 0.47f * width / radius);
            b = new int[] {Math.min(box[0], -half), box[1], Math.max(box[2], half), box[3]};
        }
        BootLayout l = mac(width, height, small, change, b, holeBox, false);
        if (box != null && width > height) {
            // the second robot reaches out to the right further than the notebook does: the lines fold before its hand
            l.foldWidth = Math.min(l.foldWidth, 2f * (l.textX - l.anchorX - box[2] / 1000f * l.anchorR));
        }
        return l;
    }

    /** The ring's stroke in pixels (iOS 27's: 4 units, never under 2). */
    float stroke() {
        return Math.max(2f, (4f - 2f * white) * unit);
    }

    /** The small ring's stroke (the draft's line is two thirds of the round ring's). */
    float stroke2() {
        return Math.max(2f, 2.6f * unit);
    }
}
