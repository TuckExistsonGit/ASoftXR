package com.asoft.ios;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * The home's stage (DESIGN.md "Home B"): ONE drawn device, the selected system, centred and large with a soft glow behind it.
 * The other systems wait at the sides, a stage width away. A swipe sideways moves them with the finger and, on release, settles
 * on the nearer system (or the next one on a fling) with a short weighted move (280 ms, decelerating, a slight overshoot); the
 * first and the last do not wrap and give way with resistance (StageGeometry has the numbers). A tap on the device is the page's
 * primary action. The stage claims a gesture only after a horizontal move beyond the touch slop that is larger than the vertical
 * one, so the ScrollView around it still scrolls. The devices only draw; the page tells them their pictures (setShot).
 */
final class StageView extends FrameLayout {
    /** The page hears which device was tapped (its index). */
    interface Tap {
        void tapped(int index);
    }

    /** The page hears which system a swipe settles on (called at the release, the move still runs). */
    interface Chose {
        void chose(int index);
    }

    private static final long MOVE_MS = 280;

    private final List<View> devices = new ArrayList<>();
    private final List<ShotDevice> shots = new ArrayList<>();
    private final List<HomeSystem.Device> kinds = new ArrayList<>();
    /** The stage's position: the (fractional) index of the system in the middle. */
    private float pos;
    private int selected;
    private Tap tap;
    private Chose chose;
    private ValueAnimator move;
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private StageGeometry.Box[] boxes = new StageGeometry.Box[0];
    private final int slop;
    private final float flingPx;
    private VelocityTracker velocity;
    private float downX, downY, anchorX, startPos;
    private boolean dragging;

    StageView(Context c) {
        super(c);
        setClipChildren(false);
        setClipToPadding(false);
        setWillNotDraw(false);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        flingPx = StageGeometry.FLING_DP_PER_S * c.getResources().getDisplayMetrics().density;
    }

    void setTap(Tap t) {
        tap = t;
    }

    void setChose(Chose c) {
        chose = c;
    }

    int selected() {
        return selected;
    }

    /** True when the device kinds are these (so nothing needs building again). */
    boolean builtFor(List<HomeSystem> systems) {
        if (systems.size() != kinds.size()) {
            return false;
        }
        for (int i = 0; i < kinds.size(); i++) {
            if (kinds.get(i) != systems.get(i).device()) {
                return false;
            }
        }
        return true;
    }

    /** Builds a device for each system; @selected is the one in the middle. */
    void build(List<HomeSystem> systems, int selected) {
        stop();
        removeAllViews();
        devices.clear();
        shots.clear();
        kinds.clear();
        this.selected = Math.max(0, Math.min(selected, systems.size() - 1));
        pos = this.selected;
        for (int i = 0; i < systems.size(); i++) {
            HomeSystem s = systems.get(i);
            View v;
            switch (s.device()) {
                case MAC:
                    v = new MacView(getContext());
                    break;
                case WATCH:
                    v = new DeviceView(getContext(), DeviceView.WATCH, s.tint());
                    break;
                case VISION:
                    v = new DeviceView(getContext(), DeviceView.VISION, s.tint());
                    break;
                case IPHONE_NOTCH:
                    v = new DeviceView(getContext(), DeviceView.NOTCH, s.tint());
                    break;
                case IPHONE_HOME:
                    v = new DeviceView(getContext(), DeviceView.HOME, s.tint());
                    break;
                case DUO:
                    v = new DeviceView(getContext(), DeviceView.DUO, s.tint());
                    break;
                default:
                    v = new DeviceView(getContext(), DeviceView.ISLAND, s.tint());
            }
            final int idx = i;
            v.setOnClickListener(x -> {
                if (tap != null) {
                    tap.tapped(idx);
                }
            });
            devices.add(v);
            shots.add((ShotDevice) v);
            ((ShotDevice) v).setLabel(ScreenLook.label(s.name()));
            ((ShotDevice) v).setTint(s.tint());
            kinds.add(s.device());
            addView(v, new LayoutParams(1, 1));
        }
        requestLayout();
        applyPos();
    }

    void setShot(int i, android.graphics.Bitmap b, boolean present, boolean awake) {
        if (i < shots.size()) {
            shots.get(i).show(b, present, awake);
        }
    }

    void setDescription(int i, String d) {
        if (i < devices.size()) {
            devices.get(i).setContentDescription(d);
        }
    }

    /** Moves to device @i. @animate false: at once (a first draw, a rebuilt page); the same one again does nothing. */
    void select(int i, boolean animate) {
        if (i < 0 || i >= devices.size()) {
            return;
        }
        if (i == selected && pos == i && move == null) {
            return;
        }
        selected = i;
        settleOn(i, animate);
    }

    private void stop() {
        if (move != null) {
            move.cancel();
            move = null;
        }
    }

    /** Lets the stage glide from where it is to the whole index @to. */
    private void settleOn(int to, boolean animate) {
        stop();
        if (!animate || getWidth() == 0) {
            pos = to;
            applyPos();
            return;
        }
        final float from = pos;
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        move = a;
        a.setDuration(MOVE_MS);
        // decelerating, with a small overshoot: things have weight and settle
        a.setInterpolator(new android.view.animation.OvershootInterpolator(0.8f));
        a.addUpdateListener(x -> {
            pos = from + (to - from) * (float) x.getAnimatedValue();
            applyPos();
        });
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator an) {
                if (move == a) {
                    move = null;
                    pos = to;
                    applyPos();
                }
            }
        });
        a.start();
    }

    private void applyPos() {
        float w = getWidth();
        for (int i = 0; i < devices.size(); i++) {
            View v = devices.get(i);
            StageGeometry.Pose p = StageGeometry.pose(i, pos, w);
            v.setVisibility(p.visible ? VISIBLE : INVISIBLE);
            v.setTranslationX(p.dx);
            v.setScaleX(p.scale);
            v.setScaleY(p.scale);
            v.setAlpha(Math.max(0f, Math.min(1f, p.alpha)));
        }
        invalidate();
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        float[] asp = new float[devices.size()];
        for (int i = 0; i < asp.length; i++) {
            asp[i] = kinds.get(i) == HomeSystem.Device.MAC ? MacView.ASPECT
                    : kinds.get(i) == HomeSystem.Device.WATCH ? 0.62f : kinds.get(i) == HomeSystem.Device.VISION ? DeviceView.VISION_ASPECT : kinds.get(i) == HomeSystem.Device.DUO ? DeviceView.DUO_ASPECT : StageGeometry.PHONE_ASPECT;
        }
        boxes = asp.length == 0 ? new StageGeometry.Box[0] : StageGeometry.boxes(asp, r - l, b - t);
        for (int i = 0; i < boxes.length; i++) {
            StageGeometry.Box bx = boxes[i];
            View v = devices.get(i);
            v.layout(Math.round(bx.x), Math.round(bx.y), Math.round(bx.x + bx.w), Math.round(bx.y + bx.h));
            v.setPivotX(bx.w / 2);
            v.setPivotY(bx.h / 2);
        }
        applyPos();
    }

    // -- the swipe

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (devices.size() > 1) {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                if (velocity != null) {
                    velocity.recycle();
                }
                velocity = VelocityTracker.obtain();
                downX = ev.getX();
                downY = ev.getY();
                dragging = false;
            }
            if (velocity != null) {
                velocity.addMovement(ev);
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    /** True once the finger has moved beyond the slop, further sideways than up or down: the gesture is the stage's. */
    private boolean horizontalStart(MotionEvent ev) {
        float dx = ev.getX() - downX, dy = ev.getY() - downY;
        return Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy);
    }

    private void beginDrag(MotionEvent ev) {
        dragging = true;
        stop();
        startPos = pos;
        anchorX = ev.getX();
        if (getParent() != null) {
            getParent().requestDisallowInterceptTouchEvent(true);     // the ScrollView leaves it to the swipe
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (devices.size() < 2) {
            return false;
        }
        if (ev.getActionMasked() == MotionEvent.ACTION_MOVE && !dragging && horizontalStart(ev)) {
            beginDrag(ev);
            return true;
        }
        return dragging && ev.getActionMasked() != MotionEvent.ACTION_UP && ev.getActionMasked() != MotionEvent.ACTION_CANCEL;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (devices.size() < 2) {
            return super.onTouchEvent(ev);
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                return true;                 // a touch beside the device: still ours, so the moves come
            case MotionEvent.ACTION_MOVE:
                if (!dragging && horizontalStart(ev)) {
                    beginDrag(ev);
                }
                if (dragging) {
                    pos = StageGeometry.dragPos(startPos, ev.getX() - anchorX, getWidth(), devices.size());
                    applyPos();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    float v = 0f;
                    if (velocity != null && ev.getActionMasked() == MotionEvent.ACTION_UP) {
                        velocity.computeCurrentVelocity(1000);
                        v = velocity.getXVelocity();
                    }
                    int to = StageGeometry.settle(startPos, pos, v, flingPx, devices.size());
                    dragging = false;
                    selected = to;
                    settleOn(to, true);
                    if (chose != null) {
                        chose.chose(to);
                    }
                }
                if (velocity != null) {
                    velocity.recycle();
                    velocity = null;
                }
                return true;
            default:
                return true;
        }
    }

    /** The soft glow behind each device, as strong as the device is in the middle. */
    @Override
    protected void dispatchDraw(Canvas c) {
        for (int i = 0; i < boxes.length; i++) {
            float f = StageGeometry.glow(i, pos);
            if (f <= 0.01f) {
                continue;
            }
            StageGeometry.Box bx = boxes[i];
            float cx = bx.x + bx.w / 2 + StageGeometry.pose(i, pos, getWidth()).dx, cy = bx.y + bx.h / 2;
            // it fades to nothing inside the view: a glow cut by the view's edge shows as a rectangle
            float want = Math.max(bx.w, bx.h) * 0.9f;
            float rx = StageGeometry.glowRadius(cx, getWidth(), want);      // limited by the sides
            float ry = StageGeometry.glowRadius(cy, getHeight(), want);      // limited by top and bottom
            glow.setShader(new RadialGradient(cx, cy, rx, new int[] {0x4a7c7bff, 0x1f35c2ff, 0x00000000}, new float[] {0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP));
            glow.setAlpha(Math.round(255 * Math.min(1f, f)));
            c.save();
            c.scale(1f, ry / rx, cx, cy);       // an ellipse when the stage is lower than it is wide
            c.drawCircle(cx, cy, rx, glow);
            c.restore();
        }
        super.dispatchDraw(c);
    }
}
