package com.asoft.ios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * The setup's ring: the boot screen's ten parts (BootPainter: a dark track, round caps, a 3 degree gap, the first part at the
 * top, the brand gradient on what is lit) with the percentage in its middle.
 */
final class SetupRing extends FrameLayout {
    static final int PARTS = 10;

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), lit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final TextView centre;
    private float value;
    private boolean dim;

    SetupRing(Context c) {
        super(c);
        setWillNotDraw(false);
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeCap(Paint.Cap.ROUND);
        track.setColor(0xff2a2a2a);
        lit.setStyle(Paint.Style.STROKE);
        lit.setStrokeCap(Paint.Cap.ROUND);
        centre = new TextView(c);
        centre.setTextColor(Ui.TEXT);
        centre.setTypeface(Ui.SEMI);
        centre.setLetterSpacing(-0.03f);
        centre.setGravity(Gravity.CENTER);
        addView(centre, new LayoutParams(-1, -1, Gravity.CENTER));
    }

    /** @parts how many of the ten parts are lit (a part fills one after another); @text in the middle; @dim the ring waits (a stall). */
    void set(float parts, String text, boolean dim) {
        value = parts;
        this.dim = dim;
        centre.setText(text);
        centre.setTextSize(text != null && text.length() > 4 ? 22 : 40);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float stroke = Math.max(Ui.dp(getContext(), 4), getWidth() * 0.032f), half = stroke / 2f;
        oval.set(half, half, getWidth() - half, getHeight() - half);
        track.setStrokeWidth(stroke);
        lit.setStrokeWidth(stroke);
        lit.setShader(new SweepGradient(getWidth() / 2f, getHeight() / 2f,
                new int[] {BootPainter.BRAND_A, BootPainter.BRAND_B, BootPainter.BRAND_C, BootPainter.BRAND_A}, new float[] {0f, 0.35f, 0.7f, 1f}));
        lit.setAlpha(dim ? 110 : 255);
        float part = 360f / PARTS, gap = 3f;
        for (int i = 0; i < PARTS; i++) {
            float from = -90f + i * part + gap, sweep = part - 2f * gap;
            canvas.drawArc(oval, from, sweep, false, track);
            float share = SetupRun.partShare(value, i);
            if (share > 0f) {
                canvas.drawArc(oval, from, sweep * share, false, lit);
            }
        }
    }
}
