package com.asoft.ios;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * The headset seen from the front, on the home stage (DeviceView, VISION): a knitted band leaving both sides, the light seal
 * under a thin aluminium frame, the crown and the top button on it, and one piece of curved glass with the guest's last
 * picture seen through it. Without a picture the glass holds a deep wash of the system's colours; a system that is not
 * installed is faint, with a plus. The curves are VisorShape's. Paths and shaders are made once per size and tint. Our own
 * drawing.
 */
final class VisorArt {
    private static final float[] EVEN3 = {0f, 0.55f, 1f};

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect src = new Rect();
    private final RectF pic = new RectF(), r = new RectF();
    private final Path glass = new Path(), seal = new Path(), crescent = new Path();
    private final Path[] ends = {new Path(), new Path()};
    private final Path[] band = {new Path(), new Path()}, ribs = {new Path(), new Path()};
    private final Shader[] knit = new Shader[2], ribShade = new Shader[2], bandLight = new Shader[2];
    private Shader alu, chamfer, sealShade, stalk, crownShade, keyShade, rim, gloss, sheen, curve, low, wash, washLight;
    private float[] crown, key;
    private VisorShape s;
    private float builtW, builtH, density;
    private int[] builtTint;
    /** The picture's size that @src was worked out for (0 after a new build). */
    private int cutW, cutH;

    private void build(float w, float h, int[] tint, float d) {
        builtW = w;
        builtH = h;
        builtTint = tint;
        density = d;
        cutW = cutH = 0;
        s = VisorShape.fit(w, h);
        float u = s.gh, f = s.frame(), top = s.top, bottom = s.bottom();
        path(glass, s);
        pic.set(s.left(), top, s.right(), bottom);
        // the light seal: the soft fabric behind the frame, seen below it
        VisorShape below = new VisorShape(s.cx, top + u * VisorShape.SEAL, s.hw * 0.99f, u + f * 0.3f, s.nose - 0.012f);
        path(seal, below);
        sealShade = vertical(top + u * 0.55f, bottom + u * VisorShape.SEAL, 0xff60646f, 0xff2b2d35);
        alu = new LinearGradient(s.cx - s.hw * 0.35f, top - f, s.cx + s.hw * 0.35f, bottom + f,
                new int[] {0xfff4f5f8, 0xffb9bcc6, 0xff838792, 0xffaaaeb8, 0xff6f737e, 0xff969aa5, 0xffd4d7de, 0xff80848f},
                new float[] {0f, 0.10f, 0.27f, 0.43f, 0.59f, 0.76f, 0.90f, 1f}, Shader.TileMode.CLAMP);
        chamfer = vertical(top - f, bottom + f, 0xffffffff, 0xffb6bac5);
        for (int i = 0; i < 2; i++) {
            band(i, w);
            end(i);
        }
        stalk = vertical(top + u * 0.36f, top + u * 0.58f, 0xffeceef2, 0xff5d616b);
        crown = s.onTop(0.36f, -1, f * 0.8f);
        key = s.onTop(0.33f, 1, f * 0.8f);
        float cw = u * 0.17f;
        crownShade = new LinearGradient(-cw / 2, 0, cw / 2, 0, new int[] {0xff4a4d55, 0xffeef0f4, 0xffa9adb8, 0xff3f424a},
                new float[] {0f, 0.36f, 0.66f, 1f}, Shader.TileMode.CLAMP);
        keyShade = vertical(-u * 0.04f, u * 0.01f, 0xfff2f3f6, 0xff8d919c);
        // on the glass: the curve's shade at its sides, the dark low part, the rim's own light, the room's reflection
        curve = new RadialGradient(0, 0, 1f, new int[] {0x00000000, 0x00000000, 0x26000000, 0x8c000000},
                new float[] {0f, 0.62f, 0.82f, 1f}, Shader.TileMode.CLAMP);
        Matrix m = new Matrix();
        m.setScale(s.hw * 1.12f, u * 0.82f);
        m.postTranslate(s.cx, top + u * 0.46f);
        curve.setLocalMatrix(m);
        low = vertical(top + u * 0.74f, bottom, 0x00000000, 0x78000000);
        rim = new LinearGradient(0, top, 0, bottom, new int[] {0xc8cfe0ff, 0x309ab0dc, 0x389ab0dc, 0xaac4d8ff},
                new float[] {0f, 0.34f, 0.68f, 1f}, Shader.TileMode.CLAMP);
        crescent(crescent);
        gloss = vertical(top + u * 0.025f, top + u * 0.125f, 0xb4cfe2ff, 0x1c8fb0ee);
        sheen = new LinearGradient(s.cx - s.hw * 0.75f, top, s.cx - s.hw * 0.35f, top + u * 0.85f,
                new int[] {0x00ffffff, 0x17e6eeff, 0x07ffffff, 0x00ffffff}, new float[] {0f, 0.46f, 0.60f, 1f}, Shader.TileMode.CLAMP);
        wash = new LinearGradient(s.left(), top, s.right(), bottom, ScreenLook.quietStops(tint), EVEN3, Shader.TileMode.CLAMP);
        int light = tint != null && tint.length > 0 ? tint[0] : 0xff8aa4d6;
        washLight = new RadialGradient(s.cx - s.hw * 0.40f, top + u * 0.20f, s.hw * 1.1f,
                new int[] {light & 0x00ffffff | 0x66000000, light & 0x00ffffff}, null, Shader.TileMode.CLAMP);
    }

    private static Shader vertical(float y0, float y1, int c0, int c1) {
        return new LinearGradient(0, y0, 0, y1, c0, c1, Shader.TileMode.CLAMP);
    }

    private static void path(Path out, VisorShape v) {
        float[] o = v.outline();
        out.reset();
        out.moveTo(o[0], o[1]);
        for (int i = 2; i + 5 < o.length; i += 6) {
            out.cubicTo(o[i], o[i + 1], o[i + 2], o[i + 3], o[i + 4], o[i + 5]);
        }
        out.close();
    }

    /** One side's knitted band: it leaves from behind the glass's widest point, narrows and fades towards the view's edge. */
    private void band(int i, float w) {
        float side = i == 0 ? -1 : 1, u = s.gh, x0 = s.cx + side * s.hw * 0.94f, x1 = s.cx + side * w / 2;
        float y = s.top + u * VisorShape.MY, a = u * 0.19f, b = u * 0.135f, lift = u * 0.035f, mid = (x0 + x1) / 2;
        Path edge = band[i];
        edge.reset();
        edge.moveTo(x0, y - a);
        edge.quadTo(mid, y - a - lift * 0.2f, x1, y - b - lift);
        edge.lineTo(x1, y + b - lift);
        edge.quadTo(mid, y + a - lift * 0.2f, x0, y + a);
        edge.close();
        // the knit: fine ribs across the band, leaning with it
        Path k = ribs[i];
        k.reset();
        float step = Math.max(3f, u * 0.026f), from = s.cx + side * s.hw;
        for (float x = from + side * step; side * (x1 - x) > 0; x += side * step) {
            float t = (x - x0) / (x1 - x0), half = a + (b - a) * t, c = y - lift * t * t;
            k.moveTo(x - side * u * 0.012f, c - half * 0.93f);
            k.quadTo(x + side * u * 0.022f, c, x - side * u * 0.012f, c + half * 0.93f);
        }
        float[] at = {0f, 0.45f, 1f};
        knit[i] = new LinearGradient(from, 0, x1, 0, new int[] {0xff8b8f9b, 0xff646874, 0x00474a54}, at, Shader.TileMode.CLAMP);
        ribShade[i] = new LinearGradient(from, 0, x1, 0, new int[] {0x96101117, 0x70101117, 0x00101117}, at, Shader.TileMode.CLAMP);
        bandLight[i] = new LinearGradient(from, 0, x1, 0, new int[] {0x8cffffff, 0x40ffffff, 0x00ffffff}, at, Shader.TileMode.CLAMP);
    }

    /** One side's aluminium end of the band. */
    private void end(int i) {
        float side = i == 0 ? -1 : 1, u = s.gh, x0 = s.cx + side * s.hw * 0.96f, x1 = s.cx + side * (s.hw + u * 0.13f);
        float y = s.top + u * VisorShape.MY, a = u * 0.12f, b = u * 0.068f, round = u * 0.06f;
        Path out = ends[i];
        out.reset();
        out.moveTo(x0, y - a);
        out.lineTo(x1 - side * round, y - b);
        out.quadTo(x1, y - b, x1, y - b + round);
        out.lineTo(x1, y + b - round);
        out.quadTo(x1, y + b, x1 - side * round, y + b);
        out.lineTo(x0, y + a);
        out.close();
    }

    /** The light along the glass's top: a pale crescent between the rim and what is behind, thickest in the middle. */
    private void crescent(Path out) {
        float u = s.gh;
        int n = 24;
        out.reset();
        for (int i = -n; i <= n; i++) {
            float q = (float) i / n;
            float[] at = s.onTop(Math.abs(q) * 0.60f, q < 0 ? -1 : 1, 0);
            float y = at[1] + u * (0.030f + 0.012f * q * q);
            if (i == -n) {
                out.moveTo(at[0], y);
            } else {
                out.lineTo(at[0], y);
            }
        }
        for (int i = n; i >= -n; i--) {
            float q = (float) i / n;
            float[] at = s.onTop(Math.abs(q) * 0.60f, q < 0 ? -1 : 1, 0);
            out.lineTo(at[0], at[1] + u * (0.030f + 0.012f * q * q + 0.050f * (float) Math.pow(1 - q * q, 0.8)));
        }
        out.close();
    }

    private void fill(Shader shader) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xff000000);
        p.setShader(shader);
    }

    private void fill(int color) {
        p.setStyle(Paint.Style.FILL);
        p.setShader(null);
        p.setColor(color);
    }

    private void stroke(Shader shader, float width) {
        fill(shader);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
    }

    private void stroke(int color, float width) {
        fill(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
    }

    /** @shot the picture to see through the glass, or null for the wash; @present installed; @awake runs now; @d the density. */
    void draw(Canvas c, float w, float h, Bitmap shot, boolean present, boolean awake, int[] tint, float d) {
        if (w != builtW || h != builtH || tint != builtTint || d != density) {
            build(w, h, tint, d);
        }
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
        int layer = present ? -1 : c.saveLayerAlpha(0, 0, w, h, 90);
        body(c);
        if (!present) {
            c.restoreToCount(layer);
        }
        screen(c, shot, present, awake);
    }

    /** A hair line's unit: the display's density, but never heavier than a small drawing can carry. */
    private float line() {
        return Math.min(density, s.gh / 150f);
    }

    /** Everything around the glass. */
    private void body(Canvas c) {
        float u = s.gh, f = s.frame(), px = line();
        for (int i = 0; i < 2; i++) {
            fill(knit[i]);
            c.drawPath(band[i], p);
            stroke(ribShade[i], Math.max(1f, u * 0.009f));
            c.drawPath(ribs[i], p);
            stroke(bandLight[i], Math.max(1f, px * 0.8f));
            c.drawPath(band[i], p);
        }
        // the band's aluminium ends, tapering out of the frame, a seam where the knit goes in
        for (int i = 0; i < 2; i++) {
            fill(stalk);
            c.drawPath(ends[i], p);
            stroke(0x8014161c, Math.max(1f, px * 0.8f));
            c.drawPath(ends[i], p);
        }
        fill(sealShade);
        c.drawPath(seal, p);
        stroke(0x2ac9cede, Math.max(1f, px * 0.6f));
        c.drawPath(seal, p);
        // the Digital Crown, a knurled wheel on the wearer's right (the viewer's left), and the top button across from it
        c.save();
        c.translate(crown[0], crown[1]);
        c.rotate(crown[2]);
        float cw = u * 0.17f, ch = u * 0.058f;
        fill(0xff50535c);
        c.drawRoundRect(-cw * 0.57f, -u * 0.014f, cw * 0.57f, u * 0.02f, u * 0.008f, u * 0.008f, p);
        fill(crownShade);
        c.drawRoundRect(-cw / 2, -ch, cw / 2, 0, u * 0.016f, u * 0.016f, p);
        stroke(0x70000000, Math.max(0.8f, u * 0.005f));
        for (int i = -4; i <= 4; i++) {
            float x = i * cw / 10.5f;
            c.drawLine(x, -ch * 0.82f, x, -u * 0.006f, p);
        }
        c.restore();
        c.save();
        c.translate(key[0], key[1]);
        c.rotate(key[2]);
        fill(keyShade);
        c.drawRoundRect(-u * 0.135f, -u * 0.034f, u * 0.135f, u * 0.012f, u * 0.017f, u * 0.017f, p);
        c.restore();
        // the frame: the outer half of a stroke along the glass, a dark line outside it, a bright chamfer inside
        stroke(0x99000000, 2 * f + 1.5f * px);
        c.drawPath(glass, p);
        stroke(alu, 2 * f);
        c.drawPath(glass, p);
        stroke(chamfer, f * 0.7f);
        c.drawPath(glass, p);
    }

    private void screen(Canvas c, Bitmap shot, boolean present, boolean awake) {
        float u = s.gh, px = line();
        c.save();
        c.clipPath(glass);
        fill(0xff05060a);
        c.drawRect(pic, p);
        if (present && shot != null) {
            if (shot.getWidth() != cutW || shot.getHeight() != cutH) {
                cutW = shot.getWidth();
                cutH = shot.getHeight();
                int[] cut = s.crop(cutW, cutH);
                src.set(cut[0], cut[1], cut[2], cut[3]);
            }
            fill(0xff000000);
            c.drawBitmap(shot, src, pic, p);
        } else {
            fill(wash);
            p.setAlpha(present ? 255 : 80);
            c.drawRect(pic, p);
            fill(washLight);
            p.setAlpha(present ? 255 : 80);
            c.drawRect(pic, p);
        }
        // the glass curves away: the sides and the low part go darker, never enough to hide what is there
        fill(curve);
        c.drawRect(pic, p);
        fill(low);
        c.drawRect(pic, p);
        if (present && !awake) {
            fill(0x3d000000);
            c.drawRect(pic, p);
        }
        // its thick edge: soft bands one over the other, then the black rim under the frame
        for (int i = 0; i < 9; i++) {
            stroke(0x0f000004, u * (0.215f - 0.018f * i));
            c.drawPath(glass, p);
        }
        stroke(0xff030408, u * 0.052f);
        c.drawPath(glass, p);
        // the cameras behind the glass, low on the lobes
        for (int side = -1; side <= 1; side += 2) {
            lens(c, s.cx + side * s.hw * 0.57f, s.top + u * 0.895f, u * 0.026f);
            lens(c, s.cx + side * s.hw * 0.43f, s.top + u * 0.905f, u * 0.015f);
        }
        // the room in the glass
        fill(sheen);
        c.drawRect(pic, p);
        fill(gloss);
        p.setAlpha(present ? 255 : 90);
        c.drawPath(crescent, p);
        stroke(rim, Math.max(1.2f, u * 0.012f) + u * 0.052f);
        p.setAlpha(present ? 150 : 70);
        c.drawPath(glass, p);
        stroke(0xff030408, u * 0.045f);
        c.drawPath(glass, p);
        c.restore();
        // the clip's edge is not smoothed: a dark line over it
        stroke(0xf0030408, 1.4f * px);
        c.drawPath(glass, p);
        if (!present) {
            stroke(0xff8d93a3, 1.8f * px);
            float k = u * 0.13f, y = s.top + u * 0.46f;
            c.drawLine(s.cx - k, y, s.cx + k, y, p);
            c.drawLine(s.cx, y - k, s.cx, y + k, p);
        }
    }

    private void lens(Canvas c, float x, float y, float radius) {
        fill(0xff080a10);
        c.drawCircle(x, y, radius, p);
        stroke(0x5ca8bce0, Math.max(0.8f, radius * 0.14f));
        c.drawCircle(x, y, radius, p);
        fill(0xff17234a);
        c.drawCircle(x, y, radius * 0.48f, p);
        fill(0x80ffffff);
        c.drawCircle(x - radius * 0.25f, y - radius * 0.28f, radius * 0.13f, p);
    }
}
