package com.asoft.ios;

/**
 * What a report's text gets besides its facts and logs: the user's description (at the top, under "## Description"), the line that
 * tells them to attach the zip they just saved (the zip flow), and the machine-readable marker as the very last line
 * (ReportMarker). Pure (ReportDescriptionTest). CrashText.body, fitBody and fitBodyPacked take one; NONE adds nothing.
 */
final class ReportFrame {
    static final ReportFrame NONE = new ReportFrame("", null, "", java.util.Collections.<String>emptyList());

    /** The description as ReportDescription.clean() leaves it; "" for none. */
    final String description;
    /** The saved zip's file name when the issue is opened from the zip flow, else null. */
    final String zipName;
    /** ReportMarker.line(); "" for none. */
    final String marker;
    /** The lines that say what failed (already scrubbed), for the "## Error lines" section; empty: no section. */
    final java.util.List<String> errorLines;

    private ReportFrame(String description, String zipName, String marker, java.util.List<String> errorLines) {
        this.errorLines = errorLines;
        this.description = description;
        this.zipName = zipName;
        this.marker = marker;
    }

    /** @description as the user wrote it (it is cleaned here). */
    static ReportFrame of(String description, String zipName, String marker) {
        return new ReportFrame(ReportDescription.clean(description), zipName, marker == null ? "" : marker,
                java.util.Collections.<String>emptyList());
    }

    ReportFrame withMarker(String marker) {
        return new ReportFrame(description, zipName, marker == null ? "" : marker, errorLines);
    }

    /** The same with @lines (blank ones dropped, duplicates once) as its error lines. */
    ReportFrame withErrorLines(java.util.List<String> lines) {
        java.util.List<String> keep = new java.util.ArrayList<>();
        for (String l : lines) {
            if (l != null && !l.trim().isEmpty() && !keep.contains(l.trim())) {
                keep.add(l.trim());
            }
        }
        return new ReportFrame(description, zipName, marker, keep);
    }

    boolean hasDescription() {
        return !description.isEmpty();
    }

    /** The zip line (when there is one) and the description section (when there is one), each followed by a blank line; "" for neither. */
    String top() {
        StringBuilder b = new StringBuilder();
        if (zipName != null) {
            b.append(ReportDescription.zipNote(zipName)).append("\n\n");
        }
        b.append(ReportDescription.markdown(description));
        return b.toString();
    }
}
