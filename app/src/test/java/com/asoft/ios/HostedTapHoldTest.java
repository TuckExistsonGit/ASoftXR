package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;

/** A tap too short for visionOS is held long enough (HostedTouch.holdTaps); a drag and a long press lift at once. */
public class HostedTapHoldTest {
    private static final long HOLD = HostedTouch.TAP_HOLD_MS;

    /** A step posted for later: when, and what. */
    private static final class Step {
        final long at;
        final Runnable run;

        Step(long at, Runnable run) {
            this.at = at;
            this.run = run;
        }
    }

    private final List<Step> steps = new ArrayList<>();
    /** The frames as words: "down 0", "up 0", "hover" (pressure -1), "press" (pressure 0), "move 0". */
    private final List<String> said = new ArrayList<>();
    private long now = 1000;
    private int touching;
    private HostedTouch touch;

    private void frame(byte[] m) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(m).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        int slot = -1;
        String word = null;
        for (int i = 0, n = b.getInt(4); i < n; i++) {
            int at = 12 + 8 * i, type = b.getShort(at), code = b.getShort(at + 2), value = b.getInt(at + 4);
            if (type == HostedInputLink.EV_KEY && code == HostedInputLink.BTN_TOUCH) {
                touching = value;
            }
            if (type != HostedInputLink.EV_ABS) {
                continue;
            }
            if (code == HostedInputLink.ABS_MT_SLOT) {
                slot = value;
            } else if (code == HostedInputLink.ABS_MT_TRACKING_ID) {
                word = value >= 0 ? "down" : "up";
            } else if (code == HostedInputLink.ABS_MT_PRESSURE) {
                word = value < 0 ? "hover" : "press";
            } else if (word == null) {
                word = "move";
            }
        }
        said.add(word + " " + slot);
    }

    @Before
    public void start() {
        touch = new HostedTouch(this::frame);
        touch.holdTaps((r, ms) -> steps.add(new Step(now + ms, r)), () -> now);
    }

    private void pass(long ms) {
        now += ms;
        for (Step s : new ArrayList<>(steps)) {
            if (s.at <= now) {
                steps.remove(s);
                s.run.run();
            }
        }
    }

    @Test
    public void aQuickTapIsHeld() {
        touch.down(0, 500, 500);
        pass(80);
        touch.up(0);
        assertEquals("[down 0]", said.toString());
        assertFalse("the finger is gone for the app", touch.isDown(0));
        assertEquals(1, touching);
        pass(HOLD - 81);
        assertEquals(1, said.size());
        pass(1);
        assertEquals("[down 0, up 0]", said.toString());
        assertEquals(0, touching);
    }

    @Test
    public void aLongPressAndADragLiftAtOnce() {
        touch.down(0, 500, 500);
        pass(HOLD);
        touch.up(0);
        assertEquals("[down 0, up 0]", said.toString());
        said.clear();
        touch.down(0, 500, 500);
        pass(30);
        assertTrue(touch.move(0, 500, 400));
        touch.endFrame();
        touch.up(0);
        assertEquals("[down 0, move 0, up 0]", said.toString());
        assertTrue(steps.isEmpty());
    }

    @Test
    public void aTrembleIsStillATap() {
        touch.down(0, 500, 500);
        pass(30);
        touch.move(0, 500 + HostedTouch.TAP_SLOP / 2, 500);
        touch.endFrame();
        touch.up(0);
        assertEquals("[down 0, move 0]", said.toString());
        pass(HOLD);
        assertEquals("[down 0, move 0, up 0]", said.toString());
    }

    @Test
    public void theNextTapEndsTheHeldOneFirst() {
        touch.down(0, 500, 500);
        pass(50);
        touch.up(0);
        pass(50);
        touch.down(0, 900, 500);
        assertEquals("[down 0, up 0, down 0]", said.toString());
        pass(HOLD - 100);                       // the first tap's step: not the second's lift
        assertTrue(touch.isDown(0));
        touch.up(0);
        pass(HOLD);
        assertEquals("[down 0, up 0, down 0, up 0]", said.toString());
    }

    /** A controller's quick pinch on the hovering contact: it presses, is held, and hovers on. */
    @Test
    public void aQuickPinchOnAHoverIsHeldAndHoversOn() {
        touch.hover(7, 500, 500);
        assertTrue(touch.press(7, 500, 500));
        pass(60);
        touch.release(7);
        touch.hover(7, 700, 500);               // the ring moves on: not while the tap is held
        assertEquals("[hover 7, press 7]", said.toString());
        pass(HOLD);
        assertEquals("[hover 7, press 7, hover 7]", said.toString());
        assertTrue(touch.isHovering(7));
        assertEquals(0, touching);
    }

    @Test
    public void everythingLiftedAtOnceLeavesNothingBehind() {
        touch.down(0, 500, 500);
        pass(50);
        touch.up(0);
        touch.cancelAll();
        assertEquals("[down 0, up 0]", said.toString());
        pass(HOLD);
        assertEquals(2, said.size());
        assertEquals(0, touching);
    }

    /** Every other guest: a lift goes at once. */
    @Test
    public void withoutTheHoldNothingWaits() {
        HostedTouch plain = new HostedTouch(this::frame);
        plain.down(0, 1, 1);
        plain.up(0);
        assertEquals("[down 0, up 0]", said.toString());
    }
}
