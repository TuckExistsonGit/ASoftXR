package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Packets made here by the published layouts; none was read from a real controller. */
public class VrPacketTest {
    static byte[] gear(int buttons, int x, int y, int gx, int gy, int gz) {
        byte[] b = new byte[60];
        put16(b, 8, 2048);
        put16(b, 10, gx);
        put16(b, 12, gy);
        put16(b, 14, gz);
        b[54] = (byte) (x >> 6 & 0x0f);
        b[55] = (byte) ((x & 0x3f) << 2 | y >> 8 & 3);
        b[56] = (byte) y;
        b[58] = (byte) buttons;
        return b;
    }

    private static void put16(byte[] b, int at, int v) {
        b[at] = (byte) v;
        b[at + 1] = (byte) (v >> 8);
    }

    @Test
    public void gearVr() {
        VrPacket p = VrPacket.gear(gear(1 | 4 | 32, 315, 157, 1000, -1000, 0));
        assertEquals(VrPacket.TRIGGER | VrPacket.BACK | VrPacket.VOLUME_DOWN, p.buttons);
        assertTrue(p.touching);
        assertEquals(1, p.padX, 1e-9);
        assertEquals(157 / 315.0, p.padY, 1e-9);
        assertEquals(1.22179, p.gx, 1e-9);
        assertEquals(-1.22179, p.gy, 1e-9);
        assertFalse(VrPacket.gear(gear(0, 0, 0, 0, 0, 0)).touching);
        assertNull(VrPacket.gear(new byte[20]));
        assertNull(VrPacket.gear(null));
    }

    private static void set(byte[] b, int from, int n, int v) {
        for (int i = 0; i < n; i++) {
            if ((v >> (n - 1 - i) & 1) != 0) {
                b[(from + i) / 8] |= (byte) (0x80 >> ((from + i) % 8));
            }
        }
    }

    @Test
    public void daydream() {
        byte[] b = new byte[20];
        set(b, 92, 13, 100);                 // gyro x
        set(b, 105, 13, 8192 - 100);         // gyro y, negative
        set(b, 131, 8, 255);                 // touch x
        set(b, 139, 8, 51);                  // touch y
        b[18] |= 1 | 4 | 8;                  // click, App, a volume button (not mapped)
        VrPacket p = VrPacket.daydream(b);
        assertEquals(VrPacket.CLICK | VrPacket.BACK, p.buttons);
        assertEquals(1, p.padX, 1e-9);
        assertEquals(0.2, p.padY, 1e-9);
        assertEquals(100 * Math.PI / 180 * 2048 / 4095, p.gx, 1e-9);
        assertEquals(-p.gx, p.gy, 1e-9);
        assertNull(VrPacket.daydream(new byte[19]));
        // the published field boundaries: the touch's x is the low 5 bits of byte 16 and the top 3 of byte 17
        byte[] c = new byte[20];
        c[16] = 0x1f;
        c[17] = (byte) 0xe0;
        assertEquals(1, VrPacket.daydream(c).padX, 1e-9);
    }

    @Test
    public void theYawIsAboutGravityWhicheverWayTheSensorSits() {
        VrPacket p = VrPacket.gear(gear(0, 0, 0, 0, 0, 500));      // gravity along z, turning about z
        assertEquals(500 * 0.00122179, p.yawRate(0), 1e-9);
    }
}
