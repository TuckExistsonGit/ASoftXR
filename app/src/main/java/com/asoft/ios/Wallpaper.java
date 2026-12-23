package com.asoft.ios;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

/**
 * The devices' own wallpaper for a screen without a usable picture (ScreenLook): a calm wash in the system's own colours, a faint
 * number; iOS 7's iPhone has a bright one with soft lights and a thin number.
 */
final class Wallpaper {
    private Wallpaper() {}

    /** A coarse grid of @b's pixels for ScreenLook; null for a missing or recycled bitmap. */
    static int[] sample(Bitmap b) {
        if (b == null || b.isRecycled() || b.getWidth() < 2 || b.getHeight() < 2) {
            return null;
        }
        final int n = 16;
        int[] out = new int[n * n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                out[y * n + x] = b.getPixel(x * (b.getWidth() - 1) / (n - 1), y * (b.getHeight() - 1) / (n - 1));
            }
        }
        return out;
    }

    /** Draws it over @s in the colours of @tint (the system's own, ScreenLook.quietStops); @label (may be null) as a large faint number low on the screen. */
    static void draw(Canvas c, RectF s, String label, int[] tint, Paint p, float density) {
        p.setShader(new LinearGradient(s.left, s.top, s.right, s.bottom, ScreenLook.quietStops(tint),
                new float[] {0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(s, p);
        // a soft light high on the left, so the wash is not a flat ramp
        p.setShader(new RadialGradient(s.left + s.width() * 0.25f, s.top + s.height() * 0.2f, s.width() * 0.9f,
                new int[] {0x40a6a0ff, 0x00a6a0ff}, null, Shader.TileMode.CLAMP));
        c.drawRect(s, p);
        p.setShader(null);
        if (label != null) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x26ffffff);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            p.setTextSize(s.width() * 0.42f);
            c.drawText(label, s.centerX(), s.centerY() + s.width() * 0.15f, p);
        }
    }

    /** The bright one's wash, top to bottom, and its soft lights: {x, y (shares of the screen), radius (of its width), colour}. */
    private static final int[] BRIGHT = {0xff74dcf2, 0xff4f97f0, 0xff6d63df, 0xffc2599f, 0xfff6786f, 0xffffb26b};
    private static final float[][] LIGHTS = {{0.18f, 0.12f, 0.70f}, {0.92f, 0.34f, 0.55f}, {0.08f, 0.62f, 0.62f}, {0.78f, 0.90f, 0.75f}};
    private static final int[] LIGHT_COLORS = {0x80d8fbff, 0x66a99bff, 0x70ff8fc4, 0x70ffe0a0};

    /**
     * iOS 7's: a bright gradient, soft out-of-focus lights and @label (may be null) as a large hair-thin number. All our own: no
     * picture of Apple's.
     */
    static void drawBright(Canvas c, RectF s, String label, Paint p) {
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(s.left, s.top, s.left + s.width() * 0.3f, s.bottom, BRIGHT, null, Shader.TileMode.CLAMP));
        c.drawRect(s, p);
        for (int i = 0; i < LIGHTS.length; i++) {
            float x = s.left + s.width() * LIGHTS[i][0], y = s.top + s.height() * LIGHTS[i][1], r = s.width() * LIGHTS[i][2];
            p.setShader(new RadialGradient(x, y, r, new int[] {LIGHT_COLORS[i], LIGHT_COLORS[i] & 0x00ffffff}, null, Shader.TileMode.CLAMP));
            c.drawCircle(x, y, r, p);
        }
        // a few lights in focus enough to show their rim, as behind glass
        p.setShader(null);
        float[][] discs = {{0.74f, 0.17f, 0.13f}, {0.24f, 0.36f, 0.07f}, {0.82f, 0.64f, 0.09f}, {0.30f, 0.83f, 0.17f}};
        for (float[] d : discs) {
            float x = s.left + s.width() * d[0], y = s.top + s.height() * d[1], r = s.width() * d[2];
            p.setShader(new RadialGradient(x, y, r, new int[] {0x12ffffff, 0x2effffff, 0x00ffffff}, new float[] {0f, 0.82f, 1f},
                    Shader.TileMode.CLAMP));
            c.drawCircle(x, y, r, p);
        }
        p.setShader(null);
        if (label != null) {
            p.setColor(0xf2ffffff);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
            p.setTextSize(s.width() * 0.78f);
            c.drawText(label, s.centerX(), s.top + s.height() * 0.50f, p);
        }
    }
}
