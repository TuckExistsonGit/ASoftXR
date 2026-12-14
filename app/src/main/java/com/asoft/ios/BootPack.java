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
 * <p>Version 2 (the stories of watchOS, iOS 16 and macOS) is the same with a longer head and a layout byte per frame. Its
 * pictures are not square and carry alpha, so the ring can be drawn under them: after the int parts come an int flags
 * (1: the frames have alpha and are drawn over the ring; 2: the opening onto the guest starts from a rectangle, not a disc),
 * the picture's box and the opening's box as four ints each (left, top, right, bottom, in 1/1000 of the ring's radius from
 * the ring's middle; the picture's frames fill the picture's box), and the int side of version 1 is two ints, width and
 * height. After the frame table, one byte per frame (0 to 255 for a layout value of 0 to 1: how far the texts have gone
 * down for the watch's arm, how far the picture has left the round ring for the notebook) and then the WebP files.
 *
 * <p>A pack that does not parse is no pack ({@link #parse} gives null): the screen then draws the ring alone.
 */
final class BootPack {
    static final String ASSET = "boot/boot-seed.pack";

    private static final int MAGIC = 0x41534250;      // "ASBP"
    private static final int VERSION = 1, VERSION_BOX = 2;
    /** Version 2's box numbers are 1/1000 of the ring's radius: more than this many radii is no picture. */
    private static final int MAX_BOX = 20_000;
    static final int FLAG_OVER_RING = 1, FLAG_HOLE_BOX = 2;
    private static final int MAX_SIDE = 4096;
    private static final int MAX_PARTS = 64;
    private static final int MAX_FRAMES = 20000;
    private static final int MAX_DURATION_MS = 600_000;

    private final ByteBuffer data;
    private final int side;
    private final int height;
    private final int version;
    private final int flags;
    private final int[] box;
    private final int[] hole;
    private final byte[] layout;
    private final int[] first;
    private final int[] count;
    private final int[] durationMs;
    private final int[] offset;
    private final int[] length;
    private final int longest;

    private BootPack(ByteBuffer data, int version, int side, int height, int flags, int[] box, int[] hole, byte[] layout,
            int[] first, int[] count, int[] durationMs, int[] offset, int[] length) {
        this.data = data;
        this.version = version;
        this.side = side;
        this.height = height;
        this.flags = flags;
        this.box = box;
        this.hole = hole;
        this.layout = layout;
        this.first = first;
        this.count = count;
        this.durationMs = durationMs;
        this.offset = offset;
        this.length = length;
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
        if (file == null) {
            return null;
        }
        try {
            ByteBuffer b = file.duplicate().order(ByteOrder.BIG_ENDIAN);
            long size = b.limit();
            if (size < 16 || b.getInt(0) != MAGIC) {
                return null;
            }
            int version = b.getInt(4);
            if (version != VERSION && version != VERSION_BOX) {
                return null;
            }
            boolean boxed = version == VERSION_BOX;
            int side = b.getInt(8);
            int height = side;
            int flags = 0;
            int[] box = null;
            int[] hole = null;
            int parts;
            long at;
            if (boxed) {
                if (size < 56) {
                    return null;
                }
                height = b.getInt(12);
                parts = b.getInt(16);
                flags = b.getInt(20);
                box = new int[] {b.getInt(24), b.getInt(28), b.getInt(32), b.getInt(36)};
                hole = new int[] {b.getInt(40), b.getInt(44), b.getInt(48), b.getInt(52)};
                if (height < 1 || height > MAX_SIDE || (flags & ~(FLAG_OVER_RING | FLAG_HOLE_BOX)) != 0 || !boxOk(box, true)
                        || ((flags & FLAG_HOLE_BOX) != 0 && !boxOk(hole, false))) {
                    return null;
                }
                at = 56;
            } else {
                parts = b.getInt(12);
                at = 16;
            }
            if (side < 1 || side > MAX_SIDE || parts < 1 || parts > MAX_PARTS) {
                return null;
            }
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
            if (frames != sum + 1 || frames > MAX_FRAMES) {
                return null;
            }
            long tableEnd = at + 8L * frames + (boxed ? frames : 0);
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
            byte[] layout = null;
            if (boxed) {
                layout = new byte[frames];
                for (int i = 0; i < frames; i++) {
                    layout[i] = b.get((int) (at + i));
                }
            }
            return new BootPack(b, version, side, height, flags, box, hole, layout, first, count, ms, offset, length);
        } catch (RuntimeException e) {
            // an index error or an unreadable buffer: not a pack
            return null;
        }
    }

    /** True for a box picture (version 2): not square, alpha, drawn in its box from the ring's middle. */
    boolean boxed() {
        return version == VERSION_BOX;
    }

    /** A box is {left, top, right, bottom}, right and bottom after left and top; the picture's one may not be empty. */
    private static boolean boxOk(int[] v, boolean must) {
        for (int n : v) {
            if (Math.abs(n) > MAX_BOX) {
                return false;
            }
        }
        return !must || (v[2] > v[0] && v[3] > v[1]);
    }

    /** The pictures' width in pixels (version 1: their side, they are square). */
    int side() {
        return side;
    }

    /** The pictures' height in pixels. */
    int height() {
        return height;
    }

    /** The frames carry alpha and the ring is drawn under them. */
    boolean overRing() {
        return (flags & FLAG_OVER_RING) != 0;
    }

    /** The opening onto the guest starts from {@link #hole()}, a rectangle, not from a disc at the ring's middle. */
    boolean holeIsBox() {
        return (flags & FLAG_HOLE_BOX) != 0;
    }

    /** The picture's box in 1/1000 of the ring's radius from its middle: {left, top, right, bottom}; null for a square pack. */
    int[] box() {
        return box == null ? null : box.clone();
    }

    /** The opening's box in the same units; null where {@link #holeIsBox} is false. */
    int[] hole() {
        return holeIsBox() ? hole.clone() : null;
    }

    /** Frame {@code frame}'s layout value, 0 to 1 (0 for a square pack). */
    float layout(int frame) {
        return layout == null || frame < 0 || frame >= layout.length ? 0f : (layout[frame] & 0xFF) / 255f;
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
