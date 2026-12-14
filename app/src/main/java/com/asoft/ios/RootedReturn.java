package com.asoft.ios;

/**
 * How the last rooted session came back, in words: from the line of return.outcome (rooted-session-spec R-7.40) and the line
 * of return.cause (R-7.40a), as the root script's status passes them and as the return's broadcast carries them (R-7.42).
 * The cause says who or what asked for the return (the volume keys, the guest itself, the engine's end, a limit) and whether the
 * guest had drawn its first picture by then, which is what "had started" means here. The lines do not say which system ran, so
 * the words take it as an argument (RootedPrefs.sessionSystem, kept when the session was started). Pure; covered by
 * RootedReturnTest.
 */
final class RootedReturn {
    private RootedReturn() {
    }

    /** The cause words of R-7.40a. */
    static final String[] CAUSES = {"keys", "guest", "asked", "app", "engine", "noready", "nostart", "failed", "manual"};

    static final String NEVER_STOPPED = "Android was never stopped";

    /** The notice's channel for @s's sessions: iOS 27's keeps its id and its name, another system's has its own. */
    static String channelId(HostedSystem s) {
        return s.keyed("rooted");
    }

    static String channelName(HostedSystem s) {
        return s.name + " with root";
    }

    static final String RESTART_TITLE = "Back in Android after a restart";

    /** The notice after a restart of the phone, for the session of @s. */
    static String restartText(HostedSystem s) {
        return "The " + s.name + " session ended with a restart of the phone. The rooted mode's page says how.";
    }

    /** One line of return.cause. Immutable. */
    static final class Cause {
        final String word;
        /** Epoch seconds. */
        final long at;
        /** The guest's first own picture was on the screen when the return began. */
        final boolean booted;
        /** What the line says after that; null when nothing. */
        final String detail;

        Cause(String word, long at, boolean booted, String detail) {
            this.word = word;
            this.at = at;
            this.booted = booted;
            this.detail = detail;
        }
    }

    /** One line of return.outcome. Immutable. */
    static final class Outcome {
        /** "inplace", "failsafe" or "reboot". */
        final String kind;
        final long at;
        /** The rest of the line; null when nothing. */
        final String detail;

        Outcome(String kind, long at, String detail) {
            this.kind = kind;
            this.at = at;
            this.detail = detail;
        }
    }

    /** One line of return.run (the numbers the return recorded for the works report). Immutable. */
    static final class Run {
        /** Epoch seconds when the engine started (its pid was written), when iOS drew its first picture (0 = it did not), and when the return began. */
        final long start, ready, end;

        Run(long start, long ready, long end) {
            this.start = start;
            this.ready = ready;
            this.end = end;
        }
    }

    /** "<start> <ready> <end>" (epoch seconds, single spaces) as a Run; null when the line is not of that form. */
    static Run run(String line) {
        String[] w = line == null ? null : line.split(" ", -1);
        if (w == null || w.length != 3 || !digits(w[0]) || !digits(w[1]) || !digits(w[2])) {
            return null;
        }
        return new Run(Long.parseLong(w[0]), Long.parseLong(w[1]), Long.parseLong(w[2]));
    }

    /** "<cause> <epoch> <booted|notbooted>[ <detail>]" as a Cause; null when the line is not of that form. */
    static Cause cause(String line) {
        String[] w = head(line, 3);
        if (w == null || !oneOf(w[0], CAUSES) || !digits(w[1]) || !(w[2].equals("booted") || w[2].equals("notbooted"))) {
            return null;
        }
        return new Cause(w[0], Long.parseLong(w[1]), w[2].equals("booted"), w[3]);
    }

    /** "<inplace|failsafe|reboot> <epoch>[ <detail>]" as an Outcome; null when the line is not of that form. */
    static Outcome outcome(String line) {
        String[] w = head(line, 2);
        if (w == null || !oneOf(w[0], new String[] {"inplace", "failsafe", "reboot"}) || !digits(w[1])) {
            return null;
        }
        return new Outcome(w[0], Long.parseLong(w[1]), w[2]);
    }

    /** The first @n words of @line (single spaces between them) and, last, the rest (null when none); null when it has fewer. */
    private static String[] head(String line, int n) {
        if (line == null) {
            return null;
        }
        String[] out = new String[n + 1];
        int at = 0;
        for (int i = 0; i < n; i++) {
            if (at > line.length()) {
                return null;
            }
            int sp = line.indexOf(' ', at);
            String word = sp < 0 ? line.substring(at) : line.substring(at, sp);
            if (word.isEmpty()) {
                return null;
            }
            out[i] = word;
            at = sp < 0 ? line.length() + 1 : sp + 1;
        }
        out[n] = at >= line.length() ? null : line.substring(at);
        return out;
    }

    private static boolean oneOf(String s, String[] words) {
        for (String w : words) {
            if (w.equals(s)) {
                return true;
            }
        }
        return false;
    }

    private static boolean digits(String s) {
        if (s.isEmpty() || s.length() > 18) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }

    /** Why the session of @s came back, as a sentence; "" when nothing says. */
    static String why(Cause c, HostedSystem s) {
        if (c == null) {
            return "";
        }
        switch (c.word) {
            case "keys":
                return "You held both volume keys.";
            case "guest":
                if ("shutdown".equals(c.detail)) {
                    return s.shortName + " was shut down from its own menu.";
                }
                if ("restart".equals(c.detail)) {
                    return s.shortName + " was restarted from its own menu; a session with root ends there.";
                }
                return s.shortName + " asked to go back to Android.";
            case "asked":
                return "A return was asked for.";
            case "app":
                return "The return was asked from the app.";
            case "engine":
                if ("oom".equals(c.detail)) {
                    return c.booted ? "Android ran out of memory and stopped the engine."
                            : "Android ran out of memory and stopped the engine before " + s.shortName + " drew anything.";
                }
                return c.booted ? "The engine ended by itself." : "The engine ended before " + s.shortName + " drew anything.";
            case "noready":
                return s.shortName + " drew nothing within " + (c.detail != null && digits(c.detail) ? c.detail + " s" : "the time it gets")
                        + ", so the session came back by itself.";
            case "nostart":
                return s.shortName + " could not be started within 120 s, so the session came back by itself.";
            case "failed":
                return "The switch to " + s.shortName + " failed, so the session came back by itself.";
            default:
                return "The return was run by hand.";
        }
    }

    /** Whether @s had started, as a sentence; "" when nothing says. */
    static String booted(Cause c, HostedSystem s) {
        return c == null ? "" : c.booted ? s.name + " had started." : s.name + " had not started yet.";
    }

    /** The sentence of why already says that the guest had not started. */
    private static boolean whySaysNotBooted(Cause c) {
        return c.word.equals("noready") || c.word.equals("nostart") || c.word.equals("failed") || c.word.equals("engine") && !c.booted;
    }

    /**
     * When a rooted session ended, epoch ms: the cause line's time (when the return began), else the outcome's; 0 when neither is
     * known. The home page's "Last run, <when>" line takes it.
     */
    static long endAtMs(Outcome o, Cause c) {
        return c != null ? c.at * 1000 : o != null ? o.at * 1000 : 0;
    }

    /**
     * How a rooted session of @s ended, for the home page's line after "Last run, <when>: " (HostedData.lastRunLine): from what the
     * return recorded. The guest's own Shut Down or Restart (cause guest, detail shutdown or restart) and the kernel's low-memory
     * kill of the engine (cause engine, detail oom) are named (R-7.8a); an engine end without that detail is a crash, or a kill the
     * kernel log no longer held when the return read it, so the words name both. "" when neither line is known.
     */
    static String endText(Outcome o, Cause c, HostedSystem s) {
        if (c == null) {
            if (o == null) {
                return "";
            }
            return o.kind.equals("reboot") ? "the phone restarted during the rooted session, so how it ended was not seen"
                    : "the rooted session ended and Android came back through the fail-safe return";
        }
        String logs = "; the rooted page's session logs say which";
        switch (c.word) {
            case "keys":
                return "ended by holding both volume keys; Android came back";
            case "guest":
                if ("restart".equals(c.detail)) {
                    return s.name + " was restarted from its own menu; a session with root ends there, so Android came back";
                }
                return s.name + " shut down; Android came back";
            case "asked":
                return "a return to Android was asked for; Android came back";
            case "app":
                return "the return to Android was asked from the app";
            case "engine":
                if ("oom".equals(c.detail)) {
                    return c.booted ? "Android ran out of memory and stopped the engine while " + s.name + " ran"
                            : "Android ran out of memory and stopped the engine before " + s.name + " drew anything";
                }
                return c.booted ? "the engine ended unexpectedly while " + s.name + " ran (it crashed, or Android ran out of memory" + logs + ")"
                        : "the engine ended before " + s.name + " drew anything (it crashed, or Android ran out of memory" + logs + ")";
            case "noready":
                return s.name + " drew nothing in time; Android came back by itself";
            case "nostart":
                return s.name + " could not be started in time; Android came back by itself";
            case "failed":
                return "the switch to " + s.name + " failed; Android came back by itself";
            default:
                return "the return to Android was run by hand";
        }
    }

    /** The notice's first line, for a return that ended in place. */
    static String title(Outcome o, Cause c, HostedSystem s) {
        if (o != null && NEVER_STOPPED.equals(o.detail) || c != null && !c.booted) {
            return s.name + " did not start";
        }
        return c == null ? "Back in Android" : "Back in Android from " + s.name;
    }

    /** The notice's text, for a return that ended in place. */
    static String text(Outcome o, Cause c, HostedSystem s) {
        StringBuilder b = new StringBuilder();
        if (o != null && NEVER_STOPPED.equals(o.detail)) {
            b.append("Android was not stopped: nothing was changed.");
        }
        String why = why(c, s);
        if (!why.isEmpty()) {
            b.append(b.length() == 0 ? "" : " ").append(why);
        }
        if (c != null && !whySaysNotBooted(c) && !(o != null && NEVER_STOPPED.equals(o.detail))) {
            b.append(' ').append(booted(c, s));
        }
        return b.length() == 0 ? "The " + s.name + " session ended." : b.toString();
    }
}
