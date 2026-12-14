package com.asoft.ios;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

/** The devices' own wallpaper for a screen without a usable picture (ScreenLook): a calm wash in the system's own colours, a faint number. */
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
}

