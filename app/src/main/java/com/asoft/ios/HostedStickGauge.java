package com.asoft.ios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** One stick as it is now: its raw place in a circle, and the dead zone. */
final class HostedStickGauge extends View {
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG), zone = new Paint(Paint.ANTI_ALIAS_FLAG),
            dot = new Paint(Paint.ANTI_ALIAS_FLAG), words = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String name;
    private final float density;
    private float x, y;
    private double dead;

    HostedStickGauge(Context c, String name) {
        super(c);
        this.name = name;
        density = c.getResources().getDisplayMetrics().density;
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2 * density);
        ring.setColor(Ui.DIM);
        zone.setColor(0x40ffffff);
        dot.setColor(0xffffffff);
        words.setColor(Ui.DIM);
        words.setTextSize(12 * density);
        words.setTextAlign(Paint.Align.CENTER);
    }

    void stick(float x, float y) {
        this.x = x;
        this.y = y;
        invalidate();
    }

    void dead(double dead) {
        this.dead = dead;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float cx = getWidth() / 2f, r = Math.min(getWidth() / 2f, (getHeight() - 16 * density) / 2f) - 4 * density, cy = r + 4 * density;
        c.drawCircle(cx, cy, (float) (r * dead), zone);
        c.drawCircle(cx, cy, r, ring);
        c.drawCircle(cx + Math.max(-1, Math.min(1, x)) * r, cy + Math.max(-1, Math.min(1, y)) * r, 4 * density, dot);
        c.drawText(name, cx, getHeight() - 3 * density, words);
    }
}
