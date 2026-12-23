package com.asoft.ios;

/**
 * "Press the button or push the stick you want": the first key or push of a controller. An axis counts only after it was
 * seen near rest (the stick that opened the question may still be out, and a trigger or a dead port may not rest at 0).
 * No Android in here (PadMappingTest).
 */
final class PadLearn {
    static final long WAIT_MS = 6_000;
    private static final float REST = 0.4f, PUSHED = 0.7f;

    private final boolean[] rested = new boolean[PadMapping.AXES];
    /** The button taken (PadMapping's input), 0: none. */
    int input;
    /** The stick taken, null: none. */
    PadMapping.Stick stick;

    PadLearn() {
        // the D-pad's hat jumps straight from rest to full: nothing in between would show that it was at rest
        rested[PadMapping.AXIS_HAT_X] = rested[PadMapping.AXIS_HAT_Y] = true;
    }

    boolean done() {
        return input != 0 || stick != null;
    }

    /** A key going down. False: not one to take (the phone's volume, power and media keys). */
    boolean key(int keyCode, int scanCode) {
        if (keyCode >= 24 && keyCode <= 27 || keyCode == 164 || keyCode >= 85 && keyCode <= 91 || keyCode == 126 || keyCode == 127
                || keyCode == 0 && scanCode <= 0) {
            return false;
        }
        if (!done()) {
            input = keyCode == 0 ? PadMapping.SCAN + scanCode : keyCode;
        }
        return true;
    }

    /**
     * The controller's axes (by MotionEvent's numbers) and its triggers, 0 to 1. @wantStick: a stick is asked for, else a button
     * (a trigger's axis is its button, a push of the D-pad's hat its key).
     */
    void axes(float[] v, float leftTrigger, float rightTrigger, boolean wantStick) {
        if (done()) {
            return;
        }
        if (!wantStick) {
            if (trigger(PadMapping.AXIS_LTRIGGER, leftTrigger, PadMap.L2) || trigger(PadMapping.AXIS_RTRIGGER, rightTrigger, PadMap.R2)) {
                return;
            }
        }
        int[][] pairs = {{PadMapping.AXIS_X, PadMapping.AXIS_Y}, {PadMapping.AXIS_Z, PadMapping.AXIS_RZ},
                {PadMapping.AXIS_RX, PadMapping.AXIS_RY}, {PadMapping.AXIS_HAT_X, PadMapping.AXIS_HAT_Y}};
        for (int[] pair : pairs) {
            for (int i = 0; i < 2; i++) {
                int axis = pair[i];
                float a = Math.abs(v[axis]);
                if (a < REST) {
                    rested[axis] = true;
                } else if (a > PUSHED && rested[axis]) {
                    if (wantStick) {
                        stick = PadMapping.Stick.axes(pair[0], pair[1]);
                        return;
                    }
                    if (axis == PadMapping.AXIS_HAT_X) {
                        input = v[axis] < 0 ? PadMap.LEFT : PadMap.RIGHT;
                        return;
                    }
                    if (axis == PadMapping.AXIS_HAT_Y) {
                        input = v[axis] < 0 ? PadMap.UP : PadMap.DOWN;
                        return;
                    }
                }
            }
        }
    }

    private boolean trigger(int slot, float value, int key) {
        if (value < REST) {
            rested[slot] = true;
        } else if (value > PUSHED && rested[slot]) {
            input = key;
            return true;
        }
        return false;
    }
}
