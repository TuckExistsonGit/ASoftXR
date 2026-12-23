package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Random;

import org.junit.Test;

/**
 * The walking mode's position. A person with the phone is simulated: the true place and heading at every moment, the rotation sensor
 * (100 a second, its own heading, with drift) and ARCore (30 a second, 50 ms late, another heading, another origin); what comes out is
 * compared with the truth at the moment of each sensor sample.
 */
public class HostedWalkTest {
    private static final double DEG = Math.PI / 180;
    private static final long MS = 1_000_000L;

    /** The truth at a time (seconds): {x, y, z, heading to the left in radians, pitch up}. y up, heading 0 looks along -z. */
    private interface Truth {
        double[] at(double t);
    }

    private static double[] mul(double[] p, double[] q) {
        return new double[] {p[0] * q[0] - p[1] * q[1] - p[2] * q[2] - p[3] * q[3], p[0] * q[1] + p[1] * q[0] + p[2] * q[3] - p[3] * q[2],
                p[0] * q[2] - p[1] * q[3] + p[2] * q[0] + p[3] * q[1], p[0] * q[3] + p[1] * q[2] - p[2] * q[1] + p[3] * q[0]};
    }

    private static double[] about(int axis, double a) {
        double[] q = {Math.cos(a / 2), 0, 0, 0};
        q[1 + axis] = Math.sin(a / 2);
        return q;
    }

    /** One run: the clock, the two sources and what comes out. The phone is upright in portrait. */
    private static final class Run {
        final HostedWalk walk = new HostedWalk();
        final HostedHeadPose pose = new HostedHeadPose();
        final Truth truth;
        double sensorHeading = 40 * DEG, drift, arHeading = -115 * DEG, arX = 3, arY = -0.4, arZ = 7, noise;
        long late = 50 * MS, skew;
        boolean camera = true, tracking = true;
        long now = 5_000_000_000L, begin = now;
        double worst, sum, held, step, x, y, z;
        int n;
        final double[] last = new double[3];
        final java.util.ArrayDeque<double[]> coming = new java.util.ArrayDeque<>();
        final Random random = new Random(1);

        Run(Truth t) {
            truth = t;
        }

        double seconds() {
            return (now - begin) * 1e-9;
        }

        /** Runs for @s seconds; @from: errors count from that second of the whole run on. */
        Run go(double s, double from) {
            long end = now + Math.round(s * 1e9);
            for (; now < end; now += MS) {
                long ms = (now - begin) / MS;
                if (ms % 100 == 0 || ms % 100 == 33 || ms % 100 == 67) {
                    double[] p = truth.at(seconds());
                    double c = Math.cos(arHeading), k = Math.sin(arHeading);
                    double[] q = mul(about(1, arHeading + p[3]), about(0, p[4]));
                    coming.add(new double[] {now, q[0], q[1], q[2], q[3], p[0] * c + p[2] * k + arX + noise * random.nextGaussian(),
                            p[1] + arY + noise * random.nextGaussian(), -p[0] * k + p[2] * c + arZ + noise * random.nextGaussian()});
                }
                while (!coming.isEmpty() && coming.peek()[0] + late <= now) {
                    double[] a = coming.remove();
                    if (camera && tracking) {
                        walk.camera((long) a[0] + skew, a[1], a[2], a[3], a[4], a[5], a[6], a[7]);
                    } else if (camera) {
                        walk.lost();
                    }
                }
                if (ms % 10 == 0) {
                    sample(from);
                }
            }
            return this;
        }

        private void sample(double from) {
            double[] p = truth.at(seconds());
            // Q_WORLD^-1 * (heading, pitch): what the sensor says of the upright phone
            double[] q = mul(about(0, 90 * DEG), mul(about(1, sensorHeading + drift * seconds() + p[3]), about(0, p[4])));
            walk.sensor(now, (float) q[1], (float) q[2], (float) q[3], (float) q[0]);
            pose.turn = walk.turn();
            assertTrue(pose.sample((float) q[1], (float) q[2], (float) q[3], (float) q[0], 0));
            walk.at(now, pose.straight());
            x = walk.x;
            y = walk.y;
            z = walk.z;
            step = Math.max(step, n == 0 ? 0 : Math.sqrt(sq(x - last[0]) + sq(y - last[1]) + sq(z - last[2])));
            last[0] = x;
            last[1] = y;
            last[2] = z;
            n++;
            if (seconds() >= from) {
                double e = sq(x - p[0]) + sq(y - p[1]) + sq(z - p[2]);
                worst = Math.max(worst, Math.sqrt(e));
                sum += e;
                double[] old = truth.at(seconds() - 0.05 - (seconds() % 0.0333));
                held += sq(old[0] - p[0]) + sq(old[1] - p[1]) + sq(old[2] - p[2]);
                counted++;
            }
        }

        int counted;

        double rms() {
            return Math.sqrt(sum / counted);
        }

        /** The heading that goes out, degrees to the left of straight ahead. */
        double heading() {
            return 2 * Math.atan2(pose.y, pose.w) / DEG;
        }
    }

    private static double sq(double v) {
        return v * v;
    }

    private static double ease(double t, double from, double to) {
        double u = Math.max(0, Math.min(1, (t - from) / (to - from)));
        return u * u * (3 - 2 * u);
    }

    private static Truth still() {
        return t -> new double[5];
    }

    @Test
    public void standingStillIsZero() {
        Run r = new Run(still());
        r.go(3, 0);
        assertTrue("" + r.worst, r.worst < 1e-6);
        assertTrue(r.walk.placed());
        // a millimetre of noise on each axis of every pose: hardly more than that comes out
        r = new Run(still());
        r.noise = 0.001;
        r.go(2, 99);
        double[] mean = new double[3];
        double squares = 0;
        final int n = 2000;
        for (int i = 0; i < n; i++) {
            r.go(0.01, 99);
            mean[0] += r.x / n;
            mean[1] += r.y / n;
            mean[2] += r.z / n;
            squares += (sq(r.x) + sq(r.y) + sq(r.z)) / n;
        }
        double tremble = Math.sqrt((squares - sq(mean[0]) - sq(mean[1]) - sq(mean[2])) / 3);
        System.out.printf("standing, 1 mm of noise an axis: %.2f mm an axis come out%n", 1000 * tremble);
        assertTrue("" + tremble, tremble < 0.0015);
    }

    @Test
    public void theAxesAreTheGuests() {
        // 1 m to the right, then 0.5 m down, then 2 m ahead, whatever the headings of the two worlds
        for (double sensor : new double[] {0, 40, 170, -90}) {
            for (double ar : new double[] {0, -115, 179, 90}) {
                Run r = new Run(t -> new double[] {ease(t, 1, 2), -0.5 * ease(t, 3, 4), -2 * ease(t, 5, 6), 0, 0});
                r.sensorHeading = sensor * DEG;
                r.arHeading = ar * DEG;
                r.go(2.8, 0);
                assertArrayEquals(new double[] {1, 0, 0}, new double[] {r.x, r.y, r.z}, 1e-3);
                r.go(2, 0);
                assertArrayEquals(new double[] {1, -0.5, 0}, new double[] {r.x, r.y, r.z}, 1e-3);
                r.go(2, 0);
                assertArrayEquals(new double[] {1, -0.5, -2}, new double[] {r.x, r.y, r.z}, 1e-3);
                assertEquals(0, r.heading(), 0.01);
            }
        }
    }

    @Test
    public void walkingIsPredictedToTheMomentOfTheRotation() {
        // 1.4 m/s with the up and down (2 a second) and the sideways sway of steps
        Truth walk = t -> {
            double go = Math.max(0, t - 1);
            return new double[] {0.02 * Math.sin(2 * Math.PI * go), 0.025 * Math.sin(4 * Math.PI * go), -1.4 * go, 0, 0};
        };
        Run r = new Run(walk);
        r.noise = 0.0005;
        r.go(9, 2);
        double held = Math.sqrt(r.held / r.counted);
        System.out.printf("walking 1.4 m/s: error rms %.1f mm, worst %.1f mm; the last pose alone: rms %.1f mm%n", 1000 * r.rms(), 1000 * r.worst, 1000 * held);
        assertTrue("rms " + r.rms(), r.rms() < 0.015);
        assertTrue("worst " + r.worst, r.worst < 0.035);
        assertTrue("held " + held, held > 5 * r.rms());
        // 10 ms at 1.4 m/s are 14 mm: no step beyond what the walk itself and its bob make
        assertTrue("step " + r.step, r.step < 0.030);
    }

    @Test
    public void leaningAndCrouchingKeepUp() {
        Truth lean = t -> new double[] {0.3 * ease(t, 1, 1.6), -0.6 * ease(t, 2.5, 3.3), -0.4 * ease(t, 4, 4.5), 0, 0};
        Run r = new Run(lean).go(6, 0);
        System.out.printf("leaning, crouching: error rms %.1f mm, worst %.1f mm, largest step in 10 ms %.1f mm%n", 1000 * r.rms(), 1000 * r.worst, 1000 * r.step);
        assertTrue("worst " + r.worst, r.worst < 0.06);
        assertArrayEquals(new double[] {0.3, -0.6, -0.4}, new double[] {r.x, r.y, r.z}, 1e-3);
    }

    @Test
    public void trackingLostHoldsThePlaceAndTheHeadStillTurns() {
        Truth t = s -> new double[] {0.5 * ease(s, 3, 4), 0, -1 * ease(s, 0.5, 1.5), 60 * DEG * ease(s, 3, 4), 0};
        Run r = new Run(t).go(2.5, 0);
        assertEquals(-1, r.z, 1e-3);
        r.tracking = false;
        r.go(0.2, 9);
        assertFalse(r.walk.placed());
        double x = r.x, y = r.y, z = r.z;
        r.step = 0;
        r.go(2, 9);
        assertArrayEquals(new double[] {x, y, z}, new double[] {r.x, r.y, r.z}, 0);
        assertEquals(0, r.step, 0);
        assertEquals("the sensor goes on", 60, r.heading(), 0.1);
        // found again half a metre to the right: a slide of at most 0.6 m/s, to the true place
        r.tracking = true;
        r.go(0.3, 9);
        assertTrue(r.walk.placed() && r.x < 0.3);
        r.go(2, 9);
        assertArrayEquals(new double[] {0.5, 0, -1}, new double[] {r.x, r.y, r.z}, 2e-3);
        assertTrue("step " + r.step, r.step <= 0.0062);
    }

    @Test
    public void aCameraThatStopsDoesNotCarryTheHeadAway() {
        Run r = new Run(t -> new double[] {0, 0, -t, 0, 0}).go(2, 0);
        double z = r.z;
        r.camera = false;                   // nothing comes any more, not even "lost"
        r.go(3, 9);
        assertTrue("" + (z - r.z), z - r.z < 0.2 && z - r.z > 0);
        double stopped = r.z;
        r.go(1, 9);
        assertEquals(stopped, r.z, 1e-6);
        assertEquals(0.15, HostedWalk.reach(100), 1e-9);
        assertEquals(0.05, HostedWalk.reach(0.05), 0);
        assertEquals(-0.1, HostedWalk.reach(-3), 0);
    }

    @Test
    public void theCameraTakesTheSensorsDriftOut() {
        // the sensor drifts 6 degrees a minute; the phone stands still
        Run r = new Run(still());
        r.drift = 0.1 * DEG;
        r.go(120, 0);
        System.out.printf("drift of 12 degrees in 2 minutes: %.2f degrees left%n", r.heading());
        assertEquals(0, r.heading(), 0.5);
        assertTrue("" + r.worst, r.worst < 1e-3);
        // and without the camera the drift would be there
        assertEquals(-12, r.walk.turn() / DEG, 0.6);
    }

    @Test
    public void aCorrectionOfTheHeadingIsSlow() {
        Run r = new Run(still()).go(2, 0);
        r.arHeading += 25 * DEG;            // ARCore turned its world
        double before = r.heading();
        for (int i = 0; i < 1200; i++) {
            r.go(0.01, 99);
            assertTrue(Math.abs(r.heading() - before) <= 0.1001);
            before = r.heading();
        }
        assertEquals(25, r.heading(), 0.5);
    }

    @Test
    public void turningFastDoesNotSpoilTheHeading() {
        // looking left and right by 60 degrees every 2 s (190 degrees/s at most), the camera's clock wrong by 15 ms
        Truth look = t -> new double[] {0, 0, 0, 60 * DEG * Math.sin(Math.PI * Math.max(0, t - 1)), 0};
        Run r = new Run(look);
        r.skew = 15 * MS;
        double worst = 0;
        for (int i = 0; i < 2000; i++) {
            r.go(0.01, 99);
            worst = Math.max(worst, Math.abs(r.walk.turn() / DEG));
        }
        System.out.printf("camera clock 15 ms wrong, turning 190 degrees/s: heading moved by %.2f degrees at most%n", worst);
        assertTrue("" + worst, worst < 1);
    }

    @Test
    public void theFirstHeadingDoesNotWaitForeverForAStillPhone() {
        Run r = new Run(t -> new double[] {0, 0, 0, 2 * t, 0});
        r.go(0.9, 99);
        assertFalse(r.walk.placed());
        r.go(0.4, 99);
        assertTrue(r.walk.placed());
    }

    @Test
    public void recentreMakesHereZeroOnAllAxesAndTurnsThem() {
        // to (1, -0.4, -2), then a turn to the left by 90 degrees, a recentre there, and 1 m ahead (which is -x)
        Truth t = s -> new double[] {ease(s, 0.5, 1.5) - ease(s, 4, 5), -0.4 * ease(s, 0.5, 1.5), -2 * ease(s, 0.5, 1.5), 90 * DEG * ease(s, 2, 3), 0};
        Run r = new Run(t).go(3.5, 0);
        assertArrayEquals(new double[] {1, -0.4, -2}, new double[] {r.x, r.y, r.z}, 1e-3);
        r.pose.recentre();
        r.walk.recentre();
        r.go(0.02, 99);
        assertArrayEquals(new double[3], new double[] {r.x, r.y, r.z}, 1e-6);
        assertEquals(0, r.heading(), 1e-3);
        r.go(2.5, 99);
        assertArrayEquals(new double[] {0, 0, -1}, new double[] {r.x, r.y, r.z}, 1e-3);
    }

    @Test
    public void aTiltedPhoneStillWalksLevel() {
        // held 40 degrees down, which a recentre takes out of the view: ahead stays ahead on the floor, up stays up
        Run r = new Run(t -> new double[] {0, 0.3 * ease(t, 3, 4), -2 * ease(t, 1, 2), 0, -40 * DEG}).go(5, 0);
        assertArrayEquals(new double[] {0, 0.3, -2}, new double[] {r.x, r.y, r.z}, 1e-3);
        assertEquals(1, r.pose.w, 1e-4);
    }

    @Test
    public void theHeadStaysAboveTheFloorAndWithinTheMessagesRange() {
        Run r = new Run(t -> new double[] {0, -1.8 * ease(t, 1, 3), 0, 0, 0}).go(4, 0);
        assertEquals(HostedWalk.LOWEST, r.y, 0);
        assertTrue(HostedWalk.LOWEST > -1.6);
        r = new Run(t -> new double[] {500 * ease(t, 1, 11), 0, 0, 0, 0}).go(12, 0);
        assertEquals(HostedWalk.FARTHEST, r.x, 0);
        assertTrue(HostedHeadPose.fixed(HostedWalk.FARTHEST) < 100 * 65536);
    }

    @Test
    public void aCameraStartedAgainGoesOnFromHere() {
        Truth t = s -> new double[] {0, 0, -ease(s, 0.5, 1.5) - ease(s, 4, 5), 0, 0};
        Run r = new Run(t).go(2, 0);
        r.walk.newWorld();
        r.coming.clear();
        r.arHeading = 77 * DEG;
        r.arX = -20;
        r.arZ = 0;
        r.step = 0;
        r.go(1.9, 99);
        assertArrayEquals(new double[] {0, 0, -1}, new double[] {r.x, r.y, r.z}, 2e-3);
        assertEquals(0, r.heading(), 0.1);
        assertTrue("" + r.step, r.step < 1e-3);
        r.go(2, 99);
        assertArrayEquals(new double[] {0, 0, -2}, new double[] {r.x, r.y, r.z}, 3e-3);
    }

    @Test
    public void nonsenseIsNotUsed() {
        Run r = new Run(still()).go(1, 0);
        r.walk.camera(r.now, Double.NaN, 0, 0, 0, 0, 0, 0);
        r.walk.camera(r.now, 1, 0, 0, 0, Double.POSITIVE_INFINITY, 0, 0);
        r.walk.camera(r.now - 900 * MS, 1, 0, 0, 0, 50, 50, 50);          // older than the last
        r.walk.sensor(r.now - 900 * MS, 0, 0, 0, 1);
        r.walk.sensor(r.now, Float.NaN, 0, 0, 1);
        r.go(0.5, 0);
        assertTrue("" + r.worst, r.worst < 1e-6);
        // before any pose, and after a reset, the place is 0
        HostedWalk w = new HostedWalk();
        w.at(5, 1);
        assertTrue(w.x == 0 && w.y == 0 && w.z == 0 && w.turn() == 0 && !w.placed());
        r.walk.reset();
        r.walk.at(r.now + MS, 0);
        assertTrue(r.walk.x == 0 && r.walk.y == 0 && r.walk.z == 0 && !r.walk.placed());
    }

    @Test
    public void timeStampsOfBothClocks() {
        long boot = 9_000_000_000_000L, mono = 4_000_000_000_000L;
        assertEquals(boot - 50 * MS, HostedWalk.onBootClock(boot - 50 * MS, boot, mono, 7));
        assertEquals(boot - 50 * MS, HostedWalk.onBootClock(mono - 50 * MS, boot, mono, 7));
        assertEquals(boot, HostedWalk.onBootClock(boot, boot, mono, 7));
        assertEquals("another clock", boot - 7, HostedWalk.onBootClock(123, boot, mono, 7));
        assertEquals("ahead of both", boot - 7, HostedWalk.onBootClock(boot + 900 * MS, boot, mono, 7));
        assertEquals("never slept: the same clock", boot - 5, HostedWalk.onBootClock(boot - 5, boot, boot, 7));
    }

    @Test
    public void theSmallestCameraPictures() {
        int[][] s = {{1920, 1080, 1920, 1080}, {640, 480, 1920, 1080}, {640, 480, 1280, 720}, {1280, 720, 1280, 720}, {640, 480, 640, 480}};
        assertEquals(4, HostedWalk.smallestCamera(s, 0));
        assertEquals(2, HostedWalk.smallestCamera(s, 720));
        assertEquals(1, HostedWalk.smallestCamera(s, 1000));
        assertEquals("none is that high: the largest, with the small CPU picture", 1, HostedWalk.smallestCamera(s, 2000));
        assertEquals(-1, HostedWalk.smallestCamera(new int[0][], 0));
    }

    @Test
    public void whatThePhoneHasForIt() {
        assertEquals(HostedWalkMode.MISSING, HostedWalkMode.state(-1, 262630000));
        assertEquals(HostedWalkMode.OLD, HostedWalkMode.state(262629999, 262630000));
        assertEquals(HostedWalkMode.READY, HostedWalkMode.state(262630000, 262630000));
    }

    @Test
    public void theMessageWithAPosition() {
        byte[] m = new byte[HostedInputLink.POSE6_BYTES];
        HostedInputLink.encodePose(m, 65536, -1, 0x4242, -65536, 32768, -98304, 1);
        assertArrayEquals(new byte[] {'X', 'H', 'P', '2', 0, 0, 1, 0, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, 0x42, 0x42, 0, 0,
                0, 0, (byte) 0xff, (byte) 0xff,
                0, (byte) 0x80, 0, 0,                                        // 0.5 m to the right
                0, (byte) 0x80, (byte) 0xfe, (byte) 0xff,                    // 1.5 m down
                1, 0, 0, 0,                                                  // 1/65536 m back
                0, 0, 0, 0}, m);
        // the slot keeps the newest of both kinds, and says which it is
        HostedInputLink.PoseSlot slot = new HostedInputLink.PoseSlot();
        assertTrue(slot.put(1, 2, 3, 4));
        assertFalse(slot.put(65536, -1, 0x4242, -65536, 32768, -98304, 1));
        byte[] out = new byte[HostedInputLink.POSE6_BYTES], one = new byte[HostedInputLink.POSE_BYTES];
        assertEquals(36, slot.take(out));
        assertArrayEquals(m, out);
        assertTrue(slot.put(9, 9, 9, 9, 9, 9, 9));
        assertFalse(slot.put(65536, 0, 0, 0));
        assertEquals(24, slot.take(out));
        HostedInputLink.encodePose(one, 65536, 0, 0, 0);
        assertArrayEquals(one, java.util.Arrays.copyOf(out, 24));
        assertEquals(0, slot.take(out));
    }

    /** XHP2 goes only to an engine that says it takes it: the app still runs with the one before (a6c612e0), seated. */
    @Test
    public void walkingNeedsAnEngineThatTakesAPosition() throws Exception {
        assertTrue(HostedWalkMode.engineTakesPosition("{\"engine\":{\"head_position\":true}}"));
        assertFalse(HostedWalkMode.engineTakesPosition("{\"engine\":{\"keyboard\":true}}"));
        assertFalse(HostedWalkMode.engineTakesPosition("{\"engine\":{\"head_position\":false}}"));
        assertFalse(HostedWalkMode.engineTakesPosition("{}"));
        String pinned = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("src/main/assets/hosted/runtime.json")),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(HostedWalkMode.engineTakesPosition(pinned));
        assertTrue("that is vision-nostall-eng", pinned.contains("\"sha256\": \"972b7247d5fa4d60f958aaac3168c2666f39a7ecc6193600bc0f31bb32bb63bb\""));
    }
}
