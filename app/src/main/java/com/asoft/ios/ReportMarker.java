package com.asoft.ios;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The last line of every GitHub issue the app opens: an HTML comment a machine reads and GitHub does not show.
 * {@code <!-- asoft-report v1 kind=crash system=ios27 mode=rootless app=0.2.0 sig=0123456789ab -->}, with " zip-req" before the
 * closing when the issue is opened from the zip flow (the user was told to attach the zip). The signature is a short hash of a
 * normalized form of the failure, so that two reports of the same failure meet (numbers, addresses, pids, times and the variable
 * parts of paths do not count). Pure (ReportMarkerTest).
 */
final class ReportMarker {
    private ReportMarker() {}

    static final String CRASH = "crash", SETUP = "setup", APP = "app", DESCRIBE = "describe", WORKS = "works";
    /** The kinds of the rooted mode's own reports: a port request, a port status report, the "how did it go" report. */
    static final String PORT = "port", PORT_STATUS = "port-status", ROOTED_REPORT = "rooted";
    static final String ROOTED = "rooted", ROOTLESS = "rootless", NONE = "none";
    /** The marker's first words; a reader looks for this at the start of the last line. */
    static final String PREFIX = "<!-- asoft-report v1 ";

    /** The marker's kind of a record of CrashReport's kind @recordKind ("guest", "setup", "app"). */
    static String kindOfRecord(String recordKind) {
        return CrashReport.GUEST.equals(recordKind) ? CRASH : CrashReport.SETUP.equals(recordKind) ? SETUP
                : CrashReport.APP.equals(recordKind) ? APP : DESCRIBE;
    }

    /** The version name as one word: letters, digits and . _ + -, anything else as "_"; "unknown" when empty. */
    static String word(String app) {
        String s = app == null ? "" : app.trim();
        int sp = s.indexOf(' ');
        if (sp > 0) {
            s = s.substring(0, sp);          // "0.2.0 (200)" as appVersion() has it: the name only
        }
        s = s.replaceAll("[^A-Za-z0-9._+-]", "_");
        return s.isEmpty() ? "unknown" : s;
    }

    /**
     * The marker line. @kind one of the kinds above (else describe), @system a LogsFilter id (else none), @mode rooted, rootless
     * (else none), @app the version name, @sig signature() (null or empty: "-"), @zipReq the zip flow.
     */
    static String line(String kind, String system, String mode, String app, String sig, boolean zipReq) {
        String k = CRASH.equals(kind) || SETUP.equals(kind) || APP.equals(kind) || DESCRIBE.equals(kind) || WORKS.equals(kind)
                || PORT.equals(kind) || PORT_STATUS.equals(kind) || ROOTED_REPORT.equals(kind) ? kind : DESCRIBE;
        String s = LogsFilter.valid(system) == null ? NONE : system;
        String m = ROOTED.equals(mode) || ROOTLESS.equals(mode) ? mode : NONE;
        String g = sig != null && sig.matches("[0-9a-f]{12}") ? sig : "-";
        return PREFIX + "kind=" + k + " system=" + s + " mode=" + m + " app=" + word(app) + " sig=" + g + (zipReq ? " zip-req" : "")
                + " -->";
    }

    // -- the signature

    private static final Pattern PATH = Pattern.compile("(?:<[a-z]+>|~)?(?:/[^\\s/\"'<>(),;]+)+/?");
    private static final Pattern HEX0X = Pattern.compile("0x[0-9a-fA-F]+");
    private static final Pattern HEXRUN = Pattern.compile("(?<![A-Za-z0-9_])[0-9a-fA-F]{8,}(?![A-Za-z0-9_])");
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:[.:,/_-]\\d+)*");
    private static final Pattern REPEATS = Pattern.compile(" ?\\(\u00d7#\\)$");
    private static final Pattern STAMP = Pattern.compile("^\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d ");

    /**
     * @line as the signature sees it: its time stamp off; a path as its last name; "0x..." addresses, hex runs of eight digits or
     * more (hashes, ids) and every number, pids, versions and times among them, as "#"; white space as one space; lower case.
     */
    static String normalize(String line) {
        if (line == null) {
            return "";
        }
        String s = STAMP.matcher(line.trim()).replaceFirst("");
        java.util.regex.Matcher pm = PATH.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (pm.find()) {
            String p = pm.group();
            int cut = p.endsWith("/") ? p.lastIndexOf('/', p.length() - 2) : p.lastIndexOf('/');
            pm.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement("<path>/" + p.substring(cut + 1)));
        }
        pm.appendTail(sb);
        s = sb.toString();
        s = HEX0X.matcher(s).replaceAll("#");
        s = HEXRUN.matcher(s).replaceAll("#");
        s = NUMBER.matcher(s).replaceAll("#");
        s = s.replaceAll("#(?:[.:,/_-]#)+", "#");
        s = REPEATS.matcher(s).replaceFirst("");
        return s.replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }

    /**
     * The first 12 hex digits of the SHA-256 of kind, system, mode, @exit (how the engine or the step ended: "exit code 1",
     * "signal 6 (SIGABRT)", as it is; "" for none) and the normalized @lastLine (the engine's or the setup's last meaningful
     * line). "-" when there is no failure line: a report without one has nothing to meet another by.
     */
    static String signature(String kind, String system, String mode, String exit, String lastLine) {
        String n = normalize(lastLine);
        if (n.isEmpty()) {
            return "-";
        }
        String text = (kind == null ? "" : kind) + "|" + (system == null ? "" : system) + "|" + (mode == null ? "" : mode) + "|"
                + (exit == null ? "" : exit.trim().toLowerCase(Locale.ROOT)) + "|" + n;
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                b.append(String.format(Locale.ROOT, "%02x", d[i] & 0xff));
            }
            return b.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
