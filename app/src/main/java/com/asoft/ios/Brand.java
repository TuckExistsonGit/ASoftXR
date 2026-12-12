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
     * Off while this build has no macOS guest: the home then shows iOS 27 alone, centred.
     */
    static final boolean MACOS_ON_HOME = false;

    /** The short sentence of a first screen or a headline, for the systems this build shows. */
    static String tagline() {
        return tagline(MACOS_ON_HOME);
    }

    static String tagline(boolean withMac) {
        return withMac ? "iOS and macOS on your Android phone" : "iOS on your Android phone";
    }

    /** The second line, where there is room. */
    static final String SECOND_LINE = "Apple's real kernel, on this phone's own chip";

    /** The one sentence (about pages, store text). */
    static final String SENTENCE = "iOS and macOS on your Android phone: Apple's real kernel runs on the phone's own CPU, so iOS behaves like iOS,"
            + " from the lock screen to the side button.";

    /** "Name: what", the shape of a notification title or a share subject. */
    static String titled(String what) {
        return NAME + ": " + what;
    }
}
