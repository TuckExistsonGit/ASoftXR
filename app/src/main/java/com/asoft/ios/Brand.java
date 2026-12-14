package com.asoft.ios;

/**
 * The product's shown name and its sentences, in one place: the name may change (DESIGN.md of the rebrand), so no text that names
 * the product spells it out itself. The launcher label is res/values/strings.xml's app_name (BrandTest keeps the two equal).
 * Not here, on purpose: the package com.asoft.ios, the engine's asoft- / ASOFT_ names, .asoft files, User-Agent strings and
 * every text another piece of code compares or parses (TEXT-AUDIT.md).
 */
final class Brand {
    private Brand() {}

    /** The shown name. Never contains "iOS". */
    static final String NAME = "ASoftware";

    /**
     * Whether the home screen's front pair is iOS 27 and macOS (the second system is drawn, tabbed and brought forward).
     * On: macOS is a real HomeSystem (MacHomeSystem); it is listed once it is on the phone or this build carries its setup, else the
     * home shows iOS 27 alone, centred.
     */
    static final boolean MACOS_ON_HOME = true;

    /** The short sentence of a first screen or a headline, for the systems this build shows. */
    static String tagline() {
        return tagline(MACOS_ON_HOME);
    }

    static String tagline(boolean withMac) {
        return withMac ? "iOS and macOS on your Android phone" : "iOS on your Android phone";
    }

    /** The second line, where there is room. */
    static final String SECOND_LINE = "Apple's open-source kernel, on this phone's own chip";

    /** The one sentence, for the systems this build shows (about pages, store text). It comes first wherever both are said. */
    static String sentence() {
        return sentence(MACOS_ON_HOME);
    }

    static String sentence(boolean withMac) {
        return NAME + " is an Android app that runs " + (withMac ? "iOS 27 and macOS" : "iOS 27") + " on the phone itself.";
    }

    /** The sentence after it: how. */
    static final String HOW = "Apple's open-source kernel (XNU), patched to run as a program on Android. App code runs directly on the phone's CPU, so iOS"
            + " behaves like iOS, from the lock screen to the side button.";

    /** "Name: what", the shape of a notification title or a share subject. */
    static String titled(String what) {
        return NAME + ": " + what;
    }
}
