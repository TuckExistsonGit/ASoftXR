package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.Random;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * The rooms out of Apple's simulator runtime (HostedRooms): over a small made-up archive of the same layout, and, when
 * ASOFT_ROOMS_PROOF names a folder of Apple's real bytes, over the recipe the build carries (every file against its SHA-256).
 */
public class HostedRoomsTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final int SEG = 4096, CHUNK = 8192;

    private static String sha(byte[] b) throws Exception {
        return HostedHashList.hex(MessageDigest.getInstance("SHA-256").digest(b));
    }

    private static byte[] le32(long v) {
        return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt((int) v).array();
    }

    private static byte[] info(String s, long n) {
        byte[] a = s.getBytes(StandardCharsets.US_ASCII);
        byte[] out = Arrays.copyOf(a, a.length + 4);
        System.arraycopy(le32(n), 0, out, a.length, 4);
        return out;
    }

    /** "Packed": the test's LZFSE is a byte that says the bytes are reversed. */
    private static byte[] reversed(byte[] b) {
        byte[] out = new byte[b.length];
        for (int i = 0; i < b.length; i++) {
            out[i] = b[b.length - 1 - i];
        }
        return out;
    }

    /** A made-up archive: plaintext of pbzx stored chunks, encrypted segment by segment as AEA does (cluster of two segments). */
    private static final class Fake implements HostedRooms.Source {
        final byte[] key = new byte[32], salt = new byte[32];
        final byte[] archive;
        final String json;
        final byte[] file;
        int ranges;
        boolean corrupt;

        Fake(Random r) throws Exception {
            r.nextBytes(key);
            r.nextBytes(salt);
            byte[] stream = new byte[CHUNK * 3];
            r.nextBytes(stream);
            // two disk chunks: a stored one at stream offset 100, a packed one that runs over a pbzx chunk's end
            byte[] a = Arrays.copyOfRange(stream, 100, 100 + 512);
            byte[] packed = new byte[1024];
            r.nextBytes(packed);
            System.arraycopy(packed, 0, stream, CHUNK - 300, packed.length);
            byte[] b = reversed(packed);
            ByteArrayOutputStream f = new ByteArrayOutputStream();
            f.write(a, 0, 512);
            f.write(new byte[200]);
            f.write(b, 24, 500);
            file = f.toByteArray();
            ByteArrayOutputStream plain = new ByteArrayOutputStream();
            long[] pos = new long[3];
            for (int i = 0; i < 3; i++) {
                pos[i] = plain.size();
                plain.write(ByteBuffer.allocate(16).putLong(CHUNK).putLong(CHUNK).array());
                plain.write(stream, i * CHUNK, CHUNK);
            }
            byte[] text = plain.toByteArray();
            byte[] main = Unpack.hkdf(key, salt, info("AEA_AMK", 1), 32);
            ByteArrayOutputStream enc = new ByteArrayOutputStream();
            StringBuilder segs = new StringBuilder();
            for (int n = 0; n * SEG < text.length; n++) {
                byte[] p = Arrays.copyOfRange(text, n * SEG, Math.min(text.length, (n + 1) * SEG));
                byte[] ck = Unpack.hkdf(main, new byte[0], info("AEA_CK", n / 2), 32);
                byte[] m = Unpack.hkdf(ck, new byte[0], info("AEA_SK", n % 2), 80);
                Cipher c = Cipher.getInstance("AES/CTR/NoPadding");
                c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(m, 32, 32, "AES"), new IvParameterSpec(m, 64, 16));
                segs.append(n > 0 ? "," : "").append("[").append(n).append(",").append(enc.size()).append(",").append(p.length).append(",").append(p.length).append("]");
                enc.write(c.doFinal(p));
            }
            archive = enc.toByteArray();
            json = "{\"format\":1,\"asset\":{\"type\":\"T\",\"build\":\"24N120\",\"url\":\"https://x/a.aar\",\"audience\":\"u\",\"server\":\"https://x/v2\",\"bytes\":"
                    + archive.length + "},\"aea\":{\"salt\":\"" + HostedHashList.hex(salt) + "\",\"profile\":1,\"segmentBytes\":" + SEG + ",\"clusterSegments\":2},"
                    + "\"chunkBytes\":" + CHUNK + ",\"segments\":[" + segs + "],\"pbzx\":[[0," + pos[0] + "," + CHUNK + "],[1," + pos[1] + "," + CHUNK + "]],"
                    + "\"chunks\":[[512,0,100,512],[1024,1," + (CHUNK - 300) + ",1024]],"
                    + "\"files\":[{\"path\":\"Room/AssetData/a.ktx\",\"size\":" + file.length + ",\"sha256\":\"" + sha(file)
                    + "\",\"pieces\":[[0,0,512],[-1,0,200],[1,24,500]]}],\"download\":{\"bytes\":1,\"requests\":1},\"roomsBytes\":" + file.length + "}";
        }

        @Override
        public byte[] range(String url, long off, int len) {
            ranges++;
            byte[] b = Arrays.copyOfRange(archive, (int) off, (int) off + len);
            if (corrupt) {
                for (int i = 0; i < b.length; i++) {
                    b[i] ^= 1;
                }
            }
            return b;
        }

        @Override
        public byte[] post(String url, byte[] body) {
            assertTrue(new String(body, StandardCharsets.UTF_8).contains("\"RequestedBuild\":\"24N120\""));
            String payload = "{\"Assets\":[{\"Build\":\"24N120\",\"_DownloadSize\":" + archive.length + ",\"ArchiveDecryptionKey\":\""
                    + Base64.getEncoder().encodeToString(key) + "\"}]}";
            return ("h." + Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8)) + ".s")
                    .getBytes(StandardCharsets.US_ASCII);
        }
    }

    private static final HostedRooms.Lz REVERSE = (src, size) -> {
        assertEquals(size, src.length);
        return reversed(src);
    };

    @Test
    public void theFilesComeOutOfTheSegments() throws Exception {
        Fake fake = new Fake(new Random(1));
        HostedRooms.Recipe r = HostedRooms.parse(fake.json);
        File work = tmp.newFolder("work"), rooms = tmp.newFolder("rooms");
        HostedRooms.make(r, fake, REVERSE, work, rooms, (f, d, t) -> { }, () -> false);
        assertArrayEquals(fake.file, Files.readAllBytes(new File(rooms, "Room/AssetData/a.ktx").toPath()));
        assertFalse(work.exists());
        // again: all there, nothing fetched
        int before = fake.ranges;
        HostedRooms.make(r, fake, REVERSE, work, rooms, (f, d, t) -> { }, () -> false);
        assertEquals(before, fake.ranges);
    }

    @Test
    public void aWrongByteStopsTheSetupAndTheNextTryFetchesAgain() throws Exception {
        Fake fake = new Fake(new Random(2));
        HostedRooms.Recipe r = HostedRooms.parse(fake.json);
        File work = tmp.newFolder("work"), rooms = tmp.newFolder("rooms");
        fake.corrupt = true;
        try {
            HostedRooms.make(r, fake, REVERSE, work, rooms, (f, d, t) -> { }, () -> false);
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("not the pinned one"));
        }
        assertFalse(new File(rooms, "Room/AssetData/a.ktx").exists());
        fake.corrupt = false;
        HostedRooms.make(r, fake, REVERSE, work, rooms, (f, d, t) -> { }, () -> false);
        assertArrayEquals(fake.file, Files.readAllBytes(new File(rooms, "Room/AssetData/a.ktx").toPath()));
    }

    @Test
    public void aPackedChunkOrAnUnlistedPieceIsRefused() throws Exception {
        Fake fake = new Fake(new Random(3));
        for (String bad : new String[] {fake.json.replace("[1," + 0, "[1," + 0).replace(",\"chunks\":[[512,0", ",\"chunks\":[[512,7"),
                fake.json.replace("\"pieces\":[[0,0,512]", "\"pieces\":[[9,0,512]")}) {
            try {
                HostedRooms.parse(bad);
                fail();
            } catch (IOException e) {
                assertTrue(e.getMessage(), e.getMessage().startsWith("vision-rooms.json"));
            }
        }
    }

    /**
     * Apple's real bytes (the PC only): ASOFT_ROOMS_PROOF is a folder with aar (the segments the recipe names, as sparse ranges
     * "r&lt;offset>_&lt;length>"), lz/&lt;sha256 of a packed input> (what LZFSE makes of it) and key (the asset's key, base64).
     */
    @Test
    public void theBuildsRecipeOverApplesBytes() throws Exception {
        String dir = System.getenv("ASOFT_ROOMS_PROOF");
        assumeTrue(dir != null);
        HostedRooms.Recipe r = HostedRooms.parse(new String(Files.readAllBytes(new File("../setup/vision-rooms.json").toPath()), StandardCharsets.UTF_8));
        String key = new String(Files.readAllBytes(new File(dir, "key").toPath()), StandardCharsets.US_ASCII).trim();
        HostedRooms.Source src = new HostedRooms.Source() {
            @Override
            public byte[] range(String url, long off, int len) throws IOException {
                return Files.readAllBytes(new File(dir, "aar/r" + off + "_" + len).toPath());
            }

            @Override
            public byte[] post(String url, byte[] body) {
                return ("{\"Assets\":[{\"Build\":\"24N120\",\"_DownloadSize\":" + r.assetBytes + ",\"ArchiveDecryptionKey\":\"" + key + "\"}]}")
                        .getBytes(StandardCharsets.US_ASCII);
            }
        };
        HostedRooms.Lz lz = (in, size) -> {
            try {
                byte[] out = Files.readAllBytes(new File(dir, "lz/" + sha(in)).toPath());
                assertEquals(size, out.length);
                return out;
            } catch (Exception e) {
                throw new IOException(e);
            }
        };
        File rooms = tmp.newFolder("rooms");
        HostedRooms.make(r, src, lz, tmp.newFolder("work"), rooms, (f, d, t) -> { }, () -> false);
        assertTrue(HostedRooms.complete(r, rooms));
        System.out.println("rooms proof: " + r.files.size() + " files, " + r.roomsBytes + " bytes from " + r.downloadBytes + " fetched");
    }
}
