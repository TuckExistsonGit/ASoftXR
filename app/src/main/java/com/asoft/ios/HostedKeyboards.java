package com.asoft.ios;

import android.view.InputDevice;

/** The phone's hardware keyboards: a USB one, or a Bluetooth one paired in Android (not the on-screen keyboard). */
final class HostedKeyboards {
    private HostedKeyboards() {
    }

    /** An alphabetic keyboard that is a device of its own (not Android's virtual one, not the phone's side keys). */
    static boolean isKeyboard(InputDevice d) {
        return d != null && !d.isVirtual() && (d.getSources() & InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD
                && d.getKeyboardType() == InputDevice.KEYBOARD_TYPE_ALPHABETIC;
    }

    /** Whether one is attached now. */
    static boolean attached() {
        for (int id : InputDevice.getDeviceIds()) {
            if (isKeyboard(InputDevice.getDevice(id))) {
                return true;
            }
        }
        return false;
    }
}
