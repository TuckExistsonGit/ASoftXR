package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** NativeTool.run over a fake tool: this JVM's own `java` running Fake below, so the test needs no shell. */
public class NativeToolTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** The fake tool: prints what its first argument says. */
    public static final class Fake {
        public static void main(String[] a) throws Exception {
            switch (a[0]) {
                case "ok":
                    System.out.println("ASOFT: progress 1 Checking the inputs");
                    System.out.println("ASOFT: hosted27 kit checked against kit.sums (14 files)");
                    System.out.println("ASOFT: progress 100 Done");
                    break;
                case "fail":
                    System.out.println("ASOFT: progress 20 Pairing");
                    System.out.println("ASOFT: hosted27-fail match: prelink match failed (exit 1)");
                    System.exit(4);
                    break;
                case "hang":
                    System.out.println("ASOFT: progress 5 Working");
                    System.out.flush();
                    Thread.sleep(120_000);
                    break;
                case "killed":
                    Runtime.getRuntime().halt(137);
                    break;
                default:
                    System.exit(99);
            }
        }
    }

    private static class Said implements NativeTool.Listener {
        final List<String> lines = new ArrayList<>();
        final List<String> progress = new ArrayList<>();

        @Override
        public void progress(int pct, String text) {
            progress.add(pct + ":" + text);
        }

        @Override
        public void line(String text) {
            lines.add(text);
        }
    }

    private static String java() {
        return new File(System.getProperty("java.home"), "bin/java").getPath();
    }

    private List<String> args(String mode) {
        return Arrays.asList("-cp", System.getProperty("java.class.path"), "com.asoft.ios.NativeToolTest$Fake", mode);
    }

    @Test
    public void progressLinesAreSeparatedFromTheRest() throws Exception {
        Said s = new Said();
        NativeTool.Result r = NativeTool.run(java(), args("ok"), tmp.getRoot(), s, () -> false);
        assertEquals(0, r.rc);
        assertEquals(Arrays.asList("1:Checking the inputs", "100:Done"), s.progress);
        assertEquals(Arrays.asList("ASOFT: hosted27 kit checked against kit.sums (14 files)"), s.lines);
    }

    @Test
    public void aFailureKeepsItsLineAndItsCode() throws Exception {
        Said s = new Said();
        NativeTool.Result r = NativeTool.run(java(), args("fail"), tmp.getRoot(), s, () -> false);
        assertEquals(4, r.rc);
        assertEquals(Arrays.asList("ASOFT: hosted27-fail match: prelink match failed (exit 1)"), s.lines);
        assertEquals("ASOFT: hosted27-fail match: prelink match failed (exit 1)", r.tail.get(r.tail.size() - 1));
        assertFalse(r.killed());
    }

    @Test
    public void aProcessKilledBySignalNineReadsAsKilled() throws Exception {
        NativeTool.Result r = NativeTool.run(java(), args("killed"), tmp.getRoot(), new Said(), () -> false);
        assertEquals(137, r.rc);
        assertTrue(r.killed());
    }

    @Test
    public void aStopEndsTheProcessAndSaysStopped() throws Exception {
        AtomicBoolean stop = new AtomicBoolean();
        Said s = new Said() {
            @Override
            public void progress(int pct, String text) {
                super.progress(pct, text);
                stop.set(true);
            }
        };
        long t0 = System.currentTimeMillis();
        IOException e = assertThrows(IOException.class, () -> NativeTool.run(java(), args("hang"), tmp.getRoot(), s, stop::get));
        assertEquals("stopped", e.getMessage());
        assertTrue("it waited for the process", System.currentTimeMillis() - t0 < 60_000);
    }

    @Test
    public void aToolThatIsNotThereSaysSoAndWhatToDo() {
        IOException e = assertThrows(IOException.class,
                () -> NativeTool.run(new File(tmp.getRoot(), "libasoftsetup.so").getPath(), new ArrayList<>(), tmp.getRoot(), new Said(), () -> false));
        assertTrue(e.getMessage(), e.getMessage().contains("this build has no libasoftsetup.so"));
    }

    @Test
    public void progressLinesAreParsedOnlyWhenTheyAreOne() {
        assertEquals(40, NativeTool.parseProgress("ASOFT: progress 40 Pairing what is left")[0]);
        assertEquals("Pairing what is left", NativeTool.parseProgress("ASOFT: progress 40 Pairing what is left")[1]);
        assertEquals(100, NativeTool.parseProgress("ASOFT: progress 100")[0]);
        assertEquals("", NativeTool.parseProgress("ASOFT: progress 100")[1]);
        assertEquals(100, NativeTool.parseProgress("ASOFT: progress 400 x")[0]);
        assertNull(NativeTool.parseProgress("ASOFT: progress x y"));
        assertNull(NativeTool.parseProgress("ASOFT: hosted27 ok"));
        assertNull(NativeTool.parseProgress("progress 5 x"));
        assertNotNull(NativeTool.parseProgress("ASOFT: progress 0 x"));
    }
}
