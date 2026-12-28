package com.asoft.ios;

import java.util.ArrayList;
import java.util.List;

/**
 * Which one system the first-run screen recommends, and in which words. Pure: no Android in here, so a JVM test runs
 * it (OnboardingPickTest); OnboardingProbe reads the phone into {@link Facts}, this class only decides.
 * <p>
 * The app runs its systems on the phone's own chip (the hosted engine). The answer page lists four rows, iOS 27, macOS, iOS 16
 * and watchOS, each a yes or a no with a reason, from the same engine check (HostedGate); {@link #rows} makes them. iOS 27 is
 * also the proposed one, and the experiments ({@link #EXPERIMENTS}) have rows of their own, {@link Pick#golden} (the fields of {@link Pick} below):
 * <ul>
 * <li>iOS 27 when its panel is in this build and the gate (HostedGate) passed, or when the rooted mode fits: root was
 * seen on the phone, this phone model has a rooted port, and the rooted mode is in this build. Root is only looked for
 * (RootDetect: an su file, a root manager app), never asked for, so no root manager question appears on the first-run
 * screen. The model alone is not enough: most phones with a port are not rooted. A hidden root is not seen, so such a
 * phone gets the rootless answer here, and the first Start asks anyway (HostedPanel.chooseMode). The gate's note
 * ("only measured on the Galaxy S25 Ultra") goes under it.</li>
 * <li>else nothing: the page says why in the gate's own words.</li>
 * </ul>
 * A number in a sentence here always comes from the facts.
 */final class OnboardingPick {
    private OnboardingPick() {}

    /** DeviceView's drawings, copied so that this class stays pure (DeviceView.ISLAND and DeviceView.NOTCH). */
    static final int ISLAND = 0, NOTCH = 1;

    /** What the probe found. A field left at its default means "not found out" and is never read as a pass. */
    static final class Facts {
        String model = "";
        /** No ARM phone (HostArch.notArm): nothing to recommend. */
        boolean notArm;

        /** iOS 27's panel is in this build (HostedDevice.panelShown). */
        boolean hostedPanel;
        /** The gate ran and answered. */
        boolean hostedRan;
        boolean hostedOk;
        final List<String> hostedReasons = new ArrayList<>();
        /** The gate's caution for a phone that passes ("" for none). */
        String hostedNote = "";

        long ramBytes;

        /** This phone's free storage in bytes (the app's files folder), -1 = not read. */
        long freeBytes = -1;
        /** What iOS 27's setup needs free (PhoneSetupHosted.needBytes), 0 or less = not known. */
        long hostedNeed = -1;
        /** The setup's download in words, "11.4 GB from Apple, about an hour" (HostedSetupWords.downloadLine); "" = not known. */
        String hostedDownload = "";
        /** macOS, iOS 16, watchOS and the experiments, each by its guest key; a system left out counts as not in this build. */
        final List<Other> others = new ArrayList<>();

        /** The phone folds like a book (PhoneFold): the iPhone Duo is checked too and gets a page before the tree. */
        boolean folds;

        /** Root was seen on this phone (RootDetect.look(context).any()): an su file or a root manager app. Never asked for. */
        boolean rootSeen;
        /** This phone model has a rooted port in ports/ (RootedDevice.fits(RootedDevice.here())). */
        boolean rootedPort;
        /** The rooted mode is in this build: it is started from iOS 27's panel, so the panel is (HostedDevice.panelShown). */
        boolean rootedInBuild;

        /** The tested-phones list was there to ask. Without it a missing row means nothing. */
        boolean listKnown;
        /** The list's best row for this phone and iOS 27, null = none (TestedPhones.find). */
        TestedPhones.Entry row27;
    }

    /** The facts of one of the systems after iOS 27: the same gate, the setup's words and its room. */
    static final class Other {
        final String name, guest;
        /** The build carries the engine and this system's setup. */
        boolean inBuild;
        boolean ran, ok;
        final List<String> reasons = new ArrayList<>();
        /** The gate's caution for a phone that passes ("" for none). */
        String note = "";
        String download = "";
        /** What the setup needs free (PhoneSetupHosted.needBytes), 0 or less = not known. */
        long need = -1;

        Other(String name, String guest) {
            this.name = name;
            this.guest = guest;
        }
    }

    /** The guest keys of the rows (TestedPhones.IOS27, IOS16 and WATCH are the app's; macOS has none there). */
    static final String MACOS = "macos", DUO = "duo", IOS7 = "ios7", VISION = "visionos";

    /** The four systems of the answer page, in its order: name and guest key. */
    static final String[][] SYSTEMS = {{"iOS 27", TestedPhones.IOS27}, {"macOS", MACOS}, {"iOS 16", TestedPhones.IOS16}, {"watchOS", TestedPhones.WATCH}};

    /** The experiments, the golden apples in the leaves: name and guest key, in the tree's order (OrchardStage.SYSTEMS). */
    static final String[][] EXPERIMENTS = {{"iOS 7", IOS7}, {"iPhone Duo", DUO}, {"visionOS", VISION}};

    /** The screen's answer; exactly these fields are read by OnboardingActivity. */
    static final class Pick {
        /** TestedPhones.IOS27, "" = nothing to recommend. */
        String guest = "";
        /** DeviceView.ISLAND for iOS 27. */
        int device;
        String title = "";
        String line = "";
        /** Drawn in orange, "" for none. */
        String caution = "";
        /** A faint line, "" for none. */
        String also = "";
        String button = "";
        /** The button is an outline (the slow case), not filled. */
        boolean quiet;
        String otherLink = "";
        /** The lines of the dialog behind {@link #otherLink}: each other system, and why or why not. */
        final List<String> others = new ArrayList<>();
        /** The answer page's rows, one per system (see {@link #rows}); empty for a pick the demo makes by hand. */
        final List<Row> systems = new ArrayList<>();
        /** The experiments in this build, each a yes or a no (the iPhone Duo not, when {@link #duo} has its own page). */
        final List<Row> golden = new ArrayList<>();
        /** iPhone Duo, for a phone that folds and can run it; null: it has no page of its own. */
        Row duo;
        /** Its setup's download in words, "" = not known. */
        String duoDownload = "";
        /** The line under the main button ("from Apple, about an hour"), "" for none. */
        String hint = "";

        /** The row the answer's button gets: the proposed system where its row says yes, else the first that does; null for none. */
        Row first() {
            Row found = null;
            for (Row r : systems) {
                if (r.yes && !r.guest.isEmpty() && (found == null || r.guest.equals(guest))) {
                    found = r;
                }
            }
            for (Row r : golden) {
                if (r.yes && found == null) {
                    found = r;
                }
            }
            return found;
        }

        /** Something can be set up: a row says yes (a pick the demo makes by hand has no rows: its guest says). */
        boolean any() {
            if (first() != null) {
                return true;
            }
            return systems.isEmpty() && !guest.isEmpty();
        }
    }

    /** One system on the answer page: its name, a yes or a no in a few words, and the longer reason a tap opens. */
    static final class Row {
        final String name, value, detail, guest;
        /** A faint line under the row: the setup's size and time and the gate's note (a yes), the room that is missing (a no); "" for none. */
        final String info;
        final boolean yes;

        /** @guest the system's key (SYSTEMS) when the screen can start its setup, else "". */
        Row(String name, boolean yes, String value, String detail, String guest) {
            this(name, yes, value, detail, guest, "");
        }

        Row(String name, boolean yes, String value, String detail, String guest, String info) {
            this.name = name;
            this.yes = yes;
            this.value = value;
            this.detail = detail;
            this.guest = guest;
            this.info = info;
        }
    }

    /** Under "Get ..." on the answer page: what the setup of each system is (the home page's lines for them). */
    static String hintFor(String guest) {
        return TestedPhones.IOS27.equals(guest) ? "from Apple \u00b7 about an hour" : "";
    }

    /** The main button's word on the answer page: "Set up iOS 27" is "Get iOS 27" there. */
    static String getButton(String button) {
        return button.startsWith("Set up ") ? "Get " + button.substring(7) : button;
    }

    /** Under the pick when the rootless gate passes and root is also seen with a port. */
    static final String ROOT_ALSO = "This phone has root: iOS 27 can also run in rooted mode. The first Start asks which.";

    static Pick decide(Facts f) {
        Pick p = new Pick();
        if (f.notArm) {
            return p;
        }
        boolean ok27 = f.hostedPanel && f.hostedRan && f.hostedOk;
        boolean rooted = f.rootSeen && f.rootedPort && f.rootedInBuild;
        if (ok27) {
            p.guest = TestedPhones.IOS27;
            p.device = ISLAND;
            p.title = "iOS 27 fits this phone";
            p.line = "Not emulated: it runs on the phone's own chip.";
            p.caution = f.hostedNote == null ? "" : f.hostedNote;
            p.button = "Set up iOS 27";
            p.also = rooted ? ROOT_ALSO : "";
        } else if (rooted) {
            p.guest = TestedPhones.IOS27;
            p.device = ISLAND;
            p.title = "iOS 27 fits this phone, with root";
            p.line = "Not emulated: it runs on the phone's own chip. Android pauses while iOS runs.";
            p.caution = "Root was seen on this phone. The first Start asks for it; without root iOS 27 does not start here.";
            p.button = "Set up iOS 27";
            p.others.add(line27(f).replaceFirst("^iOS 27:", "iOS 27 without root:"));
        } else {
            p.title = "iOS 27 does not fit this phone";
            p.device = ISLAND;
            p.others.add(line27(f));
            if (f.rootSeen && !f.rootedPort && f.rootedInBuild) {
                p.others.add("iOS 27 with root: root was seen, but this phone model has no rooted port yet.");
            }
        }
        p.hint = hintFor(p.guest);
        p.systems.addAll(rows(f, ok27, rooted));
        if (f.folds) {
            Row r = otherRow(f, "iPhone Duo", DUO);
            p.duo = r.yes ? r : null;
            for (Other o : f.others) {
                if (DUO.equals(o.guest) && o.download != null) {
                    p.duoDownload = o.download;
                }
            }
        }
        for (String[] s : EXPERIMENTS) {
            boolean carried = false;
            for (Other o : f.others) {
                carried |= o.guest.equals(s[1]) && o.inBuild;
            }
            if (carried && !(p.duo != null && DUO.equals(s[1]))) {
                p.golden.add(otherRow(f, s[0], s[1]));
            }
        }
        if (p.guest.isEmpty() && p.first() != null) {
            p.guest = p.first().guest;
        }
        return p;
    }
    // -- the answer's words on the tree

    private static final String[] COUNTS = {"none", "one", "two", "three", "four", "five", "six", "seven"};

    /** The answer's heading: which systems this phone can run. */
    static String heading(Pick p) {
        List<String> yes = new ArrayList<>();
        List<Row> rows = new ArrayList<>(p.systems);
        rows.addAll(p.golden);
        for (Row r : rows) {
            if (r.yes) {
                yes.add(r.name);
            }
        }
        if (yes.isEmpty()) {
            return p.any() ? "This phone can run iOS 27" : p.systems.size() > 1 || p.title.isEmpty() ? "None of them fits this phone" : p.title;
        }
        if (yes.size() == rows.size() && yes.size() >= SYSTEMS.length) {
            return "This phone can run all " + COUNTS[yes.size()];
        }
        if (yes.size() > SYSTEMS.length) {
            // more names than a heading holds
            return "This phone can run " + COUNTS[yes.size()] + " of the " + COUNTS[rows.size()];
        }
        String last = yes.remove(yes.size() - 1);
        return "This phone can run " + (yes.isEmpty() ? last : String.join(", ", yes) + " and " + last);
    }

    /** Under the tree once it is shaken out: the experiments that do not run here, each with its reason in a few words; "" for none. */
    static String missing(Pick p) {
        StringBuilder b = new StringBuilder();
        for (Row r : p.golden) {
            if (!r.yes) {
                b.append(b.length() == 0 ? "" : "\n").append(r.value.startsWith(r.name) ? r.value : r.name + ": " + r.value);
            }
        }
        return b.toString();
    }

    /** Under an opened apple: size, time and note of a system that runs here, the whole reason of one that does not. */
    static String opened(Row r) {
        if (r.yes) {
            return r.info.isEmpty() ? r.detail : r.info;
        }
        String s = r.detail.startsWith(r.name + ": ") ? r.detail.substring(r.name.length() + 2) : r.detail;
        return s.isEmpty() ? r.value : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // -- the answer page's rows

    /** At most this many words of a reason go into a row (the sheet behind the row has the whole sentence). */
    static final int SHORT_WORDS = 6;

    /** @s cut to {@link #SHORT_WORDS} words at its first stop, lower case first letter kept as it is. */
    static String shortReason(String s) {
        String t = s == null ? "" : s.replace('\n', ' ').trim();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '.' || c == ';' || c == ':' && i > 0) {
                t = t.substring(0, i);
                break;
            }
        }
        String[] w = t.trim().split("\\s+");
        if (w.length <= SHORT_WORDS) {
            return t.trim();
        }
        return String.join(" ", java.util.Arrays.copyOf(w, SHORT_WORDS)) + "\u2026";
    }

    private static String lower(String s) {
        return s.isEmpty() ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    private static List<Row> rows(Facts f, boolean ok27, boolean rooted) {
        List<Row> out = new ArrayList<>();
        String room27 = noRoom(f.hostedNeed, f.freeBytes);
        String dl27 = f.hostedDownload == null ? "" : f.hostedDownload;
        String note27 = noteShort(f.hostedNote);
        if ((ok27 || rooted) && room27 != null) {
            out.add(new Row("iOS 27", false, "not enough room", "iOS 27: " + room27, "", roomInfo(f.hostedNeed, f.freeBytes)));
        } else if (ok27) {
            out.add(new Row("iOS 27", true, "yes", "Not emulated: it runs on the phone's own chip."
                    + (f.hostedNote == null || f.hostedNote.isEmpty() ? "" : " " + f.hostedNote)
                    + (dl27.isEmpty() ? "" : " " + end(dl27)), TestedPhones.IOS27, join(dl27, note27)));
        } else if (rooted) {
            out.add(new Row("iOS 27", true, "yes, with root", "Root was seen on this phone. The first Start asks for it; without root iOS 27 does not start here. "
                    + line27(f).replaceFirst("^iOS 27:", "Without root:") + (dl27.isEmpty() ? "" : " " + end(dl27)), TestedPhones.IOS27, dl27));
        } else {
            String why = !f.hostedPanel ? "not in this build" : !f.hostedRan ? "its test did not finish"
                    : String.join(" ", f.hostedReasons).trim().isEmpty() ? "not on this phone" : lower(shortReason(String.join(" ", f.hostedReasons)));
            out.add(new Row("iOS 27", false, why, line27(f), ""));
        }
        for (int i = 1; i < SYSTEMS.length; i++) {
            out.add(otherRow(f, SYSTEMS[i][0], SYSTEMS[i][1]));
        }
        return out;
    }

    /** One of the systems after iOS 27: the gate's answer for it, then the room its setup needs. */
    private static Row otherRow(Facts f, String name, String guest) {
        Other o = null;
        for (Other x : f.others) {
            if (x.guest.equals(guest)) {
                o = x;
            }
        }
        if (o == null || !o.inBuild) {
            return new Row(name, false, "not in this build", name + ": not in this build.", "");
        }
        if (!o.ran) {
            return new Row(name, false, "its test did not finish", name + ": its test did not finish.", "");
        }
        if (!o.ok) {
            String all = String.join(" ", o.reasons).replace('\n', ' ').trim();
            return new Row(name, false, all.isEmpty() ? "not on this phone" : lower(shortReason(all)),
                    name + ": " + end(all.isEmpty() ? "does not fit this phone" : all), "");
        }
        String room = noRoom(o.need, f.freeBytes);
        if (room != null) {
            return new Row(name, false, "not enough room", name + ": " + room, "", roomInfo(o.need, f.freeBytes));
        }
        String dl = o.download == null ? "" : o.download;
        String note = o.note == null ? "" : o.note.trim();
        return new Row(name, true, "yes", "Not emulated: it runs on the phone's own chip." + (note.isEmpty() ? "" : " " + note.replace('\n', ' '))
                + (dl.isEmpty() ? "" : " " + end(dl)), guest, join(dl, noteShort(note)));
    }

    /** The words for a phone with too little free storage for a setup, with the numbers; null when it fits or a number is not known. */
    static String noRoom(long need, long free) {
        if (need <= 0 || free < 0 || free >= need) {
            return null;
        }
        return String.format(java.util.Locale.ROOT, "not enough free storage, %.1f GB free and about %.1f GB needed.", free / 1e9, need / 1e9);
    }

    private static String roomInfo(long need, long free) {
        return String.format(java.util.Locale.ROOT, "%.1f GB free, about %.1f GB needed", free / 1e9, need / 1e9);
    }

    /**
     * The gate's note (one or more lines) in a short form for under a row: each line cut at its first stop, the "not tried on this
     * model" line (which reads "... has only been run on the Galaxy S25 Ultra (this is a ...)") before the bracket. "" for none.
     */
    static String noteShort(String note) {
        if (note == null || note.trim().isEmpty()) {
            return "";
        }
        StringBuilder b = new StringBuilder();
        for (String line : note.split("\n")) {
            String t = line.trim();
            int br = t.indexOf(" (this is");
            if (br > 0) {
                t = t.substring(0, br);
            }
            int dot = t.indexOf(". ");
            if (dot > 0) {
                t = t.substring(0, dot);
            }
            t = end(t);
            if (t.length() > 1) {
                b.append(b.length() == 0 ? "" : " ").append(t);
            }
        }
        return b.toString();
    }

    private static String join(String a, String b) {
        return a.isEmpty() ? b : b.isEmpty() ? a : a + "\n" + b;
    }

    // -- the dialog's lines

    private static String line27(Facts f) {
        if (!f.hostedPanel) {
            return "iOS 27: not in this build.";
        }
        if (!f.hostedRan) {
            return "iOS 27: its test did not finish.";
        }
        return "iOS 27: " + end(String.join(" ", f.hostedReasons).trim().isEmpty() ? "does not fit this phone"
                : String.join(" ", f.hostedReasons).replace('\n', ' '));
    }

    /** @s with a full stop at its end, unless it has one. */
    private static String end(String s) {
        String t = s.trim();
        return t.endsWith(".") || t.endsWith("!") || t.endsWith("?") ? t : t + ".";
    }
}
