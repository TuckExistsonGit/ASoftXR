package com.asoft.ios;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;

/**
 * The picture in the ring's middle as {@link BootPainter} draws it: frame A opaque, frame B over it at a fraction. Both
 * are opaque pictures, so that blend is a true lerp. Both boot screens use it (BootView, RootedBootArt); the frames come
 * from {@link BootFrames}. No Context. Used from the drawing thread only.
 *
 * <p>A pack of the box kind (BootPack version 2: watchOS, iOS 16, macOS) is not a square: its frames fill the box the pack
 * names, in 1/1000 of the ring's radius from the ring's middle, and carry alpha, so the painter draws them over the ring.
 * Frames with alpha are added in a layer (A at its share plus B at its share), which is the true lerp of the two: "A, then
 * B over it" makes every half-clear part (the robot's glass body) denser as B comes in and clear again at the next frame,
 * a pulse that is plain to see when a boot stage is slow and one pair of frames stays for long.
 */
final class BootScene implements BootPainter.Scene {
    private static final PorterDuffXfermode ADD = new PorterDuffXfermode(PorterDuff.Mode.ADD);
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF square = new RectF();
    private final RectF boxRect = new RectF();
    private Bitmap a;
    private Bitmap b;
    private float fraction;
    private boolean sleeping;
    private long sleepMs;
    private double sleepLid;
    private int[] box;
    private boolean overRing;
    private float paramA, paramB;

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

    /** The picture's box ({@link BootPack#box}, null for a square pack) and whether the ring is drawn under it. */
    void setBox(int[] box, boolean overRing) {
        this.box = box;
        this.overRing = overRing && box != null;
    }

    /** The layout values of the two frames shown (BootPack.layout); the scene's own is their blend. */
    void setParams(float a, float b) {
        this.paramA = a;
        this.paramB = b;
    }

    /** The layout value of the picture now, 0 to 1: frame A's, towards frame B's by the fraction. */
    float param() {
        return paramA + (paramB - paramA) * (b == null ? 0f : fraction);
    }

    @Override
    public boolean overRing() {
        return overRing;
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
        // the square stays the robot's measure (the sleeping letters); a box picture is drawn in its own box
        RectF target = square;
        if (box != null) {
            float radius = side / BootPainter.SCENE_SIDE / 1000f;
            boxRect.set(centreX + box[0] * radius, centreY + box[1] * radius, centreX + box[2] * radius, centreY + box[3] * radius);
            target = boxRect;
        }
        if (overRing && b != null && fraction > 0f) {
            int layer = canvas.saveLayer(target, null);
            paint.setAlpha(Math.round(255f * share * (1f - fraction)));
            canvas.drawBitmap(a, null, target, paint);
            paint.setXfermode(ADD);
            paint.setAlpha(Math.round(255f * share * fraction));
            canvas.drawBitmap(b, null, target, paint);
            paint.setXfermode(null);
            canvas.restoreToCount(layer);
            if (sleeping) {
                BootZ.draw(canvas, square.left, square.top, side, share, sleepMs, sleepLid);
            }
            return;
        }
        float alphaB = share * fraction;
        float alphaA = alphaB >= 1f ? 0f : share * (1f - fraction) / (1f - alphaB);
        paint.setAlpha(Math.round(255f * Math.min(1f, alphaA)));
        canvas.drawBitmap(a, null, target, paint);
        if (alphaB > 0f && b != null) {
            paint.setAlpha(Math.round(255f * alphaB));
            canvas.drawBitmap(b, null, target, paint);
        }
        if (sleeping) {
            BootZ.draw(canvas, square.left, square.top, side, share, sleepMs, sleepLid);
        }
    }
}
