package com.asoft.ios;

import android.app.Activity;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.input.InputManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Choreographer;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * visionOS's controllers on the screen: Android's events and sensors into PadCore, what comes out to the guest
 * (HostedScreenView), the head (HostedHeadSensor) and, for a kernel without a pointer device, the drawn pointer (HostedPadView). HostedScreenActivity makes one for
 * visionOS only and hands it the events first; nothing of it runs for another system. It runs a frame callback only while a
 * stick is out. UI thread only.
 */
final class HostedPad implements PadCore.Out, InputManager.InputDeviceListener, HostedVrRemote.Listener {
    private static final String TAG = "hosted";
    /** The id of the Bluetooth LE remote, which Android has no id for. */
    private static final int VR_ID = -2;
    /** The goggles' button as the guest's pointer's. */
    private static final int GLASS_ID = -3;
    private int triggersLogged;
    private long scrolled;
    /** A captured mouse: so many of its counts are the picture's width at the normal speed. */
    private static final double MOUSE_WIDTH = 1200;

    /** What the screen knows. */
    interface Host {
        /** Home, as the bar's: it also wakes a display that is off. */
        void home();

        void recentre();

        /** The guest is up and its display is on. */
        boolean guestAwake();

        /** The guest is up with its display off. */
        boolean guestAsleep();

        /** The view turned (PadTurn): to the sensor, or as a pose of its own where none runs. */
        void look(double yaw, double pitch);

        /** The walked place (PadWalk): the same way. */
        void walk(double x, double z);

        /** The engine takes a head position. */
        boolean canWalk();

        /** The way ahead on the floor as the head sensor says it, {x, z}; null without one. */
        double[] ahead();

        void sideBar();

        void goggles();
    }

    private final Activity activity;
    private final HostedScreenView screen;
    private final Host host;
    private final PadCore core = new PadCore(this);
    private final HostedPadView view;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final InputManager inputs;
    private final Map<Integer, Gyro> gyros = new HashMap<>();
    private HostedVrRemote remote;
    private float[] lens;
    private boolean active, goggles, captured, frameWanted, pinching, glassDown;
    private long vrAt;
    private float wheelRest;
    /** A captured touchpad's last place (absolute), per device. */
    private final Map<Integer, float[]> touchpads = new HashMap<>();
    /** The models' mappings as read for this showing of the screen (PadMapping.model). */
    private final Map<String, PadMapping> maps = new HashMap<>();

    private final Choreographer.FrameCallback frame = now -> frame();
    private final Runnable idle = new Runnable() {
        @Override
        public void run() {
            if (active && goggles && !core.idle(System.nanoTime()) && core.shown()) {
                ui.postDelayed(this, 500);
            }
        }
    };

    HostedPad(Activity activity, FrameLayout frameLayout, HostedScreenView screen, Host host) {
        this.activity = activity;
        this.screen = screen;
        this.host = host;
        inputs = activity.getSystemService(InputManager.class);
        view = new HostedPadView(activity);
        // right over the picture, under the cover, the boot screen and the bar
        frameLayout.addView(view, frameLayout.indexOfChild(screen) + 1,
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        view.setOnCapturedPointerListener((v, e) -> capturedMotion(e));
    }

    // ---- the screen's life ----------------------------------------------------------------------------------------

    /** The screen is shown in full (true), or left, or the small window: everything held is let go and nothing runs. */
    void setActive(boolean on) {
        if (on) {
            core.settings(HostedPrefs.padSteps(activity), HostedPrefs.padAir(activity));
            core.canWalk(host.canWalk());
            maps.clear();
            int w = screen.frameWidth(), h = screen.frameHeight();
            if (w > 0 && h > 0) {
                core.pointer.aspect = (double) w / h;
            }
        }
        if (on == active) {
            if (on) {
                sensors();
            }
            return;
        }
        active = on;
        if (on) {
            inputs.registerInputDeviceListener(this, ui);
            remote = HostedVrRemote.open(activity, this);
            sensors();
            capture();
            run();
        } else {
            inputs.unregisterInputDeviceListener(this);
            core.releaseAll();
            screen.hoverAt(0.5, 0.5, false);
            if (remote != null) {
                remote.close();
                remote = null;
            }
            sensors();
            capture();
            Choreographer.getInstance().removeFrameCallback(frame);
            frameWanted = false;
            ui.removeCallbacks(idle);
        }
    }

    /** Another window has the input: a key or a stick let go there is never seen here. */
    void focus(boolean has) {
        if (!has) {
            core.releaseAll();
            sensors();
        } else {
            maps.clear();           // the sensitivity page, over this screen, may have changed them
            capture();
        }
    }

    void walking(boolean on) {
        core.walking(on);
        run();          // the walked way goes back over some frames
    }

    double yaw() {
        return core.turn.yaw;
    }

    double pitch() {
        return core.turn.pitch;
    }

    void recentred() {
        core.recentred();
    }

    double walkX() {
        return core.walk.x;
    }

    double walkZ() {
        return core.walk.z;
    }

    /**
     * The goggles' button with visionOS's own pointer: its click while a controller was at the pointer, else (false) a tap
     * in the middle as ever.
     */
    boolean guestClick(boolean down) {
        long now = System.nanoTime();
        if (down) {
            core.guest(screen.guestDriven());
            if (!core.aiming(now)) {
                return false;
            }
        } else if (!glassDown) {
            return false;
        }
        glassDown = down;
        core.button(GLASS_ID, down, now);
        return true;
    }

    void goggles(boolean on) {
        goggles = on;
        core.goggles(on);
        if (!on) {
            lens = null;
        }
        capture();
        draw();
    }

    void lens(float[] params) {
        lens = params;
        draw();
    }

    /** Where the goggles' button clicks: at the drawn pointer while a controller has it out, else null (the middle, as ever). */
    double[] aim() {
        return core.shown() ? new double[] {core.pointer.u, core.pointer.v} : null;
    }

    /** The goggles' button is down: no controller's finger beside it (the other way round is HostedScreenView.pad's). */
    boolean pinching() {
        return core.pinching();
    }

    // ---- which devices ---------------------------------------------------------------------------------------------

    static PadMap.Kind kindOf(InputDevice d) {
        if (d == null) {
            return PadMap.Kind.NONE;
        }
        boolean[] has = d.hasKeys(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_BUTTON_1);
        boolean key = has[0] || has[1] || has[2] || has[3];
        if (!key && (d.getSources() & InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD
                && d.getKeyboardType() != InputDevice.KEYBOARD_TYPE_ALPHABETIC) {
            key = d.hasKeys(KeyEvent.KEYCODE_ENTER)[0];
        }
        boolean stick = d.getMotionRange(MotionEvent.AXIS_X, InputDevice.SOURCE_JOYSTICK) != null
                && d.getMotionRange(MotionEvent.AXIS_Y, InputDevice.SOURCE_JOYSTICK) != null;
        return PadMap.kind(d.getSources(), d.getKeyboardType(), d.isVirtual(), d.isExternal(), key, stick);
    }

    /** The first controller attached, by its name, else the paired VR remote; null: none. */
    static String connected(Context c) {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (kindOf(d) == PadMap.Kind.CONTROLLER) {
                return d.getName();
            }
        }
        return HostedPrefs.vrRemote(c) != null ? HostedPrefs.vrRemoteName(c) : null;
    }

    /** A keyboard is attached: an alphabetic one that is no controller. */
    static boolean keyboardAttached() {
        for (int id : InputDevice.getDeviceIds()) {
            if (kindOf(InputDevice.getDevice(id)) == PadMap.Kind.KEYBOARD) {
                return true;
            }
        }
        return false;
    }

    private static boolean mouseAttached() {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d != null && !d.isVirtual() && (d.supportsSource(InputDevice.SOURCE_MOUSE) || d.supportsSource(InputDevice.SOURCE_TOUCHPAD))) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void onInputDeviceAdded(int id) {
        sensors();
        capture();
    }

    @Override
    public void onInputDeviceRemoved(int id) {
        core.gone(id);
        screen.releaseKeys();           // a keyboard unplugged with a key down
        touchpads.remove(id);
        sensors();
        capture();
        run();
    }

    @Override
    public void onInputDeviceChanged(int id) {
        core.gone(id);
        sensors();
        run();
    }

    // ---- events ----------------------------------------------------------------------------------------------------

    /** A key before anyone else has it: true when it was a controller's. */
    boolean key(KeyEvent e) {
        int action = e.getAction(), code = e.getKeyCode();
        if (!active || action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) {
            return false;
        }
        InputDevice d = e.getDevice();
        PadMap.Kind kind = kindOf(d);
        // of a keyboard or a mouse only Back and a remote's centre key are ours: the rest are letters (or Android's)
        if (kind != PadMap.Kind.CONTROLLER && !(d != null && !d.isVirtual() && d.isExternal()
                && (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_DPAD_CENTER))) {
            return false;
        }
        core.guest(screen.guestDriven());
        if (kind == PadMap.Kind.CONTROLLER) {
            core.mapping(e.getDeviceId(), mapping(d));
        }
        boolean taken = core.key(e.getDeviceId(), code, e.getScanCode(), action == KeyEvent.ACTION_DOWN, e.getRepeatCount(), System.nanoTime());
        if (taken) {
            if (e.getRepeatCount() == 0) {
                Log.i(TAG, "pad: key " + code + " scan " + e.getScanCode() + (action == KeyEvent.ACTION_DOWN ? " down" : " up")
                        + ", device " + e.getDeviceId());
            }
            used();
            sensors();
            run();
        }
        return taken;
    }

    /** A generic motion event (a joystick, a mouse's hover, wheel and buttons): true when it is taken. */
    boolean motion(MotionEvent e) {
        if (!active) {
            return false;
        }
        if (e.isFromSource(InputDevice.SOURCE_JOYSTICK) && e.getActionMasked() == MotionEvent.ACTION_MOVE) {
            InputDevice d = e.getDevice();
            if (kindOf(d) != PadMap.Kind.CONTROLLER) {
                return false;
            }
            joystick(e, d);
            return true;
        }
        if (e.isFromSource(InputDevice.SOURCE_MOUSE)) {
            if (goggles) {
                // not captured (yet): the relative motion Android gives beside its cursor's place
                mouse(e, e.getAxisValue(MotionEvent.AXIS_RELATIVE_X), e.getAxisValue(MotionEvent.AXIS_RELATIVE_Y));
                return true;
            }
            follow(e);
            if (e.getActionMasked() == MotionEvent.ACTION_BUTTON_PRESS && e.getActionButton() == MotionEvent.BUTTON_SECONDARY) {
                core.home(System.nanoTime());
                return true;
            }
        }
        return false;
    }

    /** A touch event: a mouse's in the goggles is the mouse's, not the goggles' button. True when it is taken. */
    boolean touched(MotionEvent e) {
        if (!active) {
            return false;
        }
        if (e.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE) {
            if (goggles) {
                mouse(e, e.getAxisValue(MotionEvent.AXIS_RELATIVE_X), e.getAxisValue(MotionEvent.AXIS_RELATIVE_Y));
                return true;
            }
            follow(e);
        } else if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            core.screenTouched();
        }
        return false;
    }

    /** The flat picture's mouse: Android draws its cursor and a click is a touch; the controller's pointer goes along. */
    private void follow(MotionEvent e) {
        int[] at = screen.pictureRect();
        if (at[2] > 0 && at[3] > 0) {
            double u = (e.getX() - at[0]) / at[2], v = (e.getY() - at[1]) / at[3];
            core.mouseAt(u, v);
            if (e.getActionMasked() == MotionEvent.ACTION_HOVER_MOVE && u >= 0 && u <= 1 && v >= 0 && v <= 1 && host.guestAwake()) {
                screen.hoverAt(u, v, true);
            }
        }
    }

    private boolean capturedMotion(MotionEvent e) {
        if (!active) {
            return false;
        }
        if (e.isFromSource(InputDevice.SOURCE_TOUCHPAD)) {
            InputDevice.MotionRange x = e.getDevice() == null ? null : e.getDevice().getMotionRange(MotionEvent.AXIS_X);
            float[] last = touchpads.get(e.getDeviceId());
            float dx = 0, dy = 0;
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_MOVE && last != null && x != null && x.getRange() > 0) {
                dx = (float) ((e.getX() - last[0]) / x.getRange() * MOUSE_WIDTH);
                dy = (float) ((e.getY() - last[1]) / x.getRange() * MOUSE_WIDTH);
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                touchpads.remove(e.getDeviceId());
            } else {
                touchpads.put(e.getDeviceId(), new float[] {e.getX(), e.getY()});
            }
            mouse(e, dx, dy);
        } else {
            float dx = e.getX(), dy = e.getY();
            for (int h = 0; h < e.getHistorySize(); h++) {
                dx += e.getHistoricalX(h);
                dy += e.getHistoricalY(h);
            }
            boolean moved = e.getActionMasked() == MotionEvent.ACTION_MOVE || e.getActionMasked() == MotionEvent.ACTION_HOVER_MOVE;
            mouse(e, moved ? dx : 0, moved ? dy : 0);
        }
        return true;
    }

    /** A mouse in the goggles: moved by (@dx, @dy) counts; its left button pinches, its right is Home, its wheel scrolls. */
    private void mouse(MotionEvent e, float dx, float dy) {
        long now = System.nanoTime();
        core.guest(screen.guestDriven());
        double k = PadPointer.SPEEDS[HostedPrefs.padSpeed(activity)] / PadPointer.SPEEDS[1] / MOUSE_WIDTH;
        core.motion(e.getDeviceId(), dx * k, dy * k * core.pointer.aspect, now);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_BUTTON_PRESS:
            case MotionEvent.ACTION_BUTTON_RELEASE: {
                boolean press = e.getActionMasked() == MotionEvent.ACTION_BUTTON_PRESS;
                if (e.getActionButton() == MotionEvent.BUTTON_PRIMARY) {
                    core.button(e.getDeviceId(), press, now);
                } else if (press && e.getActionButton() == MotionEvent.BUTTON_SECONDARY) {
                    core.home(now);
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                // a release that came as a touch's end only
                core.button(e.getDeviceId(), false, now);
                break;
            case MotionEvent.ACTION_SCROLL: {
                wheelRest += e.getAxisValue(MotionEvent.AXIS_VSCROLL);
                int n = (int) wheelRest;
                wheelRest -= n;
                core.wheel(n);
                break;
            }
            default:
                break;
        }
        run();
    }

    private void joystick(MotionEvent e, InputDevice d) {
        float[] values = new float[PadMapping.AXES];
        axes(e, d, values);
        float[] triggers = triggers(e, d);
        int pulled = (triggers[0] > PadCore.TRIGGER_ON ? 1 : 0) | (triggers[1] > PadCore.TRIGGER_ON ? 2 : 0);
        if (pulled != triggersLogged) {
            triggersLogged = pulled;
            Log.i(TAG, "pad: trigger axes " + triggers[0] + " " + triggers[1] + ", device " + e.getDeviceId());
        }
        core.guest(screen.guestDriven());
        core.mapping(e.getDeviceId(), mapping(d));
        core.axes(e.getDeviceId(), values, triggers[0], triggers[1], System.nanoTime());
        if (core.needsTick() || triggers[0] > 0.5f || triggers[1] > 0.5f) {
            used();
        }
        run();
    }

    /** The axes a stick may be on, by MotionEvent's numbers. */
    static void axes(MotionEvent e, InputDevice d, float[] into) {
        int right = rightStick(d);
        for (int a : new int[] {MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ, MotionEvent.AXIS_RX,
                MotionEvent.AXIS_RY, MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y}) {
            into[a] = e.getAxisValue(a);
        }
        // an axis from 0 up is a trigger, not half a stick
        if (right == PadMap.RX_RY) {
            if (min(d, MotionEvent.AXIS_Z) >= 0) {
                into[MotionEvent.AXIS_Z] = 0;
            }
            if (min(d, MotionEvent.AXIS_RZ) >= 0) {
                into[MotionEvent.AXIS_RZ] = 0;
            }
        }
    }

    /** {left, right}, 0 to 1. */
    static float[] triggers(MotionEvent e, InputDevice d) {
        boolean zAreTriggers = rightStick(d) == PadMap.RX_RY;
        float z = zAreTriggers && min(d, MotionEvent.AXIS_Z) >= 0 ? e.getAxisValue(MotionEvent.AXIS_Z) : 0;
        float rz = zAreTriggers && min(d, MotionEvent.AXIS_RZ) >= 0 ? e.getAxisValue(MotionEvent.AXIS_RZ) : 0;
        return new float[] {PadMap.trigger(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE), z),
                PadMap.trigger(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS), rz)};
    }

    static int rightStick(InputDevice d) {
        return PadMap.rightStick(min(d, MotionEvent.AXIS_Z), min(d, MotionEvent.AXIS_RZ), min(d, MotionEvent.AXIS_RX),
                min(d, MotionEvent.AXIS_RY));
    }

    private static float min(InputDevice d, int axis) {
        InputDevice.MotionRange r = d.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK);
        return r == null ? Float.NaN : r.getMin();
    }

    // ---- what a model's buttons do ----------------------------------------------------------------------------------

    static String model(InputDevice d) {
        return PadMapping.model(d.getVendorId(), d.getProductId(), d.getName());
    }

    /** The defaults for what this controller has. */
    static PadMapping defaults(Context c, InputDevice d) {
        boolean left = d.getMotionRange(MotionEvent.AXIS_X, InputDevice.SOURCE_JOYSTICK) != null
                && d.getMotionRange(MotionEvent.AXIS_Y, InputDevice.SOURCE_JOYSTICK) != null;
        PadMapping m = PadMapping.defaults(left, rightStick(d));
        m.speed = PadPointer.SPEEDS[HostedPrefs.padSpeed(c)];
        return m;
    }

    /** The user's mapping of this model, else the defaults. */
    static PadMapping load(Context c, InputDevice d) {
        PadMapping m = PadMapping.read(HostedPrefs.padMap(c, model(d)));
        return m != null ? m : defaults(c, d);
    }

    private PadMapping mapping(InputDevice d) {
        String model = model(d);
        PadMapping m = maps.get(model);
        if (m == null) {
            m = load(activity, d);
            maps.put(model, m);
        }
        return m;
    }

    /** The first controller attached, or null. */
    static InputDevice first() {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (kindOf(d) == PadMap.Kind.CONTROLLER) {
                return d;
            }
        }
        return null;
    }

    static PadMapping.Has has(InputDevice d) {
        return input -> d == null || d.hasKeys(input)[0];
    }

    private String hint() {
        InputDevice d = first();
        PadMapping m = d == null ? PadMapping.defaults(true, PadMap.Z_RZ) : mapping(d);
        return m.hint(has(d), host.canWalk());
    }

    /** A frame of the display while a stick is out or one is still walking. */
    private void frame() {
        frameWanted = false;
        if (active) {
            core.guest(screen.guestDriven());
            core.tick(System.nanoTime());
            run();
        }
    }

    // ---- after an event -------------------------------------------------------------------------------------------

    private void run() {
        if (active && core.needsTick() && !frameWanted) {
            frameWanted = true;
            Choreographer.getInstance().postFrameCallback(frame);
        }
        if (active && goggles && core.shown()) {
            ui.removeCallbacks(idle);
            ui.postDelayed(idle, PadCore.IDLE_NS / 1_000_000);
        }
    }

    /** The first time a controller does something: its buttons, once. */
    private void used() {
        if (HostedPrefs.padHintFirstTime(activity)) {
            Toast.makeText(activity, hint(), Toast.LENGTH_LONG).show();
        }
    }

    // ---- the gyroscopes of controllers (Android 12 and later) -------------------------------------------------------

    private final class Gyro implements SensorEventListener {
        final int id;
        final SensorManager manager;
        private long last;

        Gyro(int id, SensorManager manager) {
            this.id = id;
            this.manager = manager;
        }

        @Override
        public void onSensorChanged(SensorEvent e) {
            double dt = last == 0 ? 0 : (e.timestamp - last) / 1e9;
            last = e.timestamp;
            // Android's axes of a controller: x to the right (its turn is the pitch), y up (the yaw)
            core.gyro(id, e.values[1], e.values[0], dt, System.nanoTime());
            run();
        }

        @Override
        public void onAccuracyChanged(Sensor s, int accuracy) {
        }
    }

    /** Listens to the gyroscopes that are wanted now, and no others. */
    private void sensors() {
        if (Build.VERSION.SDK_INT < 31) {
            return;
        }
        List<Integer> wanted = new ArrayList<>();
        if (active) {
            for (int id : InputDevice.getDeviceIds()) {
                if (core.air(id) && kindOf(InputDevice.getDevice(id)) == PadMap.Kind.CONTROLLER) {
                    wanted.add(id);
                }
            }
        }
        for (Integer id : new ArrayList<>(gyros.keySet())) {
            if (!wanted.contains(id)) {
                Gyro g = gyros.remove(id);
                g.manager.unregisterListener(g);
            }
        }
        for (Integer id : wanted) {
            if (gyros.containsKey(id)) {
                continue;
            }
            InputDevice d = InputDevice.getDevice(id);
            SensorManager m = d == null ? null : d.getSensorManager();
            Sensor s = m == null ? null : m.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
            if (s != null) {
                Gyro g = new Gyro(id, m);
                if (m.registerListener(g, s, SensorManager.SENSOR_DELAY_GAME, ui)) {
                    gyros.put(id, g);
                    Log.i(TAG, "pad: gyroscope of " + d.getName() + " on");
                }
            }
        }
    }

    // ---- a captured mouse ------------------------------------------------------------------------------------------

    /** In the goggles Android's cursor would sit at one place of the panel, seen by one eye: the mouse is captured there. */
    private void capture() {
        boolean want = active && goggles && mouseAttached();
        if (want) {
            view.setFocusable(true);
            view.setFocusableInTouchMode(true);
            view.requestFocus();
            view.requestPointerCapture();
            captured = true;
        } else if (captured) {
            captured = false;
            view.releasePointerCapture();
            view.setFocusableInTouchMode(false);
            view.setFocusable(false);
        }
    }

    // ---- what PadCore says -----------------------------------------------------------------------------------------

    @Override
    public void pinch(int action, double u, double v) {
        if (action == PadCore.DOWN && host.guestAsleep()) {
            host.home();
        }
        if (core.guest()) {
            screen.guestButton(action != PadCore.UP && host.guestAwake());
        } else if (action != PadCore.DOWN || host.guestAwake()) {
            screen.pad(action, u, v);
        }
        pinching = action != PadCore.UP;
        draw();
    }

    @Override
    public void home() {
        host.home();
    }

    @Override
    public void move(double du, double dv) {
        if (host.guestAwake()) {
            screen.guestMove(du, dv);
        }
    }

    @Override
    public void walk(double x, double z) {
        host.walk(x, z);
    }

    @Override
    public double[] ahead() {
        return host.ahead();
    }

    @Override
    public void sideBar() {
        host.sideBar();
    }

    @Override
    public void goggles() {
        host.goggles();
    }

    @Override
    public void recentre() {
        host.recentre();
    }

    @Override
    public void scroll(double u, double v, double across, double up) {
        if (!host.guestAwake()) {
            return;
        }
        long now = System.nanoTime();
        if (now - scrolled > 1_000_000_000L) {
            Log.i(TAG, "pad: scroll by " + (core.guest() ? "wheel" : "finger") + " at " + u + " " + v + ", across " + across + " up " + up);
        }
        scrolled = now;
        if (core.guest()) {
            screen.guestScroll(across, up);
        } else {
            screen.scrollAt(u, v, across, up);
        }
    }

    @Override
    public void look(double yaw, double pitch) {
        host.look(yaw, pitch);
    }

    @Override
    public void pointer(double u, double v, boolean shown) {
        view.show(u, v, shown, pinching, screen.pictureRect(), goggles ? lens : null);
        screen.hoverAt(u, v, shown && !core.guest() && host.guestAwake());
    }

    private void draw() {
        view.show(core.pointer.u, core.pointer.v, core.shown(), pinching, screen.pictureRect(), goggles ? lens : null);
    }

    @Override
    public void volume(boolean up, boolean press) {
        screen.sendKey(up ? HostedInputLink.KEY_VOLUMEUP : HostedInputLink.KEY_VOLUMEDOWN, press);
    }

    // ---- the Bluetooth LE remote -----------------------------------------------------------------------------------

    @Override
    public void vrPacket(VrPacket p) {
        if (!active) {
            return;
        }
        long now = System.nanoTime();
        core.guest(screen.guestDriven());
        double dt = vrAt == 0 ? 0 : Math.min(0.1, (now - vrAt) / 1e9);
        vrAt = now;
        core.remote(VR_ID, p, dt, now);
        if (p.buttons != 0 || p.touching) {
            used();
        }
        run();
    }

    @Override
    public void vrGone() {
        core.gone(VR_ID);
        run();
    }
}
