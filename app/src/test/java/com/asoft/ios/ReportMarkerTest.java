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
}
