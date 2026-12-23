package com.asoft.ios;

import java.util.ArrayList;
import java.util.List;

/**
 * Who may have the phone's camera: visionOS's two users of it, ARCore (HostedWalkTracker) and Camera2 (VisionCamera2), ask here before
 * they open it and say here once it is closed, so that there are never two owners. Nobody waits in a blocked thread: who asks while
 * another has it is told later. Pure Java; any thread.
 */
final class CameraGate {
    static final CameraGate CAMERA = new CameraGate();

    private static final class Waiter {
        final Object who;
        final Runnable granted;

        Waiter(Object who, Runnable granted) {
            this.who = who;
            this.granted = granted;
        }
    }

    private final List<Waiter> waiting = new ArrayList<>();
    private Object owner;

    /**
     * True: the camera is @who's now (or was already). False: another has it; @granted runs once it is @who's, on the thread that
     * gave it back, and must not block. Asking again replaces the @granted of before.
     */
    synchronized boolean take(Object who, Runnable granted) {
        if (owner == null || owner == who) {
            owner = who;
            return true;
        }
        forget(who);
        waiting.add(new Waiter(who, granted));
        return false;
    }

    /** @who has closed the camera, or does not want it any more; nothing when it neither had it nor waited. */
    void release(Object who) {
        Waiter next = null;
        synchronized (this) {
            forget(who);
            if (owner == who && who != null) {
                next = waiting.isEmpty() ? null : waiting.remove(0);
                owner = next == null ? null : next.who;
            }
        }
        if (next != null) {
            next.granted.run();
        }
    }

    synchronized Object owner() {
        return owner;
    }

    private void forget(Object who) {
        for (int i = waiting.size() - 1; i >= 0; i--) {
            if (waiting.get(i).who == who) {
                waiting.remove(i);
            }
        }
    }
}
