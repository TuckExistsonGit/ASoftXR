package com.asoft.ios;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The record of a rooted session that ended badly. A rooted session runs outside the app (Android's framework is stopped), so the
 * app cannot see its end; it reads afterwards what the root scripts left: the status verb's outcome, cause and run rows
 * (RootedStatus) and the session's logs (RootedLogs). Whether that session ended badly, which one it was, whether it has a record
 * already, and what the record's header says are decided here, from those and nothing else. Pure (RootedEndTest);
 * RootedEndRecord reads the app's side and writes the record (CrashReport.write).
 *
 * A bad end is one the scripts name: the engine ended by itself (return.cause "engine", with or without the kernel's memory kill),
 * the guest drew nothing in time ("noready") or the engine did not start ("nostart"), the switch failed ("failed"), the return
 * had to restart the phone as its fail-safe (return.outcome "failsafe"), or a restart of the phone came with no return at all
 * (outcome "reboot" and no cause: the session was lost). Not bad: the user's own return (keys, asked, app, manual) and the guest's
 * own Shut Down or Restart (cause "guest"), as for the hosted mode (GuestHalt).
 */
final class RootedEnd {
    private RootedEnd() {}

    /** What the record's "start" line says. */
    static final String START = "a rooted session (the root scripts, outside the app)";
    /** The record's section for the return script's own log (the session's log is CrashText.XNUHOST_LOG's). */
    static final String RETURN_LOG = "return log";

    /** The marker's mode for a record: its header's "mode" (rooted, rootless), else rootless when it has xnuhost's log, else none. */
    static String modeOf(String headerMode, boolean hasXnuhostLog) {
        if (ReportMarker.ROOTED.equals(headerMode) || ReportMarker.ROOTLESS.equals(headerMode)) {
            return headerMode;
        }
        return hasXnuhostLog ? ReportMarker.ROOTLESS : ReportMarker.NONE;
    }

    /** A session that ended badly: which one, and how it was told. */
    static final class Bad {
        /** The session's key in a record's "session" line; see {@link #keyOf}. */
        final String key;
        /** Epoch seconds: when the return began (the cause line's time), else the outcome's. */
        final long endSec;
        /** How the scripts say it ended, in words (RootedReturn.endText). */
        final String how;
        /** The engine's wait status as far as the scripts say it: signal 9 for the kernel's memory kill, else -1 (the log may say more). */
        final int rawStatus;

        private Bad(String key, long endSec, String how, int rawStatus) {
            this.key = key;
            this.endSec = endSec;
            this.how = how;
            this.rawStatus = rawStatus;
        }
    }

    /** The key of the session whose return said @endSec: the scripts' own epoch, one per session (return.cause is rewritten by each). */
    static String keyOf(long endSec) {
        return "rooted-" + endSec;
    }

    /**
     * The last session of @st as a Bad when it ended badly, null when it did not, when none ended (an open session, none ever run) or
     * when the scripts left no time to tell it by. @sys: the system it ran (RootedPrefs.lastSessionSystem), for the words.
     */
    static Bad judge(RootedStatus st, HostedSystem sys) {
        if (st == null || !st.stagePresent || st.sessionOpen) {
            return null;
        }
        RootedReturn.Cause c = st.lastCause;
        RootedReturn.Outcome o = st.lastReturn == null ? null : new RootedReturn.Outcome(st.lastReturn, st.lastReturnAt, st.lastReturnDetail);
        long end = RootedReturn.endAtMs(o, c) / 1000;
        if (end <= 0) {
            return null;
        }
        boolean failsafe = o != null && o.kind.equals("failsafe");
        boolean lost = c == null && o != null && o.kind.equals("reboot");
        boolean badCause = c != null && (c.word.equals("engine") || c.word.equals("noready") || c.word.equals("nostart")
                || c.word.equals("failed"));
        if (!failsafe && !lost && !badCause) {
            return null;
        }
        String how = RootedReturn.endText(o, c, sys);
        if (failsafe) {
            how = "Android came back through the fail-safe restart" + (o.detail == null || o.detail.isEmpty() ? "" : " (" + o.detail + ")")
                    + (c == null ? "" : "; " + how);
        }
        boolean oom = c != null && c.word.equals("engine") && "oom".equals(c.detail);
        return new Bad(keyOf(end), end, how, oom ? 9 : -1);
    }

    /**
     * Whether the session @key has its record: @lastKey is the one the app kept when it wrote the last (it outlives the record, which
     * can be pruned or deleted), @recordKeys the "session" lines of the records there are now.
     */
    static boolean alreadyRecorded(String lastKey, String key, Collection<String> recordKeys) {
        return key.equals(lastKey) || recordKeys != null && recordKeys.contains(key);
    }

    private static final Pattern EXIT = Pattern.compile("xnuhost I exit (\\d+)\\b");

    /** The engine's exit code as its own log says it ("xnuhost I exit N", its last line); -1 when the lines have none. */
    static int exitCode(List<String> lines) {
        for (int i = lines.size() - 1; i >= 0; i--) {
            Matcher m = EXIT.matcher(lines.get(i));
            if (m.find()) {
                try {
                    return Integer.parseInt(m.group(1));
                } catch (NumberFormatException e) {
                    return -1;
                }
            }
        }
        return -1;
    }

    /** The wait status for @code: the engine's exit code as a status; @bad's own (signal 9 for a memory kill) when the log says none. */
    static int rawStatus(Bad bad, int code) {
        return code >= 0 && code <= 255 ? code << 8 : bad.rawStatus;
    }

    /** The facts of @run (return.run), "not known" when there is none. */
    static String uptime(RootedReturn.Run run) {
        return run == null || run.end < run.start ? "not known" : CrashReport.duration((run.end - run.start) * 1000L);
    }

    /** What a session that lived this long reports as its first picture: the seconds from the engine's start, or none. */
    static String firstPicture(RootedReturn.Run run) {
        if (run == null) {
            return "not known";
        }
        return run.ready >= run.start && run.ready > 0 ? CrashReport.duration((run.ready - run.start) * 1000L) + " after the engine started"
                : "none (the guest drew no picture)";
    }

    /**
     * The record's header: the hosted records' order (HostedCrash.header) for what a rooted session has, with "mode: rooted" and the
     * session's key. @phone and @app are the app's (CrashReport.phone, appVersion); @fatal the log's last panic line, null for none.
     */
    static LinkedHashMap<String, String> header(HostedSystem sys, Bad bad, int raw, String cause, String fatal, RootedReturn.Run run,
            String returned, String app, String phone) {
        LinkedHashMap<String, String> h = new LinkedHashMap<>();
        h.put("os", String.valueOf(HostedCrash.osOf(sys)));
        h.put("guest", sys.name);
        h.put("start", START);
        h.put("mode", HostedCrash.MODE_ROOTED);
        h.put("session", bad.key);
        h.put("uptime", uptime(run));
        h.put("status", CrashText.describeStatus(raw));
        h.put("crash", "yes");
        h.put("cause", cause);
        h.put("fatal", fatal == null ? "" : fatal);
        h.put("app", app);
        h.put("phone", phone);
        h.put("first_picture", firstPicture(run));
        h.put("return", returned);
        return h;
    }

    /** The scripts' own lines of the return, for the record: "cause <line>; outcome <line>; run <line>" with what is there. */
    static String returnedLines(RootedStatus st) {
        StringBuilder b = new StringBuilder();
        RootedReturn.Cause c = st.lastCause;
        if (c != null) {
            b.append("cause ").append(c.word).append(' ').append(c.at).append(' ').append(c.booted ? "booted" : "notbooted")
                    .append(c.detail == null ? "" : " " + c.detail);
        }
        if (st.lastReturn != null) {
            b.append(b.length() == 0 ? "" : "; ").append("outcome ").append(st.lastReturn).append(' ').append(st.lastReturnAt)
                    .append(st.lastReturnDetail == null ? "" : " " + st.lastReturnDetail);
        }
        if (st.lastRun != null) {
            b.append(b.length() == 0 ? "" : "; ").append("run ").append(st.lastRun.start).append(' ').append(st.lastRun.ready).append(' ')
                    .append(st.lastRun.end);
        }
        return b.toString();
    }

    /** The lines of the log @id among @logs (RootedLogs.list), empty when it is not there. */
    static List<String> linesOf(List<RootedLogs.Log> logs, String id) {
        if (logs != null) {
            for (RootedLogs.Log l : logs) {
                if (l.id.equals(id)) {
                    return l.lastLines;
                }
            }
        }
        return java.util.Collections.emptyList();
    }
}
