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
 * (HostedScreenView), the head (HostedHeadSensor) and the drawn pointer (HostedPadView). HostedScreenActivity makes one for
 * visionOS only and hands it the events first; nothing of it runs for another system. It runs a frame callback only while a
 * stick is out. UI thread only.
 */
final class HostedPad implements PadCore.Out, InputManager.InputDeviceListener, HostedVrRemote.Listener {
    private static final String TAG = "hosted";
    /** The id of the Bluetooth LE remote, which Android has no id for. */
    private static final int VR_ID = -2;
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
    private boolean active, goggles, captured, frameWanted, pinching;
    private long vrAt;
    private float wheelRest;
    /** A captured touchpad's last place (absolute), per device. */
    private final Map<Integer, float[]> touchpads = new HashMap<>();

    private final Choreographer.FrameCallback frame = now -> {
        frameWanted = false;
        if (active) {
            core.tick(System.nanoTime());
            run();
        }
    };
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
            core.settings(HostedPrefs.padSpeed(activity), HostedPrefs.padSteps(activity), HostedPrefs.padAir(activity));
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
        } else {
            inputs.unregisterInputDeviceListener(this);
            core.releaseAll();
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
            capture();
        }
    }

    void walking(boolean on) {
        core.walking(on);
    }

    void headTracking(boolean on) {
        core.headTracking(on);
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

    /** Where the goggles' button clicks: at the pointer while a controller has it out, else null (the middle, as ever). */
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
        if (kind == PadMap.Kind.CONTROLLER) {
            core.rightStick(e.getDeviceId(), rightStick(d) != PadMap.NO_STICK);
        }
        boolean taken = core.key(e.getDeviceId(), code, action == KeyEvent.ACTION_DOWN, e.getRepeatCount(), System.nanoTime());
        if (taken) {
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
            core.mouseAt((e.getX() - at[0]) / at[2], (e.getY() - at[1]) / at[3]);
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
        float minRz = min(d, MotionEvent.AXIS_RZ);
        int right = rightStick(d);
        float rx = right == PadMap.Z_RZ ? e.getAxisValue(MotionEvent.AXIS_Z) : right == PadMap.RX_RY ? e.getAxisValue(MotionEvent.AXIS_RX) : 0;
        float ry = right == PadMap.Z_RZ ? e.getAxisValue(MotionEvent.AXIS_RZ) : right == PadMap.RX_RY ? e.getAxisValue(MotionEvent.AXIS_RY) : 0;
        float rzTrigger = right == PadMap.RX_RY && minRz >= 0 ? e.getAxisValue(MotionEvent.AXIS_RZ) : 0;
        float trigger = PadMap.rightTrigger(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS), rzTrigger);
        float lx = e.getAxisValue(MotionEvent.AXIS_X), ly = e.getAxisValue(MotionEvent.AXIS_Y),
                hx = e.getAxisValue(MotionEvent.AXIS_HAT_X), hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
        core.axes(e.getDeviceId(), lx, ly, rx, ry, right != PadMap.NO_STICK, hx, hy, trigger, System.nanoTime());
        if (Math.hypot(lx, ly) > PadPointer.DEAD || Math.hypot(rx, ry) > PadPointer.DEAD || hx != 0 || hy != 0 || trigger > 0.5f) {
            used();
        }
        run();
    }

    private static int rightStick(InputDevice d) {
        return PadMap.rightStick(min(d, MotionEvent.AXIS_Z), min(d, MotionEvent.AXIS_RZ), min(d, MotionEvent.AXIS_RX),
                min(d, MotionEvent.AXIS_RY));
    }

    private static float min(InputDevice d, int axis) {
        InputDevice.MotionRange r = d.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK);
        return r == null ? Float.NaN : r.getMin();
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
            Toast.makeText(activity, HostedPadSettings.HINT, Toast.LENGTH_LONG).show();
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
        if (action != PadCore.DOWN || host.guestAwake()) {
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
    public void recentre() {
        host.recentre();
    }

    @Override
    public void scroll(double u, double v, int notches) {
        if (host.guestAwake()) {
            screen.scrollAt(u, v, notches);
        }
    }

    @Override
    public void look(double yaw, double pitch) {
        host.look(yaw, pitch);
    }

    @Override
    public void pointer(double u, double v, boolean shown) {
        view.show(u, v, shown, pinching, screen.pictureRect(), goggles ? lens : null);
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
