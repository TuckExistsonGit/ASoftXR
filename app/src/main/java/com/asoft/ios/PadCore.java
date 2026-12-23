package com.asoft.ios;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Everything a controller does to visionOS, as one state: any number of devices in, one pointer, one pinch and one turned
 * view out. The guest has no pointer that hovers (its kernel takes a touch screen and a keyboard; notes/VISIONOS-CONTROLLERS),
 * so the pointer is the app's own drawing and the guest hears of it only as a finger: down when the pinch begins, moved while
 * it is held, up when it ends. No Android in here (PadCoreTest). UI thread only; times are nanoseconds of one clock.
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

    interface Out {
        /** The finger of the pinch: {@link #DOWN}, {@link #MOVE} or {@link #UP} at (@u, @v) of the picture. */
        void pinch(int action, double u, double v);

        void home();

        /** Straight ahead again (the head's recentre; the view's own turn is already 0). */
        void recentre();

        /** @notches of a wheel at (@u, @v): positive towards the top. */
        void scroll(double u, double v, int notches);

        /** The view's own turn is now this. */
        void look(double yaw, double pitch);

        /** Where the pointer is, and whether it is drawn. */
        void pointer(double u, double v, boolean shown);

        /** A VR remote's volume button. */
        void volume(boolean up, boolean press);
    }

    /** One device's controls as they are now. */
    private static final class Device {
        double lx, ly, rx, ry, hatX, hatY;
        boolean rightStick, tilt, aim, trigger;
        final Set<PadMap.Action> arrows = new HashSet<>();
        final PadAir air = new PadAir();
        /** A VR remote's last packet: its buttons, and where the finger was. */
        int buttons;
        boolean touching, remote;
        double padX, padY;
    }

    private static final int BY_TRIGGER = 1 << 16, BY_BUTTON = 2 << 16, BY_CLICK = 3 << 16;
    /** A VR remote's whole touchpad is so much of the picture's width. */
    static final double PAD_SPAN = 0.8;

    private final Out out;
    final PadPointer pointer = new PadPointer();
    final PadTurn turn = new PadTurn();
    private final Map<Integer, Device> devices = new HashMap<>();
    /** What holds the pinch: (device, key, trigger or button). The finger is down while anything does. */
    private final Set<Long> holds = new HashSet<>();
    private boolean walking, headOn = true, goggles, shown;
    private int airMode = AIR_HELD;
    private double scroll, fingerU, fingerV;
    private long last, active, homeAt = Long.MIN_VALUE / 2;
    private boolean moving;

    PadCore(Out out) {
        this.out = out;
    }

    // ---- what the screen says -------------------------------------------------------------------------------------

    void walking(boolean on) {
        walking = on;
        if (on && turn.reset()) {
            out.look(0, 0);
        }
    }

    void headTracking(boolean on) {
        if (headOn == on) {
            return;
        }
        headOn = on;
        if (on && turn.pitch != 0) {            // the sensor says how high the head looks
            turn.pitch = 0;
            out.look(turn.yaw, 0);
        }
    }

    void goggles(boolean on) {
        goggles = on;
        if (on && !moving && holds.isEmpty()) {
            toMiddle();
        }
    }

    void settings(int speed, boolean steps, int air) {
        pointer.speed(speed);
        turn.steps = steps;
        airMode = air;
    }

    /** The head's recentre was asked elsewhere (the bar, the goggles' first press): the turn goes with it. */
    void recentred() {
        if (turn.reset()) {
            out.look(0, 0);
        }
    }

    boolean shown() {
        return shown;
    }

    boolean pinching() {
        return !holds.isEmpty();
    }

    /** The screen was touched: in the flat picture the drawn pointer is in the way until a controller moves again. */
    void screenTouched() {
        if (shown && !goggles && holds.isEmpty()) {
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

    /** Whether this device has a second stick, known before it first moves: one without turns the view at the picture's edge. */
    void rightStick(int id, boolean has) {
        device(id).rightStick = has;
    }

    /** A controller's key. False: not the controller's (Android or the screen takes it). */
    boolean key(int id, int keyCode, boolean press, int repeat, long now) {
        PadMap.Action a = PadMap.action(keyCode);
        if (a == PadMap.Action.PASS) {
            return false;
        }
        Device d = device(id);
        if (a == PadMap.Action.SWALLOW || press && repeat > 0) {
            return true;
        }
        advance(now);
        switch (a) {
            case PINCH:
                hold(id, keyCode, press);
                break;
            case HOME:
                if (press) {
                    home(now);
                }
                break;
            case RECENTRE:
                if (press) {
                    recentre();
                }
                break;
            case TILT:
                d.tilt = press;
                break;
            case AIM:
                d.aim = press;
                break;
            default:
                if (press) {
                    d.arrows.add(a);
                    show();
                } else {
                    d.arrows.remove(a);
                }
                break;
        }
        active = now;
        moving = anyMoving();
        return true;
    }

    /** A joystick's axes: the sticks (x right, y down), the hat, the right trigger. */
    void axes(int id, double lx, double ly, double rx, double ry, boolean rightStick, double hatX, double hatY, double trigger, long now) {
        Device d = device(id);
        advance(now);
        d.lx = lx;
        d.ly = ly;
        d.rx = rx;
        d.ry = ry;
        d.rightStick = rightStick;
        d.hatX = hatX;
        d.hatY = hatY;
        boolean pulled = trigger > (d.trigger ? TRIGGER_OFF : TRIGGER_ON);
        if (pulled != d.trigger) {
            d.trigger = pulled;
            hold(id, BY_TRIGGER, pulled);
            active = now;
        }
        moving = anyMoving();
        if (moving) {
            show();
            active = now;
            advance(now);           // a stick pushed for steps turns at once
        }
    }

    /** A relative mouse or a touchpad moved by (@du, @dv) of the picture. */
    void motion(int id, double du, double dv, long now) {
        Device d = device(id);
        if (du == 0 && dv == 0) {
            return;
        }
        show();
        double over = pointer.move(du, dv);
        if (!d.rightStick && !walking && turn.push(over)) {
            out.look(turn.yaw, turn.pitch);
        }
        active = now;
        moved();
    }

    /** The mouse's own cursor is at (@u, @v) of the flat picture, and its click is a touch already: the pointer goes along. */
    void mouseAt(double u, double v) {
        pointer.at(u, v);
        if (shown && holds.isEmpty()) {
            shown = false;          // Android draws its own cursor there
            out.pointer(pointer.u, pointer.v, false);
        }
    }

    /** A captured mouse's or a VR remote's button that pinches. */
    void button(int id, boolean press, long now) {
        device(id);
        hold(id, BY_BUTTON, press);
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
        if (holds.isEmpty()) {
            pointer.middle();
            out.pointer(pointer.u, pointer.v, shown);
        }
        out.recentre();
    }

    /** A wheel's notches at the pointer. */
    void wheel(int notches) {
        if (notches != 0 && holds.isEmpty()) {
            out.scroll(pointer.u, pointer.v, notches);
        }
    }

    /** Whether this device's gyroscope is wanted now. A VR remote points with it unless the air pointer is off. */
    boolean air(int id) {
        Device d = devices.get(id);
        return airMode == AIR_ALWAYS || airMode == AIR_HELD && d != null && (d.aim || d.remote);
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
            hold(id, BY_TRIGGER, (p.buttons & VrPacket.TRIGGER) != 0);
        }
        if ((changed & VrPacket.CLICK) != 0) {
            hold(id, BY_CLICK, (p.buttons & VrPacket.CLICK) != 0);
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

    /** A stick is out or an arrow is held: {@link #tick} is wanted every frame. */
    boolean needsTick() {
        return moving;
    }

    void tick(long now) {
        advance(now);
        if (moving) {
            active = now;
        }
    }

    /** Back to the middle in the goggles when nothing happened for {@link #IDLE_NS}. True when it went. */
    boolean idle(long now) {
        if (!goggles || !shown || moving || !holds.isEmpty() || now - active < IDLE_NS) {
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
        for (Long h : new HashSet<>(holds)) {
            if ((int) (h >> 32) == id) {
                holds.remove(h);
            }
        }
        lifted();
        moving = anyMoving();
    }

    /** The screen is left, or another window has the input: every stick at rest, the finger up. */
    void releaseAll() {
        for (Device d : devices.values()) {
            volumeUp(d);
        }
        devices.clear();
        holds.clear();
        lifted();
        moving = false;
        scroll = 0;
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

    private boolean fingerDown;

    private void hold(int id, int what, boolean press) {
        long h = (long) id << 32 | what;
        if (press) {
            holds.add(h);
            if (!fingerDown) {
                show();
                fingerDown = true;
                fingerU = pointer.u;
                fingerV = pointer.v;
                out.pinch(DOWN, fingerU, fingerV);
            }
        } else if (holds.remove(h)) {
            lifted();
        }
    }

    private void lifted() {
        if (fingerDown && holds.isEmpty()) {
            fingerDown = false;
            out.pinch(UP, fingerU, fingerV);
        }
    }

    /** The pointer may have moved: the drawing and, while pinching, the finger follow. */
    private void moved() {
        out.pointer(pointer.u, pointer.v, shown);
        if (fingerDown && (fingerU != pointer.u || fingerV != pointer.v)) {
            fingerU = pointer.u;
            fingerV = pointer.v;
            out.pinch(MOVE, fingerU, fingerV);
        }
    }

    private void show() {
        if (!shown) {
            shown = true;
            out.pointer(pointer.u, pointer.v, true);
        }
    }

    private boolean anyMoving() {
        for (Device d : devices.values()) {
            if (Math.hypot(d.lx, d.ly) > PadPointer.DEAD || Math.hypot(d.rx, d.ry) > PadPointer.DEAD || d.hatX != 0 || d.hatY != 0
                    || !d.arrows.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** An arrow or the hat moves the pointer like a stick this far out. */
    private static final double ARROW = 0.75;

    /** Moves what the sticks say from the last time to @now. */
    private void advance(long now) {
        double dt = moving ? Math.max(0, (now - last) / 1e9) : 0;
        last = now;
        double x = 0, y = 0, rx = 0, ry = 0;
        boolean right = false, tilt = false;
        for (Device d : devices.values()) {
            // of several sticks, the one furthest out
            double ax = d.hatX + (d.arrows.contains(PadMap.Action.RIGHT) ? 1 : 0) - (d.arrows.contains(PadMap.Action.LEFT) ? 1 : 0);
            double ay = d.hatY + (d.arrows.contains(PadMap.Action.DOWN) ? 1 : 0) - (d.arrows.contains(PadMap.Action.UP) ? 1 : 0);
            ax = Math.max(-1, Math.min(1, ax)) * ARROW;
            ay = Math.max(-1, Math.min(1, ay)) * ARROW;
            double sx = d.lx, sy = d.ly;
            if (Math.hypot(ax, ay) > Math.hypot(sx, sy)) {
                sx = ax;
                sy = ay;
            }
            if (Math.hypot(sx, sy) > Math.hypot(x, y)) {
                x = sx;
                y = sy;
                right = d.rightStick;
            }
            if (Math.hypot(d.rx, d.ry) > Math.hypot(rx, ry)) {
                rx = d.rx;
                ry = d.ry;
            }
            tilt |= d.tilt;
        }
        boolean look = false;
        if (Math.hypot(x, y) > PadPointer.DEAD) {
            double over = pointer.stick(x, y, dt);
            if (!right && !walking) {
                look = turn.push(over);
            }
            if (dt > 0) {
                moved();
            }
        }
        // the right stick: one of its two ways at a time, so a turn does not scroll
        boolean across = Math.abs(rx) >= Math.abs(ry);
        if (!walking) {
            look |= turn.stick(across ? rx : 0, dt);
        }
        double s = across ? 0 : PadPointer.curve(Math.abs(ry));
        if (s > 0 && tilt && !headOn && !walking) {
            look |= turn.tilt(ry, dt);
            scroll = 0;
        } else if (s > 0 && holds.isEmpty()) {
            double way = -Math.signum(ry);
            if (scroll * way <= 0) {
                scroll = way * 0.999;       // the first notch comes with the push
            }
            scroll += way * s * SCROLL_PER_S * Math.min(dt, PadPointer.MAX_STEP_S);
            int n = (int) scroll;
            if (n != 0) {
                scroll -= n;
                show();
                out.scroll(pointer.u, pointer.v, n);
            }
        } else {
            scroll = 0;
        }
        if (look) {
            out.look(turn.yaw, turn.pitch);
        }
    }
}
