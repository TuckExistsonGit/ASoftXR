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
        PadWalk ahead = walk(0, 1, 0, -1, 0.4, 60);
        assertEquals(0, ahead.x, 1e-9);
        assertEquals(-(1.2 * 0.4 - 1.2 * 0.25 / 2), ahead.z, 0.01);        // a quarter second to full speed
        PadWalk right = walk(1, 0, 0, -1, 0.4, 60);
        assertEquals(-ahead.z, right.x, 1e-9);
        assertEquals(0, right.z, 1e-9);
        PadWalk turned = walk(0, 1, -1, 0, 0.4, 60);                  // looking left
        assertEquals(ahead.z, turned.x, 1e-9);
        PadWalk back = walk(0, -1, 0, -1, 0.4, 60);
        assertEquals(-ahead.z, back.z, 1e-9);
    }

    @Test
    public void diagonalIsNotFaster() {
        PadWalk d = walk(1, 1, 0, -1, 0.4, 60), a = walk(0, 1, 0, -1, 0.4, 60);
        assertEquals(Math.abs(a.z), Math.hypot(d.x, d.z), 1e-6);
    }

    @Test
    public void anyFrameRate() {
        PadWalk slow = walk(-0.3, 1, 0, -1, 2, 30), fast = walk(-0.3, 1, 0, -1, 2, 250);
        assertEquals(slow.x, fast.x, 0.01);
        assertEquals(slow.z, fast.z, 0.01);
    }

    /** How far the head gets in 30 s of one push, looking ahead. */
    private static PadWalk far(double right, double ahead) {
        return walk(right, ahead, 0, -1, 30, 60);
    }

    @Test
    public void theRoomsWallsStopTheHead() {
        // the living room from where the head starts: the television's wall far ahead, the wall behind near
        assertEquals(-5.42 + PadWalk.MARGIN, far(0, 1).z, 1e-6);
        assertTrue(far(0, 1).z < -3);
        assertEquals(0.66 - PadWalk.MARGIN, far(0, -1).z, 1e-6);
        assertEquals(0.79 - PadWalk.MARGIN, far(1, 0).x, 1e-6);
        assertEquals(-2.23 + PadWalk.MARGIN, far(-1, 0).x, 0.01);      // round the step in that wall
    }

    @Test
    public void alongAWallTheHeadSlides() {
        PadWalk w = far(0, 1);
        for (int i = 0; i < 90; i++) {
            w.step(1, 1, false, 0, -1, 1.0 / 60);
        }
        assertEquals(-5.42 + PadWalk.MARGIN, w.z, 1e-6);
        assertTrue(w.x > 0.8);
    }

    /** Whatever is pushed, however long and fast: never nearer a wall than the margin, never outside. */
    @Test
    public void noWayOutOfTheRoom() {
        java.util.Random r = new java.util.Random(1);
        PadWalk w = new PadWalk();
        double right = 0, ahead = 0;
        for (int i = 0; i < 60_000; i++) {
            if (i % 90 == 0) {
                right = r.nextInt(3) - 1;
                ahead = r.nextInt(3) - 1;
            }
            w.step(right, ahead, true, 0, -1, 1.0 / 30);
            boolean inside = false;
            double near = 1e9;
            for (int k = 0; k < PadWalk.ROOM.length; k++) {
                double[] a = PadWalk.ROOM[k], b = PadWalk.ROOM[(k + 1) % PadWalk.ROOM.length];
                if (a[1] > w.z != b[1] > w.z && w.x < a[0] + (w.z - a[1]) * (b[0] - a[0]) / (b[1] - a[1])) {
                    inside = !inside;
                }
                double ex = b[0] - a[0], ez = b[1] - a[1];
                double s = Math.max(0, Math.min(1, ((w.x - a[0]) * ex + (w.z - a[1]) * ez) / (ex * ex + ez * ez)));
                near = Math.min(near, Math.hypot(w.x - a[0] - s * ex, w.z - a[1] - s * ez));
            }
            assertTrue(inside);
            assertTrue(w.x + " " + w.z, near > PadWalk.MARGIN - 0.005);
        }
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
