package com.asoft.ios;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Stream helpers that exist on every Android the app installs on (minSdk 29). */
final class Io {
    private Io() {
    }

    /**
     * All of a stream. InputStream.readAllBytes() is Android 13's (API 33): on Android 10 to 12 it is a
     * NoSuchMethodError, which closed the app at its first screen (0.1.3 and before).
     */
    /**
     * A sparse raw file of @bytes (a scratch disk for the helper VM): created empty and set to its length, so it takes room only as it
     * is written. A file left from an earlier try is made again from nothing. (This is what `qemu-img create -f qcow2` was used for.)
     */
    static void sparseFile(java.io.File f, long bytes) throws IOException {
        if (f.exists() && !f.delete()) {
            throw new IOException("could not remove the old scratch disk " + f);
        }
        try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "rw")) {
            r.setLength(bytes);
        }
    }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (int n; (n = in.read(b)) > 0; ) {
            out.write(b, 0, n);
        }
        return out.toByteArray();
    }
}
