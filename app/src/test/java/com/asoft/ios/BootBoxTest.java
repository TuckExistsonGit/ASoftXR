package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;

import org.junit.Test;

/** The box packs (BootPack version 2), BootLayout and BootSet. */
public class BootBoxTest {
    /** A version 2 pack of one part of 2 frames and an end picture, with the given flags. */
    private static ByteBuffer pack(int flags, int[] box, int[] hole) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        DataOutputStream o = new DataOutputStream(bo);
        o.writeBytes("ASBP");
        o.writeInt(2);
        o.writeInt(640);
        o.writeInt(480);
        o.writeInt(1);
        o.writeInt(flags);
        for (int v : box) {
            o.writeInt(v);
        }
        for (int v : hole) {
            o.writeInt(v);
        }
        o.writeInt(0);
        o.writeInt(2);
        o.writeInt(500);
        o.writeInt(3);
        int table = bo.size() + 3 * 8 + 3;
        for (int i = 0; i < 3; i++) {
            o.writeInt(table + i * 4);
            o.writeInt(4);
        }
        o.writeByte(0);
        o.writeByte(128);
        o.writeByte(255);
        for (int i = 0; i < 12; i++) {
            o.writeByte(7);
        }
        return ByteBuffer.wrap(bo.toByteArray());
    }

    @Test
    public void aBoxPackParsesWithItsBoxesAndLayoutBytes() throws IOException {
        BootPack p = BootPack.parse(pack(3, new int[] {-1400, -1000, 1400, 1100}, new int[] {-900, -300, 900, 700}));
        assertNotNull(p);
        assertTrue(p.boxed());
        assertTrue(p.overRing());
        assertTrue(p.holeIsBox());
        assertEquals(640, p.side());
        assertEquals(480, p.height());
        assertEquals(1100, p.box()[3]);
        assertEquals(-900, p.hole()[0]);
        assertEquals(0f, p.layout(0), 0f);
        assertEquals(128 / 255f, p.layout(1), 1e-6f);
        assertEquals(1f, p.layout(2), 0f);
        assertEquals(0f, p.layout(99), 0f);
    }

    @Test
    public void withoutTheHoleFlagThereIsNoHoleBox() throws IOException {
        BootPack p = BootPack.parse(pack(1, new int[] {-1, -1, 1, 1}, new int[] {0, 0, 0, 0}));
        assertNotNull(p);
        assertNull(p.hole());
    }

    @Test
    public void badBoxPacksAreRefused() throws IOException {
        assertNull(BootPack.parse(pack(4, new int[] {-1, -1, 1, 1}, new int[4])));
        assertNull(BootPack.parse(pack(1, new int[] {1, -1, -1, 1}, new int[4])));
        assertNull(BootPack.parse(pack(1, new int[] {-99999, -1, 1, 1}, new int[4])));
        assertNull(BootPack.parse(pack(3, new int[] {-1, -1, 1, 1}, new int[] {0, 0, 0, 99999})));
        ByteBuffer cut = pack(1, new int[] {-1, -1, 1, 1}, new int[4]);
        cut.limit(cut.limit() - 3);
        assertNull(BootPack.parse(cut));
    }

    @Test
    public void theStoryLayoutMovesOnlyTheTexts() {
        BootLayout a = BootLayout.story(1080, 2340, false, 0f), b = BootLayout.story(1080, 2340, false, 1f);
        assertEquals(a.anchorY, b.anchorY, 0f);
        assertEquals(a.anchorR, b.anchorR, 0f);
        assertEquals(BootLayout.DROP_RADII * a.anchorR, b.titleBase - a.titleBase, 0.01f);
        // 360 x 640 dp: the seconds under two lines still fit at full drop
        BootLayout s = BootLayout.story(360, 640, false, 1f);
        assertTrue(s.lineStart + 23f * s.unit + 22f * s.unit < 640f);
        assertFalse(BootLayout.story(1080, 2340, true, 0f).texts);
    }

    @Test
    public void theLockLayoutsPictureCoversAnUprightPanel() {
        // phones from 16:9 to 21:9, the cover display of a fold and its near square inner one, and the small window
        int[][] panels = {{1080, 1920}, {1080, 2340}, {1440, 3120}, {1080, 2520}, {904, 2316}, {1856, 2160}};
        for (int[] p : panels) {
            for (boolean small : new boolean[] {false, true}) {
                BootLayout l = BootLayout.lock(p[0], p[1], small, 1f);
                float k = l.anchorR / 450f;
                String at = p[0] + "x" + p[1] + (small ? " small" : "");
                assertTrue(at, l.anchorX - 660f * k <= 0.5f && l.anchorX + 660f * k >= p[0] - 0.5f);
                assertTrue(at, l.anchorY - 990f * k <= 0.5f && l.anchorY + 1650f * k >= p[1] - 0.5f);
                assertTrue(l.slide);
                if (!small) {
                    // the three lines and the seconds stay on the panel
                    assertTrue(at, l.lineStart + 2 * 23f * l.unit + 22f * l.unit < p[1]);
                }
            }
        }
        // a usual phone keeps the other stories' ring
        assertEquals(BootLayout.story(1440, 3120, false, 0f).anchorR, BootLayout.lock(1440, 3120, false, 0f).anchorR, 0f);
        // the ring is thinner once it is white on the light sky
        assertTrue(BootLayout.lock(1440, 3120, false, 1f).stroke() < BootLayout.lock(1440, 3120, false, 0f).stroke());
        assertEquals(0xFF808080, BootPainter.mix(0xFF000000, 0xFFFFFFFF, 0.502f));
        assertEquals(0xFF2A2A2A, BootPainter.mix(0xFF2A2A2A, 0x42FFFFFF, 0f));
    }

    @Test
    public void iOs7sScreenSlidesOutAfterItsRobotHasTheLine() {
        assertEquals(0f, RootedBootMotion.slide(-1), 0f);
        assertEquals(0f, RootedBootMotion.slide(RootedBootMotion.SLIDE_AT_MS), 0f);
        assertEquals(0.5f, RootedBootMotion.slide(RootedBootMotion.SLIDE_AT_MS + RootedBootMotion.SLIDE_MS / 2), 1e-4f);
        assertEquals(1f, RootedBootMotion.slide(RootedBootMotion.SLIDE_AT_MS + RootedBootMotion.SLIDE_MS), 0f);
        assertTrue(RootedBootMotion.SLIDE_AT_MS + RootedBootMotion.SLIDE_MS >= RootedBootMotion.LOCK_CLIP_MS);
    }

    @Test
    public void theNotebookLayoutIsTheDraftsCompositionAndFitsThePanel() {
        int[] box = {-1378, -1040, 1422, 1067};
        BootLayout l = BootLayout.mac(3120, 1440, false, 0f, box, new int[] {-898, -282, 898, 752}, false);
        assertEquals(1f, l.ringAlpha, 0f);
        assertEquals(0f, l.ring2Alpha, 0f);
        assertTrue(l.anchorX < l.textX);
        assertTrue(l.ring2X == l.textX);
        assertTrue(l.hole[0] > 0 && l.hole[2] < 3120 && l.hole[1] > 0 && l.hole[3] < 1440);
        BootLayout done = BootLayout.mac(3120, 1440, false, 1f, box, null, false);
        assertEquals(0f, done.ringAlpha, 0f);
        assertEquals(1f, done.ring2Alpha, 0f);
        assertNull(done.hole);
        // upright in portrait too: the picture's box lies inside the panel, the texts under the small ring
        BootLayout p = BootLayout.mac(1080, 2340, false, 1f, box, null, true);
        float r = p.anchorR / 1000f;
        assertTrue(p.anchorX + box[0] * r >= 0 && p.anchorX + box[2] * r <= 1080);
        assertTrue(p.anchorY + box[1] * r >= 0);
        assertTrue(p.titleBase > p.ring2Y + p.ring2R);
        assertTrue(p.lineStart + 3 * 23f * p.unit < 2340);
    }

    @Test
    public void theDuosBookFitsAnUprightAndAWidePanelWithItsTextsClear() {
        int[] box = {-1311, -1120, 1316, 907}, pages = {-934, 203, 934, 838};
        BootSet set = BootSet.duo(HostedSystem.IOS27);
        assertEquals("iPhone Duo", set.title);
        assertEquals("boot/boot-duo.pack", set.pack);
        assertEquals("Starting iPhone Duo", set.caption(0));
        assertEquals("The home screen (SpringBoard) is starting", set.caption(9));
        assertTrue(set.layout(1440, 3120, false, 1f, null, false).ring2);
        // the cover's phone, the inner displays of two foldables (both ways round), a wide phone, a small one
        for (int[] panel : new int[][] {{1440, 3120}, {1398, 2034}, {1812, 2176}, {2176, 1812}, {2853, 2007}, {3120, 1440}, {720, 1280}}) {
            int w = panel[0], h = panel[1];
            String at = w + "x" + h;
            BootLayout l = BootLayout.duo(w, h, false, 1f, box, pages);
            float r = l.anchorR / 1000f;
            float left = l.anchorX + box[0] * r, top = l.anchorY + box[1] * r, right = l.anchorX + box[2] * r, bottom = l.anchorY + box[3] * r;
            assertTrue(at, left >= 0 && right <= w && top >= 0 && bottom <= h);
            assertTrue(at, l.hole[0] > left && l.hole[2] < right && l.hole[1] > top && l.hole[3] < bottom);
            if (w > h) {
                assertTrue(at, right <= l.textX - l.foldWidth / 2f + 1f);
            } else {
                assertTrue(at, l.ring2Y - l.ring2R > bottom);
                assertTrue(at, l.lineStart + 2 * 23f * l.unit + 22f * l.unit < h);
            }
        }
    }

    @Test
    public void theHeadsetsPictureRunsOffThePanelAndItsTextsDoNot() {
        int[] glass = {-446, -371, 446, 28};
        for (int[] panel : new int[][] {{3120, 1440}, {1920, 1080}, {2520, 1080}, {2160, 1856}}) {
            int w = panel[0], h = panel[1];
            BootLayout l = BootLayout.vision(w, h, false, 1f, glass), m = BootLayout.mac(w, h, false, 1f, null, null, false);
            // the notebook's places
            assertEquals(m.anchorX, l.anchorX, 0f);
            assertEquals(m.titleBase, l.titleBase, 0f);
            assertEquals(1f, l.ring2Alpha, 0f);
            assertTrue(l.hole[0] > 0 && l.hole[2] < w && l.hole[1] > 0 && l.hole[3] < h);
            assertEquals(0.45f * (l.hole[3] - l.hole[1]), l.holeCorner, 0.01f);
        }
        // a panel that is not wide: the robot is as large as the panel allows, not as the orchard would
        BootLayout p = BootLayout.vision(1080, 2340, false, 1f, glass);
        assertEquals(0.4f * 1080, p.anchorR, 0.5f);
        assertTrue(p.titleBase > p.ring2Y + p.ring2R);
        assertTrue(p.lineStart + 3 * 23f * p.unit < 2340);
    }

    @Test
    public void everySystemHasItsOwnWords() {
        assertEquals("iOS 27", BootSet.of(HostedSystem.IOS27).title);
        assertEquals("Starting iOS 27", BootSet.of(HostedSystem.IOS27).caption(0));
        assertEquals("macOS 27", BootSet.of(HostedSystem.MACOS).title);
        assertEquals("The window server is starting", BootSet.of(HostedSystem.MACOS).caption(8));
        assertEquals("watchOS's system volume is mounted", BootSet.of(HostedSystem.WATCHOS).caption(4));
        assertEquals("The clock face draws its first picture", BootSet.of(HostedSystem.WATCHOS).caption(9));
        assertEquals("The display server (backboardd) is up", BootSet.of(HostedSystem.WATCHOS).caption(8));
        assertEquals("iOS 16 runs; its first picture is still to come", BootSet.of(HostedSystem.IOS16).caption(10));
        assertEquals("The lock screen (SpringBoard) is starting", BootSet.of(HostedSystem.IOS16).caption(9));
        assertEquals("iOS 7", BootSet.of(HostedSystem.IOS7).title);
        assertEquals("Starting iOS 7", BootSet.of(HostedSystem.IOS7).caption(0));
        assertEquals("iOS 7's system volume is mounted", BootSet.of(HostedSystem.IOS7).caption(4));
        assertEquals("The lock screen (SpringBoard) is starting", BootSet.of(HostedSystem.IOS7).caption(9));
        assertTrue(BootSet.of(HostedSystem.IOS7).slides);
        assertFalse(BootSet.of(HostedSystem.IOS16).slides);
        for (HostedSystem s : HostedSystem.ALL) {
            assertTrue(s.id, s.bootScreen());
        }
        assertEquals("boot/boot-vision.pack", BootSet.of(HostedSystem.VISIONOS).pack);
        assertEquals("visionOS runs; its first picture is still to come", BootSet.of(HostedSystem.VISIONOS).caption(10));
        assertTrue(BootSet.of(HostedSystem.VISIONOS).layout(3120, 1440, false, 1f, null, false).ring2);
        assertNull(BootSet.of(HostedSystem.IOS27).layout(1080, 2340, false, 0f, null, false));
        assertEquals("The home screen (SpringBoard) is starting", RootedBootStage.caption(9));
    }

    @Test
    public void macStagesAreReadFromTheWindowServerLines() {
        java.util.List<String> lines = java.util.Arrays.asList("guest exec: pid 77 WindowServer");
        assertEquals(8, RootedBootStage.follow(lines, 7, true).stage);
        assertEquals(7, RootedBootStage.follow(lines, 7, false).stage);
    }

    @Test
    public void watchOsStage9IsTheFirstSwapNotSpringBoardNorCarousel() {
        java.util.List<String> spring = java.util.Arrays.asList("guest SpringBoard[88]: up");
        java.util.List<String> carousel = java.util.Arrays.asList("guest Carousel [32]: up", "guest Carousel[33]: up");
        java.util.List<String> swap1 = java.util.Arrays.asList("guest     oneios-display: swap 1 accepted (reason 0)");
        java.util.List<String> swap17 = java.util.Arrays.asList("guest     oneios-display: swap 17 accepted (reason 0)");
        assertEquals(9, RootedBootStage.follow(spring, 8, false, false).stage);
        assertEquals(8, RootedBootStage.follow(spring, 8, false, true).stage);
        assertEquals(8, RootedBootStage.follow(carousel, 8, false, true).stage);
        assertEquals(9, RootedBootStage.follow(swap1, 8, false, true).stage);
        assertEquals(8, RootedBootStage.follow(swap17, 8, false, true).stage);
        assertEquals(8, RootedBootStage.follow(swap1, 8, false, false).stage);
    }

    @Test
    public void aLandscapeGuestInAPortraitWindowKeepsEverythingOnThePanel() {
        int[] box = {-1378, -1040, 1422, 1067};
        BootLayout s = BootLayout.mac(360, 640, false, 1f, box, null, true);
        assertTrue(s.lineStart + 2 * 23f * s.unit + 22f * s.unit < 640f);
        assertTrue(s.anchorY + box[1] / 1000f * s.anchorR >= 0f);
    }
}
