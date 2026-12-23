package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PadAirTest {
    @Test
    public void restFindsTheDriftAndTakesItOff() {
        PadAir a = new PadAir();
        double moved = 0;
        for (int i = 0; i < 200; i++) {              // 2 s still, with a drift and a little noise
            double[] r = a.sample(0.06 + (i % 2) * 0.004, -0.05, 0.01);
            if (i > 80) {
                moved += Math.abs(r[0]) + Math.abs(r[1]);
            }
        }
        assertEquals(0, moved, 0);
        double[] r = a.sample(1.06, -0.05, 0.01);    // a turn to the left
        assertTrue(r[0] > 0.9);
        assertEquals(0, r[1], 0);
    }

    @Test
    public void aSteadyTurnIsNotTakenForRest() {
        PadAir a = new PadAir();
        double[] r = null;
        for (int i = 0; i < 300; i++) {
            r = a.sample(0.5, 0, 0.01);
        }
        assertTrue(r[0] > 0.4);
    }
}
