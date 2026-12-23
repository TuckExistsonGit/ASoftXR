package com.asoft.ios;

/**
 * Which input device is what, and what its keys and axes mean for visionOS (HostedPad). No Android in here, so that JVM
 * tests run it (PadMapTest): the numbers are Android's own (KeyEvent.KEYCODE_*, InputDevice.SOURCE_*), and a test compares them.
 * Wired (USB-C, the clamp-on kind too) and Bluetooth controllers are the same InputDevice to Android, so nothing here asks
 * which it is.
 */
final class PadMap {
    private PadMap() {
    }

    // InputDevice.SOURCE_*
    static final int SOURCE_KEYBOARD = 0x101, SOURCE_DPAD = 0x201, SOURCE_GAMEPAD = 0x401, SOURCE_JOYSTICK = 0x1000010,
            SOURCE_MOUSE = 0x2002, SOURCE_TOUCHPAD = 0x100008, SOURCE_MOUSE_RELATIVE = 0x20004;
    static final int ALPHABETIC = 2;

    // KeyEvent.KEYCODE_*
    static final int BACK = 4, UP = 19, DOWN = 20, LEFT = 21, RIGHT = 22, CENTER = 23, ENTER = 66, MENU = 82, BUTTON_A = 96, BUTTON_B = 97,
            BUTTON_C = 98, BUTTON_X = 99, BUTTON_Y = 100, BUTTON_Z = 101, L1 = 102, R1 = 103, L2 = 104, R2 = 105, THUMBL = 106, THUMBR = 107,
            START = 108, SELECT = 109, MODE = 110, NUMPAD_ENTER = 160, BUTTON_1 = 188, BUTTON_2 = 189, BUTTON_16 = 203;

    enum Kind {
        /** Not for the guest: the phone's own keys, virtual devices. */
        NONE,
        /** A gamepad, a joystick, a D-pad, a VR remote with keys: what its keys do is PadMapping's. */
        CONTROLLER,
        /** An alphabetic keyboard: its keys are the guest keyboard's (HostedHardware). */
        KEYBOARD,
        /** A mouse or a touchpad alone. */
        MOUSE
    }

    /**
     * What a device is, by its sources. @hasPadKey: it has one of A, B, D-pad centre, Enter. @hasStick: it has a left stick's
     * axes. A gamepad that also reports letters stays a controller; a keyboard that claims a joystick but has no gamepad
     * button stays a keyboard.
     */
    static Kind kind(int sources, int keyboardType, boolean virtual, boolean external, boolean hasPadKey, boolean hasStick) {
        if (virtual || !external) {
            return Kind.NONE;
        }
        if (has(sources, SOURCE_GAMEPAD) && hasPadKey) {
            return Kind.CONTROLLER;
        }
        if (has(sources, SOURCE_KEYBOARD) && keyboardType == ALPHABETIC) {
            return Kind.KEYBOARD;
        }
        if (has(sources, SOURCE_JOYSTICK) && hasStick || has(sources, SOURCE_DPAD) && hasPadKey) {
            return Kind.CONTROLLER;
        }
        if (has(sources, SOURCE_MOUSE) || has(sources, SOURCE_TOUCHPAD)) {
            return hasPadKey ? Kind.CONTROLLER : Kind.MOUSE;
        }
        // a remote that is a keyboard of a few keys
        return has(sources, SOURCE_KEYBOARD) && hasPadKey ? Kind.CONTROLLER : Kind.NONE;
    }

    static boolean has(int sources, int source) {
        return (sources & source) == source;
    }

    static final int NO_STICK = 0, Z_RZ = 1, RX_RY = 2;

    /**
     * Where the right stick is, from each axis's least value (NaN: the device has no such axis). A stick rests in the middle of
     * -1..1; an axis from 0 up is a trigger (a controller without a key layout reports XInput triggers on Z and RZ).
     */
    static int rightStick(float minZ, float minRz, float minRx, float minRy) {
        if (minZ < 0 && minRz < 0) {
            return Z_RZ;
        }
        return minRx < 0 && minRy < 0 ? RX_RY : NO_STICK;
    }

    /** A trigger from the axes it may be on: AXIS_RTRIGGER and GAS (left: LTRIGGER and BRAKE), and RZ or Z where that is a trigger. */
    static float trigger(float named, float pedal, float zTrigger) {
        return Math.max(named, Math.max(pedal, zTrigger));
    }

    /** Controllers and keyboards of this kind are visionOS's only: every other guest's keys go as they always did. */
    static boolean forSystem(HostedSystem s) {
        return s == HostedSystem.VISIONOS;
    }
}
