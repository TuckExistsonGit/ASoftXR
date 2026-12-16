package com.asoft.ios;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/**
 * Writes the CrashReport record of a rooted session that ended badly (RootedEnd decides), from what a read of the rooted mode has
 * already got: the status (RootedStatus) and the logs (RootedLogs) that RootedJob.read asks root for. It asks root for nothing of
 * its own, so it never makes the root manager's question come at a moment the app would not ask it. Once for a session: the app
 * keeps the key of the last session it recorded (RootedPrefs.endRecorded), and each record carries its session's key.
 */
final class RootedEndRecord {
    private RootedEndRecord() {}

    /**
     * Writes the record when @st's last session ended badly and has none. Needs the logs: @logs null (they could not be read) writes
     * nothing, and the next read tries again. Returns the record's id, null when none was written.
     */
    static String capture(Context c, RootedStatus st, List<RootedLogs.Log> logs) {
        RootedPrefs prefs = new RootedPrefs(c);
        HostedSystem sys = prefs.lastSessionSystem();
        RootedEnd.Bad bad = RootedEnd.judge(st, sys);
        if (bad == null || logs == null) {
            return null;
        }
        if (RootedEnd.alreadyRecorded(prefs.endRecorded(), bad.key, recordKeys(c))) {
            prefs.setEndRecorded(bad.key);
            return null;
        }
        List<String> engine = new ArrayList<>(RootedEnd.linesOf(logs, "session"));
        List<String> back = new ArrayList<>(RootedEnd.linesOf(logs, "return"));
        if (engine.isEmpty()) {
            engine.add("(the session's engine log was not there or was empty)");
        }
        int code = RootedEnd.exitCode(engine);
        int raw = RootedEnd.rawStatus(bad, code);
        String fatal = HostedCrash.fatalLine(engine);
        HostedCrash.End e = new HostedCrash.End();
        e.system = sys.name;
        e.word = sys.shortName;
        e.rawStatus = raw;
        e.how = bad.how;
        String cause = HostedCrash.cause(e, fatal, HostedCrash.stopLine(engine), HostedCrash.lastLine(engine));
        LinkedHashMap<String, String> h = RootedEnd.header(sys, bad, raw, cause, fatal, st.lastRun, RootedEnd.returnedLines(st),
                CrashReport.appVersion(c), CrashReport.phone());
        LinkedHashMap<String, List<String>> s = new LinkedHashMap<>();
        s.put(CrashText.XNUHOST_LOG, engine);
        s.put(RootedEnd.RETURN_LOG, back);
        String id = CrashReport.write(c, CrashReport.GUEST, "rooted", bad.endSec * 1000L, h, s, "last-crash.txt", false);
        if (id == null) {
            return null;
        }
        prefs.setEndRecorded(bad.key);
        // the system's card offers "Report this crash" for it until that system starts again (rooted start: RootedReturnNote.armed)
        CrashReport.keepPending(c, HostedCrash.osOf(sys), id);
        String said = "crash: " + sys.name + " rooted session " + h.get("status") + ": " + cause;
        AppLog.note(c, said.length() > 300 ? said.substring(0, 300) : said);
        return id;
    }

    /** The "session" lines of the records there are (header only). */
    static Set<String> recordKeys(Context c) {
        Set<String> keys = new HashSet<>();
        for (File f : CrashReport.files(c)) {
            CrashReport.Record r = CrashReport.parse(f, false);
            if (r != null && !r.fact("session").isEmpty()) {
                keys.add(r.fact("session"));
            }
        }
        return keys;
    }
}
