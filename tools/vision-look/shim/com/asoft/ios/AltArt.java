package com.asoft.ios;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Preview only, the other direction (sheet-b.png): the PC window's way. Deep black glass, the whole 16:9 picture uncut inside
 * it, the cameras in the black below, and the band going over the head as a second loop instead of leaving the sides.
 */
final class AltArt {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    private static Path path(VisorShape v) {
        float[] o = v.outline();
        Path out = new Path();
        out.moveTo(o[0], o[1]);
        for (int i = 2; i + 5 < o.length; i += 6) {
            out.cubicTo(o[i], o[i + 1], o[i + 2], o[i + 3], o[i + 4], o[i + 5]);
        }
        out.close();
        return out;
    }

    private void paint(Paint.Style style, int color, float width, Shader shader) {
        p.setStyle(style);
        p.setColor(color);
        p.setStrokeWidth(width);
        p.setShader(shader);
    }

    void draw(Canvas c, float w, float h, Bitmap shot, boolean present) {
        float u = h * 0.74f, hw = u * 0.83f, top = h * 0.22f, cx = w / 2;
        VisorShape s = new VisorShape(cx, top, hw, u, 0.89f);
        Path glass = path(s);
        p.setStrokeCap(Paint.Cap.ROUND);
        // the loop over the head, behind the visor
        Path loop = new Path();
        loop.moveTo(cx - hw * 0.86f, top + u * 0.34f);
        loop.cubicTo(cx - hw * 0.80f, -h * 0.10f, cx + hw * 0.80f, -h * 0.10f, cx + hw * 0.86f, top + u * 0.34f);
        paint(Paint.Style.STROKE, 0xff4d515c, u * 0.14f, null);
        c.drawPath(loop, p);
        paint(Paint.Style.STROKE, 0xff6b707c, u * 0.10f, null);
        c.drawPath(loop, p);
        for (int i = 0; i < 2; i++) {
            float side = i == 0 ? -1 : 1;
            paint(Paint.Style.FILL, 0xff000000, 0, new LinearGradient(cx + side * hw * 0.9f, 0, cx + side * w / 2, 0, 0xff6b707c, 0x006b707c,
                    Shader.TileMode.CLAMP));
            c.drawRect(Math.min(cx + side * hw * 0.9f, cx + side * w / 2), top + u * 0.38f,
                    Math.max(cx + side * hw * 0.9f, cx + side * w / 2), top + u * 0.56f, p);
        }
        paint(Paint.Style.STROKE, 0xff000000, u * 0.062f, new LinearGradient(cx - hw, top, cx + hw * 0.4f, top + u,
                new int[] {0xfff4f5f8, 0xff83878f, 0xffc4c7cf, 0xff6f737e}, null, Shader.TileMode.CLAMP));
        c.drawPath(glass, p);
        c.save();
        c.clipPath(glass);
        paint(Paint.Style.FILL, 0xff030408, 0, null);
        c.drawPath(glass, p);
        float ph = u * 0.76f, pw = ph * 16 / 9f;
        RectF pic = new RectF();
        pic.set(cx - pw / 2, top + u * 0.07f, cx + pw / 2, top + u * 0.07f + ph);
        Path window = new Path();
        window.addRoundRect(pic, u * 0.16f, u * 0.16f, Path.Direction.CW);
        c.save();
        c.clipPath(window);
        if (shot != null && present) {
            Rect src = new Rect();
            src.set(0, 0, shot.getWidth(), shot.getHeight());
            c.drawBitmap(shot, src, pic, p);
        } else {
            paint(Paint.Style.FILL, 0xff000000, 0, new LinearGradient(pic.left, pic.top, pic.right, pic.bottom,
                    ScreenLook.quietStops(HostedTint.VISION), null, Shader.TileMode.CLAMP));
            c.drawRect(pic, p);
        }
        c.restore();
        paint(Paint.Style.STROKE, 0x66030408, u * 0.035f, null);
        c.drawPath(window, p);
        for (int side = -1; side <= 1; side += 2) {
            for (float[] l : new float[][] {{0.60f, 0.90f, 0.030f}, {0.44f, 0.905f, 0.020f}}) {
                paint(Paint.Style.FILL, 0xff17234a, 0, null);
                c.drawCircle(cx + side * hw * l[0], top + u * l[1], u * l[2], p);
                paint(Paint.Style.STROKE, 0x66a8bce0, u * 0.006f, null);
                c.drawCircle(cx + side * hw * l[0], top + u * l[1], u * l[2], p);
            }
        }
        paint(Paint.Style.STROKE, 0x70cfe0ff, u * 0.030f, new LinearGradient(0, top, 0, top + u * 0.3f, 0x90cfe0ff, 0x00cfe0ff,
                Shader.TileMode.CLAMP));
        c.drawPath(path(s.inset(u * 0.03f)), p);
        c.restore();
    }
}
