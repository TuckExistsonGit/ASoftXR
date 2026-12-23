package com.asoft.ios;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;

/**
 * session/camera.sock (xnuhost's camera-socket=1), the engine's struct cam_msg: { u32 kind, status, a, b, c, d; u64 seq },
 * little-endian, one a packet. The app says HELLO with the ring's descriptor; the engine asks START and STOP; the app answers
 * with STATE and FRAME. Also what the choices about a camera come to: its size, its rate, which way up.
 */
final class HostedCameraWire {
    private HostedCameraWire() {}

    static final int HELLO = 1, START = 3, STOP = 4, STATE = 5, FRAME = 6, SIZE = 32, RING_VERSION = 1;
    static final int WIDE = 1, FRONT = 2;
    static final int MAX_WIDTH = 1920, MAX_HEIGHT = 1080;
    /** Linux's numbers, as the engine and the guest's driver take them. */
    static final int EIO = 5, EACCES = 13, EBUSY = 16, ENODEV = 19;

    /** What iOS asks for. */
    static final class Request {
        final int role, width, height, fps;

        Request(int role, int width, int height, int fps) {
            this.role = role;
            this.width = width;
            this.height = height;
            this.fps = fps;
        }
    }

    static byte[] message(int kind, int status, int a, int b, int c, int d, long seq) {
        return ByteBuffer.allocate(SIZE).order(ByteOrder.LITTLE_ENDIAN).putInt(kind).putInt(status).putInt(a).putInt(b).putInt(c).putInt(d)
                .putLong(seq).array();
    }

    /** The kind of a message of the engine's, 0 for what is none. */
    static int kind(byte[] m, int n) {
        return n == SIZE ? ByteBuffer.wrap(m).order(ByteOrder.LITTLE_ENDIAN).getInt(0) : 0;
    }

    /** START's request, null when its numbers make no sense. */
    static Request request(byte[] m, int n) {
        if (kind(m, n) != START) {
            return null;
        }
        ByteBuffer b = ByteBuffer.wrap(m).order(ByteOrder.LITTLE_ENDIAN);
        Request r = new Request(b.getInt(8), b.getInt(12), b.getInt(16), b.getInt(20));
        return r.width < 0 || r.height < 0 || r.width > MAX_WIDTH || r.height > MAX_HEIGHT || r.fps < 0 || r.fps > 240 ? null : r;
    }

    /**
     * The picture size for a request among a camera's (pairs width, height): the same one, else the largest of the same shape
     * below it, else the largest that fits. Null: none fits.
     */
    static int[] size(int[][] have, int width, int height) {
        int[] same = null, any = null;
        for (int[] s : have) {
            if (s[0] > MAX_WIDTH || s[1] > MAX_HEIGHT || s[0] < 2 || s[1] < 2 || ((s[0] | s[1]) & 1) != 0) {
                continue;
            }
            if (s[0] == width && s[1] == height) {
                return s;
            }
            long area = (long) s[0] * s[1];
            if (s[0] <= width && s[1] <= height && Math.abs((long) s[0] * height - (long) s[1] * width) * 100 <= (long) s[1] * width
                    && (same == null || area > (long) same[0] * same[1])) {
                same = s;
            }
            if (any == null || area > (long) any[0] * any[1]) {
                any = s;
            }
        }
        return same != null ? same : any;
    }

    /** The rate range for @fps among a camera's: the fixed one, else one that ends there (the highest start), else the nearest end. */
    static int[] rate(int[][] have, int fps) {
        int[] best = null;
        for (int[] r : have) {
            if (best == null || Math.abs(r[1] - fps) < Math.abs(best[1] - fps) || r[1] == best[1] && r[0] > best[0]) {
                best = r;
            }
        }
        return best;
    }

    /**
     * How far clockwise a picture is to be turned to stand upright on the screen: @sensor is Android's SENSOR_ORIENTATION, @display the
     * screen's own turn (Display.getRotation in degrees). A front camera looks the other way, so the screen's turn counts the other way.
     */
    static int upright(int sensor, int display, boolean front) {
        return ((front ? sensor + display : sensor - display) % 360 + 360) % 360;
    }

    // -- when the engine is asked for the camera at all

    static final String KEY = "camera-socket", ON = KEY + "=1", PLUGIN = "camera/H9ISP.mediacapture";

    /**
     * The engine's setting for this start: on only with an engine that knows it, a phone with a camera, and a set whose boot add-on brings
     * iOS's camera plug-in. Without it iOS starts exactly as before.
     */
    static List<String> sets(boolean engineKnows, boolean phoneHasCamera, File addon) {
        return engineKnows && phoneHasCamera && addonHas(addon, PLUGIN) ? Collections.singletonList(ON) : Collections.<String>emptyList();
    }

    /** Whether the add-on (NGPUADD2: magic, u32 count, u32 0, u64 total; entries u32 name bytes, mode, u64 size, packed; name and data padded to 8) has @name. */
    static boolean addonHas(File addon, String name) {
        try (RandomAccessFile f = new RandomAccessFile(addon, "r")) {
            byte[] head = new byte[24];
            f.readFully(head);
            if (!"NGPUADD2".equals(new String(head, 0, 8, StandardCharsets.ISO_8859_1))) {
                return false;
            }
            int count = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN).getInt(8);
            long at = 24;
            for (int i = 0; i < count && i < 64; i++) {
                f.seek(at);
                f.readFully(head);
                ByteBuffer b = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
                int n = b.getInt(0);
                long packed = b.getLong(16);
                if (n < 2 || n > 512 || packed < 0 || packed > f.length()) {
                    return false;
                }
                byte[] text = new byte[n];
                f.readFully(text);
                if (name.equals(new String(text, 0, n - 1, StandardCharsets.UTF_8))) {
                    return true;
                }
                at += 24 + (n + 7 & ~7) + (packed + 7 & ~7L);
            }
        } catch (IOException e) {
            // no add-on, or one cut short
        }
        return false;
    }
}
