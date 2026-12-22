package com.asoft.ios;

import java.util.Locale;

/**
 * What a home page says under a system's device, in the design's one pattern (DESIGN.md "Home B, four states"): one state
 * line whose first word may be green or red, ONE primary button, and at most one text link. Each system works out its
 * old state with the logic it always had (HostedPanel.apply, MainActivity.refresh26 ...) and names it as a Kind; this
 * class turns a Kind and a few words into the line, the button and the link, so the mapping is one table and tested
 * without Android (SystemLineTest).
 */
final class SystemLine {
    /** The state a system is in, from the page's point of view. */
    enum Kind {
        /** The first look is still running (off the UI thread). */
        CHECKING,
        /** Its files are not on the phone (or not whole): the button gets them. */
        NOT_THERE,
        /** A setup that makes its files runs or is paused. */
        SETTING_UP,
        /** Its files are there and it can start. */
        READY,
        /** On its way up (preparing, loading its save, the first minute). */
        STARTING,
        RUNNING,
        /** Going down (saving iOS's data). */
        STOPPING,
        /** It ended by itself (a crash record stands) and has not started again. */
        STOPPED,
        /** The last start did not run (its own error text). */
        FAILED,
        /** The set is whole but not this build's: the update comes before a start. */
        UPDATE,
        /** This phone or this build cannot run it now: a reason, and a button that checks again. */
        NOT_READY,
        /** A run from before is alive and this app follows none. */
        LEFTOVER,
        /** The system is not in this build at all. */
        UNAVAILABLE
    }

    /** What the link under the button does. */
    enum Link { NONE, DETAILS, TURN_OFF, WHAT_HAPPENED, STOP }

    /** The first word's colour: none (grey like the rest), the robot's green, or red. */
    enum Tone { PLAIN, GOOD, BAD }

    final Kind kind;
    final String word, rest, button, linkText;
    final Tone tone;
    final Link link;
    /** The button takes a tap (false: no button at all, or a faint one while a check runs). */
    final boolean buttonOn, hasButton;
    /** "Details" is offered beside a link that is something else (Turn off, What happened, Stop): the sheet stays reachable. */
    final boolean alsoDetails;

    private SystemLine(Kind kind, String word, Tone tone, String rest, String button, boolean hasButton, boolean buttonOn,
            Link link, String linkText, boolean alsoDetails) {
        this.kind = kind;
        this.word = word;
        this.tone = tone;
        this.rest = rest;
        this.button = button;
        this.hasButton = hasButton;
        this.buttonOn = buttonOn;
        this.link = link;
        this.linkText = linkText;
        this.alsoDetails = alsoDetails;
    }

    /** The whole line as plain text (tests, content descriptions). */
    String text() {
        return word + rest;
    }

    /**
     * @param kind the state
     * @param name the system's name ("iOS 27")
     * @param text the state's own words: where it runs (READY), a reason (NOT_READY, STOPPED, FAILED), progress (SETTING_UP,
     *             STARTING), a hint under "Get" (NOT_THERE); "" when there are none
     * @param primary the button's word from the system's old logic ("Start", "Set up", "Open", "Show", "Check again", the
     *                update's own); "Start" and "Set up" are written out with the name
     * @param runMs how long the run has been going (RUNNING)
     * @param details the system has a Details sheet (always true for the systems that have rows)
     * @param turnOff the system can be turned off from here (a run is up, or on its way up): the link is "Turn off" while it runs or starts
     */
    static SystemLine of(Kind kind, String name, String text, String primary, long runMs, boolean details, boolean turnOff) {
        String t = text == null ? "" : text.trim();
        String p = primary == null ? "" : primary;
        String start = "Start".equals(p) ? "Start " + name : p;
        Link det = details ? Link.DETAILS : Link.NONE;
        switch (kind) {
            case UNAVAILABLE:
                // (no build has a setup for the iPhone Duo yet: "yet" would sound like something to do)
                return new SystemLine(kind, "", Tone.PLAIN, HostedSetupWords.DUO_SOON.equals(t) ? t : "Not on this phone yet", "", false, false, Link.NONE, "", false);
            case NOT_THERE:
                // the hint under the button ("from Apple · about an hour") is a plain line; a tap on it opens Details
                return new SystemLine(kind, "", Tone.PLAIN, "Not on this phone yet", "Set up".equals(p) ? "Get " + name : p, true, true,
                        t.isEmpty() ? det : details ? Link.DETAILS : Link.NONE, t.isEmpty() ? "Details" : t, false);
            case SETTING_UP:
                return new SystemLine(kind, "", Tone.PLAIN, t.isEmpty() ? "Setting up" : t, p, true, true, det, "Details", false);
            case READY:
                return new SystemLine(kind, "Ready", Tone.GOOD, t.isEmpty() ? "" : " · " + t, start, true, true, det, "Details", false);
            case STARTING:
                return new SystemLine(kind, "Starting…", Tone.PLAIN, t.isEmpty() ? "" : " · " + t, p, true, !p.isEmpty(),
                        turnOff ? Link.TURN_OFF : det, turnOff ? "Turn off" : "Details", turnOff && details);
            case RUNNING:
                return new SystemLine(kind, "Running", Tone.GOOD, (runMs > 0 ? " · " + minutes(runMs) : "") + (t.isEmpty() ? "" : " · " + t), "Open", true, true,
                        turnOff ? Link.TURN_OFF : det, turnOff ? "Turn off" : "Details", turnOff && details);
            case STOPPING:
                return new SystemLine(kind, "Turning off…", Tone.PLAIN, t.isEmpty() ? "" : " · " + t, "Open", true, true, det, "Details", false);
            case STOPPED:
                return new SystemLine(kind, "Stopped.", Tone.BAD, t.isEmpty() ? "" : " " + t, "Start again", true, true,
                        Link.WHAT_HAPPENED, "What happened", details);
            case FAILED:
                return new SystemLine(kind, "Did not start.", Tone.BAD, t.isEmpty() ? "" : " " + t, "Start again", true, true,
                        Link.WHAT_HAPPENED, "What happened", false);
            case UPDATE:
                return new SystemLine(kind, "Update needed", Tone.PLAIN, t.isEmpty() ? "" : " · " + t, p, true, true, det, "Details", false);
            case NOT_READY:
                return new SystemLine(kind, "Not ready", Tone.PLAIN, t.isEmpty() ? "" : " · " + t, p, true, true, det, "Details", false);
            case LEFTOVER:
                return new SystemLine(kind, "", Tone.PLAIN, t.isEmpty() ? "An earlier run is still on" : t, start, true, true,
                        Link.STOP, "Stop", details);
            default:        // CHECKING
                return new SystemLine(kind, "Checking…", Tone.PLAIN, "", start.isEmpty() ? "Start " + name : start, true, true, det, "Details", false);
        }
    }

    /** "12 min", "1 h 5 min", "under a minute": how long a run has been going. */
    static String minutes(long ms) {
        long m = ms / 60_000;
        if (m < 1) {
            return "under a minute";
        }
        return m < 60 ? m + " min" : String.format(Locale.ROOT, "%d h %d min", m / 60, m % 60);
    }
}
