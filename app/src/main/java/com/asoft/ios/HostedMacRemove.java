package com.asoft.ios;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;

/**
 * "Remove macOS from this phone": the image set and the Mac's data in one go, from the macOS card's menu. The words and the
 * deleting are here, free of Android, so that a JVM test can check them (HostedMacRemoveTest); the question and the job are
 * HostedMacPanel's.
 */
final class HostedMacRemove {
    private HostedMacRemove() {
    }

    static final String MENU_ITEM = "Remove macOS from this phone…";
    static final String TITLE = "Remove macOS from this phone?";
    static final String YES = "Remove all";
    static final String KEEP = "Keep";

    /** The question: @size is what goes (null = not known), @dataBytes what the Mac's data takes (0 or less: none), @extra a paragraph after it (or ""). */
    static String text(String size, long dataBytes, String extra) {
        String what = size == null ? "" : " (" + size + ")";
        String t = dataBytes > 0
                ? "Everything of macOS on this phone goes" + what + ": the image set, and the Mac itself with its account, files and "
                        + "settings (" + HostedData.size(dataBytes) + " of data). This cannot be undone. Set up makes a new Mac from "
                        + "Apple's servers (about 14 GB to download)."
                : "Everything of macOS on this phone goes" + what + ": the image set and what a setup left. There is no Mac data on "
                        + "it. Set up makes the set again from Apple's servers (about 14 GB to download).";
        return extra == null || extra.isEmpty() ? t : t + "\n\n" + extra;
    }

    /** What the toast says when the job is done: @freed bytes (-1 = not known), @left entries that could not be deleted. */
    static String done(long freed, int left) {
        if (left > 0) {
            return "Not everything could be removed: " + left + (left == 1 ? " file is" : " files are") + " still in macOS's folder.";
        }
        return "macOS was removed from this phone" + (freed >= 0 ? " (" + HostedData.size(freed) + " freed)" : "") + ".";
    }

    /**
     * Deletes @f and everything under it without following symbolic links (a link goes itself, never what it points to).
     * Returns how many entries are still there afterwards: 0 when @f is gone or was never there.
     */
    static int deleteAll(File f) {
        if (!Files.exists(f.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            return 0;
        }
        if (Files.isDirectory(f.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            File[] kids = f.listFiles();
            if (kids != null) {
                for (File k : kids) {
                    deleteAll(k);
                }
            }
        }
        try {
            Files.deleteIfExists(f.toPath());
        } catch (IOException | RuntimeException e) {
            // counted below
        }
        return count(f);
    }

    /** The entries of @f still there (itself included), links not followed. */
    private static int count(File f) {
        if (!Files.exists(f.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            return 0;
        }
        int n = 1;
        if (Files.isDirectory(f.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            File[] kids = f.listFiles();
            if (kids != null) {
                for (File k : kids) {
                    n += count(k);
                }
            }
        }
        return n;
    }
}
