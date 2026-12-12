package com.asoft.ios;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * The picture pack of the rootless boot screen (assets/boot/boot-seed.pack): the frames of the animation in the middle
 * of the ring, as WebP files in one file, with a table in front. No Android classes: the bytes come from a buffer
 * (mapped from the apk where that is simple, else read), so a test covers it.
 *
 * <p>Format, big-endian: the four bytes "ASBP"; int version (1); int side in pixels; int parts; per part: int first
 * frame, int frame count, int duration in ms; int frames; per frame: int offset from the file's start, int length;
 * then the WebP files. The frames of a part sample it from its start to one step before its end; one more frame after
 * the last part is the end picture, so there are {@code sum(frame counts) + 1} frames and each part's first frame
 * follows the last frame of the part before.
 *
 * <p>A pack that does not parse is no pack ({@link #parse} gives null): the screen then draws the ring alone.
 */
final class BootPack {
    static final String ASSET = "boot/boot-seed.pack";

    private static final int MAGIC = 0x41534250;      // "ASBP"
    private static final int VERSION = 1;
    private static final int MAX_SIDE = 4096;
    private static final int MAX_PARTS = 64;
    private static final int MAX_FRAMES = 20000;
    private static final int MAX_DURATION_MS = 600_000;

    private final ByteBuffer data;
    private final int side;
    private final int[] first;
    private final int[] count;
    private final int[] durationMs;
    private final int[] offset;
    private final int[] length;
    private final int longest;
    private final int extra;

    private BootPack(ByteBuffer data, int side, int[] first, int[] count, int[] durationMs, int[] offset, int[] length,
            int extra) {
        this.data = data;
        this.side = side;
        this.first = first;
        this.count = count;
        this.durationMs = durationMs;
        this.offset = offset;
        this.length = length;
        this.extra = extra;
        int most = 0;
        for (int l : length) {
            most = Math.max(most, l);
        }
        this.longest = most;
    }

    /**
     * The pack in {@code file} (the whole file from its first byte to its limit), or null when anything is wrong with
     * it: the magic, the version, a count out of range, a table that does not fit, a frame outside the file, parts that
     * do not follow each other. The buffer is only read through absolute reads, so it can be shared.
     */
    static BootPack parse(ByteBuffer file) {
        return parse(file, 1);
    }

    /**
     * As {@link #parse(ByteBuffer)} for a pack that declares {@code extra} frames after its parts' (at least 1): the rooted
     * pack has two, the tree alone that ends its last part and a still. Every other check is the same, and the frame count
     * must be exactly the parts' frames and {@code extra}.
     */
    static BootPack parse(ByteBuffer file, int extra) {
        if (file == null || extra < 1) {
            return null;
        }
        try {
            ByteBuffer b = file.duplicate().order(ByteOrder.BIG_ENDIAN);
            long size = b.limit();
            if (size < 16 || b.getInt(0) != MAGIC || b.getInt(4) != VERSION) {
                return null;
            }
            int side = b.getInt(8);
            int parts = b.getInt(12);
            if (side < 1 || side > MAX_SIDE || parts < 1 || parts > MAX_PARTS) {
                return null;
            }
            long at = 16;
            if (at + 12L * parts + 4 > size) {
                return null;
            }
            int[] first = new int[parts];
            int[] count = new int[parts];
            int[] ms = new int[parts];
            long sum = 0;
            for (int i = 0; i < parts; i++) {
                first[i] = b.getInt((int) at);
                count[i] = b.getInt((int) at + 4);
                ms[i] = b.getInt((int) at + 8);
                at += 12;
                if (count[i] < 1 || count[i] > MAX_FRAMES || ms[i] < 1 || ms[i] > MAX_DURATION_MS
                        || first[i] != sum) {
                    return null;
                }
                sum += count[i];
            }
            int frames = b.getInt((int) at);
            at += 4;
            if (frames != sum + extra || frames > MAX_FRAMES) {
                return null;
            }
            long tableEnd = at + 8L * frames;
            if (tableEnd > size) {
                return null;
            }
            int[] offset = new int[frames];
            int[] length = new int[frames];
            for (int i = 0; i < frames; i++) {
                int o = b.getInt((int) at);
                int l = b.getInt((int) at + 4);
                at += 8;
                if (o < tableEnd || l < 1 || (long) o + l > size) {
                    return null;
                }
                offset[i] = o;
                length[i] = l;
            }
            return new BootPack(b, side, first, count, ms, offset, length, extra);
        } catch (RuntimeException e) {
            // an index error or an unreadable buffer: not a pack
            return null;
        }
    }

    /** The frames after the parts' own: 1 is the end picture; the rooted pack has 2. */
    int extraFrames() {
        return extra;
    }

    /** The pictures' side in pixels (they are square). */
    int side() {
        return side;
    }

    int parts() {
        return first.length;
    }

    /** The index of part {@code part}'s first frame. */
    int firstFrame(int part) {
        return first[part];
    }

    int frameCount(int part) {
        return count[part];
    }

    /** How long part {@code part} plays at its natural speed, in ms. */
    int durationMs(int part) {
        return durationMs[part];
    }

    /** All frames including the end picture, which is the last one. */
    int frames() {
        return offset.length;
    }

    /** The size of the longest frame's file, to size a buffer once. */
    int longestFrame() {
        return longest;
    }

    int frameLength(int frame) {
        return length[frame];
    }

    /** Copies frame {@code frame}'s file into {@code into} from 0 and returns its length; {@code into} must be long enough. */
    int readFrame(int frame, byte[] into) {
        int l = length[frame];
        ByteBuffer piece = data.duplicate();
        piece.limit(offset[frame] + l).position(offset[frame]);
        piece.get(into, 0, l);
        return l;
    }
}
