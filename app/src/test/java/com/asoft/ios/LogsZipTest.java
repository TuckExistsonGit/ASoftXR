package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

import org.junit.Test;

public class LogsZipTest {
    private static LogsZip.Item item(String entry, long size, long max) {
        return new LogsZip.Item(entry, entry, size, max, null);
    }

    @Test
    public void smallItemsGoInWholeAndABigLogKeepsItsEnd() {
        List<LogsZip.Item> items = new ArrayList<>();
        items.add(item("records/a.txt", 100_000, LogsZip.TOTAL_CAP));
        items.add(item("logs/big.txt", 30_000_000, LogsZip.LOG_MAX));
        List<LogsZip.Slot> s = LogsZip.allocate(items, LogsZip.TOTAL_CAP);
        assertEquals(100_000, s.get(0).take);
        assertFalse(s.get(0).cut);
        assertEquals(LogsZip.LOG_MAX, s.get(1).take);
        assertTrue(s.get(1).cut);
    }

    @Test
    public void theTotalCapSpendsWhatIsLeftThenLeavesTheRestOut() {
        List<LogsZip.Item> items = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            items.add(item("logs/" + i + ".txt", 8_000_000, LogsZip.LOG_MAX));
        }
        List<LogsZip.Slot> s = LogsZip.allocate(items, LogsZip.TOTAL_CAP);
        long sum = 0;
        for (LogsZip.Slot x : s) {
            sum += x.take;
        }
        assertTrue(sum <= LogsZip.TOTAL_CAP);
        assertEquals(8_000_000, s.get(4).take);
        assertTrue(s.get(5).omitted);
        // a part below MIN_PART is not worth taking
        List<LogsZip.Item> two = new ArrayList<>();
        two.add(item("a", 39_990_000, 40_000_000));
        two.add(item("b", 1_000_000, LogsZip.LOG_MAX));
        assertTrue(LogsZip.allocate(two, LogsZip.TOTAL_CAP).get(1).omitted);
    }

    @Test
    public void anItemTurnedOffIsNotPlanned() {
        List<LogsZip.Item> items = new ArrayList<>();
        items.add(item("a", 10, 100));
        LogsZip.Item off = item("b", 10, 100);
        off.selected = false;
        items.add(off);
        assertEquals(1, LogsZip.allocate(items, 1000).size());
    }

    @Test
    public void reportTxtStartsWithTheDescriptionAndNamesWhatTheCapCut() {
        LogsZip.Report r = new LogsZip.Report();
        r.description = "it froze";
        r.app = "0.1.9.3 (12)";
        r.phone = "samsung SM-S938B";
        r.portFile = "not included (the rooted mode is not set up on this phone)";
        List<LogsZip.Item> items = new ArrayList<>();
        items.add(item("logs/console.txt", 30_000_000, LogsZip.LOG_MAX));
        for (int i = 0; i < 5; i++) {
            items.add(item("logs/x" + i + ".txt", 12_000_000, LogsZip.LOG_MAX));
        }
        r.slots = LogsZip.allocate(items, LogsZip.TOTAL_CAP);
        r.left.add("records/old.txt");
        String t = LogsZip.reportText(r);
        assertTrue(t.contains("Description\n-----------\nit froze"));
        assertTrue(t.indexOf("Description") < t.indexOf("App: 0.1.9.3 (12)"));
        assertTrue(t.contains("logs/console.txt: its last 8.0 MB of 30.0 MB"));
        assertTrue(t.contains("Left out, the size cap was used up\n  logs/x4.txt"));
        assertTrue(t.contains("Turned off by the user\n  records/old.txt"));
        assertTrue(t.contains("Port file: not included"));
    }

    @Test
    public void theZipIsNamedByTheMinute() {
        assertEquals("asoftware-logs-20261216-1203.zip",
                LogsZip.zipName(LogsFilter.parseRecordTime("2026-12-16 12:03:44 +0000"), TimeZone.getTimeZone("UTC")));
        assertEquals("a-b.txt", LogsZip.safe("a/b.txt"));
    }
}
