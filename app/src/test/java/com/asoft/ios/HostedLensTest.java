package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/** The goggles' math (HostedLens): the lens and its inverse, where each eye's picture lies, the click, and the one button. */
public class HostedLensTest {
    // the S25 Ultra's panel, landscape: 3120 x 1440 at about 505 dots an inch
    private static final int W = 3120, H = 1440;
    private static final double DPI = 505;

    private static float[] s25(int eyes, int size) {
        return HostedLens.params(W, H, DPI, DPI, 1920, 1080, eyes, size);
    }

    @Test
    public void theInverseUndoesTheLens() {
        for (double t = -3; t <= 3; t += 0.01) {
            assertEquals(t, HostedLens.seen(HostedLens.panel(t)), 1e-9);
        }
        for (double r = 0; r <= 1.2; r += 0.01) {
            assertEquals(r, HostedLens.panel(HostedLens.seen(r)), 1e-9);
        }
        assertEquals(0, HostedLens.panel(0), 0);
        // by hand: at the lens's own distance the tangent is 1 + 0.34 + 0.55
        assertEquals(1.89, HostedLens.seen(1), 1e-12);
    }

    @Test
    public void theLensSpreadsMoreFurtherOut() {
        double before = 1;
        for (double r = 0.1; r < 1.2; r += 0.1) {
            double spread = HostedLens.seen(r) / r;
            assertTrue(spread > before);
            before = spread;
        }
    }

    @Test
    public void theGuestSeesNinetyDegreesAcross() {
        assertArrayEquals(new double[] {1, 0.5625}, HostedLens.guestTangents(1920, 1080), 1e-12);
        assertArrayEquals(new double[] {1, 1}, HostedLens.guestTangents(1440, 1440), 1e-12);
        assertArrayEquals(new double[] {1, 0.5625}, HostedLens.guestTangents(0, 0), 1e-12);
    }

    @Test
    public void eachEyesPictureIsRoundItsLens() {
        float[] p = s25(64, 100);
        assertEquals(HostedLens.PARAMS, p.length);
        double apart = p[14] - p[8];
        assertEquals("the axes are 64 mm apart", 64, apart / DPI * 25.4, 0.01);
        assertEquals("and in the middle of the panel", W / 2.0, (p[8] + p[14]) / 2, 0.01);
        assertEquals(H / 2.0, p[9], 0);
        assertEquals(H / 2.0, p[15], 0);
        for (int o = 8; o < HostedLens.PARAMS; o += 6) {
            assertArrayEquals("the middle of the picture is on the lens's axis", new double[] {0.5, 0.5},
                    HostedLens.pictureAt(p, p[o], p[o + 1]), 1e-9);
            assertTrue(p[o + 2] < p[o] && p[o + 4] > p[o] && p[o + 3] < p[o + 1] && p[o + 5] > p[o + 1]);
        }
        assertTrue("no eye's picture is on the other's half", p[12] <= W / 2 && p[16] >= W / 2);
    }

    @Test
    public void thePicturesEdgeIsSeenUnderTheGuestsAngle() {
        for (int size : new int[] {60, 100, 115}) {
            float[] p = s25(64, size);
            double t = HostedLens.seen((p[12] - 1.5 - p[8]) * p[6]);
            assertEquals(size / 100.0, t, 0.01);
            t = HostedLens.seen((p[13] - 1.5 - p[9]) * p[7]);
            assertEquals(0.5625 * size / 100.0, t, 0.01);
        }
    }

    @Test
    public void nothingIsDrawnOutsideTheRectangles() {
        for (int[] c : new int[][] {{64, 100}, {54, 140}, {74, 60}}) {
            float[] p = s25(c[0], c[1]);
            int lit = 0;
            for (double y = 0.5; y < H; y += 7) {
                for (double x = 0.5; x < W; x += 7) {
                    int o = x < W / 2 ? 8 : 14;
                    boolean in = x > p[o + 2] && x < p[o + 4] && y > p[o + 3] && y < p[o + 5];
                    if (HostedLens.pictureAt(p, x, y) != null) {
                        lit++;
                        assertTrue(x + "," + y, in);
                    }
                }
            }
            assertTrue(lit > 1000);
        }
    }

    @Test
    public void straightLinesAreBarrelsOnThePanel() {
        // the picture's top edge: on the panel its middle lies further from the axis than its ends
        float[] p = s25(64, 100);
        double[] middle = null, end = null;
        for (double y = 0.5; y < H; y++) {
            if (middle == null && HostedLens.pictureAt(p, p[8], y) != null) {
                middle = new double[] {y};
            }
            if (end == null && HostedLens.pictureAt(p, p[8] - 450, y) != null) {
                end = new double[] {y};
            }
        }
        assertNotNull(middle);
        assertNotNull(end);
        assertTrue(end[0] > middle[0] + 5);
    }

    @Test
    public void whatNoPanelHas() {
        assertNull(HostedLens.params(0, 0, DPI, DPI, 1920, 1080, 64, 100));
        assertNull(HostedLens.params(W, H, 0, DPI, 1920, 1080, 64, 100));
        assertEquals(420, HostedLens.dpi(0, 420), 0);
        assertEquals(420, HostedLens.dpi(Double.NaN, 420), 0);
        assertEquals(505, HostedLens.dpi(505, 420), 0);
        // a small phone (110 mm across, 64 mm between the lenses): cut at the panel's edges, never outside
        float[] p = HostedLens.params(1280, 720, 296, 296, 1920, 1080, 64, 140);
        for (int o = 8; o < HostedLens.PARAMS; o += 6) {
            assertTrue(p[o + 2] >= 0 && p[o + 4] <= 1280 && p[o + 3] >= 0 && p[o + 5] <= 720);
        }
    }

    @Test
    public void theFittingIsKeptInItsRange() {
        assertEquals(54, HostedLens.eyes(1));
        assertEquals(74, HostedLens.eyes(99));
        assertEquals(63, HostedLens.eyes(63));
        assertEquals(60, HostedLens.size(0));
        assertEquals(140, HostedLens.size(1000));
        assertEquals("the steps meet the default", 0, (HostedLens.SIZE - HostedLens.SIZE_MIN) % HostedLens.SIZE_STEP);
    }

    @Test
    public void aTouchIsAClickInTheMiddle() {
        assertArrayEquals(new int[] {960, 540}, HostedLens.click(1920, 1080));
        assertArrayEquals(new int[] {0, 0}, HostedLens.click(0, 0));
    }

    private static final class Said implements HostedLens.Button.Out {
        final List<String> all = new ArrayList<>();

        @Override
        public void click() {
            all.add("click");
        }

        @Override
        public void home() {
            all.add("home");
        }

        @Override
        public void recentre() {
            all.add("recentre");
        }

        @Override
        public void leave() {
            all.add("leave");
        }

        final List<double[]> at = new ArrayList<>();

        @Override
        public void dragDown(double u, double v) {
            all.add("down");
            at.add(new double[] {u, v});
        }

        @Override
        public void dragMove(double u, double v) {
            all.add("move");
            at.add(new double[] {u, v});
        }

        @Override
        public void dragUp() {
            all.add("up");
        }
    }

    /** The head turned @left and then @up degrees. */
    private static double[] head(double left, double up) {
        double a = Math.toRadians(left) / 2, b = Math.toRadians(up) / 2;
        // about y, then about the head's own x
        return new double[] {Math.cos(a) * Math.cos(b), Math.cos(a) * Math.sin(b), Math.sin(a) * Math.cos(b), -Math.sin(a) * Math.sin(b)};
    }

    /** Looks every 10 ms from @from to @to with the head at @q. */
    private static void look(HostedLens.Button b, long from, long to, double[] q) {
        for (long t = from; t <= to; t += 10) {
            b.look(t, q);
        }
    }

    @Test
    public void theAimedPointIsWhereTheTurnPutIt() {
        assertArrayEquals(new double[] {0.5, 0.5}, HostedLens.aimed(head(30, 10), head(30, 10), 1920, 1080), 1e-9);
        // 90 degrees across: a point straight ahead before a turn of 5 degrees to the left is now right of the middle
        double[] p = HostedLens.aimed(head(0, 0), head(5, 0), 1920, 1080);
        assertArrayEquals(new double[] {0.5 + Math.tan(Math.toRadians(5)) / 2, 0.5}, p, 1e-9);
        // 58.7 down: after looking 5 degrees up it is below the middle
        p = HostedLens.aimed(head(0, 0), head(0, 5), 1920, 1080);
        assertArrayEquals(new double[] {0.5, 0.5 + Math.tan(Math.toRadians(5)) / (2 * 0.5625)}, p, 1e-9);
        assertEquals(58.7, 2 * Math.toDegrees(Math.atan(0.5625)), 0.05);
        assertEquals(1, HostedLens.aimed(head(0, 0), head(80, 0), 1920, 1080)[0], 0);
        assertEquals(5, HostedLens.turned(head(20, 0), head(25, 0)), 1e-6);
    }

    @Test
    public void aClickWithTheHeadNearlyStill() {
        Said s = new Said();
        HostedLens.Button b = new HostedLens.Button(s, false, 1920, 1080);
        b.down(0, head(0, 0));
        look(b, 10, 300, head(2, 0));
        b.up(310, false);
        assertEquals(List.of("click"), s.all);
    }

    @Test
    public void heldStillIsHomeOrLeavingWithNothingSent() {
        Said s = new Said();
        HostedLens.Button b = new HostedLens.Button(s, false, 1920, 1080);
        b.down(0, head(0, 0));
        look(b, 10, 990, head(1, 0.5));
        b.up(1000, false);
        b.down(5000, head(0, 0));
        look(b, 5010, 6990, head(0, 0));
        b.held();
        b.up(7100, false);
        assertEquals(List.of("home", "leave"), s.all);
    }

    @Test
    public void aTrembleIsNoDrag() {
        Said s = new Said();
        HostedLens.Button b = new HostedLens.Button(s, false, 1920, 1080);
        b.down(0, head(0, 0));
        for (long t = 10; t < 600; t += 10) {
            b.look(t, head((t / 10) % 2 == 0 ? 0.8 : -0.8, (t / 20) % 2 == 0 ? 0.5 : -0.5));
        }
        b.look(600, head(9, 0));        // one bad sample
        look(b, 610, 650, head(0, 0));
        for (long t = 660; t < 690; t += 10) {
            b.look(t, head(3.2, 0));    // over the line, but not for long enough
        }
        look(b, 690, 695, head(2.6, 0));
        assertEquals(List.of(), s.all);
        b.up(699, false);
        assertEquals(List.of("click"), s.all);
    }

    @Test
    public void turningThenHoldingDragsAndIsNeverHomeOrLeave() {
        Said s = new Said();
        HostedLens.Button b = new HostedLens.Button(s, false, 1920, 1080);
        b.down(0, head(0, 0));
        look(b, 100, 140, head(4, 0));
        assertEquals("down, where the aimed point is by now", List.of("down"), s.all);
        assertArrayEquals(HostedLens.aimed(head(0, 0), head(4, 0), 1920, 1080), s.at.get(0), 1e-12);
        assertTrue(s.at.get(0)[0] > 0.52);
        look(b, 150, 5000, head(25, 0));
        b.held();
        assertTrue(b.dragging());
        assertEquals(List.of("down", "move", "move", "move", "move"), s.all);
        for (int i = 1; i < s.at.size(); i++) {
            assertTrue("towards the middle, in small steps", s.at.get(i)[0] < s.at.get(i - 1)[0] && s.at.get(i - 1)[0] - s.at.get(i)[0] < 0.02);
        }
        assertArrayEquals(new double[] {0.5, 0.5}, s.at.get(4), 1e-12);
        b.up(9000, false);
        assertEquals(List.of("down", "move", "move", "move", "move", "up"), s.all);
        assertFalse(b.dragging());
    }

    @Test
    public void letGoRightAfterTheDragBeganItStillComesToTheMiddle() {
        Said s = new Said();
        HostedLens.Button b = new HostedLens.Button(s, false, 1920, 1080);
        b.down(0, head(0, 0));
        look(b, 100, 140, head(0, 4));
        b.up(145, false);
        assertEquals(List.of("down"), s.all);
        assertTrue(b.dragging());
        look(b, 150, 400, head(0, 4));
        assertEquals(List.of("down", "move", "move", "move", "move", "up"), s.all);
        s.all.clear();
        b.down(1000, head(0, 0));
        look(b, 1010, 1050, head(4, 0));
        b.up(1060, true);
        assertEquals("taken by Android: over at once", List.of("down", "move", "up"), s.all);
        s.all.clear();
        b.down(2000, head(0, 0));
        look(b, 2010, 2050, head(4, 0));
        b.up(2060, false);
        b.down(2070, head(4, 0));
        assertEquals("the next press ends it first", List.of("down", "move", "up"), s.all);
    }

    @Test
    public void aLostPoseStartsNoDragAndLeavesADragInTheMiddle() {
        Said s = new Said();
        HostedLens.Button b = new HostedLens.Button(s, false, 1920, 1080);
        b.down(0, null);
        look(b, 10, 500, head(20, 0));
        b.up(510, false);
        assertEquals("nothing to measure from", List.of("click"), s.all);
        s.all.clear();
        b.down(1000, head(0, 0));
        look(b, 1010, 1400, null);
        b.look(1410, head(5, 0));
        b.look(1420, null);             // silent again before it was long enough
        b.up(1430, false);
        assertEquals(List.of("click"), s.all);
        s.all.clear();
        b.down(2000, head(0, 0));
        look(b, 2010, 2050, head(5, 0));
        look(b, 2060, 3000, null);
        b.up(3010, false);
        assertEquals(List.of("down", "move", "move", "move", "move", "up"), s.all);
    }

    @Test
    public void theAimPressNeverDrags() {
        Said s = new Said();
        HostedLens.Button b = new HostedLens.Button(s, true, 1920, 1080);
        b.down(0, head(0, 0));
        look(b, 10, 500, head(60, 0));
        b.up(510, false);
        assertEquals(List.of("recentre"), s.all);
    }

    /** One press from @from that is let go after @held ms. */
    private static void press(HostedLens.Button b, long from, long held) {
        b.down(from, null);
        b.up(from + held, false);
    }

    @Test
    public void theFirstPressLooksAheadTheNextOnesClick() {
        Said s = new Said();
        HostedLens.Button b = new HostedLens.Button(s, true, 1920, 1080);
        b.down(0, null);
        b.up(50, true);         // taken by Android: still to be aimed
        press(b, 1000, 100);
        b.down(2000, null);
        b.down(2050, null);
        b.up(2100, false);
        b.up(2150, false);
        assertEquals(List.of("recentre", "click"), s.all);
    }

    @Test
    public void withoutAHeadEveryPressClicks() {
        Said s = new Said();
        HostedLens.Button b = new HostedLens.Button(s, false, 1920, 1080);
        b.down(0, null);
        assertEquals(List.of(), s.all);
        b.up(100, true);
        assertEquals("a press that was taken away is none", List.of(), s.all);
        press(b, 1000, 100);
        press(b, 2000, 100);
        assertEquals("and there is nothing to aim first", List.of("click", "click"), s.all);
    }

    @Test
    public void howLongThePressWasSaysWhatItIs() {
        Said s = new Said();
        HostedLens.Button b = new HostedLens.Button(s, false, 1920, 1080);
        press(b, 0, HostedLens.Button.HOME_MS - 1);
        press(b, 10_000, HostedLens.Button.HOME_MS);
        press(b, 20_000, 1000);
        press(b, 30_000, HostedLens.Button.LEAVE_MS - 1);
        press(b, 40_000, HostedLens.Button.LEAVE_MS);         // the timer came late
        assertEquals(List.of("click", "home", "home", "home", "leave"), s.all);
    }

    @Test
    public void aLongPressIsHomeBeforeTheAimToo() {
        Said s = new Said();
        HostedLens.Button b = new HostedLens.Button(s, true, 1920, 1080);
        press(b, 0, 1000);
        press(b, 5000, 100);
        press(b, 10_000, 100);
        assertEquals("and the aim still waits for a short press", List.of("home", "recentre", "click"), s.all);
    }

    @Test
    public void aLongPressLeavesWithNothingDown() {
        Said s = new Said();
        HostedLens.Button b = new HostedLens.Button(s, false, 1920, 1080);
        b.down(0, null);
        b.held();
        b.up(2100, false);
        b.held();
        assertEquals(List.of("leave"), s.all);
        s.all.clear();
        b = new HostedLens.Button(s, true, 1920, 1080);
        b.down(0, null);
        b.held();
        assertEquals("leaving is no aiming", List.of("leave"), s.all);
    }

    /** The camera behind the goggles is drawn at the same place of the guest's picture as the guest's picture itself. */
    @Test
    public void theCameraTakesTheGuestsPlaceInEachEye() throws Exception {
        float[] p = s25(64, 115);
        for (int o = 8; o < HostedLens.PARAMS; o += 6) {
            assertArrayEquals(new double[] {0, 0}, HostedLens.viewAt(p, p[o], p[o + 1]), 1e-9);
            double[] at = HostedLens.pictureAt(p, p[o] + 200, p[o + 1] - 100);
            double[] n = HostedLens.viewAt(p, p[o] + 200, p[o + 1] - 100);
            assertArrayEquals(new double[] {2 * at[0] - 1, 1 - 2 * at[1]}, n, 1e-9);
            assertTrue("right and up of the axis", n[0] > 0 && n[1] > 0);
        }
        assertTrue("past the picture's edge it goes on", HostedLens.viewAt(p, 1, p[9])[0] < -1);
        String c = new String(Files.readAllBytes(Paths.get("src/main/cpp/visioncam.c")), StandardCharsets.UTF_8);
        assertTrue(c.contains("#define PARAMS " + HostedLens.PARAMS + " "));
        assertTrue(c.contains("p[8 + 6 * eye]"));
    }

    @Test
    public void theBarWithTheGogglesIsWholeOnALandscapePhone() {
        assertEquals(358, HostedBar.heightDp(8));
        assertTrue(HostedBar.heightDp(8) <= 360);
    }

    /** The drawing side counts the numbers as this side does. */
    @Test
    public void theShaderTakesTheSameNumbers() throws Exception {
        String c = new String(Files.readAllBytes(Paths.get("src/main/cpp/goggles.c")), StandardCharsets.UTF_8);
        assertTrue(c.contains("#define PARAMS " + HostedLens.PARAMS + " "));
        assertTrue(c.contains("p + 8 + 6 * eye"));
    }

    @Test
    public void thePointerIsDrawnWhereTheLensShowsItsPlace() {
        float[] p = HostedLens.params(2340, 1080, 400, 400, 1920, 1080, 64, 100);
        for (int eye = 0; eye < 2; eye++) {
            for (double[] uv : new double[][] {{0.5, 0.5}, {0.2, 0.7}, {0.9, 0.1}}) {
                double[] at = HostedLens.panelAt(p, eye, uv[0], uv[1]);
                double[] back = HostedLens.pictureAt(p, at[0], at[1]);
                org.junit.Assert.assertArrayEquals(uv, back, 1e-4);
            }
        }
    }
}
