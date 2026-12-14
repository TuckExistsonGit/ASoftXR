package com.asoft.ios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * A tiny device outline for the "More systems" row: a phone (iOS 26), a phone with a Home button (iOS 16) or a watch, drawn as a
 * thin line in the secondary grey, so the row says what each system looks like without a picture. A green dot at its corner
 * says the system is running or starting.
 */
final class MiniDevice extends View {
    private final HomeSystem.Device kind;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private boolean on;

    MiniDevice(Context c, HomeSystem.Device kind) {
        super(c);
        this.kind = kind;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Ui.dp(c, 1.2f));
    }

    void setOn(boolean on) {
        this.on = on;
        invalidate();
    }

    /** The size it wants, dp (width, height). */
    static int[] sizeDp(HomeSystem.Device kind) {
        return kind == HomeSystem.Device.WATCH ? new int[] {15, 20} : new int[] {14, 24};
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), sw = p.getStrokeWidth() / 2;
        p.setColor(on ? Ui.TEXT : 0xff8e8e93);
        if (kind == HomeSystem.Device.WATCH) {
            float cw = w - 2 * sw - Ui.dp(getContext(), 2), ch = h * 0.66f;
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
        if (on) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(Ui.ROBOT);
            c.drawCircle(w - Ui.dp(getContext(), 1), Ui.dp(getContext(), 1.5f), Ui.dp(getContext(), 2.5f), p);
            p.setStyle(Paint.Style.STROKE);
        }
    }
}
