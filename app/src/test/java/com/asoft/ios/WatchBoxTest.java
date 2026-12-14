package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WatchBoxTest {
    private static final float CROWN = 54, LEFT = 18, BEZEL = 11, BAND = 72;

    @Test
    public void theScreenKeepsTheFramesShapeAndSitsInTheCase() {
        WatchBox.Layout l = WatchBox.of(1080, 2340, 352, 430, CROWN, LEFT, BEZEL, BAND);
        float w = l.screenR - l.screenL, h = l.screenB - l.screenT;
        assertEquals(352f / 430f, w / h, 0.002f);
        assertEquals(l.caseL + BEZEL, l.screenL, 0.01f);
        assertEquals(l.caseR - BEZEL, l.screenR, 0.01f);
        // a tall phone: the width is the limit, the case is centred in the room beside the crown's column
        assertEquals(1080 - LEFT - CROWN, l.caseR - l.caseL, 0.01f);
        assertEquals((2340 - (l.caseB - l.caseT)) / 2, l.caseT, 0.01f);
    }

    @Test
    public void aWideViewIsLimitedByItsHeightAndTheShapeStays() {
        WatchBox.Layout l = WatchBox.of(2184, 800, 352, 430, CROWN, LEFT, BEZEL, BAND);
        assertEquals(800 - 2 * BAND, l.caseB - l.caseT, 0.01f);
        assertEquals(352f / 430f, (l.screenR - l.screenL) / (l.screenB - l.screenT), 0.002f);
        assertTrue(l.caseR + CROWN / 2 <= 2184);
    }

    @Test
    public void noFrameYetMeansTheWatchsOwn() {
        WatchBox.Layout a = WatchBox.of(900, 1800, 0, 0, CROWN, LEFT, BEZEL, BAND);
        WatchBox.Layout b = WatchBox.of(900, 1800, 352, 430, CROWN, LEFT, BEZEL, BAND);
        assertEquals(b.screenB, a.screenB, 0.01f);
    }

    @Test
    public void aTinyViewNeverGivesANegativeSize() {
        WatchBox.Layout l = WatchBox.of(10, 10, 352, 430, CROWN, LEFT, BEZEL, BAND);
        assertTrue(l.screenR - l.screenL >= 1f);
        assertTrue(l.screenB - l.screenT >= 1f);
        WatchBox.Layout z = WatchBox.of(0, 0, -1, -1, CROWN, LEFT, BEZEL, BAND);
        assertTrue(z.screenR - z.screenL >= 1f && z.screenB - z.screenT >= 1f);
    }

    @Test
    public void thePlainLayoutIsTheWholeViewWithoutButtons() {
        WatchBox.Layout l = WatchBox.plain(300, 400);
        assertEquals(300f, l.screenR, 0.01f);
        assertEquals(400f, l.screenB, 0.01f);
        assertEquals(WatchBox.NONE, WatchBox.target(l, 299, 100, 26, 64, 90));
    }

    @Test
    public void theCrownAndTheSideButtonAreOnTheRightOfTheCase() {
        WatchBox.Layout l = WatchBox.of(1080, 2340, 352, 430, CROWN, LEFT, BEZEL, BAND);
        float x = l.caseR + 5;
        assertEquals(WatchBox.CROWN, WatchBox.target(l, x, l.crownCy, 26, 64, 90));
        assertEquals(WatchBox.SIDE, WatchBox.target(l, x, l.sideCy, 26, 64, 90));
        // between and above: nothing; the left of the column: nothing (that is the picture's or the band's)
        assertEquals(WatchBox.NONE, WatchBox.target(l, x, l.caseT - 200, 26, 64, 90));
        assertEquals(WatchBox.NONE, WatchBox.target(l, l.caseL + 50, l.crownCy, 26, 64, 90));
    }

    @Test
    public void theCaseKeepsClearOfTheBarAndTheCrownStaysInTheWindow() {
        float bar = 175, left = WatchBox.leftRoom(bar, 20, LEFT);
        assertEquals(195f, left, 0.01f);
        assertEquals(LEFT, WatchBox.leftRoom(0, 0, LEFT), 0.01f);
        float[][] views = {{1440, 3120}, {1080, 2340}, {3120, 1440}, {720, 1280}};
        for (float[] v : views) {
            WatchBox.Layout l = WatchBox.of(v[0], v[1], 352, 430, CROWN, left, BEZEL, BAND);
            assertTrue(l.caseL >= bar + 20 - 0.01f);
            // the crown sticks out 21 px at most right of the case's edge here
            assertTrue(l.caseR + 21 <= v[0]);
            assertTrue(l.caseT >= 0 && l.caseB <= v[1]);
            assertEquals(l.caseL + BEZEL, l.screenL, 0.01f);
            assertEquals(352f / 430f, (l.screenR - l.screenL) / (l.screenB - l.screenT), 0.002f);
        }
    }
}
