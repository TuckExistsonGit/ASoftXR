package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

/** A hardware keyboard and mouse on their way to the guest (HostedHardware): the evdev events they become. */
public class HostedHardwareTest {
    private static final int SLOT = 0x2f, X = 0x35, Y = 0x36, TRACKING = 0x39;
    private static final int W = 1440, H = 3120;

    /** The events sent, as "type/code=value", SYN_REPORT left out. */
    private final List<String> sent = new ArrayList<>();
    private final ArrayDeque<Runnable> posted = new ArrayDeque<>();
    private final HostedTouch touch = new HostedTouch(message -> {
        ByteBuffer b = ByteBuffer.wrap(message).order(ByteOrder.LITTLE_ENDIAN);
        int n = b.getInt(4);
        for (int i = 0; i < n; i++) {
            int type = b.getShort(12 + 8 * i), code = b.getShort(14 + 8 * i), value = b.getInt(16 + 8 * i);
            if (type != 0) {
                sent.add(type + "/" + code + "=" + value);
            }
        }
    });

    private HostedHardware hardware(boolean mac) {
        return new HostedHardware(touch, (step, delay) -> posted.add(step), mac);
    }

    private void run() {
        while (!posted.isEmpty()) {
            posted.poll().run();
        }
    }

    private static List<Integer> values(List<String> events, int code) {
        List<Integer> v = new ArrayList<>();
        for (String s : events) {
            if (s.startsWith("3/" + code + "=")) {
                v.add(Integer.parseInt(s.substring(s.indexOf('=') + 1)));
            }
        }
        return v;
    }

    @Test
    public void keysGoByTheirScanCodeOnceAndRepeatsAreDropped() {
        HostedHardware h = hardware(true);
        assertTrue(h.key(30, true, 0));
        assertTrue(h.key(30, true, 1));
        assertTrue(h.key(30, true, 2));
        assertTrue(h.key(42, true, 0));
        assertTrue(h.key(30, false, 0));
        assertTrue(h.key(30, false, 0));       // a second up: nothing
        assertEquals(Arrays.asList("1/30=1", "1/42=1", "1/30=0"), sent);
        sent.clear();
        h.releaseKeys();
        assertEquals(Arrays.asList("1/42=0"), sent);
        sent.clear();
        h.releaseKeys();
        assertTrue(sent.isEmpty());
    }

    @Test
    public void theButtonKeysAndUnknownCodesAreNotAKeyboards() {
        HostedHardware h = hardware(true);
        for (int code : new int[] {0, -1, 113, 114, 115, 116, 172, 256, 0x110}) {
            assertFalse("code " + code, h.key(code, true, 0));
        }
        assertTrue(sent.isEmpty());
    }

    @Test
    public void macRightClickIsATwoFingerTapAtTheMouse() {
        HostedHardware h = hardware(true);
        h.rightClick(700, 1500, W, H);
        assertEquals(Arrays.asList(700, 736), values(sent, X));
        assertEquals(Arrays.asList(1500, 1500), values(sent, Y));
        assertTrue(touch.isDown(HostedHardware.SLOT_A) && touch.isDown(HostedHardware.SLOT_B) && h.busy());
        sent.clear();
        run();
        assertEquals(Arrays.asList(-1, -1), values(sent, TRACKING));
        assertFalse(touch.isDown(HostedHardware.SLOT_A) || touch.isDown(HostedHardware.SLOT_B) || h.busy());
    }

    @Test
    public void macRightClickAtTheRightEdgePutsTheSecondFingerLeftOfIt() {
        hardware(true).rightClick(W - 1, 5, W, H);
        assertEquals(Arrays.asList(W - 1, W - 37), values(sent, X));
    }

    @Test
    public void noGestureWhileAFingerIsDownAndNoRightClickOnIos() {
        HostedHardware h = hardware(true);
        touch.down(0, 10, 10);
        sent.clear();
        h.rightClick(700, 1500, W, H);
        h.scroll(700, 1500, 1f, W, H);
        assertTrue(sent.isEmpty());
        touch.up(0);
        sent.clear();
        hardware(false).rightClick(700, 1500, W, H);
        assertTrue(sent.isEmpty());
    }

    @Test
    public void macWheelNotchIsOneTabletStepOfTwoFingersMovingUp() {
        HostedHardware h = hardware(true);
        h.scroll(700, 1500, 1f, W, H);
        run();
        List<Integer> ys = values(sent, Y);
        int first = ys.get(0), last = ys.get(ys.size() - 1);
        assertEquals(1500, first);
        // up, by at least one step of the guest's tablet (400 of 32768 down the screen) and less than two
        int travel = first - last;
        int units = travel * 32767 / (H - 1);
        assertTrue("units " + units, units >= 400 && units < 800);
        assertEquals(Arrays.asList(-1, -1), values(sent, TRACKING).subList(2, 4));
    }

    @Test
    public void partsOfANotchAddUpAndTheWheelTowardsTheUserGoesDown() {
        HostedHardware h = hardware(true);
        h.scroll(700, 1500, -0.5f, W, H);
        assertTrue(sent.isEmpty());
        h.scroll(700, 1500, -0.5f, W, H);
        run();
        List<Integer> ys = values(sent, Y);
        assertTrue(ys.get(ys.size() - 1) > ys.get(0));
    }

    @Test
    public void notchesDuringAGestureFollowIt() {
        HostedHardware h = hardware(true);
        h.scroll(700, 1500, 1f, W, H);
        h.scroll(700, 1500, 1f, W, H);
        h.scroll(700, 1500, 1f, W, H);
        run();
        // two gestures of two fingers: the first notch, then the two that came while it ran, together
        assertEquals(4, values(sent, TRACKING).stream().filter(v -> v == -1).count());
        assertFalse(h.busy());
    }

    @Test
    public void aScrollAtTheTopStaysInsideTheFrame() {
        HostedHardware h = hardware(true);
        h.scroll(700, 2, 5f, W, H);
        run();
        for (int y : values(sent, Y)) {
            assertTrue("y " + y, y >= 0 && y < H);
        }
        List<Integer> ys = values(sent, Y);
        assertTrue(ys.get(0) - ys.get(ys.size() - 1) > 0);
    }

    @Test
    public void iosWheelIsOneFingerDraggedDownForTheTop() {
        HostedHardware h = hardware(false);
        h.scroll(700, 1500, 1f, W, H);
        run();
        assertEquals(1, values(sent, TRACKING).stream().filter(v -> v >= 0).count());
        List<Integer> ys = values(sent, Y);
        assertEquals(1500 + H / HostedHardware.IOS_DRAG_PART, (int) ys.get(ys.size() - 1));
    }

    @Test
    public void theKeyboardDeviceIsAskedForOnlyWhenTheEngineHasIt() {
        assertTrue(HostedHardware.sets(false, false, true, true).isEmpty());
        assertEquals(Arrays.asList("keyboard=1"), HostedHardware.sets(true, false, true, false));
        assertTrue(HostedHardware.sets(true, true, false, false).isEmpty());
        assertEquals(Arrays.asList("keyboard=1"), HostedHardware.sets(true, true, false, true));
        assertEquals(Arrays.asList("keyboard=1", "mouse=1"), HostedHardware.sets(true, true, true, false));
        assertEquals(Arrays.asList("mouse=1"), HostedHardware.sets(false, true, true, false));
        assertFalse(HostedRun.engineHas("{\"engine\":{\"file\":\"libxnuhost.so\"}}", "keyboard"));
        assertTrue(HostedRun.engineHas("{\"engine\":{\"keyboard\":true}}", "keyboard"));
        assertFalse(HostedRun.engineHas("{\"engine\":{\"keyboard\":true}}", "mouse"));
    }

    @Test
    public void aPointerSendsPositionChangedButtonsAndWholeWheelSteps() {
        HostedHardware h = hardware(true);
        h.setPointer(true);
        h.point(10, 20, 0, 0);
        assertEquals(Arrays.asList("3/0=10", "3/1=20"), sent);
        sent.clear();
        h.point(10, 20, 0, 0);              // nothing new: nothing sent
        assertTrue(sent.isEmpty());
        h.point(11, 20, 2, 0);
        assertEquals(Arrays.asList("3/0=11", "3/1=20", "1/273=1"), sent);
        sent.clear();
        h.point(12, 20, 2, 0.5f);           // half a step: held back; the button unchanged: not sent again
        h.point(12, 20, 2, 0.6f);
        assertEquals(Arrays.asList("3/0=12", "3/1=20", "3/0=12", "3/1=20", "2/8=1"), sent);
        sent.clear();
        h.point(12, 20, 3, -1f);            // the rest 0.1 and one back: 0 whole steps
        assertEquals(Arrays.asList("3/0=12", "3/1=20", "1/272=1"), sent);
        sent.clear();
        h.releaseKeys();
        assertEquals(Arrays.asList("3/0=12", "3/1=20", "1/272=0", "1/273=0"), sent);
        sent.clear();
        h.releaseKeys();
        assertTrue(sent.isEmpty());
    }

    @Test
    public void losingThePointerReleasesItsButtons() {
        HostedHardware h = hardware(true);
        h.setPointer(true);
        h.point(5, 6, 4, 0);
        sent.clear();
        h.setPointer(false);
        assertEquals(Arrays.asList("3/0=5", "3/1=6", "1/274=0"), sent);
        assertFalse(h.pointer());
    }
}
