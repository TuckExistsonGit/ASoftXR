package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class RootedEndTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static List<String> l(String... a) {
        return new ArrayList<>(Arrays.asList(a));
    }

    /** A status of a stage whose last session is closed, with the given rows. */
    private static RootedStatus status(String... rows) {
        List<String> r = l("stage present", "session none returned");
        r.addAll(Arrays.asList(rows));
        return RootedStatus.parse(r, l());
    }

    private static final HostedSystem MAC = HostedSystem.MACOS;

    // -- which end is bad

    @Test
    public void theEngineEndingByItselfIsBad() {
        RootedEnd.Bad b = RootedEnd.judge(status("cause engine 1800000100 booted", "outcome inplace 1800000105 boot-id",
                "run 1800000000 1800000060 1800000100"), MAC);
        assertNotNull(b);
        assertEquals("rooted-1800000100", b.key);
        assertEquals(1800000100L, b.endSec);
        assertTrue(b.how, b.how.contains("the engine ended unexpectedly while macOS ran"));
        assertEquals(-1, b.rawStatus);
    }

    @Test
    public void theKernelsMemoryKillIsBadAndIsSignal9() {
        RootedEnd.Bad b = RootedEnd.judge(status("cause engine 1800000100 notbooted oom"), HostedSystem.IOS27);
        assertNotNull(b);
        assertEquals(9, b.rawStatus);
        assertTrue(b.how, b.how.contains("ran out of memory"));
    }

    @Test
    public void theWatchdogsReturnsAndAFailedSwitchAreBad() {
        for (String c : new String[] {"noready 1800000100 notbooted 600", "nostart 1800000100 notbooted", "failed 1800000100 notbooted switch-failed"}) {
            RootedEnd.Bad b = RootedEnd.judge(status("cause " + c), HostedSystem.IOS16);
            assertNotNull(c, b);
            assertEquals("rooted-1800000100", b.key);
        }
    }

    @Test
    public void theFailSafeRestartIsBadWhateverTheCauseWas() {
        RootedEnd.Bad a = RootedEnd.judge(status("outcome failsafe 1800000200 the return ended with 9 in state 'returning'"), MAC);
        assertNotNull(a);
        assertEquals("rooted-1800000200", a.key);
        assertTrue(a.how, a.how.startsWith("Android came back through the fail-safe restart (the return ended with 9"));
        RootedEnd.Bad b = RootedEnd.judge(status("cause keys 1800000100 booted", "outcome failsafe 1800000200 F-2: init"), MAC);
        assertNotNull(b);
        assertEquals("rooted-1800000100", b.key);       // the cause's time names the session when there is one
        assertTrue(b.how, b.how.contains("fail-safe"));
    }

    @Test
    public void aRestartOfThePhoneWithNoReturnIsALostSession() {
        RootedEnd.Bad b = RootedEnd.judge(status("outcome reboot 1800000300 asked"), MAC);
        assertNotNull(b);
        assertTrue(b.how, b.how.contains("the phone restarted during the rooted session"));
        // a restart the return itself chose, after its own cause, is the return's normal way back
        assertNull(RootedEnd.judge(status("cause keys 1800000100 booted", "outcome reboot 1800000300 asked"), MAC));
    }

    @Test
    public void theUsersOwnAndTheGuestsOwnEndsAreNotBad() {
        for (String c : new String[] {"keys 1800000100 booted", "asked 1800000100 booted", "app 1800000100 booted",
                "manual 1800000100 booted", "guest 1800000100 booted shutdown", "guest 1800000100 booted restart"}) {
            assertNull(c, RootedEnd.judge(status("cause " + c, "outcome inplace 1800000110 boot"), MAC));
        }
    }

    @Test
    public void nothingEndedNothingKnownOrNoStageIsNotBad() {
        assertNull(RootedEnd.judge(null, MAC));
        assertNull(RootedEnd.judge(status(), MAC));
        assertNull(RootedEnd.judge(RootedStatus.parse(l("stage none"), l()), MAC));
        // an open session has not ended
        assertNull(RootedEnd.judge(RootedStatus.parse(l("stage present", "session open running", "cause engine 1800000100 booted"), l()), MAC));
        // a stage whose answer has no time to tell the session by
        assertNull(RootedEnd.judge(RootedStatus.parse(l("stage present", "session none failed"), l()), MAC));
    }

    // -- once

    @Test
    public void aSessionIsRecordedOnceByTheKeptKeyOrByARecord() {
        assertFalse(RootedEnd.alreadyRecorded("", "rooted-5", Collections.<String>emptyList()));
        assertFalse(RootedEnd.alreadyRecorded("rooted-4", "rooted-5", Arrays.asList("rooted-3")));
        assertTrue(RootedEnd.alreadyRecorded("rooted-5", "rooted-5", Collections.<String>emptyList()));
        assertTrue(RootedEnd.alreadyRecorded("", "rooted-5", Arrays.asList("rooted-3", "rooted-5")));
        assertFalse(RootedEnd.alreadyRecorded(null, "rooted-5", null));
    }

    // -- what the record says

    @Test
    public void theEngineExitCodeIsTheLastExitLine() {
        assertEquals(4, RootedEnd.exitCode(l("[1.0] xnuhost I stopping: the guest halted", "[2.0] xnuhost I exit 4")));
        assertEquals(-1, RootedEnd.exitCode(l("[1.0] guest launchd: x")));
        assertEquals(2, RootedEnd.exitCode(l("[1.0] xnuhost I exit 1", "[2.0] xnuhost I exit 2")));
        assertEquals(-1, RootedEnd.exitCode(Collections.<String>emptyList()));
    }

    @Test
    public void theStatusIsTheLogsExitCodeElseTheKernelsKillElseUnknown() {
        RootedEnd.Bad plain = RootedEnd.judge(status("cause engine 1800000100 booted"), MAC);
        RootedEnd.Bad oom = RootedEnd.judge(status("cause engine 1800000100 booted oom"), MAC);
        assertEquals(4 << 8, RootedEnd.rawStatus(plain, 4));
        assertEquals("exit code 4", CrashText.describeStatus(RootedEnd.rawStatus(plain, 4)));
        assertEquals("unknown", CrashText.describeStatus(RootedEnd.rawStatus(plain, -1)));
        assertEquals("signal 9 (SIGKILL)", CrashText.describeStatus(RootedEnd.rawStatus(oom, -1)));
        assertEquals("exit code 1", CrashText.describeStatus(RootedEnd.rawStatus(oom, 1)));
    }

    @Test
    public void uptimeAndFirstPictureComeFromTheRunRow() {
        RootedReturn.Run run = new RootedReturn.Run(1000, 1070, 1000 + 754);
        assertEquals("12 min 34 s", RootedEnd.uptime(run));
        assertEquals("1 min 10 s after the engine started", RootedEnd.firstPicture(run));
        assertEquals("none (the guest drew no picture)", RootedEnd.firstPicture(new RootedReturn.Run(1000, 0, 1100)));
        assertEquals("not known", RootedEnd.uptime(null));
        assertEquals("not known", RootedEnd.firstPicture(null));
        assertEquals("30 s", RootedEnd.uptime(new RootedReturn.Run(1000, 0, 1030)));
    }

    @Test
    public void theReturnedLinesAreTheScriptsOwn() {
        RootedStatus st = status("cause engine 1800000100 booted oom", "outcome inplace 1800000105 boot-id", "run 1800000000 1800000060 1800000100");
        assertEquals("cause engine 1800000100 booted oom; outcome inplace 1800000105 boot-id; run 1800000000 1800000060 1800000100",
                RootedEnd.returnedLines(st));
        assertEquals("", RootedEnd.returnedLines(status()));
    }

    @Test
    public void theHeaderNamesTheSystemTheModeAndTheSession() {
        RootedStatus st = status("cause engine 1800000100 booted", "run 1800000000 1800000060 1800000100");
        RootedEnd.Bad b = RootedEnd.judge(st, HostedSystem.WATCHOS);
        LinkedHashMap<String, String> h = RootedEnd.header(HostedSystem.WATCHOS, b, 4 << 8, "the cause", "panic(cpu 1 caller 0x1): x", st.lastRun,
                RootedEnd.returnedLines(st), "0.2.0 (20)", "samsung SM-S938B");
        assertEquals("watchOS", h.get("guest"));
        assertEquals("rooted", h.get("mode"));
        assertEquals("rooted-1800000100", h.get("session"));
        assertEquals("exit code 4", h.get("status"));
        assertEquals("yes", h.get("crash"));
        assertEquals("1 min 40 s", h.get("uptime"));
        assertEquals(String.valueOf(HostedCrash.osOf(HostedSystem.WATCHOS)), h.get("os"));
        assertEquals("panic(cpu 1 caller 0x1): x", h.get("fatal"));
        assertEquals("watchos", LogsFilter.systemOfRecord(h.get("guest"), Integer.parseInt(h.get("os"))));
    }

    @Test
    public void theLogsOfTheSessionAreFoundById() {
        List<RootedLogs.Log> logs = RootedLogs.list(l("log session 10 1800000100", "log return 5 1800000100"),
                l("session [1.0] a", "session [2.0] xnuhost I exit 4", "return 12:00 the return"));
        assertEquals(l("[1.0] a", "[2.0] xnuhost I exit 4"), RootedEnd.linesOf(logs, "session"));
        assertEquals(l("12:00 the return"), RootedEnd.linesOf(logs, "return"));
        assertTrue(RootedEnd.linesOf(logs, "feeder").isEmpty());
        assertTrue(RootedEnd.linesOf(null, "session").isEmpty());
    }

    @Test
    public void theModeIsTheHeadersOrTheOldGuess() {
        assertEquals("rooted", RootedEnd.modeOf("rooted", false));
        assertEquals("rootless", RootedEnd.modeOf("rootless", false));
        assertEquals("rootless", RootedEnd.modeOf("", true));
        assertEquals("none", RootedEnd.modeOf("", false));
        assertEquals("none", RootedEnd.modeOf("x", false));
    }

    // -- the record as it is kept, read back and reported

    @Test
    public void aRootedRecordReadsBackAsRootedWithItsLogsAndTheMarkerSaysSo() throws IOException {
        RootedStatus st = status("cause engine 1800000100 booted", "outcome inplace 1800000105 boot-id", "run 1800000000 1800000060 1800000100");
        HostedSystem sys = HostedSystem.IOS16;
        RootedEnd.Bad b = RootedEnd.judge(st, sys);
        List<String> engine = l("[1.0] xnuhost I life line: x", "[9.0] guest     panic(cpu 1 caller 0x1): \"zalloc\"", "[9.5] xnuhost I stopping: the guest halted on cpu1",
                "[9.6] xnuhost I exit 4");
        int raw = RootedEnd.rawStatus(b, RootedEnd.exitCode(engine));
        HostedCrash.End e = new HostedCrash.End();
        e.system = sys.name;
        e.word = sys.shortName;
        e.rawStatus = raw;
        e.how = b.how;
        String fatal = HostedCrash.fatalLine(engine);
        String cause = HostedCrash.cause(e, fatal, HostedCrash.stopLine(engine), HostedCrash.lastLine(engine));
        assertTrue(cause, cause.startsWith("the engine ended unexpectedly while iOS 16 ran"));
        assertTrue(cause, cause.endsWith("panic(cpu 1 caller 0x1): \"zalloc\""));

        LinkedHashMap<String, String> h = new LinkedHashMap<>();
        h.put("id", "20271216-100000-rooted");
        h.put("kind", "guest");
        h.put("time", "2026-12-16 10:00:00 +0000");
        h.putAll(RootedEnd.header(sys, b, raw, cause, fatal, st.lastRun, RootedEnd.returnedLines(st), "0.2.0 (20)", "samsung SM-S938B"));
        LinkedHashMap<String, List<String>> s = new LinkedHashMap<>();
        s.put(CrashText.XNUHOST_LOG, engine);
        s.put(RootedEnd.RETURN_LOG, l("12:00 return: engine gone"));
        File f = tmp.newFile();
        Files.write(f.toPath(), CrashText.recordLines(h, s, 100_000), StandardCharsets.UTF_8);

        CrashReport.Record r = CrashReport.parse(f, true);
        assertNotNull(r);
        assertEquals("iOS 16", r.guest);
        assertEquals("rooted-1800000100", r.fact("session"));
        assertEquals("rooted", CrashReport.modeOf(r));
        assertEquals("ios16", CrashReport.systemOf(r));
        assertEquals(engine, r.stderr);
        assertEquals(l("12:00 return: engine gone"), r.app);
        assertTrue(r.crash);
        assertEquals("exit code 4", r.status);
        String marker = ReportMarker.line(ReportMarker.kindOfRecord(r.kind), CrashReport.systemOf(r), CrashReport.modeOf(r), "0.2.0", null, false);
        assertTrue(marker, marker.contains("kind=crash system=ios16 mode=rooted"));
    }
}
