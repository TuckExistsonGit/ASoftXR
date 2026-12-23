package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TimeZone;

import org.junit.Test;

public class LogsFilterTest {
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");
    /** 2026-12-16 12:00:00 UTC */
    private static final long NOW = LogsFilter.parseRecordTime("2026-12-16 12:00:00 +0000");

    @Test
    public void aRecordBelongsToTheSystemItsGuestLineNames() {
        assertEquals("ios27", LogsFilter.systemOfRecord("iOS 27", 127));
        assertEquals("macos", LogsFilter.systemOfRecord("macOS", 127));
        assertEquals("watchos", LogsFilter.systemOfRecord("watchOS", 27));
        assertEquals("ios16", LogsFilter.systemOfRecord("iOS 16 (setup boot)", 16));
    }

    @Test
    public void aRecordWithNoSystemShowsUnderAllOnly() {
        for (String guest : new String[] {"The app", "Import", "iOS 26"}) {
            String sys = LogsFilter.systemOfRecord(guest, 0);
            assertNull(guest, sys);
            assertTrue(LogsFilter.shows(null, sys));
            for (String id : LogsFilter.IDS) {
                assertFalse(guest + " under " + id, LogsFilter.shows(id, sys));
            }
        }
        assertTrue(LogsFilter.shows("macos", "macos"));
        assertFalse(LogsFilter.shows("macos", "ios27"));
        assertTrue(LogsFilter.shows(null, "ios27"));
    }

    @Test
    public void aRecordWithoutAGuestLineIsToldByItsNumber() {
        assertEquals("ios27", LogsFilter.systemOfRecord("", 127));
        assertEquals("ios16", LogsFilter.systemOfRecord(null, 16));
        assertNull(LogsFilter.systemOfRecord("", 0));
    }

    @Test
    public void theChoiceHasAllFirstAndMapsBack() {
        assertEquals("All", LogsFilter.choiceLabels()[0]);
        assertEquals("watchOS", LogsFilter.choiceLabels()[4]);
        assertEquals(8, LogsFilter.choiceLabels().length);
        assertEquals("iOS 7", LogsFilter.choiceLabels()[5]);
        assertEquals("ios7", LogsFilter.idAt(5));
        assertEquals("visionOS", LogsFilter.choiceLabels()[7]);
        assertEquals("visionos", LogsFilter.idAt(7));
        assertEquals("visionos", LogsFilter.of(HostedSystem.VISIONOS));
        assertEquals("visionos", LogsFilter.systemOfRecord("visionOS", HostedCrash.osOf(HostedSystem.VISIONOS)));
        assertNull(LogsFilter.idAt(0));
        assertEquals("macos", LogsFilter.idAt(2));
        assertEquals(2, LogsFilter.indexOf("macos"));
        assertEquals(0, LogsFilter.indexOf("nonsense"));
        assertNull(LogsFilter.valid("nonsense"));
    }

    @Test
    public void durationsAreReadAsTheRecordWritesThem() {
        assertEquals(45_000, LogsFilter.parseDuration("45 s"));
        assertEquals((12 * 60 + 4) * 1000L, LogsFilter.parseDuration("12 min 4 s"));
        assertEquals((3 * 3600 + 5 * 60) * 1000L, LogsFilter.parseDuration("3 h 5 min"));
        assertEquals((12 * 60 + 4) * 1000L, LogsFilter.parseDuration("12 min 4 s (this step 3 min 2 s)"));
        assertEquals(-1, LogsFilter.parseDuration("unknown"));
        assertEquals(-1, LogsFilter.parseDuration(""));
    }

    @Test
    public void aRecordsWindowRunsFromAMinuteBeforeItsStartToAMinuteAfterItsEnd() {
        LogsFilter.Span w = LogsFilter.recordWindow(NOW, 10 * 60_000L);
        assertEquals(NOW - 10 * 60_000L - 60_000L, w.from);
        assertEquals(NOW + 60_000L, w.to);
        // no length: five minutes before its end
        assertEquals(NOW - 5 * 60_000L - 60_000L, LogsFilter.recordWindow(NOW, -1).from);
    }

    @Test
    public void windowsThatTouchAreOne() {
        List<LogsFilter.Span> m = LogsFilter.merge(Arrays.asList(new LogsFilter.Span(50, 80), new LogsFilter.Span(0, 10),
                new LogsFilter.Span(10, 20), new LogsFilter.Span(70, 90)));
        assertEquals(2, m.size());
        assertEquals(0, m.get(0).from);
        assertEquals(20, m.get(0).to);
        assertEquals(50, m.get(1).from);
        assertEquals(90, m.get(1).to);
    }

    @Test
    public void theYearOfALineIsTheLatestNotAfterTomorrow() {
        LogsFilter.Stamper st = new LogsFilter.Stamper(NOW, UTC);
        assertEquals(LogsFilter.parseRecordTime("2026-12-16 11:00:00 +0000"), st.of("12-16 11:00:00 start"));
        // a December line read in January belongs to the year before
        LogsFilter.Stamper jan = new LogsFilter.Stamper(LogsFilter.parseRecordTime("2027-01-02 00:00:00 +0000"), UTC);
        assertEquals(LogsFilter.parseRecordTime("2026-12-31 23:59:00 +0000"), jan.of("12-31 23:59:00 x"));
        assertEquals(-1, st.of("a line that goes on"));
        assertEquals(-1, st.of("13-45 99:99:99 x"));
    }

    private static final List<String> LOG = Arrays.asList(
            "12-16 09:00:00 update check: nothing new",
            "12-16 10:00:00 start (macOS): <lib>/libxnuhost.so ...",
            "12-16 10:00:05 first frame 5 s after the start",
            "    a line that goes on from the one before",
            "12-16 10:20:00 xnuhost 4242 ended after 1200 s: exit 0",
            "12-16 10:30:00 start (iOS 16): <lib>/libxnuhost.so ...",
            "12-16 10:30:30 xnuhost 4300 ended after 30 s: exit 1",
            "12-16 11:59:00 settings: something");

    @Test
    public void runsAreFoundFromTheirStartAndEndLinesPerSystem() {
        List<LogsFilter.Span> mac = LogsFilter.logRuns(LOG, "macOS", NOW, UTC);
        assertEquals(1, mac.size());
        assertEquals(LogsFilter.parseRecordTime("2026-12-16 10:00:00 +0000"), mac.get(0).from);
        assertEquals(LogsFilter.parseRecordTime("2026-12-16 10:20:00 +0000"), mac.get(0).to);
        assertEquals(1, LogsFilter.logRuns(LOG, "iOS 16", NOW, UTC).size());
        assertEquals(0, LogsFilter.logRuns(LOG, "watchOS", NOW, UTC).size());
    }

    @Test
    public void aRunWithoutAnEndLastsToTheNextStartOrTheLastLine() {
        List<String> open = Arrays.asList("12-16 10:00:00 start (macOS): x", "12-16 10:05:00 something", "12-16 10:10:00 start (iOS 27): y",
                "12-16 10:11:00 later");
        List<LogsFilter.Span> mac = LogsFilter.logRuns(open, "macOS", NOW, UTC);
        assertEquals(LogsFilter.parseRecordTime("2026-12-16 10:10:00 +0000"), mac.get(0).to);
        List<LogsFilter.Span> ios = LogsFilter.logRuns(open, "iOS 27", NOW, UTC);
        assertEquals(LogsFilter.parseRecordTime("2026-12-16 10:11:00 +0000"), ios.get(0).to);
    }

    @Test
    public void theAppLogIsCutToTheWindowsAndSaysWhatItLeftOut() {
        List<LogsFilter.Span> mac = new ArrayList<>();
        for (LogsFilter.Span s : LogsFilter.logRuns(LOG, "macOS", NOW, UTC)) {
            mac.add(new LogsFilter.Span(s.from - LogsFilter.PAD_BEFORE_MS, s.to + LogsFilter.PAD_AFTER_MS));
        }
        List<String> cut = LogsFilter.cutAppLog(LOG, LogsFilter.merge(mac), NOW, UTC);
        assertEquals(Arrays.asList(
                "\u2026 1 line of other times left out",
                "12-16 10:00:00 start (macOS): <lib>/libxnuhost.so ...",
                "12-16 10:00:05 first frame 5 s after the start",
                "    a line that goes on from the one before",
                "12-16 10:20:00 xnuhost 4242 ended after 1200 s: exit 0",
                "\u2026 3 lines of other times left out"), cut);
    }

    @Test
    public void aLineSecondsBeforeTheStartAndAfterTheEndIsKept() {
        List<String> log = Arrays.asList("12-16 09:59:30 child process limit: off", "12-16 10:00:00 start (macOS): x",
                "12-16 10:10:00 xnuhost 1 ended after 600 s: exit 0", "12-16 10:10:40 memory: fine", "12-16 10:12:00 later");
        List<LogsFilter.Span> w = new ArrayList<>();
        for (LogsFilter.Span s : LogsFilter.logRuns(log, "macOS", NOW, UTC)) {
            w.add(new LogsFilter.Span(s.from - LogsFilter.PAD_BEFORE_MS, s.to + LogsFilter.PAD_AFTER_MS));
        }
        List<String> cut = LogsFilter.cutAppLog(log, LogsFilter.merge(w), NOW, UTC);
        assertTrue(cut.contains("12-16 09:59:30 child process limit: off"));
        assertTrue(cut.contains("12-16 10:10:40 memory: fine"));
        assertFalse(cut.contains("12-16 10:12:00 later"));
    }

    @Test
    public void noWindowsMeansNothingIsCut() {
        assertTrue(LogsFilter.cutAppLog(LOG, new ArrayList<LogsFilter.Span>(), NOW, UTC).isEmpty());
    }
}
