package com.asoft.ios;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;
import android.view.View;

/**
 * The drawn iPhone Duo on a phone that folds: it opens from closed to where the phone's own hinge is, and from there it bends as
 * the phone does. The hinge is listened to only while this is seen. A phone without one (the adb demo) sees it open.
 */
final class DuoHello extends View {
    private final DuoPainter painter = new DuoPainter();
    private final DuoPainter.Picture cover = new DuoPainter.Picture(), inner = new DuoPainter.Picture();
    private final DuoAngle angle = new DuoAngle(DuoAngle.CLOSED);
    private final float[] at = new float[DuoGeometry.SIZE];
    private final boolean still, folds;
    private boolean listening, met;

    private final SensorEventListener hinge = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent e) {
            float a = DuoAngle.held(e.values[0]);
            if (met && !still) {
                angle.follow(a);
            } else {
                meet(a);
            }
            invalidate();
        }

        @Override
        public void onAccuracyChanged(Sensor s, int accuracy) {}
    };

    DuoHello(Context c, boolean still) {
        super(c);
        this.still = still;
        folds = DuoMode.phoneFolds(c);
        cover.bitmap = wallpaper(280, 407);
        inner.bitmap = wallpaper(571, 402);
        cover.alpha = inner.alpha = 1f;
    }

    /** The lights of its wallpaper: x, y and radius in shares of the picture, and the colour. */
    private static final float[][] LIGHTS = {{0.12f, 1.05f, 0.85f}, {0.95f, 0.02f, 0.9f}, {0.62f, 0.78f, 0.5f}, {0.3f, 0.2f, 0.45f}};
    private static final int[] COLORS = {0xffff8a4c, 0xff2f7bff, 0xffe0457b, 0xff5b3fd6};

    /** A wallpaper of our own: a warm light and a cool one that meet at the fold. */
    private static Bitmap wallpaper(int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(0xff0b1030);
        Paint p = new Paint(Paint.DITHER_FLAG);
        for (int i = 0; i < LIGHTS.length; i++) {
            float[] l = LIGHTS[i];
            int rgb = COLORS[i] & 0xffffff;
            p.setShader(new RadialGradient(l[0] * w, l[1] * h, l[2] * w, new int[] {0xf0000000 | rgb, 0x80000000 | rgb, rgb},
                    new float[] {0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            c.drawPaint(p);
        }
        return b;
    }

    /** The first angle: a slow opening up to it, or there at once with the animations off. */
    private void meet(float a) {
        met = true;
        if (still) {
            angle.follow(a);
            for (long t = 0; angle.moving(); t += 1000) {
                angle.tick(t);
            }
        } else {
            angle.sweep(a);
        }
    }

    @Override
    public void onVisibilityAggregated(boolean seen) {
        super.onVisibilityAggregated(seen);
        listen(seen);
    }

    @Override
    protected void onDetachedFromWindow() {
        listen(false);
        super.onDetachedFromWindow();
    }

    private void listen(boolean on) {
        if (on == listening) {
            return;
        }
        listening = on;
        if (!folds) {
            if (on && !met) {
                meet(DuoAngle.OPEN);
                invalidate();
            }
            return;
        }
        SensorManager m = getContext().getSystemService(SensorManager.class);
        if (on) {
            m.registerListener(hinge, m.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE), SensorManager.SENSOR_DELAY_GAME);
        } else {
            m.unregisterListener(hinge);
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        if (getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        angle.tick(SystemClock.uptimeMillis());
        // room at the sides, and for the far edge that stands towards the viewer
        float x = getWidth() * 0.09f, y = getHeight() * 0.1f;
        DuoGeometry.at(angle.at(), x, y, getWidth() - x, getHeight() - y, at);
        painter.book(c, at, angle.at(), cover, inner, -1, null);
        if (angle.moving() && listening) {
            postInvalidateOnAnimation();
        }
    }
}
