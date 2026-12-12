package com.asoft.ios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import java.util.List;

/**
 * A small macOS screen with the keyboard open in one look (MacKeyboardLook): a desktop's colours behind, so what glass lets through
 * shows, and the keys where the engine puts them. Drawn at the engine's own proportions and scaled down.
 */
final class MacKeyboardPreview extends View {
    private final char look;
    private final List<float[]> keys = MacKeyboardLook.keys(MacKeyboardLook.PANEL_W, MacKeyboardLook.PANEL_H);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private boolean chosen;

    MacKeyboardPreview(Context c, char look) {
        super(c);
        this.look = MacKeyboardLook.valid(look);
    }

    void choose(boolean on) {
        chosen = on;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        final float w = getWidth(), h = getHeight();
        final float edge = Math.max(1f, getResources().getDisplayMetrics().density * 0.75f);
        final float corner = h * 0.12f;
        c.save();
        // the screen: a desktop-like gradient, clipped to a rounded rectangle
        android.graphics.Path clip = new android.graphics.Path();
        box.set(0, 0, w, h);
        clip.addRoundRect(box, corner, corner, android.graphics.Path.Direction.CW);
        c.clipPath(clip);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0, 0, w, h, new int[] {0xff35507f, 0xff7d6c9a, 0xffc98a67}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);
        // the panel at the bottom, taller than the engine's share of a frame (58 %) so that the keys can be told apart at this size
        final float scale = w / MacKeyboardLook.PANEL_W;
        final float panelH = h * 0.64f;
        final float sy = panelH / MacKeyboardLook.PANEL_H;
        final float top = h - panelH;
        paint.setColor(MacKeyboardLook.panel(look));
        c.drawRect(0, top, w, h, paint);
        paint.setColor(MacKeyboardLook.edge(look));
        c.drawRect(0, top, w, top + edge, paint);
        final float radius = 16 * scale;
        final float drop = 4 * sy;
        for (float[] k : keys) {
            final float x = k[0] * scale, y = top + k[1] * sy, kw = k[2] * scale, kh = k[3] * sy;
            box.set(x, y + drop, x + kw, y + kh);
            paint.setColor(MacKeyboardLook.shadow(look));
            c.drawRoundRect(box, radius, radius, paint);
            box.set(x, y, x + kw, y + kh - drop);
            paint.setColor(MacKeyboardLook.key(look));
            c.drawRoundRect(box, radius, radius, paint);
            if (k[4] != MacKeyboardLook.BLANK) {
                // a legend: a letter's size mark, or a short word's
                final float lw = k[4] == MacKeyboardLook.LETTER ? kh * 0.34f : Math.min(kw * 0.45f, kh * 0.6f);
                final float lh = Math.max(edge, kh * 0.17f);
                final float cx = x + kw / 2, cy = y + (kh - drop) / 2;
                box.set(cx - lw / 2, cy - lh / 2, cx + lw / 2, cy + lh / 2);
                paint.setColor(MacKeyboardLook.ink(look));
                c.drawRoundRect(box, lh / 2, lh / 2, paint);
            }
        }
        c.restore();
        // the line round it: the page's own line, or the link colour when this is the look chosen
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(chosen ? edge * 2.5f : edge);
        paint.setColor(chosen ? Ui.LINK : Ui.LINE);
        final float half = paint.getStrokeWidth() / 2;
        box.set(half, half, w - half, h - half);
        c.drawRoundRect(box, corner, corner, paint);
        paint.setStyle(Paint.Style.FILL);
    }
}
