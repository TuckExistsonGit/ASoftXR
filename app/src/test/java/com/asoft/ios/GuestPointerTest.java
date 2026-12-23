package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/** The guest's pointer as the app sends it, read the way the guest's kernel reads it (hid/OneiOSPointerQueue.inc). */
public class GuestPointerTest {
    private static final class Kernel implements GuestPointer.Out {
        final List<int[]> frames = new ArrayList<>();
        int x = 960, y = 540, moved, movedY, wheel, pan, buttons;

        public void point(int px, int py, int held, float notches) {
            frames.add(new int[] {px, py, held, (int) notches});
            // positions on 0..32767, a step of more than 8192 is no motion (the engine scales by size - 1)
            long ax = Math.abs(px - x) * 32767L / 1919, ay = Math.abs(py - y) * 32767L / 1079;
            if (ax <= 8192 && ay <= 8192) {
                moved += px - x;
                movedY += py - y;
            }
            x = px;
            y = py;
            buttons = held & 3;
            if ((held & 4) != 0) {
                pan += (int) notches;
            } else {
                wheel += (int) notches;
            }
        }
    }

    private final Kernel kernel = new Kernel();
    private final GuestPointer pointer = new GuestPointer(kernel);

    private void frames() {
        for (int i = 0; i < 100 && pointer.pending(); i++) {
            pointer.flush();
        }
    }

    @Test
    public void allTheMotionArrivesPastAnyEdge() {
        for (int i = 0; i < 500; i++) {
            pointer.move(37, -23);
            pointer.flush();
        }
        assertEquals(500 * 37, kernel.moved);
        assertEquals(-500 * 23, kernel.movedY);
        for (int[] f : kernel.frames) {
            assertTrue(f[0] >= 0 && f[0] < 1920 && f[1] >= 0 && f[1] < 1080);
        }
        for (int i = 0; i < 500; i++) {
            pointer.move(-61, 53);
            pointer.flush();
        }
        assertEquals(500 * 37 - 500 * 61, kernel.moved);
        assertEquals(-500 * 23 + 500 * 53, kernel.movedY);
    }

    @Test
    public void theNewestPlaceWinsOncePerFrame() {
        for (int i = 0; i < 10; i++) {
            pointer.move(10, 0);
        }
        assertTrue(kernel.frames.isEmpty());
        pointer.flush();
        assertEquals(1, kernel.frames.size());
        assertEquals(100, kernel.moved);
        assertFalse(pointer.pending());
    }

    @Test
    public void partsOfAPixelAddUp() {
        for (int i = 0; i < 100; i++) {
            pointer.move(0.3, 0);
            pointer.flush();
        }
        assertEquals(30, kernel.moved, 1);
    }

    @Test
    public void aClickComesAfterTheMotionBeforeIt() {
        pointer.move(50, 0);
        pointer.button(true);
        assertEquals(2, kernel.frames.size());
        assertEquals(0, kernel.frames.get(0)[2]);
        assertEquals(1, kernel.frames.get(1)[2]);
        pointer.button(true);
        pointer.move(40, 0);
        frames();
        assertEquals("a drag", 1, kernel.buttons);
        pointer.release();
        assertEquals(0, kernel.buttons);
        assertEquals(90, kernel.moved);
    }

    @Test
    public void theWheelBothWays() {
        pointer.scroll(0, 0.5);
        assertFalse(pointer.pending());
        pointer.scroll(0, 0.6);
        pointer.scroll(-2, 0);
        frames();
        assertEquals(1, kernel.wheel);
        assertEquals(-2, kernel.pan);
        assertEquals("the sideways marker is let go", 0, kernel.frames.get(kernel.frames.size() - 1)[2]);
    }
}
