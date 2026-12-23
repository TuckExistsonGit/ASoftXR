package com.asoft.ios;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which records and logs the Logs page shows for one system, and which part of the app's own log belongs to it. Pure
 * (LogsFilterTest): the page and the zip (LogsZipFlow) ask it, with plain strings and times.
 *
 * A record belongs to the system it names in its header's "guest" line (a hosted run's end, a setup that stopped); a record
 * with no such system (the app's own end, an import, a guest this version cannot run) shows under All only, and so does a
 * log that no system owns. The app's log has no system: its lines carry "MM-dd HH:mm:ss " and nothing else, so the part that
 * belongs to a system is cut out by time. For each run or setup of the system the page cuts the lines from PAD_BEFORE_MS
 * before its start to PAD_AFTER_MS after its end. A run is known from a record of it (its end, minus how long it lived, or
 * how long the setup ran) and from the app log itself: HostedService writes "start (NAME): ..." when it starts the engine
 * and "xnuhost PID ended after N s: ..." when it ends. Windows that touch are one.
 */
final class LogsFilter {
    private LogsFilter() {}

    /** The ids the marker line of a report uses, and the names the page shows, in the order of the choice. */
    static final String[] IDS = {"ios27", "macos", "ios16", "watchos", "ios7", "duo", "visionos"};
    static final String[] NAMES = {"iOS 27", "macOS", "iOS 16", "watchOS", "iOS 7", "iPhone Duo", "visionOS"};

    /**
     * A minute before a start: what the app wrote on the way to it (the child process limit, the display, the start command)
     * comes before the engine's "start" line, by seconds. A minute after an end: the end's own notes (the record, the memory
     * and heat lines, a stop's clean-up) follow it.
     */
    static final long PAD_BEFORE_MS = 60_000, PAD_AFTER_MS = 60_000;
    /** A record that says nothing of how long its run or setup lasted: the run is taken to have begun this long before its end. */
    static final long UNKNOWN_BEFORE_MS = 5 * 60_000L;
    /** A run whose end the log does not show lasts no longer than this in the cut. */
    static final long OPEN_RUN_MAX_MS = 12 * 3600_000L;

    /** The choice's labels, "All" first. */
    static String[] choiceLabels() {
        String[] l = new String[NAMES.length + 1];
        l[0] = "All";
        System.arraycopy(NAMES, 0, l, 1, NAMES.length);
        return l;
    }

    /** The id the choice at @index of choiceLabels() stands for; null for All and for a bad index. */
    static String idAt(int index) {
        return index >= 1 && index <= IDS.length ? IDS[index - 1] : null;
    }

    /** The index in choiceLabels() of @id (0 for null or an unknown id). */
    static int indexOf(String id) {
        for (int i = 0; i < IDS.length; i++) {
            if (IDS[i].equals(id)) {
                return i + 1;
            }
        }
        return 0;
    }

    /** "iOS 27" for "ios27"; "" for null or an id that is not one. */
    static String nameOf(String id) {
        for (int i = 0; i < IDS.length; i++) {
            if (IDS[i].equals(id)) {
                return NAMES[i];
            }
        }
        return "";
    }

    /** The id of a hosted system; null for none. */
    static String of(HostedSystem s) {
        if (s == null) {
            return null;
        }
        return s == HostedSystem.IOS27 ? IDS[0] : s == HostedSystem.MACOS ? IDS[1] : s == HostedSystem.IOS16 ? IDS[2]
                : s == HostedSystem.WATCHOS ? IDS[3] : s == HostedSystem.IOS7 ? of("iOS 7") : s == HostedSystem.DUO ? of("iPhone Duo") : s == HostedSystem.VISIONOS ? of("visionOS") : null;
    }

    /** The id behind @name in the list; null for none. */
    private static String of(String name) {
        for (int i = 0; i < NAMES.length; i++) {
            if (NAMES[i].equals(name)) {
                return IDS[i];
            }
        }
        return null;
    }

    /** The id the intent extra @id names, or null when it is no system's. */
    static String valid(String id) {
        return indexOf(id) > 0 ? id : null;
    }

    /**
     * The system a record belongs to: the one its "guest" names ("iOS 27", "macOS", "iOS 16", "watchOS", "iOS 7", with or without " (setup
     * boot)"); a record with no guest line is iOS 27's when its os is 127 (HostedService.OS) and iOS 16's when it is 16. Anything
     * else (the app's own end, an import, iOS 26) has none: null.
     */
    static String systemOfRecord(String guest, int os) {
        String g = guest == null ? "" : guest.replace(" (setup boot)", "").trim();
        for (int i = 0; i < NAMES.length; i++) {
            if (NAMES[i].equals(g)) {
                return IDS[i];
            }
        }
        if (g.isEmpty()) {
            return os == HostedService.OS ? IDS[0] : os == GuestOs.IOS16 ? IDS[2] : null;
        }
        return null;
    }

    /** Whether something of @system shows under the choice @filter: All (null) shows everything; a system shows its own only. */
    static boolean shows(String filter, String system) {
        return filter == null || filter.equals(system);
    }

    // -- times

    /** A record's "time" header ("2026-12-16 14:03:09 +0300"), as epoch ms; -1 when it is none. */
    static long parseRecordTime(String time) {
        if (time == null || time.isEmpty()) {
            return -1;
        }
        try {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.ROOT).parse(time.trim()).getTime();
        } catch (ParseException e) {
            return -1;
        }
    }

    private static final Pattern DURATION = Pattern.compile("^(?:(\\d+) h)? ?(?:(\\d+) min)? ?(?:(\\d+) s)?");

    /**
     * How long CrashReport.duration() said ("45 s", "12 min 4 s", "3 h 5 min"), in ms; what comes after it ("12 min (this step
     * 3 min)") is ignored; -1 when there is no duration in @s.
     */
    static long parseDuration(String s) {
        if (s == null) {
            return -1;
        }
        Matcher m = DURATION.matcher(s.trim());
        if (!m.find() || m.group(1) == null && m.group(2) == null && m.group(3) == null) {
            return -1;
        }
        long h = m.group(1) == null ? 0 : Long.parseLong(m.group(1)), min = m.group(2) == null ? 0 : Long.parseLong(m.group(2)),
                sec = m.group(3) == null ? 0 : Long.parseLong(m.group(3));
        return ((h * 60 + min) * 60 + sec) * 1000;
    }

    /** One stretch of time, epoch ms, both ends inclusive. */
    static final class Span {
        final long from, to;

        Span(long from, long to) {
            this.from = from;
            this.to = Math.max(from, to);
        }

        boolean has(long t) {
            return t >= from && t <= to;
        }
    }

    /**
     * The window of a record: its run or setup (@endMs minus @lived, else UNKNOWN_BEFORE_MS before) with the pads. @lived: the
     * ms the record says it lived or ran, -1 when it says none.
     */
    static Span recordWindow(long endMs, long lived) {
        long start = lived >= 0 ? endMs - lived : endMs - UNKNOWN_BEFORE_MS;
        return new Span(start - PAD_BEFORE_MS, endMs + PAD_AFTER_MS);
    }

    /** @spans sorted, those that overlap or touch made one. */
    static List<Span> merge(List<Span> spans) {
        List<Span> sorted = new ArrayList<>(spans);
        Collections.sort(sorted, (a, b) -> Long.compare(a.from, b.from));
        List<Span> out = new ArrayList<>();
        for (Span s : sorted) {
            Span last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && s.from <= last.to) {
                out.set(out.size() - 1, new Span(last.from, Math.max(last.to, s.to)));
            } else {
                out.add(s);
            }
        }
        return out;
    }

    /** Reads the "MM-dd HH:mm:ss " AppLog puts before every line; the year is the latest one that is not after tomorrow. */
    static final class Stamper {
        private final Calendar cal;
        private final long nowMs;
        private final int year;

        Stamper(long nowMs, TimeZone tz) {
            this.nowMs = nowMs;
            cal = Calendar.getInstance(tz, Locale.ROOT);
            cal.setTimeInMillis(nowMs);
            year = cal.get(Calendar.YEAR);
        }

        /** The line's time in epoch ms; -1 when it has no stamp (a line that goes on from the one before). */
        long of(String line) {
            if (line.length() < 15 || line.charAt(2) != '-' || line.charAt(5) != ' ' || line.charAt(8) != ':'
                    || line.charAt(11) != ':' || line.charAt(14) != ' ') {
                return -1;
            }
            int mo = two(line, 0), d = two(line, 3), h = two(line, 6), mi = two(line, 9), s = two(line, 12);
            if (mo < 1 || mo > 12 || d < 1 || d > 31 || h < 0 || h > 23 || mi < 0 || mi > 59 || s < 0 || s > 59) {
                return -1;
            }
            long t = at(year, mo, d, h, mi, s);
            return t > nowMs + 86_400_000L ? at(year - 1, mo, d, h, mi, s) : t;
        }

        private long at(int y, int mo, int d, int h, int mi, int s) {
            cal.clear();
            cal.set(y, mo - 1, d, h, mi, s);
            return cal.getTimeInMillis();
        }

        private static int two(String l, int at) {
            char a = l.charAt(at), b = l.charAt(at + 1);
            return a >= '0' && a <= '9' && b >= '0' && b <= '9' ? (a - '0') * 10 + (b - '0') : -1;
        }
    }

    private static final Pattern START = Pattern.compile("^start \\((.+?)\\): ");
    private static final Pattern ENDED = Pattern.compile("^xnuhost \\d+ ended after ");

    /**
     * The runs of the system called @name ("macOS") the app log @lines show, each from its "start (NAME): " line to the
     * "xnuhost PID ended after" line that follows; a run whose end is not in the lines lasts until the next start or the last
     * line (at most OPEN_RUN_MAX_MS). Not padded.
     */
    static List<Span> logRuns(List<String> lines, String name, long nowMs, TimeZone tz) {
        Stamper st = new Stamper(nowMs, tz);
        List<Span> out = new ArrayList<>();
        long openAt = -1, last = -1;
        boolean openIsOurs = false;
        for (String line : lines) {
            long t = st.of(line);
            if (t < 0) {
                continue;
            }
            last = t;
            String text = line.substring(15);
            Matcher s = START.matcher(text);
            if (s.find()) {
                if (openIsOurs) {
                    out.add(new Span(openAt, Math.min(t, openAt + OPEN_RUN_MAX_MS)));
                }
                openAt = t;
                openIsOurs = s.group(1).equals(name);
            } else if (openAt >= 0 && ENDED.matcher(text).find()) {
                if (openIsOurs) {
                    out.add(new Span(openAt, t));
                }
                openAt = -1;
                openIsOurs = false;
            }
        }
        if (openIsOurs) {
            out.add(new Span(openAt, Math.min(Math.max(last, openAt), openAt + OPEN_RUN_MAX_MS)));
        }
        return out;
    }

    /**
     * The lines of the app log @lines whose time is inside one of @windows (merged and sorted); a line with no stamp goes with
     * the stamped line before it. A stretch of lines left out is told by one line, "... N lines of other times left out".
     */
    static List<String> cutAppLog(List<String> lines, List<Span> windows, long nowMs, TimeZone tz) {
        List<String> out = new ArrayList<>();
        if (windows.isEmpty()) {
            return out;
        }
        Stamper st = new Stamper(nowMs, tz);
        boolean inside = false;
        int skipped = 0;
        for (String line : lines) {
            long t = st.of(line);
            if (t >= 0) {
                inside = false;
                for (Span w : windows) {
                    if (w.has(t)) {
                        inside = true;
                        break;
                    }
                }
            }
            if (inside) {
                if (skipped > 0) {
                    out.add("… " + skipped + (skipped == 1 ? " line" : " lines") + " of other times left out");
                    skipped = 0;
                }
                out.add(line);
            } else if (!line.isEmpty()) {
                skipped++;
            }
        }
        if (skipped > 0 && !out.isEmpty()) {
            out.add("… " + skipped + (skipped == 1 ? " line" : " lines") + " of other times left out");
        }
        return out;
    }
}
