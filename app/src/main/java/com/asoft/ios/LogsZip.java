package com.asoft.ios;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The plan of "Save all as a zip": what goes in, in which order, how much of each under the size cap, and the report.txt that
 * comes first. Pure (LogsZipTest); LogsZipFlow reads the files and streams the zip.
 *
 * The cap is on the text read, TOTAL_CAP (40 MB) for the whole zip and at most the item's own maximum for one log. Logs are text
 * that compresses at least 3 to 1 (a console, an engine's lines), so a full zip is some 13 MB, and still under GitHub's 25 MB
 * attachment limit (HostedIosLog.ZIP_MAX's 24 MB) at 2 to 1. The items come in priority order: the records (the reasons), the app's
 * log, the engine and run logs, the rooted mode's, so that what a cut takes is the old end of the biggest logs. A log that is cut
 * keeps its end; one that does not fit at all is left out; report.txt names both.
 */
final class LogsZip {
    private LogsZip() {}

    static final long TOTAL_CAP = 40_000_000L;
    /** A record is at most CrashReport.MAX_BYTES; the app log's part and one engine or run log are cut to these. */
    static final long APP_LOG_MAX = 4_000_000L, LOG_MAX = 8_000_000L;
    /** What is left of the cap is not spent on less than this of a log. */
    static final long MIN_PART = 64_000L;

    /** One thing that can go in the zip. */
    static final class Item {
        /** The name inside the zip, "records/20261216-140309-xnuhost.txt". */
        final String entry;
        /** What the sheet calls it. */
        final String label;
        /** Its size in bytes as read (for a log that is being written: now). */
        final long size;
        /** The most of it that goes in. */
        final long max;
        /** LogsFilter id; null for none. */
        final String system;
        boolean selected = true;

        Item(String entry, String label, long size, long max, String system) {
            this.entry = entry;
            this.label = label;
            this.size = size;
            this.max = max;
            this.system = system;
        }
    }

    /** What the plan makes of an item. */
    static final class Slot {
        final Item item;
        /** The bytes of its end that go in; 0 with omitted. */
        final long take;
        final boolean cut, omitted;

        Slot(Item item, long take, boolean cut, boolean omitted) {
            this.item = item;
            this.take = take;
            this.cut = cut;
            this.omitted = omitted;
        }
    }

    /** The selected @items in their order, each given its share of @totalCap. */
    static List<Slot> allocate(List<Item> items, long totalCap) {
        List<Slot> out = new ArrayList<>();
        long left = totalCap;
        for (Item i : items) {
            if (!i.selected) {
                continue;
            }
            long want = Math.min(i.size, i.max);
            if (want <= left) {
                out.add(new Slot(i, want, want < i.size, false));
                left -= want;
            } else if (left >= MIN_PART && i.size > 0) {
                out.add(new Slot(i, left, true, false));
                left = 0;
            } else {
                out.add(new Slot(i, 0, true, i.size > 0));
            }
        }
        return out;
    }

    /** "asoftware-logs-20261216-1403.zip" */
    static String zipName(long nowMs, TimeZone tz) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT);
        f.setTimeZone(tz);
        return "asoftware-logs-" + f.format(new Date(nowMs)) + ".zip";
    }

    /** An entry's file name from a title or id: letters, digits and . _ - only. */
    static String safe(String s) {
        String t = s.replaceAll("[^A-Za-z0-9._-]+", "-").replaceAll("^-+|-+$", "");
        return t.isEmpty() ? "log" : t;
    }

    static String size(long b) {
        return b >= 1_000_000 ? String.format(Locale.ROOT, "%.1f MB", b / 1e6) : String.format(Locale.ROOT, "%d KB", Math.max(1, b / 1000));
    }

    /** What report.txt is made of. */
    static final class Report {
        String saved = "", app = "", phone = "", memory = "", filter = "All", rooted = "", description = "";
        /** "included" or "not included: why" */
        String portFile = "";
        List<Slot> slots = new ArrayList<>();
        /** Items the user turned off. */
        List<String> left = new ArrayList<>();
    }

    /**
     * report.txt: the description first, then the app and phone facts, the choice, the rooted mode's state, the port file's state,
     * every item with what went in, and what the cap cut or left out by name.
     */
    static String reportText(Report r) {
        StringBuilder b = new StringBuilder("ASoftware logs\n==============\n\n");
        b.append(ReportDescription.plain(ReportDescription.clean(r.description)));
        b.append("Saved: ").append(r.saved).append('\n');
        b.append("App: ").append(r.app).append('\n');
        b.append("Phone: ").append(r.phone).append('\n');
        b.append("Memory: ").append(r.memory).append('\n');
        b.append("Systems: ").append(r.filter).append('\n');
        b.append("Rooted mode: ").append(r.rooted).append('\n');
        b.append("Port file: ").append(r.portFile).append("\n\n");
        b.append("Contents (report.txt is the first entry)\n");
        List<String> cut = new ArrayList<>(), omitted = new ArrayList<>();
        for (Slot s : r.slots) {
            if (s.omitted) {
                omitted.add(s.item.entry);
                continue;
            }
            b.append("  ").append(s.item.entry).append("  ").append(size(s.take)).append(s.cut ? " (cut)" : "").append('\n');
            if (s.cut) {
                cut.add(s.item.entry + ": its last " + size(s.take) + " of " + size(s.item.size));
            }
        }
        if (!cut.isEmpty()) {
            b.append("\nCut by the size cap (the end of each is there)\n");
            for (String c : cut) {
                b.append("  ").append(c).append('\n');
            }
        }
        if (!omitted.isEmpty()) {
            b.append("\nLeft out, the size cap was used up\n");
            for (String o : omitted) {
                b.append("  ").append(o).append('\n');
            }
        }
        if (!r.left.isEmpty()) {
            b.append("\nTurned off by the user\n");
            for (String l : r.left) {
                b.append("  ").append(l).append('\n');
            }
        }
        b.append("\nPersonal data is taken out of every log as for Share: paths of the app, e-mail, MAC and IP addresses.\n");
        return b.toString();
    }
}
