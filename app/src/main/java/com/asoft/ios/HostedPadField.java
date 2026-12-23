package com.asoft.ios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** The sensitivity page's test field, drawn under the app's ring: PadTargets, and lines that scrolling moves. */
final class HostedPadField extends View {
    private final PadTargets targets;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
            words = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private double yaw, pitch;

    HostedPadField(Context c, PadTargets targets) {
        super(c);
        this.targets = targets;
        density = c.getResources().getDisplayMetrics().density;
        line.setStrokeWidth(density);
        line.setColor(Ui.LINE);
        words.setColor(Ui.DIM);
        words.setTextSize(12 * density);
        words.setTextAlign(Paint.Align.CENTER);
        setBackgroundColor(0xff111113);
    }

    void looks(double yaw, double pitch) {
        this.yaw = yaw;
        this.pitch = pitch;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), step = w / 8;
        float dx = (float) Math.IEEEremainder(-targets.across * step / 4, step), dy = (float) Math.IEEEremainder(targets.up * step / 4, step);
        for (float x = dx; x < w + step; x += step) {
            c.drawLine(x, 0, x, h, line);
        }
        for (float y = dy; y < h + step; y += step) {
            c.drawLine(0, y, w, y, line);
        }
        for (int i = 0; i < PadTargets.AT.length; i++) {
            fill.setColor(targets.hit(i) ? 0xff30d158 : 0xff48484a);
            c.drawCircle((float) (PadTargets.AT[i][0] * w), (float) (PadTargets.AT[i][1] * h), (float) (PadTargets.RADIUS * w), fill);
        }
        // in the middle at the top: the dots are at the corners and at the centre
        c.drawText("Hit " + targets.count() + " of " + PadTargets.AT.length, w / 2, 16 * density, words);
        if (yaw != 0 || pitch != 0) {
            c.drawText("Look " + Math.round(Math.toDegrees(yaw)) + "\u00b0 left, " + Math.round(Math.toDegrees(pitch)) + "\u00b0 up",
                    w / 2, 32 * density, words);
        }
    }
}
