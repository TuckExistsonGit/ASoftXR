package com.asoft.ios;

import android.content.Context;
import android.content.res.Configuration;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.HandlerThread;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Whether this phone folds like a book, as the iPhone Duo does: the first run and "what's new" then show the Duo to it. */
final class PhoneFold {
    private PhoneFold() {}

    /**
     * Pure rule: @angle the hinge's (NaN: it did not say), @wDp x @hDp the screen the app is on now. An inner screen is wide and
     * nearly square; closed, the app is on a cover screen shaped like a phone's. A flip phone is tall when open and its cover is
     * small and square, so neither fits it.
     */
    static boolean book(float angle, int wDp, int hDp) {
        int small = Math.min(wDp, hDp), large = Math.max(wDp, hDp);
        if (small <= 0) {
            return false;
        }
        float shape = (float) large / small;
        return small >= 500 && shape < 1.7f || angle < 30f && shape >= 1.4f;
    }

    /** Blocking for a moment (the hinge is asked once): not on the UI thread. */
    static boolean book(Context c) {
        if (!DuoMode.phoneFolds(c)) {
            return false;
        }
        Configuration k = c.getResources().getConfiguration();
        float angle = hinge(c);
        boolean book = book(angle, k.screenWidthDp, k.screenHeightDp);
        AppLog.note(c, "fold: hinge at " + angle + ", screen " + k.screenWidthDp + " x " + k.screenHeightDp + " dp: " + (book ? "a book" : "no book"));
        return book;
    }

    /** The hinge's angle now, NaN when it does not say one soon (it reports at once when it is asked). */
    private static float hinge(Context c) {
        float[] at = {Float.NaN};
        CountDownLatch said = new CountDownLatch(1);
        HandlerThread t = new HandlerThread("asoft-hinge");
        t.start();
        SensorManager m = c.getSystemService(SensorManager.class);
        SensorEventListener l = new SensorEventListener() {
            @Override
            public void onSensorChanged(SensorEvent e) {
                at[0] = e.values[0];
                said.countDown();
            }

            @Override
            public void onAccuracyChanged(Sensor s, int accuracy) {}
        };
        try {
            m.registerListener(l, m.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE), SensorManager.SENSOR_DELAY_GAME, new Handler(t.getLooper()));
            return said.await(400, TimeUnit.MILLISECONDS) ? at[0] : Float.NaN;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Float.NaN;
        } finally {
            m.unregisterListener(l);
            t.quitSafely();
        }
    }
}
