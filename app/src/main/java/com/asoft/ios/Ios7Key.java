package com.asoft.ios;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;

/**
 * The key of iOS 7.1.2's disk image, the one place that knows where it comes from. The app holds none: the user types it when Set up
 * starts, or puts a text file (ios7-key.txt) with it in files/hosted7/import. It is kept in setup/dmg.key only until the disk image is
 * open (a stopped setup goes on with it), then both files are deleted. Its value is in no log and no message. No Android classes
 * (HostedIos7SetupTest).
 */
final class Ios7Key {
    private Ios7Key() {}

    /** The file the user may put in import/. */
    static final String IMPORT_NAME = "ios7-key.txt";
    /** The words of a setup that has no key yet, and of a key that does not open the image; both are answers (HostedSetupWords.isOwn). */
    static final String MISSING = "The key of iOS 7.1.2's disk image is missing: the app has none. Tap Set up and fill it in, or put "
            + IMPORT_NAME + " in files/hosted7/import. Nothing was changed.";
    static final String WRONG = "That is not the key of iOS 7.1.2's disk image. Check it, then tap Set up and fill it in again. "
            + "What was downloaded is kept.";
    static final String FORM = "The key is 72 characters, 0 to 9 and A to F.";
    /** The wiki's page of keys for this build, for the user's browser. The app itself never reads it: the user copies the key. */
    static final String PAGE = "https://theapplewiki.com/wiki/Keys:Sochi_11D257_(iPhone6,1)";

    /** @entered without its blanks and the "Key:" the wiki's line starts with, in lower case; null when that is not 72 hex digits. */
    static String clean(String entered) {
        String s = entered == null ? "" : entered.replaceAll("[\\s\\uFEFF]", "").toLowerCase(Locale.ROOT).replaceFirst("^key:", "");
        return s.matches("[0-9a-f]{72}") ? s : null;
    }

    static File stored(File root) {
        return new File(root, "setup/dmg.key");
    }

    static File imported(File root) {
        return new File(HostedKernelImport.importDir(root), IMPORT_NAME);
    }

    /** The key in @f, or null (no file, or not a key). */
    private static String read(File f) {
        try {
            return f.isFile() && f.length() <= 4096 ? clean(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)) : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** A key is there to go on with. */
    static boolean there(File root) {
        return read(stored(root)) != null || read(imported(root)) != null;
    }

    /** Keeps the key the user entered. */
    static void store(File root, String entered) throws IOException {
        String key = clean(entered);
        if (key == null) {
            throw new IOException(FORM);
        }
        File f = stored(root);
        f.getParentFile().mkdirs();
        f.delete();
        if (!f.createNewFile()) {
            throw new IOException("cannot make " + f.getName());
        }
        // (the folder is the app's own already; this keeps the file the owner's whatever the umask was)
        f.setReadable(false, false);
        f.setReadable(true, true);
        try (OutputStream o = new FileOutputStream(f)) {
            o.write(key.getBytes(StandardCharsets.US_ASCII));
        }
    }

    /**
     * The key file for the tool (asoft-setup ios7-root --key-file): what was typed, else import/'s file, which is taken over and deleted.
     * IOException (MISSING) when there is neither.
     */
    static File forTool(File root) throws IOException {
        if (read(stored(root)) == null) {
            String key = read(imported(root));
            if (key == null) {
                throw new IOException(MISSING);
            }
            store(root, key);
        }
        imported(root).delete();
        return stored(root);
    }

    /** Deletes both: after use, and when the key turned out wrong. */
    static void forget(File root) {
        stored(root).delete();
        imported(root).delete();
    }
}
