package com.asoft.ios;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Everything a controller does to visionOS, as one state: any number of devices in; one pointer, one pinch, one turned view and
 * one walked place out. What each button and stick does is its model's PadMapping.
 *
 * Two kinds of guest. One whose kernel takes a pointer device ({@link #guest}): the sticks move visionOS's own pointer, the
 * pinch is its button, the scroll its wheel, and the app draws nothing. One without: the pointer is the app's own drawing and
 * the guest hears of it only as a finger, down when the pinch begins, moved while it is held, up when it ends. No Android in
 * here (PadCoreTest). UI thread only; times are nanoseconds of one clock.
 */
final class PadCore {
    /** MotionEvent's ACTION_DOWN, ACTION_UP and ACTION_MOVE. */
    static final int DOWN = 0, UP = 1, MOVE = 2;
    static final int AIR_OFF = 0, AIR_HELD = 1, AIR_ALWAYS = 2;
    /** In the goggles the aim goes back to the middle so long after the last thing a controller did. */
    static final long IDLE_NS = 5_000_000_000L;
    /** A second Home within this is the same press (a remote that sends a key and a mouse button). */
    static final long HOME_AGAIN_NS = 250_000_000L;
    static final double TRIGGER_ON = 0.55, TRIGGER_OFF = 0.3, SCROLL_PER_S = 6;
    /** A scroll starts so much past the dead zone and ends inside it, so that a stick trembling at its edge starts none. */
    static final double SCROLL_START = 0.12;
    /** The precise pointer's share of the speed. */
    static final double PRECISE = 0.3;

    interface Out {
        /** The pinch: {@link #DOWN}, {@link #MOVE} or {@link #UP}; (@u, @v) of the picture where the app draws the pointer. */
        void pinch(int action, double u, double v);

        /** The guest's own pointer moved by (@du, @dv) of the picture. */
        void move(double du, double dv);

        void home();

        /** Straight ahead again (the head's recentre; the view's own turn and the walked place are already 0). */
        void recentre();

        /** Wheel notches, parts too, at (@u, @v): @across positive to the right, @up positive towards the top. */
        void scroll(double u, double v, double across, double up);

        /** The view's own turn is now this. */
        void look(double yaw, double pitch);

        /** The walked place is now this: metres right and back (-z ahead) of where one started. */
        void walk(double x, double z);

        /** The way ahead on the floor, {x, z}; null: the view's own turn says it. */
        default double[] ahead() {
            return null;
        }

        /** Where the pointer is, and whether it is drawn. */
        void pointer(double u, double v, boolean shown);

        /** A VR remote's volume button. */
        void volume(boolean up, boolean press);

        default void sideBar() {
        }

        default void goggles() {
        }
    }

    /** One device's controls as they are now. */
    private static final class Device {
        PadMapping map = PadMapping.defaults(true, PadMap.Z_RZ);
        final float[] axes = new float[PadMapping.AXES];
        final Set<Integer> arrows = new HashSet<>();
        boolean leftTrigger, rightTrigger, scrolling;
        final PadAir air = new PadAir();
        /** A VR remote's last packet: its buttons, and where the finger was. */
        int buttons;
        boolean touching, remote;
        double padX, padY;
    }

    /** What holds an action: (device, source). Sources: an input of the mapping, or one of these beside it. */
    private static final int BY_AXIS = 1 << 20, BY_BUTTON = 2 << 20, BY_CLICK = 3 << 20, BY_REMOTE = 4 << 20;
    /** A VR remote's whole touchpad is so much of the picture's width. */
    static final double PAD_SPAN = 0.8;

    private final Out out;
    final PadPointer pointer = new PadPointer();
    final PadTurn turn = new PadTurn();
    final PadWalk walk = new PadWalk();
    private final Map<Integer, Device> devices = new HashMap<>();
    private final Map<Long, PadMapping.Action> holds = new HashMap<>();
    private boolean walking, canWalk, goggles, shown, guest;
    private int airMode = AIR_HELD;
    private double fingerU, fingerV;
    private long last, active, homeAt = Long.MIN_VALUE / 2;
    private boolean moving, fingerDown;

    PadCore(Out out) {
        this.out = out;
    }

    // ---- what the screen says -------------------------------------------------------------------------------------

    /** ARCore's Walking: the head's place and heading are its own then, and the controller's walked way goes back to nothing. */
    void walking(boolean on) {
        if (walking == on) {
            return;
        }
        walking = on;
        if (on) {
            if (turn.reset()) {
                out.look(0, 0);
            }
            moving = anyMoving();
        } else if (walk.reset()) {
            out.walk(0, 0);
        }
    }

    /** The engine takes a head position (runtime.json, head_position): without it nothing walks. */
    void canWalk(boolean can) {
        canWalk = can;
    }

    /** The guest's kernel takes a pointer device (session/mouse), or no longer. */
    void guest(boolean on) {
        if (guest == on) {
            return;
        }
        releaseAll();
        guest = on;
        if (shown) {
            shown = false;
            out.pointer(pointer.u, pointer.v, false);
        }
    }

    boolean guest() {
        return guest;
    }

    void goggles(boolean on) {
        goggles = on;
        if (on && !moving && !fingerDown) {
            toMiddle();
        }
    }

    void settings(boolean steps, int air) {
        turn.steps = steps;
        airMode = air;
    }

    /** What this device's buttons and sticks do. */
    void mapping(int id, PadMapping m) {
        device(id).map = m;
    }

    /** The head's recentre was asked elsewhere (the bar, the goggles' first press): the turn and the place go with it. */
    void recentred() {
        if (turn.reset()) {
            out.look(0, 0);
        }
        if (walk.reset()) {
            out.walk(0, 0);
        }
    }

    boolean shown() {
        return shown;
    }

    boolean pinching() {
        return fingerDown;
    }

    /** With the guest's own pointer: a controller was at it a moment ago (the goggles' button then clicks it). */
    boolean aiming(long now) {
        return guest && active != 0 && now - active < IDLE_NS;
    }

    /** The screen was touched: in the flat picture the drawn pointer is in the way until a controller moves again. */
    void screenTouched() {
        if (shown && !goggles && !fingerDown) {
            shown = false;
            out.pointer(pointer.u, pointer.v, false);
        }
    }

    // ---- what the controllers do ----------------------------------------------------------------------------------

    private Device device(int id) {
        Device d = devices.get(id);
        if (d == null) {
            d = new Device();
            devices.put(id, d);
        }
        return d;
    }

    private static boolean arrow(int input) {
        return input >= PadMap.UP && input <= PadMap.RIGHT;
    }

    /** A controller's key. False: not the controller's (Android or the screen takes it). */
    boolean key(int id, int keyCode, int scanCode, boolean press, int repeat, long now) {
        if (keyCode == 0 && scanCode <= 0) {
            return false;
        }
        int input = keyCode == 0 ? PadMapping.SCAN + scanCode : keyCode;
        Device d = device(id);
        PadMapping.Action a = d.map.action(input);
        if (a == null && !arrow(input)) {
            // a gamepad button or an unnamed key left to Android would come back as a key of Android's own
            return keyCode == 0 || keyCode >= PadMap.BUTTON_A && keyCode <= PadMap.MODE
                    || keyCode >= PadMap.BUTTON_1 && keyCode <= PadMap.BUTTON_16;
        }
        if (press && repeat > 0) {
            return true;
        }
        advance(now);
        if (a != null) {
            hold(id, input, a, press, now);
        } else if (press) {
            d.arrows.add(input);
        } else {
            d.arrows.remove(input);
        }
        active = now;
        moving = anyMoving();
        if (moving) {
            advance(now);
        }
        return true;
    }

    /**
     * A controller's axes, by MotionEvent's numbers (sticks: x right, y down), and its two triggers, 0 to 1.
     */
    void axes(int id, float[] values, float leftTrigger, float rightTrigger, long now) {
        Device d = device(id);
        advance(now);
        System.arraycopy(values, 0, d.axes, 0, Math.min(values.length, d.axes.length));
        boolean left = leftTrigger > (d.leftTrigger ? TRIGGER_OFF : TRIGGER_ON);
        if (left != d.leftTrigger) {
            d.leftTrigger = left;
            trigger(id, d, PadMap.L2, left, now);
        }
        boolean right = rightTrigger > (d.rightTrigger ? TRIGGER_OFF : TRIGGER_ON);
        if (right != d.rightTrigger) {
            d.rightTrigger = right;
            trigger(id, d, PadMap.R2, right, now);
        }
        // the D-pad's hat, where its keys were given other work
        hat(id, d, PadMap.LEFT, d.axes[PadMapping.AXIS_HAT_X] < -0.5f, now);
        hat(id, d, PadMap.RIGHT, d.axes[PadMapping.AXIS_HAT_X] > 0.5f, now);
        hat(id, d, PadMap.UP, d.axes[PadMapping.AXIS_HAT_Y] < -0.5f, now);
        hat(id, d, PadMap.DOWN, d.axes[PadMapping.AXIS_HAT_Y] > 0.5f, now);
        moving = anyMoving();
        if (moving) {
            active = now;
            advance(now);           // a stick pushed for steps turns at once
        }
    }

    private void trigger(int id, Device d, int key, boolean pulled, long now) {
        PadMapping.Action a = d.map.action(key);
        if (a != null) {
            hold(id, BY_AXIS | key, a, pulled, now);
            active = now;
        }
    }

    private void hat(int id, Device d, int key, boolean out_, long now) {
        PadMapping.Action a = d.map.action(key);
        if (a != null && holds.containsKey(source(id, BY_AXIS | key)) != out_) {
            hold(id, BY_AXIS | key, a, out_, now);
        }
    }

    /** A relative mouse or a touchpad moved by (@du, @dv) of the picture. */
    void motion(int id, double du, double dv, long now) {
        Device d = device(id);
        if (du == 0 && dv == 0) {
            return;
        }
        active = now;
        by(d, du, dv);
    }

    private void by(Device d, double du, double dv) {
        show();
        double over = pointer.move(du, dv);
        if (guest) {
            out.move(du, dv);
        }
        if (d.map.stick(PadMapping.Work.LOOK).none() && !walking && turn.push(over)) {
            out.look(turn.yaw, turn.pitch);
        }
        moved();
    }

    /** The mouse's own cursor is at (@u, @v) of the flat picture, and its click is a touch already: the pointer goes along. */
    void mouseAt(double u, double v) {
        if (guest) {
            return;
        }
        pointer.at(u, v);
        if (shown && !fingerDown) {
            shown = false;          // Android draws its own cursor there
            out.pointer(pointer.u, pointer.v, false);
        }
    }

    /** A captured mouse's button that pinches, or the goggles' button at the guest's pointer. */
    void button(int id, boolean press, long now) {
        device(id);
        hold(id, BY_BUTTON, PadMapping.Action.PINCH, press, now);
        active = now;
    }

    void home(long now) {
        if (now - homeAt >= HOME_AGAIN_NS) {
            homeAt = now;
            out.home();
        }
    }

    void recentre() {
        if (turn.reset()) {
            out.look(0, 0);
        }
        if (walk.reset()) {
            out.walk(0, 0);
        }
        if (!fingerDown) {
            pointer.middle();
            out.pointer(pointer.u, pointer.v, shown);
        }
        out.recentre();
    }

    /** A wheel's notches at the pointer. */
    void wheel(int notches) {
        if (notches != 0 && !fingerDown) {
            out.scroll(pointer.u, pointer.v, 0, notches);
        }
    }

    /** Whether this device's gyroscope is wanted now. A VR remote points with it unless the air pointer is off. */
    boolean air(int id) {
        Device d = devices.get(id);
        return airMode == AIR_ALWAYS || airMode == AIR_HELD && d != null && (held(id, PadMapping.Action.AIM) || d.remote);
    }

    /** One packet of a Bluetooth LE VR remote, @dt seconds after the one before: its trigger or touchpad click pinches, Back is
     * Home, its Home button looks straight ahead, the finger on the touchpad moves the pointer, and so does turning it. */
    void remote(int id, VrPacket p, double dt, long now) {
        Device d = device(id);
        d.remote = true;
        int changed = p.buttons ^ d.buttons;
        d.buttons = p.buttons;
        if (changed != 0) {
            active = now;
        }
        if (p.touching && d.touching) {
            motion(id, (p.padX - d.padX) * PAD_SPAN, (p.padY - d.padY) * PAD_SPAN * pointer.aspect, now);
        }
        d.touching = p.touching;
        d.padX = p.padX;
        d.padY = p.padY;
        // the pointer first, then the buttons: a click lands where the packet says
        gyro(id, p.yawRate(p.gy), p.gx, dt, now);
        if ((changed & VrPacket.TRIGGER) != 0) {
            hold(id, BY_REMOTE, PadMapping.Action.PINCH, (p.buttons & VrPacket.TRIGGER) != 0, now);
        }
        if ((changed & VrPacket.CLICK) != 0) {
            hold(id, BY_CLICK, PadMapping.Action.PINCH, (p.buttons & VrPacket.CLICK) != 0, now);
        }
        if ((changed & p.buttons & VrPacket.BACK) != 0) {
            home(now);
        }
        if ((changed & p.buttons & VrPacket.HOME) != 0) {
            recentre();
        }
        if ((changed & VrPacket.VOLUME_UP) != 0) {
            out.volume(true, (p.buttons & VrPacket.VOLUME_UP) != 0);
        }
        if ((changed & VrPacket.VOLUME_DOWN) != 0) {
            out.volume(false, (p.buttons & VrPacket.VOLUME_DOWN) != 0);
        }
    }

    /** A gyroscope sample: @yaw about the vertical (left positive), @pitch (up positive), radians a second, over @dt seconds. */
    void gyro(int id, double yaw, double pitch, double dt, long now) {
        if (!air(id)) {
            return;
        }
        Device d = device(id);
        double[] r = d.air.sample(yaw, pitch, dt);
        if (r[0] == 0 && r[1] == 0) {
            return;
        }
        double k = 1.4 * Math.max(0, Math.min(dt, PadPointer.MAX_STEP_S)) / PadTurn.FOV;
        motion(id, -r[0] * k, -r[1] * k * pointer.aspect, now);
    }

    // ---- time -----------------------------------------------------------------------------------------------------

    /** A stick is out, one is still walking, or the walked way is going back: {@link #tick} is wanted every frame. */
    boolean needsTick() {
        return moving || walking && walk.away();
    }

    void tick(long now) {
        boolean stick = anyOut();
        advance(now);
        if (stick) {
            active = now;
        }
        moving = anyMoving();
    }

    /** Back to the middle in the goggles when nothing happened for {@link #IDLE_NS}. True when it went. */
    boolean idle(long now) {
        if (!goggles || !shown || moving || fingerDown || now - active < IDLE_NS) {
            return false;
        }
        toMiddle();
        return true;
    }

    private void toMiddle() {
        shown = false;
        pointer.middle();
        out.pointer(pointer.u, pointer.v, false);
    }

    // ---- the end of things ----------------------------------------------------------------------------------------

    /** A device was unplugged or went out of reach: what it held is let go. */
    void gone(int id) {
        Device d = devices.remove(id);
        if (d != null) {
            volumeUp(d);
        }
        for (Long h : new HashSet<>(holds.keySet())) {
            if ((int) (h >> 32) == id) {
                holds.remove(h);
            }
        }
        lifted();
        moving = anyMoving();
    }

    /** The screen is left, or another window has the input: every stick at rest, the finger up. The walked place stays. */
    void releaseAll() {
        for (Device d : devices.values()) {
            volumeUp(d);
        }
        devices.clear();
        holds.clear();
        lifted();
        moving = false;
    }

    private void volumeUp(Device d) {
        if ((d.buttons & VrPacket.VOLUME_UP) != 0) {
            out.volume(true, false);
        }
        if ((d.buttons & VrPacket.VOLUME_DOWN) != 0) {
            out.volume(false, false);
        }
    }

    // ---- inside ---------------------------------------------------------------------------------------------------

    private static long source(int id, int what) {
        return (long) id << 32 | what;
    }

    private boolean held(int id, PadMapping.Action a) {
        for (Map.Entry<Long, PadMapping.Action> h : holds.entrySet()) {
            if (h.getValue() == a && (int) (h.getKey() >> 32) == id) {
                return true;
            }
        }
        return false;
    }

    private boolean held(PadMapping.Action a) {
        return holds.containsValue(a);
    }

    /** A button or a trigger down or up. A trigger that is a key and an axis at once presses once. */
    private void hold(int id, int what, PadMapping.Action a, boolean press, long now) {
        long h = source(id, what);
        if (!press) {
            if (holds.remove(h) != null) {
                lifted();
            }
            return;
        }
        boolean already = held(id, a);
        holds.put(h, a);
        if (already) {
            return;
        }
        switch (a) {
            case PINCH:
                if (!fingerDown) {
                    show();
                    fingerDown = true;
                    fingerU = pointer.u;
                    fingerV = pointer.v;
                    out.pinch(DOWN, fingerU, fingerV);
                }
                break;
            case HOME:
                home(now);
                break;
            case RECENTRE:
                recentre();
                break;
            case SIDE_BAR:
                out.sideBar();
                break;
            case GOGGLES:
                out.goggles();
                break;
            default:
                break;          // the ones that are held: the frame asks for them
        }
    }

    private void lifted() {
        if (fingerDown && !held(PadMapping.Action.PINCH)) {
            fingerDown = false;
            out.pinch(UP, fingerU, fingerV);
        }
    }

    /** The pointer may have moved: the drawing and, while pinching, the finger follow. */
    private void moved() {
        if (guest) {
            return;
        }
        out.pointer(pointer.u, pointer.v, shown);
        if (fingerDown && (fingerU != pointer.u || fingerV != pointer.v)) {
            fingerU = pointer.u;
            fingerV = pointer.v;
            out.pinch(MOVE, fingerU, fingerV);
        }
    }

    private void show() {
        if (!shown && !guest) {
            shown = true;
            out.pointer(pointer.u, pointer.v, true);
        }
    }

    /** What a stick of this device says now, {right, down}: its axes, or for the D-pad its hat and keys. */
    private static double[] value(Device d, PadMapping.Work w) {
        PadMapping.Stick s = d.map.stick(w);
        if (s.none()) {
            return new double[2];
        }
        double x = d.axes[s.x], y = d.axes[s.y];
        if (s.dpad()) {
            // the D-pad's keys count as its hat does; a key that was given other work is not the D-pad's
            x += (d.arrows.contains(PadMap.RIGHT) ? 1 : 0) - (d.arrows.contains(PadMap.LEFT) ? 1 : 0);
            y += (d.arrows.contains(PadMap.DOWN) ? 1 : 0) - (d.arrows.contains(PadMap.UP) ? 1 : 0);
            if (d.map.action(x < 0 ? PadMap.LEFT : PadMap.RIGHT) != null) {
                x = 0;
            }
            if (d.map.action(y < 0 ? PadMap.UP : PadMap.DOWN) != null) {
                y = 0;
            }
            x = Math.max(-1, Math.min(1, x));
            y = Math.max(-1, Math.min(1, y));
        }
        return new double[] {d.map.inverted(w, false) ? -x : x, d.map.inverted(w, true) ? -y : y};
    }

    /** A D-pad moves the pointer like a stick this far out. */
    private static final double ARROW = 0.75;

    private boolean anyOut() {
        for (Device d : devices.values()) {
            for (PadMapping.Work w : PadMapping.Work.values()) {
                if (w == PadMapping.Work.WALK && (!canWalk || walking)) {
                    continue;
                }
                double[] v = value(d, w);
                if (Math.hypot(v[0], v[1]) > d.map.dead(d.map.stick(w))) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean anyMoving() {
        return anyOut() || walk.moving() || walking && walk.away();
    }

    /** The stick furthest out of a work, of all devices, and the device it is on: {right, down, how far past the dead zone}. */
    private Device strongest(PadMapping.Work w, double[] at) {
        Device of = null;
        at[0] = at[1] = 0;
        for (Device d : devices.values()) {
            double[] v = value(d, w);
            double m = Math.hypot(v[0], v[1]);
            if (m > d.map.dead(d.map.stick(w)) && m > Math.hypot(at[0], at[1])) {
                at[0] = v[0];
                at[1] = v[1];
                of = d;
            }
        }
        return of;
    }

    /** Moves what the sticks say from the last time to @now. */
    private void advance(long now) {
        double dt = moving ? Math.max(0, (now - last) / 1e9) : 0;
        last = now;
        double step = Math.min(dt, PadPointer.MAX_STEP_S);
        boolean scrollHeld = held(PadMapping.Action.SCROLL), precise = held(PadMapping.Action.PRECISE);

        double[] p = new double[2], l = new double[2], w = new double[2];
        Device pd = strongest(PadMapping.Work.POINTER, p), ld = strongest(PadMapping.Work.LOOK, l);
        strongest(PadMapping.Work.WALK, w);
        boolean lookStick = false;
        for (Device d : devices.values()) {
            lookStick |= !d.map.stick(PadMapping.Work.LOOK).none();
        }

        // what scrolls: the look stick while Scroll is held or ARCore walks; where there is none, the pointer's while held
        double[] s = new double[2];
        Device sd = null;
        PadMapping.Work scrolls = lookStick ? PadMapping.Work.LOOK : PadMapping.Work.POINTER;
        if (lookStick && (scrollHeld || walking)) {
            s = l;
            sd = ld;
            ld = null;
        } else if (!lookStick && scrollHeld) {
            s = p;
            sd = pd;
            pd = null;
        }

        if (pd != null) {
            if (pd.map.stick(PadMapping.Work.POINTER).dpad()) {
                p[0] *= ARROW;
                p[1] *= ARROW;
            }
            double m = Math.min(1, Math.hypot(p[0], p[1]));
            double way = pd.map.share(m, pd.map.dead(pd.map.stick(PadMapping.Work.POINTER))) * pd.map.speed * (precise ? PRECISE : 1) * step / m;
            if (way > 0) {
                by(pd, p[0] * way, p[1] * way * pointer.aspect);
            } else if (dt == 0) {
                show();
            }
        }

        if (ld != null && !walking) {
            double dead = ld.map.dead(ld.map.stick(PadMapping.Work.LOOK));
            turn.speed = ld.map.look;
            turn.dead = dead;
            turn.curve = ld.map.curve;
            boolean changed = turn.stick(Math.abs(l[0]) > dead ? l[0] : 0, dt);
            changed |= turn.tilt(Math.abs(l[1]) > dead ? l[1] : 0, dt);
            if (changed) {
                out.look(turn.yaw, turn.pitch);
            }
        } else if (ld == null && !walking) {
            turn.stick(0, dt);              // a step's push is over
        }

        scroll(sd, sd == null ? 0 : sd.map.dead(sd.map.stick(scrolls)), s, dt);

        if (walking) {
            if (walk.fade(dt)) {
                out.walk(walk.x, walk.z);
            }
        } else if (canWalk && dt > 0 && (Math.hypot(w[0], w[1]) > 0 || walk.moving())) {
            double[] f = out.ahead();
            if (f == null) {
                f = new double[] {-Math.sin(turn.yaw), -Math.cos(turn.yaw)};
            }
            // the D-pad walks at full speed; a stick by how far out it is
            double m = Math.hypot(w[0], w[1]);
            double k = m > 0 ? Math.min(1, walkShare(m) / m + (m >= 0.99 ? 1 : 0)) : 0;
            if (walk.step(w[0] * k, -w[1] * k, held(PadMapping.Action.FAST), f[0], f[1], step)) {
                out.walk(walk.x, walk.z);
            }
        }
    }

    /** A walking stick's share of the walking speed: its own curve, whatever the pointer's settings. */
    private static double walkShare(double m) {
        double t = Math.max(0, Math.min(1, (m - PadPointer.DEAD) / (1 - PadPointer.DEAD)));
        return 0.3 * t + 0.7 * t * t * t;
    }

    /** The scroll of the stick at @s, with its dead zone @dead: one of its two ways at a time, not while pinching. */
    private void scroll(Device d, double dead, double[] s, double dt) {
        for (Device o : devices.values()) {
            if (o != d) {
                o.scrolling = false;
            }
        }
        if (d == null) {
            return;
        }
        boolean across = Math.abs(s[0]) > Math.abs(s[1]);
        double v = across ? s[0] : s[1];
        if (fingerDown || Math.abs(v) <= dead + (d.scrolling ? 0 : SCROLL_START)) {
            d.scrolling = d.scrolling && !fingerDown && Math.abs(v) > dead;
            return;
        }
        d.scrolling = true;
        double n = d.map.share(Math.abs(v), dead) * d.map.scroll * SCROLL_PER_S * Math.min(dt, PadPointer.MAX_STEP_S);
        if (n > 0) {
            show();
            out.scroll(pointer.u, pointer.v, across ? Math.signum(v) * n : 0, across ? 0 : -Math.signum(v) * n);
        }
    }
}
