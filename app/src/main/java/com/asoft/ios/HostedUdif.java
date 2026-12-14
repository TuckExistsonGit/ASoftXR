package com.asoft.ios;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * iOS 16's OS volume is a UDIF disk image in the IPSW (stored, not encrypted): a GPT disk with one Apple_APFS partition, whose
 * chunks are LZFSE, stored or zeros. The image set holds the raw APFS container only, so the setup turns the member into it once, as
 * it decrypts an AEA member (what OneiOS's `oneios-tool image udif-raw` does: the layout is described there, udif.rs).
 *
 * Layout (Apple's, big-endian): a 512-byte trailer at the file's end ("koly": the data fork's place at 0x18, the property list's place
 * and length at 0xd8 and 0xe0); the list's resource-fork blkx array holds one "mish" block table per partition (first sector at 8,
 * sector count at 16, data place at 24, checksum type at 64 and bits at 68 and value at 72, chunk count at 200, chunks from 204, 40
 * bytes each: type, comment, first sector, sector count, data place, data length). Types: 0 and 2 zeros, 1 stored, 0x80000005 zlib,
 * 0x80000007 LZFSE, 0x7ffffffe a comment, 0xffffffff the end; anything else (ADC, bzip2, LZMA) is refused. The partition's CRC-32 (type 2,
 * 32 bits) covers the plain bytes of every chunk but the ignored ones (type 2), in order, and is checked.
 *
 * The image is written in place into @out (a sparse file: zero chunks are holes) with a ".progress" file beside it while it is not
 * whole (the same marker the AEA decrypt keeps, so a stopped conversion is never taken for a finished image). A stopped conversion
 * starts again from its first chunk: the CRC-32 needs every byte once. Pure Java but for LZFSE (Unpack.lzfse, the APK's library);
 * the tests give their own decoder.
 */
final class HostedUdif {
    private HostedUdif() {}

    static final int SECTOR = 512;
    /** The longest chunk a table may have: iOS's own tables use 1 MiB; 64 MiB is far more than any decoder here should hold. */
    static final long MAX_CHUNK = 64L << 20;

    /** Decodes @len bytes at @src[0..] (LZFSE) into @dst's @dcap bytes and returns how many came out. */
    interface Lzfse {
        long decode(ByteBuffer src, int len, ByteBuffer dst, int dcap);
    }

    static Lzfse lzfse = (src, len, dst, dcap) -> Unpack.lzfse(src, 0, len, dst, dcap);

    /** One chunk of the partition's block table. */
    static final class Chunk {
        final int kind;
        final long sector, sectors, at, len;

        Chunk(int kind, long sector, long sectors, long at, long len) {
            this.kind = kind;
            this.sector = sector;
            this.sectors = sectors;
            this.at = at;
            this.len = len;
        }
    }

    /** The Apple_APFS partition of an image. */
    static final class Partition {
        final String name;
        final long sectors;
        /** The table's CRC-32 of the plain bytes, or -1 when it has none. */
        final long crc32;
        final List<Chunk> chunks;

        Partition(String name, long sectors, long crc32, List<Chunk> chunks) {
            this.name = name;
            this.sectors = sectors;
            this.crc32 = crc32;
            this.chunks = chunks;
        }
    }

    private static long be64(byte[] d, int at) {
        long v = 0;
        for (int i = 0; i < 8; i++) {
            v = (v << 8) | (d[at + i] & 0xff);
        }
        return v;
    }

    private static long be32(byte[] d, int at) {
        return ((d[at] & 0xffL) << 24) | ((d[at + 1] & 0xff) << 16) | ((d[at + 2] & 0xff) << 8) | (d[at + 3] & 0xff);
    }

    /** The partitions of @f's block tables. */
    static List<Partition> partitions(RandomAccessFile f, String path) throws IOException {
        long size = f.length();
        if (size < 512) {
            throw new IOException(path + ": not a UDIF disk image (smaller than its trailer)");
        }
        byte[] koly = new byte[512];
        f.seek(size - 512);
        f.readFully(koly);
        if (koly[0] != 'k' || koly[1] != 'o' || koly[2] != 'l' || koly[3] != 'y') {
            throw new IOException(path + ": not a UDIF disk image (no koly trailer)");
        }
        long forkAt = be64(koly, 0x18), xmlAt = be64(koly, 0xd8), xmlLen = be64(koly, 0xe0), end = size - 512;
        if (xmlLen <= 0 || xmlLen > (64 << 20) || xmlAt < 0 || xmlAt + xmlLen > end) {
            throw new IOException(path + ": the UDIF trailer's property list is outside the file");
        }
        byte[] xml = new byte[(int) xmlLen];
        f.seek(xmlAt);
        f.readFully(xml);
        String text = new String(xml, StandardCharsets.UTF_8);
        int blkx = text.indexOf("<key>blkx</key>");
        if (blkx < 0) {
            throw new IOException(path + ": the UDIF property list has no resource-fork blkx");
        }
        int arrayEnd = text.indexOf("</array>", blkx);
        String section = text.substring(blkx, arrayEnd < 0 ? text.length() : arrayEnd);
        List<Partition> out = new ArrayList<>();
        Matcher dict = Pattern.compile("<dict>(.*?)</dict>", Pattern.DOTALL).matcher(section);
        while (dict.find()) {
            String d = dict.group(1);
            Matcher data = Pattern.compile("<key>Data</key>\\s*<data>(.*?)</data>", Pattern.DOTALL).matcher(d);
            if (!data.find()) {
                throw new IOException(path + ": a blkx entry has no Data");
            }
            Matcher nm = Pattern.compile("<key>(?:Name|CFName)</key>\\s*<string>(.*?)</string>", Pattern.DOTALL).matcher(d);
            String name = nm.find() ? nm.group(1) : "";
            byte[] mish = Base64.getMimeDecoder().decode(data.group(1));
            if (mish.length < 204 || mish[0] != 'm' || mish[1] != 'i' || mish[2] != 's' || mish[3] != 'h') {
                throw new IOException(path + ": blkx \"" + name + "\": its block table does not start with mish");
            }
            long sectors = be64(mish, 16), dataAt = be64(mish, 24);
            long crc = be32(mish, 64) == 2 && be32(mish, 68) == 32 ? be32(mish, 72) : -1;
            long count = be32(mish, 200);
            if (204 + 40 * count > mish.length) {
                throw new IOException(path + ": blkx \"" + name + "\": its block table is cut short");
            }
            List<Chunk> chunks = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                int c = 204 + 40 * i;
                int kind = (int) be32(mish, c);
                if (kind == 0xfffffffe || kind == 0x7ffffffe) {
                    continue;
                }
                if (kind == 0xffffffff) {
                    break;
                }
                if (kind != 0 && kind != 1 && kind != 2 && kind != 0x80000005 && kind != 0x80000007) {
                    throw new IOException(path + ": blkx \"" + name + "\": chunk " + i + " has type 0x" + Integer.toHexString(kind)
                            + " (ADC, bzip2, LZMA or unknown), which is not decoded here");
                }
                Chunk ch = new Chunk(kind, be64(mish, c + 8), be64(mish, c + 16), forkAt + dataAt + be64(mish, c + 24), be64(mish, c + 32));
                if (ch.sector < 0 || ch.sectors < 0 || ch.sector + ch.sectors > sectors || ch.sectors * SECTOR > MAX_CHUNK
                        && (kind != 0 && kind != 1 && kind != 2)) {
                    throw new IOException(path + ": blkx \"" + name + "\": chunk " + i + " is outside the partition or too big");
                }
                if (kind != 0 && kind != 2 && (ch.at < 0 || ch.len < 0 || ch.len > MAX_CHUNK && kind != 1 || ch.at + ch.len > end
                        || kind == 1 && ch.len != ch.sectors * SECTOR)) {
                    throw new IOException(path + ": blkx \"" + name + "\": chunk " + i + "'s data is outside the file");
                }
                chunks.add(ch);
            }
            out.add(new Partition(name, sectors, crc, chunks));
        }
        return out;
    }

    /**
     * The Apple_APFS partition of @udif as a raw image @out of @bytes (the set's pin): written in place, its CRC-32 checked against the
     * table's when it has one, "NXSB" at byte 32. @progress gets the raw bytes done; @cancelled stops it ("stopped").
     */
    static void convert(File udif, File out, long bytes, String ignoredSha384, LongConsumer progress, BooleanSupplier cancelled) throws IOException {
        File marker = new File(out.getPath() + ".progress");
        try (RandomAccessFile in = new RandomAccessFile(udif, "r")) {
            List<Partition> parts = partitions(in, udif.getName());
            Partition part = null;
            int n = 0;
            for (Partition p : parts) {
                if (p.name.contains("Apple_APFS")) {
                    part = p;
                    n++;
                }
            }
            if (n != 1) {
                throw new IOException(udif.getName() + ": " + n + " Apple_APFS partitions, one was expected");
            }
            if (part.sectors * SECTOR != bytes) {
                throw new IOException(udif.getName() + "'s APFS partition is " + part.sectors * SECTOR + " bytes, " + bytes
                        + " pinned: Apple's image is not the one this build was made for");
            }
            // the marker first: a file of the right size without it counts as a finished image
            out.getParentFile().mkdirs();
            if (!marker.createNewFile() && !marker.isFile()) {
                throw new IOException(marker.getPath() + " cannot be made");
            }
            out.delete();
            try (RandomAccessFile dst = new RandomAccessFile(out, "rw")) {
                dst.setLength(bytes);
                CRC32 crc = new CRC32();
                byte[] zeros = new byte[1 << 20];
                ByteBuffer srcBuf = ByteBuffer.allocateDirect(1 << 20), dstBuf = ByteBuffer.allocateDirect(1 << 20);
                long done = 0;
                long lastReport = 0;
                for (Chunk c : part.chunks) {
                    if (cancelled.getAsBoolean()) {
                        throw new IOException("stopped");
                    }
                    long want = c.sectors * SECTOR;
                    if (c.kind == 0 || c.kind == 2) {
                        // zeros: a hole in the file; counted by the table's CRC-32 unless ignored
                        if (c.kind == 0) {
                            for (long left = want; left > 0; ) {
                                int k = (int) Math.min(left, zeros.length);
                                crc.update(zeros, 0, k);
                                left -= k;
                            }
                        }
                    } else if (c.kind == 1) {
                        // stored: copied in pieces (Apple's 20H392 image has a 70 MB stored chunk, over MAX_CHUNK)
                        dst.seek(c.sector * SECTOR);
                        byte[] piece = new byte[1 << 20];
                        in.seek(c.at);
                        for (long left = want; left > 0; ) {
                            int k = (int) Math.min(left, piece.length);
                            in.readFully(piece, 0, k);
                            crc.update(piece, 0, k);
                            dst.write(piece, 0, k);
                            left -= k;
                        }
                    } else {
                        byte[] plain = decode(in, c, want, srcBuf, dstBuf);
                        crc.update(plain, 0, plain.length);
                        dst.seek(c.sector * SECTOR);
                        dst.write(plain, 0, plain.length);
                    }
                    done += want;
                    if (done - lastReport >= (16 << 20)) {
                        lastReport = done;
                        progress.accept(done);
                    }
                }
                if (part.crc32 >= 0 && crc.getValue() != part.crc32) {
                    throw new IOException(udif.getName() + ": the image's CRC-32 is " + Long.toHexString(crc.getValue())
                            + ", its table says " + Long.toHexString(part.crc32) + ": the file is damaged, it is downloaded again");
                }
                byte[] magic = new byte[4];
                dst.seek(32);
                dst.readFully(magic);
                if (!new String(magic, StandardCharsets.ISO_8859_1).equals("NXSB")) {
                    throw new IOException(udif.getName() + ": the partition is not an APFS container (no NXSB at byte 32)");
                }
            }
            progress.accept(bytes);
        } catch (IOException | RuntimeException e) {
            out.delete();
            if (!"stopped".equals(e.getMessage())) {
                marker.delete();
            }
            throw e;
        }
        marker.delete();
    }

    private static byte[] decode(RandomAccessFile in, Chunk c, long want, ByteBuffer srcBuf, ByteBuffer dstBuf) throws IOException {
        byte[] src = new byte[(int) c.len];
        in.seek(c.at);
        in.readFully(src);
        byte[] out;
        if (c.kind == 1) {
            out = src;
        } else if (c.kind == 0x80000005) {
            out = new byte[(int) want];
            Inflater inf = new Inflater();
            try {
                inf.setInput(src);
                int got = 0;
                while (got < out.length && !inf.finished()) {
                    int k = inf.inflate(out, got, out.length - got);
                    if (k == 0 && (inf.needsInput() || inf.needsDictionary())) {
                        break;
                    }
                    got += k;
                }
                if (got != out.length) {
                    throw new IOException("a zlib chunk gave " + got + " bytes, its sectors are " + want);
                }
            } catch (DataFormatException e) {
                throw new IOException("zlib: " + e.getMessage());
            } finally {
                inf.end();
            }
        } else {
            ByteBuffer s = srcBuf.capacity() >= src.length ? srcBuf : ByteBuffer.allocateDirect(src.length);
            ByteBuffer d = dstBuf.capacity() >= want + 1 ? dstBuf : ByteBuffer.allocateDirect((int) want + 1);
            s.clear();
            s.put(src);
            d.clear();
            long k = lzfse.decode(s, src.length, d, (int) want + 1);
            if (k != want) {
                throw new IOException("an LZFSE chunk gave " + k + " bytes, its sectors are " + want);
            }
            out = new byte[(int) want];
            ByteBuffer v = d.duplicate();
            v.clear();
            v.get(out, 0, out.length);
        }
        if (out.length != want) {
            throw new IOException("a chunk gave " + out.length + " bytes, its sectors are " + want);
        }
        return out;
    }
}
