package com.asoft.ios;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * The home's stage (DESIGN.md "Home B"): one or two drawn devices, the selected one in front at full brightness with a soft glow
 * behind it, the other behind it smaller at about 55%. A tap on the one behind brings it forward with a short weighted move
 * (280 ms, decelerating, a slight overshoot); a tap on the one in front is the page's primary action. With one device it
 * stands centred and is always in front. The devices only draw; the page tells them their pictures (setShot).
 */
final class StageView extends FrameLayout {
    /** The page hears which device was tapped (its index). */
    interface Tap {
        void tapped(int index);
    }

    private static final long MOVE_MS = 280;

    private final List<View> devices = new ArrayList<>();
    private final List<ShotDevice> shots = new ArrayList<>();
    private final List<HomeSystem.Device> kinds = new ArrayList<>();
    private float[] front = new float[0];
    private int selected;
    private Tap tap;
    private ValueAnimator move;
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private StageGeometry.Box[] boxes = new StageGeometry.Box[0];

    StageView(Context c) {
        super(c);
        setClipChildren(false);
        setClipToPadding(false);
        setWillNotDraw(false);
    }

    void setTap(Tap t) {
        tap = t;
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

    /** Builds a device for each system; @selected is the one in front. */
    void build(List<HomeSystem> systems, int selected) {
        if (move != null) {
            move.cancel();
        }
        removeAllViews();
        devices.clear();
        shots.clear();
        kinds.clear();
        this.selected = Math.max(0, Math.min(selected, systems.size() - 1));
        front = new float[systems.size()];
        for (int i = 0; i < systems.size(); i++) {
            HomeSystem s = systems.get(i);
            View v;
            switch (s.device()) {
                case MAC:
                    v = new MacView(getContext());
                    break;
                case WATCH:
                    v = new DeviceView(getContext(), DeviceView.WATCH, null);
                    break;
                case IPHONE_HOME:
                    v = new DeviceView(getContext(), DeviceView.HOME, s.tint());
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
            kinds.add(s.device());
            front[i] = i == this.selected ? 1f : 0f;
            addView(v, new LayoutParams(1, 1));
        }
        if (this.selected < devices.size()) {
            devices.get(this.selected).bringToFront();
        }
        requestLayout();
        applyFront();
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

    /** Brings device @i forward. @animate false: at once (a first draw, a rebuilt page). */
    void select(int i, boolean animate) {
        if (i < 0 || i >= devices.size() || i == selected && !animate) {
            return;
        }
        selected = i;
        devices.get(i).bringToFront();
        float[] from = front.clone();
        float[] to = new float[front.length];
        for (int k = 0; k < to.length; k++) {
            to[k] = k == i ? 1f : 0f;
        }
        if (move != null) {
            move.cancel();
        }
        if (!animate) {
            front = to;
            applyFront();
            return;
        }
        move = ValueAnimator.ofFloat(0f, 1f);
        move.setDuration(MOVE_MS);
        // decelerating, with a small overshoot: things have weight and settle
        move.setInterpolator(new android.view.animation.OvershootInterpolator(0.8f));
        move.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            for (int k = 0; k < front.length; k++) {
                front[k] = from[k] + (to[k] - from[k]) * t;
            }
            applyFront();
        });
        move.start();
    }

    private void applyFront() {
        for (int i = 0; i < devices.size() && i < front.length; i++) {
            View v = devices.get(i);
            float f = front[i];
            float sc = StageGeometry.BACK_SCALE + (1f - StageGeometry.BACK_SCALE) * f;
            v.setScaleX(sc);
            v.setScaleY(sc);
            v.setAlpha(Math.max(0f, Math.min(1f, StageGeometry.BACK_ALPHA + (1f - StageGeometry.BACK_ALPHA) * f)));
        }
        invalidate();
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        float[] asp = new float[devices.size()];
        for (int i = 0; i < asp.length; i++) {
            asp[i] = kinds.get(i) == HomeSystem.Device.MAC ? MacView.ASPECT
                    : kinds.get(i) == HomeSystem.Device.WATCH ? 0.62f : StageGeometry.PHONE_ASPECT;
        }
        boxes = asp.length == 0 ? new StageGeometry.Box[0] : StageGeometry.boxes(asp, r - l, b - t);
        for (int i = 0; i < boxes.length; i++) {
            StageGeometry.Box bx = boxes[i];
            View v = devices.get(i);
            v.layout(Math.round(bx.x), Math.round(bx.y), Math.round(bx.x + bx.w), Math.round(bx.y + bx.h));
            v.setPivotX(bx.w / 2);
            v.setPivotY(boxes.length == 1 ? bx.h / 2 : kinds.get(i) == HomeSystem.Device.MAC ? bx.h * 0.2f : bx.h * 0.8f);
        }
    }

    /** The soft glow behind each device, as strong as the device is in front. */
    @Override
    protected void dispatchDraw(Canvas c) {
        for (int i = 0; i < boxes.length && i < front.length; i++) {
            float f = Math.max(0f, Math.min(1f, front[i]));
            if (f <= 0.01f) {
                continue;
            }
            StageGeometry.Box bx = boxes[i];
            float cx = bx.x + bx.w / 2, cy = bx.y + bx.h / 2;
            // it fades to nothing inside the view: a glow cut by the view's edge shows as a rectangle
            float want = Math.max(bx.w, bx.h) * 0.9f;
            float rx = StageGeometry.glowRadius(cx, getWidth(), want);      // limited by the sides
            float ry = StageGeometry.glowRadius(cy, getHeight(), want);      // limited by top and bottom
            glow.setShader(new RadialGradient(cx, cy, rx, new int[] {0x4a7c7bff, 0x1f35c2ff, 0x00000000}, new float[] {0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP));
            glow.setAlpha(Math.round(255 * f));
            c.save();
            c.scale(1f, ry / rx, cx, cy);       // an ellipse when the stage is lower than it is wide
            c.drawCircle(cx, cy, rx, glow);
            c.restore();
        }
        super.dispatchDraw(c);
    }
}
