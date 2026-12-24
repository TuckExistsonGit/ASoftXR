package com.asoft.ios;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * A hardware keyboard and mouse on the phone (USB, or Bluetooth paired in Android) for the guest of the rootless hosted
 * mode: while Android runs, its own stack owns the device, so the app passes on what it gets through input.sock.
 * Keys go as their Linux key codes (the scan code Android keeps) to the guest's keyboard device (xnuhost's keyboard=1).
 * A mouse goes as a pointer (position, buttons, wheel: hover too) once the guest drives xnuhost's pointer device
 * (mouse=1; session/mouse). Without it its left button is a touch already (HostedScreenView.onTouchEvent), and the right
 * button and the wheel become the fingers the guest reads them from: on macOS the tablet's two-finger tap (a right
 * click) and two-finger drag (a scroll, OneiOSMacHid's gestures); on iOS a wheel step is a one-finger drag. No Android
 * in here, so the JVM tests run it. UI thread only.
 */
final class HostedHardware {
    /** Runs @step after @delayMs (the view's postDelayed). */
    interface Later {
        void post(Runnable step, long delayMs);
    }

    static final int KEY_MAX = 255;
    /** The two finger slots the gestures use; real touches take the low ones (Android's pointer ids start at 0). */
    static final int SLOT_A = HostedTouch.SLOTS - 2, SLOT_B = HostedTouch.SLOTS - 1;
    static final long STEP_MS = 12;
    /** The guest's tablet: one wheel step is 400 of its 32768 units down the screen (oneios-mac-scroll). */
    static final int MAC_TABLET_STEP = 400, MAC_TABLET_RANGE = 32768;
    /** One notch on iOS: this part of the screen's height, dragged. */
    static final int IOS_DRAG_PART = 12;

    private final HostedTouch touch;
    private final Later later;
    private final boolean mac;
    private final BitSet held = new BitSet(KEY_MAX + 1);
    private boolean gesture;
    private float scrollRest;
    private int scrollX, scrollY, frameW, frameH;
    private boolean pointer, crownDevice;
    private int pointerButtons, pointerX, pointerY;
    private float wheelRest;
    /** visionOS: a scroll by touch is a drag that cannot be taken for a tap; null for the others. */
    private ScrollDrag drag;

    HostedHardware(HostedTouch touch, Later later, boolean mac) {
        this.touch = touch;
        this.later = later;
        this.mac = mac;
    }

    /** This guest is visionOS: its wheel, without a pointer device, goes as one long drag (ScrollDrag). */
    void vision() {
        drag = new ScrollDrag(touch, later, SLOT_A);
    }

    /** A scroll's drag has its finger down (visionOS). */
    boolean dragging() {
        return drag != null && drag.down();
    }

    /** visionOS without a pointer device: a finger at (x, y) is to travel (dx, dy) frame pixels. */
    void dragScroll(int x, int y, double dx, double dy, int width, int height) {
        if (drag != null) {
            liftHover();
            drag.travel(x, y, dx, dy, width, height);
        }
    }

    /** The contact that hovers for visionOS's pointer goes before the wheel's finger comes: two contacts would be two hands. */
    private void liftHover() {
        if (touch.isHovering(HostedScreenView.PAD_SLOT)) {
            touch.up(HostedScreenView.PAD_SLOT);
        }
    }

    /** A pinch comes, or the touches end: a scroll's finger comes up now, away from where it went down. */
    void finishScroll() {
        if (drag != null) {
            drag.finish();
        }
    }

    /**
     * Whether @scanCode is a keyboard's key for the guest: 1..255, not one of the keys that go to the guest's buttons
     * (mute 113, the volume keys 114 and 115, power 116, home page 172: the activity's own path, or Android's).
     */
    static boolean keyOk(int scanCode) {
        return scanCode > 0 && scanCode <= KEY_MAX && !(scanCode >= 113 && scanCode <= 116) && scanCode != 172;
    }

    /**
     * A key of a hardware keyboard: down (the guest repeats a held key itself, so Android's repeats are dropped) or up.
     * True when the key is the guest's (the caller consumes the event).
     */
    boolean key(int scanCode, boolean down, int repeat) {
        if (!keyOk(scanCode)) {
            return false;
        }
        if (down) {
            if (repeat == 0 && !held.get(scanCode)) {
                held.set(scanCode);
                touch.key(scanCode, true);
            }
        } else if (held.get(scanCode)) {
            held.clear(scanCode);
            touch.key(scanCode, false);
        }
        return true;
    }

    /** Whether a mouse goes as a pointer (the guest drives xnuhost's pointer device). */
    boolean pointer() {
        return pointer;
    }

    void setPointer(boolean ready) {
        if (pointer && !ready) {
            releaseButtons();
        }
        pointer = ready;
    }

    /**
     * The mouse at frame pixels (x, y) with @buttons held (1 left, 2 right, 4 middle) and @notches of the wheel
     * (Android's AXIS_VSCROLL, positive away from the user; parts add up). Nothing changed: nothing sent.
     */
    void point(int x, int y, int buttons, float notches) {
        wheelRest = Math.max(-127f, Math.min(127f, wheelRest + notches));
        int wheel = (int) wheelRest;
        wheelRest -= wheel;
        int changed = (buttons ^ pointerButtons) & 7;
        if (changed == 0 && wheel == 0 && x == pointerX && y == pointerY) {
            return;
        }
        pointerButtons = buttons & 7;
        pointerX = x;
        pointerY = y;
        touch.pointer(x, y, pointerButtons, changed, wheel);
    }

    /** visionOS's kernel has the crown's own HID device (HostedService.CROWN_ON). */
    void setCrownDevice(boolean there) {
        crownDevice = there;
    }

    /**
     * The Digital Crown turned by @units of the wheel. Where the kernel has visionOS's crown device: its steps, with or without
     * a pointer device. Else the wheel alone (watchOS: positive moves the list on down), only when the guest drives the pointer
     * device (mouse=1): a set without it takes nothing, and false says so (nothing sent).
     */
    boolean crown(int units) {
        if (crownDevice) {
            touch.crown(HostedCrown.steps(units));
            return true;
        }
        if (!pointer) {
            return false;
        }
        touch.wheel(Math.max(-127, Math.min(127, units)));
        return true;
    }

    private void releaseButtons() {
        if (pointerButtons != 0) {
            int changed = pointerButtons;
            pointerButtons = 0;
            touch.pointer(pointerX, pointerY, 0, changed, 0);
        }
    }

    /** The screen lost the keyboard (another window, the small window, the end): every key and button held is released. */
    void releaseKeys() {
        finishScroll();
        releaseButtons();
        for (int code = held.nextSetBit(0); code >= 0; code = held.nextSetBit(code + 1)) {
            held.clear(code);
            touch.key(code, false);
        }
    }

    private boolean fingersDown() {
        for (int i = 0; i < HostedTouch.SLOTS; i++) {
            if (touch.isDown(i)) {
                return true;
            }
        }
        return false;
    }

    private static int clamp(int v, int max) {
        return Math.max(0, Math.min(max, v));
    }

    private static int gap(int width) {
        return Math.max(8, width / 40);
    }

    /** The mouse's right button at frame pixels (x, y) of a @width x @height frame: macOS's two-finger tap. */
    void rightClick(int x, int y, int width, int height) {
        if (!mac || gesture || fingersDown()) {
            return;
        }
        gesture = true;
        int other = x + gap(width) < width ? x + gap(width) : x - gap(width);
        touch.down(SLOT_A, clamp(x, width - 1), clamp(y, height - 1));
        touch.down(SLOT_B, clamp(other, width - 1), clamp(y, height - 1));
        later.post(() -> {
            touch.up(SLOT_B);
            touch.up(SLOT_A);
            done();
        }, 3 * STEP_MS);
    }

    /**
     * The wheel at frame pixels (x, y): @notches as Android's AXIS_VSCROLL (positive: pushed away, towards the top).
     * Parts of a notch add up; notches that come while a gesture runs are taken after it.
     */
    void scroll(int x, int y, float notches, int width, int height) {
        if (drag != null) {
            liftHover();
            drag.travel(x, y, 0, notches * (height / IOS_DRAG_PART), width, height);
            return;
        }
        scrollRest = Math.max(-20f, Math.min(20f, scrollRest + notches));
        scrollX = x;
        scrollY = y;
        frameW = width;
        frameH = height;
        if (!gesture) {
            nextScroll();
        }
    }

    private void nextScroll() {
        int n = (int) scrollRest;
        if (n == 0 || fingersDown() || frameW <= 0 || frameH <= 0) {
            return;
        }
        scrollRest -= n;
        gesture = true;
        // macOS: the fingers move up for the wheel pushed away, a tablet step per notch and a tenth more, so that each
        // notch is a whole step. iOS: the finger moves down, as one does to go towards the top.
        int travel = mac ? -n * (frameH * MAC_TABLET_STEP / MAC_TABLET_RANGE * 11 / 10 + 1) : n * (frameH / IOS_DRAG_PART);
        travel = Math.max(-frameH / 2, Math.min(frameH / 2, travel));
        int startY = clamp(scrollY, frameH - 1);
        if (startY + travel < 0) {
            startY = clamp(-travel, frameH - 1);
        } else if (startY + travel > frameH - 1) {
            startY = clamp(frameH - 1 - travel, frameH - 1);
        }
        final int x = clamp(scrollX, frameW - 1);
        final int other = x + gap(frameW) < frameW ? x + gap(frameW) : x - gap(frameW);
        final int from = startY, by = travel;
        // macOS puts the pointer where the first finger lands: with the two-finger scroll it stays under the mouse
        // only if the fingers start at its height; a start moved for the edge moves the pointer with it.
        touch.down(SLOT_A, x, from);
        if (mac) {
            touch.down(SLOT_B, clamp(other, frameW - 1), from);
        }
        List<Runnable> steps = new ArrayList<>();
        final int parts = 4;
        for (int i = 1; i <= parts; i++) {
            final int at = from + by * i / parts;
            steps.add(() -> {
                touch.move(SLOT_A, x, at);
                if (mac) {
                    touch.move(SLOT_B, clamp(other, frameW - 1), at);
                }
                touch.endFrame();
            });
        }
        steps.add(() -> {
            if (mac) {
                touch.up(SLOT_B);
            }
            touch.up(SLOT_A);
            done();
        });
        for (int i = 0; i < steps.size(); i++) {
            later.post(steps.get(i), (i + 1) * STEP_MS);
        }
    }

    private void done() {
        gesture = false;
        nextScroll();
    }

    /**
     * visionOS's keyboard device: true: every start has one, so a keyboard plugged in later types too; false: only a start
     * with a keyboard already attached. true, because visionOS still shows its on-screen keyboard while the device is there
     * (seen on the S25, 2026-12-23).
     */
    static final boolean VISION_KEYBOARD_ALWAYS = true;

    /**
     * visionOS's part of {@link #sets}: the keyboard device. No pointer device: with one, visionOS made its windows follow
     * the wearer (HostedRun.VISION_WORDS turns it off in the kernel too).
     */
    static List<String> visionSets(boolean engineHasKeyboard, boolean keyboardAttached, boolean always) {
        List<String> sets = new ArrayList<>();
        if (engineHasKeyboard && (always || keyboardAttached)) {
            sets.add("keyboard=1");
        }
        return sets;
    }

    boolean busy() {
        return gesture;
    }

    /**
     * The settings xnuhost needs for this: the keyboard device, for macOS always, for iOS when a keyboard is there; the
     * pointer device for macOS (iOS's kernel has no pointer sink).
     */
    static List<String> sets(boolean engineHasKeyboard, boolean engineHasMouse, boolean mac, boolean keyboardAttached) {
        List<String> sets = new ArrayList<>();
        // iOS hides its on-screen keyboard while a keyboard is attached: only when the phone has one at the start
        if (engineHasKeyboard && (mac || keyboardAttached)) {
            sets.add("keyboard=1");
        }
        if (engineHasMouse && mac) {
            sets.add("mouse=1");
        }
        return sets;
    }
}
