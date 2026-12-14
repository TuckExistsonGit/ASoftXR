package com.asoft.ios;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;

/**
 * Three small letters "z" rising from the right of the sleeping robot's head, drawn by code over the scene's square (side
 * {@code S}, origin its top left corner). Time-driven: each letter has a phase {@code p} (0 to 1) that runs round by itself.
 * The numbers are for the head at rest and are all here, to be tuned in one place.
 */
final class BootZ {
    private BootZ() {}

    static final int LETTERS = 3;
    /** The letter's phase: {@code (seconds * RATE + i / LETTERS) mod 1}. */
    static final double RATE = 0.42;
    /** The letter's middle, in sides of the square: x = X0 + XP p + XWOBBLE sin(WOBBLE p + i); y = Y0 - YP p. */
    static final double X0 = 0.66, XP = 0.13, XWOBBLE = 0.015, WOBBLE = 9.0;
    static final double Y0 = 0.29, YP = 0.23;
    /** The letter's size, in sides of the square: SIZE0 + SIZEP p. */
    static final double SIZE0 = 0.026, SIZEP = 0.04;
    /** While the lid is up the letters start further out and up, clear of the antenna (in sides of the square). */
    static final double LID_X = 0.10, LID_Y = 0.06;
    /** The playheads between which the lid comes down, and the letters with it. */
    static final double LID_FROM = 2.35, LID_TO = 3.0;
    /** The letter's opacity: ALPHA sin(pi p), times the scene's share. */
    static final double ALPHA = 0.85;
    static final int COLOUR = 0xFFEAFFF3;
    /** The pictures a second wanted while the letters show (about). */
    static final long REDRAW_MS = 50;

    /** The phase of letter {@code i} at {@code millis}. */
    static double phase(int i, long millis) {
        double p = (millis / 1000.0 * RATE + (double) i / LETTERS) % 1.0;
        return p < 0 ? p + 1.0 : p;
    }

    static double x(int i, double p, double side) {
        return (X0 + XP * p + XWOBBLE * Math.sin(WOBBLE * p + i)) * side;
    }

    static double y(double p, double side) {
        return (Y0 - YP * p) * side;
    }

    /** How far the lid is up for the letters at the playhead: 1 up, 0 shut. */
    static double lid(double position) {
        double q = Math.max(0.0, Math.min(1.0, (position - LID_FROM) / (LID_TO - LID_FROM)));
        return 1.0 - q * q * (3.0 - 2.0 * q);
    }

    static double size(double p, double side) {
        return (SIZE0 + SIZEP * p) * side;
    }

    static double alpha(double p, double share) {
        return ALPHA * Math.sin(Math.PI * p) * Math.max(0.0, Math.min(1.0, share));
    }

    private static Paint paint;

    /** Draws the letters for {@code millis} on a scene whose square has its top left corner at ({@code left}, {@code top}). */
    static void draw(Canvas canvas, float left, float top, float side, float share, long millis, double lid) {
        if (paint == null) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            paint = p;
        }
        for (int i = 0; i < LETTERS; i++) {
            double p = phase(i, millis);
            double alpha = alpha(p, share);
            if (alpha <= 0.0) {
                continue;
            }
            float size = (float) size(p, side);
            paint.setTextSize(size);
            paint.setColor(Color.argb(Math.round((float) (255.0 * alpha)), 0xEA, 0xFF, 0xF3));
            // the letter's middle is at y: its baseline lies about a quarter of its size below that
            canvas.drawText("z", left + (float) (x(i, p, side) + LID_X * lid * side),
                    top + (float) (y(p, side) - LID_Y * lid * side) + 0.26f * size, paint);
        }
    }
}
