package com.asoft.ios;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * The picture in the ring's middle as {@link BootPainter} draws it: frame A opaque, frame B over it at a fraction. Both
 * are opaque pictures, so that blend is a true lerp. Both boot screens use it (BootView, RootedBootArt); the frames come
 * from {@link BootFrames}. No Context. Used from the drawing thread only.
 */
final class BootScene implements BootPainter.Scene {
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF square = new RectF();
    private Bitmap a;
    private Bitmap b;
    private float fraction;
    private boolean sleeping;
    private long sleepMs;
    private double sleepLid;

    /** What the next picture shows: {@code a} (null: nothing), {@code b} over it at {@code fraction} (null: none). */
    void set(Bitmap a, Bitmap b, float fraction) {
        this.a = a;
        this.b = b;
        this.fraction = b == null ? 0f : fraction;
    }

    /** The sleeping robot's "z" letters show over the picture ({@code millis}: the clock they run by, {@code lid}: {@link BootZ#lid}). */
    void setSleeping(boolean sleeping, long millis, double lid) {
        this.sleepLid = lid;
        this.sleeping = sleeping;
        this.sleepMs = millis;
    }

    boolean hasPicture() {
        return a != null;
    }

    /**
     * While the picture fades in over black ({@code share} below 1) the two opacities are chosen so that the result is
     * still {@code share} of the lerp over the ground, which one pass of "A, then B over it" at {@code share} alone
     * would not give.
     */
    @Override
    public void draw(Canvas canvas, float centreX, float centreY, float side, float share) {
        if (a == null) {
            return;
        }
        square.set(centreX - side / 2f, centreY - side / 2f, centreX + side / 2f, centreY + side / 2f);
        float alphaB = share * fraction;
        float alphaA = alphaB >= 1f ? 0f : share * (1f - fraction) / (1f - alphaB);
        paint.setAlpha(Math.round(255f * Math.min(1f, alphaA)));
        canvas.drawBitmap(a, null, square, paint);
        if (alphaB > 0f && b != null) {
            paint.setAlpha(Math.round(255f * alphaB));
            canvas.drawBitmap(b, null, square, paint);
        }
        if (sleeping) {
            BootZ.draw(canvas, square.left, square.top, side, share, sleepMs, sleepLid);
        }
    }
}
