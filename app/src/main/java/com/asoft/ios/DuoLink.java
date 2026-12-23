package com.asoft.ios;

/**
 * The Duo's two messages on session/input.sock, little-endian: the fold angle to the engine
 * { "XHF1", u32 count = 1, i32 centidegrees, u32 flags = 0 } (0 closed, 18000 flat open), and the lit panel from it
 * { "XHD1", u32 panel, u32 width, u32 height }, sent when a client connects and at each change. An engine without them
 * ignores the first and never sends the second.
 */
final class DuoLink {
    private DuoLink() {}

    static final int BYTES = 16;

    /** A lit panel as the engine tells it. */
    static final class Panel {
        /** DuoGeometry.COVER or INNER. */
        final int panel;
        /** The frame's size from now on. */
        final int width, height;

        Panel(int panel, int width, int height) {
            this.panel = panel;
            this.width = width;
            this.height = height;
        }
    }

    static byte[] fold(int centidegrees) {
        byte[] m = {'X', 'H', 'F', '1', 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        int v = Math.max(0, Math.min(18000, centidegrees));
        m[8] = (byte) v;
        m[9] = (byte) (v >>> 8);
        return m;
    }

    /** The panel message in the first @n bytes of @m; null for anything else (another message, a size no panel has). */
    static Panel panel(byte[] m, int n) {
        if (n != BYTES || m[0] != 'X' || m[1] != 'H' || m[2] != 'D' || m[3] != '1') {
            return null;
        }
        int panel = le(m, 4), w = le(m, 8), h = le(m, 12);
        return (panel == DuoGeometry.COVER || panel == DuoGeometry.INNER) && w >= 64 && h >= 64 && w <= 8192 && h <= 8192
                ? new Panel(panel, w, h) : null;
    }

    private static int le(byte[] m, int at) {
        return m[at] & 0xff | (m[at + 1] & 0xff) << 8 | (m[at + 2] & 0xff) << 16 | (m[at + 3] & 0xff) << 24;
    }
}
