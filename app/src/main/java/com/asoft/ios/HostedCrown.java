package com.asoft.ios;

/**
 * The Digital Crown turned by a finger on the drawn crown (HostedWatchCase): the drag's distance becomes notches, each notch a
 * wheel step of the engine's pointer device (xnuhost's mouse=1; watchOS reads the wheel as the crown). No Android in here, so
 * the JVM tests run it (HostedCrownTest).
 *
 * <p>The numbers are the QEMU-era app's (its WatchCase): 18 dp of finger travel is one notch, a notch is 30 wheel units (the PC's
 * mouse wheel turns the crown the same per detent; 1 unit is about 1.7 watch pixels), and the finger moving up is a positive turn
 * (the list moves on down, as a wheel rolled down does).
 */
final class HostedCrown {
    /** Wheel units per notch. */
    static final int PER_NOTCH = 30;
    /**
     * visionOS's own crown: its steps in a notch. SurfBoard moves the immersion 0.00375 a step (RealityDialStep), so a notch
     * is 4.5 % and the whole range 22 notches. One notch also passes its guard against an accidental turn at no immersion.
     */
    static final int STEPS_PER_NOTCH = 12;
    /** Finger travel (dp) per notch. */
    static final int NOTCH_DP = 18;

    private float rest;

    /** A new touch: no travel carried over. */
    void reset() {
        rest = 0;
    }

    /**
     * The finger moved @dy pixels down the screen (negative: up) of a notch @notchPx pixels long. The whole notches it adds up
     * to, positive for the finger moving up (the leftover travel is kept for the next call).
     */
    int drag(float dy, float notchPx) {
        if (!(notchPx > 0)) {
            return 0;
        }
        rest -= dy;
        int n = (int) (rest / notchPx);
        rest -= n * notchPx;
        return n;
    }

    /** The wheel units of a number of notches (the sign is kept). */
    static int units(int notches) {
        return notches * PER_NOTCH;
    }

    /** visionOS's crown steps of @units of the wheel (the sign is kept: positive, the finger moving up, is more immersion). */
    static int steps(int units) {
        return units * STEPS_PER_NOTCH / PER_NOTCH;
    }

    /** Whether a touch that moved @dy pixels since it went down has left the tap: more than @slop pixels. */
    static boolean moved(float dy, float slop) {
        return Math.abs(dy) > slop;
    }

    /** The phone's volume keys turn the crown a notch: volume up is a turn the other way from the finger moving up. */
    static int volumeUnits(boolean up) {
        return up ? -PER_NOTCH : PER_NOTCH;
    }
}
