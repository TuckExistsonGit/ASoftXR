package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import org.junit.Test;

/** The first start's words and how long the boot screen stays for it; the lines are those of real logs. */
public class BootFirstRunTest {
    private static final String BUILDS = "[799094.093] guest     oneios-ls-state: no LaunchServices database or marker in any data container"
            + " (lsd builds the database)";
    private static final String KEPT = "[799545.966] guest     oneios-ls-state: lsd 34E3D4F6-3280-42BA-A214-54776A89C58F:"
            + " com.apple.LaunchServices-35651616-v2.csstore 12070912 bytes, modified 435 s ago (the database)";
    private static final String CUT = "[799545.966] guest     oneios-ls-state: lsd 34E3D4F6-3280-42BA-A214-54776A89C58F:"
            + " com.apple.LaunchServices-35651616-v2(c7d04aa2~).csstore 12070912 bytes, modified 213 s ago (the database)";
    private static final String CONTENT = "[799545.966] guest     oneios-ls-state: lsd 34E3D4F6-3280-42BA-A214-54776A89C58F:"
            + " SystemDataOnly-com.apple.LaunchServices-35651616-v2.csstore 11808608 bytes, modified 214 s ago (the system content's database)";
    private static final String ICONS = "[799545.967] guest     oneios-icons-state: no drawn-icon store (iconservicesagent draws every icon)";
    private static final String BUSY = "[799153.729] guest     oneios-cpu: 10 s: backboardd[55] 102%, lsd[96] 95%, biomed[41] 23%";
    private static final String BUSY_FIRST = "[799163.747] guest     oneios-cpu: 10 s: lsd[96] 95%, backboardd[55] 75%";
    private static final String QUIET = "[799764.000] guest     oneios-cpu: 10 s: SpringBoard[32] 60%, backboardd[55] 40%";

    private static void read(BootFirstRun r, String... lines) {
        for (String l : lines) {
            r.follow(Collections.singletonList(l));
        }
    }

    @Test
    public void aLaterStartIsAsItWas() {
        BootFirstRun r = new BootFirstRun();
        read(r, KEPT, CONTENT, ICONS, BUSY, QUIET);
        assertFalse(r.first());
        assertFalse(r.holds(0));
        assertEquals("launchd is up", r.caption(7, "launchd is up", false));
    }

    @Test
    public void aFirstStartHoldsUntilLsdLeavesTheCpuLine() {
        for (String busy : new String[] {BUSY, BUSY_FIRST}) {
            BootFirstRun r = new BootFirstRun();
            read(r, BUILDS, QUIET);
            assertTrue("lsd has not begun: the quiet line before it ends nothing", r.holds(0));
            read(r, busy);
            assertTrue(r.holds(BootFirstRun.SILENT_MS - 1));
            read(r, QUIET);
            assertFalse(r.holds(0));
            assertTrue(r.first());
        }
    }

    @Test
    public void aStartThatWasCutIsMadeAgain() {
        for (String[] lines : new String[][] {{CUT, CONTENT, ICONS}, {CONTENT, ICONS}}) {
            BootFirstRun r = new BootFirstRun();
            read(r, lines);
            assertTrue(r.first());
            read(r, BUSY);
            assertTrue(r.holds(0));
        }
    }

    @Test
    public void aFoldableIsDoneWhenIosHasSettledOnOnePanel() {
        BootFirstRun r = new BootFirstRun();
        read(r, "[856102.871] xnuhost I fold: first frame on the cover panel", BUILDS,
                "[856136.579] xnuhost I fold: iOS switched the cover panel on", BUSY, QUIET);
        assertTrue("lsd is done and the logo is still on the open panel", r.holds(60_000));
        assertFalse("not longer than a silent log", r.holds(BootFirstRun.SILENT_MS));
        read(r, "[856295.776] xnuhost I fold: iOS still has the cover on at 180 degrees, the angle sent again (32)");
        assertTrue(r.holds(0));
        read(r, "[856328.548] xnuhost I fold: iOS switched the cover panel off");
        assertFalse(r.holds(0));
    }

    @Test
    public void aMovingPictureEndsItWithoutTheCpuLine() {
        BootFirstRun r = new BootFirstRun();
        read(r, BUILDS, BUSY, "[314798.459] guest     oneios-display: swap 9 accepted (reason 0)",
                "[314798.460] guest     oneios-display: swap chain made");
        assertTrue(r.holds(0));
        read(r, "[314798.858] guest     oneios-display: swap 33 accepted (reason 0)");
        assertFalse(r.holds(0));
    }

    @Test
    public void itHoldsAsLongAsLsdIsReportedAndOnlySilenceEndsItByTime() {
        BootFirstRun r = new BootFirstRun();
        read(r, BUILDS);
        for (int i = 1; i <= 100; i++) {        // a slow phone: over a quarter of an hour of reports
            read(r, BUSY);
            assertEquals(i, r.reports());
            assertTrue(r.holds(10_000));
        }
        assertFalse(r.holds(BootFirstRun.SILENT_MS));
        read(r, QUIET);
        assertFalse(r.holds(0));
    }

    @Test
    public void macOSsNewStoreSaysItAndHoldsNothing() {
        BootFirstRun r = new BootFirstRun();
        read(r, "[    5.441] guest     OneiOS Data: first start: /sbin/newfs_apfs -e -x -v Data /dev/disk2");
        assertTrue(r.first());
        assertFalse(r.holds(0));
    }

    @Test
    public void theWordsComeWithLaunchdAndTheTapOnlyWhileHeld() {
        BootFirstRun r = new BootFirstRun();
        read(r, BUILDS);
        assertEquals("x", r.caption(5, "x", false));
        assertTrue(r.caption(6, "x", false).startsWith("First start: "));
        assertFalse(r.caption(9, "x", false).contains("Tap"));
        assertTrue(r.caption(10, "x", true).endsWith("Tap to look."));
    }

    @Test
    public void aNewBootInTheSameLogBeginsAgain() {
        BootFirstRun r = new BootFirstRun();
        read(r, BUILDS, BUSY, "[    0.010] xnuhost I xnuhost: session ABI 1", KEPT);
        assertFalse(r.first());
        assertFalse(r.holds(0));
    }
}
