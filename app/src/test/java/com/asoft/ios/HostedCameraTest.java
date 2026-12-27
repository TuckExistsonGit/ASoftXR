package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;

/** iOS's camera on the app's side: when one is open (HostedCameraRules), and the messages, sizes and turns (HostedCameraWire). */
public class HostedCameraTest {
    private static final HostedCameraWire.Request FRONT = new HostedCameraWire.Request(HostedCameraWire.FRONT, 1440, 1080, 30),
            BACK = new HostedCameraWire.Request(HostedCameraWire.WIDE, 1920, 1080, 30);

    /** What the rules did, in order; fails when two cameras would be open at once. */
    private static final class Log implements HostedCameraRules.Acts {
        final StringBuilder said = new StringBuilder();
        boolean permitted, open;

        @Override
        public boolean permitted() {
            return permitted;
        }

        @Override
        public void ask() {
            said.append("ask ");
        }

        @Override
        public void open(HostedCameraWire.Request r) {
            assertTrue(permitted);
            assertFalse(open);
            open = true;
            said.append("open").append(r.role).append(' ');
        }

        @Override
        public void close() {
            assertTrue(open);
            open = false;
            said.append("close ");
        }

        @Override
        public void state(int errno, boolean running) {
            said.append(running ? "running " : "off" + errno + " ");
        }

        String take() {
            String s = said.toString().trim();
            said.setLength(0);
            return s;
        }
    }

    @Test
    public void thePermissionIsAskedAtTheFirstUseOnly() {
        Log a = new Log();
        HostedCameraRules r = new HostedCameraRules(a, false);
        r.front(true);
        assertEquals("", a.take());                     // the screen alone asks nothing and opens nothing
        r.start(FRONT);
        r.start(FRONT);                                 // iOS tries again while the question is up
        assertEquals("ask", a.take());
        a.permitted = true;
        r.answered(true);
        r.running();
        assertEquals("open2 running", a.take());
        r.stop();
        r.start(BACK);
        assertEquals("close off0 open1", a.take());
    }

    @Test
    public void refusedIsToldAtOnceAndNotAskedAgain() {
        Log a = new Log();
        HostedCameraRules r = new HostedCameraRules(a, false);
        r.front(true);
        r.start(FRONT);
        r.answered(false);
        assertEquals("ask off13", a.take());
        assertTrue(r.refused());
        r.start(FRONT);
        assertEquals("off13", a.take());
        HostedCameraRules next = new HostedCameraRules(a, r.refused());     // the screen opened again in the same run of the app
        next.front(true);
        next.start(BACK);
        assertEquals("off13", a.take());
        a.permitted = true;                             // given in Android's settings later
        next.start(BACK);
        assertEquals("open1", a.take());
    }

    @Test
    public void aQuestionWithoutAnAnswerIsAskedAgain() {
        Log a = new Log();
        HostedCameraRules r = new HostedCameraRules(a, false);
        r.front(true);
        r.start(FRONT);
        r.answered(null);
        r.start(FRONT);
        assertEquals("ask off13 ask", a.take());
    }

    @Test
    public void iosStopsWhileTheQuestionIsUp() {
        Log a = new Log();
        HostedCameraRules r = new HostedCameraRules(a, false);
        r.front(true);
        r.start(FRONT);
        r.stop();
        a.permitted = true;
        r.answered(true);
        assertEquals("ask off0", a.take());             // the yes opens no camera nobody wants
    }

    @Test
    public void theCameraClosesWithItsClientAndWithTheScreen() {
        Log a = new Log();
        a.permitted = true;
        HostedCameraRules r = new HostedCameraRules(a, false);
        r.start(FRONT);
        assertEquals("off16", a.take());                // behind another app: none
        r.front(true);
        r.start(FRONT);
        r.running();
        r.stop();
        r.stop();
        assertEquals("open2 running close off0 off0", a.take());
        r.start(FRONT);
        r.front(false);
        assertFalse(a.open);
        r.running();                                    // late callbacks of the closed camera say nothing
        r.ended(HostedCameraWire.EBUSY);
        assertEquals("open2 close", a.take());
        r.front(true);
        assertEquals("", a.take());                     // back in front: iOS has to ask again
    }

    @Test
    public void theAnswerComesBehindAnotherApp() {
        Log a = new Log();
        HostedCameraRules r = new HostedCameraRules(a, false);
        r.front(true);
        r.start(FRONT);
        r.front(false);
        a.permitted = true;
        r.answered(true);
        assertEquals("ask", a.take());
    }

    @Test
    public void anotherAppTakesTheCamera() {
        Log a = new Log();
        a.permitted = true;
        HostedCameraRules r = new HostedCameraRules(a, false);
        r.front(true);
        r.start(BACK);
        r.running();
        r.ended(HostedCameraWire.EBUSY);
        assertEquals("open1 running close off16", a.take());
        r.start(BACK);                                  // iOS's plug-in tries again by itself
        assertEquals("open1", a.take());
    }

    @Test
    public void switchingCamerasClosesTheFirst() {
        Log a = new Log();
        a.permitted = true;
        HostedCameraRules r = new HostedCameraRules(a, false);
        r.front(true);
        r.start(BACK);
        r.start(FRONT);
        assertEquals("open1 close open2", a.take());
        r.start(new HostedCameraWire.Request(5, 0, 0, 0));
        assertEquals("close off19", a.take());
        r.start(null);
        assertEquals("off19", a.take());
    }

    @Test
    public void theTurnFollowsThePhone() {
        // the usual sensors: 90 on the back, 270 on the front; the phone upright, turned left (90), upside down, turned right
        int[] back = {90, 0, 270, 180}, front = {270, 0, 90, 180};
        for (int i = 0; i < 4; i++) {
            assertEquals(back[i], HostedCameraWire.upright(90, i * 90, false));
            assertEquals(front[i], HostedCameraWire.upright(270, i * 90, true));
        }
    }

    @Test
    public void theMessagesAreTheEngines() {
        byte[] m = HostedCameraWire.message(HostedCameraWire.START, 0, HostedCameraWire.FRONT, 1440, 1080, 30, 0);
        assertEquals(32, m.length);
        HostedCameraWire.Request r = HostedCameraWire.request(m, 32);
        assertEquals(2, r.role);
        assertEquals(1440, r.width);
        assertEquals(1080, r.height);
        assertEquals(30, r.fps);
        byte[] f = HostedCameraWire.message(HostedCameraWire.FRAME, 0, 0, 0, 0, 0, 0x0102030405L);
        assertEquals(6, f[0]);
        assertEquals(5, f[24]);
        assertEquals(1, f[28]);
        assertNull(HostedCameraWire.request(f, 32));
        assertNull(HostedCameraWire.request(m, 31));
        assertEquals(0, HostedCameraWire.kind(m, 12));
        assertNull(HostedCameraWire.request(HostedCameraWire.message(HostedCameraWire.START, 0, 1, 4000, 3000, 30, 0), 32));
        assertNull(HostedCameraWire.request(HostedCameraWire.message(HostedCameraWire.START, 0, 1, -1, 1080, 30, 0), 32));
    }

    @Test
    public void sizesAndRates() {
        int[][] have = {{4000, 3000}, {1920, 1080}, {1440, 1080}, {1280, 720}, {640, 480}, {1088, 1088}};
        assertArrayEquals(new int[] {1440, 1080}, HostedCameraWire.size(have, 1440, 1080));
        assertArrayEquals(new int[] {1280, 720}, HostedCameraWire.size(have, 1600, 900));
        assertArrayEquals(new int[] {640, 480}, HostedCameraWire.size(new int[][] {{640, 480}, {1280, 720}}, 1440, 1080));
        assertArrayEquals(new int[] {1280, 720}, HostedCameraWire.size(new int[][] {{1280, 720}}, 1440, 1080));
        assertNull(HostedCameraWire.size(new int[][] {{4000, 3000}}, 1440, 1080));
        int[][] rates = {{15, 15}, {15, 30}, {30, 30}, {24, 24}, {15, 60}, {60, 60}};
        assertArrayEquals(new int[] {30, 30}, HostedCameraWire.rate(rates, 30));
        assertArrayEquals(new int[] {60, 60}, HostedCameraWire.rate(rates, 60));
        assertArrayEquals(new int[] {15, 30}, HostedCameraWire.rate(new int[][] {{15, 30}, {15, 15}}, 60));
        assertNull(HostedCameraWire.rate(new int[0][], 30));
    }

    private static File addon(String... names) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN);
        b.put("NGPUADD2".getBytes(StandardCharsets.ISO_8859_1)).putInt(names.length).putInt(0).putLong(0);
        for (String n : names) {
            byte[] t = n.getBytes(StandardCharsets.UTF_8);
            b.putInt(t.length + 1).putInt(0755).putLong(99).putLong(5);
            b.put(t).put(new byte[(t.length + 1 + 7 & ~7) - t.length]).put(new byte[8]);
        }
        File f = File.createTempFile("camera", ".addon");
        f.deleteOnExit();
        Files.write(f.toPath(), java.util.Arrays.copyOf(b.array(), b.position()));
        return f;
    }

    @Test
    public void theEngineIsAskedOnlyWithThePlugIn() throws IOException {
        File with = addon("a/b", "xpc/launchd.plist", HostedCameraWire.PLUGIN), without = addon("a/b", "xpc/launchd.plist");
        assertEquals(Collections.singletonList("camera-socket=1"), HostedCameraWire.sets(true, true, with));
        assertEquals(Collections.emptyList(), HostedCameraWire.sets(true, true, without));
        assertEquals(Collections.emptyList(), HostedCameraWire.sets(false, true, with));
        assertEquals(Collections.emptyList(), HostedCameraWire.sets(true, false, with));
        assertEquals(Collections.emptyList(), HostedCameraWire.sets(true, true, new File("/nonexistent/add-on")));
        byte[] cut = head(with, 60);
        Files.write(with.toPath(), cut);
        assertFalse(HostedCameraWire.addonHas(with, HostedCameraWire.PLUGIN));
    }

    private static byte[] head(File f, int n) throws IOException {
        return java.util.Arrays.copyOf(Files.readAllBytes(f.toPath()), n);
    }

    @Test
    public void thePermissionIsInTheManifestAndNoCameraIsRequired() throws IOException {
        String m = new String(Files.readAllBytes(new File("src/main/AndroidManifest.xml").toPath()), StandardCharsets.UTF_8);
        assertTrue(m.contains("android.permission.CAMERA\""));
        int at = 0, n = 0;
        while ((at = m.indexOf("android.hardware.camera", at)) >= 0) {
            assertTrue(m.substring(at, m.indexOf("/>", at)).contains("required=\"false\""));
            at++;
            n++;
        }
        assertEquals("iOS's four and visionOS's camera.ar", 5, n);
    }
}
