package com.asoft.ios;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;

/**
 * The iPhone 5s as this app draws it, by code alone, for the home page's device (DeviceView) and the frame around iOS 7's running
 * picture (HostedPhoneFrame): a chamfered metal edge, the glass face, the camera and the earpiece, the Home button with its metal
 * ring (Touch ID: no square on it, and no logo anywhere). Three finishes. The places come from PhoneBox.
 */
final class Phone5s {
    static final int SPACE_GREY = 0, SILVER = 1, GOLD = 2;

    /** One finish: the band's light and dark, the chamfer's bright and shade, the face, the face's detail, the button's dish. */
    private static final class Finish {
        final int[] band, cut, ring;
        final int face, faceLit, slot, mesh, dishTop, dishBottom;

        Finish(int[] band, int[] cut, int[] ring, int face, int faceLit, int slot, int mesh, int dishTop, int dishBottom) {
            this.band = band;
            this.cut = cut;
            this.ring = ring;
            this.face = face;
            this.faceLit = faceLit;
            this.slot = slot;
            this.mesh = mesh;
            this.dishTop = dishTop;
            this.dishBottom = dishBottom;
        }
    }

    private static final Finish[] FINISHES = {
            new Finish(new int[] {0xffa2a4ab, 0xff55575e, 0xff47494f, 0xff8d9098},
                    new int[] {0xfff1f2f5, 0xff8b8e96, 0xff6c6f77, 0xffd4d6dc},
                    new int[] {0xff6f727a, 0xffc9ccd3, 0xff55585f, 0xfff0f1f4, 0xff6f727a},
                    0xff050608, 0xff15171c, 0xff55585f, 0xff17181c, 0xff020203, 0xff1b1d22),
            new Finish(new int[] {0xffe9eaed, 0xffb9bbc0, 0xffaeb0b6, 0xffdcdee2},
                    new int[] {0xffffffff, 0xffc4c6cb, 0xffa9abb1, 0xfff6f7f9},
                    new int[] {0xff9a9da3, 0xffeef0f3, 0xff8b8e95, 0xffffffff, 0xff9a9da3},
                    0xffe9eaec, 0xfffdfdfe, 0xffaeb1b8, 0xff4a4c52, 0xffd9dbdf, 0xfffbfbfc),
            new Finish(new int[] {0xffeedcb9, 0xffc4a97a, 0xffb59a6c, 0xffe2cca0},
                    new int[] {0xfffff6e0, 0xffd2b98a, 0xffb39766, 0xfffaeac6},
                    new int[] {0xffae9262, 0xfffbeac4, 0xff9d8254, 0xfffff5da, 0xffae9262},
                    0xffebe9e6, 0xfffdfcfb, 0xffc6ae80, 0xff4a4c52, 0xffdddbd7, 0xfffcfbf9),
    };

    private Phone5s() {
    }

    private static Finish of(int finish) {
        return FINISHES[finish >= 0 && finish < FINISHES.length ? finish : SPACE_GREY];
    }

    private static void fill(Paint p, int color, int alpha) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        p.setAlpha((color >>> 24) * alpha / 255);
    }

    private static void shader(Paint p, Shader s, int alpha) {
        p.setColor(0xff000000);
        p.setShader(s);
        p.setAlpha(alpha);
    }

    /** The buttons seen from the front, under the body: the silent switch and the two volume buttons at the left, sleep on top. */
    static void buttons(Canvas c, PhoneBox.Layout l, int finish, float density, int alpha, Paint p) {
        float bw = l.bodyR - l.bodyL, bh = l.bodyB - l.bodyT, x = l.bodyL, y = l.bodyT;
        float t = 1.5f * density, out = Math.max(density, bw * 0.012f);
        fill(p, of(finish).band[1], alpha);
        c.drawRoundRect(x - out, y + bh * 0.135f, x + t, y + bh * 0.172f, t, t, p);
        c.drawRoundRect(x - out, y + bh * 0.218f, x + t, y + bh * 0.280f, t, t, p);
        c.drawRoundRect(x - out, y + bh * 0.306f, x + t, y + bh * 0.368f, t, t, p);
        c.drawRoundRect(x + bw * 0.64f, y - out, x + bw * 0.84f, y + t, t, t, p);
    }

    /**
     * The body: the metal band, the bright chamfer along its edge and the glass face inside. @edge is the metal's width in pixels
     * (the band and the cut together).
     */
    static void body(Canvas c, PhoneBox.Layout l, int finish, float edge, int alpha, Paint p, RectF r) {
        Finish f = of(finish);
        float x = l.bodyL, y = l.bodyT, x2 = l.bodyR, y2 = l.bodyB, rad = l.corner;
        r.set(x, y, x2, y2);
        p.setStyle(Paint.Style.FILL);
        shader(p, new LinearGradient(x, 0, x2, 0, f.band, new float[] {0f, 0.10f, 0.90f, 1f}, Shader.TileMode.CLAMP), alpha);
        c.drawRoundRect(r, rad, rad, p);
        // the chamfer: a fine bright cut along the edge, brightest where the light falls
        float cut = edge * 0.40f, in = edge * 0.60f;
        r.inset(in, in);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(cut);
        shader(p, new LinearGradient(x, y, x2, y2, f.cut, new float[] {0f, 0.35f, 0.70f, 1f}, Shader.TileMode.CLAMP), alpha);
        c.drawRoundRect(r, rad - in, rad - in, p);
        p.setStyle(Paint.Style.FILL);
        // the glass, a little lit towards its upper left
        r.set(x + in + cut / 2, y + in + cut / 2, x2 - in - cut / 2, y2 - in - cut / 2);
        float far = Math.min((x2 - x) * 0.95f, y2 - y);
        shader(p, new RadialGradient(x + (x2 - x) * 0.18f, y, Math.max(1f, far), f.faceLit, f.face, Shader.TileMode.CLAMP), alpha);
        c.drawRoundRect(r, rad - in - cut / 2, rad - in - cut / 2, p);
        // and the room's light across it: a soft slanted band with a sharper far side, as glass gives it back
        int light = finish == SPACE_GREY ? 0x00ffffff : 0x00000000;
        float run = x2 - x;
        shader(p, new LinearGradient(x, y, x + run * 0.86f, y + run * 0.50f,
                new int[] {light, light, light | 0x0f000000, light | 0x07000000, light, light},
                new float[] {0f, 0.50f, 0.74f, 0.745f, 0.90f, 1f}, Shader.TileMode.CLAMP), alpha);
        c.drawRoundRect(r, rad - in - cut / 2, rad - in - cut / 2, p);
        p.setShader(null);
    }

    /** The front camera: a ringed lens with a glint. */
    static void camera(Canvas c, PhoneBox.Layout l, int finish, int alpha, Paint p) {
        float x = l.camX, y = l.camY, r = l.camR;
        fill(p, finish == SPACE_GREY ? 0xff2a2d36 : 0xff3a3d45, alpha);
        c.drawCircle(x, y, r, p);
        fill(p, 0xff07090f, alpha);
        c.drawCircle(x, y, r * 0.74f, p);
        p.setStyle(Paint.Style.FILL);
        shader(p, new RadialGradient(x, y, Math.max(0.5f, r * 0.5f), 0xff233a6e, 0xff0a1024, Shader.TileMode.CLAMP), alpha);
        c.drawCircle(x, y, r * 0.48f, p);
        fill(p, 0x8fbfd4ff, alpha);
        c.drawCircle(x - r * 0.18f, y - r * 0.20f, r * 0.13f, p);
    }

    /** The earpiece: a slot in a metal lip, its mesh as rows of fine holes where there is size for them. */
    static void earpiece(Canvas c, PhoneBox.Layout l, int finish, float density, int alpha, Paint p, RectF r) {
        Finish f = of(finish);
        float w = l.earW, h = Math.max(1.4f * density, l.earH), x = l.earX, y = l.earY;
        p.setStyle(Paint.Style.FILL);
        r.set(x - w / 2, y - h / 2, x + w / 2, y + h / 2);
        shader(p, new LinearGradient(0, r.top, 0, r.bottom, f.cut[2], f.slot, Shader.TileMode.CLAMP), alpha);
        c.drawRoundRect(r, h, h, p);
        r.inset(h * 0.22f, h * 0.22f);
        fill(p, f.mesh, alpha);
        c.drawRoundRect(r, h, h, p);
        float step = r.height() / 3f;
        if (step >= 3f) {
            fill(p, finish == SPACE_GREY ? 0xff4a4d55 : 0xff8b8e96, alpha);
            int row = 0;
            for (float dy = r.top + step * 0.8f; dy < r.bottom - step * 0.4f; dy += step * 0.75f, row++) {
                for (float dx = r.left + step + (row % 2) * step / 2; dx < r.right - step; dx += step) {
                    c.drawCircle(dx, dy, step * 0.2f, p);
                }
            }
        }
    }

    /** The Home button: a polished metal ring round a shallow dish; @pressed: it sits lower, its dish darker. */
    static void home(Canvas c, PhoneBox.Layout l, int finish, boolean pressed, float density, int alpha, Paint p) {
        Finish f = of(finish);
        float x = l.homeX, y = l.homeY, r = l.homeR, ring = Math.max(1.2f * density, r * 0.15f);
        if (r <= 0) {
            return;
        }
        // the seat the button sits in
        fill(p, finish == SPACE_GREY ? 0xff000000 : 0x30000000, alpha);
        c.drawCircle(x, y, r + ring * 0.85f, p);
        p.setStyle(Paint.Style.FILL);
        shader(p, new LinearGradient(x, y - r, x, y + r, f.dishTop, f.dishBottom, Shader.TileMode.CLAMP), alpha);
        c.drawCircle(x, y, r, p);
        if (pressed) {
            fill(p, finish == SPACE_GREY ? 0x2effffff : 0x2a000000, alpha);
            c.drawCircle(x, y, r, p);
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(pressed ? ring * 0.8f : ring);
        shader(p, new SweepGradient(x, y, f.ring, new float[] {0f, 0.2f, 0.45f, 0.72f, 1f}), alpha);
        c.drawCircle(x, y, pressed ? r - ring * 0.12f : r, p);
        // a hair of light inside the ring's lower half
        p.setShader(null);
        p.setStrokeWidth(Math.max(1f, ring * 0.22f));
        p.setColor(0xffffffff);
        p.setAlpha((pressed ? 18 : 44) * alpha / 255);
        float in = r - ring * 0.75f;
        c.drawArc(x - in, y - in, x + in, y + in, 20, 140, false, p);
        p.setStyle(Paint.Style.FILL);
    }
}
