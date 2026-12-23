package com.asoft.ios;

import java.util.Random;

/**
 * The broken inner screen's damage, from a seed: a dead blot on the crease, a bright band of the panel's rows from it to one
 * side edge, a thin pair of columns from its lower tip to the bottom edge, a blue cast in the quarter between those two and a
 * hairline up the crease. In the inner panel's seen pixels (DuoGeometry.INNER_W x INNER_H), so the straight lines stay the
 * panel's own rows and columns. Pure (DuoCrackTest); DuoPainter draws it.
 */
final class DuoCrack {
    /** After this long (ms) since it broke everything stands still. */
    static final long DONE_MS = 700;

    final long seed;
    /** The blot's middle and size, and its outline as x, y pairs round it. */
    final float x, y, width, height;
    final float[] blot;
    /** The band goes to the right edge, else to the left one. */
    final boolean right;
    /** The band's middle row and its height. */
    final float band, thick;
    /** The thin lines along the band: offset from its middle, width, ARGB. */
    final float[] lineAt, lineWidth;
    final int[] lineColor;
    /** The column pair: the middle of the dark gap between them, the gap and each line's width. */
    final float column, gap, first, second;

    // The outline in half widths and half heights: a spindle, pointed up and down, a bulge to each side, the left one rounder.
    private static final float[] SHAPE = {
            0f, -1f, 0.16f, -0.70f, 0.26f, -0.44f, 0.60f, -0.27f, 0.88f, -0.02f, 0.70f, 0.22f, 0.32f, 0.36f, 0.24f, 0.62f, 0.05f, 1f,
            -0.22f, 0.70f, -0.32f, 0.44f, -0.72f, 0.32f, -0.98f, 0.10f, -1f, -0.10f, -0.78f, -0.28f, -0.40f, -0.40f, -0.22f, -0.64f};
    /** Points between two of the shape's. */
    private static final int SMOOTH = 5;
    private static final int[] TINTS = {0xff00e5ff, 0xff2e7bff, 0xffb8f6ff, 0xff14a8d8, 0xff5ad2ff};

    DuoCrack(long seed) {
        this.seed = seed;
        Random r = new Random(seed * 0x9E3779B97F4A7C15L);
        r.nextInt();
        float w = DuoGeometry.INNER_W, h = DuoGeometry.INNER_H;
        x = w / 2 + between(r, -10, 10);
        y = h * between(r, 0.45f, 0.70f);
        width = w * between(r, 0.052f, 0.070f);
        height = h * between(r, 0.18f, 0.23f);
        right = r.nextBoolean();
        float[] p = SHAPE.clone();
        for (int i = 2; i < p.length; i += 2) {
            // (the two tips stay where they are)
            if (i != 16) {
                p[i] += between(r, -0.07f, 0.07f);
                p[i + 1] += between(r, -0.04f, 0.04f);
            }
        }
        blot = curve(p, x, y, width / 2, height / 2);
        band = y + h * between(r, -0.012f, 0.012f);
        thick = h * between(r, 0.030f, 0.040f);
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
        column = x + between(r, 6, 22) * (right ? 1 : -1);
        gap = between(r, 5, 8);
        first = between(r, 5, 8);
        second = between(r, 3, 6);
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
