package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PadTurnTest {
    @Test
    public void smoothTurnToTheRightIsAYawToTheRight() {
        PadTurn t = new PadTurn();
        for (int i = 0; i < 10; i++) {
            t.stick(1, 0.1);
        }
        assertEquals(-Math.PI / 2, t.yaw, 1e-9);
        assertFalse(t.stick(0.1, 0.1));
        double[] q = PadTurn.quaternion(t.yaw, 0);
        assertEquals(Math.cos(Math.PI / 4), q[0], 1e-9);
        assertEquals(-Math.sin(Math.PI / 4), q[2], 1e-9);
    }

    @Test
    public void stepsOfThirtyDegreesOnceAPush() {
        PadTurn t = new PadTurn();
        t.steps = true;
        assertFalse(t.stick(0.5, 0.01));
        assertTrue(t.stick(0.9, 0.01));
        assertFalse(t.stick(1, 0.01));
        assertFalse(t.stick(0.5, 0.01));          // not back far enough
        assertFalse(t.stick(0.9, 0.01));
        assertFalse(t.stick(0, 0.01));
        assertTrue(t.stick(0.9, 0.01));
        assertEquals(-Math.toRadians(60), t.yaw, 1e-9);
    }

    @Test
    public void tiltStopsAtItsLimitsAndUpLooksUp() {
        PadTurn t = new PadTurn();
        for (int i = 0; i < 50; i++) {
            t.tilt(-1, 0.1);
        }
        assertEquals(PadTurn.MAX_PITCH, t.pitch, 1e-12);
        assertTrue("x is positive looking up", PadTurn.quaternion(0, t.pitch)[1] > 0);
        assertTrue(t.reset());
        assertEquals(0, t.pitch, 0);
        assertFalse(t.reset());
    }

    @Test
    public void pushingPastTheEdge() {
        PadTurn t = new PadTurn();
        t.push(0.5);
        assertEquals(-Math.PI / 4, t.yaw, 1e-9);
        t.reset();
        t.steps = true;
        assertFalse(t.push(-0.1));
        assertFalse(t.push(-0.1));
        assertTrue(t.push(-0.1));
        assertEquals(Math.toRadians(30), t.yaw, 1e-9);
    }
}
