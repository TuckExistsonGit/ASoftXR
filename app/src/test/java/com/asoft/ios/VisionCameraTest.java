package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import org.junit.Test;

/** The phone's camera behind visionOS: the matrix that turns an older picture into the view, the rotation history, the choice of the camera. */
public class VisionCameraTest {
    private static final double F = 721, W = 1920, H = 1440;     // an ultra-wide's: half width 1.33
    private static final double[] LEVEL = {1, 0, 0, 0};

    private static double[] axis(double degrees, double x, double y, double z) {
        double a = Math.toRadians(degrees) / 2, n = Math.sqrt(x * x + y * y + z * z);
        return new double[] {Math.cos(a), Math.sin(a) * x / n, Math.sin(a) * y / n, Math.sin(a) * z / n};
    }

    private static double[] times(double[] a, double[] b) {
        return new double[] {a[0] * b[0] - a[1] * b[1] - a[2] * b[2] - a[3] * b[3], a[0] * b[1] + a[1] * b[0] + a[2] * b[3] - a[3] * b[2],
                a[0] * b[2] - a[1] * b[3] + a[2] * b[0] + a[3] * b[1], a[0] * b[3] + a[1] * b[2] - a[2] * b[1] + a[3] * b[0]};
    }

    /** v turned by q (world from device), or back (device from world) with @back; written apart from the class under test. */
    private static double[] turn(double[] q, double[] v, boolean back) {
        double[] c = {q[0], -q[1], -q[2], -q[3]}, p = {0, v[0], v[1], v[2]};
        double[] r = back ? times(times(c, p), q) : times(times(q, p), c);
        return new double[] {r[1], r[2], r[3]};
    }

    private static double[] apply(double[] m, double x, double y) {
        double w = m[6] * x + m[7] * y + m[8];
        return new double[] {(m[0] * x + m[1] * y + m[2]) / w, (m[3] * x + m[4] * y + m[5]) / w, w};
    }

    @Test
    public void aPointOfTheWorldIsFoundInThePictureWhateverTurnedBetween() {
        Random r = new Random(7);
        // the display's right and up in the device's axes, for ROTATION_0, 90, 180, 270
        double[][] right = {{1, 0}, {0, -1}, {-1, 0}, {0, 1}}, up = {{0, 1}, {1, 0}, {0, -1}, {-1, 0}};
        int seen = 0;
        for (int i = 0; i < 2000; i++) {
            int rotation = r.nextInt(4);
            double[] shown = axis(r.nextDouble() * 360, r.nextGaussian(), r.nextGaussian(), r.nextGaussian());
            double[] taken = times(shown, axis(r.nextDouble() * 12, r.nextGaussian(), r.nextGaussian(), r.nextGaussian()));
            double nx = r.nextDouble() * 2 - 1, ny = r.nextDouble() * 2 - 1, tx = 1, ty = 0.5625;
            // the view's ray in the world, then in the device as it was when the picture was taken
            double[] ray = {right[rotation][0] * tx * nx + up[rotation][0] * ty * ny, right[rotation][1] * tx * nx + up[rotation][1] * ty * ny, -1};
            double[] then = turn(taken, turn(shown, ray, false), true);
            if (then[2] > -0.1) {
                continue;
            }
            // a sensor turned by 90: its columns run down the upright phone (device -y), its rows to the left (device -x)
            double u = (W / 2 + F * -then[1] / -then[2]) / W, v = (H / 2 + F * -then[0] / -then[2]) / H;
            double[] m = new double[9];
            VisionCameraWarp.matrix(m, tx, ty, shown, taken, rotation, 90, F, F, W / 2, H / 2, W, H);
            double[] at = apply(m, nx, ny);
            assertEquals(u, at[0], 1e-9);
            assertEquals(v, at[1], 1e-9);
            assertTrue(at[2] > 0);
            seen++;
        }
        assertTrue(seen > 1500);
    }

    @Test
    public void landscapeWithNoTurnIsUprightAndCentred() {
        double[] m = new double[9];
        VisionCameraWarp.matrix(m, 1, 0.5625, LEVEL, LEVEL, 1, 90, F, F, W / 2, H / 2, W, H);
        assertArrayEquals(new double[] {0.5, 0.5, 1}, apply(m, 0, 0), 1e-12);
        assertEquals(0.5 + F / W, apply(m, 1, 0)[0], 1e-12);            // the view's right is the buffer's right
        assertEquals(0.5 - 0.5625 * F / H, apply(m, 0, 1)[1], 1e-12);    // and its top the buffer's top
        // held the other way round the buffer is upside down
        VisionCameraWarp.matrix(m, 1, 0.5625, LEVEL, LEVEL, 3, 90, F, F, W / 2, H / 2, W, H);
        assertEquals(0.5 - F / W, apply(m, 1, 0)[0], 1e-12);
    }

    @Test
    public void aTurnToTheLeftAfterThePictureLooksIntoItsLeft() {
        double[] m = new double[9];
        // landscape: the display's up is the device's +x; a turn about it by +5 degrees looks to the left
        VisionCameraWarp.matrix(m, 1, 0.5625, axis(5, 1, 0, 0), LEVEL, 1, 90, F, F, W / 2, H / 2, W, H);
        assertEquals(0.5 - F * Math.tan(Math.toRadians(5)) / W, apply(m, 0, 0)[0], 1e-9);
        assertEquals(0.5, apply(m, 0, 0)[1], 1e-9);
    }

    @Test
    public void behindTheCameraIsNoPoint() {
        double[] m = new double[9];
        VisionCameraWarp.matrix(m, 1, 0.5625, axis(180, 1, 0, 0), LEVEL, 1, 90, F, F, W / 2, H / 2, W, H);
        assertTrue(apply(m, 0, 0)[2] < 0);
    }

    @Test
    public void historyFindsTheTurnBetweenTwoSamples() {
        VisionCameraWarp.History h = new VisionCameraWarp.History();
        double[] q = new double[4];
        assertFalse(h.at(5, q));
        for (int i = 0; i <= 300; i++) {
            double[] a = axis(i * 0.5, 0, 1, 0);
            double sign = i % 2 == 0 ? 1 : -1;          // q and -q are the same turn: a sensor may give either
            h.add(1_000_000L * 5 * i, sign * a[0], sign * a[1], sign * a[2], sign * a[3]);
        }
        h.add(3, 1, 0, 0, 0);                           // older than the newest: dropped
        h.add(1_000_000L * 5 * 301, Double.NaN, 0, 0, 0);
        assertTrue(h.at(1_000_000L * 5 * 290 + 2_500_000L, q));
        double[] want = axis(145.25, 0, 1, 0);
        assertEquals(1, Math.abs(q[0] * want[0] + q[2] * want[2]), 1e-9);
        assertTrue(h.at(Long.MAX_VALUE, q));
        want = axis(150, 0, 1, 0);
        assertEquals(1, Math.abs(q[0] * want[0] + q[2] * want[2]), 1e-12);
        assertTrue(h.at(0, q));                         // before the oldest kept: the oldest
        want = axis((300 - 127) * 0.5, 0, 1, 0);
        assertEquals(1, Math.abs(q[0] * want[0] + q[2] * want[2]), 1e-12);
    }

    @Test
    public void tuneTakesWhatItKnows() {
        VisionCameraWarp.Tune t = VisionCameraWarp.Tune.of(" lag=45 zoom=0.97\nmid=x else=3 lagg=1 mid=900 ");
        assertEquals(45, t.lagMs, 0);
        assertEquals(12, t.midMs, 0);
        assertEquals(0.97, t.zoom, 0);
        assertEquals(30, VisionCameraWarp.Tune.of(null).lagMs, 0);
    }

    private static VisionCameraPick.Lens lens(String id, boolean back, double focal, double w, double h, int pw, int ph, int[]... sizes) {
        VisionCameraPick.Lens l = new VisionCameraPick.Lens();
        l.id = id;
        l.back = back;
        l.orientation = 90;
        l.focalMm = focal;
        l.sensorWmm = w;
        l.sensorHmm = h;
        l.pixelW = l.activeW = pw;
        l.pixelH = l.activeH = ph;
        l.sizes = sizes;
        l.rates = new int[][] {{15, 15}, {24, 24}, {15, 30}, {30, 30}, {15, 60}, {60, 60}};
        return l;
    }

    @Test
    public void theUltraWideFillsTheViewAndTheMainCameraDoesNot() {
        int[][] sizes = {{4000, 3000}, {1920, 1440}, {1920, 1080}, {1440, 1080}, {1088, 1088}, {1280, 720}};
        VisionCameraPick.Lens wide = lens("0", true, 6.3, 9.14, 6.86, 4080, 3060, sizes), front = lens("1", false, 2.0, 5.6, 4.2, 4000, 3000, sizes),
                ultra = lens("2", true, 2.2, 5.6, 4.2, 4000, 3000, sizes);
        List<VisionCameraPick.Lens> all = Arrays.asList(wide, front, ultra);
        VisionCameraPick.Choice c = VisionCameraPick.choose(all, VisionCameraWarp.GUEST_TAN_X);
        assertSame(ultra, c.lens);
        assertArrayEquals(new int[] {1920, 1440}, new int[] {c.width, c.height});
        assertArrayEquals(new int[] {30, 30}, c.rate);
        assertEquals(5.6 / 2 / 2.2, c.tanX(), 1e-9);
        assertEquals(960, c.cx, 0);
        assertEquals(720, c.cy, 0);
        // with no camera wide enough: the widest there is
        assertSame(wide, VisionCameraPick.choose(Arrays.asList(front, wide), 1).lens);
        // of two that fill the view, the one that wastes less of its pixels
        VisionCameraPick.Lens wider = lens("3", true, 1.6, 5.6, 4.2, 4000, 3000, sizes);
        assertSame(ultra, VisionCameraPick.choose(Arrays.asList(wider, ultra), 1).lens);
        assertNull(VisionCameraPick.choose(Collections.singletonList(front), 1));
    }

    @Test
    public void intrinsicsAreTakenWhenTheyFitTheLens() {
        int[][] sizes = {{1920, 1080}};
        VisionCameraPick.Lens l = lens("2", true, 2.2, 5.6, 4.2, 4000, 3000, sizes);
        l.intrinsics = new float[] {1600, 1601, 2010, 1490, 0};
        VisionCameraPick.Choice c = VisionCameraPick.choose(Collections.singletonList(l), 1);
        assertEquals(1600 * 0.48, c.fx, 1e-6);
        assertEquals(960 + 10 * 0.48, c.cx, 1e-6);
        assertEquals(540 - 10 * 0.48, c.cy, 1e-6);
        l.intrinsics = new float[] {0, 0, 0, 0, 0};       // a phone that has the key and nothing in it
        assertEquals(2.2 / 5.6 * 4000 * 0.48, VisionCameraPick.choose(Collections.singletonList(l), 1).fx, 1e-6);
        l.intrinsics = new float[] {3000, 3000, 2000, 1500, 0};     // of another array
        c = VisionCameraPick.choose(Collections.singletonList(l), 1);
        assertEquals(2.2 / 5.6 * 4000 * 0.48, c.fx, 1e-6);
        assertEquals(960, c.cx, 0);
    }

    @Test
    public void theBootWordIsASettingOfItsOwn() {
        List<String> cmd = HostedRun.joinBootArgsAdd(HostedRun.command(HostedSystem.VISIONOS, "/e", new java.io.File("/f/image"), new java.io.File("/f/data"),
                new java.io.File("/f/session"), 6144, Collections.singletonList(HostedRun.CAMERA_ROOM), false));
        int n = 0;
        for (String a : cmd) {
            if (a.startsWith("boot-args-add=")) {
                n++;
                assertTrue(Arrays.asList(a.substring("boot-args-add=".length()).split(" ")).containsAll(Arrays.asList("asoft-cam=1", "asoft-headpose-live=1")));
            }
        }
        assertEquals(1, n);
        assertFalse(String.join(" ", HostedRun.command(HostedSystem.VISIONOS, "/e", new java.io.File("/f/image"), new java.io.File("/f/data"),
                new java.io.File("/f/session"), 6144, Collections.<String>emptyList(), false)).contains("asoft-cam"));
    }
}
