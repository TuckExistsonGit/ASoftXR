package com.asoft.ios;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Draws the iPhone Duo for a DuoGeometry state: the flat right page, the front leaf turned about the hinge in perspective, the
 * metal and black glass of both, the two panels' live pictures on their glass, the light and the shadow of the leaf, the hinge's
 * edge and the crease. Everything is drawn in the pages' own pixels; a frame only sets matrices.
 */
final class DuoPainter {
    private static final float W = DuoGeometry.PAGE_W, H = DuoGeometry.PAGE_H, SP = DuoGeometry.SPINE, HALF = DuoGeometry.HALF_W;
    /** The metal rim's width, the body's outer corners, and the small ones at the hinge. */
    private static final float RIM = 17f, OUTER = 196f, HINGE = 44f;
    /** The glass's round corners: the cover's at the hinge and outside, the inner screen's. */
    private static final float COVER_IN = 58f, COVER_OUT = 158f, INNER_R = 150f;
    /** The leaf's thickness, seen as it stands edge-on. */
    private static final float EDGE = 34f;

    /** What a panel shows now: its frame (null: none), the quarter turns it is seen at, and how strongly (0: dark glass). */
    static final class Picture {
        Bitmap bitmap;
        int turn;
        float alpha;
        private Bitmap shaded;
        private BitmapShader shader;

        private BitmapShader shader() {
            if (shaded != bitmap) {
                shaded = bitmap;
                shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            }
            return shader;
        }
    }

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), front = new Paint(Paint.ANTI_ALIAS_FLAG), shade = new Paint(Paint.ANTI_ALIAS_FLAG),
            picture = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix m = new Matrix(), local = new Matrix();
    private final float[] from = {0, 0, W, 0, W, H, 0, H}, to = new float[8], values = new float[9];
    private final RectF r = new RectF();
    /** The leaf's outer face (the cover's page), and a page of the inner screen with its hinge at u = 0. */
    private final Path coverBody, coverFront, coverGlass, pageBody, pageFront, halfGlass;
    private final Path[] corners = new Path[2], whole = new Path[2];
    /** The metal rims alone: drawn again over the pictures. */
    private final Path coverRim, pageRim;
    private final Shader rim, rimRight, spine, dark, creaseDark, leftShade, rightShade, castShadow, hingeShadow;
    /** The crease's line on the flat inner screen; without it only the bend's own shading is drawn. */
    boolean crease = true;
    /** The broken inner screen's damage (null: whole) and how long ago it broke (ms). */
    DuoCrack crack;
    long crackMs = DuoCrack.DONE_MS;

    DuoPainter() {
        coverBody = page(0, HINGE, OUTER);
        coverFront = page(RIM, HINGE, OUTER);
        pageBody = half(0);
        pageFront = half(RIM);
        coverGlass = round(DuoGeometry.COVER_U, DuoGeometry.COVER_V, DuoGeometry.COVER_U + DuoGeometry.COVER_W, DuoGeometry.COVER_V + DuoGeometry.COVER_H,
                COVER_IN, COVER_OUT);
        // (a pixel over the hinge, so that the two halves leave no line between them)
        halfGlass = round(-1, DuoGeometry.INNER_V, HALF, DuoGeometry.INNER_V + DuoGeometry.INNER_H, 0, INNER_R);
        coverRim = ring(coverBody, coverFront);
        pageRim = ring(pageBody, pageFront);
        corners[DuoGeometry.COVER] = around(DuoGeometry.COVER_W, DuoGeometry.COVER_H, COVER_IN, COVER_OUT);
        corners[DuoGeometry.INNER] = around(DuoGeometry.INNER_W, DuoGeometry.INNER_H, INNER_R, INNER_R);
        whole[DuoGeometry.COVER] = round(0, 0, DuoGeometry.COVER_W, DuoGeometry.COVER_H, COVER_IN, COVER_OUT);
        whole[DuoGeometry.INNER] = round(0, 0, DuoGeometry.INNER_W, DuoGeometry.INNER_H, INNER_R, INNER_R);
        // the same metal as the home page's devices (DeviceView)
        rim = new LinearGradient(0, 0, W, H, new int[] {0xffa2a8b5, 0xff5c626f, 0xff474c58, 0xff8a909d}, new float[] {0f, 0.3f, 0.7f, 1f}, Shader.TileMode.CLAMP);
        // (the inner pages': the two rims meet at the hinge in one tone)
        rimRight = new LinearGradient(W, 0, 0, H, new int[] {0xffa2a8b5, 0xff5c626f, 0xff474c58, 0xff8a909d}, new float[] {0f, 0.3f, 0.7f, 1f}, Shader.TileMode.CLAMP);
        spine = new LinearGradient(0, 0, SP, 0, new int[] {0xff30343e, 0xff8d93a0, 0xffb4bac6, 0xff5a606c, 0xff262a33}, new float[] {0f, 0.3f, 0.45f, 0.75f, 1f}, Shader.TileMode.CLAMP);
        // a dark screen, faintly lit from the upper left
        dark = new LinearGradient(0, 0, W, H, new int[] {0xff10131b, 0xff07080c, 0xff040507, 0xff080a10}, new float[] {0f, 0.35f, 0.75f, 1f}, Shader.TileMode.CLAMP);
        creaseDark = new LinearGradient(-170, 0, 170, 0, new int[] {0x00000000, 0x2e000000, 0xb0000000, 0x24ffffff, 0x00ffffff},
                new float[] {0f, 0.36f, 0.5f, 0.56f, 1f}, Shader.TileMode.CLAMP);
        leftShade = new LinearGradient(-W, 0, 0, 0, new int[] {0x14ffffff, 0x00000000, 0xa0000000}, new float[] {0f, 0.35f, 1f}, Shader.TileMode.CLAMP);
        rightShade = new LinearGradient(W, 0, 0, 0, new int[] {0x00000000, 0x18000000, 0x70000000}, new float[] {0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
        castShadow = new LinearGradient(0, 0, 1, 0, new int[] {0xff000000, 0x60000000, 0x00000000}, new float[] {0f, 0.4f, 1f}, Shader.TileMode.CLAMP);
        hingeShadow = new LinearGradient(0, 0, 420, 0, new int[] {0xff000000, 0x50000000, 0x00000000}, new float[] {0f, 0.4f, 1f}, Shader.TileMode.CLAMP);
        front.setColor(0xff000000);
    }

    /** A page with four round corners, @in inside the body's edge: @l the left ones, @rr the right ones. */
    private static Path page(float in, float l, float rr) {
        float a = Math.max(4, l - in), b = Math.max(4, rr - in);
        return round(in, in, W - in, H - in, a, b);
    }

    private static Path round(float x0, float y0, float x1, float y1, float l, float rr) {
        Path q = new Path();
        q.addRoundRect(new RectF(x0, y0, x1, y1), new float[] {l, l, rr, rr, rr, rr, l, l}, Path.Direction.CW);
        return q;
    }

    /** An inner page: round outside, straight at the hinge, where the two meet. */
    private static Path half(float in) {
        return round(-1, in, W - in, H - in, 0, OUTER - in);
    }

    private static Path ring(Path outer, Path in) {
        Path q = new Path(outer);
        q.addPath(in);
        q.setFillType(Path.FillType.EVEN_ODD);
        return q;
    }

    /** What is outside the glass's round corners, in the picture's own pixels (a hair over its edge, so no line is left there). */
    private static Path around(float w, float h, float l, float rr) {
        Path q = new Path();
        q.setFillType(Path.FillType.EVEN_ODD);
        q.addRect(-3, -3, w + 3, h + 3, Path.Direction.CW);
        q.addRoundRect(new RectF(0, 0, w, h), new float[] {l, l, rr, rr, rr, rr, l, l}, Path.Direction.CW);
        return q;
    }

    private static int alpha(float a) {
        return Math.round(255 * Math.max(0f, Math.min(1f, a)));
    }

    private static void page(Canvas c, float[] s, boolean left) {
        c.translate(s[DuoGeometry.HX], s[DuoGeometry.TOP]);
        c.scale(left ? -s[DuoGeometry.S] : s[DuoGeometry.S], s[DuoGeometry.S]);
    }

    /**
     * The whole Duo at @angle. @cover and @inner are the panels' pictures (null: dark glass). With @lit (0 or 1) and @at, that
     * panel's picture is put straight into the rectangle @at instead of onto its page: at rest, where the screen's view takes
     * over in the same pixels.
     */
    void book(Canvas c, float[] s, float angle, Picture cover, Picture inner, int lit, float[] at) {
        float k = s[DuoGeometry.S], hx = s[DuoGeometry.HX], top = s[DuoGeometry.TOP], fx = s[DuoGeometry.FX];
        double phi = Math.toRadians(DuoGeometry.turned(angle));
        float sin = (float) Math.sin(phi), cos = (float) Math.cos(phi), bent = DuoGeometry.bent(angle);
        boolean outer = fx > hx;
        // the hinge's edge beside the closed cover
        float barrel = 1f - DuoGeometry.smooth(angle / 90f);
        if (barrel > 0f) {
            c.save();
            c.translate(hx - SP * k, top);
            c.scale(k, k);
            p.setShader(spine);
            p.setAlpha(alpha(barrel));
            r.set(0, 5, SP + 30, H - 5);
            c.drawRoundRect(r, 30, 30, p);
            c.restore();
        }
        // the flat right page, once the leaf leaves some of it to be seen
        if (fx < hx + W * k - 0.75f) {
            c.save();
            page(c, s, false);
            fill(c, pageBody, rimRight);
            c.drawPath(pageFront, front);
            glass(c, halfGlass, at == null || lit != DuoGeometry.INNER ? inner : null, 1, -HALF, DuoGeometry.INNER_V);
            light(c, false, bent);
            crackHalf(c, false);
            c.save();
            c.clipPath(pageBody);
            if (outer && sin > 0.01f) {
                // the leaf's shadow beyond its far edge
                float edge = (fx - hx) / k, wide = 80 + 300 * sin;
                c.save();
                c.translate(edge - 40, 0);
                c.scale(wide, 1);
                shade.setShader(castShadow);
                shade.setAlpha(alpha(0.55f * sin));
                c.drawRect(0, 0, 1, H, shade);
                c.restore();
            }
            if (sin > 0.01f) {
                shade.setShader(hingeShadow);
                shade.setAlpha(alpha(0.4f * sin));
                c.drawRect(0, 0, 420, H, shade);
            }
            c.restore();
            fill(c, pageRim, rimRight);
            c.restore();
        }
        // the leaf
        if (Math.abs(fx - hx) > 1.5f) {
            to[0] = hx;
            to[1] = top;
            to[2] = fx;
            to[3] = s[DuoGeometry.FT];
            to[4] = fx;
            to[5] = s[DuoGeometry.FB];
            to[6] = hx;
            to[7] = top + H * k;
            if (m.setPolyToPoly(from, 0, to, 0, 4)) {
                c.save();
                c.concat(m);
                if (outer) {
                    fill(c, coverBody, rim);
                    c.drawPath(coverFront, front);
                    glass(c, coverGlass, at == null || lit != DuoGeometry.COVER ? cover : null, 1, DuoGeometry.COVER_U, DuoGeometry.COVER_V);
                    fill(c, coverRim, rim);
                    front.setAlpha(alpha(0.62f * (1f - Math.abs(cos))));
                    c.drawPath(coverBody, front);
                } else {
                    fill(c, pageBody, rimRight);
                    c.drawPath(pageFront, front);
                    // (the page's u runs to the left here: the matrix mirrors, and the perspective mirrors it back)
                    glass(c, halfGlass, at == null || lit != DuoGeometry.INNER ? inner : null, -1, HALF, DuoGeometry.INNER_V);
                    light(c, true, bent);
                    crackHalf(c, true);
                    fill(c, pageRim, rimRight);
                    front.setAlpha(alpha(0.62f * (1f - Math.abs(cos))));
                    c.drawPath(pageBody, front);
                }
                front.setAlpha(255);
                c.restore();
            }
        }
        // the leaf's edge, so that it is there when it stands edge-on
        float thick = EDGE * k * sin;
        if (thick > 0.5f) {
            c.save();
            c.translate(fx - thick / 2, s[DuoGeometry.FT]);
            c.scale(thick / SP, (s[DuoGeometry.FB] - s[DuoGeometry.FT]) / H);
            p.setShader(spine);
            p.setAlpha(255);
            // (only where the page's side is straight; edge-on nearly its whole height is seen)
            float in = OUTER * (0.25f + 0.55f * Math.abs(cos));
            r.set(0, in, SP, H - in);
            c.drawRoundRect(r, SP / 2, 60, p);
            c.restore();
        }
        ends(c, s, angle);
        if (at != null) {
            Picture one = lit == DuoGeometry.COVER ? cover : inner;
            c.save();
            c.translate(at[0], at[1]);
            float pw = lit == DuoGeometry.COVER ? DuoGeometry.COVER_W : DuoGeometry.INNER_W,
                    ph = lit == DuoGeometry.COVER ? DuoGeometry.COVER_H : DuoGeometry.INNER_H;
            c.scale((at[2] - at[0]) / pw, (at[3] - at[1]) / ph);
            glass(c, whole[lit], one, 1, 0, 0);
            c.restore();
            over(c, lit, s, at, angle);
        }
    }

    /** The hinge's two ends in the rim of the opening Duo. */
    private void ends(Canvas c, float[] s, float angle) {
        float a = DuoGeometry.smooth((angle - 90f) / 90f), k = s[DuoGeometry.S], hx = s[DuoGeometry.HX], hy = s[DuoGeometry.TOP];
        if (a > 0f) {
            p.setShader(null);
            p.setColor(0xff262a33);
            p.setAlpha(alpha(a));
            c.drawRect(hx - 9 * k, hy, hx + 9 * k, hy + RIM * k, p);
            c.drawRect(hx - 9 * k, hy + (H - RIM) * k, hx + 9 * k, hy + H * k, p);
        }
    }

    private void fill(Canvas c, Path path, Shader tone) {
        p.setShader(tone);
        p.setAlpha(255);
        c.drawPath(path, p);
    }

    // Dark glass, and the panel's picture over it. The seen picture's (X, Y) is at u = sign X + du, v = Y + dv.
    private void glass(Canvas c, Path path, Picture shown, int sign, float du, float dv) {
        fill(c, path, dark);
        if (shown == null || shown.bitmap == null || shown.alpha <= 0f) {
            return;
        }
        int panel = path == coverGlass || path == whole[DuoGeometry.COVER] ? DuoGeometry.COVER : DuoGeometry.INNER;
        float[] a = DuoTouch.toSeen(panel, shown.turn, shown.bitmap.getWidth(), shown.bitmap.getHeight());
        values[0] = sign * a[0];
        values[1] = sign * a[1];
        values[2] = sign * a[2] + du;
        values[3] = a[3];
        values[4] = a[4];
        values[5] = a[5] + dv;
        values[6] = values[7] = 0;
        values[8] = 1;
        local.setValues(values);
        BitmapShader shader = shown.shader();
        shader.setLocalMatrix(local);
        picture.setShader(shader);
        picture.setAlpha(alpha(shown.alpha));
        c.drawPath(path, picture);
    }

    // The bend's shading and the crease on one inner page, in its own pixels (the left one's u runs to the left).
    private void light(Canvas c, boolean left, float bent) {
        c.save();
        c.clipRect(-1, DuoGeometry.INNER_V, HALF, DuoGeometry.INNER_V + DuoGeometry.INNER_H);
        if (left) {
            c.scale(-1, 1);
        }
        folded(c, left, bent);
        c.restore();
    }

    // The damage on one inner page, in its own pixels.
    private void crackHalf(Canvas c, boolean left) {
        if (crack == null) {
            return;
        }
        c.save();
        c.clipPath(halfGlass);
        c.translate(left ? HALF : -HALF, DuoGeometry.INNER_V);
        if (left) {
            c.scale(-1, 1);
        }
        damage(c);
        c.restore();
    }

    private final Paint broken = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path blot = new Path();
    private DuoCrack made;
    private Shader tint, glow, core, edge;
    private BlurMaskFilter halo, soft;

    // What is made once for a crack.
    private void make() {
        made = crack;
        float b = crack.band, t = crack.thick, end = crack.right ? DuoGeometry.INNER_W : 0;
        tint = new RadialGradient(crack.column, b, DuoGeometry.INNER_W * 0.5f, new int[] {0x6e2a5cff, 0x382050e8, 0x0c2050e8},
                new float[] {0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
        glow = new LinearGradient(0, b - 3 * t, 0, b + 3 * t, new int[] {0x001e5cff, 0x381e6cff, 0xb02a98ff, 0x381e6cff, 0x001e5cff},
                new float[] {0f, 0.3f, 0.5f, 0.7f, 1f}, Shader.TileMode.CLAMP);
        core = new LinearGradient(0, b - 0.62f * t, 0, b + 0.62f * t,
                new int[] {0x0040c8ff, 0xff48ccff, 0xffd8fbff, 0xffffffff, 0xffeaffff, 0xff6adcff, 0x0030a0ff},
                new float[] {0f, 0.14f, 0.34f, 0.46f, 0.60f, 0.84f, 1f}, Shader.TileMode.CLAMP);
        edge = new LinearGradient(crack.x + (end - crack.x) * 0.5f, 0, end, 0, 0x0000e5ff, 0xa000e5ff, Shader.TileMode.CLAMP);
        blot.rewind();
        float[] p = crack.blot;
        blot.moveTo(p[0], p[1]);
        for (int i = 2; i < p.length; i += 2) {
            blot.lineTo(p[i], p[i + 1]);
        }
        blot.close();
        halo = new BlurMaskFilter(16, BlurMaskFilter.Blur.NORMAL);
        soft = new BlurMaskFilter(4, BlurMaskFilter.Blur.NORMAL);
    }

    private void bar(Canvas c, float x0, float y0, float x1, float y1, int color, float strength) {
        broken.setShader(null);
        broken.setColor(color);
        broken.setAlpha(Math.round((color >>> 24) * strength));
        c.drawRect(Math.min(x0, x1), y0, Math.max(x0, x1), y1, broken);
    }

    private void shaded(Canvas c, float x0, float y0, float x1, float y1, Shader s, float strength) {
        broken.setShader(s);
        broken.setAlpha(alpha(strength));
        c.drawRect(Math.min(x0, x1), y0, Math.max(x0, x1), y1, broken);
    }

    // The crack in the inner panel's seen pixels.
    private void damage(Canvas c) {
        if (made != crack) {
            make();
        }
        DuoCrack k = crack;
        float grown = DuoCrack.grown(crackMs), reach = DuoCrack.reach(crackMs), light = DuoCrack.light(crackMs);
        // the crease above the blot: a hairline
        bar(c, k.x - 2.5f, 0, k.x, k.y - k.height / 2 * grown, 0x50000000, 1f);
        bar(c, k.x, 0, k.x + 2, k.y - k.height / 2 * grown, 0x30d8e4ff, 1f);
        if (reach > 0f) {
            float end = k.right ? DuoGeometry.INNER_W : 0, run = k.x + (end - k.x) * reach, b = k.band, t = k.thick;
            float tip = k.y + k.height * 0.46f, down = tip + (DuoGeometry.INNER_H - tip) * reach;
            shaded(c, k.column, b + t / 2, end, DuoGeometry.INNER_H, tint, light * reach);
            float l = k.column - k.gap / 2, r = k.column + k.gap / 2;
            bar(c, k.column - 20, tip, k.column + 20, down, 0x20a0ffe0, light);
            bar(c, l, tip, r, down, 0xd004101c, 1f);
            bar(c, l - k.first, tip, l, down, 0xf4dcfff0, light);
            bar(c, r, tip, r + k.second, down, 0xd8b4f4e4, light);
            shaded(c, k.x, b - 3 * t, run, b + 3 * t, glow, light);
            shaded(c, k.x, b - 0.62f * t, run, b + 0.62f * t, core, light);
            for (int i = 0; i < k.lineAt.length; i++) {
                float y = b + k.lineAt[i], half = k.lineWidth[i] / 2;
                bar(c, k.x, y - half, run, y + half, k.lineColor[i] & 0xffffff | 0xc8000000, light);
            }
            shaded(c, k.x, b - 0.55f * t, run, b + 0.55f * t, edge, light);
        }
        c.save();
        c.translate(k.x, k.y);
        c.scale(grown, grown);
        c.translate(-k.x, -k.y);
        broken.setShader(null);
        broken.setColor(0xa804061a);
        broken.setMaskFilter(halo);
        c.drawPath(blot, broken);
        broken.setColor(0xfa02030c);
        broken.setMaskFilter(soft);
        c.drawPath(blot, broken);
        broken.setMaskFilter(null);
        c.restore();
    }

    private void folded(Canvas c, boolean left, float bent) {
        if (bent > 0.004f) {
            shade.setShader(left ? leftShade : rightShade);
            shade.setAlpha(alpha(0.42f * bent));
            c.drawRect(left ? -W : 0, 0, left ? 0 : W, H, shade);
        }
        float line = (crease ? 0.13f : 0f) + 0.5f * bent;
        if (line > 0.004f) {
            shade.setShader(creaseDark);
            shade.setAlpha(alpha(line));
            c.drawRect(left ? -170 : 0, 0, left ? 0 : 170, H, shade);
        }
    }

    /**
     * What lies over the screen's view at rest (@at: its rectangle; @panel closed or flat): the round corners, the metal rim they
     * reach out over, and on the inner screen the crease.
     */
    void over(Canvas c, int panel, float[] s, float[] at, float angle) {
        float k = s[DuoGeometry.S];
        if (panel == DuoGeometry.INNER) {
            float bent = DuoGeometry.bent(angle);
            c.save();
            c.clipRect(at[0], at[1], at[2], at[3]);
            c.translate(s[DuoGeometry.HX], s[DuoGeometry.TOP]);
            c.scale(k, k);
            folded(c, true, bent);
            folded(c, false, bent);
            c.restore();
            if (crack != null) {
                c.save();
                c.translate(at[0], at[1]);
                c.scale((at[2] - at[0]) / DuoGeometry.INNER_W, (at[3] - at[1]) / DuoGeometry.INNER_H);
                c.clipPath(whole[DuoGeometry.INNER]);
                damage(c);
                c.restore();
            }
        }
        c.save();
        c.translate(at[0], at[1]);
        c.scale((at[2] - at[0]) / (panel == DuoGeometry.COVER ? DuoGeometry.COVER_W : DuoGeometry.INNER_W),
                (at[3] - at[1]) / (panel == DuoGeometry.COVER ? DuoGeometry.COVER_H : DuoGeometry.INNER_H));
        front.setAlpha(255);
        c.drawPath(corners[panel], front);
        c.restore();
        c.save();
        page(c, s, false);
        fill(c, panel == DuoGeometry.COVER ? coverRim : pageRim, panel == DuoGeometry.COVER ? rim : rimRight);
        c.restore();
        if (panel == DuoGeometry.INNER) {
            c.save();
            page(c, s, true);
            fill(c, pageRim, rimRight);
            c.restore();
        }
    }
}
