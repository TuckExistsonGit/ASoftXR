package com.asoft.ios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * A small drawn device for the home's strip of systems (SystemStrip), in the hand of the big ones: a metal frame with a dark
 * screen, filled at two or three grey levels. A phone with the island pill (iOS 27), a notebook with its lid and a solid base
 * wider than it (macOS), a watch with a rounded-square case, filled bands narrower than it and a crown nub (watchOS), a phone
 * with the iPhone X's wide notch (iOS 16), a squarer phone with a short screen over a Home button (iOS 7). The brightness says the system's place: full when selected, dimmer when not, fainter with a
 * small plus when it is not set up. A green dot at the top-right corner says it runs or starts.
 */
final class MiniDevice extends View {
    private final HomeSystem.Device kind;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final android.graphics.Path fold = new android.graphics.Path();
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

    /** The size it wants, dp (width, height): every device is 40 dp tall and stands on the bottom edge, with 4 dp above and at the sides for the dot. */
    static int[] sizeDp(HomeSystem.Device kind) {
        switch (kind) {
            case WATCH:
                return new int[] {42, 44};
            case MAC:
                return new int[] {74, 44};
            case DUO:
                return new int[] {48, 44};
            case VISION:
                return new int[] {74, 44};
            default:
                return new int[] {32, 44};
        }
    }

    private static final int FRAME = 0xff8a909d, FRAME_DARK = 0xff4b505c, SCREEN = 0xff262a35, BASE = 0xffc9cbd3, BAND = 0xff3d424e;

    private void fill(int color, float bright) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        p.setAlpha(Math.round(255 * bright * (color >>> 24) / 255f));
    }

    private void round(float l, float t, float rr, float b, float rad, int color) {
        r.set(l, t, rr, b);
        fill(color, bright);
        c.drawRoundRect(r, rad, rad, p);
    }

    private Canvas c;

    private VisorShape visorShape;
    private float[] visorNub;
    private final Path visorFrame = new Path(), visorGlass = new Path();

    /** The strip's visor for this place, its two paths made again only when the place changes. */
    private VisorShape visor(float cx, float top, float hw, float gh) {
        VisorShape v = visorShape;
        if (v == null || v.cx != cx || v.top != top || v.hw != hw || v.gh != gh) {
            v = visorShape = new VisorShape(cx, top, hw, gh, VisorShape.NOSE_SMALL);
            trace(visorFrame, v);
            trace(visorGlass, v.inset(2 * Ui.dp(getContext(), 1)));
            visorNub = v.onTop(0.42f, -1, -0.5f * Ui.dp(getContext(), 1));
        }
        return v;
    }

    private static void trace(Path out, VisorShape v) {
        float[] o = v.outline();
        out.reset();
        out.moveTo(o[0], o[1]);
        for (int i = 2; i + 5 < o.length; i += 6) {
            out.cubicTo(o[i], o[i + 1], o[i + 2], o[i + 3], o[i + 4], o[i + 5]);
        }
        out.close();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        c = canvas;
        float d = Ui.dp(getContext(), 1), w = getWidth(), h = getHeight();
        float m = 4 * d;                       // room for the dot at the top and sides; the drawing stands on the view's bottom edge
        float x0 = m, y0 = m, x1 = w - m, y1 = h, dw = x1 - x0, dh = y1 - y0, cx = w / 2;
        if (kind == HomeSystem.Device.MAC) {
            // the lid: a lighter frame round a dark screen; under it a solid bar wider than the lid
            float baseH = 4 * d, lidH = dh - baseH, lidL = x0 + dw * 0.08f, lidR = x1 - dw * 0.08f, f = 2 * d;
            round(lidL, y0, lidR, y0 + lidH, 3 * d, FRAME);
            round(lidL + f, y0 + f, lidR - f, y0 + lidH - f * 0.8f, 1.6f * d, SCREEN);
            round(x0, y0 + lidH, x1, y1, 2 * d, BASE);
            round(cx - dw * 0.1f, y0 + lidH, cx + dw * 0.1f, y0 + lidH + 1.6f * d, 1 * d, FRAME_DARK);
        } else if (kind == HomeSystem.Device.VISION) {
            // the visor's own outline, simpler and with a deeper nose than the stage's (VisorShape): the frame round the dark
            // glass as the others have it, a stub of the band off each side, the crown's nub on top
            VisorShape v = visor(cx, y0 + (dh - 30 * d) / 2 + 1.5f * d, 27 * d, 30 * d);
            float by = v.top + v.gh * VisorShape.MY;
            round(x0, by - 3.5f * d, v.left() + d, by + 3.5f * d, 2 * d, BAND);
            round(v.right() - d, by - 3.5f * d, x1, by + 3.5f * d, 2 * d, BAND);
            float[] at = visorNub;
            c.save();
            c.rotate(at[2], at[0], at[1]);
            round(at[0] - 3.5f * d, at[1] - 2.6f * d, at[0] + 3.5f * d, at[1] + d, 1.2f * d, BASE);
            c.restore();
            fill(FRAME, bright);
            c.drawPath(visorFrame, p);
            fill(SCREEN, bright);
            c.drawPath(visorGlass, p);
        } else if (kind == HomeSystem.Device.WATCH) {
            // the case is a rounded square in the middle (the crown is outside it, both sides keep room so the case is centred)
            float cw = dw - 2 * 3.5f * d, ch = cw * 1.12f, cy = (y0 + y1) / 2, bw = cw * 0.58f;
            round(cx - bw / 2, y0, cx + bw / 2, cy, 3 * d, BAND);
            round(cx - bw / 2, cy, cx + bw / 2, y1, 3 * d, BAND);
            float l = cx - cw / 2, t = cy - ch / 2;
            round(cx + cw / 2 - 0.5f * d, cy - ch * 0.22f, cx + cw / 2 + 3 * d, cy - ch * 0.02f, 1.4f * d, BASE);
            round(l, t, l + cw, t + ch, cw * 0.30f, FRAME);
            float f = 2 * d;
            round(l + f, t + f, l + cw - f, t + ch - f, cw * 0.24f, SCREEN);
        } else if (kind == HomeSystem.Device.IPHONE_HOME) {
            float bw = Math.min(dw, dh * 0.53f), l = cx - bw / 2, f = 2 * d, bezel = dh * 0.165f;
            round(l, y0, l + bw, y1, bw * 0.22f, FRAME);
            round(l + d, y0 + d, l + bw - d, y1 - d, bw * 0.18f, 0xff07080b);
            round(l + f, y0 + bezel, l + bw - f, y1 - bezel, 0.5f * d, SCREEN);
            round(cx - bw * 0.14f, y0 + bezel * 0.46f, cx + bw * 0.14f, y0 + bezel * 0.46f + 1.2f * d, 0.6f * d, FRAME_DARK);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(d);
            p.setColor(BASE);
            p.setAlpha(Math.round(255 * bright));
            c.drawCircle(cx, y1 - bezel / 2 - 0.3f * d, 2 * d, p);
        } else if (kind == HomeSystem.Device.DUO) {
            // the Duo a little open: the back half looks out to the left of the cover, its far edge lower
            float bw = dh * 0.62f, r0 = x1 - bw, f = 2 * d, out = x0 + 1 * d;
            fold.rewind();
            fold.moveTo(r0 + 3 * d, y0);
            fold.lineTo(out + 1.5f * d, y0 + 3.4f * d);
            fold.quadTo(out, y0 + 3.8f * d, out, y0 + 5.6f * d);
            fold.lineTo(out, y1 - 5.6f * d);
            fold.quadTo(out, y1 - 3.8f * d, out + 1.5f * d, y1 - 3.4f * d);
            fold.lineTo(r0 + 3 * d, y1);
            fold.close();
            fill(FRAME_DARK, bright);
            c.drawPath(fold, p);
            round(r0, y0, x1, y1, bw * 0.2f, FRAME);
            round(r0 + f, y0 + f, x1 - f, y1 - f, bw * 0.14f, SCREEN);
            fill(0xff000000, bright);
            c.drawCircle(x1 - f - 4.4f * d, y0 + f + 4.4f * d, 1.7f * d, p);
        } else {
            boolean notch = kind == HomeSystem.Device.IPHONE_NOTCH;
            float bw = Math.min(dw, dh * 0.56f), l = cx - bw / 2, f = 2 * d;
            round(l, y0, l + bw, y1, bw * 0.26f, FRAME);
            round(l + f, y0 + f, l + bw - f, y1 - f, bw * 0.2f, SCREEN);
            if (notch) {
                // the wide notch: the frame's colour comes down from the top edge over most of the screen's width
                float nw = (bw - 2 * f) * 0.62f;
                round(cx - nw / 2, y0 + f - 1.2f * d, cx + nw / 2, y0 + f + 3.2f * d, 1.4f * d, FRAME);
            } else {
                round(cx - bw * 0.22f, y0 + f + 1.6f * d, cx + bw * 0.22f, y0 + f + 4.6f * d, 1.5f * d, 0xff000000);
            }
        }
        if (!there) {
            if (kind == HomeSystem.Device.DUO) {
                cx = x1 - dh * 0.31f;           // the cover's middle
            }
            float k = 4 * d, py = kind == HomeSystem.Device.MAC ? y0 + (dh - 4 * d) / 2 : (y0 + y1) / 2;
            if (kind == HomeSystem.Device.VISION) {
                py -= d;                        // the middle of the glass over the nose
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f * d);
            p.setColor(Ui.TEXT);
            p.setAlpha(Math.round(255 * Math.min(1f, bright * 2.2f)));
            c.drawLine(cx - k, py, cx + k, py, p);
            c.drawLine(cx, py - k, cx, py + k, p);
        }
        if (on) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(Ui.ROBOT);
            p.setAlpha(255);
            c.drawCircle(w - 3.5f * d, 3.5f * d, 3 * d, p);
        }
    }
}
