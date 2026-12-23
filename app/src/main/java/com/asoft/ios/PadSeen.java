package com.asoft.ios;

import java.util.Locale;

/**
 * What the controllers sent last, as the words of Settings > Controller > Buttons > "Test a button or stick": so that a user
 * can see which key or axis a button of his controller really is. No Android in here (PadMappingTest).
 */
final class PadSeen {
    /** MotionEvent's axes a controller's sticks, D-pad and triggers may be on. */
    static final int[] AXES = {0, 1, 11, 12, 13, 14, 15, 16, 17, 18, 22, 23};
    private static final String[] NAMES = {"X", "Y", "Z", "RX", "RY", "RZ", "HAT_X", "HAT_Y", "LTRIGGER", "RTRIGGER", "GAS", "BRAKE"};

    private String key = "No button yet", axes = "No axis yet";

    void key(int device, String name, int scanCode, boolean down, PadMapping.Action does) {
        key = name.replace("KEYCODE_", "") + " (scan " + scanCode + ") " + (down ? "down" : "up") + ", device " + device + ": "
                + (does == null ? "not assigned" : does.label);
    }

    /** @values by MotionEvent's numbers; those at rest are left out. */
    void axes(int device, float[] values) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < AXES.length; i++) {
            float v = values[AXES[i]];
            if (Math.abs(v) >= 0.15f) {
                s.append(NAMES[i]).append(' ').append(String.format(Locale.ROOT, "%.1f", v)).append("  ");
            }
        }
        axes = (s.length() == 0 ? "Axes at rest" : s.toString().trim()) + ", device " + device;
    }

    String text() {
        return key + "\n" + axes;
    }
}
