package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** HostedUdif on a small UDIF image made here: stored, zlib, "LZFSE" (a stand-in decoder) and zero chunks, a GPT partition and the APFS one. */
public class HostedUdifTest {
    private File dir;

    @Before
    public void setUp() throws IOException {
        dir = Files.createTempDirectory("udif").toFile();
    }

    @After
    public void tearDown() {
        HostedSetupCore.deleteTree(dir);
        HostedUdif.lzfse = (src, len, dst, dcap) -> Unpack.lzfse(src, 0, len, dst, dcap);
    }

    private static void be32(ByteArrayOutputStream o, long v) {
        for (int i = 3; i >= 0; i--) {
            o.write((int) (v >> (8 * i)) & 0xff);
        }
    }

    private static void be64(ByteArrayOutputStream o, long v) {
        for (int i = 7; i >= 0; i--) {
            o.write((int) (v >> (8 * i)) & 0xff);
        }
    }

    private static byte[] pattern(int n, int seed) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) {
            b[i] = (byte) (i * 31 + seed);
        }
        return b;
    }

    /** One chunk as the table says it. */
    private static final class C {
        final int kind;
        final long sector, sectors, at, len;

        C(int kind, long sector, long sectors, long at, long len) {
            this.kind = kind;
            this.sector = sector;
            this.sectors = sectors;
            this.at = at;
            this.len = len;
        }
    }

    private static byte[] mish(long sectors, long crc, List<C> chunks) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(new byte[] {'m', 'i', 's', 'h'}, 0, 4);
        be32(o, 1);
        be64(o, 0);
        be64(o, sectors);
        be64(o, 0);          // data place (24)
        be32(o, 0);          // buffers
        be32(o, 0);          // descriptors
        for (int i = 0; i < 24; i++) {
            o.write(0);      // reserved, up to 64
        }
        be32(o, 2);          // checksum type (64)
        be32(o, 32);         // bits (68)
        be32(o, crc);        // value (72)
        for (int i = 76; i < 200; i++) {
            o.write(0);
        }
        be32(o, chunks.size() + 1);
        for (C c : chunks) {
            be32(o, c.kind);
            be32(o, 0);
            be64(o, c.sector);
            be64(o, c.sectors);
            be64(o, c.at);
            be64(o, c.len);
        }
        be32(o, 0xffffffffL);
        be32(o, 0);
        be64(o, sectors);
        be64(o, 0);
        be64(o, 0);
        be64(o, 0);
        return o.toByteArray();
    }

    /**
     * An image with a GPT-like partition "Protective" (2 sectors, zeros) and the Apple_APFS one of 16 sectors: sector 0-1 a stored chunk
     * that starts with "NXSB" at byte 32, 2-5 zlib, 6-9 "LZFSE" (the stand-in: the bytes are the data, the decoder copies them), 10-11
     * zeros, 12-13 ignored zeros (type 2), 14-15 stored. Returns the plain bytes of the APFS partition.
     */
    private byte[] make(File out, boolean badCrc) throws IOException {
        byte[] plain = new byte[16 * 512];
        byte[] a = pattern(1024, 1), b = pattern(2048, 2), c = pattern(2048, 3), d = pattern(1024, 4);
        a[32] = 'N';
        a[33] = 'X';
        a[34] = 'S';
        a[35] = 'B';
        System.arraycopy(a, 0, plain, 0, 1024);
        System.arraycopy(b, 0, plain, 1024, 2048);
        System.arraycopy(c, 0, plain, 3072, 2048);
        System.arraycopy(d, 0, plain, 14 * 512, 1024);
        // the table's CRC-32 covers every chunk but the ignored ones (type 2)
        CRC32 crc = new CRC32();
        crc.update(plain, 0, 10 * 512);
        crc.update(new byte[2 * 512]);
        crc.update(plain, 14 * 512, 1024);
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        List<C> chunks = new ArrayList<>();
        chunks.add(new C(1, 0, 2, data.size(), a.length));
        data.write(a);
        Deflater df = new Deflater();
        df.setInput(b);
        df.finish();
        byte[] z = new byte[4096];
        int zn = df.deflate(z);
        df.end();
        chunks.add(new C(0x80000005, 2, 4, data.size(), zn));
        data.write(z, 0, zn);
        chunks.add(new C(0x80000007, 6, 4, data.size(), c.length));
        data.write(c);
        chunks.add(new C(0, 10, 2, 0, 0));
        chunks.add(new C(2, 12, 2, 0, 0));
        chunks.add(new C(1, 14, 2, data.size(), d.length));
        data.write(d);
        byte[] gpt = mish(2, 0, new ArrayList<>());
        byte[] apfs = mish(16, badCrc ? crc.getValue() ^ 1 : crc.getValue(), chunks);
        String xml = "<?xml version=\"1.0\"?><plist><dict><key>resource-fork</dict>".replace("<key>resource-fork</dict>", "<key>resource-fork</key><dict>")
                + "<key>blkx</key><array>"
                + "<dict><key>Data</key><data>" + Base64.getMimeEncoder().encodeToString(gpt) + "</data><key>Name</key><string>Protective Master Boot Record (MBR : 0)</string></dict>"
                + "<dict><key>Data</key><data>" + Base64.getMimeEncoder().encodeToString(apfs) + "</data><key>Name</key><string>disk image (Apple_APFS : 1)</string></dict>"
                + "</array></dict></dict></plist>";
        ByteArrayOutputStream f = new ByteArrayOutputStream();
        f.write(data.toByteArray());
        long xmlAt = f.size();
        f.write(xml.getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream koly = new ByteArrayOutputStream();
        koly.write(new byte[] {'k', 'o', 'l', 'y'}, 0, 4);
        while (koly.size() < 0x18) {
            koly.write(0);
        }
        be64(koly, 0);                    // data fork at 0x18
        while (koly.size() < 0xd8) {
            koly.write(0);
        }
        be64(koly, xmlAt);
        be64(koly, xml.length());
        while (koly.size() < 512) {
            koly.write(0);
        }
        f.write(koly.toByteArray());
        Files.write(out.toPath(), f.toByteArray());
        return plain;
    }

    private static void standIn() {
        HostedUdif.lzfse = (src, len, dst, dcap) -> {
            ByteBuffer s = src.duplicate();
            s.flip();
            dst.put(s);
            return len;
        };
    }

    @Test
    public void everyKindOfChunkMakesTheRawPartition() throws IOException {
        standIn();
        File udif = new File(dir, "x.dmg"), out = new File(dir, "image/os.img");
        byte[] plain = make(udif, false);
        List<Long> seen = new ArrayList<>();
        HostedUdif.convert(udif, out, plain.length, null, seen::add, () -> false);
        assertArrayEquals(plain, Files.readAllBytes(out.toPath()));
        assertFalse("the marker goes with a whole image", new File(out.getPath() + ".progress").exists());
        assertEquals(plain.length, (long) seen.get(seen.size() - 1));
    }

    @Test
    public void aDamagedImageIsRefusedAndLeavesNothingThatLooksWhole() throws IOException {
        standIn();
        File udif = new File(dir, "x.dmg"), out = new File(dir, "os.img");
        byte[] plain = make(udif, true);
        try {
            HostedUdif.convert(udif, out, plain.length, null, p -> { }, () -> false);
            fail("the table's CRC-32 is wrong");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("CRC-32"));
        }
        assertFalse(out.exists());
        assertFalse(new File(out.getPath() + ".progress").exists());
    }

    @Test
    public void aStoppedConversionKeepsItsMarkerSoItIsNotTakenForWhole() throws IOException {
        standIn();
        File udif = new File(dir, "x.dmg"), out = new File(dir, "os.img");
        byte[] plain = make(udif, false);
        try {
            HostedUdif.convert(udif, out, plain.length, null, p -> { }, () -> true);
            fail("stopped");
        } catch (IOException e) {
            assertEquals("stopped", e.getMessage());
        }
        assertTrue(new File(out.getPath() + ".progress").isFile());
        assertFalse(out.exists());
    }

    @Test
    public void thePinnedSizeMustBeThePartitions() throws IOException {
        standIn();
        File udif = new File(dir, "x.dmg"), out = new File(dir, "os.img");
        byte[] plain = make(udif, false);
        try {
            HostedUdif.convert(udif, out, plain.length + 512, null, p -> { }, () -> false);
            fail("size");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("pinned"));
        }
    }

    @Test
    public void aFileThatIsNotUdifIsNamedAsSuch() throws IOException {
        File f = new File(dir, "no.dmg");
        Files.write(f.toPath(), new byte[2048]);
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            HostedUdif.partitions(r, "no.dmg");
            fail("no koly");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("koly"));
        }
    }

    /** A stored chunk bigger than MAX_CHUNK (20H392's image has one of 70 MB): copied in pieces, CRC and bytes right. Sparse files, no real 70 MB. */
    @Test
    public void aStoredChunkOverMaxChunkIsCopiedInPieces() throws IOException {
        long bytes = HostedUdif.MAX_CHUNK + (6L << 20);               // 70 MiB
        long sectors = bytes / 512;
        File udif = new File(dir, "big.dmg"), out = new File(dir, "os.img");
        byte[] head = pattern(1 << 20, 7);
        head[32] = 'N';
        head[33] = 'X';
        head[34] = 'S';
        head[35] = 'B';
        // the data: the chunk's bytes are zeros but for the first MiB and the last one (a sparse file holds the rest)
        byte[] tail = pattern(1 << 20, 9);
        CRC32 crc = new CRC32();
        crc.update(head);
        byte[] zeros = new byte[1 << 20];
        for (long left = bytes - (2 << 20); left > 0; left -= zeros.length) {
            crc.update(zeros, 0, (int) Math.min(left, zeros.length));
        }
        crc.update(tail);
        List<C> chunks = new ArrayList<>();
        chunks.add(new C(1, 0, sectors, 0, bytes));
        byte[] apfs = mish(sectors, crc.getValue(), chunks);
        String xml = "<?xml version=\"1.0\"?><plist><dict><key>resource-fork</key><dict><key>blkx</key><array>"
                + "<dict><key>Data</key><data>" + Base64.getMimeEncoder().encodeToString(apfs)
                + "</data><key>Name</key><string>disk image (Apple_APFS : 1)</string></dict></array></dict></dict></plist>";
        try (RandomAccessFile f = new RandomAccessFile(udif, "rw")) {
            f.setLength(bytes);
            f.seek(0);
            f.write(head);
            f.seek(bytes - tail.length);
            f.write(tail);
            f.seek(bytes);
            f.write(xml.getBytes(StandardCharsets.UTF_8));
            ByteArrayOutputStream koly = new ByteArrayOutputStream();
            koly.write(new byte[] {'k', 'o', 'l', 'y'}, 0, 4);
            while (koly.size() < 0x18) {
                koly.write(0);
            }
            be64(koly, 0);
            while (koly.size() < 0xd8) {
                koly.write(0);
            }
            be64(koly, bytes);
            be64(koly, xml.length());
            while (koly.size() < 512) {
                koly.write(0);
            }
            f.write(koly.toByteArray());
        }
        HostedUdif.convert(udif, out, bytes, null, p -> { }, () -> false);
        assertEquals(bytes, out.length());
        try (RandomAccessFile r = new RandomAccessFile(out, "r")) {
            byte[] a = new byte[1 << 20], b = new byte[1 << 20];
            r.readFully(a);
            r.seek(bytes - b.length);
            r.readFully(b);
            assertArrayEquals(head, a);
            assertArrayEquals(tail, b);
        }
        assertFalse(new File(out.getPath() + ".progress").exists());
    }
}
