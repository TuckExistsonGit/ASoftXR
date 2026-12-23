package com.asoft.ios;

/**
 * visionOS's own pointer, driven through xnuhost's pointer device (mouse=1, a guest whose kernel takes it: session/mouse).
 * The guest has a relative mouse: its kernel reads the CHANGE of the position sent here, so the position is only a carrier.
 * Motion adds up between two frames of the display (the newest place wins), and before the position reaches an edge it is
 * brought back to the other side in a frame of its own: the kernel takes a step of more than a quarter of the range as such a
 * move, not as motion. A wheel sideways is the middle button held around it (the device has no second wheel). No Android in here
 * (GuestPointerTest).
 */
final class GuestPointer {
    /** HostedHardware.point. */
    interface Out {
        void point(int x, int y, int buttons, float notches);
    }

    /** The guest's left button. */
    static final int LEFT = 1;
    private static final int SIDEWAYS = 4;
    /** The most of the frame one step carries, and how close to an edge the carrier goes. */
    private static final double STEP = 0.2, MARGIN = 0.1;

    private final Out out;
    private int width = 1920, height = 1080, buttons;
    private double x = 960, y = 540, dx, dy, wheel, pan;

    GuestPointer(Out out) {
        this.out = out;
    }

    /** The frame's size; the position starts in its middle, as xnuhost's does. */
    void size(int w, int h) {
        if (w > 0 && h > 0 && (w != width || h != height)) {
            width = w;
            height = h;
            x = w / 2;
            y = h / 2;
        }
    }

    int width() {
        return width;
    }

    /** Moved by (@du, @dv) frame pixels, right and down. */
    void move(double du, double dv) {
        // never more than a picture's width waits
        dx = Math.max(-width, Math.min(width, dx + du));
        dy = Math.max(-height, Math.min(height, dy + dv));
    }

    /** Wheel notches: @across positive to the right, @up positive towards the top. */
    void scroll(double across, double up) {
        pan = Math.max(-20, Math.min(20, pan + across));
        wheel = Math.max(-20, Math.min(20, wheel + up));
    }

    /** The left button: what moved before it goes first. */
    void button(boolean down) {
        if (down == (buttons != 0)) {
            return;
        }
        flush();
        buttons = down ? LEFT : 0;
        send(0);
    }

    boolean pressed() {
        return buttons != 0;
    }

    /** Something waits for the next frame of the display. */
    boolean pending() {
        return Math.abs(dx) >= 1 || Math.abs(dy) >= 1 || (int) wheel != 0 || (int) pan != 0;
    }

    /** Once a frame of the display: what has added up. */
    void flush() {
        double sx = Math.max(-STEP * width, Math.min(STEP * width, dx)), sy = Math.max(-STEP * height, Math.min(STEP * height, dy));
        if (Math.abs(dx) >= 1 || Math.abs(dy) >= 1) {
            boolean backX = x + sx < MARGIN * width || x + sx > (1 - MARGIN) * width;
            boolean backY = y + sy < MARGIN * height || y + sy > (1 - MARGIN) * height;
            if (backX || backY) {
                if (backX) {
                    x = sx > 0 ? MARGIN * width : (1 - MARGIN) * width;
                }
                if (backY) {
                    y = sy > 0 ? MARGIN * height : (1 - MARGIN) * height;
                }
                send(0);
            }
            x += sx;
            y += sy;
            dx -= sx;
            dy -= sy;
            send(0);
        }
        int up = (int) wheel, across = (int) pan;
        wheel -= up;
        pan -= across;
        if (up != 0) {
            send(up);
        }
        if (across != 0) {
            out.point(px(), py(), buttons | SIDEWAYS, across);
            send(0);
        }
    }

    /** The screen is left: the button up, nothing waits. */
    void release() {
        dx = dy = wheel = pan = 0;
        button(false);
    }

    private int px() {
        return (int) Math.round(x);
    }

    private int py() {
        return (int) Math.round(y);
    }

    private void send(int notches) {
        out.point(px(), py(), buttons, notches);
    }
}
