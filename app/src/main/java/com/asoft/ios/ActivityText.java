package com.asoft.ios;

/**
 * The Activity page's words for one record the app kept (CrashReport.Record), from what the record holds and nothing else:
 * the row's second line and the one sentence in the sheet a tap opens. A record with no recorded reason says it stopped by itself.
 * Pure (ActivityTextTest).
 */
final class ActivityText {
    private ActivityText() {}

    /** The row's second line: when, and the short cause when the record has one. */
    static String sub(String when, String cause, String summary) {
        boolean add = cause != null && !cause.isEmpty() && !summary.contains(cause);
        return add ? when + " \u00b7 " + cause : when;
    }

    /**
     * The sheet's sentence. @kind a CrashReport kind ("guest", "setup", "app"), @crash the guest record says it crashed,
     * @cause the short cause or "" when none was recorded.
     */
    static String sentence(String kind, boolean crash, String cause) {
        boolean has = cause != null && !cause.isEmpty();
        if (CrashReport.GUEST.equals(kind)) {
            if (crash) {
                return has ? "It crashed: " + cause + "." : "It crashed. The app recorded no reason.";
            }
            return has ? "It stopped by itself: " + cause + "." : "It stopped by itself. The app recorded no reason.";
        }
        if (CrashReport.SETUP.equals(kind)) {
            return has ? "The setup stopped: " + cause + "." : "The setup stopped by itself. The app recorded no reason.";
        }
        return has ? "The app ended: " + cause + "." : "The app ended by itself. The app recorded no reason.";
    }
}
