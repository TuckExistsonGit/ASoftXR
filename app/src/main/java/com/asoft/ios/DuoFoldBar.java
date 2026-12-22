package com.asoft.ios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * The fold bar: the Duo itself seen from its side, two thin halves at a hinge. A finger turns the upper one along its arc from closed
 * to flat; at the three stops (closed, a book, flat) it holds with a tick, and a tap on a stop's dot lets the Duo go there by itself.
 * A few seconds after the last touch only the two halves' thin line stays.
 */
final class DuoFoldBar extends View {
    interface Hand {
        /** The finger is at @angle. */
        void follow(float angle);

        /** Go to @angle as a hand would. */
        void sweep(float angle);

        /** The finger is up. */
        void rest();
    }

    /** What a touch at a place of the bar is (pure; DuoFoldBarTest). */
    static final class Touch {
        private Touch() {}

        /** The arc's angle under (@dx, @dy) from the hinge, y down; under the hinge's line the nearer end. */
        static float angle(float dx, float dy) {
            if (dy >= 0) {
                return dx < 0 ? DuoAngle.OPEN : DuoAngle.CLOSED;
            }
            return (float) Math.toDegrees(Math.atan2(-dy, dx));
        }

        /** The stop whose dot on the arc of radius @r is within @near of (@dx, @dy); -1: none. */
        static int stop(float dx, float dy, float r, float near) {
            for (int i = 0; i < DuoAngle.STOPS.length; i++) {
                double a = Math.toRadians(DuoAngle.STOPS[i]);
                if (Math.hypot(dx - Math.cos(a) * r, dy + Math.sin(a) * r) <= near) {
                    return i;
                }
            }
            return -1;
        }

        /** Where a tap on the halves themselves goes: open if it is nearer closed, else closed. */
        static float other(float at) {
            return at < DuoAngle.OPEN / 2 ? DuoAngle.OPEN : DuoAngle.CLOSED;
        }
    }

    private static final long REST_MS = 2600, FADE_MS = 320;

    private final Hand hand;
    private final float d;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF(), arc = new RectF();
    private Shader metal;
    private float length, thick, cx, cy, radius;
    private float at;
    private int digitsOf = -1;
    private String digits = "";
    /** Every degree's words, so that a moving frame makes none. */
    private static final String[] DIGITS = new String[181], SAID = new String[181];

    static {
        for (int i = 0; i <= 180; i++) {
            DIGITS[i] = i + "°";
            SAID[i] = "Hinge, " + i + " degrees";
        }
    }

    private boolean inner, down, dragging;
    private float downX, downY, grab;
    private int held = DuoAngle.stop(at);
    /** Uptime of the last touch or move, and how much of the bar is there (0: the thin line alone). */
    private long lastUse = SystemClock.uptimeMillis();
    private float there = 1f;
    private long lastDraw;
    private boolean forced;

    DuoFoldBar(Context c, Hand hand) {
        super(c);
        this.hand = hand;
        d = c.getResources().getDisplayMetrics().density;
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(13 * c.getResources().getDisplayMetrics().scaledDensity);
        text.setTypeface(Ui.SEMI);
        text.setFontFeatureSettings("tnum");
        setFocusable(false);
        describe();
    }

    private float dp(float v) {
        return v * d;
    }

    /** The hinge is at @angle (every step of it), and which screen is lit. */
    void show(float angle, boolean innerLit) {
        if (angle != at || innerLit != inner) {
            if (Math.abs(angle - at) > 0.02f) {
                lastUse = SystemClock.uptimeMillis();
            }
            at = angle;
            inner = innerLit;
            int stop = DuoAngle.stop(at);
            if (stop != held) {
                if (stop >= 0 && isAttachedToWindow()) {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                }
                held = stop;
            }
            describe();
            invalidate();
        }
    }

    /** The bar at its fullest or thinnest at once (the preview's pictures). */
    void force(boolean awake) {
        there = awake ? 1f : 0f;
        forced = awake;
        lastUse = 0;
        invalidate();
    }

    private void describe() {
        int now = Math.round(at);
        if (now != digitsOf) {
            digitsOf = now;
            digits = DIGITS[now];
            setContentDescription(SAID[now]);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        thick = dp(8);
        radius = Math.min(w / 2f - dp(14), Math.min(h - dp(60), dp(92)));
        length = radius - dp(14);
        cx = w / 2f;
        cy = h > w ? h / 2f + radius / 2 : radius + dp(8) + Math.max(0, (h - radius - dp(60)) / 2);
        arc.set(cx - radius, cy - radius, cx + radius, cy + radius);
        metal = new LinearGradient(0, 0, Math.max(1, length), 0, new int[] {0xff5c626f, 0xffb4bac6, 0xff7d8390}, new float[] {0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float goal = forced || down || now - lastUse < REST_MS ? 1f : 0f;
        if (there != goal) {
            float step = lastDraw == 0 || now - lastDraw > 100 ? 0.05f : (now - lastDraw) / (float) FADE_MS;
            there = goal > there ? Math.min(goal, there + step * 2) : Math.max(goal, there - step);
        }
        lastDraw = now;
        float w = DuoGeometry.smooth(there);
        // the arc and its stops
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(dp(1.25f));
        p.setColor(0xffffffff);
        p.setAlpha(Math.round(44 * w));
        c.drawArc(arc, 180, 180, false, p);
        // the way gone, a little brighter
        p.setAlpha(Math.round(130 * w));
        if (at > 0.5f) {
            c.drawArc(arc, -at, at, false, p);
        }
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < DuoAngle.STOPS.length; i++) {
            double a = Math.toRadians(DuoAngle.STOPS[i]);
            p.setAlpha(Math.round((i == held ? 255 : 120) * w));
            c.drawCircle(cx + (float) Math.cos(a) * radius, cy - (float) Math.sin(a) * radius, dp(i == held ? 3.6f : 2.4f), p);
        }
        // the halves: metal while in use, a thin line at rest
        float t = dp(1.5f) + (thick - dp(1.5f)) * w;
        c.save();
        c.translate(cx, cy);
        half(c, 0, t, w, inner ? 1 : 0);
        c.rotate(-at);
        half(c, -t, 0, w, inner ? 1 : -1);
        c.restore();
        // the hinge
        p.setShader(null);
        p.setColor(0xff30343e);
        p.setAlpha(Math.round(255 * w));
        c.drawCircle(cx, cy, dp(3.2f), p);
        text.setColor(0xffffffff);
        text.setAlpha(Math.round(204 * w));
        c.drawText(digits, cx, cy + thick + dp(24), text);
        if (there != goal) {
            postInvalidateOnAnimation();
        } else if (goal == 1f && !down && !forced) {
            postInvalidateDelayed(Math.max(16, REST_MS - (now - lastUse)));
        }
    }

    /** One half from the hinge outwards, y @t0 to @t1. @lit: 1 its inner face shines, -1 its outer one, 0 none. */
    private void half(Canvas c, float t0, float t1, float w, int lit) {
        p.setShader(metal);
        p.setAlpha(Math.round(140 + 115 * w));
        r.set(dp(0.75f), t0, length, t1);
        float round = Math.min((t1 - t0) / 2, dp(3));
        c.drawRoundRect(r, round, round, p);
        p.setShader(null);
        if (lit != 0) {
            boolean top = (t0 == 0) == (lit > 0);           // the lower half's inner face is up, the upper half's down
            float y = top ? t0 + dp(0.9f) : t1 - dp(0.9f);
            p.setColor(0xffffffff);
            p.setAlpha(Math.round(235 * w));
            r.set(dp(6), y - dp(0.9f), length - dp(5), y + dp(0.9f));
            c.drawRoundRect(r, dp(0.9f), dp(0.9f), p);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float dx = e.getX() - cx, dy = e.getY() - cy;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                down = true;
                dragging = false;
                downX = e.getX();
                downY = e.getY();
                grab = at - Touch.angle(dx, dy);
                lastUse = SystemClock.uptimeMillis();
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging && Math.hypot(e.getX() - downX, e.getY() - downY) > ViewConfiguration.get(getContext()).getScaledTouchSlop()) {
                    dragging = true;
                    // from here on, so that the slop is no jump
                    grab = at - Touch.angle(dx, dy);
                }
                if (dragging) {
                    float finger = Touch.angle(dx, dy);
                    // the finger may have taken hold beside the half: what is left of that is used up at the ends
                    float want = finger + grab;
                    if (want < 0 || want > DuoAngle.OPEN) {
                        grab = DuoAngle.clamp(want) - finger;
                    }
                    hand.follow(DuoAngle.held(want));
                }
                lastUse = SystemClock.uptimeMillis();
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging) {
                    int stop = Touch.stop(dx, dy, radius, dp(26));
                    performClick();
                    if (stop >= 0) {
                        hand.sweep(DuoAngle.STOPS[stop]);
                    } else if (Math.hypot(dx, dy) < radius) {
                        hand.sweep(Touch.other(at));
                    }
                }
                // (falls through)
            case MotionEvent.ACTION_CANCEL:
                down = dragging = false;
                lastUse = SystemClock.uptimeMillis();
                hand.rest();
                invalidate();
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.SeekBar");
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
    }

    @Override
    public boolean performAccessibilityAction(int action, Bundle args) {
        boolean on = action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, off = action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD;
        if (on || off) {
            hand.sweep(next(at, on));
            return true;
        }
        return super.performAccessibilityAction(action, args);
    }

    /** The stop after (or before) @at. */
    static float next(float at, boolean forward) {
        if (forward) {
            for (float s : DuoAngle.STOPS) {
                if (s > at + 0.5f) {
                    return s;
                }
            }
            return DuoAngle.OPEN;
        }
        for (int i = DuoAngle.STOPS.length - 1; i >= 0; i--) {
            if (DuoAngle.STOPS[i] < at - 0.5f) {
                return DuoAngle.STOPS[i];
            }
        }
        return DuoAngle.CLOSED;
    }
}
