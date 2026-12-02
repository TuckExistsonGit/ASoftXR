package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Test;

/**
 * The boot screen for macOS, the hosted mode's second system: its stages (read from lines of the S25's rooted macOS
 * runs of 2026-12-01), its texts, the set's turn (rotate= in xnuhost.conf), the display helper's turn and where a
 * picture goes in a turned layer. iOS 27's own readings stay as they were (checked here where the two could meet).
 */
public class RootedBootMacTest {
    private final List<File> made = new ArrayList<>();

    @After
    public void deleteFiles() {
        for (int i = made.size() - 1; i >= 0; i--) {
            made.get(i).delete();
        }
    }

    private File dir() throws IOException {
        File d = File.createTempFile("bootmac", ".dir");
        assertTrue(d.delete() && d.mkdir());
        made.add(d);
        return d;
    }

    private File put(File parent, String path, String text) throws IOException {
        File f = new File(parent, path);
        File up = f.getParentFile();
        List<File> dirs = new ArrayList<>();
        while (!up.exists()) {
            dirs.add(0, up);
            up = up.getParentFile();
        }
        for (File d : dirs) {
            assertTrue(d.mkdir());
            made.add(d);
        }
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        made.add(f);
        return f;
    }

    // Lines of a rooted macOS boot on the S25 (run 2 of 2026-12-01, landscape), shortened where long.
    private static final String[] MAC_BOOT = {
        "[645737.957] xnuhost I xnuhost: session ABI 1, mode takeover, pid 9364",
        "[645740.616] xnuhost I cpu0: entering the kernel at 0x2003304488",
        "[645740.633] guest     Darwin Kernel Version 25.5.0: Tue Dec  1 13:25:38 +03 2026; root:ios-obj/DEVELOPMENT",
        "[645743.030] guest     BSD root: disk8s1, major 1, minor 12",
        "[645743.082] guest     OneiOS Data: /dev/disk7s1 on /dev/disk1",
        "[645743.747] guest     load_init_program: attempting to load /usr/appleinternal/sbin/launchd.development",
        "[645759.022] guest     com.apple.xpc.launchd|2026-12-01 06:02:00.055874 <Notice>: boot-mode set by sysctl: main",
        "[645765.851] guest     exec: pid 164 WindowServer",
        "[645767.943] guest     oneios-display: framebuffer opened by WindowServer[164], type 0: status 0, client "
                + "IOMobileFramebufferUserClient",
        "[645778.360] xnuhost I guest ready: first frame",
    };

    // ------------------------------------------------------------------ stages

    @Test
    public void macOSBootReachesItsStagesInOrder() {
        int[] expected = {1, 2, 3, 4, 4, 6, 7, 8, 9, 10};
        int stage = 0;
        for (int i = 0; i < MAC_BOOT.length; i++) {
            RootedBootStage.Reading r = RootedBootStage.follow(Collections.singletonList(MAC_BOOT[i]), stage, true);
            assertEquals("line " + i, expected[i], r.stage);
            stage = r.stage;
        }
    }

    @Test
    public void theWindowServerLinesAreMacOSsOnly() {
        List<String> ws = Arrays.asList(MAC_BOOT[7], MAC_BOOT[8]);
        assertEquals(9, RootedBootStage.follow(ws, 7, true).stage);
        // iOS's reading is as it was: these lines name no stage of iOS
        assertEquals(7, RootedBootStage.follow(ws, 7).stage);
        assertEquals(7, RootedBootStage.follow(ws, 7, false).stage);
        // and iOS's markers are no stage of macOS
        List<String> ios = Arrays.asList("guest backboardd[44]: started", "guest SpringBoard[55]: started",
                "guest Process[9] crashed: SpringBoard.");
        assertEquals(7, RootedBootStage.follow(ios, 7, true).stage);
        assertEquals(9, RootedBootStage.follow(ios, 7).stage);
    }

    @Test
    public void onlyWindowServersOwnExecLineCounts() {
        assertEquals(8, macStageOf("guest     exec: pid 164 WindowServer"));
        assertEquals(8, macStageOf("[  1.000] guest exec: pid 9 WindowServer"));
        assertEquals(0, macStageOf("guest     exec: pid 164 WindowServerHelper"));
        assertEquals(0, macStageOf("guest     exec: pid  WindowServer"));
        assertEquals(0, macStageOf("guest     exec: pid x WindowServer"));
        assertEquals(0, macStageOf("guest     exec: pid 340 Dock"));
        assertEquals(0, macStageOf("guest     oneios-display: IOMFBUUID 44726F69 (WindowServer's name of the display)"));
        assertEquals(0, macStageOf("guest     oneios-display: framebuffer opened by UserEventAgent[92], type 0"));
        assertEquals(9, macStageOf("guest     oneios-display: framebuffer opened by WindowServer[164], type 0"));
        // an engine line (not the console) with the same words is no stage
        assertEquals(0, macStageOf("xnuhost I exec: pid 1 WindowServer"));
    }

    private static int macStageOf(String line) {
        return RootedBootStage.follow(Collections.singletonList(line), 0, true).stage;
    }

    @Test
    public void macOSCaptionsNameMacOS() {
        assertEquals("macOS's system volume is mounted", RootedBootStage.caption(4, true));
        assertEquals("Making macOS's data: the first start takes a few minutes", RootedBootStage.caption(5, true));
        assertEquals("The window server is starting", RootedBootStage.caption(8, true));
        assertEquals("The window server has the display", RootedBootStage.caption(9, true));
        assertEquals("macOS runs; its first picture is still to come", RootedBootStage.caption(10, true));
        assertEquals("Stopping Android's framework", RootedBootStage.caption(0, true));
        assertEquals("Stopping Android's framework", RootedBootStage.caption(11, true));
        for (int stage = -1; stage <= RootedBootStage.TOP + 1; stage++) {
            assertEquals(RootedBootStage.caption(stage), RootedBootStage.caption(stage, false));
        }
        assertEquals("iOS's system volume is mounted", RootedBootStage.caption(4));
    }

    @Test
    public void anEndingNamesTheSystem() {
        RootedBootStage.Reading mac = RootedBootStage.follow(
                Arrays.asList("guest panic(cpu 0 caller 0xfffffe0007a1b2c3): wedged"), 3, true);
        assertEquals("The macOS kernel panicked: wedged", mac.howEnded());
        RootedBootStage.Reading ios = RootedBootStage.follow(
                Arrays.asList("guest panic(cpu 0 caller 0xfffffe0007a1b2c3): wedged"), 3);
        assertEquals("The iOS kernel panicked: wedged", ios.howEnded());
    }

    // ------------------------------------------------------------- the system

    @Test
    public void theGuestSetWordNamesTheSystem() {
        assertSame(RootedBootFrame.Guest.MAC, RootedBootFrame.guest("hostedmac"));
        assertSame(RootedBootFrame.Guest.IOS, RootedBootFrame.guest("hosted27"));
        assertSame(RootedBootFrame.Guest.IOS, RootedBootFrame.guest(""));
        assertSame(RootedBootFrame.Guest.IOS, RootedBootFrame.guest(null));
        assertSame(RootedBootFrame.Guest.IOS, RootedBootFrame.guest("HostedMac"));
        assertEquals("macOS 27", RootedBootFrame.Guest.MAC.title);
        assertEquals("iOS 27", RootedBootFrame.Guest.IOS.title);
        assertEquals(RootedBootFrame.TITLE, RootedBootFrame.Guest.IOS.title);
    }

    @Test
    public void theImageFolderIsTheSetsOfOneOfTheTwoPackages() {
        assertEquals("/data/data/com.asoft.ios.dev/files/hostedmac/image",
                RootedBootFrame.imageFolder("/data/data/com.asoft.ios.dev", "hostedmac"));
        assertEquals("/data/data/com.asoft.ios/files/hosted27/image",
                RootedBootFrame.imageFolder("/data/data/com.asoft.ios", ""));
        assertEquals("/data/data/com.asoft.ios/files/hosted27/image",
                RootedBootFrame.imageFolder("/data/data/com.asoft.ios", null));
        assertNull(RootedBootFrame.imageFolder("/data/data/com.other", "hostedmac"));
        assertNull(RootedBootFrame.imageFolder("/data/data/com.asoft.ios/../x", "hostedmac"));
        assertNull(RootedBootFrame.imageFolder("", "hostedmac"));
        assertNull(RootedBootFrame.imageFolder(null, "hostedmac"));
        assertNull(RootedBootFrame.imageFolder("/data/data/com.asoft.ios", "../hosted27"));
    }

    // ------------------------------------------------------------- the set's turn

    @Test
    public void confTurnReadsRotateAsTheEngineDoes() {
        assertEquals(1, RootedBootFrame.confTurn("task-va=macos\nrotate=90\n"));
        assertEquals(0, RootedBootFrame.confTurn("rotate=0"));
        assertEquals(2, RootedBootFrame.confTurn("rotate=180\r\n"));
        assertEquals(3, RootedBootFrame.confTurn("  rotate=270  \n"));
        assertEquals(1, RootedBootFrame.confTurn("rotate=270\nrotate=90\n"));
        assertEquals(-1, RootedBootFrame.confTurn("# rotate=90\nscale=2\n"));
        assertEquals(-1, RootedBootFrame.confTurn("rotate = 90\n"));
        assertEquals(-1, RootedBootFrame.confTurn("rotate=45\n"));
        assertEquals(-1, RootedBootFrame.confTurn("rotate=360\n"));
        assertEquals(-1, RootedBootFrame.confTurn("rotate=-90\n"));
        assertEquals(-1, RootedBootFrame.confTurn("rotate=\n"));
        assertEquals(-1, RootedBootFrame.confTurn("xrotate=90\n"));
        assertEquals(-1, RootedBootFrame.confTurn(""));
        assertEquals(-1, RootedBootFrame.confTurn(null));
    }

    @Test
    public void theRuntimeWinsThenTheOverlayThenTheSet() {
        assertEquals(0, RootedBootFrame.setTurn(null, null, null));
        assertEquals(1, RootedBootFrame.setTurn(null, null, "rotate=90"));
        assertEquals(2, RootedBootFrame.setTurn(null, "rotate=180", "rotate=90"));
        assertEquals(0, RootedBootFrame.setTurn("rotate=0", "rotate=180", "rotate=90"));
        assertEquals(1, RootedBootFrame.setTurn("scale=2", "hz=60", "rotate=90"));
    }

    @Test
    public void theSetsTurnIsReadFromTheStageAndTheSet() throws IOException {
        File stage = dir();
        File root = dir();
        String image = "/data/data/com.asoft.ios.dev/files/hostedmac/image";
        put(stage, "bin/app.path", "/data/data/com.asoft.ios.dev\n");
        put(stage, "bin/guest.set", "hostedmac\n");
        assertEquals(0, RootedBootFrame.setTurn(stage, root.getPath()));
        put(root, image.substring(1) + "/xnuhost.conf", "# macOS set\ntask-va=macos\nrotate=90\n");
        assertEquals(1, RootedBootFrame.setTurn(stage, root.getPath()));
        put(root, image.substring(1) + "/overlay/userland/xnuhost.conf", "rotate=270\n");
        assertEquals(3, RootedBootFrame.setTurn(stage, root.getPath()));
        put(stage, "runtime/xnuhost.conf", "rotate=0\n");
        assertEquals(0, RootedBootFrame.setTurn(stage, root.getPath()));
        // iOS 27's set is another folder: none of the files above is its
        File other = dir();
        put(other, "bin/app.path", "/data/data/com.asoft.ios.dev\n");
        assertEquals(0, RootedBootFrame.setTurn(other, root.getPath()));
        assertEquals(0, RootedBootFrame.setTurn(null, root.getPath()));
    }

    // ---------------------------------------------------- the display helper's turn

    @Test
    public void theHelpersTurnLineIsRead() {
        String log = "oneios-display: display projection set to the active mode 1440x3120\n"
                + "oneios-display: guest frame 3120x1440, stride 12480\n"
                + "oneios-display: display turned by 90 degrees as xnuhost asks: the layer space is 3120x1440\n";
        assertEquals(1, RootedBootFrame.displayTurn(log));
        assertEquals(2, RootedBootFrame.displayTurn("oneios-display: display turned by 180 degrees as xnuhost asks"));
        assertEquals(3, RootedBootFrame.displayTurn("oneios-display: display turned by 270 degrees"));
        assertEquals(0, RootedBootFrame.displayTurn("oneios-display: display turned by 45 degrees"));
        assertEquals(0, RootedBootFrame.displayTurn("oneios-display: display turned by x degrees"));
        assertEquals(0, RootedBootFrame.displayTurn("oneios-display: display turned by 90"));
        assertEquals(0, RootedBootFrame.displayTurn(
                "oneios-display: xnuhost asks for a turn by 90 degrees, but the display's projection is not ours"));
        assertEquals(0, RootedBootFrame.displayTurn(""));
        assertEquals(0, RootedBootFrame.displayTurn(null));
    }

    @Test
    public void theWatchKeepsTheTurnAndTheReturnTakesItToo() {
        String turned = "oneios-display: display projection set to the active mode 1440x3120\n"
                + "oneios-display: display turned by 90 degrees as xnuhost asks: the layer space is 3120x1440\n";
        RootedBootFrame.Watch w = new RootedBootFrame.Watch(0, RootedBootFrame.Guest.MAC);
        w.look(100, "running", "oneios-display: display projection set to the active mode 1440x3120\n", false);
        assertTrue(w.panelIsNative());
        assertEquals(0, w.panelTurn());
        w.look(200, "running", turned, false);
        assertEquals(1, w.panelTurn());
        w.look(300, "running", "", false);
        assertEquals(1, w.panelTurn());

        RootedBootFrame.Watch back = RootedBootFrame.Watch.forReturn(0, RootedBootFrame.Guest.MAC);
        back.look(100, "returning", turned, true);
        assertEquals(1, back.panelTurn());
        assertEquals(false, back.panelIsNative());
        assertNull(back.leave(100000));

        RootedBootFrame.Watch alone = new RootedBootFrame.Watch(0, 30000, RootedBootFrame.Guest.MAC);
        alone.look(100, "running", turned, true);
        assertEquals(0, alone.panelTurn());
    }

    // ------------------------------------------------------------- the texts

    @Test
    public void macOSPicturesSayMacOS() {
        RootedBootFrame.Watch w = new RootedBootFrame.Watch(0, RootedBootFrame.Guest.MAC);
        w.lines(Arrays.asList(MAC_BOOT).subList(0, 8));
        RootedBootFrame.Picture p = w.picture(28000);
        assertEquals("macOS 27", p.title);
        assertEquals("The window server is starting", p.line);
        assertEquals(8, p.bar);
        w.look(30000, "running", "", true);
        assertEquals("macOS draws", w.leave(31501));

        RootedBootFrame.Watch back = RootedBootFrame.Watch.forReturn(0, RootedBootFrame.Guest.MAC);
        assertEquals("Ending macOS", back.picture(10).line);
        back.lines(Arrays.asList("12:00:01 === [2/5] check ==="));
        assertEquals("Making sure nothing of macOS is left running", back.picture(10).line);
        assertEquals("Returning to Android", back.picture(10).title);

        RootedBootFrame.Watch alone = new RootedBootFrame.Watch(0, 13000, RootedBootFrame.Guest.MAC);
        assertEquals("macOS 27", alone.picture(500).title);
        assertEquals(RootedBootStage.caption(9, true), alone.picture(9500).line);

        RootedBootFrame.Watch panicked = new RootedBootFrame.Watch(0, RootedBootFrame.Guest.MAC);
        panicked.lines(Arrays.asList(MAC_BOOT[0], "guest panic(cpu 1 caller 0xfffffe0007000000): stuck"));
        assertEquals("The macOS kernel panicked: stuck", panicked.picture(10).line);
        // a new boot forgets the panic and still speaks of macOS
        panicked.lines(Arrays.asList(MAC_BOOT[0]));
        assertEquals("Reading the kernel", panicked.picture(20).line);
    }

    @Test
    public void iOSPicturesAreAsBefore() {
        RootedBootFrame.Watch w = new RootedBootFrame.Watch(0);
        assertEquals("iOS 27", w.picture(10).title);
        w.look(30000, "running", "", true);
        assertEquals("iOS draws", w.leave(31501));
        assertEquals("Ending iOS", RootedBootFrame.Watch.forReturn(0).picture(10).line);
        assertEquals("Making sure nothing of iOS is left running", RootedBootFrame.returnCaption(2));
        // the macOS lines are no stage of iOS's watch
        RootedBootFrame.Watch ios = new RootedBootFrame.Watch(0);
        ios.lines(Arrays.asList(MAC_BOOT));
        assertEquals(10, ios.picture(10).bar);
        RootedBootFrame.Watch upTo9 = new RootedBootFrame.Watch(0);
        upTo9.lines(Arrays.asList(MAC_BOOT).subList(0, 9));
        assertEquals(7, upTo9.picture(10).bar);
    }

    // -------------------------------------------------------- the placement

    @Test
    public void noTurnIsTheBufferAsItIs() {
        RootedBootFrame.Placement p = RootedBootFrame.place(1440, 3120, 0, 0);
        assertEquals(0, p.quarters);
        assertEquals(1440, p.width);
        assertEquals(3120, p.height);
        assertArrayEquals(new float[] {10f, 20f}, p.map(10f, 20f), 0f);
        RootedBootFrame.Placement turned = RootedBootFrame.place(3120, 1440, 1, 1);
        assertEquals(0, turned.quarters);
        assertEquals(3120, turned.width);
    }

    @Test
    public void aQuarterTurnPutsTheLandscapePictureWhereTheTurnedTouchesGo() {
        // The phone turned a quarter counter-clockwise (rotate=90, ROTATION_90) while the layer still lies as the
        // panel does: xnuhost turns a touch at panel (x, y) into (y, 1440 - x) of the landscape frame (input.c,
        // checked by taps on the S25), so a point (X, Y) of the landscape picture must land on panel (1440 - Y, X).
        RootedBootFrame.Placement p = RootedBootFrame.place(1440, 3120, 1, 0);
        assertEquals(1, p.quarters);
        assertEquals(3120, p.width);
        assertEquals(1440, p.height);
        float[][] points = {{0f, 0f}, {3120f, 0f}, {0f, 1440f}, {3120f, 1440f}, {1560f, 516f}, {793f, 1359f}};
        for (float[] pt : points) {
            assertArrayEquals(new float[] {1440f - pt[1], pt[0]}, p.map(pt[0], pt[1]), 0.001f);
        }
    }

    @Test
    public void everyTurnKeepsThePictureInsideTheBuffer() {
        for (int content = 0; content < 4; content++) {
            for (int layer = 0; layer < 4; layer++) {
                int bw = layer % 2 == 0 ? 1440 : 3120;
                int bh = layer % 2 == 0 ? 3120 : 1440;
                RootedBootFrame.Placement p = RootedBootFrame.place(bw, bh, content, layer);
                assertEquals(((content - layer) % 4 + 4) % 4, p.quarters);
                assertEquals(90f * p.quarters, p.degrees, 0f);
                float[][] corners = {{0f, 0f}, {p.width, 0f}, {0f, p.height}, {p.width, p.height}};
                float minX = Float.MAX_VALUE;
                float minY = Float.MAX_VALUE;
                float maxX = -Float.MAX_VALUE;
                float maxY = -Float.MAX_VALUE;
                for (float[] c : corners) {
                    float[] at = p.map(c[0], c[1]);
                    minX = Math.min(minX, at[0]);
                    minY = Math.min(minY, at[1]);
                    maxX = Math.max(maxX, at[0]);
                    maxY = Math.max(maxY, at[1]);
                }
                String where = content + "/" + layer;
                assertEquals(where, 0f, minX, 0.001f);
                assertEquals(where, 0f, minY, 0.001f);
                assertEquals(where, bw, maxX, 0.001f);
                assertEquals(where, bh, maxY, 0.001f);
            }
        }
    }

    /** Panels the macOS picture is drawn on: the S25 both ways, other phones, a tablet, a small one. */
    private static final int[][] SIZES = {{1440, 3120}, {3120, 1440}, {1080, 2340}, {2340, 1080}, {1080, 1920},
        {1920, 1080}, {1600, 2560}, {2560, 1600}, {720, 1280}, {1280, 720}};

    @Test
    public void theNotebookTheRingAndTheTextsFitEveryPanel() {
        for (int[] size : SIZES) {
            int w = size[0];
            int h = size[1];
            String where = w + "x" + h;
            RootedBootFrame.MacPlace at = new RootedBootFrame.MacPlace(w, h);
            assertEquals(where, w > h, at.wide);
            float over = at.lidWidth * RootedBootFrame.MacPlace.BASE_OVER;
            float left = at.lidLeft - over;
            float right = at.lidLeft + at.lidWidth + over;
            float bottom = at.lidTop + at.lidHeight + at.baseHeight;
            // the notebook's outline inside the panel, above the way back's room
            assertTrue(where, left >= 0f && right <= w && at.lidTop >= 0f);
            assertTrue(where, bottom <= at.hintTop);
            // the screen inside the lid, the ring and its line inside the screen
            assertTrue(where, at.screenLeft > at.lidLeft && at.screenRight < at.lidLeft + at.lidWidth);
            assertTrue(where, at.screenTop > at.lidTop && at.screenBottom < at.lidTop + at.lidHeight);
            float reach = at.ringRadius + at.ringStroke / 2f;
            assertTrue(where, at.ringY - reach > at.screenTop && at.ringY + reach < at.screenBottom);
            assertTrue(where, at.ringX - reach > at.screenLeft && at.ringX + reach < at.screenRight);
            // the texts: beside the notebook and inside the panel when wide, under it when not; above the way back
            if (at.wide) {
                assertTrue(where, at.textX >= right + 16f * at.u);
                assertTrue(where, at.textX + at.foldWidth <= w);
                assertTrue(where, at.titleBase - 22f * at.u >= 0f);
            } else {
                assertEquals(where, w / 2f, at.textX, 0.01f);
                assertTrue(where, at.titleBase - 22f * at.u > bottom);
                assertTrue(where, at.foldWidth <= w);
            }
            assertTrue(where, at.textsBottom() < at.hintTop);
            assertTrue(where, at.hintWidth <= w);
        }
    }

    @Test
    public void theS25sPicturesAreTheDrawnOnes() {
        // the sizes the proposal drawings (notes/patches/macos-bootscreen-2026-12-01, A2) were made at
        RootedBootFrame.MacPlace land = new RootedBootFrame.MacPlace(3120, 1440);
        assertEquals(300f * land.u, land.lidWidth, 0.5f);
        assertTrue(land.textX > 0.5f * 3120 && land.textX < 0.6f * 3120);
        RootedBootFrame.MacPlace port = new RootedBootFrame.MacPlace(1440, 3120);
        assertEquals(272f * port.u, port.lidWidth, 0.5f);
        assertEquals(0.33f * 3120, (port.lidTop + port.lidTop + port.lidHeight + port.baseHeight) / 2f, 0.5f);
        // the ring keeps the iOS ring's proportion of line to radius
        assertEquals(land.ringRadius / 28f, land.ringStroke, 0.001f);
    }

    @Test
    public void theMapIsTheCanvasMoveAndTurn() {
        // Canvas.translate(dx, dy) then rotate(degrees): a point is turned clockwise (y down) and then moved.
        for (int q = 0; q < 4; q++) {
            RootedBootFrame.Placement p = RootedBootFrame.place(1440, 3120, q, 0);
            double a = Math.toRadians(p.degrees);
            float x = 123f;
            float y = 45f;
            float rx = (float) (x * Math.cos(a) - y * Math.sin(a)) + p.dx;
            float ry = (float) (x * Math.sin(a) + y * Math.cos(a)) + p.dy;
            assertArrayEquals("quarters " + q, new float[] {rx, ry}, p.map(x, y), 0.01f);
        }
    }
}
