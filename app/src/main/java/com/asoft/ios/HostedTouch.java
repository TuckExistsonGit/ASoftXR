package com.asoft.ios;

/**
 * Touches (and the few keys) as the evdev events xnuhost's input.sock takes: multi-touch protocol B, positions in the
 * frame's pixels, up to ten fingers. One frame is a group of events ended by SYN_REPORT and goes out as one message
 * (HostedInputLink). No Android in here, so the JVM tests run it (HostedInputLinkTest); HostedScreenView turns
 * MotionEvents into these calls. UI thread only.
 */
final class HostedTouch {
    static final int SLOTS = 10;                       // pointer ids above 9 are ignored

    /** Where a finished frame goes. */
    interface Sink {
        void post(byte[] message);
    }

    private final Sink sink;
    private final boolean[] down = new boolean[SLOTS];
    /** A contact that is there and does not touch (visionOS's pointer): down, and not {@link #isDown}. */
    private final boolean[] hover = new boolean[SLOTS];
    private static final int HOVERING = -1;
    private final int[] lastX = new int[SLOTS], lastY = new int[SLOTS];
    /**
     * How long a finger that stays in its place touches at least (visionOS: a tap of 150 ms only moved its pointer onto the
     * icon, 450 ms opened the app; the QEMU runs needed 250 ms, and fingers tap in 60 to 120 ms).
     */
    static final long TAP_HOLD_MS = 250;
    /** A finger that went this far (frame pixels) from where it came down drags: its lift is not held back. */
    static final int TAP_SLOP = 24;
    private final int[] fromX = new int[SLOTS], fromY = new int[SLOTS];
    private final long[] downAt = new long[SLOTS];
    private final boolean[] moved = new boolean[SLOTS];
    /** The finger is gone and its contact still touches, until the hold is over; then it lifts, or hovers on. */
    private final boolean[] lifting = new boolean[SLOTS], hoversOn = new boolean[SLOTS];
    private final int[] lift = new int[SLOTS];              // which lift a posted step is for
    private HostedHardware.Later later;                    // null: no hold, every lift goes at once
    private java.util.function.LongSupplier clockMs;
    private int downCount;
    private int trackingCounter;                        // 1..65535
    private final int[] ev = new int[3 * HostedInputLink.MAX_EVENTS];
    private int evCount;

    HostedTouch(Sink sink) {
        this.sink = sink;
    }

    /** From now on a tap is held {@link #TAP_HOLD_MS} (visionOS). Drags and long presses are as they are. */
    void holdTaps(HostedHardware.Later later, java.util.function.LongSupplier clockMs) {
        this.later = later;
        this.clockMs = clockMs;
    }

    static boolean slotOk(int id) {
        return id >= 0 && id < SLOTS;
    }

    /** A finger touches on this slot. */
    boolean isDown(int id) {
        return slotOk(id) && down[id] && !hover[id] && !lifting[id];
    }

    boolean isHovering(int id) {
        return slotOk(id) && down[id] && hover[id];
    }

    private void put(int type, int code, int value) {
        ev[3 * evCount] = type;
        ev[3 * evCount + 1] = code;
        ev[3 * evCount + 2] = value;
        evCount++;
    }

    private void add(int type, int code, int value) {
        // a frame never holds more than the protocol's limit; SYN_REPORT keeps the last place, the rest is dropped
        if (evCount < HostedInputLink.MAX_EVENTS - 1) {
            put(type, code, value);
        }
    }

    /** Ends the frame being built: SYN_REPORT and the message, when there is anything in it. */
    void endFrame() {
        if (evCount > 0) {
            put(HostedInputLink.EV_SYN, HostedInputLink.SYN_REPORT, 0);
            sink.post(HostedInputLink.encode(ev, evCount));
        }
        evCount = 0;
    }

    /** A finger down (ACTION_DOWN / ACTION_POINTER_DOWN) at frame pixels (x, y): its own frame. */
    void down(int id, int x, int y) {
        if (!slotOk(id) || isDown(id)) {
            return;
        }
        if (lifting[id]) {
            finishLift(id);     // the last tap on this slot ends first
        }
        if (down[id]) {
            up(id);             // a hovering contact gives its slot up to the finger
        }
        begin(id, x, y);
        if (downCount++ == 0) {
            add(HostedInputLink.EV_KEY, HostedInputLink.BTN_TOUCH, 1);
        }
        endFrame();
    }

    private void begin(int id, int x, int y) {
        if (++trackingCounter > 65535) {
            trackingCounter = 1;
        }
        down[id] = true;
        lastX[id] = x;
        lastY[id] = y;
        touches(id, x, y);
        add(HostedInputLink.EV_ABS, HostedInputLink.ABS_MT_SLOT, id);
        add(HostedInputLink.EV_ABS, HostedInputLink.ABS_MT_TRACKING_ID, trackingCounter);
        add(HostedInputLink.EV_ABS, HostedInputLink.ABS_MT_POSITION_X, x);
        add(HostedInputLink.EV_ABS, HostedInputLink.ABS_MT_POSITION_Y, y);
    }

    /** A touch begins at (x, y): what the hold measures from. */
    private void touches(int id, int x, int y) {
        fromX[id] = x;
        fromY[id] = y;
        moved[id] = false;
        downAt[id] = clockMs == null ? 0 : clockMs.getAsLong();
    }

    /** True when the lift of this finger is put off: a tap shorter than the hold. @thenHover: it hovers on afterwards. */
    private boolean holds(int id, boolean thenHover) {
        if (lifting[id]) {
            hoversOn[id] &= thenHover;      // a contact that is to go stays going
            return true;
        }
        if (later == null || moved[id]) {
            return false;
        }
        long left = TAP_HOLD_MS - (clockMs.getAsLong() - downAt[id]);
        if (left <= 0) {
            return false;
        }
        lifting[id] = true;
        hoversOn[id] = thenHover;
        int of = ++lift[id];
        later.post(() -> {
            if (lifting[id] && lift[id] == of) {
                finishLift(id);
            }
        }, left);
        return true;
    }

    private void finishLift(int id) {
        lifting[id] = false;
        if (hoversOn[id]) {
            hoverAgain(id);
        } else {
            gone(id);
        }
    }

    private void place(int id, int x, int y) {
        add(HostedInputLink.EV_ABS, HostedInputLink.ABS_MT_SLOT, id);
        if (x != lastX[id] || y != lastY[id]) {
            lastX[id] = x;
            lastY[id] = y;
            add(HostedInputLink.EV_ABS, HostedInputLink.ABS_MT_POSITION_X, x);
            add(HostedInputLink.EV_ABS, HostedInputLink.ABS_MT_POSITION_Y, y);
        }
    }

    /** A contact hovers at (x, y): it comes, or it moves; its own frame. Nothing while the slot touches. */
    void hover(int id, int x, int y) {
        if (!slotOk(id) || isDown(id) || lifting[id]) {
            return;
        }
        if (!down[id]) {
            begin(id, x, y);
            hover[id] = true;
            add(HostedInputLink.EV_ABS, HostedInputLink.ABS_MT_PRESSURE, HOVERING);
        } else if (x != lastX[id] || y != lastY[id]) {
            place(id, x, y);
        }
        endFrame();
    }

    /** The hovering contact touches at (x, y), the same contact. False when none hovers there. */
    boolean press(int id, int x, int y) {
        if (!isHovering(id)) {
            return false;
        }
        hover[id] = false;
        touches(id, x, y);
        place(id, x, y);
        add(HostedInputLink.EV_ABS, HostedInputLink.ABS_MT_PRESSURE, 0);
        if (downCount++ == 0) {
            add(HostedInputLink.EV_KEY, HostedInputLink.BTN_TOUCH, 1);
        }
        endFrame();
        return true;
    }

    /** A touching contact lifts and stays as a hovering one. */
    void release(int id) {
        if (!slotOk(id) || !down[id] || hover[id] || holds(id, true)) {
            return;
        }
        hoverAgain(id);
    }

    private void hoverAgain(int id) {
        hover[id] = true;
        add(HostedInputLink.EV_ABS, HostedInputLink.ABS_MT_SLOT, id);
        add(HostedInputLink.EV_ABS, HostedInputLink.ABS_MT_PRESSURE, HOVERING);
        if (--downCount == 0) {
            add(HostedInputLink.EV_KEY, HostedInputLink.BTN_TOUCH, 0);
        }
        endFrame();
    }

    /**
     * A finger moved: added to the frame being built, only when its position changed; the caller ends the frame
     * (endFrame) once every finger of the sample (and each batched history sample before it) is in. True when added.
     */
    boolean move(int id, int x, int y) {
        if (!isDown(id) || x == lastX[id] && y == lastY[id]) {
            return false;
        }
        lastX[id] = x;
        lastY[id] = y;
        moved[id] |= Math.hypot(x - fromX[id], y - fromY[id]) > TAP_SLOP;
        add(HostedInputLink.EV_ABS, HostedInputLink.ABS_MT_SLOT, id);
        add(HostedInputLink.EV_ABS, HostedInputLink.ABS_MT_POSITION_X, x);
        add(HostedInputLink.EV_ABS, HostedInputLink.ABS_MT_POSITION_Y, y);
        return true;
    }

    /** A finger up (ACTION_UP / ACTION_POINTER_UP), or a hovering contact gone: its own frame. */
    void up(int id) {
        if (!slotOk(id) || !down[id] || !hover[id] && holds(id, false)) {
            return;
        }
        gone(id);
    }

    private void gone(int id) {
        boolean touched = !hover[id];
        down[id] = hover[id] = false;
        add(HostedInputLink.EV_ABS, HostedInputLink.ABS_MT_SLOT, id);
        add(HostedInputLink.EV_ABS, HostedInputLink.ABS_MT_TRACKING_ID, -1);
        if (touched && --downCount == 0) {
            add(HostedInputLink.EV_KEY, HostedInputLink.BTN_TOUCH, 0);
        }
        endFrame();
    }

    /** ACTION_CANCEL: every finger up in one frame. */
    void cancelAll() {
        for (int id = 0; id < SLOTS; id++) {
            if (!down[id]) {
                continue;
            }
            down[id] = hover[id] = lifting[id] = false;
            add(HostedInputLink.EV_ABS, HostedInputLink.ABS_MT_SLOT, id);
            add(HostedInputLink.EV_ABS, HostedInputLink.ABS_MT_TRACKING_ID, -1);
        }
        if (downCount > 0) {
            add(HostedInputLink.EV_KEY, HostedInputLink.BTN_TOUCH, 0);
        }
        downCount = 0;
        endFrame();
    }

    /** A key (KEY_VOLUMEDOWN / KEY_VOLUMEUP / KEY_HOMEPAGE / KEY_POWER): press or release, each its own frame. */
    void key(int code, boolean press) {
        add(HostedInputLink.EV_KEY, code, press ? 1 : 0);
        endFrame();
    }

    /** visionOS's Digital Crown turned by @steps (positive: more immersion): one frame. */
    void crown(int steps) {
        if (steps != 0) {
            add(HostedInputLink.EV_KEY, HostedInputLink.KEY_CROWN, steps);
            endFrame();
        }
    }

    /**
     * A mouse as a pointer (xnuhost's mouse=1): its position in the frame's pixels, the buttons that changed (@changed,
     * 1 left, 2 right, 4 middle) with their state in @buttons, and the wheel's steps: one frame.
     */
    void pointer(int x, int y, int buttons, int changed, int wheel) {
        add(HostedInputLink.EV_ABS, HostedInputLink.ABS_X, x);
        add(HostedInputLink.EV_ABS, HostedInputLink.ABS_Y, y);
        for (int b = 0; b < 3; b++) {
            if ((changed & 1 << b) != 0) {
                add(HostedInputLink.EV_KEY, HostedInputLink.BTN_LEFT + b, buttons >> b & 1);
            }
        }
        if (wheel != 0) {
            add(HostedInputLink.EV_REL, HostedInputLink.REL_WHEEL, wheel);
        }
        endFrame();
    }

    /**
     * The wheel alone (EV_REL REL_WHEEL, no position, no button): one frame. Positive: the watch's list moves on down. On
     * watchOS the engine's wheel is the Digital Crown; a pointer position would steal touches there.
     */
    void wheel(int units) {
        if (units != 0) {
            add(HostedInputLink.EV_REL, HostedInputLink.REL_WHEEL, units);
            endFrame();
        }
    }

    /** A view coordinate in the frame's pixels, clamped to the frame (the view shows the whole frame). */
    static int map(float v, int frameSize, int viewSize) {
        int vs = Math.max(1, viewSize);
        return Math.max(0, Math.min(frameSize - 1, (int) (v * frameSize / vs)));
    }

    /** How near the picture's top or bottom a finger comes down to count as coming from the glass's edge. */
    static final float RIM_MM = 5f;

    /**
     * Where a finger that came down at view position @v (from the picture's start, as map takes it) goes down in the
     * frame: within @band view pixels of either end it is the end's own pixel, anywhere else map's. iOS opens Notification
     * Centre, Control Centre and Home only for a finger that enters at the glass's edge, and Android reports a finger's
     * first position some millimetres inside, so without this the pull from the top is a pull on what is under it. Only
     * the first position is moved: the moves after it are the finger's own.
     */
    static int mapDown(float v, int frameSize, int viewSize, float band) {
        int vs = Math.max(1, viewSize);
        if (band > 0f && band * 2f < vs) {
            if (v <= band) {
                return 0;
            }
            if (v >= vs - band) {
                return Math.max(0, frameSize - 1);
            }
        }
        return map(v, frameSize, viewSize);
    }

    /**
     * Where the frame stands in the view, {x, y, width, height}: the largest size that fits, centred, black bars beside or
     * above it. The same numbers as the drawing's (xhd_fit in cpp/xhd.c), so a touch meets what is under the finger: a Mac's
     * wide picture on an upright phone is a band in the middle of the view. Anything without a size: the whole view.
     */
    static int[] fit(int frameW, int frameH, int viewW, int viewH) {
        if (frameW <= 0 || frameH <= 0 || viewW <= 0 || viewH <= 0) {
            return new int[] {0, 0, viewW, viewH};
        }
        long w, h;
        if ((long) frameW * viewH <= (long) frameH * viewW) {
            h = viewH;
            w = ((long) frameW * viewH + frameH / 2) / frameH;
        } else {
            w = viewW;
            h = ((long) frameH * viewW + frameW / 2) / frameW;
        }
        w = Math.max(1, Math.min(viewW, w));
        h = Math.max(1, Math.min(viewH, h));
        return new int[] {(int) ((viewW - w) / 2), (int) ((viewH - h) / 2), (int) w, (int) h};
    }
}
