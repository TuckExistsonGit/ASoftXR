package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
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
    }

    /** One press from @from that is let go after @held ms. */
    private static void press(HostedLens.Button b, long from, long held) {
        b.down(from);
        b.up(from + held, false);
    }

    @Test
    public void theFirstPressLooksAheadTheNextOnesClick() {
        Said s = new Said();
        HostedLens.Button b = new HostedLens.Button(s, true);
        b.down(0);
        b.up(50, true);         // taken by Android: still to be aimed
        press(b, 1000, 100);
        b.down(2000);
        b.down(2050);
        b.up(2100, false);
        b.up(2150, false);
        assertEquals(List.of("recentre", "click"), s.all);
    }

    @Test
    public void withoutAHeadEveryPressClicks() {
        Said s = new Said();
        HostedLens.Button b = new HostedLens.Button(s, false);
        b.down(0);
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
        HostedLens.Button b = new HostedLens.Button(s, false);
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
        HostedLens.Button b = new HostedLens.Button(s, true);
        press(b, 0, 1000);
        press(b, 5000, 100);
        press(b, 10_000, 100);
        assertEquals("and the aim still waits for a short press", List.of("home", "recentre", "click"), s.all);
    }

    @Test
    public void aLongPressLeavesWithNothingDown() {
        Said s = new Said();
        HostedLens.Button b = new HostedLens.Button(s, false);
        b.down(0);
        b.held();
        b.up(2100, false);
        b.held();
        assertEquals(List.of("leave"), s.all);
        s.all.clear();
        b = new HostedLens.Button(s, true);
        b.down(0);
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
}
