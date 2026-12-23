package com.asoft.ios;

/**
 * A scroll as a finger's drag, for a visionOS whose kernel takes no pointer. A finger that goes down and comes up again about
 * where it was is a tap, so this finger never does: it goes down only when the travel asked for is past the guest's tap
 * distance, rests there for {@link #HOLD} ticks so
 * that the guest sees where it began, follows as one long drag while more is asked, and comes up only away from
 * where it went down. No Android in here (ScrollDragTest). UI thread only.
 */
final class ScrollDrag {
    static final long TICK_MS = 16;
    /** Ticks without more travel after which the drag ends; the least ticks a finger is down. */
    static final int QUIET = 10, LEAST = 6;
    /** Ticks the finger rests where it went down before it moves: a down and a move in one moment may reach the guest as one. */
    static final int HOLD = 3;

    private final HostedTouch touch;
    private final HostedHardware.Later later;
    private final int slot;
    private int width, height, downX, downY, x, y, quiet, age;
    private double pendX, pendY, lastX, lastY;
    private boolean down, ticking, ending;

    ScrollDrag(HostedTouch touch, HostedHardware.Later later, int slot) {
        this.touch = touch;
        this.later = later;
        this.slot = slot;
    }

    /** The travel from which a finger goes down, and the least it comes up from where it went down: 1/16 of the height. */
    static int least(int height) {
        return Math.max(2, height / 16);
    }

    boolean down() {
        return down;
    }

    /** The finger is to travel (@dx, @dy) more pixels; it starts at (@atX, @atY) of a @w x @h frame, or near it where there is no room. */
    void travel(int atX, int atY, double dx, double dy, int w, int h) {
        if (w <= 0 || h <= 0 || dx == 0 && dy == 0) {
            return;
        }
        width = w;
        height = h;
        quiet = 0;
        pendX += dx;
        pendY += dy;
        lastX = dx;
        lastY = dy;
        if (ending) {
            return;             // this drag is on its way up: the travel is the next one's
        }
        if (down) {
            if (age >= HOLD) {
                follow();
            }
        } else if (Math.hypot(pendX, pendY) >= least(h)) {
            start(atX, atY);
        }
        tick();
    }

    private void start(int atX, int atY) {
        // room for a quarter of the picture the way it goes
        downX = room(atX, pendX, width);
        downY = room(atY, pendY, height);
        x = downX;
        y = downY;
        touch.down(slot, x, y);
        if (!touch.isDown(slot)) {
            return;
        }
        down = true;
        age = 0;
        touch.endFrame();
    }

    private static int room(int at, double way, int size) {
        int quarter = size / 4;
        int to = way > 0 ? Math.min(at, size - 1 - quarter) : way < 0 ? Math.max(at, quarter) : at;
        return Math.max(0, Math.min(size - 1, to));
    }

    /** As far as the picture lets; what is left over is the next drag's. */
    private void follow() {
        int toX = (int) Math.max(0, Math.min(width - 1, x + Math.round(pendX)));
        int toY = (int) Math.max(0, Math.min(height - 1, y + Math.round(pendY)));
        pendX -= toX - x;
        pendY -= toY - y;
        move(toX, toY);
        if (Math.abs(pendX) >= 1 || Math.abs(pendY) >= 1) {
            ending = true;      // at the picture's edge
        }
    }

    private void move(int toX, int toY) {
        x = toX;
        y = toY;
        if (touch.move(slot, x, y)) {
            touch.endFrame();
        }
    }

    /** Far enough from where it went down to come up without being a tap: moves there if not. True when it was already. */
    private boolean away() {
        int need = least(height);
        double far = Math.hypot(x - downX, y - downY);
        if (far >= need) {
            return true;
        }
        double ux = lastX, uy = lastY, l = Math.hypot(ux, uy);
        if (far >= 1) {
            ux = x - downX;
            uy = y - downY;
            l = far;
        }
        ux /= l;
        uy /= l;
        int toX = (int) Math.round(downX + ux * (need + 1)), toY = (int) Math.round(downY + uy * (need + 1));
        if (toX < 0 || toX >= width || toY < 0 || toY >= height) {
            toX = (int) Math.round(downX - ux * (need + 1));
            toY = (int) Math.round(downY - uy * (need + 1));
        }
        move(Math.max(0, Math.min(width - 1, toX)), Math.max(0, Math.min(height - 1, toY)));
        return false;
    }

    private void lift() {
        touch.up(slot);
        down = false;
        ending = false;
    }

    /** Now: a pinch comes, or the screen is left. */
    void finish() {
        pendX = pendY = 0;
        if (down) {
            away();
            lift();
        }
    }

    private void tick() {
        if (ticking) {
            return;
        }
        ticking = true;
        later.post(this::ticked, TICK_MS);
    }

    private void ticked() {
        ticking = false;
        quiet++;
        if (down) {
            if (++age == HOLD) {
                follow();
            }
            if ((ending || quiet >= QUIET) && age >= LEAST && away()) {
                lift();
                if (quiet >= QUIET) {
                    pendX = pendY = 0;
                } else if (Math.hypot(pendX, pendY) >= least(height)) {
                    start(width / 2, height / 2);
                }
            }
        } else if (quiet >= QUIET) {
            pendX = pendY = 0;          // too little to be a drag: nothing happens
        }
        if (down || pendX != 0 || pendY != 0) {
            tick();
        }
    }
}
