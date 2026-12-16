package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** The crash record every hosted system writes (macOS, iOS 16, watchOS as iOS 27 did), and the mode a record carries. */
public class HostedGuestRecordTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static HostedCrash.End end(HostedSystem s, int raw) {
        HostedCrash.End e = new HostedCrash.End();
        e.system = s.name;
        e.word = s.shortName;
        e.os = HostedCrash.osOf(s);
        e.rawStatus = raw;
        e.how = HostedRun.exitText(raw, null, s.name);
        e.startedMs = 1_800_000_000_000L;
        e.endedMs = e.startedMs + 61_000;
        e.firstFrameS = -1;
        e.limitAtStart = "LIFTED";
        e.limitAtEnd = "LIFTED";
        return e;
    }

    private static HostedCrash.Phone phone() {
        HostedCrash.Phone p = new HostedCrash.Phone();
        p.app = "0.2.0 (20)";
        return p;
    }

    @Test
    public void everySystemHasItsOwnOsAndIos27KeepsItsNumber() {
        assertEquals(HostedService.OS, HostedCrash.osOf(HostedSystem.IOS27));
        assertEquals(127, HostedCrash.osOf(HostedSystem.IOS27));
        List<Integer> seen = new ArrayList<>();
        for (HostedSystem s : HostedSystem.EVERY) {
            int os = HostedCrash.osOf(s);
            assertFalse(seen.contains(os));
            seen.add(os);
            assertFalse(os == GuestOs.IOS16 || os == GuestOs.IOS26 || os == GuestOs.WATCH);
        }
    }

    @Test
    public void theGuestLineNamesTheSystemAndLogsFilterFindsIt() {
        for (HostedSystem s : HostedSystem.EVERY) {
            HostedCrash.End e = end(s, 4 << 8);
            LinkedHashMap<String, String> h = HostedCrash.header(e.os, e, "c", null, phone());
            assertEquals(s.name, h.get("guest"));
            assertEquals(String.valueOf(HostedCrash.osOf(s)), h.get("os"));
            assertEquals("rootless", h.get("mode"));
            assertEquals(LogsFilter.of(s), LogsFilter.systemOfRecord(h.get("guest"), Integer.parseInt(h.get("os"))));
            assertTrue(h.get("limit").endsWith(" when " + s.name + " started"));
        }
    }

    @Test
    public void theFirstPictureAndTheServiceWordsNameTheSystem() {
        HostedCrash.End mac = end(HostedSystem.MACOS, 1 << 8);
        assertEquals("none (macOS drew no picture)", HostedCrash.header(mac.os, mac, "c", null, phone()).get("first_picture"));
        HostedCrash.End ios = end(HostedSystem.IOS27, 1 << 8);
        assertEquals("none (iOS drew no picture)", HostedCrash.header(ios.os, ios, "c", null, phone()).get("first_picture"));
        HostedCrash.End w = end(HostedSystem.WATCHOS, 9);
        w.serviceGone = true;
        assertTrue(HostedCrash.cause(w, null, null, null).startsWith("Android ended the app's watchOS service while it ran"));
        HostedCrash.End i = end(HostedSystem.IOS27, 9);
        i.serviceGone = true;
        assertTrue(HostedCrash.cause(i, null, null, null).startsWith("Android ended the app's iOS 27 service while it ran"));
    }

    @Test
    public void anEndNobodyAskedForIsRecordedForEverySystemAndAStopIsNot() {
        for (HostedSystem s : HostedSystem.EVERY) {
            HostedCrash.End e = end(s, 4 << 8);
            assertTrue(HostedCrash.recorded(e));
            assertTrue(HostedCrash.crash(e));
            e.asked = true;
            assertFalse(HostedCrash.recorded(e));
        }
    }

    @Test
    public void aDefaultEndIsIos27sAsItAlwaysWas() {
        HostedCrash.End e = new HostedCrash.End();
        assertEquals("iOS 27", e.system);
        assertEquals(127, e.os);
    }

    private CrashReport.Record parsed(LinkedHashMap<String, String> header, boolean withLog) throws IOException {
        LinkedHashMap<String, String> h = new LinkedHashMap<>();
        h.put("id", "20261216-100000-x");
        h.put("kind", "guest");
        h.put("time", "2026-12-16 10:00:00 +0000");
        h.putAll(header);
        LinkedHashMap<String, List<String>> sections = new LinkedHashMap<>();
        if (withLog) {
            sections.put(CrashText.XNUHOST_LOG, Arrays.asList("[1.0] xnuhost I exit 4"));
        }
        File f = tmp.newFile();
        Files.write(f.toPath(), CrashText.recordLines(h, sections, 100_000), StandardCharsets.UTF_8);
        CrashReport.Record r = CrashReport.parse(f, true);
        assertNotNull(r);
        return r;
    }

    @Test
    public void aRecordsModeIsWhatItsHeaderSaysAndOldOnesKeepTheOldGuess() throws IOException {
        HostedCrash.End e = end(HostedSystem.MACOS, 4 << 8);
        CrashReport.Record hosted = parsed(HostedCrash.header(e.os, e, "c", null, phone()), true);
        assertEquals("rootless", CrashReport.modeOf(hosted));
        assertEquals("macos", CrashReport.systemOf(hosted));

        LinkedHashMap<String, String> rooted = new LinkedHashMap<>(HostedCrash.header(e.os, e, "c", null, phone()));
        rooted.put("mode", "rooted");
        assertEquals("rooted", CrashReport.modeOf(parsed(rooted, true)));
        // the same without xnuhost's log: the header still decides
        assertEquals("rooted", CrashReport.modeOf(parsed(rooted, false)));

        // before the field: the log says rootless, no log says none
        LinkedHashMap<String, String> old = new LinkedHashMap<>(HostedCrash.header(e.os, e, "c", null, phone()));
        old.remove("mode");
        assertEquals("rootless", CrashReport.modeOf(parsed(old, true)));
        assertEquals("none", CrashReport.modeOf(parsed(old, false)));
        LinkedHashMap<String, String> odd = new LinkedHashMap<>(old);
        odd.put("mode", "weird");
        assertEquals("none", CrashReport.modeOf(parsed(odd, false)));
    }

    @Test
    public void theMarkerSaysTheModeOfTheRecord() throws IOException {
        HostedCrash.End e = end(HostedSystem.IOS16, 4 << 8);
        CrashReport.Record r = parsed(HostedCrash.header(e.os, e, "c", null, phone()), true);
        String line = ReportMarker.line(ReportMarker.kindOfRecord(r.kind), CrashReport.systemOf(r), CrashReport.modeOf(r), "0.2.0", null, false);
        assertTrue(line, line.contains("kind=crash system=ios16 mode=rootless"));
    }
}
