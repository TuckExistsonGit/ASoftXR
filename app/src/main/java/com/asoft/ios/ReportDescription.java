package com.asoft.ios;

/**
 * The one optional text box before a report goes anywhere ("What happened? What were you doing, and what did you expect?"):
 * what it asks, when it adds a line saying the logs hold no error, how its text is cleaned and where each kind of text puts it.
 * Empty is allowed everywhere. Pure (ReportDescriptionTest); the dialog is ReportAsk.
 */
final class ReportDescription {
    private ReportDescription() {}

    static final String QUESTION = "What happened? What were you doing, and what did you expect?";
    static final String NO_ERROR = "These logs hold no error. A few words on what went wrong help a lot.";
    /** A description is cut to this many characters: it goes into the issue's link too, whose room is short. */
    static final int MAX_CHARS = 1500;

    /**
     * Whether the box shows NO_ERROR above the field: when what is being sent holds no error. A record always holds one (it is a
     * stop, a crash or an end); a log holds one when it has a telling line (CrashText.telling: a stop, a hold or an error among its
     * routine lines); a zip holds one when an error record is among the items kept (errorRecord for each); a works report is about
     * a run that went well and never says it.
     */
    static boolean showNoError(boolean holdsError) {
        return !holdsError;
    }

    /** A record of @kind that is @crash counts as an error record for the zip: a crash, a stopped setup, the app's own end. */
    static boolean errorRecord(String kind, boolean crash) {
        return !CrashReport.GUEST.equals(kind) || crash;
    }

    /** The text of a log's lines holds an error when CrashText.telling finds a line (null: only routine lines). */
    static boolean logHoldsError(java.util.List<String> lines) {
        return CrashText.telling(lines) != null;
    }

    /**
     * @raw as the user typed it: line ends as \n, control characters out, white space trimmed, "<!--" and "-->" made harmless (a
     * comment opened in the text would swallow the report's marker), at most MAX_CHARS. "" for nothing.
     */
    static String clean(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.replace("\r\n", "\n").replace('\r', '\n').replaceAll("[\\p{Cntrl}&&[^\n\t]]", "").trim();
        s = s.replace("<!--", "<! --").replace("-->", "-- >");
        if (s.length() > MAX_CHARS) {
            s = s.substring(0, MAX_CHARS - 1).trim() + "…";
        }
        return s;
    }

    /**
     * The section an issue's body has at its top: the line "## Description", a blank line, the text and a blank line; with no
     * text the heading and its blank lines only (the user may type under it). The automation reads from that line to the next
     * heading, bold line, "---" or "<details>".
     */
    static String markdown(String cleaned) {
        return "## Description\n\n" + (cleaned == null || cleaned.isEmpty() ? "\n" : cleaned + "\n\n");
    }

    /** The section report.txt has at its top: always there, so that a reader sees that nothing was said. */
    static String plain(String cleaned) {
        return "Description\n-----------\n" + (cleaned == null || cleaned.isEmpty() ? "(none given)" : cleaned) + "\n\n";
    }

    /** The visible line near the top of an issue opened after the zip was saved. GitHub takes no file through a link. */
    static String zipNote(String zipName) {
        return "Attach the zip you just saved (" + zipName + ") by dragging it into this box.";
    }

    /** The works report's body with the description section at its top. */
    static String withWorksBody(String cleaned, String body) {
        return markdown(cleaned) + body;
    }
}
