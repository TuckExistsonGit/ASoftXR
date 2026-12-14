package com.asoft.ios;

import java.util.Locale;

/** The words of the notice about an older version's QEMU systems still on the phone, and of the question before they are deleted. */
final class OldQemuText {
    private OldQemuText() {}

    /** "23.4 GB", "850 MB". */
    static String size(long bytes) {
        return bytes >= 1_000_000_000L ? String.format(Locale.ROOT, "%.1f GB", bytes / 1e9)
                : String.format(Locale.ROOT, "%.0f MB", Math.max(1, bytes / 1e6));
    }

    /** The home's quiet line for @f: what was found, how much it takes, what to do. */
    static String notice(OldQemuInstall.Found f) {
        return f.system.label + " from an older version is still on this phone (" + size(f.bytes) + "). This version cannot open it. "
                + "Delete it to free the space" + (f.system == OldQemuInstall.System.IOS26 ? "; iOS 27 replaces it." : ".");
    }

    static String confirmTitle(OldQemuInstall.Found f) {
        return "Delete " + f.system.label + " from this phone?";
    }

    /** The question's sentence: what is lost, that it cannot be undone, and what comes instead. */
    static String confirmMessage(OldQemuInstall.Found f, String appName) {
        String s = "Everything inside " + f.system.label + " (photos, files, apps, settings) is deleted for good. "
                + appName + " cannot open it any more, so it cannot be brought back. " + size(f.bytes) + " are freed.";
        if (f.system == OldQemuInstall.System.IOS26) {
            return s + " iOS 27 replaces it.";
        }
        return s + " The new " + f.system.label + " is installed fresh from Apple on this phone; nothing is carried over.";
    }

    static String done(OldQemuInstall.Found f, long freed) {
        return f.system.label + " deleted. " + size(freed) + " freed.";
    }

    static String failed(OldQemuInstall.Found f, OldQemuInstall.Result r) {
        return f.system.label + " could not be deleted completely:\n" + r.reason();
    }
}
