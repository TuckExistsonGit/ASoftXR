package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PadPointerTest {
    @Test
    public void deadZoneAndCurve() {
        PadPointer p = new PadPointer();
        assertEquals(0, p.stick(0.12, -0.12, 0.05), 0);
        assertEquals(0.5, p.u, 0);
        assertEquals(0.5, p.v, 0);
        assertEquals(0, PadPointer.curve(PadPointer.DEAD), 0);
        assertEquals(1, PadPointer.curve(1), 1e-12);
        double last = 0;
        for (double m = 0.2; m <= 1; m += 0.05) {
            assertTrue(PadPointer.curve(m) > last);
            last = PadPointer.curve(m);
        }
        // soft near the middle: half a deflection is well under half the speed
        assertTrue(PadPointer.curve(0.59) < 0.3);
    }

    @Test
    public void fullDeflectionIsTheSpeedAndAsFastDownAsAcross() {
        PadPointer p = new PadPointer();
        for (int i = 0; i < 5; i++) {
            p.stick(1, 0, 0.1);
        }
        assertEquals(0.5 + 0.55 * 0.5, p.u, 1e-9);
        p.middle();
        p.stick(0, 1, 0.1);
        assertEquals(0.5 + 0.55 * 0.1 * 16 / 9, p.v, 1e-9);
    }

    @Test
    public void howOftenItIsAskedChangesNothing() {
        PadPointer a = new PadPointer(), b = new PadPointer();
        for (int i = 0; i < 30; i++) {
            a.stick(0.6, -0.3, 1 / 60.0);
        }
        for (int i = 0; i < 125; i++) {
            b.stick(0.6, -0.3, 1 / 250.0);
        }
        assertEquals(a.u, b.u, 1e-9);
        assertEquals(a.v, b.v, 1e-9);
        assertTrue(a.u > 0.5 && a.v < 0.5);
    }

    @Test
    public void keptOnThePictureAndTellsWhatWentPast() {
        PadPointer p = new PadPointer();
        assertEquals(0.3, p.move(0.8, 2), 1e-9);
        assertEquals(1, p.u, 0);
        assertEquals(1, p.v, 0);
        assertEquals(-0.2, p.move(-1.2, -3), 1e-9);
        assertEquals(0, p.u, 0);
        assertEquals(0, p.v, 0);
    }

    @Test
    public void aStallIsNotAJump() {
        PadPointer p = new PadPointer();
        p.stick(1, 0, 30);
        assertEquals(0.5 + 0.55 * PadPointer.MAX_STEP_S, p.u, 1e-9);
    }
}
