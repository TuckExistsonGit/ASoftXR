package com.asoft.ios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * A tiny device outline for the home's strip of systems (SystemStrip): a phone with the island (iOS 27), a notebook (macOS), a
 * watch (watchOS) or a phone with a Home button (iOS 16), drawn as a thin line, so the strip says what each system looks like
 * without a picture. How bright the line is says the system's place: full when it is the selected one, dimmer when not, faint
 * with a small plus inside when it is not set up (a bare outline with a plus is the big device's "faint with a plus" look). A
 * green dot at its corner says the system runs or starts.
 */
final class MiniDevice extends View {
    private final HomeSystem.Device kind;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private boolean on, there = true;
    private float bright = 1f;

    MiniDevice(Context c, HomeSystem.Device kind) {
        super(c);
        this.kind = kind;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Ui.dp(c, 1.4f));
        p.setStrokeCap(Paint.Cap.ROUND);
    }

    /** The system runs or starts: the dot. */
    void setOn(boolean on) {
        this.on = on;
        invalidate();
    }

    /** @bright the line's brightness 0..1; @there false: the system is not set up (a plus inside). */
    void setLook(float bright, boolean there) {
        this.bright = bright;
        this.there = there;
        invalidate();
    }

    /** The size it wants, dp (width, height). */
    static int[] sizeDp(HomeSystem.Device kind) {
        switch (kind) {
            case WATCH:
                return new int[] {19, 26};
            case MAC:
                return new int[] {32, 22};
            default:
                return new int[] {17, 30};
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), sw = p.getStrokeWidth() / 2;
        p.setStyle(Paint.Style.STROKE);
        p.setColor(Ui.TEXT);
        p.setAlpha(Math.round(255 * bright));
        if (kind == HomeSystem.Device.WATCH) {
            float cw = w - 2 * sw - Ui.dp(getContext(), 2), ch = h * 0.64f;
            r.set(sw, (h - ch) / 2, sw + cw, (h + ch) / 2);
            c.drawRoundRect(r, cw * 0.3f, cw * 0.3f, p);
            // the band, off both ends
            float bx1 = sw + cw * 0.22f, bx2 = sw + cw * 0.78f;
            c.drawLine(bx1, 0, bx1, r.top, p);
            c.drawLine(bx2, 0, bx2, r.top, p);
            c.drawLine(bx1, r.bottom, bx1, h, p);
            c.drawLine(bx2, r.bottom, bx2, h, p);
            // the crown
            c.drawLine(sw + cw + sw, h * 0.42f, sw + cw + sw, h * 0.54f, p);
        } else if (kind == HomeSystem.Device.MAC) {
            // the lid, and the base under it a little wider
            float lh = h * 0.80f, over = w * 0.06f;
            r.set(w * 0.10f, sw, w * 0.90f, lh);
            c.drawRoundRect(r, w * 0.05f, w * 0.05f, p);
            float by = h - sw - Ui.dp(getContext(), 1);
            c.drawLine(over, by, w - over, by, p);
        } else {
            r.set(sw, sw, w - sw, h - sw);
            float rad = w * (kind == HomeSystem.Device.IPHONE_HOME ? 0.18f : 0.3f);
            c.drawRoundRect(r, rad, rad, p);
            if (kind == HomeSystem.Device.IPHONE_HOME) {
                c.drawCircle(w / 2, h - h * 0.1f, Math.max(1f, w * 0.1f), p);
            } else {
                c.drawLine(w * 0.38f, h * 0.09f, w * 0.62f, h * 0.09f, p);
            }
        }
        if (!there) {
            // not set up: a small plus on the screen
            float cx = w / 2, cy = kind == HomeSystem.Device.MAC ? h * 0.40f : h / 2, k = Math.min(w, h) * 0.17f;
            c.drawLine(cx - k, cy, cx + k, cy, p);
            c.drawLine(cx, cy - k, cx, cy + k, p);
        }
        if (on) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(Ui.ROBOT);
            p.setAlpha(255);
            c.drawCircle(w - Ui.dp(getContext(), 1), Ui.dp(getContext(), 1.5f), Ui.dp(getContext(), 2.5f), p);
        }
    }
}
