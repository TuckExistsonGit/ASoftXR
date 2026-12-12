package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import org.junit.Test;

/** The boot screen's picture pack: parsed with every bound checked, so a bad file is no pack and never breaks a start. */
public class BootPackTest {
    /** A pack of parts {first, count, ms}, with frames of {@code size} bytes each, written as the renderer writes it. */
    private static ByteBuffer pack(int[][] parts, int size) {
        return pack(parts, size, 1);
    }

    private static ByteBuffer pack(int[][] parts, int size, int extra) {
        int total = extra;
        for (int[] part : parts) {
            total += part[1];
        }
        int table = 16 + 12 * parts.length + 4 + 8 * total;
        ByteBuffer b = ByteBuffer.allocate(table + total * size);
        b.putInt(0x41534250).putInt(1).putInt(720).putInt(parts.length);
        for (int[] part : parts) {
            b.putInt(part[0]).putInt(part[1]).putInt(part[2]);
        }
        b.putInt(total);
        for (int i = 0; i < total; i++) {
            b.putInt(table + i * size).putInt(size);
        }
        for (int i = 0; i < total; i++) {
            for (int j = 0; j < size; j++) {
                b.put((byte) (i * 7 + j));
            }
        }
        b.flip();
        return b;
    }

    private static final int[][] TWO = {{0, 3, 600}, {3, 2, 900}};

    @Test
    public void aGoodPackIsReadAndItsFramesAreReachable() {
        BootPack p = BootPack.parse(pack(TWO, 5));
        assertNotNull(p);
        assertEquals(720, p.side());
        assertEquals(2, p.parts());
        assertEquals(3, p.firstFrame(1));
        assertEquals(2, p.frameCount(1));
        assertEquals(900, p.durationMs(1));
        assertEquals(6, p.frames());
        assertEquals(5, p.longestFrame());
        byte[] into = new byte[5];
        assertEquals(5, p.readFrame(4, into));
        assertEquals((byte) (4 * 7), into[0]);
        assertEquals((byte) (4 * 7 + 4), into[4]);
    }

    @Test
    public void theRealPackOfTheAppParsesAndHoldsTheEndPicture() throws IOException {
        File f = new File("src/main/assets/boot/boot-seed.pack");
        if (!f.isFile()) {
            return;     // run from another folder
        }
        BootPack p = BootPack.parse(ByteBuffer.wrap(Files.readAllBytes(f.toPath())));
        assertNotNull(p);
        int sum = 0;
        for (int i = 0; i < p.parts(); i++) {
            assertEquals(sum, p.firstFrame(i));
            sum += p.frameCount(i);
        }
        assertEquals(sum + 1, p.frames());
        assertEquals(9, p.parts());
        byte[] into = new byte[p.longestFrame()];
        for (int i = 0; i < p.frames(); i++) {
            int n = p.readFrame(i, into);
            // every frame is a WebP file
            assertEquals('R', into[0]);
            assertEquals('W', into[8]);
            assertTrue(n > 12);
        }
    }

    @Test
    public void nothingAtAllOrTooLittleIsNoPack() {
        assertNull(BootPack.parse(null));
        assertNull(BootPack.parse(ByteBuffer.allocate(0)));
        assertNull(BootPack.parse(ByteBuffer.allocate(15)));
        ByteBuffer good = pack(TWO, 5);
        for (int cut : new int[] {16, 30, 44, 60, good.limit() - 1}) {
            ByteBuffer c = good.duplicate();
            c.limit(cut);
            assertNull("cut at " + cut, BootPack.parse(c));
        }
    }

    @Test
    public void aWrongMagicOrVersionIsNoPack() {
        ByteBuffer b = pack(TWO, 5);
        b.putInt(0, 0x41534251);
        assertNull(BootPack.parse(b));
        b = pack(TWO, 5);
        b.putInt(4, 2);
        assertNull(BootPack.parse(b));
    }

    @Test
    public void countsOutOfRangeAreNoPack() {
        ByteBuffer b = pack(TWO, 5);
        b.putInt(8, 0);                      // side
        assertNull(BootPack.parse(b));
        b = pack(TWO, 5);
        b.putInt(12, 0);                     // parts
        assertNull(BootPack.parse(b));
        b = pack(TWO, 5);
        b.putInt(12, Integer.MAX_VALUE);
        assertNull(BootPack.parse(b));
        b = pack(TWO, 5);
        b.putInt(12, -1);
        assertNull(BootPack.parse(b));
        b = pack(TWO, 5);
        b.putInt(16 + 4, 0);                 // a part without frames
        assertNull(BootPack.parse(b));
        b = pack(TWO, 5);
        b.putInt(16 + 8, 0);                 // a part that takes no time
        assertNull(BootPack.parse(b));
        b = pack(TWO, 5);
        b.putInt(16 + 12, 4);                // the second part does not follow the first
        assertNull(BootPack.parse(b));
        b = pack(TWO, 5);
        b.putInt(16 + 24, 7);                // the frame count is not the parts' frames and the end picture
        assertNull(BootPack.parse(b));
        b = pack(TWO, 5);
        b.putInt(16 + 24, Integer.MAX_VALUE);
        assertNull(BootPack.parse(b));
    }

    @Test
    public void aFrameOutsideTheFileOrInsideTheTableIsNoPack() {
        int table = 16 + 24 + 4 + 8 * 6;
        ByteBuffer b = pack(TWO, 5);
        b.putInt(table - 8 * 6 + 8 * 2, table + 1000);        // frame 2 starts past the end
        assertNull(BootPack.parse(b));
        b = pack(TWO, 5);
        b.putInt(table - 8 * 6 + 8 * 2 + 4, 1000);            // frame 2 is longer than the file
        assertNull(BootPack.parse(b));
        b = pack(TWO, 5);
        b.putInt(table - 8 * 6 + 8 * 2 + 4, 0);               // an empty frame
        assertNull(BootPack.parse(b));
        b = pack(TWO, 5);
        b.putInt(table - 8 * 6 + 8 * 2, 20);                  // starts inside the table
        assertNull(BootPack.parse(b));
        b = pack(TWO, 5);
        b.putInt(table - 8 * 6 + 8 * 2, Integer.MAX_VALUE);   // offset + length overflows
        b.putInt(table - 8 * 6 + 8 * 2 + 4, Integer.MAX_VALUE);
        assertNull(BootPack.parse(b));
        b = pack(TWO, 5);
        b.putInt(table - 8 * 6 + 8 * 2, -4);
        assertNull(BootPack.parse(b));
    }

    @Test
    public void aBufferThatIsReadOnceMoreOrSlicedStillParses() {
        ByteBuffer b = pack(TWO, 5);
        b.position(7);
        assertNotNull(BootPack.parse(b));
        assertEquals(7, b.position());
    }

    @Test
    public void aPackThatDeclaresMoreExtraFramesIsReadOnlyAsThat() {
        BootPack p = BootPack.parse(pack(TWO, 5, 2), 2);
        assertNotNull(p);
        assertEquals(7, p.frames());
        assertEquals(2, p.extraFrames());
        assertEquals(1, BootPack.parse(pack(TWO, 5)).extraFrames());
        // the declared number is exact: one more or one less is no pack
        assertNull(BootPack.parse(pack(TWO, 5, 2)));
        assertNull(BootPack.parse(pack(TWO, 5), 2));
        assertNull(BootPack.parse(pack(TWO, 5, 3), 2));
        assertNull(BootPack.parse(pack(TWO, 5), 0));
        // and the other checks still hold
        ByteBuffer b = pack(TWO, 5, 2);
        b.putInt(4, 2);
        assertNull(BootPack.parse(b, 2));
    }
}
