package com.asoft.ios;

import java.util.Random;

/**
 * The broken inner screen's damage, from a seed. Every broken iPhone Duo in the pictures this follows (five of them) broke at the
 * same place: on the crease, about three fifths of the way down, with the band of dead rows to the right edge and the column from
 * there straight down. What differs is how it looks, and those are the KINDS. In the inner panel's seen pixels
 * (DuoGeometry.INNER_W x INNER_H), so the straight lines stay the panel's own rows and columns. Pure (DuoBreakTest); DuoPainter
 * draws it.
 */
final class DuoCrack {
    /** After this long (ms) since it broke everything stands still. */
    static final long DONE_MS = 700;

    /**
     * BLOT: a black blot, a cyan-white band of several lines, a pair of columns. WIDE: a broad flat cyan band from a slim dark
     * tear, dark lines up the crease. THIN: a thin white line with a violet one under it, no blot. GLOW: a white band with a strong
     * blue glow. DOUBLE: two white lines and a white column.
     */
    static final int BLOT = 0, WIDE = 1, THIN = 2, GLOW = 3, DOUBLE = 4, KINDS = 5;

    final long seed;
    final int kind;
    /** The blot's middle and size (0: none), and its outline as x, y pairs round it. */
    final float x, y, width, height;
    final float[] blot;
    /** The band's middle row and its height (0: only the lines), and its colours from its upper edge to its lower one. */
    final float band, thick;
    final int[] core;
    /** The band's light around it: its strength and how far it reaches to each side. */
    final float glow, spread;
    /** The strength of the cyan towards the right edge, and of the blue cast in the quarter below the band. */
    final float edge, cast;
    /** The thin lines along the band: offset from its middle, width, ARGB. */
    final float[] lineAt, lineWidth;
    final int[] lineColor;
    /** The columns down from the damage: offset from x, width, ARGB. The first row of them is @tip. */
    final float[] columnAt, columnWidth;
    final int[] columnColor;
    final float tip;
    /** The dark line up the crease: its width and strength. */
    final float above, aboveDark;

    // The outline in half widths and half heights: a spindle, pointed up and down, a bulge to each side, the left one rounder.
    private static final float[] SHAPE = {
            0f, -1f, 0.16f, -0.70f, 0.26f, -0.44f, 0.60f, -0.27f, 0.88f, -0.02f, 0.70f, 0.22f, 0.32f, 0.36f, 0.24f, 0.62f, 0.05f, 1f,
            -0.22f, 0.70f, -0.32f, 0.44f, -0.72f, 0.32f, -0.98f, 0.10f, -1f, -0.10f, -0.78f, -0.28f, -0.40f, -0.40f, -0.22f, -0.64f};
    /** Points between two of the shape's. */
    private static final int SMOOTH = 5;
    private static final int[] TINTS = {0xc800e5ff, 0xc82e7bff, 0xc8b8f6ff, 0xc814a8d8, 0xc85ad2ff};
    private static final int[] CYAN = {0x0040c8ff, 0xff48ccff, 0xffd8fbff, 0xffffffff, 0xffeaffff, 0xff6adcff, 0x0030a0ff},
            FLAT = {0xff0c3a44, 0xff7ff0f4, 0xff92f7f6, 0xff8cf5f5, 0xff86f3f4, 0xff74eaf0, 0xff0c3a44},
            WHITE = {0x008cc0ff, 0xffb4dcff, 0xffffffff, 0xffffffff, 0xffffffff, 0xffa8d4ff, 0x005a90ff};

    DuoCrack(long seed) {
        this(seed, new Random(seed * 0x9E3779B97F4A7C15L).nextInt(KINDS));
    }

    DuoCrack(long seed, int kind) {
        this.seed = seed;
        this.kind = kind;
        Random r = new Random(seed * 0x9E3779B97F4A7C15L);
        r.nextInt();
        float w = DuoGeometry.INNER_W, h = DuoGeometry.INNER_H;
        x = w / 2 + between(r, -4, 4);
        band = h * between(r, 0.575f, 0.605f);
        y = band + h * between(r, -0.008f, 0.008f);
        boolean torn = kind == BLOT || kind == WIDE || kind == GLOW;
        width = !torn ? 0 : w * (kind == BLOT ? between(r, 0.056f, 0.068f) : between(r, 0.016f, 0.022f));
        height = !torn ? 0 : h * (kind == BLOT ? between(r, 0.20f, 0.23f) : between(r, 0.10f, 0.13f));
        float[] p = SHAPE.clone();
        for (int i = 2; i < p.length; i += 2) {
            // (the two tips stay where they are)
            if (i != 16) {
                p[i] += between(r, -0.07f, 0.07f);
                p[i + 1] += between(r, -0.04f, 0.04f);
            }
        }
        blot = curve(p, x, y, width / 2, height / 2);
        tip = torn ? y + height * 0.46f : band;
        switch (kind) {
            case WIDE:
                thick = h * between(r, 0.052f, 0.060f);
                core = FLAT;
                glow = 0.25f;
                spread = 1.2f;
                edge = 0.25f;
                cast = 0f;
                lineAt = new float[] {thick * between(r, -0.3f, 0.3f)};
                lineWidth = new float[] {3f};
                lineColor = new int[] {0x50d8ffff};
                columnAt = new float[] {-7f, 5f};
                columnWidth = new float[] {8f, between(r, 13f, 17f)};
                columnColor = new int[] {0xe0080c10, 0xffe4f2a0};
                above = 9f;
                aboveDark = 0.85f;
                break;
            case THIN:
                thick = h * between(r, 0.014f, 0.018f);
                core = WHITE;
                glow = 0.55f;
                spread = 4.5f;
                edge = 0.15f;
                cast = 0f;
                lineAt = new float[] {thick * 0.30f, h * between(r, 0.024f, 0.029f)};
                lineWidth = new float[] {6f, 7f};
                lineColor = new int[] {0xc87ff0dc, 0xf0b040f0};
                columnAt = new float[] {0f};
                columnWidth = new float[] {5f};
                columnColor = new int[] {0xe8b8cc70};
                above = 0f;
                aboveDark = 0f;
                break;
            case GLOW:
                thick = h * between(r, 0.034f, 0.042f);
                core = WHITE;
                glow = 1f;
                spread = 3.2f;
                edge = 0f;
                cast = 0.75f;
                lineAt = lineWidth = new float[0];
                lineColor = new int[0];
                columnAt = new float[] {2f};
                columnWidth = new float[] {between(r, 9f, 12f)};
                columnColor = new int[] {0xffe6ecb4};
                above = 5f;
                aboveDark = 0.6f;
                break;
            case DOUBLE:
                thick = 0f;
                core = WHITE;
                glow = 0f;
                spread = 0f;
                edge = 0f;
                cast = 0f;
                float apart = h * between(r, 0.013f, 0.017f);
                lineAt = new float[] {-apart, apart};
                lineWidth = new float[] {between(r, 15f, 19f), between(r, 13f, 17f)};
                lineColor = new int[] {0xffffffff, 0xfff4fbff};
                columnAt = new float[] {0f};
                columnWidth = new float[] {between(r, 13f, 17f)};
                columnColor = new int[] {0xffffffff};
                above = 0f;
                aboveDark = 0f;
                break;
            default:
                thick = h * between(r, 0.032f, 0.040f);
                core = CYAN;
                glow = 1f;
                spread = 3f;
                edge = 0.63f;
                cast = 1f;
                int lines = 4 + r.nextInt(3);
                lineAt = new float[lines];
                lineWidth = new float[lines];
                lineColor = new int[lines];
                for (int i = 0; i < lines; i++) {
                    // spread over the band, one in each share of it
                    lineAt[i] = thick * ((i + between(r, 0.15f, 0.85f)) / lines - 0.5f) * 1.15f;
                    lineWidth[i] = between(r, 3f, 8f);
                    lineColor[i] = TINTS[r.nextInt(TINTS.length)];
                }
                columnAt = new float[] {0f, 6f, 13f};
                columnWidth = new float[] {between(r, 5f, 8f), 7f, between(r, 3f, 6f)};
                columnColor = new int[] {0xf4dcfff0, 0xd004101c, 0xd8b4f4e4};
                above = 2.5f;
                aboveDark = 0.31f;
                break;
        }
    }

    private static float between(Random r, float a, float b) {
        return a + (b - a) * r.nextFloat();
    }

    // A closed Catmull-Rom curve through the points, as a polyline.
    private static float[] curve(float[] p, float cx, float cy, float rx, float ry) {
        int n = p.length / 2;
        float[] out = new float[n * SMOOTH * 2];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < SMOOTH; j++) {
                float t = j / (float) SMOOTH;
                for (int a = 0; a < 2; a++) {
                    float p0 = p[2 * ((i + n - 1) % n) + a], p1 = p[2 * i + a], p2 = p[2 * ((i + 1) % n) + a], p3 = p[2 * ((i + 2) % n) + a];
                    float v = 0.5f * (2 * p1 + (p2 - p0) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t * t + (3 * p1 - p0 - 3 * p2 + p3) * t * t * t);
                    out[2 * (i * SMOOTH + j) + a] = a == 0 ? cx + v * rx : cy + v * ry;
                }
            }
        }
        return out;
    }

    // ---- how it comes, @ms since it broke ----------------------------------------------------------------------------

    /** The blot's size, of its whole: it appears and grows first. */
    static float grown(long ms) {
        return 0.12f + 0.88f * DuoGeometry.smooth(ms / 280f);
    }

    /** How far the lines have run from the blot to their edges, 0 to 1. */
    static float reach(long ms) {
        return DuoGeometry.smooth((ms - 280) / 130f);
    }

    /** The lines' light: they waver twice, softly, then stand. */
    static float light(long ms) {
        return 1f - 0.45f * dip(ms, 470) - 0.3f * dip(ms, 590);
    }

    private static float dip(long ms, long at) {
        return Math.max(0f, 1f - Math.abs(ms - at) / 45f);
    }
}
