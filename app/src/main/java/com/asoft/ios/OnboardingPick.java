package com.asoft.ios;

import java.util.ArrayList;
import java.util.List;

/**
 * Which one system the first-run screen recommends, and in which words. Pure: no Android in here, so a JVM test runs
 * it (OnboardingPickTest); OnboardingProbe reads the phone into {@link Facts}, this class only decides.
 * <p>
 * The app runs one kind of system, on the phone's own chip (the hosted engine), so the answer is iOS 27 or nothing:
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
        /** The line under the main button ("from Apple, about an hour"), "" for none. */
        String hint = "";
    }

    /** One system on the answer page: its name, a yes or a no in a few words, and the longer reason a tap opens. */
    static final class Row {
        final String name, value, detail, guest;
        final boolean yes;

        /** @guest TestedPhones.IOS27 when the screen can start its setup, else "". */
        Row(String name, boolean yes, String value, String detail, String guest) {
            this.name = name;
            this.yes = yes;
            this.value = value;
            this.detail = detail;
            this.guest = guest;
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
        return p;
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
        if (ok27) {
            out.add(new Row("iOS 27", true, "yes", "Not emulated: it runs on the phone's own chip."
                    + (f.hostedNote == null || f.hostedNote.isEmpty() ? "" : " " + f.hostedNote), TestedPhones.IOS27));
        } else if (rooted) {
            out.add(new Row("iOS 27", true, "yes, with root", "Root was seen on this phone. The first Start asks for it; without root iOS 27 does not start here. "
                    + line27(f).replaceFirst("^iOS 27:", "Without root:"), TestedPhones.IOS27));
        } else {
            String why = !f.hostedPanel ? "not in this build" : !f.hostedRan ? "its test did not finish"
                    : String.join(" ", f.hostedReasons).trim().isEmpty() ? "not on this phone" : lower(shortReason(String.join(" ", f.hostedReasons)));
            out.add(new Row("iOS 27", false, why, line27(f), ""));
        }
        return out;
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
