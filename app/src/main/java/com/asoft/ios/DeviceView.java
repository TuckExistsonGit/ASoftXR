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
 * One of the home screen's devices, drawn the way the app's logo draws its iPhone: a metal frame, a black
 * front, and on its screen what the system last showed (ScreenActivity keeps a small picture, Guest.thumbFile).
 * iOS 27 is an iPhone with the island, iOS 16 the iPhone X its 1125x2436 screen belongs to (iPhone10,3: the wide notch, no
 * Home button),
 * iOS 7 the iPhone 5s (iPhone6,1: a 4-inch 640x1136 screen between wide bezels, the Home button with its metal ring), and
 * watchOS a watch with its crown and band, the iPhone Duo its own body, a little open or, after a picture of its inner screen, unfolded
 * (DuoPainter), visionOS a headset seen from the front (VisorArt; macOS is MacView). Without a usable picture (none, or ScreenLook says flat) every
 * kind falls back the same way: Wallpaper, a calm wash in the system's own colours (the watch adds its rings, iOS 7 has a bright
 * one of its own with a thin number); a system that is
 * not installed is an empty, faint device with a plus.
 */
final class DeviceView extends View implements ShotDevice {
    static final int ISLAND = 0, NOTCH = 1, WATCH = 2, MAC = 3, HOME = 4, DUO = 5, VISION = 6;
    private final PhoneBox.Layout home = new PhoneBox.Layout();
    /** The Duo's width over its height on the stage: room for the back half that looks out, and for the open one. */
    static final float DUO_ASPECT = 1.02f;
    /** A headset's view, width over height: the visor with its band (VisorShape.fit). */
    static final float VISION_ASPECT = 2.05f;
    private static final int[] METAL = {0xff8a909d, 0xff3a3f4b, 0xff2a2e38, 0xff737986};
    private static final float[] METAL_AT = {0f, 0.12f, 0.88f, 1f};
    private static final int FRONT = 0xff0a0c11;

    private final float d;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF(), s = new RectF();
    private final Rect src = new Rect();
    private final Path clip = new Path();
    private int kind = ISLAND;
    private Bitmap shot;
    private boolean present = true, awake;
    private String label;
    /** The picture the flat check last ran on, and its answer (a bitmap is sampled once, not at every draw). */
    private Bitmap checked;
    private boolean checkedFlat;
    private int[] tint;
    /** The headset's drawing with what it keeps per size; only a VISION device makes one. */
    private VisorArt visor;

    DeviceView(Context c, int kind, int[] tint) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        this.kind = kind;
        this.tint = tint;
    }

    /** @shot: the system's last picture or null; @present: it is installed; @awake: it runs now. */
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

    /** True when the picture can be drawn: there is one and it is not (nearly) one colour. */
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

    private void metal(float left, float right) {
        p.setShader(new LinearGradient(left, 0, right, 0, METAL, METAL_AT, Shader.TileMode.CLAMP));
        p.setAlpha(present ? 255 : 80);
    }

    private void flat(int color) {
        p.setShader(null);
        p.setColor(color);
        if (!present) {
            p.setAlpha((color >>> 24) * 80 / 255);
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        if (kind == WATCH) {
            watch(c, w, h);
        } else if (kind == MAC) {
            mac(c, w, h);
        } else if (kind == HOME) {
            homePhone(c, w, h);
        } else if (kind == DUO) {
            duo(c, w, h);
        } else if (kind == VISION) {
            vision(c, w, h);
        } else {
            phone(c, w, h);
        }
    }

    private void phone(Canvas c, float w, float h) {
        float side = dp(2);                              // room for the buttons on the edges
        float bw = w - 2 * side, bh = bw / 0.488f;
        if (bh > h) {
            bh = h;
            bw = bh * 0.488f;
        }
        float x = (w - bw) / 2, y = (h - bh) / 2;
        float rad = bw * 0.19f;
        // the buttons: volume on the left, the side button on the right
        flat(0xff4b505c);
        float t = dp(1.5f);
        c.drawRoundRect(x - t * 0.6f, y + bh * 0.21f, x + t, y + bh * 0.275f, t, t, p);
        c.drawRoundRect(x - t * 0.6f, y + bh * 0.30f, x + t, y + bh * 0.365f, t, t, p);
        c.drawRoundRect(x + bw - t, y + bh * 0.25f, x + bw + t * 0.6f, y + bh * 0.35f, t, t, p);
        // the frame and the front
        metal(x, x + bw);
        r.set(x, y, x + bw, y + bh);
        c.drawRoundRect(r, rad, rad, p);
        float f = Math.max(dp(1.2f), bw * 0.02f);
        flat(FRONT);
        r.inset(f, f);
        c.drawRoundRect(r, rad - f, rad - f, p);
        float b = Math.max(dp(2f), bw * 0.034f);
        s.set(r);
        s.inset(b, b);
        float sr = rad - f - b;
        screen(c, sr);
        if (kind == NOTCH) {
            // the iPhone X's notch: the front's black comes down from the top edge over the middle half of the screen
            flat(FRONT);
            float nw = s.width() * 0.52f, nh = s.width() * 0.085f, cx = s.centerX(), nr = nh * 0.55f;
            c.drawRect(cx - nw / 2, s.top - 1, cx + nw / 2, s.top + nh - nr, p);
            c.drawRoundRect(cx - nw / 2, s.top, cx + nw / 2, s.top + nh, nr, nr, p);
            // the speaker slot in it
            flat(0xff1b1e26);
            float ew = nw * 0.26f, eh = Math.max(dp(1f), nh * 0.16f), ey = s.top + nh * 0.42f;
            c.drawRoundRect(cx - ew / 2, ey - eh / 2, cx + ew / 2, ey + eh / 2, eh, eh, p);
        }
        if (kind == ISLAND && present) {
            p.setShader(null);
            p.setColor(0xff04050a);
            float iw = s.width() * 0.30f, ih = s.width() * 0.088f, top = s.top + s.width() * 0.05f, cx = s.centerX();
            c.drawRoundRect(cx - iw / 2, top, cx + iw / 2, top + ih, ih / 2, ih / 2, p);
        }
    }

    /** The iPhone 5s (Phone5s), in the finish the frame around iOS 7's running screen has. */
    private void homePhone(Canvas c, float w, float h) {
        float side = dp(2);                              // room for the buttons on the edges
        float bw = w - 2 * side, bh = bw / PhoneBox.ASPECT;
        if (bh > h - 2 * side) {
            bh = h - 2 * side;
            bw = bh * PhoneBox.ASPECT;
        }
        PhoneBox.Layout l = home;
        l.bodyL = (w - bw) / 2;
        l.bodyT = (h - bh) / 2;
        l.bodyR = l.bodyL + bw;
        l.bodyB = l.bodyT + bh;
        PhoneBox.parts(l, bw, bh);
        int finish = HostedPrefs.ios7Finish(getContext()), alpha = present ? 255 : 80;
        Phone5s.buttons(c, l, finish, d, alpha, p);
        Phone5s.body(c, l, finish, Math.max(dp(1.8f), bw * 0.026f), alpha, p, r);
        Phone5s.camera(c, l, finish, alpha, p);
        Phone5s.earpiece(c, l, finish, d, alpha, p, r);
        // the screen: 640 x 1136, square-cornered, centred between the two bezels
        s.set(l.screenL, l.screenT, l.screenR, l.screenB);
        screen(c, dp(0.5f));
        Phone5s.home(c, l, finish, false, d, alpha, p);
    }

    private DuoPainter duo;
    private final float[] fold = new float[DuoGeometry.SIZE], lit = new float[4];

    /** The Duo as its last picture had it: closed with the cover, or flat with the inner screen. */
    private void duo(Canvas c, float w, float h) {
        if (duo == null) {
            duo = new DuoPainter();
        }
        boolean open = usable() && shot.getWidth() > shot.getHeight();
        int panel = open ? DuoGeometry.INNER : DuoGeometry.COVER;
        float angle = open ? 180f : 0f;
        DuoGeometry.at(angle, 0, 0, w, h, fold);
        DuoGeometry.picture(panel, fold, lit);
        s.set(lit[0], lit[1], lit[2], lit[3]);
        int all = present ? -1 : c.saveLayerAlpha(0, 0, w, h, 110);
        duo.book(c, fold, angle, null, null, -1, null);
        screen(c, 0f);
        duo.over(c, panel, fold, lit, angle);
        if (present && !open) {
            // the cover's camera, where the panel has it
            float k = fold[DuoGeometry.S];
            p.setShader(null);
            p.setColor(0xff000000);
            c.drawCircle(s.left + 1254 * k, s.top + 144 * k, 55 * k, p);
        }
        if (all >= 0) {
            c.restoreToCount(all);
        }
    }

    private void watch(Canvas c, float w, float h) {
        float cw = w * 0.80f, ch = cw / 0.83f;
        if (ch > h * 0.66f) {
            ch = h * 0.66f;
            cw = ch * 0.83f;
        }
        float x = (w - cw) / 2 - dp(2), y = (h - ch) / 2;
        // the band, off both ends
        float bw = cw * 0.76f, bx = x + (cw - bw) / 2;
        p.setShader(new LinearGradient(bx, 0, bx + bw, 0, new int[] {0xff16171c, 0xff2a2c33, 0xff16171c}, null, Shader.TileMode.CLAMP));
        p.setAlpha(present ? 255 : 80);
        c.drawRoundRect(bx, -dp(8), bx + bw, y + ch * 0.2f, dp(5), dp(5), p);
        c.drawRoundRect(bx, y + ch * 0.8f, bx + bw, h + dp(8), dp(5), dp(5), p);
        // the crown and the side button
        metal(x + cw - dp(2), x + cw + dp(5));
        c.drawRoundRect(x + cw - dp(2), y + ch * 0.20f, x + cw + dp(4.2f), y + ch * 0.40f, dp(1.8f), dp(1.8f), p);
        c.drawRoundRect(x + cw - dp(2), y + ch * 0.52f, x + cw + dp(2f), y + ch * 0.72f, dp(1.4f), dp(1.4f), p);
        // the case and its front
        float rad = cw * 0.27f;
        metal(x, x + cw);
        r.set(x, y, x + cw, y + ch);
        c.drawRoundRect(r, rad, rad, p);
        float f = Math.max(dp(1.2f), cw * 0.022f);
        flat(FRONT);
        r.inset(f, f);
        c.drawRoundRect(r, rad - f, rad - f, p);
        float b = Math.max(dp(2.2f), cw * 0.05f);
        s.set(r);
        s.inset(b, b);
        screen(c, rad - f - b);
    }

    /** A headset seen from the front: VisorArt's drawing, with the last picture seen through its glass. */
    private void vision(Canvas c, float w, float h) {
        if (visor == null) {
            visor = new VisorArt();
        }
        visor.draw(c, w, h, present && usable() ? shot : null, present, awake, tint, d);
    }

    /** A notebook, its lid open: the lid's metal edge and black front with a notch, and the base below, a little wider. */
    private void mac(Canvas c, float w, float h) {
        float lw = w * 0.84f, lh = lw / 1.52f;
        float baseH = Math.max(dp(3f), lw * 0.05f);
        if (lh + baseH > h) {
            lh = h - baseH;
            lw = lh * 1.52f;
        }
        float x = (w - lw) / 2, y = (h - lh - baseH) / 2;
        float rad = lw * 0.045f;
        // the lid
        metal(x, x + lw);
        r.set(x, y, x + lw, y + lh + rad);
        c.drawRoundRect(r, rad, rad, p);
        float f = Math.max(dp(0.9f), lw * 0.012f);
        flat(FRONT);
        r.set(x + f, y + f, x + lw - f, y + lh);
        c.drawRoundRect(r, rad - f, rad - f, p);
        float b = Math.max(dp(1.6f), lw * 0.022f);
        s.set(r.left + b, r.top + b, r.right - b, r.bottom - b * 0.6f);
        screen(c, Math.max(0f, rad - f - b));
        if (present) {
            // the camera's notch
            flat(FRONT);
            float nw = s.width() * 0.13f, nh = s.height() * 0.045f;
            c.drawRoundRect(s.centerX() - nw / 2, s.top - b, s.centerX() + nw / 2, s.top + nh, nh * 0.6f, nh * 0.6f, p);
        }
        // the base: wider than the lid, a lip to open it in the middle of its front
        float over = lw * 0.045f, by = y + lh;
        metal(x - over, x + lw + over);
        r.set(x - over, by, x + lw + over, by + baseH);
        c.drawRoundRect(r, baseH * 0.5f, baseH * 0.5f, p);
        flat(0xff2a2e38);
        float lip = lw * 0.16f;
        c.drawRoundRect(w / 2 - lip / 2, by, w / 2 + lip / 2, by + baseH * 0.38f, baseH * 0.3f, baseH * 0.3f, p);
    }

    /** The screen @s: the last picture, else the placeholder; dimmed while the system does not run. */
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
            float k = s.width() * 0.13f;
            c.drawLine(s.centerX() - k, s.centerY(), s.centerX() + k, s.centerY(), p);
            c.drawLine(s.centerX(), s.centerY() - k, s.centerX(), s.centerY() + k, p);
        } else if (usable()) {
            // centre crop
            float want = s.width() / s.height(), have = (float) shot.getWidth() / shot.getHeight();
            int sw = shot.getWidth(), sh = shot.getHeight();
            if (have > want) {
                sw = Math.round(sh * want);
            } else {
                sh = Math.round(sw / want);
            }
            src.set((shot.getWidth() - sw) / 2, (shot.getHeight() - sh) / 2, (shot.getWidth() + sw) / 2, (shot.getHeight() + sh) / 2);
            c.drawBitmap(shot, src, s, p);
        } else if (kind == HOME) {
            Wallpaper.drawBright(c, s, label, p);
        } else {
            // no picture (none, or one flat colour): every kind falls back the same way, a calm wash in the system's own colours
            Wallpaper.draw(c, s, label, tint, p, d);
            if (kind == WATCH) {
                rings(c);
            }
        }
        if (present && !awake) {
            p.setShader(null);
            p.setColor(0x3d000000);
            c.drawRect(s, p);
        }
        c.restore();
    }

    /** The watch without a picture: its three rings over the wash. */
    private void rings(Canvas c) {
        p.setShader(null);
        int[] colors = {0xffff375f, 0xff9bf542, 0xff40d4e6};
        float[] sweep = {285, 220, 150};
        float cx = s.centerX(), cy = s.centerY(), stroke = s.width() * 0.085f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(stroke);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 3; i++) {
            float rr = s.width() * 0.33f - i * stroke * 1.22f;
            r.set(cx - rr, cy - rr, cx + rr, cy + rr);
            p.setColor(colors[i]);
            p.setAlpha(60);
            c.drawArc(r, 0, 360, false, p);
            p.setAlpha(255);
            c.drawArc(r, -90, sweep[i], false, p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
    }
}



