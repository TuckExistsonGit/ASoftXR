package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;

import org.junit.Test;

public class IoSparseFileTest {
    @Test
    public void makesAFileOfTheLength() throws IOException {
        File f = File.createTempFile("scratch", ".img");
        try {
            Io.sparseFile(f, 2L << 30);
            assertEquals(2L << 30, f.length());
        } finally {
            f.delete();
        }
    }

    @Test
    public void anOldFileIsStartedAgainFromNothing() throws IOException {
        File f = File.createTempFile("scratch", ".img");
        try {
            try (FileOutputStream o = new FileOutputStream(f)) {
                o.write(new byte[4096]);
                o.write(1);
            }
            Io.sparseFile(f, 8192);
            assertEquals(8192, f.length());
            byte[] all = Files.readAllBytes(f.toPath());
            for (byte b : all) {
                assertEquals(0, b);
            }
        } finally {
            f.delete();
        }
    }

    @Test
    public void aMissingFolderIsAnIOException() {
        File f = new File(System.getProperty("java.io.tmpdir"), "no-such-folder-asoft/x.img");
        try {
            Io.sparseFile(f, 10);
            assertTrue(false);
        } catch (IOException expected) {
            // fine
        }
    }
}
