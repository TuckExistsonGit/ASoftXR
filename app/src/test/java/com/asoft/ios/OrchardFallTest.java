package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The fallen apples (OrchardFall) and the shake that brings them down (OrchardShake). */
public class OrchardFallTest {
    private static final float R = 178f, HALF = 1200f, FLOOR = 1400f;

    private static OrchardFall six() {
        OrchardFall f = new OrchardFall(6, R);
        f.box(HALF, FLOOR);
        for (int i = 0; i < 6; i++) {
            f.drop(i, (i - 2.5f) * 200, -400 - 40 * i, i % 2 == 0 ? 300 : -300);
        }
        return f;
    }

    private static void run(OrchardFall f, double seconds, float gx, float gy) {
        for (int i = 0; i < seconds * 60; i++) {
            f.step(1 / 60f, gx, gy);
            for (int k = 0; k < f.x.length; k++) {
                assertTrue(!Float.isNaN(f.x[k]) && !Float.isNaN(f.turn[k]));
                assertTrue(Math.abs(f.x[k]) <= HALF - R + 0.01f);
                assertTrue(f.y[k] <= FLOOR - R + 0.01f);
            }
        }
    }

    private static void apart(OrchardFall f) {
        for (int i = 0; i < f.x.length; i++) {
            for (int j = i + 1; j < f.x.length; j++) {
                double d = Math.hypot(f.x[i] - f.x[j], f.y[i] - f.y[j]);
                assertTrue(i + " and " + j + ": " + d, d > 2 * R * 0.93);
            }
        }
    }

    @Test
    public void theyFallKnockAndComeToRestUpright() {
        OrchardFall f = six();
        run(f, 1, 0, 1);
        assertTrue(f.knock() > 1000);
        run(f, 8, 0, 1);
        f.knock();
        float[] was = f.x.clone();
        run(f, 1, 0, 1);
        apart(f);
        for (int i = 0; i < 6; i++) {
            assertEquals(was[i], f.x[i], 3f);
            assertEquals("turn " + i, 1, Math.cos(f.turn[i]), 0.02);
        }
        assertTrue(f.knock() < 260);
    }

    @Test
    public void noneStaysOnTopOfASingleOther() {
        OrchardFall f = new OrchardFall(2, R);
        f.box(HALF, FLOOR);
        f.lay(0, 0, 1);
        f.drop(1, 30, 400, 0);
        run(f, 5, 0, 1);
        assertEquals(FLOOR - R, f.y[0], 1f);
        assertEquals(FLOOR - R, f.y[1], 1f);
        apart(f);
    }

    @Test
    public void aLeanRollsThemToThatSideAndASmallOneDoesNot() {
        OrchardFall f = new OrchardFall(1, R);
        f.box(HALF, FLOOR);
        f.lay(0, 0, 1);
        run(f, 2, 0.05f, 1);
        assertEquals(0, f.x[0], 1f);
        run(f, 4, 0.4f, 0.9f);
        assertEquals(HALF - R, f.x[0], 30f);
    }

    @Test
    public void shakenHardTheyStayInTheBox() {
        OrchardFall f = six();
        for (int i = 0; i < 40; i++) {
            run(f, 0.06, i % 2 == 0 ? 3 : -3, i % 3 == 0 ? -3 : 3);
        }
        run(f, 9, 0, 1);
        apart(f);
    }

    @Test
    public void aHeldAppleFollowsTheFingerAndIsThrown() {
        OrchardFall f = new OrchardFall(2, R);
        f.box(HALF, FLOOR);
        f.lay(0, 0, 2);
        f.lay(1, 1, 2);
        f.hold(0, -600, 0);
        run(f, 1, 0, 1);
        assertEquals(-600, f.x[0], 5f);
        assertEquals(0, f.y[0], 5f);
        f.hold(0, 300, -400);
        run(f, 0.05, 0, 1);
        f.letGo();
        assertTrue(f.vx[0] > 1000);
        run(f, 6, 0, 1);
        apart(f);
    }

    @Test
    public void laidThemselvesTheyFitTheRow() {
        OrchardFall f = new OrchardFall(6, R);
        f.box(HALF, FLOOR);
        for (int i = 0; i < 6; i++) {
            f.lay(i, i, 6);
            assertTrue(f.fallen(i));
            assertTrue(Math.abs(f.x[i]) <= HALF - R + 0.01f);
        }
        apart(f);
    }

    @Test
    public void threeSwingsAreAShake() {
        OrchardShake s = new OrchardShake();
        boolean shaken = false;
        for (int t = 0; t < 1000; t += 20) {
            assertFalse(s.feed(t, 0, 9.8f, 0));
        }
        assertEquals(1f, s.downY(), 0.05f);
        for (int t = 1000; t < 2000; t += 20) {
            shaken |= s.feed(t, (float) (18 * Math.sin((t - 1000) * 2 * Math.PI / 250)), 9.8f, 0);
        }
        assertTrue(shaken);
    }

    @Test
    public void aKnockAndASlowTurnAreNone() {
        OrchardShake s = new OrchardShake();
        for (int t = 0; t < 1000; t += 20) {
            assertFalse(s.feed(t, 0, 9.8f, 0));
        }
        assertFalse(s.feed(1000, 0, 32f, 0));
        assertFalse(s.feed(1020, 0, -4f, 0));
        for (int t = 1040; t < 6000; t += 20) {
            double a = Math.min(1.2, (t - 1040) / 2500.0);
            assertFalse(s.feed(t, (float) (-9.8 * Math.sin(a)), (float) (9.8 * Math.cos(a)), 0));
        }
        // leaned to the right the pull goes there; the floor stays the floor
        assertTrue(s.downX() > 0.8f);
        assertTrue(s.downY() >= 0.35f);
    }
}
