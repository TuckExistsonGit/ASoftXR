package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;

import org.junit.Test;

/**
 * visionOS's head pose out of the phone's rotation sensor. The phone is described here the way it is held (which way its picture
 * faces, tilted and rolled how, the display turned how), in Android's world (x east, y north, z up); the sensor's quaternion is
 * made from that, and what comes out is checked against the guest's head axes (x right, y up, the head looking along -z).
 */
public class HostedHeadPoseTest {
    private static final int ROT_0 = 0, ROT_90 = 1, ROT_180 = 2, ROT_270 = 3;          // Surface.ROTATION_*
    private static final double TOL = 2e-5;

    // -- the phone in the hand

    private static double[] mix(double a, double[] u, double b, double[] v) {
        return new double[] {a * u[0] + b * v[0], a * u[1] + b * v[1], a * u[2] + b * v[2]};
    }

    /**
     * The sensor's (x, y, z, w) for a phone whose user faces @heading (degrees, to the left of north), with the picture tilted up
     * by @up, rolled counter-clockwise by @roll as the user sees it, on a display rotated @rotation.
     */
    private static float[] held(double heading, double up, double roll, int rotation) {
        double h = Math.toRadians(heading), a = Math.toRadians(up), r = Math.toRadians(roll);
        double[] forward = {-Math.sin(h), Math.cos(h), 0}, right = {Math.cos(h), Math.sin(h), 0}, sky = {0, 0, 1};
        double[] f = mix(Math.cos(a), forward, Math.sin(a), sky), u = mix(-Math.sin(a), forward, Math.cos(a), sky);
        double[] dx = mix(Math.cos(r), right, Math.sin(r), u), dy = mix(-Math.sin(r), right, Math.cos(r), u);
        double[] dz = mix(-1, f, 0, f);
        double[] x, y;
        switch (rotation) {
            case ROT_90:        // turned with the phone's top to the user's left: its top edge is the picture's left
                x = dy;
                y = mix(-1, dx, 0, dx);
                break;
            case ROT_180:
                x = mix(-1, dx, 0, dx);
                y = mix(-1, dy, 0, dy);
                break;
            case ROT_270:       // its top to the user's right
                x = mix(-1, dy, 0, dy);
                y = dx;
                break;
            default:
                x = dx;
                y = dy;
        }
        return quaternion(x, y, dz);
    }

    /** The quaternion (x, y, z, w) of the rotation whose columns (the device's axes in the world) are these. */
    private static float[] quaternion(double[] x, double[] y, double[] z) {
        double m00 = x[0], m10 = x[1], m20 = x[2], m01 = y[0], m11 = y[1], m21 = y[2], m02 = z[0], m12 = z[1], m22 = z[2];
        double qw, qx, qy, qz, t = m00 + m11 + m22;
        if (t > 0) {
            double s = 2 * Math.sqrt(t + 1);
            qw = s / 4;
            qx = (m21 - m12) / s;
            qy = (m02 - m20) / s;
            qz = (m10 - m01) / s;
        } else if (m00 > m11 && m00 > m22) {
            double s = 2 * Math.sqrt(1 + m00 - m11 - m22);
            qw = (m21 - m12) / s;
            qx = s / 4;
            qy = (m01 + m10) / s;
            qz = (m02 + m20) / s;
        } else if (m11 > m22) {
            double s = 2 * Math.sqrt(1 + m11 - m00 - m22);
            qw = (m02 - m20) / s;
            qx = (m01 + m10) / s;
            qy = s / 4;
            qz = (m12 + m21) / s;
        } else {
            double s = 2 * Math.sqrt(1 + m22 - m00 - m11);
            qw = (m10 - m01) / s;
            qx = (m02 + m20) / s;
            qy = (m12 + m21) / s;
            qz = s / 4;
        }
        return new float[] {(float) qx, (float) qy, (float) qz, (float) qw};
    }

    private static void feed(HostedHeadPose p, float[] q, int rotation) {
        assertTrue(p.sample(q[0], q[1], q[2], q[3], rotation));
        assertEquals("normalised", 1, Math.sqrt(p.w * p.w + p.x * p.x + p.y * p.y + p.z * p.z), 1e-9);
    }

    private static void at(HostedHeadPose p, double heading, double up, double roll, int rotation) {
        feed(p, held(heading, up, roll, rotation), rotation);
    }

    /** The pose is the turn (w, x, y, z), or the same with every sign turned. */
    private static void assertTurn(String what, HostedHeadPose p, double w, double x, double y, double z) {
        double s = p.w * w + p.x * x + p.y * y + p.z * z < 0 ? -1 : 1;
        String got = what + ": got " + Arrays.toString(new double[] {p.w, p.x, p.y, p.z});
        assertEquals(got, w, s * p.w, TOL);
        assertEquals(got, x, s * p.x, TOL);
        assertEquals(got, y, s * p.y, TOL);
        assertEquals(got, z, s * p.z, TOL);
    }

    private static double half(double degrees, boolean cos) {
        double a = Math.toRadians(degrees) / 2;
        return cos ? Math.cos(a) : Math.sin(a);
    }

    private static void assertIdentity(String what, HostedHeadPose p) {
        assertTurn(what, p, 1, 0, 0, 0);
    }

    private static void assertYaw(String what, HostedHeadPose p, double deg) {
        assertTurn(what, p, half(deg, true), 0, half(deg, false), 0);
    }

    private static void assertPitch(String what, HostedHeadPose p, double deg) {
        assertTurn(what, p, half(deg, true), half(deg, false), 0, 0);
    }

    private static void assertRoll(String what, HostedHeadPose p, double deg) {
        assertTurn(what, p, half(deg, true), 0, 0, half(deg, false));
    }

    // -- the axes

    @Test
    public void uprightAtAnyHeadingIsStraightAheadInEveryDisplayRotation() {
        for (int rot = 0; rot < 4; rot++) {
            for (int heading : new int[] {0, 37, 90, 180, -135}) {
                HostedHeadPose p = new HostedHeadPose();
                at(p, heading, 0, 0, rot);
                assertIdentity("rotation " + rot + " heading " + heading, p);
                assertTrue("the first pose's w is not negative", p.w > 0);
            }
        }
    }

    @Test
    public void turningLeftTiltingUpAndRollingAreYawPitchAndRoll() {
        for (int rot = 0; rot < 4; rot++) {
            for (int heading : new int[] {0, 75, 180, -100}) {
                String w = "rotation " + rot + " heading " + heading;
                HostedHeadPose p = new HostedHeadPose();
                at(p, heading, 0, 0, rot);
                at(p, heading + 30, 0, 0, rot);
                assertYaw(w + ", 30 to the left", p, 30);
                assertEquals(Math.cos(Math.toRadians(15)), p.w, TOL);
                assertEquals(Math.sin(Math.toRadians(15)), p.y, TOL);
                at(p, heading - 50, 0, 0, rot);
                assertYaw(w + ", 50 to the right", p, -50);
                at(p, heading, 20, 0, rot);
                assertPitch(w + ", 20 up", p, 20);
                at(p, heading, -35, 0, rot);
                assertPitch(w + ", 35 down", p, -35);
                at(p, heading, 0, 25, rot);
                assertRoll(w + ", rolled 25 counter-clockwise", p, 25);
            }
        }
    }

    @Test
    public void bothLandscapesGiveTheSameAnswerForTheSameView() {
        float[] a = held(20, -10, 5, ROT_90), b = held(20, -10, 5, ROT_270);
        assertTrue("two different ways to hold the phone", Math.abs(a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3]) < 0.01);
        HostedHeadPose p = new HostedHeadPose(), q = new HostedHeadPose();
        feed(p, a, ROT_90);
        feed(q, b, ROT_270);
        assertTurn("the same view", q, p.w, p.x, p.y, p.z);
        // the phone turned from one landscape to the other while it runs: the view stays
        feed(p, b, ROT_270);
        assertTurn("after the flip", p, q.w, q.x, q.y, q.z);
    }

    @Test
    public void theRotationVectorsOwnAxes() {
        // no recentre to hide behind after the first sample: device identity is flat on the table, top to the north (rotation 0),
        // and a quarter turn of the device about the world's up (z) must come out as a yaw about y
        HostedHeadPose p = new HostedHeadPose();
        float s = (float) Math.sin(Math.PI / 4);
        assertTrue(p.sample(s, 0, 0, s, ROT_0));            // +90 about east: upright, the picture faces south, looking north
        assertIdentity("upright", p);
        // the same, then +90 about up: q = (90 about z) * (90 about x)
        assertTrue(p.sample(0.5f, 0.5f, 0.5f, 0.5f, ROT_0));
        assertYaw("looking west", p, 90);
    }

    // -- recentre

    @Test
    public void howeverThePhoneIsHeldIsStraightAheadAndTheHorizonStaysLevel() {
        for (int rot : new int[] {ROT_90, ROT_270}) {
            HostedHeadPose p = new HostedHeadPose();
            at(p, 40, -25, 0, rot);
            assertIdentity("held 25 degrees down", p);
            // a turn of the body is a yaw about the vertical, not about an axis tilted with the phone
            at(p, 70, -25, 0, rot);
            assertYaw("turned 30 left, still held down", p, 30);
            at(p, 40, -5, 0, rot);
            assertPitch("20 up from how it was held", p, 20);
            // the roll is never taken out
            p.recentre();
            at(p, 10, 15, 10, rot);
            assertRoll("recentred while rolled 10", p, 10);
            at(p, -20, 15, 10, rot);
            // yaw -30 and roll 10: Ry(-30) Rz(10)
            assertTurn("turned right, rolled", p, half(-30, true) * half(10, true), half(-30, false) * half(10, false),
                    half(-30, false) * half(10, true), half(-30, true) * half(10, false));
        }
    }

    @Test
    public void thePitchTakenOutStopsAtSixtyDegrees() {
        HostedHeadPose p = new HostedHeadPose();
        at(p, 0, -80, 0, ROT_90);
        assertPitch("80 down: 60 taken out", p, -20);
        p.recentre();
        at(p, 0, 75, 0, ROT_90);
        assertPitch("75 up: 60 taken out", p, 15);
    }

    // -- near the vertical

    @Test
    public void aStartFlatOnATableIsNoNanAndFacesTheTopOfThePicture() {
        HostedHeadPose p = new HostedHeadPose();
        assertTrue(p.sample(0, 0, 0, 1, ROT_0));                 // exactly flat, screen up: looking straight down
        assertPitch("looking down, 60 taken out", p, -30);
        at(p, 0, 0, 0, ROT_0);                                   // lifted upright, facing where the top pointed
        assertPitch("upright: 60 above the start", p, 60);
        HostedHeadPose q = new HostedHeadPose();
        assertTrue(q.sample(0, 1, 0, 0, ROT_0));                 // flat, screen down: looking straight up
        assertPitch("looking up, 60 taken out", q, 30);
        for (int rot = 0; rot < 4; rot++) {
            for (int up : new int[] {-90, 90}) {
                HostedHeadPose r = new HostedHeadPose();
                at(r, 120, up, 0, rot);
                assertPitch("vertical start " + up + " rotation " + rot, r, up > 0 ? 30 : -30);
                at(r, 150, up > 0 ? 60 : -60, 0, rot);
                assertTurn("then turned 30 left " + rot + " " + up, r, half(30, true), 0, half(30, false), 0);
            }
        }
    }

    @Test
    public void lookingThroughTheVerticalDoesNotJump() {
        for (int rot : new int[] {ROT_90, ROT_270}) {
            for (int end : new int[] {105, -105}) {
                HostedHeadPose p = new HostedHeadPose();
                at(p, 55, 0, 0, rot);
                int step = end > 0 ? 1 : -1;
                for (int a = 0; a != end; a += step) {
                    at(p, 55, a, 0, rot);
                    assertPitch("up to " + a, p, a);
                }
                for (int a = end; a != 0; a -= step) {
                    at(p, 55, a, 0, rot);
                    assertPitch("back through " + a, p, a);
                }
            }
        }
    }

    @Test
    public void aRolledPhoneHeldTiltedMovesSmoothlyThroughTheVertical() {
        for (double roll : new double[] {-25, 8, 25}) {
            for (double start : new double[] {-50, 0, 55}) {
                HostedHeadPose p = new HostedHeadPose();
                at(p, 0, start, roll, ROT_90);
                double[] last = {p.w, p.x, p.y, p.z};
                for (double a = start; a <= 100; a += 1) {
                    at(p, 0, a, roll, ROT_90);
                    last = step(p, last, 6, "roll " + roll + " from " + start + " at " + a);
                }
                for (double a = 100; a >= -100; a -= 1) {
                    at(p, 0, a, roll, ROT_90);
                    last = step(p, last, 6, "roll " + roll + " from " + start + " down at " + a);
                }
            }
        }
    }

    /** The turn since @last is under @max degrees and its sign is kept; gives the pose now. */
    private static double[] step(HostedHeadPose p, double[] last, double max, String what) {
        double dot = p.w * last[0] + p.x * last[1] + p.y * last[2] + p.z * last[3];
        assertTrue(what + ": sign", dot > 0);
        double angle = Math.toDegrees(2 * Math.acos(Math.min(1, dot)));
        assertTrue(what + ": " + angle + " degrees in one step", angle < max);
        return new double[] {p.w, p.x, p.y, p.z};
    }

    // -- the sign, the input, the numbers

    @Test
    public void theSignFollowsTheSampleBefore() {
        HostedHeadPose p = new HostedHeadPose();
        at(p, 0, 0, 0, ROT_90);
        double[] last = {p.w, p.x, p.y, p.z};
        double least = 1;
        for (int h = 5; h <= 720; h += 5) {
            at(p, h, 0, 0, ROT_90);
            last = step(p, last, 5.1, "heading " + h);
            least = Math.min(least, p.w);
        }
        assertTrue("past a half turn w goes negative instead of the sign jumping", least < -0.99);
        // the sensor's q and -q are one turn
        float[] q = held(30, 5, 0, ROT_90);
        feed(p, q, ROT_90);
        double w = p.w, y = p.y;
        assertTrue(p.sample(-q[0], -q[1], -q[2], -q[3], ROT_90));
        assertEquals(w, p.w, 1e-12);
        assertEquals(y, p.y, 1e-12);
    }

    @Test
    public void aSampleThatIsNoRotationKeepsThePose() {
        HostedHeadPose p = new HostedHeadPose();
        at(p, 0, 0, 0, ROT_90);
        at(p, 30, 0, 0, ROT_90);
        assertFalse(p.sample(Float.NaN, 0, 0, 1, ROT_90));
        assertFalse(p.sample(0, 0, 0, 0, ROT_90));
        assertFalse(p.sample(Float.POSITIVE_INFINITY, 0, 0, 1, ROT_90));
        assertYaw("unchanged", p, 30);
    }

    @Test
    public void aRotationVectorWithoutItsScalar() {
        assertEquals(Math.sqrt(0.5), HostedHeadPose.scalar((float) Math.sqrt(0.5), 0, 0), 1e-6);
        assertEquals(0, HostedHeadPose.scalar(1, 0.1f, 0), 0);
    }

    @Test
    public void fixedPointAndTheMessage() {
        assertEquals(65536, HostedHeadPose.fixed(1));
        assertEquals(-65536, HostedHeadPose.fixed(-1));
        assertEquals(63303, HostedHeadPose.fixed(Math.cos(Math.toRadians(15))));
        assertEquals(16962, HostedHeadPose.fixed(Math.sin(Math.toRadians(15))));
        assertEquals(-16962, HostedHeadPose.fixed(-Math.sin(Math.toRadians(15))));
        byte[] m = new byte[HostedInputLink.POSE_BYTES];
        Arrays.fill(m, (byte) 0x55);
        HostedInputLink.encodePose(m, 63303, -1, 16962, -65536);
        assertEquals(24, m.length);
        assertArrayEquals(new byte[] {'X', 'H', 'P', '1',
                0x47, (byte) 0xf7, 0, 0,                                     // w 63303
                (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,          // x -1
                0x42, 0x42, 0, 0,                                            // y 16962
                0, 0, (byte) 0xff, (byte) 0xff,                              // z -65536
                0, 0, 0, 0}, m);
    }

    @Test
    public void onlyTheNewestUnsentPoseIsKept() {
        HostedInputLink.PoseSlot slot = new HostedInputLink.PoseSlot();
        byte[] out = new byte[HostedInputLink.POSE_BYTES], want = new byte[HostedInputLink.POSE_BYTES];
        assertEquals("nothing waits", 0, slot.take(out));
        assertTrue("the first asks for a send", slot.put(1, 2, 3, 4));
        for (int i = 0; i < 1000; i++) {
            assertFalse("a later one asks for none", slot.put(i, i, i, i));
        }
        assertFalse(slot.put(65536, 0, 0, 0));
        assertEquals(HostedInputLink.POSE_BYTES, slot.take(out));
        HostedInputLink.encodePose(want, 65536, 0, 0, 0);
        assertArrayEquals(want, out);
        assertEquals(0, slot.take(out));
        assertTrue("after a send the next asks again", slot.put(5, 6, 7, 8));
    }

    @Test
    public void theBarWithTheHeadButtonFitsALandscapePhone() {
        // handle, Home, side, head, touch lock, pin, off
        assertEquals(314, HostedBar.heightDp(7));
        assertTrue(HostedBar.heightDp(7) <= 360);
    }

    // -- a controller's turn of the view (PadTurn)

    /** With no turn the pose is the one it was; a turn is added to the heading without a step, and a recentre keeps it. */
    @Test
    public void aControllersTiltRaisesTheView() {
        HostedHeadPose plain = new HostedHeadPose(), tilted = new HostedHeadPose();
        float[] held = held(30, 10, 0, ROT_90);
        assertTrue(plain.sample(held[0], held[1], held[2], held[3], ROT_90));
        assertTrue(tilted.sample(held[0], held[1], held[2], held[3], ROT_90));
        tilted.lookPitch = Math.toRadians(20);
        assertTrue(tilted.sample(held[0], held[1], held[2], held[3], ROT_90));
        double[] ahead = PadTurn.quaternion(0, Math.toRadians(20));    // straight ahead was level and north: now 20 up
        assertArrayEquals(ahead, new double[] {tilted.w, tilted.x, tilted.y, tilted.z}, 1e-6);
        tilted.look = Math.toRadians(90);
        assertTrue(tilted.sample(held[0], held[1], held[2], held[3], ROT_90));
        assertArrayEquals(PadTurn.quaternion(Math.toRadians(90), Math.toRadians(20)),
                new double[] {tilted.w, tilted.x, tilted.y, tilted.z}, 1e-6);
    }

    @Test
    public void aControllersTurnIsAddedToTheHeading() {
        HostedHeadPose plain = new HostedHeadPose(), turned = new HostedHeadPose();
        float[] first = held(30, 10, 0, ROT_90), later = held(50, 10, 0, ROT_90);
        for (HostedHeadPose p : new HostedHeadPose[] {plain, turned}) {
            assertTrue(p.sample(first[0], first[1], first[2], first[3], ROT_90));
        }
        turned.look = Math.toRadians(0.5);
        assertTrue(turned.sample(first[0], first[1], first[2], first[3], ROT_90));
        assertTrue(plain.sample(first[0], first[1], first[2], first[3], ROT_90));
        // half a degree of turn moves the quaternion by half a degree, no more
        assertEquals(Math.cos(Math.toRadians(0.25)), Math.abs(plain.w * turned.w + plain.x * turned.x + plain.y * turned.y
                + plain.z * turned.z), 1e-6);
        turned.look = Math.toRadians(90);
        assertTrue(turned.sample(later[0], later[1], later[2], later[3], ROT_90));
        assertTrue(plain.sample(later[0], later[1], later[2], later[3], ROT_90));
        // turned = a yaw of 90 degrees on the world's side of the plain pose
        double c = Math.cos(Math.PI / 4);
        double[] want = {c * plain.w - c * plain.y, c * plain.x + c * plain.z, c * plain.y + c * plain.w, c * plain.z - c * plain.x};
        assertArrayEquals(want, new double[] {turned.w, turned.x, turned.y, turned.z}, 1e-9);
        turned.look = 0;
        turned.recentre();
        plain.recentre();
        assertTrue(turned.sample(later[0], later[1], later[2], later[3], ROT_90));
        assertTrue(plain.sample(later[0], later[1], later[2], later[3], ROT_90));
        assertEquals(plain.w, turned.w, 1e-9);
        assertEquals(plain.y, turned.y, 1e-9);
    }
}
