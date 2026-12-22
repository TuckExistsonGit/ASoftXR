package com.asoft.ios;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;

/**
 * The iPhone Duo around its picture: the drawn body that folds with the angle (DuoGeometry, DuoPainter), the lit panel's picture in it,
 * and the fold bar. The picture's view is laid out once a panel, at the size it has when the Duo stands closed or flat, and is only
 * moved and scaled while the hinge moves: the frames stay the guest's own, and a touch goes through the same matrix, so it is exact at
 * every moment. The panel and its size are what the engine says (XHD1); until it says so there is the cover and no fold bar.
 */
final class DuoCase extends ViewGroup implements Choreographer.FrameCallback {
    interface Guest {
        /** The angle's next step, for the engine. */
        void fold(int centidegrees);

        /** A small copy of the picture as it is seen, @w x @h, or null. Called off the UI thread. */
        int[] snapshot(int w, int h);

        /** Where the side bar may stand now (DuoGeometry.Room.bar), and whether it is a row (upright). */
        void bar(boolean upright, float at);

        /** The hinge came to rest at @angle. */
        void rests(float angle);
    }

    /** How long the frame's change from one panel to the other takes, and how long the old picture waits for the new one's first frame. */
    private static final float CHANGE_MS = 280f, FADE_MS = 240f;
    private static final long WAIT_MS = 1200;
    /** The old picture is kept from this near the swap on (degrees), this often. */
    private static final float KEEP_NEAR = 32f;
    private static final long KEEP_MS = 180;
    private static final int KEEP_W = 466, KEEP_H = 678, KEEP_INNER_W = 951, KEEP_INNER_H = 669;

    private final Guest guest;
    private final View screen, cover;
    private final DuoFoldBar bar;
    private final DuoPainter painter = new DuoPainter();
    private final DuoGeometry.Room room = new DuoGeometry.Room();
    private final float density;
    private final float[] cut = new float[4], state = new float[DuoGeometry.SIZE], a = new float[DuoGeometry.SIZE], b = new float[DuoGeometry.SIZE];
    private final float[] picture = new float[4], base = new float[4], old = new float[4];
    private final Paint veil = new Paint(Paint.FILTER_BITMAP_FLAG), black = new Paint();
    private final RectF r = new RectF();
    private DuoAngle angle = new DuoAngle(0);
    private float first = -1;
    private boolean drawn = true, plain, told, ticking, moved;
    private int panel = DuoGeometry.COVER, frameW = DuoGeometry.COVER_W, frameH = DuoGeometry.COVER_H;
    /** The change of panels: 1 it is done; the old panel's kept picture; the time the new one's first frame may still take. */
    private float change = 1f, fade = 0f;
    private long changeAt, waitUntil, fadeAt;
    private boolean ready = true;
    private Bitmap kept, veiling;
    private volatile boolean keeping;
    private long keptAt;

    DuoCase(Context c, View screen, View cover, Guest guest) {
        super(c);
        this.guest = guest;
        this.screen = screen;
        this.cover = cover;
        density = c.getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
        setBackgroundColor(0xff000000);
        setClipChildren(false);
        addView(screen);
        addView(cover);
        bar = new DuoFoldBar(c, new DuoFoldBar.Hand() {
            @Override
            public void follow(float to) {
                angle.follow(to);
                run();
            }

            @Override
            public void sweep(float to) {
                DuoCase.this.sweep(to);
            }

            @Override
            public void rest() {
                run();
            }
        });
        bar.setVisibility(GONE);
        addView(bar);
        screen.setPivotX(0);
        screen.setPivotY(0);
        cover.setPivotX(0);
        cover.setPivotY(0);
    }

    DuoFoldBar bar() {
        return bar;
    }

    float angle() {
        return angle.at();
    }

    /**
     * @drawn: the body and the fold bar are there (the fold bar's way); else the picture alone. @from the angle the guest has, @to where
     * it goes, as a sweep, once the engine has named its panel (before that nobody would see the steps, only the last one).
     */
    void begin(boolean drawn, float from, float to) {
        this.drawn = drawn;
        angle = new DuoAngle(from);
        first = to;
        panel = DuoGeometry.COVER;
        guest.fold(angle.centi());
        layoutAgain();
    }

    /** The Duo goes to @degrees by itself. */
    void sweep(float degrees) {
        angle.sweep(degrees);
        run();
    }

    /** The phone's own hinge. */
    void hinge(float degrees) {
        if (told) {
            angle.follow(degrees);
            run();
        } else {
            first = DuoAngle.clamp(degrees);
        }
    }

    /** The small window: the picture alone. */
    void setPlain(boolean plain) {
        if (this.plain != plain) {
            this.plain = plain;
            layoutAgain();
        }
    }

    private boolean body() {
        return drawn && !plain;
    }

    /** The engine's word on the lit panel (on the UI thread). */
    void lit(DuoLink.Panel p) {
        boolean start = !told;
        told = true;
        frameW = p.width;
        frameH = p.height;
        if (p.panel != panel) {
            // the first word of a connection is no change to show: the Duo is as it was left
            if (!start && isLaidOut()) {
                System.arraycopy(state, 0, a, 0, a.length);
                change = 0f;
                changeAt = SystemClock.uptimeMillis();
                veiling = kept;
                kept = null;
                fade = 1f;
                ready = false;
                waitUntil = changeAt + WAIT_MS;
            }
            panel = p.panel;
        }
        if (start && first >= 0 && first != angle.at()) {
            angle.sweep(first);
        }
        layoutAgain();
        run();
    }

    /** The picture's connection as it is now (the activity's look, and while a change waits): @w x @h as seen. */
    void frame(boolean connected, int w, int h) {
        if (!ready && connected && (w > h) == (panel == DuoGeometry.INNER)) {
            ready = true;
            fadeAt = SystemClock.uptimeMillis();
            run();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        run();
    }

    private void layoutAgain() {
        bar.setVisibility(body() && told ? VISIBLE : GONE);
        requestLayout();
        invalidate();
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets in) {
        android.view.DisplayCutout k = in.getDisplayCutout();
        float l = k == null ? 0 : k.getSafeInsetLeft(), t = k == null ? 0 : k.getSafeInsetTop(), rr = k == null ? 0 : k.getSafeInsetRight(),
                bb = k == null ? 0 : k.getSafeInsetBottom();
        if (l != cut[0] || t != cut[1] || rr != cut[2] || bb != cut[3]) {
            cut[0] = l;
            cut[1] = t;
            cut[2] = rr;
            cut[3] = bb;
            layoutAgain();
        }
        return in;
    }

    @Override
    protected void onMeasure(int ws, int hs) {
        setMeasuredDimension(MeasureSpec.getSize(ws), MeasureSpec.getSize(hs));
    }

    private static void sized(View v, float w, float h) {
        int iw = Math.max(1, Math.round(w)), ih = Math.max(1, Math.round(h));
        v.measure(MeasureSpec.makeMeasureSpec(iw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ih, MeasureSpec.EXACTLY));
        v.layout(0, 0, iw, ih);
    }

    /** What the lit panel shows across and down. */
    private int seenW() {
        return panel == DuoGeometry.INNER ? Math.max(frameW, frameH) : Math.min(frameW, frameH);
    }

    private int seenH() {
        return panel == DuoGeometry.INNER ? Math.min(frameW, frameH) : Math.max(frameW, frameH);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int rr, int bb) {
        float w = rr - l, h = bb - t;
        if (w <= 0 || h <= 0) {
            return;
        }
        if (plain) {
            room.body[0] = room.body[1] = 0;
            room.body[2] = w;
            room.body[3] = h;
        } else {
            DuoGeometry.room(w, h, cut, density, body(), room);
        }
        if (body()) {
            DuoGeometry.at(panel, panel == DuoGeometry.COVER ? 0 : 180, room.body[0], room.body[1], room.body[2], room.body[3], b);
            DuoGeometry.picture(panel, b, base);
        } else {
            DuoGeometry.alone(seenW(), seenH(), room.body[0], room.body[1], room.body[2], room.body[3], base);
        }
        sized(screen, base[2] - base[0], base[3] - base[1]);
        sized(cover, base[2] - base[0], base[3] - base[1]);
        if (bar.getVisibility() == VISIBLE) {
            int fl = Math.round(room.fold[0]), ft = Math.round(room.fold[1]), fr = Math.round(room.fold[2]), fb = Math.round(room.fold[3]);
            bar.measure(MeasureSpec.makeMeasureSpec(fr - fl, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(fb - ft, MeasureSpec.EXACTLY));
            bar.layout(fl, ft, fr, fb);
        }
        place();
        if (!plain) {
            guest.bar(h >= w, room.bar);
        }
    }

    /** The state and the picture's place for this moment. */
    private void place() {
        if (body()) {
            DuoGeometry.at(panel, angle.at(), room.body[0], room.body[1], room.body[2], room.body[3], b);
            if (change < 1f) {
                DuoGeometry.between(a, b, DuoGeometry.smooth(change), state);
            } else {
                System.arraycopy(b, 0, state, 0, state.length);
            }
            DuoGeometry.picture(panel, state, picture);
        } else {
            System.arraycopy(base, 0, picture, 0, 4);
        }
        float k = (picture[2] - picture[0]) / Math.max(1, screen.getWidth()), x = picture[0], y = picture[1];
        if (Math.abs(k - 1f) < 0.0015f) {
            k = 1f;                 // standing: whole pixels, no filter
            x = Math.round(x);
            y = Math.round(y);
        }
        move(screen, x, y, k);
        move(cover, x, y, k);
        bar.show(angle.at(), panel == DuoGeometry.INNER);
        invalidate();
    }

    private static void move(View v, float x, float y, float k) {
        v.setTranslationX(x);
        v.setTranslationY(y);
        v.setScaleX(k);
        v.setScaleY(k);
    }

    private float inside() {
        float in = panel == DuoGeometry.INNER ? 1f : 0f;
        return change >= 1f ? in : in + (1f - 2f * in) * (1f - DuoGeometry.smooth(change));
    }

    private void run() {
        if (!ticking && isAttachedToWindow()) {      // (not attached yet: onAttachedToWindow)
            ticking = true;
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    @Override
    public void doFrame(long ns) {
        ticking = false;
        long now = SystemClock.uptimeMillis();
        boolean more = angle.moving();
        if (angle.tick(ns / 1_000_000)) {
            moved = true;
            guest.fold(angle.centi());
            keep(now);
        } else if (!angle.moving() && moved) {
            moved = false;
            guest.rests(angle.at());
        }
        if (change < 1f) {
            change = Math.min(1f, (now - changeAt) / CHANGE_MS);
            more = true;
        }
        if (fade > 0f) {
            if (!ready && now > waitUntil) {
                ready = true;
                fadeAt = now;
            }
            fade = ready ? Math.max(0f, 1f - (now - fadeAt) / FADE_MS) : 1f;
            if (fade == 0f) {
                veiling = null;
            }
            more = true;
        }
        place();
        if (more || moved) {
            run();
        }
    }

    /** Near the swap the picture is copied now and then, small, so that the panel that goes out can fade as it was. */
    private void keep(long now) {
        if (!body() || keeping || now - keptAt < KEEP_MS || Math.abs(angle.at() - DuoGeometry.SWAP) > KEEP_NEAR || fade > 0f) {
            return;
        }
        keeping = true;
        keptAt = now;
        final boolean in = panel == DuoGeometry.INNER;
        final int w = in ? KEEP_INNER_W : KEEP_W, h = in ? KEEP_INNER_H : KEEP_H;
        new Thread(() -> {
            int[] px = guest.snapshot(w, h);
            Bitmap one = null;
            if (px != null) {
                // with the glass's round corners, as it was seen
                one = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
                fill.setShader(new android.graphics.BitmapShader(Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888),
                        android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP));
                new Canvas(one).drawPath(DuoPainter.glass(in ? DuoGeometry.INNER : DuoGeometry.COVER, w, h), fill);
            }
            final Bitmap copy = one;
            post(() -> {
                keeping = false;
                if (copy != null && in == (panel == DuoGeometry.INNER) && fade == 0f) {
                    kept = copy;
                }
            });
        }, "duo-keep").start();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (body()) {
            painter.under(c, state, inside(), angle.at());
        }
    }

    @Override
    protected void dispatchDraw(Canvas c) {
        super.dispatchDraw(c);
        if (fade > 0f) {
            black.setAlpha(Math.round(255 * fade));
            c.drawRect(picture[0], picture[1], picture[2], picture[3], black);
        }
        if (!body()) {
            return;
        }
        if (fade > 0f && panel == DuoGeometry.INNER) {
            painter.leaving(c, state, inside(), angle.at());
        }
        if (fade > 0f && veiling != null) {
            // the panel that went out, at its own size and shape on the same body
            DuoGeometry.picture(1 - panel, state, old);
            r.set(old[0], old[1], old[2], old[3]);
            float a = Math.min(fade, 1f - DuoGeometry.smooth(change) * 0.65f), hx = state[DuoGeometry.HX];
            if (panel == DuoGeometry.COVER) {
                // closing: the left page turns its back, so its half of the picture goes first
                c.save();
                c.clipRect(0, 0, hx, getHeight());
                veil.setAlpha(Math.round(255 * a * Math.max(0f, 1f - change * 2.5f)));
                c.drawBitmap(veiling, null, r, veil);
                c.restore();
            }
            c.save();
            c.clipRect(panel == DuoGeometry.COVER ? hx : 0, 0, getWidth(), getHeight());
            veil.setAlpha(Math.round(255 * a));
            c.drawBitmap(veiling, null, r, veil);
            c.restore();
        }
        painter.over(c, panel, state, picture, inside(), angle.at());
    }
}
