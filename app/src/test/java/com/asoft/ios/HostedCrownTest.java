package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/** The Digital Crown turned by a drag (HostedCrown) and the frames it becomes (HostedHardware.crown). */
public class HostedCrownTest {
    private static final float NOTCH = 18 * 3;      // 18 dp at a density of 3

    @Test
    public void aNotchIsEighteenDpAndThirtyUnits() {
        assertEquals(18, HostedCrown.NOTCH_DP);
        assertEquals(30, HostedCrown.PER_NOTCH);
        assertEquals(30, HostedCrown.units(1));
        assertEquals(-90, HostedCrown.units(-3));
    }

    @Test
    public void theFingerMovingUpIsAPositiveTurn() {
        HostedCrown c = new HostedCrown();
        assertEquals(1, c.drag(-NOTCH, NOTCH));
        assertEquals(-1, c.drag(NOTCH, NOTCH));
    }

    @Test
    public void travelAddsUpAcrossMovesAndTheRestIsKept() {
        HostedCrown c = new HostedCrown();
        assertEquals(0, c.drag(-20, NOTCH));
        assertEquals(0, c.drag(-20, NOTCH));
        assertEquals(1, c.drag(-20, NOTCH));       // 60 of 54: one notch, 6 left
        assertEquals(0, c.drag(-40, NOTCH));       // 46
        assertEquals(1, c.drag(-10, NOTCH));       // 56: one more
        assertEquals(2, c.drag(-2 * NOTCH - 1, NOTCH));       // a fast move: several notches
    }

    @Test
    public void aTurnBackCancelsTheRestAndAFastMoveGivesSeveralNotches() {
        HostedCrown c = new HostedCrown();
        assertEquals(0, c.drag(-40, NOTCH));
        assertEquals(0, c.drag(30, NOTCH));        // back past where it began: still no notch
        assertEquals(-1, c.drag(2 * NOTCH, NOTCH));       // 10 - 108: one notch back
    }

    @Test
    public void aNewTouchStartsWithNoTravel() {
        HostedCrown c = new HostedCrown();
        assertEquals(0, c.drag(-40, NOTCH));
        c.reset();
        assertEquals(0, c.drag(-40, NOTCH));
    }

    @Test
    public void aZeroNotchLengthTurnsNothing() {
        assertEquals(0, new HostedCrown().drag(-100, 0));
    }

    @Test
    public void aTapStaysWithinTheSlopAndADragLeavesIt() {
        assertFalse(HostedCrown.moved(8, 8));
        assertFalse(HostedCrown.moved(-8, 8));
        assertTrue(HostedCrown.moved(9, 8));
        assertTrue(HostedCrown.moved(-9, 8));
    }

    @Test
    public void theVolumeKeysTurnOneNotchEachWay() {
        assertEquals(-30, HostedCrown.volumeUnits(true));
        assertEquals(30, HostedCrown.volumeUnits(false));
    }

    private final List<String> sent = new ArrayList<>();
    private final HostedTouch touch = new HostedTouch(message -> {
        ByteBuffer b = ByteBuffer.wrap(message).order(ByteOrder.LITTLE_ENDIAN);
        int n = b.getInt(4);
        for (int i = 0; i < n; i++) {
            sent.add(b.getShort(12 + 8 * i) + "/" + b.getShort(14 + 8 * i) + "=" + b.getInt(16 + 8 * i));
        }
    });

    @Test
    public void theCrownIsTheWheelAloneInOneFrame() {
        HostedHardware h = new HostedHardware(touch, (step, delay) -> { }, false);
        h.setPointer(true);
        assertTrue(h.crown(30));
        assertTrue(h.crown(-30));
        assertEquals(java.util.Arrays.asList("2/8=30", "0/0=0", "2/8=-30", "0/0=0"), sent);
    }

    @Test
    public void aCrownDeviceGetsStepsOfItsOwnAndNeedsNoPointer() {
        HostedHardware h = new HostedHardware(touch, (step, delay) -> { }, false);
        h.setCrownDevice(true);
        assertTrue(h.crown(HostedCrown.units(1)));       // the finger moving up: more immersion
        assertTrue(h.crown(HostedCrown.units(-1)));
        h.setPointer(true);                              // a pointer device changes nothing: no wheel
        assertTrue(h.crown(30));
        assertEquals(java.util.Arrays.asList("1/743=12", "0/0=0", "1/743=-12", "0/0=0", "1/743=12", "0/0=0"), sent);
        sent.clear();
        h.setCrownDevice(false);
        assertTrue(h.crown(30));
        assertEquals(java.util.Arrays.asList("2/8=30", "0/0=0"), sent);
    }

    @Test
    public void aNotchIsTwelveCrownSteps() {
        assertEquals(0x2e7, HostedInputLink.KEY_CROWN);
        assertEquals(12, HostedCrown.steps(30));
        assertEquals(-12, HostedCrown.steps(-30));
        assertEquals(36, HostedCrown.steps(HostedCrown.units(3)));
    }

    @Test
    public void withoutThePointerDeviceTheCrownDoesNothing() {
        HostedHardware h = new HostedHardware(touch, (step, delay) -> { }, false);
        assertFalse(h.crown(30));
        h.setPointer(true);
        h.setPointer(false);
        assertFalse(h.crown(-30));
        assertTrue(sent.isEmpty());
    }
}
