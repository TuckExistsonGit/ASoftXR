package com.asoft.ios;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * A MacBook, drawn in DeviceView's hand: a metal lid with a thin black bezel around the screen, and under it a base that is a
 * little wider than the lid, with the notch a finger lifts the lid by. On the screen: what the system last showed
 * (centre-cropped, 16:10), or a quiet gradient while there is no picture; not installed: faint, with a plus.
 */
final class MacView extends View implements ShotDevice {
    /** Width over height of the whole drawing: the lid (16:10 screen plus bezel) and the base under it. */
    static final float ASPECT = 1.72f;
    private static final int[] METAL = {0xff8a909d, 0xff3a3f4b, 0xff2a2e38, 0xff737986};
    private static final float[] METAL_AT = {0f, 0.12f, 0.88f, 1f};

    private final float d;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF(), s = new RectF();
    private final Rect src = new Rect();
    private final Path clip = new Path();
    private Bitmap shot;
    private boolean present = true, awake;
    private String label;
    private int[] tint;
    private Bitmap checked;
    private boolean checkedFlat;

    MacView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
    }

    @Override
    public void show(Bitmap shot, boolean present, boolean awake) {
        this.shot = shot;
        this.present = present;
        this.awake = awake;
        invalidate();
    }

    @Override
    public void setLabel(String label) {
        this.label = label;
    }

    @Override
    public void setTint(int[] tint) {
        this.tint = tint;
        invalidate();
    }

    private boolean usable() {
        if (shot == null || shot.isRecycled()) {
            return false;
        }
        if (shot != checked) {
            checked = shot;
            checkedFlat = ScreenLook.unusable(Wallpaper.sample(shot));
        }
        return !checkedFlat;
    }

    private float dp(float v) {
        return v * d;
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        // the base is wider than the lid by 9% each side, so the lid is the drawing's width over 1.18
        float lw = w / 1.18f, bh = Math.max(dp(5), lw * 0.03f);
        float lh = lw / 1.6f + lw * 0.03f;           // the screen's 16:10 and its bezel
        if (lh + bh > h) {
            float k = h / (lh + bh);
            lw *= k;
            lh *= k;
            bh *= k;
        }
        float x = (w - lw) / 2, y = (h - lh - bh) / 2;
        // the lid: metal edge, black front
        p.setShader(new LinearGradient(x, 0, x + lw, 0, METAL, METAL_AT, Shader.TileMode.CLAMP));
        p.setAlpha(present ? 255 : 80);
        float rad = lw * 0.03f;
        r.set(x, y, x + lw, y + lh);
        c.drawRoundRect(r, rad, rad, p);
        float f = Math.max(dp(1f), lw * 0.006f);
        p.setShader(null);
        p.setColor(0xff0a0c11);
        if (!present) {
            p.setAlpha(80);
        }
        r.inset(f, f);
        c.drawRoundRect(r, rad - f, rad - f, p);
        // the screen: a thin bezel (about 2% of the width) inside the front
        float b = Math.max(dp(2.5f), lw * 0.02f);
        s.set(r);
        s.inset(b, b);
        screen(c, Math.max(dp(1f), rad * 0.4f));
        // the camera: one dot in the top bezel
        if (present) {
            p.setShader(null);
            p.setColor(0xff1f232b);
            c.drawCircle(x + lw / 2, r.top + b / 2, Math.max(dp(0.8f), b * 0.18f), p);
        }
        // the base: wider than the lid, rounded at the bottom, with the notch in its top edge
        float bx = x - lw * 0.09f, by = y + lh;
        p.setShader(new LinearGradient(0, by, 0, by + bh, 0xffc9cbd3, 0xff7d7f88, Shader.TileMode.CLAMP));
        p.setAlpha(present ? 255 : 80);
        float br = bh * 1.1f;
        r.set(bx, by, bx + lw * 1.18f, by + bh);
        c.drawRoundRect(r, br, br, p);
        c.drawRect(bx, by, bx + lw * 1.18f, by + bh * 0.4f, p);        // flat on top, round below
        p.setShader(null);
        p.setColor(0xff5d5f68);
        if (!present) {
            p.setAlpha(80);
        }
        float nw = lw * 0.16f, nh = Math.max(dp(1.5f), bh * 0.5f);
        c.drawRoundRect(x + (lw - nw) / 2, by, x + (lw + nw) / 2, by + nh, nh / 2, nh / 2, p);
    }

    /** The screen @s: the last picture, else a quiet gradient; a plus while the system is not installed; dimmed while it sleeps. */
    private void screen(Canvas c, float radius) {
        clip.reset();
        clip.addRoundRect(s, radius, radius, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        p.setShader(null);
        p.setAlpha(255);
        if (!present) {
            p.setColor(0xff0c0d11);
            c.drawRect(s, p);
            p.setColor(0xff5a5f6b);
            p.setStrokeWidth(dp(1.6f));
            p.setStrokeCap(Paint.Cap.ROUND);
            float k = s.height() * 0.13f;
            c.drawLine(s.centerX() - k, s.centerY(), s.centerX() + k, s.centerY(), p);
            c.drawLine(s.centerX(), s.centerY() - k, s.centerX(), s.centerY() + k, p);
        } else if (usable()) {
            float want = s.width() / s.height(), have = (float) shot.getWidth() / shot.getHeight();
            int sw = shot.getWidth(), sh = shot.getHeight();
            if (have > want) {
                sw = Math.round(sh * want);
            } else {
                sh = Math.round(sw / want);
            }
            src.set((shot.getWidth() - sw) / 2, (shot.getHeight() - sh) / 2, (shot.getWidth() + sw) / 2, (shot.getHeight() + sh) / 2);
            c.drawBitmap(shot, src, s, p);
        } else {
            Wallpaper.draw(c, s, label, tint, p, d);
        }
        if (present && !awake) {
            p.setShader(null);
            p.setColor(0x3d000000);
            c.drawRect(s, p);
        }
        c.restore();
    }
}

