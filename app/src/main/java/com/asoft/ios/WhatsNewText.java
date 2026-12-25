package com.asoft.ios;

import java.util.ArrayList;
import java.util.List;

/**
 * The words of the "what's new" screen (WhatsNewView), in one place so that a release changes them here and nowhere else
 * (WhatsNewTextTest pins them). The steps are few: the name, then what falls from the tree when it is shaken once and once
 * more, then this phone: a line per thing an update left for the user to know or do, and nothing that is not true of this phone.
 * What a system is stands under its own apple, for whoever opens it.
 */
final class WhatsNewText {
    private WhatsNewText() {}

    /** The version the screen is about, as it is written. */
    static final String VERSION = "0.2.0";

    /**
     * The setup of every system runs without the emulator and the app no longer carries one. False while a build still has
     * the helper VM: the sentence about it is then left out.
     */
    static final boolean EMULATOR_OUT = true;

    static final String SKIP = "Skip", NEXT = "Next", DONE = "Done";

    /** The menu's row, and the screen's name for a screen reader. */
    static final String TITLE = "What's new";

    /** One step: what the picture does, its heading, its sentence. */
    static final class Page {
        /** HELLO the tree outgrows its jar, DUO the folding iPhone, FRUIT the new systems fall, EXPERIMENTS the golden ones do. */
        enum Art { HELLO, DUO, FRUIT, EXPERIMENTS, PHONE }

        final Art art;
        final String heading, line;

        Page(Art art, String heading, String line) {
            this.art = art;
            this.heading = heading;
            this.line = line;
        }
    }

    /** One line of the last page: the system it is about (null: none), whether that is an older version's (drawn faint), and the sentence. */
    static final class Note {
        final HomeSystem.Device device;
        final boolean old;
        final String line;

        Note(HomeSystem.Device device, boolean old, String line) {
            this.device = device;
            this.old = old;
            this.line = line;
        }
    }

    /** What the screen needs to know about the build and the phone. */
    static final class Facts {
        /** The build shows macOS on the home screen; it shows watchOS and iOS 16 run the way iOS 27 does. */
        boolean mac, family;
        /** The phone folds like a book and the iPhone Duo can run on it (PhoneFold, the engine's check). */
        boolean duo;
        /** iOS 27 is set up on this phone; its set needs this version's update before it starts. */
        boolean ios27, ios27Update;
        /** An older version's QEMU systems still on the phone (OldQemuInstall.findAll); never null. */
        List<OldQemuInstall.Found> old = new ArrayList<>();
        /** The systems this build can set up here and that are not on the phone yet: their apples offer it. */
        final java.util.Set<HostedSystem> offer = new java.util.HashSet<>();
    }

    static String helloHeading(String name) {
        return name + " " + VERSION;
    }

    static final String HELLO_LINE = "A new name, a new look, and more than one system.";

    static final String SHAKE_LINE = "Shake the phone and see what falls.", SHAKE = "Shake the tree", SHAKE_AGAIN = "Shake it again";

    static final String BACK = "Back to the tree";

    /** Under an opened apple: what the system is. */
    static String about(HostedSystem s) {
        if (s.mac()) {
            return "A Mac desktop on this phone, beside iOS 27.";
        } else if (s.watch()) {
            return "An Apple Watch on this phone. It now runs like iOS 27, on the phone's own chip.";
        } else if (s.ios16()) {
            return ios16Line(EMULATOR_OUT);
        } else if (s.ios7()) {
            return "The iPhone 5s, with its Home button.";
        } else if (s.duo()) {
            return "Two screens, and a fold you move by hand.";
        } else if (s.vision()) {
            return "Turn the phone to look around.";
        }
        return "It was here before, and it stays.";
    }

    static String ios16Line(boolean emulatorOut) {
        return "Now on the phone's own chip too." + (emulatorOut ? " The emulator is out of the app, so the app is much smaller." : "");
    }

    static String setUp(HostedSystem s) {
        return "Set up " + s.name;
    }

    private static final String[] COUNTS = {"No", "One", "Two", "Three", "Four"};

    /** The new systems that hang in sight, by their place on the tree (OrchardStage.SYSTEMS). */
    static int[] fruit(Facts f) {
        return f.mac && f.family ? new int[] {1, 2, 3} : f.mac ? new int[] {1} : f.family ? new int[] {2, 3} : new int[0];
    }

    /** The golden ones in the leaves. */
    static int[] golden(boolean duoShown) {
        return duoShown ? new int[] {4, 6} : new int[] {4, 5, 6};
    }

    static String fruitHeading(int n) {
        return COUNTS[n] + (n == 1 ? " new system" : " new systems");
    }

    static final String FRUIT_LINE = "Tap an apple to open it.", MORE_LINE = "Tap an apple to open it. Something is still up there.";

    /** For a phone that folds, here and in the first run: the word over the heading, the heading, and what to expect. */
    static final String EXPERIMENT = "Experiment", DUO_HEADING = "This phone folds. So does iPhone Duo.", DUO_GET = "Set up iPhone Duo";
    private static final String DUO_LINE = "It follows your phone's hinge. Not tried on a folding phone yet";

    /** @ios27: iOS 27 runs on this phone too, and is the one to pick for speed. */
    static String duoLine(boolean ios27) {
        return DUO_LINE + (ios27 ? "; for speed, pick iOS 27." : ".");
    }

    /** Without the Duo where it had a page of its own. */
    static String experimentsHeading(boolean duoShown) {
        return duoShown ? "Two more experiments" : "Three experiments";
    }

    static final String EXPERIMENTS_LINE = "The golden ones. Tried on one phone so far.";

    static final String PHONE_HEADING = "On this phone";

    /** The pages, in order, for @f; the first and the last are always there. */
    static List<Page> pages(Facts f, String name) {
        List<Page> p = new ArrayList<>();
        p.add(new Page(Page.Art.HELLO, helloHeading(name), HELLO_LINE));
        if (f.duo) {
            p.add(new Page(Page.Art.DUO, DUO_HEADING, duoLine(true)));
        }
        int n = fruit(f).length;
        if (n > 0) {
            p.add(new Page(Page.Art.FRUIT, fruitHeading(n), f.family ? MORE_LINE : FRUIT_LINE));
        }
        if (f.family) {
            p.add(new Page(Page.Art.EXPERIMENTS, experimentsHeading(f.duo), EXPERIMENTS_LINE));
        }
        p.add(new Page(Page.Art.PHONE, PHONE_HEADING, ""));
        return p;
    }

    static final String IOS27_STAYS = "iOS 27 and everything in it stays as it is.";
    static final String IOS27_UPDATE = "iOS 27 and everything in it stays. Its page asks for a short update before the next start.";
    static final String NOTHING_TO_DO = "Nothing to do. Pick a system on the home screen and set it up.";

    /** iOS 26 is not coming back: iOS 27 took its place. The home screen's own notice does the deleting. */
    static String retired(OldQemuInstall.Found f) {
        return "iOS 26 is retired; iOS 27 replaces it. The home screen offers to delete it (" + OldQemuText.size(f.bytes) + ").";
    }

    /** An old QEMU watchOS or iOS 16: this version cannot open it, the new one is a fresh setup. */
    static String again(OldQemuInstall.Found f) {
        return "The old " + f.system.label + " (" + OldQemuText.size(f.bytes) + ") cannot be opened by this version. "
                + "Set it up again from its page; the home screen offers to delete the old one.";
    }

    private static HomeSystem.Device device(OldQemuInstall.System s) {
        return s == OldQemuInstall.System.WATCHOS ? HomeSystem.Device.WATCH
                : s == OldQemuInstall.System.IOS16 ? HomeSystem.Device.IPHONE_NOTCH : HomeSystem.Device.IPHONE;
    }

    /** The last page's lines for this phone: iOS 27 first, then what an older version left; one line when there is nothing. */
    static List<Note> notes(Facts f) {
        List<Note> n = new ArrayList<>();
        if (f.ios27) {
            n.add(new Note(HomeSystem.Device.IPHONE, false, f.ios27Update ? IOS27_UPDATE : IOS27_STAYS));
        }
        for (OldQemuInstall.Found o : f.old) {
            boolean ios26 = o.system == OldQemuInstall.System.IOS26;
            // an old watchOS or iOS 16 is only "set it up again" where this build has the new one
            n.add(new Note(device(o.system), true, ios26 || !f.family ? (ios26 ? retired(o) : OldQemuText.notice(o)) : again(o)));
        }
        if (n.isEmpty()) {
            n.add(new Note(null, false, NOTHING_TO_DO));
        }
        return n;
    }
}
