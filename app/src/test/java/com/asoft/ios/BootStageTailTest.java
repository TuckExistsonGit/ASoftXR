package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.After;
import org.junit.Test;

/** The rootless boot screen's reading of the engine's log. */
public class BootStageTailTest {
    private File log;

    @After
    public void deleteFile() {
        if (log != null) {
            log.delete();
        }
    }

    private File temp() throws IOException {
        log = File.createTempFile("xnuhost", ".log");
        return log;
    }

    private static void write(File f, String text, boolean append) throws IOException {
        try (FileOutputStream out = new FileOutputStream(f, append)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static final String ABI = "[    0.010] xnuhost I xnuhost: session ABI 1\n";
    private static final String KERNEL = "[    0.500] xnuhost I cpu0: entering the kernel at 0xfffffe0007004000\n";
    private static final String DARWIN = "[    1.000] guest Darwin Kernel Version 27.0.0: root:xnu\n";
    private static final String FIRST = "[   80.000] xnuhost I guest ready: first frame\n";

    @Test
    public void theStageFollowsTheLogAsItGrows() throws IOException {
        BootStageTail t = new BootStageTail(temp());
        write(log, ABI, false);
        assertTrue(t.poll(true));
        assertEquals(1, t.stage());
        write(log, KERNEL + DARWIN, true);
        assertTrue(t.poll(true));
        assertEquals(3, t.stage());
        assertFalse(t.poll(true));
        assertEquals(3, t.stage());
    }

    @Test
    public void aFirstStartIsReadOnAfterTheFirstPictureUntilLsdIsDone() throws IOException {
        BootStageTail t = new BootStageTail(temp());
        write(log, ABI + KERNEL + "[    3.500] guest     oneios-ls-state: no LaunchServices database or marker in any data container"
                + " (lsd builds the database)\n" + FIRST, false);
        assertTrue(t.poll(true));
        assertEquals(RootedBootStage.TOP, t.stage());
        assertFalse(t.finished());
        write(log, "[   84.000] guest     oneios-cpu: 10 s: backboardd[55] 102%, lsd[96] 95%\n", true);
        t.poll(true);
        assertFalse(t.finished());
        write(log, "[  204.000] guest     oneios-cpu: 10 s: SpringBoard[32] 40%\n", true);
        t.poll(true);
        assertTrue(t.finished());
        assertFalse(t.firstRun.holds(0));
    }

    @Test
    public void nothingIsReadWhileTheLogMayBeTheRunBeforesAndItIsReadFromItsStartAfter() throws IOException {
        BootStageTail t = new BootStageTail(temp());
        // the last run's whole boot is still in the file
        write(log, ABI + KERNEL + DARWIN + FIRST, false);
        assertFalse(t.poll(false));
        assertFalse(t.poll(false));
        assertEquals(0, t.stage());
        assertFalse(t.finished());
        // the run's own log replaces it, shorter than the old one
        write(log, ABI, false);
        assertTrue(t.poll(true));
        assertEquals(1, t.stage());
    }

    @Test
    public void anUnfinishedLastLineWaitsForItsEnd() throws IOException {
        BootStageTail t = new BootStageTail(temp());
        write(log, ABI + "[    0.500] xnuhost I cpu0: entering the ke", false);
        t.poll(true);
        assertEquals(1, t.stage());
        write(log, "rnel at 0xfffffe0007004000\n", true);
        t.poll(true);
        assertEquals(2, t.stage());
    }

    @Test
    public void aMissingLogIsNothingYet() throws IOException {
        File f = temp();
        assertTrue(f.delete());
        BootStageTail t = new BootStageTail(f);
        assertFalse(t.poll(true));
        assertEquals(0, t.stage());
        write(f, ABI, false);
        assertTrue(t.poll(true));
        assertEquals(1, t.stage());
    }

    @Test
    public void itStopsAfterTheFirstFrame() throws IOException {
        BootStageTail t = new BootStageTail(temp());
        write(log, ABI + KERNEL + FIRST, false);
        assertTrue(t.poll(true));
        assertEquals(RootedBootStage.TOP, t.stage());
        assertTrue(t.finished());
        write(log, ABI, true);
        assertFalse(t.poll(true));
        assertEquals(RootedBootStage.TOP, t.stage());
    }

    @Test
    public void aLogOfSeveralMegabytesIsTakenInBoundedPieces() throws IOException {
        BootStageTail t = new BootStageTail(temp());
        StringBuilder noise = new StringBuilder();
        for (int i = 0; i < 20000; i++) {
            noise.append("[   10.000] guest some console noise that is of no use to the stage, line ").append(i).append('\n');
        }
        write(log, ABI, false);
        // 5 MiB of lines, then the kernel's line at the very end
        for (int i = 0; i < 3; i++) {
            write(log, noise.toString(), true);
        }
        for (int i = 0; i < 2; i++) {
            write(log, noise.toString(), true);
        }
        write(log, KERNEL, true);
        assertTrue(log.length() > 4 * 1024 * 1024);
        int calls = 0;
        while (t.stage() < 2 && calls < 10) {
            t.poll(true);
            calls++;
        }
        assertEquals(2, t.stage());
        assertTrue("calls: " + calls, calls >= 1 && calls <= 3);
    }

    @Test
    public void aNewBootInTheSameLogStartsTheStagesAgain() throws IOException {
        BootStageTail t = new BootStageTail(temp());
        write(log, ABI + KERNEL + DARWIN, false);
        t.poll(true);
        assertEquals(3, t.stage());
        write(log, ABI, true);
        assertTrue(t.poll(true));
        assertEquals(1, t.stage());
    }

    @Test
    public void stageZeroSaysTheStartAndTheRestKeepTheirWords() {
        assertEquals("Starting iOS 27", BootText.caption(0));
        for (int stage = 1; stage <= RootedBootStage.TOP; stage++) {
            assertEquals(RootedBootStage.caption(stage), BootText.caption(stage));
        }
        // a first start makes the guest's data: stage 5 keeps its words
        assertTrue(BootText.caption(5).contains("first start"));
        assertEquals("iOS 27", BootText.TITLE);
    }
}
