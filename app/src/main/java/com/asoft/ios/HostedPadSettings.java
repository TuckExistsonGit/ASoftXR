package com.asoft.ios;

import android.app.Activity;
import android.app.Dialog;
import android.os.Handler;
import android.os.Looper;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.function.Supplier;

/**
 * visionOS's settings row "Controller": what the buttons do, the choices, and "Buttons", where each model of controller's
 * buttons and sticks are assigned (PadMapping). By touch or by the controller itself: its D-pad or stick moves between the
 * rows and A takes one, as in any dialog.
 */
final class HostedPadSettings {
    static final String NOTE = "Meta Quest Touch controllers pair with a headset only; PS VR2 Sense controllers are not expected to work.";
    static final String REMOTES = "Mouse: move, click to pinch, right click for Home\nR1 (held) on a VR remote: its own trigger and touchpad pinch";
    static final String[] SPEEDS = {"Slow", "Normal", "Fast"}, AIR = {"Off", "While its button is held", "Always"};

    private HostedPadSettings() {
    }

    static void show(Activity a, String name) {
        InputDevice d = HostedPad.first();
        boolean walks = HostedWalkMode.engineTakesPosition(HostedRun.runtimeJson(a));
        PadMapping m = d == null ? PadMapping.defaults(true, PadMap.Z_RZ) : HostedPad.load(a, d);
        LinearLayout col = column(a);
        if (d != null) {
            row(a, col, () -> "Buttons\u2026", () -> buttons(a, name, HostedPad.model(d), d));
            row(a, col, () -> "Pointer speed: " + SPEEDS[HostedPad.load(a, d).speed],
                    () -> change(a, d, c -> c.speed = (c.speed + 1) % SPEEDS.length));
            row(a, col, () -> "Dead zone: " + Math.round(HostedPad.load(a, d).dead * 100) + "%",
                    () -> change(a, d, c -> c.dead = next(c.dead)));
        }
        row(a, col, () -> "visionOS's own pointer: " + (HostedPrefs.visionOwnPointer(a) ? "On (it can get lost)" : "Off"),
                () -> HostedPrefs.setVisionOwnPointer(a, !HostedPrefs.visionOwnPointer(a)));
        row(a, col, () -> "Turning: " + (HostedPrefs.padSteps(a) ? "30\u00b0 steps" : "Smooth"),
                () -> HostedPrefs.setPadSteps(a, !HostedPrefs.padSteps(a)));
        row(a, col, () -> "Air pointer: " + AIR[HostedPrefs.padAir(a)],
                () -> HostedPrefs.setPadAir(a, (HostedPrefs.padAir(a) + 1) % AIR.length));
        TextView list = Ui.text(a, col, m.list(HostedPad.has(d), walks) + "\n" + REMOTES + "\n\n" + NOTE, 14, Ui.TEXT);
        list.setPadding(0, Ui.dp(a, 8), 0, 0);
        new Ask(a).setTitle(name).setView(scroll(a, col)).setPositiveButton("Done", null).show();
    }

    private static double next(double dead) {
        for (double z : PadMapping.DEAD_ZONES) {
            if (z > dead + 1e-6) {
                return z;
            }
        }
        return PadMapping.DEAD_ZONES[0];
    }

    private interface Change {
        void to(PadMapping m);
    }

    private static void change(Activity a, InputDevice d, Change c) {
        PadMapping m = HostedPad.load(a, d);
        c.to(m);
        HostedPrefs.setPadMap(a, HostedPad.model(d), m.write());
    }

    /** The model's buttons and sticks, a row each. */
    private static void buttons(Activity a, String name, String model, InputDevice d) {
        LinearLayout col = column(a);
        PadMapping.Has has = HostedPad.has(d);
        row(a, col, () -> "Test a button or stick\u2026", () -> test(a));
        for (PadMapping.Work w : PadMapping.Work.values()) {
            row(a, col, () -> w.label + ": " + HostedPad.load(a, d).stick(w).label(), () -> learn(a, d, null, w, () -> redraw(col)));
        }
        for (PadMapping.Action action : PadMapping.Action.values()) {
            row(a, col, () -> action == PadMapping.Action.NONE ? "Take a button's work away\u2026"
                            : action.label + ": " + HostedPad.load(a, d).buttonsOf(action, has),
                    () -> learn(a, d, action, null, () -> redraw(col)));
        }
        for (PadMapping.Work w : PadMapping.Work.values()) {
            for (boolean down : new boolean[] {false, true}) {
                row(a, col, () -> "Invert " + w.label.toLowerCase(java.util.Locale.ROOT) + (down ? " up/down: " : " left/right: ")
                                + (HostedPad.load(a, d).inverted(w, down) ? "On" : "Off"),
                        () -> change(a, d, c -> c.invert(w, down, !c.inverted(w, down))));
            }
        }
        row(a, col, () -> "Back to default", () -> {
            HostedPrefs.setPadMap(a, model, null);
            redraw(col);
        });
        new Ask(a).setTitle(name + ": buttons").setView(scroll(a, col)).setPositiveButton("Done", null).show();
    }

    /** "Press the button or push the stick you want": the controller's next key or push, for @action or for @work. */
    private static void learn(Activity a, InputDevice of, PadMapping.Action action, PadMapping.Work work, Runnable after) {
        final PadLearn learn = new PadLearn();
        final Handler ui = new Handler(Looper.getMainLooper());
        final String model = HostedPad.model(of);
        final Dialog dialog = new Dialog(a) {
            private void taken() {
                if (!learn.done() || !isShowing()) {
                    return;
                }
                PadMapping m = HostedPad.load(a, of);
                String said = learn.stick != null ? m.assign(work, learn.stick) : m.assign(action, learn.input);
                HostedPrefs.setPadMap(a, model, m.write());
                if (said != null) {
                    Toast.makeText(a, said, Toast.LENGTH_LONG).show();
                }
                dismiss();
                after.run();
            }

            @Override
            public boolean dispatchKeyEvent(KeyEvent e) {
                InputDevice from = e.getDevice();
                if (from != null && HostedPad.kindOf(from) == PadMap.Kind.CONTROLLER && model.equals(HostedPad.model(from))) {
                    if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                        if (work != null) {
                            // a stick is asked for: the D-pad's keys are one
                            if (e.getKeyCode() >= PadMap.UP && e.getKeyCode() <= PadMap.RIGHT) {
                                learn.stick = PadMapping.Stick.DPAD;
                                taken();
                            }
                            return true;
                        }
                        if (learn.key(e.getKeyCode(), e.getScanCode())) {
                            taken();
                            return true;
                        }
                    } else if (e.getKeyCode() != KeyEvent.KEYCODE_VOLUME_UP && e.getKeyCode() != KeyEvent.KEYCODE_VOLUME_DOWN) {
                        return true;
                    }
                }
                return super.dispatchKeyEvent(e);
            }

            @Override
            public boolean dispatchGenericMotionEvent(MotionEvent e) {
                InputDevice from = e.getDevice();
                if (!e.isFromSource(InputDevice.SOURCE_JOYSTICK) || from == null || !model.equals(HostedPad.model(from))) {
                    return super.dispatchGenericMotionEvent(e);
                }
                float[] values = new float[PadMapping.AXES];
                HostedPad.axes(e, from, values);
                float[] triggers = HostedPad.triggers(e, from);
                learn.axes(values, triggers[0], triggers[1], work != null);
                taken();
                return true;            // the stick does not move the focus meanwhile
            }
        };
        LinearLayout col = column(a);
        int pad = Ui.dp(a, 20);
        col.setPadding(pad, pad, pad, pad);
        col.setBackgroundColor(0xff1c1c1e);
        Ui.text(a, col, (work != null ? work.label : action.label) + "\n\nPress the button or push the stick you want.", 16, Ui.TEXT);
        row(a, col, () -> "Cancel", null).setOnClickListener(v -> dialog.dismiss());
        if (work != null) {
            row(a, col, () -> "No stick", null).setOnClickListener(v -> {
                change(a, of, c -> {
                    String said = c.assign(work, PadMapping.Stick.NO_STICK);
                    if (said != null) {
                        Toast.makeText(a, said, Toast.LENGTH_LONG).show();
                    }
                });
                dialog.dismiss();
                after.run();
            });
        }
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dialog.setContentView(col);
        ui.postDelayed(() -> {
            if (dialog.isShowing()) {
                dialog.dismiss();
            }
        }, PadLearn.WAIT_MS);
        dialog.show();
    }

    /** What a controller sends, live: the key or the axes, from which device, and what it does here. Closed by touch, or
     * after a quarter of a minute without input. */
    private static void test(Activity a) {
        final Handler ui = new Handler(Looper.getMainLooper());
        final TextView[] line = new TextView[1];
        final PadSeen seen = new PadSeen();
        final Dialog dialog = new Dialog(a) {
            private final Runnable close = this::dismiss;

            private void say() {
                line[0].setText(seen.text());
                ui.removeCallbacks(close);
                ui.postDelayed(close, 15_000);
            }

            @Override
            public boolean dispatchKeyEvent(KeyEvent e) {
                InputDevice from = e.getDevice();
                if (from == null || HostedPad.kindOf(from) != PadMap.Kind.CONTROLLER || e.getKeyCode() == KeyEvent.KEYCODE_VOLUME_UP
                        || e.getKeyCode() == KeyEvent.KEYCODE_VOLUME_DOWN) {
                    return super.dispatchKeyEvent(e);
                }
                if (e.getRepeatCount() == 0) {
                    PadMapping.Action does = HostedPad.load(a, from).action(e.getKeyCode() == 0
                            ? PadMapping.SCAN + e.getScanCode() : e.getKeyCode());
                    seen.key(e.getDeviceId(), KeyEvent.keyCodeToString(e.getKeyCode()), e.getScanCode(),
                            e.getAction() == KeyEvent.ACTION_DOWN, does);
                    say();
                }
                return true;
            }

            @Override
            public boolean dispatchGenericMotionEvent(MotionEvent e) {
                InputDevice from = e.getDevice();
                if (!e.isFromSource(InputDevice.SOURCE_JOYSTICK) || from == null) {
                    return super.dispatchGenericMotionEvent(e);
                }
                float[] values = new float[PadMapping.AXES];
                for (int axis : PadSeen.AXES) {
                    values[axis] = e.getAxisValue(axis);
                }
                seen.axes(e.getDeviceId(), values);
                say();
                return true;
            }
        };
        LinearLayout col = column(a);
        int pad = Ui.dp(a, 20);
        col.setPadding(pad, pad, pad, pad);
        col.setBackgroundColor(0xff1c1c1e);
        Ui.text(a, col, "Press a button or move a stick. Touch Done to leave.", 16, Ui.TEXT);
        line[0] = Ui.text(a, col, seen.text(), 16, Ui.TEXT);
        row(a, col, () -> "Done", null).setOnClickListener(v -> dialog.dismiss());
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dialog.setContentView(col);
        dialog.show();
    }

    private static LinearLayout column(Activity a) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        return col;
    }

    private static ScrollView scroll(Activity a, LinearLayout col) {
        ScrollView s = new ScrollView(a);
        s.addView(col);
        return s;
    }

    /** A tappable row, its words asked again after a change. */
    private static TextView row(Activity a, LinearLayout to, Supplier<String> words, Runnable tap) {
        TextView t = Ui.text(a, to, words.get(), 16, Ui.TEXT);
        t.setTag(words);
        t.setFocusable(true);
        t.setBackgroundResource(android.R.drawable.list_selector_background);
        if (tap != null) {
            t.setOnClickListener(v -> {
                tap.run();
                redraw(to);
            });
        }
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 48)));
        return t;
    }

    @SuppressWarnings("unchecked")
    private static void redraw(LinearLayout col) {
        for (int i = 0; i < col.getChildCount(); i++) {
            Object words = col.getChildAt(i).getTag();
            if (words instanceof Supplier) {
                ((TextView) col.getChildAt(i)).setText(((Supplier<String>) words).get());
            }
        }
    }
}
