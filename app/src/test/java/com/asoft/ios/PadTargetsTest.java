package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The sensitivity page's targets (PadTargets). */
public class PadTargetsTest {
    @Test
    public void aPinchNearATargetHitsItOnce() {
        PadTargets t = new PadTargets();
        assertFalse(t.pinch(0.3, 0.5, 1.6));
        assertTrue(t.pinch(0.5 + PadTargets.RADIUS * 0.9, 0.5, 1.6));
        assertFalse(t.pinch(0.5, 0.5, 1.6));
        assertEquals(1, t.count());
        // the radius is a share of the width: down, it is that much more of the height
        assertTrue(t.pinch(0.12, 0.18 + PadTargets.RADIUS * 1.5, 1.6));
        assertFalse(t.pinch(0.88, 0.18 + PadTargets.RADIUS * 2, 1.6));
    }

    @Test
    public void allHitTheyAreThereAgain() {
        PadTargets t = new PadTargets();
        for (double[] at : PadTargets.AT) {
            assertTrue(t.pinch(at[0], at[1], 1.6));
        }
        assertEquals(0, t.count());
        t.scroll(1.5, -2);
        assertEquals(1.5, t.across, 0);
        assertEquals(-2, t.up, 0);
    }
}
