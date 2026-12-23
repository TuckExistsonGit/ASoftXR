package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** DuoTouch: a finger on the drawn book meets the frame pixel that is drawn under it, on both pages and both inner turns. */
public class DuoTouchTest {
    private static final float[][] AREAS = {{0, 110, 1440, 2300}, {100, 16, 2500, 1424}};

    /** Draws the frame's pixel (@fx, @fy) the way DuoPainter does and touches it; false when it does not show at this angle. */
    private static boolean roundTrip(float[] s, int panel, int turn, int w, int h, int fx, int fy) {
        float[] a = DuoTouch.toSeen(panel, turn, w, h), p = new float[2], seen = new float[2];
        float x = a[0] * (fx + 0.5f) + a[1] * (fy + 0.5f) + a[2], y = a[3] * (fx + 0.5f) + a[4] * (fy + 0.5f) + a[5];
        boolean outer = s[DuoGeometry.FX] > s[DuoGeometry.HX], left = panel == DuoGeometry.INNER && x < DuoGeometry.HALF_W;
        if (panel == DuoGeometry.COVER) {
            if (!outer) {
                return false;
            }
            DuoGeometry.leaf(s, DuoGeometry.COVER_U + x, DuoGeometry.COVER_V + y, p);
        } else if (left) {
            if (outer) {
                return false;
            }
            DuoGeometry.leaf(s, DuoGeometry.HALF_W - x, DuoGeometry.INNER_V + y, p);
        } else {
            p[0] = s[DuoGeometry.HX] + (x - DuoGeometry.HALF_W) * s[DuoGeometry.S];
            p[1] = s[DuoGeometry.TOP] + (DuoGeometry.INNER_V + y) * s[DuoGeometry.S];
        }
        assertTrue("on the glass", DuoTouch.seen(s, panel, p[0], p[1], false, seen));
        int[] at = DuoTouch.frame(panel, seen[0], seen[1], turn, w, h, 0);
        assertEquals(fx, at[0], 1);
        assertEquals(fy, at[1], 1);
        return true;
    }

    @Test
    public void bothPagesOfTheInnerScreenWithBothTurns() {
        float[] s = new float[DuoGeometry.SIZE];
        for (float[] a : AREAS) {
            for (float angle : new float[] {96, 110, 150, 180}) {
                DuoGeometry.at(angle, a[0], a[1], a[2], a[3], s);
                for (int turn : new int[] {1, 3}) {
                    for (int[] f : new int[][] {{3, 3}, {2003, 2849}, {1000, 200}, {1000, 2600}, {5, 2000}, {2000, 900}}) {
                        assertTrue(roundTrip(s, DuoGeometry.INNER, turn, 2007, 2853, f[0], f[1]));
                    }
                }
            }
        }
    }

    @Test
    public void theCoverOnTheLeaf() {
        float[] s = new float[DuoGeometry.SIZE];
        for (float angle : new float[] {0, 30, 60, 85}) {
            DuoGeometry.at(angle, 0, 110, 1440, 2300, s);
            for (int[] f : new int[][] {{3, 3}, {1394, 2030}, {700, 1000}}) {
                assertTrue(roundTrip(s, DuoGeometry.COVER, 0, 1398, 2034, f[0], f[1]));
            }
        }
    }

    @Test
    public void whatIsNotTheLitGlassIsNothing() {
        assertEquals(DuoGeometry.INNER, DuoTouch.target(95, DuoGeometry.COVER));
        assertEquals(DuoGeometry.COVER, DuoTouch.target(85, DuoGeometry.INNER));
        assertEquals(DuoGeometry.INNER, DuoTouch.target(90, DuoGeometry.INNER));
        assertEquals(DuoGeometry.COVER, DuoTouch.target(90, DuoGeometry.COVER));
        float[] s = new float[DuoGeometry.SIZE], to = new float[2];
        DuoGeometry.at(60, 0, 110, 1440, 2300, s);
        float y = s[DuoGeometry.TOP] + DuoGeometry.PAGE_H * s[DuoGeometry.S] / 2;
        // the leaf's cover face lies before the right page; beside it the page is free
        assertFalse(DuoTouch.seen(s, DuoGeometry.INNER, (s[DuoGeometry.HX] + s[DuoGeometry.FX]) / 2, y, false, to));
        float free = s[DuoGeometry.FX] + (s[DuoGeometry.HX] + DuoGeometry.HALF_W * s[DuoGeometry.S] - s[DuoGeometry.FX]) / 2;
        assertTrue(DuoTouch.seen(s, DuoGeometry.INNER, free, y, false, to));
        assertFalse(DuoTouch.seen(s, DuoGeometry.COVER, s[DuoGeometry.HX] - 30, y, false, to));
        // a finger that came down on the glass stays on its edge
        assertTrue(DuoTouch.seen(s, DuoGeometry.COVER, 5000, y, true, to));
        assertEquals(DuoGeometry.COVER_W - 1, to[0], 0.01f);
    }

    @Test
    public void aFingerNearTheBottomGoesToTheEdge() {
        int[] at = DuoTouch.frame(DuoGeometry.INNER, 1400, DuoGeometry.INNER_H - 10, 1, 2007, 2853, 40);
        assertEquals("the frame's right edge is the seen bottom", 2006, at[0]);
    }
}
