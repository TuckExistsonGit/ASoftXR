package com.asoft.ios;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What an older version of this app (0.1.x) left on the phone when it ran iOS 16, iOS 26 and watchOS in QEMU: this version
 * cannot open any of it, so the home offers to delete it (MainActivity: a quiet line, then a question). The files are found
 * by the names the old code gave them, read from the old Installer.removal, Guest.diskNames/ownFiles and PhoneSetup26.own
 * (0.1.9.3), and nothing else is ever looked at or deleted:
 * <pre>
 *   iOS 16    files/ios16/  files/ios16.part  files/import.part  files/setup/ios16/  files/ios16-user.*
 *   iOS 26    files/ios26/  files/ios26-user.*  files/ios26-2x-user.*  files/dtree-root26v-smp4-19m2*
 *             files/helper-jobs/ios26-screen/  files/setup/a26/{iphone,os,root*}  files/setup/a26/{phone/logs,install/helper}/ios26-*
 *   watchOS   files/watchos/  files/watch-user.*  files/dtree-w-3g-19m2*
 *             files/setup/a26/watchos  files/setup/a26/{phone/logs,install/helper}/watch-*
 *   shared    files/setup/a26/ (what iOS 26 and watchOS share: cloudOS, firmware, the GPU driver) goes with the second of the two
 * </pre>
 * Never touched: files/helper (the helper VM of the iOS 27 and macOS setups), files/lib, files/run (the app's logs), the
 * hosted systems' folders, the app's preferences, and the import folder in the app's external files.
 * <p>
 * The pure part: it takes the app's files folder, so a JVM test runs it on a temporary one.
 */
final class OldQemuInstall {
    private OldQemuInstall() {}

    /** Systems an old version could have left, in the order the home names them. */
    enum System {
        IOS26("iOS 26"), WATCHOS("watchOS"), IOS16("iOS 16");

        final String label;

        System(String label) {
            this.label = label;
        }
    }

    /** Under 1 MiB is not "installed": a mark or an empty folder is not worth a notice. */
    static final long MIN_BYTES = 1L << 20;

    /** One thing the old code wrote: a folder or file under files/ (whole), or the files of files/ whose names start with @prefix. */
    private static final class Entry {
        final String dir, name;
        final boolean prefix;

        Entry(String dir, String name, boolean prefix) {
            this.dir = dir;
            this.name = name;
            this.prefix = prefix;
        }
    }

    private static Entry whole(String dir, String name) {
        return new Entry(dir, name, false);
    }

    private static Entry starting(String dir, String prefix) {
        return new Entry(dir, prefix, true);
    }

    /** The old code's shared work folder (PhoneSetup26.work). */
    static final String SHARED = "setup/a26";

    private static List<Entry> entries(System s) {
        List<Entry> l = new ArrayList<>();
        switch (s) {
            case IOS16:
                l.add(whole("", "ios16"));
                l.add(whole("", "ios16.part"));
                l.add(whole("", "import.part"));
                l.add(whole("setup", "ios16"));
                l.add(starting("", "ios16-user."));
                break;
            case IOS26:
                l.add(whole("", "ios26"));
                l.add(starting("", "ios26-user."));
                l.add(starting("", "ios26-2x-user."));
                l.add(starting("", "dtree-root26v-smp4-19m2"));
                l.add(whole("helper-jobs", "ios26-screen"));
                l.add(whole(SHARED, "iphone"));
                l.add(whole(SHARED, "os"));
                l.add(starting(SHARED, "root"));
                l.add(starting(SHARED + "/phone/logs", "ios26-"));
                l.add(starting(SHARED + "/install/helper", "ios26-"));
                break;
            default:
                l.add(whole("", "watchos"));
                l.add(starting("", "watch-user."));
                l.add(starting("", "dtree-w-3g-19m2"));
                l.add(whole(SHARED, "watchos"));
                l.add(starting(SHARED + "/phone/logs", "watch-"));
                l.add(starting(SHARED + "/install/helper", "watch-"));
                break;
        }
        return l;
    }

    /** What was found of one system. */
    static final class Found {
        final System system;
        /** Exactly what a delete would remove, in the order it removes it. */
        final List<File> paths;
        /** What they hold on disk (blocks, not the length of sparse files). */
        final long bytes;

        Found(System system, List<File> paths, long bytes) {
            this.system = system;
            this.paths = paths;
            this.bytes = bytes;
        }
    }

    /** The entries of @s that are there now, no symlink followed. */
    private static List<File> present(File files, System s) {
        List<File> out = new ArrayList<>();
        for (Entry e : entries(s)) {
            File dir = e.dir.isEmpty() ? files : new File(files, e.dir);
            if (!e.prefix) {
                File f = new File(dir, e.name);
                if (exists(f)) {
                    out.add(f);
                }
                continue;
            }
            String[] names = dir.list();
            if (names == null) {
                continue;
            }
            Arrays.sort(names);
            for (String n : names) {
                // "root" is the old setup's disks at the top of its work folder (root26r.qcow2, root.qcow2, ...); every other prefix is a full stem
                if (n.startsWith(e.name)) {
                    out.add(new File(dir, n));
                }
            }
        }
        return out;
    }

    private static boolean exists(File f) {
        return f.exists() || Files.isSymbolicLink(f.toPath());
    }

    /** The other of iOS 26 and the watch has files here: the shared work folder stays for it. */
    private static boolean otherStays(File files, System s) {
        if (s == System.IOS16) {
            return false;
        }
        return !present(files, s == System.IOS26 ? System.WATCHOS : System.IOS26).isEmpty()
                && size(present(files, s == System.IOS26 ? System.WATCHOS : System.IOS26)) >= MIN_BYTES;
    }

    /**
     * What a delete of @s would remove, in order: its entries, and the shared work folder when the other of iOS 26 and the
     * watch is not on the phone (its own entries of that folder are the ones that were listed above, so nothing is listed twice).
     */
    static List<File> pathsOf(File files, System s) {
        List<File> out = present(files, s);
        if (s != System.IOS16 && !otherStays(files, s)) {
            File shared = new File(files, SHARED);
            if (exists(shared)) {
                // the whole folder replaces its parts
                List<File> keep = new ArrayList<>();
                for (File f : out) {
                    if (!inside(shared, f)) {
                        keep.add(f);
                    }
                }
                keep.add(shared);
                out = keep;
            }
        }
        return out;
    }

    private static boolean inside(File parent, File f) {
        String p = parent.getPath() + File.separator;
        return f.getPath().startsWith(p);
    }

    /** @s as it is on the phone, null when it is not there (or holds less than MIN_BYTES). Reads the disk: not on the UI thread. */
    static Found find(File files, System s) {
        List<File> paths = pathsOf(files, s);
        if (paths.isEmpty()) {
            return null;
        }
        long bytes = size(paths);
        return bytes < MIN_BYTES ? null : new Found(s, paths, bytes);
    }

    /** Every system found, in the order of System. */
    static List<Found> findAll(File files) {
        List<Found> out = new ArrayList<>();
        for (System s : System.values()) {
            Found f = find(files, s);
            if (f != null) {
                out.add(f);
            }
        }
        return out;
    }

    // -- size on disk

    /** What the size needs of one file: a key that is the same for hard links of one file, their count, the bytes it holds, folder or not. */
    static final class Stat {
        final String key;
        final long links, bytes;
        final boolean dir;

        Stat(String key, long links, long bytes, boolean dir) {
            this.key = key;
            this.links = links;
            this.bytes = bytes;
            this.dir = dir;
        }
    }

    /** Reads one file without following a link; null when it is not there. */
    interface Sizer {
        Stat stat(File f);
    }

    /** The phone's: the blocks a file holds (a sparse file counts what it holds, as du does), its inode and link count. */
    private static final Sizer DEFAULT = f -> {
        try {
            android.system.StructStat st = android.system.Os.lstat(f.getPath());
            return new Stat(st.st_dev + ":" + st.st_ino, st.st_nlink, st.st_blocks * 512L, android.system.OsConstants.S_ISDIR(st.st_mode));
        } catch (android.system.ErrnoException e) {
            return null;
        } catch (Throwable t) {
            return plain(f);            // no android.system here (a JVM test)
        }
    };

    /** The stand-in where android.system is not there: the length, one link, no sharing. */
    static Stat plain(File f) {
        if (!exists(f)) {
            return null;
        }
        boolean dir = f.isDirectory() && !Files.isSymbolicLink(f.toPath());
        return new Stat(f.getAbsolutePath(), 1, dir ? 0 : f.length(), dir);
    }
    static long size(List<File> files) {
        return size(files, DEFAULT);
    }

    /**
     * The bytes deleting @files (folders whole) gives back: the blocks each file holds (a sparse file counts what it holds, as du
     * does), and a file with several hard links only when every link is among @files (the old phone setup linked iOS 26's kernel,
     * firmware and ramdisk to its work folder's copies: the two are in the same list). Symlinks are not followed.
     */
    static long size(List<File> files, Sizer sizer) {
        Map<String, long[]> inodes = new HashMap<>();           // dev:ino -> {links among them, links, bytes}
        Set<String> seen = new HashSet<>();
        long dirs = 0;
        java.util.ArrayDeque<File> todo = new java.util.ArrayDeque<>(files);
        while (!todo.isEmpty()) {
            File f = todo.pop();
            if (!seen.add(f.getAbsolutePath())) {
                continue;
            }
            Stat st = sizer.stat(f);
            if (st == null) {
                continue;
            }
            if (st.dir) {
                dirs += st.bytes;
                String[] kids = f.list();
                for (String k : kids == null ? new String[0] : kids) {
                    todo.push(new File(f, k));
                }
                continue;
            }
            long[] v = inodes.computeIfAbsent(st.key, k -> new long[] {0, st.links, st.bytes});
            v[0]++;
        }
        long sum = dirs;
        for (long[] v : inodes.values()) {
            if (v[0] >= v[1]) {
                sum += v[2];
            }
        }
        return sum;
    }

    // -- delete

    /** How a delete ended: what it gave back, and what it could not remove (each with its reason). */
    static final class Result {
        final long freedBytes;
        final List<String> failures;

        Result(long freedBytes, List<String> failures) {
            this.freedBytes = freedBytes;
            this.failures = failures;
        }

        boolean ok() {
            return failures.isEmpty();
        }

        /** The reasons in one text for the screen: the first few, then a count. */
        String reason() {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < failures.size() && i < 3; i++) {
                b.append(i > 0 ? "\n" : "").append(failures.get(i));
            }
            if (failures.size() > 3) {
                b.append("\n and ").append(failures.size() - 3).append(" more");
            }
            return b.toString();
        }
    }

    /**
     * Deletes what @s holds under @files: the paths pathsOf lists and nothing else. A path outside @files (a link out of it, a
     * name with ..) is refused, a symlink is removed as a link and never followed, and the folders the old setup made under
     * files/ (setup, helper-jobs) go only when empty. Does not stop at a failure: the rest is deleted, and the failures
     * are in the result. Not on the UI thread.
     */
    static Result delete(File files, System s) {
        long before = size(pathsOf(files, s));
        List<String> failures = new ArrayList<>();
        File root;
        try {
            root = files.getCanonicalFile();
        } catch (IOException e) {
            failures.add("the app's folder cannot be read: " + e.getMessage());
            return new Result(0, failures);
        }
        for (File f : pathsOf(files, s)) {
            if (!within(root, f)) {
                failures.add(f.getPath() + ": refused, it is not inside the app's own files");
                continue;
            }
            remove(f, root, failures);
        }
        for (String parent : new String[] {SHARED + "/phone/logs", SHARED + "/phone", SHARED + "/install/helper", SHARED + "/install", SHARED,
                "setup", "helper-jobs"}) {
            File p = new File(files, parent);
            try {
                Files.deleteIfExists(p.toPath());
            } catch (DirectoryNotEmptyException e) {
                // others are in it
            } catch (IOException e) {
                // only a convenience
            }
        }
        long left = size(pathsOf(files, s));
        return new Result(Math.max(0, before - left), failures);
    }

    /** @f is under @root once its parent's links are resolved (f itself may be a link: it is then removed as one). */
    static boolean within(File root, File f) {
        try {
            File parent = f.getAbsoluteFile().getParentFile();
            if (parent == null) {
                return false;
            }
            String p = parent.getCanonicalPath();
            String r = root.getPath();
            return (p.equals(r) || p.startsWith(r + File.separator)) && !f.getName().equals("..") && !f.getName().equals(".");
        } catch (IOException e) {
            return false;
        }
    }

    private static void remove(File f, File root, List<String> failures) {
        if (!exists(f)) {
            return;
        }
        if (f.isDirectory() && !Files.isSymbolicLink(f.toPath())) {
            File[] kids = f.listFiles();
            for (File k : kids == null ? new File[0] : kids) {
                remove(k, root, failures);
            }
        }
        try {
            Files.delete(f.toPath());
        } catch (IOException e) {
            failures.add(f.getName() + ": " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }
}

