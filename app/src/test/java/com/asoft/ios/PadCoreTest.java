package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;

/** The controllers' state: what reaches the guest's finger, Home, the view. */
public class PadCoreTest {
    private static final long MS = 1_000_000L;

    private static final class Seen implements PadCore.Out {
        final List<String> said = new ArrayList<>();
        final List<double[]> finger = new ArrayList<>();
        int downs, ups, homes, recentres, looks, notches;
        double yaw, pitch, u = 0.5, v = 0.5;
        boolean shown, down;

        public void pinch(int action, double x, double y) {
            finger.add(new double[] {action, x, y});
            if (action == PadCore.DOWN) {
                assertFalse("one finger", down);
                down = true;
                downs++;
            } else if (action == PadCore.UP) {
                assertTrue(down);
                down = false;
                ups++;
            } else {
                assertTrue("moves only while down", down);
            }
        }

        public void home() {
            homes++;
        }

        public void recentre() {
            recentres++;
        }

        public void scroll(double x, double y, int n) {
            notches += n;
        }

        public void look(double y, double p) {
            yaw = y;
            pitch = p;
            looks++;
        }

        public void pointer(double x, double y, boolean s) {
            u = x;
            v = y;
            shown = s;
        }

        public void volume(boolean up, boolean press) {
            said.add((up ? "up " : "down ") + press);
        }
    }

    private Seen seen;
    private PadCore core;
    private long now;

    @Before
    public void start() {
        seen = new Seen();
        core = new PadCore(seen);
        now = 1000 * MS;
    }

    private void sticks(int id, double lx, double rx, double ry, boolean right) {
        core.axes(id, lx, 0, rx, ry, right, 0, 0, 0, now);
    }

    private void run(int ms, int hz) {
        for (long end = now + ms * MS; now < end; ) {
            now = Math.min(end, now + 1000 * MS / hz);
            core.tick(now);
        }
    }

    private void key(int id, int code, boolean press) {
        core.key(id, code, press, 0, now);
    }

    @Test
    public void theSamePathAt60And250Hz() {
        double[] u = new double[2];
        int[] rates = {60, 250};
        for (int i = 0; i < 2; i++) {
            start();
            sticks(1, 0.7, 0, 0, true);
            run(600, rates[i]);
            u[i] = seen.u;
        }
        assertEquals(u[0], u[1], 1e-6);
        assertTrue(u[0] > 0.55);
    }

    @Test
    public void ticksOnlyWhileAStickIsOut() {
        assertFalse(core.needsTick());
        sticks(1, 0.05, 0.1, 0, true);
        assertFalse(core.needsTick());
        sticks(1, 0.9, 0, 0, true);
        assertTrue(core.needsTick());
        sticks(1, 0, 0, 0, true);
        assertFalse(core.needsTick());
        // a long pause, then a push: no jump
        now += 60_000 * MS;
        double before = seen.u;
        sticks(1, 0.9, 0, 0, true);
        assertEquals(before, seen.u, 0);
    }

    @Test
    public void holdingThePinchDragsWithTheStick() {
        key(1, PadMap.BUTTON_A, true);
        assertEquals(1, seen.downs);
        core.key(1, PadMap.BUTTON_A, true, 1, now);          // Android's repeat
        sticks(1, 1, 0, 0, true);
        run(400, 60);
        sticks(1, 0, 0, 0, true);
        key(1, PadMap.BUTTON_A, false);
        assertEquals(1, seen.ups);
        double[] up = seen.finger.get(seen.finger.size() - 1);
        assertTrue(up[1] > 0.6);
        assertTrue(seen.finger.size() > 3);
    }

    @Test
    public void theTriggerAsAKeyAndAnAxisIsOnePinch() {
        key(1, PadMap.R2, true);
        core.axes(1, 0, 0, 0, 0, true, 0, 0, 1, now);
        key(1, PadMap.R2, false);
        assertEquals(0, seen.ups);
        core.axes(1, 0, 0, 0, 0, true, 0, 0, 0.4, now);      // still past the lower threshold
        assertEquals(0, seen.ups);
        core.axes(1, 0, 0, 0, 0, true, 0, 0, 0.1, now);
        assertEquals(1, seen.downs);
        assertEquals(1, seen.ups);
    }

    @Test
    public void unpluggedWhilePressedLetsGo() {
        key(1, PadMap.BUTTON_A, true);
        sticks(1, 1, 0, 0, true);
        core.gone(1);
        assertEquals(1, seen.ups);
        assertFalse(core.needsTick());
        key(1, PadMap.BUTTON_A, false);                      // a late release says nothing
        assertEquals(1, seen.ups);
    }

    @Test
    public void leftWhilePressedLetsGo() {
        key(1, PadMap.BUTTON_A, true);
        sticks(1, 1, 0, 0, true);
        core.releaseAll();
        assertEquals(1, seen.ups);
        assertFalse(core.needsTick());
        assertFalse(core.pinching());
    }

    @Test
    public void twoControllers() {
        key(1, PadMap.BUTTON_A, true);
        key(2, PadMap.BUTTON_A, true);
        key(1, PadMap.BUTTON_A, false);
        assertEquals(0, seen.ups);
        sticks(2, -1, 0, 0, true);
        sticks(1, 0.3, 0, 0, true);                          // the one further out wins
        run(300, 60);
        assertTrue(seen.u < 0.5);
        core.gone(2);
        assertEquals(1, seen.ups);
        assertEquals(1, seen.downs);
    }

    @Test
    public void aRemoteThatSendsKeysAndMouse() {
        core.motion(7, 0.1, 0, now);
        assertEquals(0.6, seen.u, 1e-9);
        key(7, PadMap.CENTER, true);
        core.button(7, true, now);
        core.motion(7, 0.1, 0, now);
        key(7, PadMap.CENTER, false);
        assertEquals(0, seen.ups);
        core.button(7, false, now);
        assertEquals(1, seen.downs);
        assertEquals(1, seen.ups);
        // Back as a key and the right button at once: one Home
        key(7, PadMap.BACK, true);
        core.home(now + MS);
        assertEquals(1, seen.homes);
        now += 500 * MS;
        key(7, PadMap.BACK, true);
        assertEquals(2, seen.homes);
    }

    @Test
    public void phoneKeysAreNotTaken() {
        assertFalse(core.key(1, 24, true, 0, now));
        assertFalse(core.key(1, 25, true, 0, now));
        assertTrue(core.key(1, PadMap.BUTTON_X, true, 0, now));
        assertEquals(0, seen.downs + seen.homes);
    }

    @Test
    public void theRightStickTurnsButNotWhileWalking() {
        sticks(1, 0, 1, 0, true);
        run(500, 60);
        assertEquals(-Math.PI / 4, seen.yaw, 0.03);
        assertEquals(0.5, seen.u, 0);
        core.walking(true);
        assertEquals("Walking starts straight", 0, seen.yaw, 0);
        int looks = seen.looks;
        run(500, 60);
        sticks(1, 1, 0, 0, false);
        run(3000, 60);                                       // past the edge, no second stick
        assertEquals(looks, seen.looks);
        core.walking(false);
        run(200, 60);
        assertTrue(seen.yaw < 0);
    }

    @Test
    public void stepsOnePushEach() {
        core.settings(1, true, PadCore.AIR_HELD);
        for (int i = 0; i < 3; i++) {
            sticks(1, 0, 0.9, 0, true);
            run(400, 60);
            sticks(1, 0, 0, 0, true);
            now += 100 * MS;
        }
        assertEquals(-Math.PI / 2, seen.yaw, 1e-9);
    }

    @Test
    public void aSecondStickIsKnownBeforeItMoves() {
        core.rightStick(1, true);
        key(1, PadMap.R1, true);
        core.motion(1, 0.9, 0, now);
        assertEquals(0, seen.looks);
    }

    @Test
    public void oneStickTurnsAtTheEdgeTwoDoNot() {
        sticks(1, 1, 0, 0, true);
        run(3000, 60);
        assertEquals(1, seen.u, 0);
        assertEquals(0, seen.looks);
        start();
        sticks(1, 1, 0, 0, false);
        run(3000, 60);
        assertTrue(seen.yaw < 0);
    }

    @Test
    public void scrollingDownTheStickScrollsDownAndNotWhilePinching() {
        sticks(1, 0, 0, 1, true);
        assertEquals(-0, seen.notches);
        run(100, 60);
        assertEquals(-1, seen.notches);
        run(1000, 60);
        assertTrue(seen.notches <= -6);
        int n = seen.notches;
        key(1, PadMap.BUTTON_A, true);
        run(1000, 60);
        assertEquals(n, seen.notches);
        assertEquals(0, seen.looks);
    }

    @Test
    public void tiltOnlyWithoutHeadTrackingAndL1() {
        core.headTracking(false);
        key(1, PadMap.L1, true);
        sticks(1, 0, 0, -1, true);
        run(500, 60);
        assertTrue(seen.pitch > 0.3);
        assertEquals(0, seen.notches);
        core.headTracking(true);
        assertEquals("the sensor says the height again", 0, seen.pitch, 0);
    }

    @Test
    public void recentreClearsTheTurnAndAsksTheHead() {
        sticks(1, 0, 1, 0, true);
        run(500, 60);
        sticks(1, 0, 0, 0, true);
        key(1, PadMap.BUTTON_Y, true);
        assertEquals(0, seen.yaw, 0);
        assertEquals(1, seen.recentres);
    }

    @Test
    public void inTheGogglesTheAimGoesBackToTheMiddle() {
        core.goggles(true);
        core.motion(1, 0.3, 0.2, now);
        assertTrue(seen.shown);
        assertFalse(core.idle(now + 4000 * MS));
        key(1, PadMap.BUTTON_A, true);
        assertFalse("not while pinching", core.idle(now + 60_000 * MS));
        key(1, PadMap.BUTTON_A, false);
        assertTrue(core.idle(now + 6000 * MS));
        assertFalse(seen.shown);
        assertEquals(0.5, seen.u, 0);
        core.goggles(false);
        core.motion(1, 0.3, 0, now);
        assertFalse("the flat picture keeps it", core.idle(now + 60_000 * MS));
    }

    @Test
    public void theAirPointerNeedsR1UnlessAlways() {
        core.gyro(1, 1, 0, 0.01, now);
        assertEquals(0.5, seen.u, 0);
        key(1, PadMap.R1, true);
        core.gyro(1, 1, 1, 0.01, now);
        assertTrue("turned left and up", seen.u < 0.5 && seen.v < 0.5);
        key(1, PadMap.R1, false);
        assertFalse(core.air(1));
        core.settings(1, false, PadCore.AIR_ALWAYS);
        assertTrue(core.air(1));
    }

    @Test
    public void aVrRemote() {
        VrPacket p = gear(1 << 0, 100, 100);
        core.remote(-2, p, 0.01, now);
        assertEquals(1, seen.downs);
        core.remote(-2, gear(1, 163, 100), 0.01, now);       // the finger 63 of 315 to the right
        assertEquals(0.5 + 0.2 * PadCore.PAD_SPAN, seen.u, 1e-6);
        core.remote(-2, gear(0, 0, 0), 0.01, now);
        assertEquals(1, seen.ups);
        core.remote(-2, gear(4, 0, 0), 0.01, now);           // Back
        assertEquals(1, seen.homes);
        core.remote(-2, gear(2, 0, 0), 0.01, now);           // Home: straight ahead
        assertEquals(1, seen.recentres);
        core.remote(-2, gear(16 | 8, 0, 0), 0.01, now);
        assertEquals("up true", seen.said.get(0));
        core.gone(-2);                                       // out of reach with both held
        assertEquals("up false", seen.said.get(1));
        assertEquals(2, seen.ups);
    }

    private static VrPacket gear(int buttons, int x, int y) {
        return VrPacket.gear(VrPacketTest.gear(buttons, x, y, 0, 0, 0));
    }
}
