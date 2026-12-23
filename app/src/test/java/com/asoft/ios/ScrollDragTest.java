package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/** A scroll by touch: no finger may go down and come up again where a tap would be. */
public class ScrollDragTest {
    private static final int W = 1920, H = 1080, SLOP = H / 20;

    /** The touch events as the guest gets them: per finger where it went down and came up. */
    private static final class Glass implements HostedTouch.Sink {
        final List<String> said = new ArrayList<>();
        private final int[] x = new int[HostedTouch.SLOTS], y = new int[HostedTouch.SLOTS], downX = new int[HostedTouch.SLOTS],
                downY = new int[HostedTouch.SLOTS];
        private int slot;
        int downs, ups, taps, moves;

        @Override
        public void post(byte[] m) {
            // "XHI1", u32 count, u32 0, then u16 type, u16 code, i32 value
            java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(m).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            int n = b.getInt(4);
            int starting = -1, ending = -1;
            boolean moved = false;
            for (int i = 0; i < n; i++) {
                int at = 12 + 8 * i, type = b.getShort(at), code = b.getShort(at + 2), value = b.getInt(at + 4);
                if (type != HostedInputLink.EV_ABS) {
                    continue;
                }
                if (code == HostedInputLink.ABS_MT_SLOT) {
                    slot = value;
                } else if (code == HostedInputLink.ABS_MT_TRACKING_ID) {
                    if (value >= 0) {
                        starting = slot;
                    } else {
                        ending = slot;
                    }
                } else if (code == HostedInputLink.ABS_MT_POSITION_X) {
                    x[slot] = value;
                    moved = true;
                } else if (code == HostedInputLink.ABS_MT_POSITION_Y) {
                    y[slot] = value;
                    moved = true;
                }
            }
            if (starting >= 0) {
                downs++;
                downX[starting] = x[starting];
                downY[starting] = y[starting];
            } else if (ending >= 0) {
                ups++;
                if (Math.hypot(x[ending] - downX[ending], y[ending] - downY[ending]) <= SLOP) {
                    taps++;
                }
            } else if (moved) {
                moves++;
            }
        }
    }

    private final Glass glass = new Glass();
    private final HostedTouch touch = new HostedTouch(glass);
    private final List<Runnable> posted = new ArrayList<>();
    private final ScrollDrag drag = new ScrollDrag(touch, (r, ms) -> posted.add(r), 8);

    private void tick() {
        List<Runnable> now = new ArrayList<>(posted);
        posted.clear();
        now.forEach(Runnable::run);
    }

    private void settle() {
        for (int i = 0; i < 200 && !posted.isEmpty(); i++) {
            tick();
        }
        assertTrue("it ends by itself", posted.isEmpty());
        assertEquals("every finger came up", glass.downs, glass.ups);
        assertEquals("none of them a tap", 0, glass.taps);
    }

    private void push(double dx, double dy) {
        drag.travel(960, 540, dx, dy, W, H);
        tick();
    }

    @Test
    public void aTinyPushDoesNothing() {
        push(0, 9);
        push(0, 9);
        settle();
        assertEquals(0, glass.downs);
        // and it is forgotten: a second one later does not add up to a drag
        push(0, 60);
        settle();
        assertEquals(0, glass.downs);
    }

    @Test
    public void aShortFlickGoesDownThenPastTheSlop() {
        drag.travel(960, 540, 0, 70, W, H);
        assertEquals(1, glass.downs);
        assertEquals("down where it starts", 0, glass.moves);
        for (int i = 0; i < ScrollDrag.HOLD; i++) {
            tick();
        }
        assertEquals("then moved", 1, glass.moves);
        for (int i = ScrollDrag.HOLD; i < ScrollDrag.LEAST - 1; i++) {
            tick();
            assertEquals("held a while", 0, glass.ups);
        }
        settle();
        assertEquals(1, glass.downs);
    }

    @Test
    public void aLongPushIsOneDrag() {
        for (int i = 0; i < 30; i++) {
            push(0, 9);
        }
        assertEquals(1, glass.downs);
        assertEquals(0, glass.ups);
        settle();
    }

    @Test
    public void aSlowDriftNeverTaps() {
        for (int i = 0; i < 40; i++) {
            push(0, i % 3 == 0 ? 3 : 0.5);
            for (int k = 0; k < 4; k++) {
                tick();
            }
        }
        settle();
    }

    @Test
    public void thereAndBackEndsAwayFromWhereItStarted() {
        push(0, 200);
        push(0, -200);
        settle();
        assertEquals(1, glass.downs);
    }

    @Test
    public void releaseInTheMiddleAndAPinchDuringAScroll() {
        push(0, 70);
        drag.finish();                                       // before any tick
        settle();
        push(0, 70);
        push(0, -68);
        drag.finish();
        settle();
        assertEquals(2, glass.downs);
    }

    @Test
    public void pastTheEdgeANewDragTakesTheRest() {
        for (int i = 0; i < 40; i++) {
            push(0, 90);
        }
        settle();
        assertTrue(glass.downs > 1);
    }

    @Test
    public void theMouseWheelOfAVisionScreenIsSuchADrag() {
        HostedHardware h = new HostedHardware(touch, (r, ms) -> posted.add(r), false);
        h.vision();
        h.scroll(960, 540, 1, W, H);
        h.scroll(960, 540, 0.1f, W, H);
        settle();
        assertEquals(1, glass.downs);
        h.scroll(960, 540, 1, W, H);
        h.finishScroll();
        settle();
        assertEquals(2, glass.downs);
    }
}
