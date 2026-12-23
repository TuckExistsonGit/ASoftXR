package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;

/** The controllers' state: what reaches the guest's finger or pointer, Home, the view, the walked place. */
public class PadCoreTest {
    private static final long MS = 1_000_000L;

    private static final class Seen implements PadCore.Out {
        final List<String> said = new ArrayList<>();
        final List<double[]> finger = new ArrayList<>();
        int downs, ups, homes, recentres, looks, bars, goggles;
        double yaw, pitch, u = 0.5, v = 0.5, moveU, moveV, across, up, x, z;
        double[] ahead;
        boolean shown, down;

        public void pinch(int action, double a, double b) {
            finger.add(new double[] {action, a, b});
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

        public void move(double du, double dv) {
            moveU += du;
            moveV += dv;
        }

        public void home() {
            homes++;
        }

        public void recentre() {
            recentres++;
        }

        public void scroll(double a, double b, double n, double m) {
            across += n;
            up += m;
        }

        public void look(double y, double p) {
            yaw = y;
            pitch = p;
            looks++;
        }

        public void walk(double a, double b) {
            x = a;
            z = b;
        }

        public double[] ahead() {
            return ahead;
        }

        public void pointer(double a, double b, boolean s) {
            u = a;
            v = b;
            shown = s;
        }

        public void volume(boolean loud, boolean press) {
            said.add((loud ? "up " : "down ") + press);
        }

        public void sideBar() {
            bars++;
        }

        public void goggles() {
            goggles++;
        }
    }

    private Seen seen;
    private PadCore core;
    private long now;

    @Before
    public void start() {
        seen = new Seen();
        core = new PadCore(seen);
        core.canWalk(true);
        now = 1000 * MS;
    }

    /** A full gamepad's axes: the left stick, the right one (Z, RZ), the hat. */
    private void sticks(int id, double lx, double ly, double rx, double ry, double hx, double hy) {
        float[] a = new float[PadMapping.AXES];
        a[PadMapping.AXIS_X] = (float) lx;
        a[PadMapping.AXIS_Y] = (float) ly;
        a[PadMapping.AXIS_Z] = (float) rx;
        a[PadMapping.AXIS_RZ] = (float) ry;
        a[PadMapping.AXIS_HAT_X] = (float) hx;
        a[PadMapping.AXIS_HAT_Y] = (float) hy;
        core.axes(id, a, 0, 0, now);
    }

    private void triggers(int id, double left, double right) {
        core.axes(id, new float[PadMapping.AXES], (float) left, (float) right, now);
    }

    private void run(int ms, int hz) {
        for (long end = now + ms * MS; now < end; ) {
            now = Math.min(end, now + 1000 * MS / hz);
            core.tick(now);
        }
    }

    private void key(int id, int code, boolean press) {
        core.key(id, code, 0, press, 0, now);
    }

    @Test
    public void theSamePathAt60And250Hz() {
        double[] u = new double[2];
        int[] rates = {60, 250};
        for (int i = 0; i < 2; i++) {
            start();
            sticks(1, 0.7, 0, 0, 0, 0, 0);
            run(600, rates[i]);
            u[i] = seen.u;
        }
        assertEquals(u[0], u[1], 1e-6);
        assertTrue(u[0] > 0.55);
    }

    @Test
    public void ticksOnlyWhileAStickIsOut() {
        assertFalse(core.needsTick());
        sticks(1, 0.05, 0, 0.1, 0, 0, 0);
        assertFalse(core.needsTick());
        sticks(1, 0.9, 0, 0, 0, 0, 0);
        assertTrue(core.needsTick());
        sticks(1, 0, 0, 0, 0, 0, 0);
        assertFalse(core.needsTick());
        now += 60_000 * MS;                                  // a long pause, then a push: no jump
        double before = seen.u;
        sticks(1, 0.9, 0, 0, 0, 0, 0);
        assertEquals(before, seen.u, 0);
    }

    @Test
    public void holdingThePinchDragsWithTheStick() {
        key(1, PadMap.BUTTON_A, true);
        assertEquals(1, seen.downs);
        core.key(1, PadMap.BUTTON_A, 0, true, 1, now);       // Android's repeat
        sticks(1, 1, 0, 0, 0, 0, 0);
        run(400, 60);
        sticks(1, 0, 0, 0, 0, 0, 0);
        key(1, PadMap.BUTTON_A, false);
        assertEquals(1, seen.ups);
        assertTrue(seen.finger.get(seen.finger.size() - 1)[1] > 0.6);
        assertTrue(seen.finger.size() > 3);
    }

    @Test
    public void r2ScrollsWithTheRightStickAndPinchesNothing() {
        sticks(1, 0, 0, 0, -1, 0, 0);
        run(500, 60);
        assertTrue("alone the stick looks up", seen.pitch > 0.3 && seen.up == 0);
        start();
        key(1, PadMap.R2, true);
        sticks(1, 0, 0, 0, -1, 0, 0);
        run(1000, 60);
        assertEquals(0, seen.downs);
        assertEquals(0, seen.looks);
        assertEquals(6, seen.up, 0.2);
        assertEquals(0, seen.across, 0);
        sticks(1, 0, 0, 1, 0.3, 0, 0);
        run(1000, 60);
        assertEquals("sideways: the one way further out", 6, seen.across, 0.2);
        assertEquals(6, seen.up, 0.2);
        key(1, PadMap.R2, false);
        run(100, 60);
        assertTrue("let go: it looks again", seen.yaw < 0);
    }

    @Test
    public void aTriggerAsAKeyAndAnAxisPressesOnce() {
        PadMapping m = PadMapping.defaults(true, PadMap.Z_RZ);
        m.assign(PadMapping.Action.GOGGLES, PadMap.R2);
        core.mapping(1, m);
        key(1, PadMap.R2, true);
        triggers(1, 0, 1);
        key(1, PadMap.R2, false);
        triggers(1, 0, 0.4);                                 // still past the lower threshold
        triggers(1, 0, 0);
        assertEquals(1, seen.goggles);
        triggers(1, 0, 1);
        key(1, PadMap.R2, true);
        assertEquals(2, seen.goggles);
    }

    @Test
    public void l2IsSlowAndPrecise() {
        sticks(1, 1, 0, 0, 0, 0, 0);
        run(200, 60);
        double fast = seen.u - 0.5;
        start();
        triggers(1, 1, 0);
        sticks(1, 1, 0, 0, 0, 0, 0);
        float[] a = new float[PadMapping.AXES];
        a[PadMapping.AXIS_X] = 1;
        core.axes(1, a, 1, 0, now);
        run(200, 60);
        assertEquals(fast * PadCore.PRECISE, seen.u - 0.5, 0.01);
    }

    @Test
    public void theDPadWalksWhereTheViewLooks() {
        sticks(1, 0, 0, 0, 0, 0, -1);
        run(2000, 60);
        assertEquals(0.5, seen.u, 0);
        assertEquals(0, seen.x, 1e-9);
        assertTrue(seen.z < -2);
        // turned a quarter left: forward is -x
        start();
        core.turn.yaw = Math.PI / 2;
        key(1, PadMap.UP, true);
        run(1000, 60);
        assertTrue(seen.x < -0.8);
        assertEquals(0, seen.z, 1e-6);
        key(1, PadMap.UP, false);
        // the head sensor's way wins over the turn
        start();
        seen.ahead = new double[] {1, 0};
        sticks(1, 0, 0, 0, 0, 0, -1);
        run(1000, 60);
        assertTrue(seen.x > 0.8);
    }

    @Test
    public void walkingStopsSoftlyAndL1IsFaster() {
        sticks(1, 0, 0, 0, 0, 1, 0);
        run(1000, 60);
        double slow = seen.x;
        sticks(1, 0, 0, 0, 0, 0, 0);
        assertTrue("still going", core.needsTick());
        run(1000, 60);
        assertFalse(core.needsTick());
        assertTrue(seen.x > slow && seen.x < slow + 0.3);
        start();
        key(1, PadMap.L1, true);
        sticks(1, 0, 0, 0, 0, 1, 0);
        run(1000, 60);
        assertTrue(seen.x > slow * 1.5);
    }

    @Test
    public void nothingWalksWithoutTheEnginesPosition() {
        core.canWalk(false);
        sticks(1, 0, 0, 0, 0, 0, -1);
        assertFalse(core.needsTick());
        run(500, 60);
        assertEquals(0, seen.z, 0);
    }

    @Test
    public void arcoresWalkingTakesTheWalkedWayBack() {
        sticks(1, 0, 0, 0, 0, 0, -1);
        run(1000, 60);
        sticks(1, 0, 0, 0, 0, 0, 0);
        double at = seen.z;
        assertTrue(at < -0.8);
        core.releaseAll();                                   // the screen was away while the setting changed
        core.walking(true);
        assertTrue(core.needsTick());
        core.tick(now += 16 * MS);
        core.tick(now += 16 * MS);
        core.tick(now += 16 * MS);
        assertTrue("smoothly", seen.z > at && seen.z < at / 2);
        run(2000, 60);
        assertEquals(0, seen.z, 0);
        sticks(1, 0, 0, 0, 0, 0, -1);
        run(500, 60);
        assertEquals("the D-pad does not walk", 0, seen.z, 0);
        sticks(1, 0, 0, 0, 0, 0, 0);
        core.walking(false);
        assertEquals(0, seen.z, 0);
    }

    @Test
    public void recentreComesBackFromTheWalkToo() {
        sticks(1, 0, 0, 1, 0, 0, -1);
        run(500, 60);
        sticks(1, 0, 0, 0, 0, 0, 0);
        key(1, PadMap.R1, true);
        assertEquals(0, seen.yaw, 0);
        assertEquals(0, seen.z, 0);
        assertEquals(1, seen.recentres);
        sticks(1, 0, 0, 0, 0, 0, -1);
        run(500, 60);
        core.recentred();                                    // the bar's button
        assertEquals(0, seen.z, 0);
    }

    @Test
    public void theRightStickLooksFourWaysButNotWhileArcoreWalks() {
        sticks(1, 0, 0, 1, -1, 0, 0);
        run(500, 60);
        assertTrue(seen.yaw < 0 && seen.pitch > 0);
        assertEquals(0.5, seen.u, 0);
        run(5000, 60);
        assertEquals(PadTurn.MAX_PITCH, seen.pitch, 1e-9);
        core.walking(true);
        assertEquals("Walking starts straight", 0, seen.yaw, 0);
        int looks = seen.looks;
        sticks(1, 0, 0, 0, 1, 0, 0);
        run(1000, 60);
        assertEquals("it scrolls instead", looks, seen.looks);
        assertTrue(seen.up < -4);
    }

    @Test
    public void aTrembleAtTheDeadZoneStartsNoScroll() {
        key(1, PadMap.R2, true);
        for (int i = 0; i < 100; i++) {
            sticks(1, 0, 0, 0, i % 2 == 0 ? 0.17 : 0.27, 0, 0);
            run(16, 60);
        }
        assertEquals(0, seen.up, 0);
        sticks(1, 0, 0, 0, 0.6, 0, 0);
        run(200, 60);
        double at = seen.up;
        assertTrue(at < 0);
        sticks(1, 0, 0, 0, 0.22, 0, 0);                      // once going it goes down to the dead zone
        run(2000, 60);
        assertTrue(seen.up < at);
    }

    @Test
    public void stepsOnePushEach() {
        core.settings(true, PadCore.AIR_HELD);
        for (int i = 0; i < 3; i++) {
            sticks(1, 0, 0, 0.9, 0, 0, 0);
            run(400, 60);
            sticks(1, 0, 0, 0, 0, 0, 0);
            now += 100 * MS;
        }
        assertEquals(-Math.PI / 2, seen.yaw, 1e-9);
    }

    @Test
    public void unpluggedOrLeftWhilePressedLetsGo() {
        key(1, PadMap.BUTTON_A, true);
        sticks(1, 1, 0, 0, 0, 0, 0);
        core.gone(1);
        assertEquals(1, seen.ups);
        assertFalse(core.needsTick());
        key(1, PadMap.BUTTON_A, false);                      // a late release says nothing
        assertEquals(1, seen.ups);
        key(1, PadMap.BUTTON_A, true);
        core.releaseAll();
        assertEquals(2, seen.ups);
        assertFalse(core.pinching());
    }

    @Test
    public void theSecondIdlePadOfATwinAdapterDisturbsNothing() {
        key(1, PadMap.BUTTON_A, true);
        sticks(1, 1, 0, 0, 0, 0, 0);
        // the idle one: its events hold the sticks' noise inside their flat 0.118, its triggers at rest
        for (int i = 0; i < 20; i++) {
            sticks(2, 0.11, -0.11, 0.11, 0.11, 0, 0);
            run(20, 60);
        }
        assertEquals(0, seen.ups);
        assertTrue(seen.u > 0.6);
        assertEquals(0, seen.yaw, 0);
        key(2, PadMap.BUTTON_A, false);
        assertEquals("its release is not the first one's", 0, seen.ups);
        core.gone(2);
        assertEquals(0, seen.ups);
    }

    @Test
    public void unknownKeysByScanCodeAndPhoneKeys() {
        assertFalse(core.key(1, 24, 115, true, 0, now));
        assertFalse(core.key(1, 26, 116, true, 0, now));
        assertTrue("swallowed until assigned", core.key(1, PadMap.BUTTON_C, 0, true, 0, now));
        assertTrue(core.key(1, 0, 0x130, true, 0, now));
        assertFalse(core.key(1, 0, 0, true, 0, now));
        assertEquals(0, seen.downs + seen.homes);
        PadMapping m = PadMapping.defaults(true, PadMap.Z_RZ);
        m.assign(PadMapping.Action.PINCH, PadMapping.SCAN + 0x130);
        core.mapping(1, m);
        core.key(1, 0, 0x130, true, 0, now);
        assertEquals(1, seen.downs);
    }

    @Test
    public void theGuestsOwnPointerTakesTheStickAndTheAppDrawsNothing() {
        core.guest(true);
        sticks(1, 1, 0, 0, 0, 0, 0);
        run(300, 60);
        assertTrue(seen.moveU > 0.1);
        assertEquals(0, seen.moveV, 0);
        assertFalse(seen.shown);
        key(1, PadMap.BUTTON_A, true);
        run(200, 60);
        key(1, PadMap.BUTTON_A, false);
        assertEquals("down and up, no moves of a finger", 2, seen.finger.size());
        assertTrue(core.aiming(now));
        assertFalse(core.aiming(now + PadCore.IDLE_NS));
        sticks(1, 0, 0, 0, 0, 0, 0);
        core.wheel(2);
        assertEquals(2, seen.up, 0);
        core.guest(false);
        sticks(1, 1, 0, 0, 0, 0, 0);
        run(100, 60);
        assertTrue("an older kernel: the ring", seen.shown);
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
        key(7, PadMap.BACK, true);
        core.home(now + MS);
        assertEquals(1, seen.homes);
        key(7, PadMap.BACK, false);
        now += 500 * MS;
        key(7, PadMap.BACK, true);
        assertEquals(2, seen.homes);
    }

    @Test
    public void oneStickTurnsAtTheEdgeTwoDoNot() {
        sticks(1, 1, 0, 0, 0, 0, 0);
        run(3000, 60);
        assertEquals(1, seen.u, 0);
        assertEquals(0, seen.looks);
        start();
        core.mapping(1, PadMapping.defaults(false, PadMap.NO_STICK));
        sticks(1, 0, 0, 0, 0, 1, 0);
        run(3000, 60);
        assertTrue("its D-pad is the pointer, and turns at the edge", seen.u == 1 && seen.yaw < 0);
        assertEquals("and does not walk", 0, seen.x, 0);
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
    public void theAirPointerNeedsItsButtonUnlessAlways() {
        core.gyro(1, 1, 0, 0.01, now);
        assertEquals(0.5, seen.u, 0);
        key(1, PadMap.BUTTON_X, true);
        core.gyro(1, 1, 1, 0.01, now);
        assertTrue("turned left and up", seen.u < 0.5 && seen.v < 0.5);
        key(1, PadMap.BUTTON_X, false);
        assertFalse(core.air(1));
        core.settings(false, PadCore.AIR_ALWAYS);
        assertTrue(core.air(1));
    }

    @Test
    public void aVrRemote() {
        core.remote(-2, gear(1 << 0, 100, 100), 0.01, now);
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
