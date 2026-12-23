package com.asoft.ios;

/**
 * The packets of the two Bluetooth LE VR remotes that Android does not show as input devices, from their publicly described
 * layouts (notes/VISIONOS-CONTROLLERS lists the sources; this is our own reading of the facts). No Android in here
 * (VrPacketTest). Neither has been read from a real controller yet.
 */
final class VrPacket {
    static final int CLICK = 1, TRIGGER = 2, HOME = 4, BACK = 8, VOLUME_UP = 16, VOLUME_DOWN = 32;

    int buttons;
    boolean touching;
    /** The finger on the touchpad, 0 to 1 across and down. */
    double padX, padY;
    /** Turn rates, radians a second, in the controller's own axes. */
    double gx, gy, gz;
    /** Acceleration in any one unit (only its direction is used). */
    double ax, ay, az;

    private VrPacket() {
    }

    // -- Samsung Gear VR controller (SM-R324 / R325)

    static final String GEAR_SERVICE = "4f63756c-7573-2054-6872-65656d6f7465", GEAR_NOTIFY = "c8c51726-81bc-483b-a052-f7a14ea3d281",
            GEAR_WRITE = "c8c51726-81bc-483b-a052-f7a14ea3d282";
    /** The command that starts the buttons, the touchpad and the motion sensors, and the one that keeps them coming. */
    static final byte[] GEAR_SENSOR = {0x01, 0x00}, GEAR_KEEP = {0x04, 0x00}, GEAR_OFF = {0x00, 0x00};
    /** Byte 58 is the last one read: the link's MTU has to carry it (a short MTU cuts the packet). */
    static final int GEAR_LENGTH = 59, GEAR_PAD_MAX = 315;
    private static final double GEAR_GYRO = 0.00122179;     // radians a second a count

    static VrPacket gear(byte[] b) {
        if (b == null || b.length < GEAR_LENGTH) {
            return null;
        }
        VrPacket p = new VrPacket();
        p.ax = int16(b, 4);
        p.ay = int16(b, 6);
        p.az = int16(b, 8);
        p.gx = int16(b, 10) * GEAR_GYRO;
        p.gy = int16(b, 12) * GEAR_GYRO;
        p.gz = int16(b, 14) * GEAR_GYRO;
        int x = ((u(b, 54) & 0x0f) << 6 | (u(b, 55) & 0xfc) >> 2) & 0x3ff;
        int y = ((u(b, 55) & 0x03) << 8 | u(b, 56)) & 0x3ff;
        p.touching = x != 0 || y != 0;
        p.padX = Math.min(1, (double) x / GEAR_PAD_MAX);
        p.padY = Math.min(1, (double) y / GEAR_PAD_MAX);
        int k = u(b, 58);
        p.buttons = ((k & 1) != 0 ? TRIGGER : 0) | ((k & 2) != 0 ? HOME : 0) | ((k & 4) != 0 ? BACK : 0) | ((k & 8) != 0 ? CLICK : 0)
                | ((k & 16) != 0 ? VOLUME_UP : 0) | ((k & 32) != 0 ? VOLUME_DOWN : 0);
        return p;
    }

    // -- Google Daydream controller

    static final String DAYDREAM_SERVICE = "0000fe55-0000-1000-8000-00805f9b34fb",
            DAYDREAM_NOTIFY = "00000001-1000-1000-8000-00805f9b34fb";
    static final int DAYDREAM_LENGTH = 20;
    private static final double DAYDREAM_GYRO = Math.PI / 180 * 2048 / 4095;

    static VrPacket daydream(byte[] b) {
        if (b == null || b.length != DAYDREAM_LENGTH) {
            return null;
        }
        VrPacket p = new VrPacket();
        p.ax = signed13(bits(b, 53, 13));
        p.ay = signed13(bits(b, 66, 13));
        p.az = signed13(bits(b, 79, 13));
        p.gx = signed13(bits(b, 92, 13)) * DAYDREAM_GYRO;
        p.gy = signed13(bits(b, 105, 13)) * DAYDREAM_GYRO;
        p.gz = signed13(bits(b, 118, 13)) * DAYDREAM_GYRO;
        int x = bits(b, 131, 8), y = bits(b, 139, 8);
        p.touching = x != 0 || y != 0;
        p.padX = x / 255.0;
        p.padY = y / 255.0;
        // byte 18: the click, Home and App; the two volume bits are told either way round by the sources, so they are left out
        int k = u(b, 18);
        p.buttons = ((k & 1) != 0 ? CLICK : 0) | ((k & 2) != 0 ? HOME : 0) | ((k & 4) != 0 ? BACK : 0);
        return p;
    }

    private static int u(byte[] b, int i) {
        return b[i] & 0xff;
    }

    private static int int16(byte[] b, int i) {
        return (short) (u(b, i) | u(b, i + 1) << 8);
    }

    /** @n bits from bit @from of the packet, the first bit being the top of byte 0. */
    static int bits(byte[] b, int from, int n) {
        int v = 0;
        for (int i = from; i < from + n; i++) {
            v = v << 1 | (u(b, i / 8) >> (7 - i % 8) & 1);
        }
        return v;
    }

    static int signed13(int v) {
        return v >= 4096 ? v - 8192 : v;
    }

    /**
     * The turn about the true vertical (left positive), whatever way up the sensor sits: the rates along the way gravity reads.
     * Without a reading of gravity, @fallback.
     */
    double yawRate(double fallback) {
        double g = Math.sqrt(ax * ax + ay * ay + az * az);
        return g > 0 ? (gx * ax + gy * ay + gz * az) / g : fallback;
    }
}
