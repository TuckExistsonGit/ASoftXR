package com.asoft.ios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/**
 * The controller's pointer, drawn by the app over visionOS's picture (the guest has none that hovers): a small ring, filled
 * while it pinches; in the goggles one for each eye where the lens shows that place (HostedLens.panelAt). It takes no
 * touches. It is also where a captured mouse's events arrive (HostedPad), which is why it can have the focus.
 */
final class HostedPadView extends View {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG),
            shade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float radius;
    private double u = 0.5, v = 0.5;
    private boolean shown, pinching;
    private float[] lens;
    private int[] picture;

    HostedPadView(Context c) {
        super(c);
        float density = c.getResources().getDisplayMetrics().density;
        radius = 7 * density;
        fill.setColor(0xccffffff);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2 * density);
        ring.setColor(0xffffffff);
        shade.setStyle(Paint.Style.STROKE);
        shade.setStrokeWidth(4 * density);
        shade.setColor(0x80000000);
        setFocusable(false);
    }

    /** @picture: where the flat picture is in this view, {x, y, width, height}; unused with @lens. */
    void show(double u, double v, boolean shown, boolean pinching, int[] picture, float[] lens) {
        this.u = u;
        this.v = v;
        this.shown = shown;
        this.pinching = pinching;
        this.picture = picture;
        this.lens = lens;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (!shown) {
            return;
        }
        if (lens != null) {
            for (int eye = 0; eye < 2; eye++) {
                double[] at = HostedLens.panelAt(lens, eye, u, v);
                dot(c, (float) at[0], (float) at[1]);
            }
        } else if (picture != null) {
            dot(c, (float) (picture[0] + u * picture[2]), (float) (picture[1] + v * picture[3]));
        }
    }

    private void dot(Canvas c, float x, float y) {
        float r = pinching ? radius * 0.75f : radius;
        c.drawCircle(x, y, r, shade);
        c.drawCircle(x, y, r, ring);
        if (pinching) {
            c.drawCircle(x, y, r, fill);
        }
    }
}
