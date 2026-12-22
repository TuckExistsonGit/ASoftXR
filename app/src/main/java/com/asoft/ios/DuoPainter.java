package com.asoft.ios;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Draws the iPhone Duo's body for a DuoGeometry state: what is under the picture (metal, black front, the back half with its cameras,
 * the hinge's edge) and what is over it (the glass's round corners, the crease). Everything is made once, in the pages' own pixels;
 * a frame only sets matrices, so it makes no garbage.
 */
final class DuoPainter {
    private static final float W = DuoGeometry.PAGE_W, H = DuoGeometry.PAGE_H, SP = DuoGeometry.SPINE;
    /** The metal rim's width, the body's outer corners, and the small ones at the hinge. */
    private static final float RIM = 17f, OUTER = 196f, HINGE = 44f;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), front = new Paint(Paint.ANTI_ALIAS_FLAG), shade = new Paint(Paint.ANTI_ALIAS_FLAG),
            stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix m = new Matrix();
    private final float[] from = {0, 0, W, 0, W, H, 0, H}, to = new float[8];
    private final RectF r = new RectF();
    private final Path coverBody, coverFront, backBody, backFace, leftBody, leftFront, rightBody, rightFront;
    private final Path[] corners = new Path[2];
    /** The metal rims alone: drawn again over the picture, whose square corners reach out over them. */
    private final Path coverRim, leftRim, rightRim;
    private final Shader rim, rimRight, back, backLight, spine, plateau, lens, glass, creaseDark, leftShade, rightShade;

    DuoPainter() {
        coverBody = page(0, HINGE, OUTER);
        coverFront = page(RIM, HINGE, OUTER);
        backBody = page(0, OUTER, HINGE);
        backFace = page(5f, OUTER, HINGE);
        leftBody = half(0, true);
        leftFront = half(RIM, true);
        rightBody = half(0, false);
        rightFront = half(RIM, false);
        coverRim = ring(coverBody, coverFront);
        leftRim = ring(leftBody, leftFront);
        rightRim = ring(rightBody, rightFront);
        corners[DuoGeometry.COVER] = around(DuoGeometry.COVER_W, DuoGeometry.COVER_H, 58f, 158f);
        corners[DuoGeometry.INNER] = around(DuoGeometry.INNER_W, DuoGeometry.INNER_H, 150f, 150f);
        // the same metal as the home page's devices (DeviceView)
        rim = new LinearGradient(0, 0, W, H, new int[] {0xffa2a8b5, 0xff5c626f, 0xff474c58, 0xff8a909d}, new float[] {0f, 0.3f, 0.7f, 1f}, Shader.TileMode.CLAMP);
        // (the right inner page's: the two rims meet at the hinge in one tone)
        rimRight = new LinearGradient(W, 0, 0, H, new int[] {0xffa2a8b5, 0xff5c626f, 0xff474c58, 0xff8a909d}, new float[] {0f, 0.3f, 0.7f, 1f}, Shader.TileMode.CLAMP);
        back = new LinearGradient(0, 0, W, H, new int[] {0xff7b818e, 0xff5b616d, 0xff3f444f}, new float[] {0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        backLight = new LinearGradient(0, 0, W, 0, new int[] {0x30ffffff, 0x00ffffff, 0x00000000, 0x66000000}, new float[] {0f, 0.25f, 0.6f, 1f}, Shader.TileMode.CLAMP);
        spine = new LinearGradient(0, 0, SP, 0, new int[] {0xff30343e, 0xff8d93a0, 0xffb4bac6, 0xff5a606c, 0xff262a33}, new float[] {0f, 0.3f, 0.45f, 0.75f, 1f}, Shader.TileMode.CLAMP);
        plateau = new LinearGradient(0, 120, 0, 480, new int[] {0xff868c99, 0xff5d636f}, null, Shader.TileMode.CLAMP);
        lens = new LinearGradient(0, 180, 0, 420, new int[] {0xff2a2e38, 0xff9298a5}, null, Shader.TileMode.CLAMP);
        glass = new RadialGradient(0, 0, 92, new int[] {0xff28344e, 0xff11151f, 0xff05060a}, new float[] {0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        creaseDark = new LinearGradient(-170, 0, 170, 0, new int[] {0x00000000, 0x2e000000, 0xb0000000, 0x24ffffff, 0x00ffffff},
                new float[] {0f, 0.36f, 0.5f, 0.56f, 1f}, Shader.TileMode.CLAMP);
        leftShade = new LinearGradient(-W, 0, 0, 0, new int[] {0x14ffffff, 0x00000000, 0xa0000000}, new float[] {0f, 0.35f, 1f}, Shader.TileMode.CLAMP);
        rightShade = new LinearGradient(W, 0, 0, 0, new int[] {0x00000000, 0x18000000, 0x70000000}, new float[] {0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
        front.setColor(0xff000000);
        stroke.setStyle(Paint.Style.STROKE);
    }

    /** A page with four round corners, @in inside the body's edge: @l the left ones, @rr the right ones. */
    private static Path page(float in, float l, float rr) {
        Path q = new Path();
        float a = Math.max(4, l - in), b = Math.max(4, rr - in);
        q.addRoundRect(new RectF(in, in, W - in, H - in), new float[] {a, a, b, b, b, b, a, a}, Path.Direction.CW);
        return q;
    }

    /** An inner page: round outside, straight at the hinge, where the two meet. */
    private static Path half(float in, boolean left) {
        Path q = new Path();
        float o = OUTER - in;
        q.addRoundRect(new RectF(left ? in : -1, in, left ? W + 1 : W - in, H - in), left ? new float[] {o, o, 0, 0, 0, 0, o, o}
                : new float[] {0, 0, o, o, o, o, 0, 0}, Path.Direction.CW);
        return q;
    }

    /** @panel's glass as a path of @w x @h, for a kept copy of its picture. */
    static Path glass(int panel, float w, float h) {
        Path q = new Path();
        float k = w / (panel == DuoGeometry.COVER ? DuoGeometry.COVER_W : DuoGeometry.INNER_W), l = (panel == DuoGeometry.COVER ? 58f : 150f) * k,
                rr = (panel == DuoGeometry.COVER ? 158f : 150f) * k;
        q.addRoundRect(new RectF(0, 0, w, h), new float[] {l, l, rr, rr, rr, rr, l, l}, Path.Direction.CW);
        return q;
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

    private boolean place(float hx, float hy, float hb, float ox, float ot, float ob, boolean left) {
        if (Math.abs(ox - hx) < 1.5f) {
            return false;
        }
        put(0, left ? ox : hx, left ? ot : hy);
        put(1, left ? hx : ox, left ? hy : ot);
        put(2, left ? hx : ox, left ? hb : ob);
        put(3, left ? ox : hx, left ? ob : hb);
        return m.setPolyToPoly(from, 0, to, 0, 4);
    }

    private void put(int i, float x, float y) {
        to[2 * i] = x;
        to[2 * i + 1] = y;
    }

    private static int alpha(float a) {
        return Math.round(255 * Math.max(0f, Math.min(1f, a)));
    }

    /** The body under the picture. @inside: 0 the cover is lit, 1 the inner screen, between while they change. @angle for the light. */
    void under(Canvas c, float[] s, float inside, float angle) {
        float k = s[DuoGeometry.S], hx = s[DuoGeometry.HX], hy = s[DuoGeometry.HY], hb = hy + H * k, edge = hx - SP * k * (1f - inside);
        // the left half: the back half's metal outside, or the inner page
        if (place(edge, hy, hb, s[DuoGeometry.LX], s[DuoGeometry.LT], s[DuoGeometry.LB], true)) {
            c.save();
            c.concat(m);
            if (inside < 1f) {
                back(c, angle, 1f - inside);
            }
            if (inside > 0f) {
                body(c, leftBody, leftFront, rim, inside);
            }
            c.restore();
        }
        spine(c, s, inside);
        if (place(hx, hy, hb, s[DuoGeometry.RX], s[DuoGeometry.RT], s[DuoGeometry.RB], false)) {
            c.save();
            c.concat(m);
            if (inside < 1f) {
                body(c, coverBody, coverFront, rim, 1f);
            }
            if (inside > 0f) {
                body(c, rightBody, rightFront, rimRight, inside);
            }
            c.restore();
        }
        if (inside > 0f) {
            // the hinge's two ends in the rim
            p.setShader(null);
            p.setColor(0xff262a33);
            p.setAlpha(alpha(inside));
            c.drawRect(hx - 9 * k, hy, hx + 9 * k, hy + RIM * k, p);
            c.drawRect(hx - 9 * k, hb - RIM * k, hx + 9 * k, hb, p);
        }
    }

    // the hinge's edge
    private void spine(Canvas c, float[] s, float inside) {
        if (inside < 1f) {
            float k = s[DuoGeometry.S];
            c.save();
            c.translate(s[DuoGeometry.HX] - SP * k, s[DuoGeometry.HY]);
            c.scale(k, k);
            p.setShader(spine);
            p.setAlpha(alpha(1f - inside));
            r.set(0, 5, SP + 30, H - 5);
            c.drawRoundRect(r, 30, 30, p);
            c.restore();
        }
    }

    /** While the Duo opens and the new, wide picture's place is still dark: the back half's metal once more, over that dark, as it goes. */
    void leaving(Canvas c, float[] s, float inside, float angle) {
        float k = s[DuoGeometry.S], hy = s[DuoGeometry.HY];
        if (inside < 1f && place(s[DuoGeometry.HX] - SP * k * (1f - inside), hy, hy + H * k, s[DuoGeometry.LX], s[DuoGeometry.LT], s[DuoGeometry.LB], true)) {
            c.save();
            c.concat(m);
            back(c, angle, 1f - inside);
            c.restore();
            spine(c, s, inside);
        }
    }

    private void body(Canvas c, Path metal, Path black, Shader tone, float a) {
        p.setShader(tone);
        p.setAlpha(alpha(a));
        c.drawPath(metal, p);
        front.setAlpha(alpha(a));
        c.drawPath(black, front);
    }

    private void back(Canvas c, float angle, float a) {
        int al = alpha(a);
        p.setShader(rim);
        p.setAlpha(al);
        c.drawPath(backBody, p);
        p.setShader(back);
        p.setAlpha(al);
        c.drawPath(backFace, p);
        // two cameras on their plateau, near the outer edge
        p.setShader(plateau);
        p.setAlpha(al);
        r.set(110, 120, 830, 480);
        c.drawRoundRect(r, 180, 180, p);
        stroke.setColor(0x50ffffff);
        stroke.setAlpha(al * 0x50 / 255);
        stroke.setStrokeWidth(5);
        c.drawRoundRect(r, 180, 180, stroke);
        for (int i = 0; i < 2; i++) {
            float x = 290 + i * 360;
            p.setShader(lens);
            p.setAlpha(al);
            c.drawCircle(x, 300, 134, p);
            c.save();
            c.translate(x, 300);
            p.setShader(glass);
            p.setAlpha(al);
            c.drawCircle(0, 0, 112, p);
            p.setShader(null);
            p.setColor(0xffffffff);
            p.setAlpha(al * 46 / 255);
            c.drawCircle(-34, -38, 15, p);
            c.restore();
        }
        shade.setShader(backLight);
        shade.setAlpha(al);
        c.drawPath(backBody, shade);
        // seen from the side it is in its own shade; it comes into the light as it swings out
        front.setAlpha(alpha(a * 0.55f * (1f - DuoGeometry.out(angle))));
        c.drawPath(backBody, front);
    }

    /** What lies over the lit picture (@at: its rectangle): the round corners, and on the inner screen the crease. */
    void over(Canvas c, int panel, float[] s, float[] at, float inside, float angle) {
        float k = s[DuoGeometry.S];
        if (panel == DuoGeometry.INNER) {
            float bent = DuoGeometry.bent(angle);
            c.save();
            c.clipRect(at[0], at[1], at[2], at[3]);
            c.translate(s[DuoGeometry.HX], s[DuoGeometry.HY]);
            c.scale(k, k);
            if (bent > 0.004f) {
                shade.setShader(leftShade);
                shade.setAlpha(alpha(0.42f * bent * inside));
                c.drawRect(-W, 0, 0, H, shade);
                shade.setShader(rightShade);
                shade.setAlpha(alpha(0.42f * bent * inside));
                c.drawRect(0, 0, W, H, shade);
            }
            shade.setShader(creaseDark);
            shade.setAlpha(alpha((0.13f + 0.5f * bent) * inside));
            c.drawRect(-170, 0, 170, H, shade);
            c.restore();
        }
        c.save();
        c.translate(at[0], at[1]);
        c.scale(k, k);
        front.setAlpha(255);
        c.drawPath(corners[panel], front);
        c.restore();
        if (panel == DuoGeometry.COVER) {
            rim(c, s, coverRim, false, 1f - inside);
        } else {
            rim(c, s, leftRim, true, inside);
            rim(c, s, rightRim, false, inside);
        }
    }

    private void rim(Canvas c, float[] s, Path ring, boolean left, float a) {
        float hy = s[DuoGeometry.HY], hb = hy + H * s[DuoGeometry.S];
        if (a > 0f && (left ? place(s[DuoGeometry.HX], hy, hb, s[DuoGeometry.LX], s[DuoGeometry.LT], s[DuoGeometry.LB], true)
                : place(s[DuoGeometry.HX], hy, hb, s[DuoGeometry.RX], s[DuoGeometry.RT], s[DuoGeometry.RB], false))) {
            c.save();
            c.concat(m);
            p.setShader(ring == rightRim ? rimRight : rim);
            p.setAlpha(alpha(a));
            c.drawPath(ring, p);
            c.restore();
        }
    }
}
