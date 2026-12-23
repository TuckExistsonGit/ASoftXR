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
 * A device with more than one version (HomeGroups: the iPhone) has them above each other: a swipe up or down on it changes the
 * version, the next one's edge shows dimly at the stage's bottom, and VersionRail beside it lists them.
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

    /** The page hears which version a finger on the numbers is beside, before it is left there. */
    interface Passing {
        void passing(int index);
    }

    private static final long MOVE_MS = 280;

    private final List<View> devices = new ArrayList<>();
    private final List<ShotDevice> shots = new ArrayList<>();
    private final List<HomeSystem.Device> kinds = new ArrayList<>();
    private HomeGroups groups = new HomeGroups(new ArrayList<>());
    /** The stage's position: the (fractional) index of the device (group) in the middle. */
    private float pos;
    /** Per device the (fractional) version in the middle. */
    private float[] at = new float[0];
    /** Per device how far apart its versions stand, px. */
    private float[] step = new float[0];
    /** Which systems are set up: one that is not is drawn faint already, so its edge above or below is not dimmed again. */
    private boolean[] there = new boolean[0];
    private final VersionRail rail;
    private int railOf = -1;
    private final Paint fade = new Paint();
    private int selected;
    private Tap tap;
    private Chose chose;
    private Passing passing;
    private ValueAnimator move;
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private StageGeometry.Box[] boxes = new StageGeometry.Box[0];
    private final int slop;
    private final float flingPx;
    private VelocityTracker velocity;
    private float downX, downY, anchor, startPos;
    private boolean dragging, upright;

    StageView(Context c) {
        super(c);
        setClipChildren(false);
        setClipToPadding(false);
        setWillNotDraw(false);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        flingPx = StageGeometry.FLING_DP_PER_S * c.getResources().getDisplayMetrics().density;
        rail = new VersionRail(c);
        rail.setPick(new VersionRail.Pick() {
            @Override
            public void picked(int k) {
                if (tap != null && railOf >= 0) {
                    int i = groups.system(railOf, k);
                    if (i != selected) {
                        tap.tapped(i);
                    }
                }
            }

            @Override
            public void over(int k) {
                if (railOf < 0 || groups.system(railOf, k) == selected) {
                    return;
                }
                // a glide the finger overtakes goes on from where it is (stop() would first jump to its end)
                ValueAnimator m = move;
                move = null;
                if (m != null) {
                    m.cancel();
                }
                selected = groups.system(railOf, k);
                settleOn(selected, true);
                if (passing != null) {
                    passing.passing(selected);
                }
            }

            @Override
            public void left() {
                // the page's words follow at the end, as with a swipe: they can change the stage's height, and with it the rail's place
                if (chose != null) {
                    chose.chose(selected);
                }
            }
        });
    }

    void setTap(Tap t) {
        tap = t;
    }

    void setPassing(Passing p) {
        passing = p;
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

    /** Builds a device for each system; @selected is the one in the middle, @starts the version each device begins with. */
    void build(List<HomeSystem> systems, int selected, int[] starts) {
        stop();
        removeAllViews();
        devices.clear();
        shots.clear();
        kinds.clear();
        this.selected = Math.max(0, Math.min(selected, systems.size() - 1));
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
        groups = new HomeGroups(kinds);
        there = new boolean[kinds.size()];
        at = new float[groups.size()];
        step = new float[groups.size()];
        for (int g = 0; g < at.length; g++) {
            at[g] = starts[g];
        }
        if (!systems.isEmpty()) {
            pos = groups.group(this.selected);
            at[(int) pos] = groups.rank(this.selected);
        }
        railOf = -1;
        for (int g = 0; g < groups.size(); g++) {
            if (groups.versions(g) > 1) {
                railOf = g;
                List<String> v = new ArrayList<>();
                for (int i : groups.of.get(g)) {
                    v.add(HomeGroups.version(systems.get(i).name()));
                }
                rail.build(v);
                rail.select(Math.round(at[g]));
                addView(rail, new LayoutParams(-2, -2));
            }
        }
        requestLayout();
        applyPos();
    }

    /** The version device @g shows (or showed last). */
    int version(int g) {
        return g == groups.group(selected) ? groups.rank(selected) : Math.round(at[g]);
    }

    void setShot(int i, android.graphics.Bitmap b, boolean present, boolean awake) {
        if (i < shots.size()) {
            shots.get(i).show(b, present, awake);
            if (there[i] != present) {
                there[i] = present;
                applyPos();
            }
        }
    }

    void setDescription(int i, String d) {
        if (i < devices.size()) {
            devices.get(i).setContentDescription(d);
        }
    }

    /** What the list of versions says of system @i: its name and state, and whether it runs. */
    void setState(int i, String d, boolean on) {
        if (i < devices.size() && groups.group(i) == railOf) {
            rail.say(groups.rank(i), d, on);
        }
    }

    /** Moves to device @i. @animate false: at once (a first draw, a rebuilt page); the same one again does nothing. */
    void select(int i, boolean animate) {
        if (i < 0 || i >= devices.size() || rail.sliding()) {
            return;                                 // a finger on the versions decides, and says so when it leaves
        }
        if (i == selected && pos == groups.group(i) && at[groups.group(i)] == groups.rank(i) && move == null) {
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

    /** Lets the stage glide from where it is to system @to: sideways to its device, up or down to its version. */
    private void settleOn(int to, boolean animate) {
        stop();
        final int g = groups.group(to), k = groups.rank(to);
        if (g == railOf) {
            rail.select(k);
        }
        if (!animate || getWidth() == 0) {
            pos = g;
            at[g] = k;
            applyPos();
            return;
        }
        final float from = pos, fromAt = at[g];
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        move = a;
        a.setDuration(MOVE_MS);
        // decelerating, with a small overshoot: things have weight and settle
        a.setInterpolator(new android.view.animation.OvershootInterpolator(0.8f));
        a.addUpdateListener(x -> {
            float f = (float) x.getAnimatedValue();
            pos = from + (g - from) * f;
            at[g] = fromAt + (k - fromAt) * f;
            applyPos();
        });
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator an) {
                if (move == a) {
                    move = null;
                    pos = g;
                    at[g] = k;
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
            int g = groups.group(i);
            StageGeometry.Pose p = StageGeometry.pose(g, pos, w), q = StageGeometry.versionPose(groups.rank(i), at[g], step[g]);
            v.setVisibility(p.visible && q.visible ? VISIBLE : INVISIBLE);
            v.setTranslationX(p.dx);
            v.setTranslationY(q.dx);
            v.setScaleX(p.scale * q.scale);
            v.setScaleY(p.scale * q.scale);
            v.setAlpha(Math.max(0f, Math.min(1f, p.alpha * (there[i] ? q.alpha : 1f))));
        }
        if (railOf >= 0) {
            float near = StageGeometry.glow(railOf, pos);
            rail.setAlpha(Math.max(0f, 2f * near - 1f));       // gone before the next device comes over it
            rail.setVisibility(near > 0.5f ? VISIBLE : INVISIBLE);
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
        boolean[] versions = new boolean[asp.length];
        for (int i = 0; i < asp.length; i++) {
            versions[i] = groups.versions(groups.group(i)) > 1;
        }
        boxes = asp.length == 0 ? new StageGeometry.Box[0] : StageGeometry.boxes(asp, versions, r - l, b - t);
        for (int i = 0; i < boxes.length; i++) {
            StageGeometry.Box bx = boxes[i];
            View v = devices.get(i);
            v.layout(Math.round(bx.x), Math.round(bx.y), Math.round(bx.x + bx.w), Math.round(bx.y + bx.h));
            v.setPivotX(bx.w / 2);
            v.setPivotY(bx.h / 2);
            int g = groups.group(i);
            step[g] = Math.max(groups.rank(i) == 0 ? 0 : step[g], StageGeometry.versionStep(bx.h, Ui.dp(getContext(), 10)));
        }
        if (railOf >= 0) {
            int rw = rail.getMeasuredWidth(), rh = rail.getMeasuredHeight(), top = (b - t - rh) / 2;
            rail.layout(r - l - rw, top, r - l, top + rh);
        }
        fade.setShader(new android.graphics.LinearGradient(0, 0, 0, edge() * 0.8f, Ui.BG, Ui.BG & 0xffffff, Shader.TileMode.CLAMP));
        applyPos();
    }

    /** The room above and below a device with versions, where its neighbours show and fade out. */
    private float edge() {
        return Math.max(1f, getHeight() * (1f - StageGeometry.TALL_VERSIONS) / 2f);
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
                if ((onVersions() || onRail()) && getParent() != null) {
                    // a page that scrolls would take every move up or down first; it gets back the ones that are not ours
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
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

    /** The finger went down on the list of versions. */
    private boolean onRail() {
        return railOf >= 0 && rail.getVisibility() == VISIBLE && downX >= rail.getLeft() && downX < rail.getRight()
                && downY >= rail.getTop() && downY < rail.getBottom();
    }

    /** The finger went down on the device in the middle and that device has more than one version. */
    private boolean onVersions() {
        if (devices.isEmpty() || groups.versions(groups.group(selected)) < 2) {
            return false;
        }
        StageGeometry.Box b = boxes.length > selected ? boxes[selected] : null;
        return b != null && (downX >= b.x && downX <= b.x + b.w || !pageScrolls(1) && !pageScrolls(-1));
    }

    private boolean pageScrolls(int direction) {
        for (android.view.ViewParent p = getParent(); p instanceof View; p = p.getParent()) {
            if (p instanceof android.widget.ScrollView) {
                return ((View) p).canScrollVertically(direction);
            }
        }
        return false;
    }

    /** True once the finger has moved beyond the slop, further up or down, towards a version there is (else the page may scroll). */
    private boolean versionStart(MotionEvent ev) {
        float dx = ev.getX() - downX, dy = ev.getY() - downY;
        if (Math.abs(dy) <= slop || Math.abs(dy) <= Math.abs(dx) || !onVersions()) {
            return false;
        }
        int g = groups.group(selected), k = groups.rank(selected);
        boolean end = dy < 0 ? k == groups.versions(g) - 1 : k == 0;
        if (end && pageScrolls(dy < 0 ? 1 : -1)) {
            getParent().requestDisallowInterceptTouchEvent(false);
            return false;
        }
        return true;
    }

    private boolean start(MotionEvent ev) {
        if (horizontalStart(ev)) {
            upright = false;
            return true;
        }
        if (!onRail() && versionStart(ev)) {
            upright = true;
            return true;
        }
        return false;
    }

    private void beginDrag(MotionEvent ev) {
        dragging = true;
        stop();
        int g = groups.group(selected);
        // a move the finger interrupts: the other direction is where it was going
        if (upright) {
            pos = g;
        } else {
            at[g] = groups.rank(selected);
        }
        startPos = upright ? at[g] : pos;
        // from where the slop ended, not from this event: on a busy phone the first move can already be half the swipe
        float down = upright ? downY : downX, now = upright ? ev.getY() : ev.getX();
        anchor = down + Math.signum(now - down) * slop;
        if (getParent() != null) {
            getParent().requestDisallowInterceptTouchEvent(true);     // the ScrollView leaves it to the swipe
        }
    }

    /** The stage is where the finger is. */
    private void follow(MotionEvent ev) {
        int g = groups.group(selected);
        if (upright) {
            at[g] = StageGeometry.dragPos(startPos, ev.getY() - anchor, step[g], groups.versions(g));
        } else {
            pos = StageGeometry.dragPos(startPos, ev.getX() - anchor, getWidth(), groups.size());
        }
        applyPos();
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (devices.size() < 2) {
            return false;
        }
        if (ev.getActionMasked() == MotionEvent.ACTION_MOVE && !dragging && start(ev)) {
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
                if (!dragging && start(ev)) {
                    beginDrag(ev);
                }
                if (dragging) {
                    follow(ev);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    float v = 0f;
                    if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                        follow(ev);         // the finger may have moved on since the last move
                    }
                    if (velocity != null && ev.getActionMasked() == MotionEvent.ACTION_UP) {
                        velocity.computeCurrentVelocity(1000);
                        v = upright ? velocity.getYVelocity() : velocity.getXVelocity();
                    }
                    int g = groups.group(selected), to;
                    if (upright) {
                        to = groups.system(g, StageGeometry.settle(startPos, at[g], v, flingPx, groups.versions(g)));
                    } else {
                        int side = StageGeometry.settle(startPos, pos, v, flingPx, groups.size());
                        to = groups.system(side, version(side));
                    }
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
            int g = groups.group(i);
            float f = StageGeometry.glow(g, pos) * StageGeometry.glow(groups.rank(i), at[g]);
            if (f <= 0.01f) {
                continue;
            }
            StageGeometry.Box bx = boxes[i];
            float cx = bx.x + bx.w / 2 + StageGeometry.pose(g, pos, getWidth()).dx;
            float cy = bx.y + bx.h / 2 + StageGeometry.versionPose(groups.rank(i), at[g], step[g]).dx;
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
        float near = railOf < 0 ? 0f : StageGeometry.glow(railOf, pos);
        if (near <= 0f) {
            super.dispatchDraw(c);
            return;
        }
        // the versions above and below end at the stage's edges, fading out
        float e = edge();
        c.save();
        c.clipRect(-getWidth(), 0, 2 * getWidth(), getHeight());
        super.dispatchDraw(c);
        fade.setAlpha(Math.round(255 * Math.min(1f, near)));
        c.drawRect(0, 0, getWidth(), e, fade);
        c.rotate(180, getWidth() / 2f, getHeight() / 2f);
        c.drawRect(0, 0, getWidth(), e, fade);
        c.restore();
    }
}
