package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** A kit published as .tar.gz unpacks to the same files as the plain tar. */
public class TarIoGzipTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void aGzippedTarGivesTheSameFiles() throws Exception {
        byte[] big = new byte[3 * 1024 * 1024 + 17];
        for (int i = 0; i < big.length; i++) {
            big[i] = (byte) (i * 31 >> 3);
        }
        Map<String, Object> files = new LinkedHashMap<>();
        File src = tmp.newFile("xnu");
        Files.write(src.toPath(), big);
        files.put("kernel/xnu.macho", src);
        files.put("oneios/kernel/prelink/pairs.json", "{}\n");
        File tar = tmp.newFile("kit.tar");
        long n = TarIo.write(tar, files);
        File gz = tmp.newFile("kit.tar.gz");
        try (OutputStream o = new GZIPOutputStream(new FileOutputStream(gz))) {
            Files.copy(tar.toPath(), o);
        }
        assertFalse(TarIo.gzip(tar));
        assertTrue(TarIo.gzip(gz));
        assertTrue(gz.length() < n);
        File plain = tmp.newFolder("plain"), packed = tmp.newFolder("packed");
        List<String> a = TarIo.read(tar, tar.length(), plain);
        List<String> b = TarIo.read(gz, gz.length(), packed);
        assertEquals(a, b);
        assertEquals(2, b.size());
        for (String name : a) {
            assertArrayEquals(name, Files.readAllBytes(new File(plain, name).toPath()), Files.readAllBytes(new File(packed, name).toPath()));
        }
    }

    @Test(expected = java.io.IOException.class)
    public void aGzippedTarCutShortIsRefused() throws Exception {
        Map<String, Object> files = new LinkedHashMap<>();
        File src = tmp.newFile("b");
        Files.write(src.toPath(), new byte[200000]);
        files.put("a/b", src);
        File tar = tmp.newFile("k.tar");
        TarIo.write(tar, files);
        File gz = tmp.newFile("k.tar.gz");
        try (OutputStream o = new GZIPOutputStream(new FileOutputStream(gz))) {
            Files.copy(tar.toPath(), o);
        }
        byte[] all = Files.readAllBytes(gz.toPath());
        File cut = tmp.newFile("cut.tar.gz");
        Files.write(cut.toPath(), java.util.Arrays.copyOf(all, all.length / 2));
        TarIo.read(cut, cut.length(), tmp.newFolder("out"));
    }
}
