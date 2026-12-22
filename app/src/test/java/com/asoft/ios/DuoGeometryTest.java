package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** DuoGeometry: the drawn Duo stays in its area, its picture keeps the panel's shape, and the way from closed to flat has no jump. */
public class DuoGeometryTest {
    /** Body areas as phones have them: upright, sideways, a nearly square one. */
    private static final float[][] AREAS = {{0, 110, 1440, 2300}, {100, 16, 2500, 1424}, {0, 0, 1080, 1100}};

    @Test
    public void everythingStaysInTheAreaAtEveryAngle() {
        float[] s = new float[DuoGeometry.SIZE], p = new float[4];
        for (float[] a : AREAS) {
            for (int panel = 0; panel < 2; panel++) {
                for (int angle = 0; angle <= 180; angle++) {
                    DuoGeometry.at(panel, angle, a[0], a[1], a[2], a[3], s);
                    DuoGeometry.picture(panel, s, p);
                    String at = panel + " at " + angle;
                    assertTrue(at, Math.min(s[DuoGeometry.LX], p[0]) >= a[0] - 0.1f && Math.max(s[DuoGeometry.RX], p[2]) <= a[2] + 0.1f);
                    assertTrue(at, Math.min(Math.min(s[DuoGeometry.LT], s[DuoGeometry.RT]), s[DuoGeometry.HY]) >= a[1] - 0.1f);
                    assertTrue(at, Math.max(Math.max(s[DuoGeometry.LB], s[DuoGeometry.RB]), p[3]) <= a[3] + 0.1f);
                }
            }
        }
    }

    @Test
    public void thePictureKeepsThePanelsShapeAlsoWhileTheFrameChanges() {
        float[] a = new float[DuoGeometry.SIZE], b = new float[DuoGeometry.SIZE], s = new float[DuoGeometry.SIZE], p = new float[4];
        DuoGeometry.at(DuoGeometry.COVER, 85, 0, 110, 1440, 2300, a);
        DuoGeometry.at(DuoGeometry.INNER, 85, 0, 110, 1440, 2300, b);
        for (int i = 0; i <= 10; i++) {
            DuoGeometry.between(a, b, i / 10f, s);
            DuoGeometry.picture(DuoGeometry.COVER, s, p);
            assertEquals(1398f / 2034, (p[2] - p[0]) / (p[3] - p[1]), 1e-3);
            DuoGeometry.picture(DuoGeometry.INNER, s, p);
            assertEquals(2853f / 2007, (p[2] - p[0]) / (p[3] - p[1]), 1e-3);
        }
    }

    @Test
    public void noStepOfTheAngleIsAJump() {
        float[] s = new float[DuoGeometry.SIZE], before = new float[DuoGeometry.SIZE];
        for (float[] a : AREAS) {
            for (int panel = 0; panel < 2; panel++) {
                DuoGeometry.at(panel, 0, a[0], a[1], a[2], a[3], before);
                for (int angle = 1; angle <= 180; angle++) {
                    DuoGeometry.at(panel, angle, a[0], a[1], a[2], a[3], s);
                    for (int i = 0; i < s.length; i++) {
                        if (i != DuoGeometry.S) {
                            assertTrue(panel + " " + angle + " " + i, Math.abs(s[i] - before[i]) < (a[2] - a[0]) * 0.02f);
                        }
                    }
                    System.arraycopy(s, 0, before, 0, s.length);
                }
            }
        }
    }

    @Test
    public void closedIsTheCoverAloneAndFlatIsOneRectangle() {
        float[] s = new float[DuoGeometry.SIZE];
        DuoGeometry.at(DuoGeometry.COVER, 0, 0, 0, 1440, 2200, s);
        assertEquals(DuoGeometry.SPINE * s[DuoGeometry.S], s[DuoGeometry.HX] - s[DuoGeometry.LX], 0.01);
        DuoGeometry.at(DuoGeometry.INNER, 180, 0, 0, 1440, 2200, s);
        assertEquals(s[DuoGeometry.HY], s[DuoGeometry.LT], 0.01);
        assertEquals(s[DuoGeometry.HY], s[DuoGeometry.RT], 0.01);
        assertEquals(720, s[DuoGeometry.HX], 0.01);
    }

    @Test
    public void bodyFoldBarAndSideBarHaveRoomsOfTheirOwn() {
        DuoGeometry.Room r = new DuoGeometry.Room();
        DuoGeometry.room(1440, 3120, new float[] {0, 110, 0, 0}, 3.5f, true, r);
        assertTrue(r.body[1] >= 110 && r.body[3] <= r.bar && r.bar < r.fold[1] && r.fold[3] <= 3120);
        assertTrue("the bar's row", r.fold[1] - r.bar >= 50 * 3.5f);
        DuoGeometry.room(3120, 1440, new float[] {110, 0, 0, 0}, 3.5f, true, r);
        assertTrue(r.body[0] >= 110 && r.body[2] <= r.fold[0] && r.fold[2] <= r.bar && r.bar < 3120 - 50 * 3.5f);
        // no fold bar: its room is the body's
        float with = r.body[2];
        DuoGeometry.room(3120, 1440, new float[] {110, 0, 0, 0}, 3.5f, false, r);
        assertTrue(r.body[2] > with && r.body[2] <= r.bar);
    }

    @Test
    public void aTurnedFramesPixelsGoWhereTheyAreSeen() {
        int w = 2007, h = 2853;
        for (int turn = 0; turn < 4; turn++) {
            int sw = DuoTurn.shownW(turn, w, h), sh = DuoTurn.shownH(turn, w, h);
            boolean[] corner = new boolean[4];
            for (int[] at : new int[][] {{0, 0}, {sw - 1, 0}, {sw - 1, sh - 1}, {0, sh - 1}}) {
                int x = DuoTurn.frameX(turn, at[0], at[1], w, h), y = DuoTurn.frameY(turn, at[0], at[1], w, h);
                assertTrue((x == 0 || x == w - 1) && (y == 0 || y == h - 1));
                corner[(x == 0 ? 0 : 1) + (y == 0 ? 0 : 2)] = true;
            }
            assertTrue(corner[0] && corner[1] && corner[2] && corner[3]);
        }
        // three quarters clockwise: the seen top left is the frame's top right
        assertEquals(w - 1, DuoTurn.frameX(3, 0, 0, w, h));
        assertEquals(0, DuoTurn.frameY(3, 0, 0, w, h));
        // one quarter: it is the frame's bottom left
        assertEquals(0, DuoTurn.frameX(1, 0, 0, w, h));
        assertEquals(h - 1, DuoTurn.frameY(1, 0, 0, w, h));
        // 2 x 3 turned a quarter clockwise
        org.junit.Assert.assertArrayEquals(new int[] {5, 3, 1, 6, 4, 2}, DuoTurn.pixels(1, new int[] {1, 2, 3, 4, 5, 6}, 2, 3));
        org.junit.Assert.assertArrayEquals(new int[] {2, 4, 6, 1, 3, 5}, DuoTurn.pixels(3, new int[] {1, 2, 3, 4, 5, 6}, 2, 3));
    }
}
