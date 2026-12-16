package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ReportMarkerTest {
    @Test
    public void theMarkerHasExactlyTheAgreedShape() {
        assertEquals("<!-- asoft-report v1 kind=crash system=ios27 mode=rootless app=0.1.9.3 sig=0123456789ab -->",
                ReportMarker.line("crash", "ios27", "rootless", "0.1.9.3 (12)", "0123456789ab", false));
        assertEquals("<!-- asoft-report v1 kind=describe system=none mode=none app=0.2.0 sig=- zip-req -->",
                ReportMarker.line("describe", null, null, "0.2.0", null, true));
        assertEquals("<!-- asoft-report v1 kind=works system=macos mode=rooted app=0.2.0 sig=- -->",
                ReportMarker.line("works", "macos", "rooted", "0.2.0", "-", false));
    }

    @Test
    public void aValueOutsideTheListsIsNeverWrittenSoTheMarkerIsNeverIgnoredForIt() {
        String l = ReportMarker.line("boom", "ios99", "sideways", "1 2 3", "XYZ", false);
        assertEquals("<!-- asoft-report v1 kind=describe system=none mode=none app=1 sig=- -->", l);
        assertEquals("unknown", ReportMarker.word(""));
        assertEquals("1.0_beta", ReportMarker.word("1.0<beta"));
    }

    @Test
    public void kindsOfRecords() {
        assertEquals("crash", ReportMarker.kindOfRecord("guest"));
        assertEquals("setup", ReportMarker.kindOfRecord("setup"));
        assertEquals("app", ReportMarker.kindOfRecord("app"));
    }

    @Test
    public void twoReportsThatDifferOnlyInPidTimeAndAddressHaveOneSignature() {
        String a = ReportMarker.signature("crash", "ios27", "rootless", "exit code 4",
                "12-16 10:00:05 xnuhost 4242 panicked at 0xfffffff0071a2b3c in task 77: no task process or thread (12:01:44)");
        String b = ReportMarker.signature("crash", "ios27", "rootless", "exit code 4",
                "12-17 21:45:59 xnuhost 9 panicked at 0xffffff8000dead00 in task 3: no task process or thread (08:15:02)");
        assertEquals(a, b);
        assertTrue(a.matches("[0-9a-f]{12}"));
        assertEquals(ReportMarker.signature("setup", "macos", "none", "", "failed: /data/user/0/com.asoft.ios/files/hostedmac/tmp-81723/x.img"),
                ReportMarker.signature("setup", "macos", "none", "", "failed: /data/user/0/com.asoft.ios/files/hostedmac/tmp-5/x.img"));
    }

    @Test
    public void differentLastLinesOrContextsHaveDifferentSignatures() {
        String a = ReportMarker.signature("crash", "ios27", "rootless", "exit code 4", "panic: no task process or thread");
        assertNotEquals(a, ReportMarker.signature("crash", "ios27", "rootless", "exit code 4", "panic: out of mappings"));
        assertNotEquals(a, ReportMarker.signature("crash", "macos", "rootless", "exit code 4", "panic: no task process or thread"));
        assertNotEquals(a, ReportMarker.signature("crash", "ios27", "rootless", "signal 9 (SIGKILL)", "panic: no task process or thread"));
        assertNotEquals(a, ReportMarker.signature("setup", "ios27", "rootless", "exit code 4", "panic: no task process or thread"));
    }

    @Test
    public void noFailureLineMeansADash() {
        assertEquals("-", ReportMarker.signature("describe", null, "none", "", ""));
        assertEquals("-", ReportMarker.signature("works", "ios27", "rooted", "", null));
    }

    // ---- the lines shared with the automation (tools/issue-triage/fixtures/markers.txt; test_triage.py reads the same file)

    private static java.util.List<String> fixture(String prefix) throws Exception {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String l : java.nio.file.Files.readAllLines(new java.io.File("../tools/issue-triage/fixtures/markers.txt").toPath(),
                java.nio.charset.StandardCharsets.UTF_8)) {
            if (l.startsWith(prefix + " ")) {
                out.add(l.substring(prefix.length() + 1));
            }
        }
        return out;
    }

    private static String field(String line, String key) {
        for (String t : line.split(" ")) {
            if (t.startsWith(key + "=")) {
                return t.substring(key.length() + 1);
            }
        }
        return null;
    }

    private static String rebuilt(String line) {
        return ReportMarker.line(field(line, "kind"), field(line, "system"), field(line, "mode"), field(line, "app"),
                field(line, "sig"), line.contains(" zip-req"));
    }

    @Test
    public void everyLineOfTheSharedFixtureIsWhatTheAppWrites() throws Exception {
        java.util.List<String> ok = fixture("ok");
        assertTrue(ok.size() >= 10);
        for (String line : ok) {
            assertEquals(line, rebuilt(line));
        }
    }

    @Test
    public void theSharedFixtureHasNoLineTheAppCouldWrite() throws Exception {
        java.util.List<String> bad = fixture("bad");
        assertTrue(bad.size() >= 6);
        for (String line : bad) {
            assertNotEquals(line, rebuilt(line));
        }
    }

    @Test
    public void everyKindSystemAndModeTheAppKnowsIsInTheFixture() throws Exception {
        String all = String.join("\n", fixture("ok"));
        for (String k : new String[] {ReportMarker.CRASH, ReportMarker.SETUP, ReportMarker.APP, ReportMarker.DESCRIBE,
                ReportMarker.WORKS, ReportMarker.PORT, ReportMarker.PORT_STATUS, ReportMarker.ROOTED_REPORT}) {
            assertTrue(k, all.contains("kind=" + k + " "));
        }
        for (String s : new String[] {"ios27", "macos", "ios16", "watchos", ReportMarker.NONE}) {
            assertTrue(s, all.contains("system=" + s + " "));
        }
        for (String m : new String[] {ReportMarker.ROOTED, ReportMarker.ROOTLESS, ReportMarker.NONE}) {
            assertTrue(m, all.contains("mode=" + m + " "));
        }
    }

    @Test
    public void theRootedModesOwnKindsAreWrittenAsTheyAre() {
        assertEquals("<!-- asoft-report v1 kind=port system=none mode=rooted app=0.2.0 sig=- -->",
                ReportMarker.line(ReportMarker.PORT, null, ReportMarker.ROOTED, "0.2.0 (200)", "-", false));
        assertEquals("<!-- asoft-report v1 kind=port-status system=none mode=rooted app=unknown sig=- -->",
                ReportMarker.line(ReportMarker.PORT_STATUS, null, ReportMarker.ROOTED, null, null, false));
        assertEquals("<!-- asoft-report v1 kind=rooted system=none mode=rooted app=0.2.0 sig=- -->",
                ReportMarker.line(ReportMarker.ROOTED_REPORT, "", ReportMarker.ROOTED, "0.2.0", "-", false));
    }
}
