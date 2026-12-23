package com.asoft.ios;

import android.app.Activity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Supplier;

/** visionOS's settings row "Controller": what the buttons do, and the three choices. */
final class HostedPadSettings {
    /** The one short hint, the first time a controller is used. */
    static final String HINT = "Controller: left stick moves the pointer, A pinches (hold to drag), B is Home, Y looks straight ahead, "
            + "right stick turns and scrolls.";
    static final String BUTTONS = "Left stick or D-pad: the pointer\n"
            + "A, right trigger or a remote's middle key: pinch (hold to drag)\n"
            + "B, Back, Start or Menu: Home\n"
            + "Y or a stick click: look straight ahead\n"
            + "Right stick left and right: turn the view (not while Walking)\n"
            + "Right stick up and down: scroll\n"
            + "L1 with the right stick, head tracking off: look up and down\n"
            + "R1: air pointer, on a controller with a gyroscope\n"
            + "One stick only: push the pointer past the side to turn\n"
            + "Mouse in the goggles: move, click to pinch, right click for Home\n\n"
            + "Meta Quest Touch controllers pair with a headset only; PS VR2 Sense controllers are not expected to work.";
    static final String[] SPEEDS = {"Slow", "Normal", "Fast"}, AIR = {"Off", "While R1 is held", "Always"};

    private HostedPadSettings() {
    }

    static void show(Activity a, String name) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        row(a, col, "Pointer speed", () -> SPEEDS[HostedPrefs.padSpeed(a)],
                () -> HostedPrefs.setPadSpeed(a, (HostedPrefs.padSpeed(a) + 1) % SPEEDS.length));
        row(a, col, "Turning", () -> HostedPrefs.padSteps(a) ? "30\u00b0 steps" : "Smooth",
                () -> HostedPrefs.setPadSteps(a, !HostedPrefs.padSteps(a)));
        row(a, col, "Air pointer", () -> AIR[HostedPrefs.padAir(a)],
                () -> HostedPrefs.setPadAir(a, (HostedPrefs.padAir(a) + 1) % AIR.length));
        new Ask(a).setTitle(name).setMessage(BUTTONS).setView(col).setPositiveButton("Done", null).show();
    }

    private static void row(Activity a, LinearLayout to, String label, Supplier<String> value, Runnable next) {
        TextView t = Ui.text(a, to, label + ": " + value.get(), 16, Ui.TEXT);
        t.setOnClickListener(v -> {
            next.run();
            t.setText(label + ": " + value.get());
        });
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 48)));
    }
}
