package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Walking with a controller: the way by the view, the speed, the limit. */
public class PadWalkTest {
    private static PadWalk walk(double right, double ahead, double fx, double fz, double seconds, int hz) {
        PadWalk w = new PadWalk();
        for (int i = 0; i < Math.round(seconds * hz); i++) {
            w.step(right, ahead, false, fx, fz, 1.0 / hz);
        }
        return w;
    }

    @Test
    public void theViewSaysTheWay() {
        PadWalk ahead = walk(0, 1, 0, -1, 1, 60);
        assertEquals(0, ahead.x, 1e-9);
        assertEquals(-(1.2 - 1.2 * 0.25 / 2), ahead.z, 0.01);        // a quarter second to full speed
        PadWalk right = walk(1, 0, 0, -1, 1, 60);
        assertEquals(-ahead.z, right.x, 1e-9);
        assertEquals(0, right.z, 1e-9);
        PadWalk turned = walk(0, 1, -1, 0, 1, 60);                  // looking left
        assertEquals(ahead.z, turned.x, 1e-9);
        PadWalk back = walk(0, -1, 0, -1, 1, 60);
        assertEquals(-ahead.z, back.z, 1e-9);
    }

    @Test
    public void diagonalIsNotFaster() {
        PadWalk d = walk(1, 1, 0, -1, 1, 60), a = walk(0, 1, 0, -1, 1, 60);
        assertEquals(Math.abs(a.z), Math.hypot(d.x, d.z), 1e-6);
    }

    @Test
    public void anyFrameRate() {
        PadWalk slow = walk(0.3, 1, 0, -1, 2, 30), fast = walk(0.3, 1, 0, -1, 2, 250);
        assertEquals(slow.x, fast.x, 0.01);
        assertEquals(slow.z, fast.z, 0.01);
    }

    @Test
    public void theLimit() {
        PadWalk w = walk(0, 1, 0, -1, 30, 60);
        assertEquals(-PadWalk.LIMIT, w.z, 1e-6);
        for (int i = 0; i < 60; i++) {
            w.step(1, 1, false, 0, -1, 1.0 / 60);
        }
        assertEquals("slides along the edge", PadWalk.LIMIT, Math.hypot(w.x, w.z), 1e-6);
        assertTrue(w.x > 0.5);
    }

    @Test
    public void fadesAndResets() {
        PadWalk w = walk(0, 1, 0, -1, 2, 60);
        double at = w.z;
        assertTrue(w.fade(0.1));
        assertEquals(at + 0.15, w.z, 1e-9);
        while (w.fade(0.1)) {
            assertTrue(w.z <= 0);
        }
        assertEquals(0, w.z, 0);
        w.step(0, 1, false, 0, -1, 0.1);
        assertTrue(w.reset());
        assertEquals(false, w.moving() || w.away());
    }

    @Test
    public void theWayAheadOfAPose() {
        double[] level = PadWalk.ahead(new double[] {1, 0, 0, 0});
        assertEquals(0, level[0], 1e-9);
        assertEquals(-1, level[1], 1e-9);
        double[] left = PadWalk.ahead(PadTurn.quaternion(Math.PI / 2, 0));
        assertEquals(-1, left[0], 1e-9);
        double[] down = PadWalk.ahead(PadTurn.quaternion(Math.PI / 2, -Math.toRadians(89)));
        assertTrue("the heading stays when looking down", down[0] < 0 && Math.abs(down[1]) < 1e-6);
    }
}
