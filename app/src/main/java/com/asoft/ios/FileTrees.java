package com.asoft.ios;

import java.io.File;
import java.util.List;

/** Folders and files on the app's storage: deleting a tree, and the bytes a delete gives back (the hosted setups and their panels). */
final class FileTrees {
    private FileTrees() {}

    static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File k : kids) {
                deleteTree(k);
            }
        }
        f.delete();
    }

    /** The blocks a (sparse) file holds, as du counts them. */
    static long allocated(File f) {
        try {
            return android.system.Os.stat(f.getPath()).st_blocks * 512L;
        } catch (android.system.ErrnoException e) {
            return 0;
        }
    }

    /**
     * The bytes deleting @files (folders whole) gives back: the blocks each file holds (sparse files count what they
     * hold, as du does), and only for a file whose every hard link is among them.
     */
    static long freedBytes(List<File> files) {
        java.util.Map<String, long[]> inodes = new java.util.HashMap<>();     // dev:ino -> {links among them, links, bytes}
        java.util.Set<String> seen = new java.util.HashSet<>();
        long dirs = 0;
        java.util.ArrayDeque<File> todo = new java.util.ArrayDeque<>(files);
        while (!todo.isEmpty()) {
            File f = todo.pop();
            if (!seen.add(f.getAbsolutePath())) {
                continue;
            }
            android.system.StructStat st;
            try {
                st = android.system.Os.lstat(f.getPath());
            } catch (android.system.ErrnoException e) {
                continue;           // not there
            }
            if (android.system.OsConstants.S_ISDIR(st.st_mode)) {
                dirs += st.st_blocks * 512L;
                String[] kids = f.list();
                for (String k : kids == null ? new String[0] : kids) {
                    todo.push(new File(f, k));
                }
                continue;
            }
            long[] v = inodes.computeIfAbsent(st.st_dev + ":" + st.st_ino, k -> new long[] {0, st.st_nlink, st.st_blocks * 512L});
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
}
