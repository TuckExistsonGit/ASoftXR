package com.asoft.ios;

import static com.asoft.ios.PadMapping.Action.*;
import static com.asoft.ios.PadMapping.Work.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.Map;

import android.view.MotionEvent;

import org.junit.Test;

/** A model's buttons and sticks: the defaults, learning, swapping, the store, the words. */
public class PadMappingTest {
    private static PadMapping full() {
        return PadMapping.defaults(true, PadMap.Z_RZ);
    }

    @Test
    public void theAxesAreAndroids() {
        assertEquals(MotionEvent.AXIS_RZ, PadMapping.AXIS_RZ);
        assertEquals(MotionEvent.AXIS_HAT_X, PadMapping.AXIS_HAT_X);
        assertEquals(MotionEvent.AXIS_GAS, PadMapping.AXIS_GAS);
        assertEquals(MotionEvent.AXIS_BRAKE, PadMapping.AXIS_BRAKE);
        assertEquals(MotionEvent.AXIS_LTRIGGER, PadMapping.AXIS_LTRIGGER);
        assertEquals(MotionEvent.AXIS_RTRIGGER, PadMapping.AXIS_RTRIGGER);
    }

    @Test
    public void aFullGamepad() {
        PadMapping m = full();
        assertEquals(PINCH, m.action(PadMap.BUTTON_A));
        assertEquals(HOME, m.action(PadMap.BUTTON_B));
        assertEquals(RECENTRE, m.action(PadMap.R1));
        assertEquals(RECENTRE, m.action(PadMap.BUTTON_Y));
        assertNull(m.action(PadMap.R2));
        assertEquals(PRECISE, m.action(PadMap.L2));
        assertEquals(FAST, m.action(PadMap.L1));
        assertEquals(AIM, m.action(PadMap.BUTTON_X));
        assertNull(m.action(PadMap.SELECT));
        assertEquals("left stick", m.stick(POINTER).label());
        assertEquals("right stick", m.stick(LOOK).label());
        assertTrue(m.stick(WALK).dpad());
    }

    @Test
    public void theTwinUsbJoystickAndARemote() {
        // 20bc:5500: X, Y, Z, RZ, hat, two triggers: a full gamepad
        PadMapping twin = PadMapping.defaults(true, PadMap.rightStick(-1, -1, Float.NaN, Float.NaN));
        assertEquals(full().write(), twin.write());
        assertEquals("8380:21760", PadMapping.model(0x20bc, 0x5500, "Twin USB Joystick"));
        // a remote with a D-pad only: it stays the pointer, nothing walks or looks
        PadMapping remote = PadMapping.defaults(false, PadMap.NO_STICK);
        assertTrue(remote.stick(POINTER).dpad());
        assertTrue(remote.stick(LOOK).none() && remote.stick(WALK).none());
        // one stick on X, Y: the pointer
        PadMapping one = PadMapping.defaults(true, PadMap.NO_STICK);
        assertEquals("left stick", one.stick(POINTER).label());
        assertTrue(one.stick(LOOK).none());
    }

    @Test
    public void assigningSwapsAndSaysSo() {
        PadMapping m = full();
        assertNull("a free button", m.assign(SIDE_BAR, PadMap.SELECT));
        assertEquals(SIDE_BAR, m.action(PadMap.SELECT));
        assertEquals("L1 was Walk faster (hold): swapped", m.assign(SIDE_BAR, PadMap.L1));
        assertEquals(SIDE_BAR, m.action(PadMap.L1));
        assertEquals(FAST, m.action(PadMap.SELECT));
        assertEquals("L2 was Precise pointer (hold): that has no button now", m.assign(GOGGLES, PadMap.L2));
        assertNull(m.assign(GOGGLES, PadMap.L2));
    }

    @Test
    public void pinchAlwaysHasAButton() {
        PadMapping m = full();
        m.assign(PINCH, PadMap.BUTTON_A);
        assertEquals(1, m.inputs(PINCH).size());
        assertEquals("Pinch needs a button", m.assign(SIDE_BAR, PadMap.BUTTON_A));
        assertEquals("Pinch needs a button", m.assign(NONE, PadMap.BUTTON_A));
        assertEquals(PINCH, m.action(PadMap.BUTTON_A));
        assertNotNull(m.assign(HOME, PadMap.BUTTON_A));      // Home has buttons to give back: a swap
        assertEquals(HOME, m.action(PadMap.BUTTON_A));
        assertEquals(PINCH, m.action(PadMap.BUTTON_B));
        assertEquals("R1 does nothing now", m.assign(NONE, PadMap.R1));
        assertNull(m.action(PadMap.R1));
    }

    @Test
    public void sticksSwapAndInvert() {
        PadMapping m = full();
        assertEquals("The right stick was Look: swapped", m.assign(POINTER, m.stick(LOOK)));
        assertEquals("right stick", m.stick(POINTER).label());
        assertEquals("left stick", m.stick(LOOK).label());
        assertEquals("The pointer needs a stick", m.assign(POINTER, PadMapping.Stick.NO_STICK));
        assertNull(m.assign(WALK, PadMapping.Stick.NO_STICK));
        assertEquals("The pointer needs a stick", m.assign(WALK, m.stick(POINTER)));
        m.invert(LOOK, true, true);
        assertTrue(m.inverted(LOOK, true));
    }

    @Test
    public void keptPerModelAndReset() {
        Map<String, String> store = new HashMap<>();
        PadMapping a = full();
        a.assign(PINCH, PadMapping.SCAN + 304);
        a.dead = 0.25;
        a.speed = 0.85;
        a.invert(POINTER, false, true);
        store.put(PadMapping.model(1, 2, "x"), a.write());
        PadMapping back = PadMapping.read(store.get("1:2"));
        assertEquals(a.write(), back.write());
        assertEquals(PINCH, back.action(PadMapping.SCAN + 304));
        assertNull("another model has its own", store.get(PadMapping.model(1, 3, "x")));
        // two without numbers are told apart by name
        assertNotEquals(PadMapping.model(0, 0, "a"), PadMapping.model(0, 0, "b"));
        store.remove("1:2");                                 // Back to default
        assertNull(PadMapping.read(store.get("1:2")));
    }

    @Test
    public void brokenDataGivesTheDefaults() {
        for (String s : new String[] {null, "", "v2;", "v1;", "v1;dead=x;speed=1;b=;POINTER=0,1,0,0;LOOK=-1,-1,0,0;WALK=-1,-1,0,0",
                "v1;dead=0.18;speed=9;b=96:PINCH;POINTER=0,1,0,0;LOOK=-1,-1,0,0;WALK=-1,-1,0,0",
                "v1;dead=0.18;speed=1;b=96:DANCE;POINTER=0,1,0,0;LOOK=-1,-1,0,0;WALK=-1,-1,0,0",
                "v1;dead=0.18;speed=1;b=97:HOME;POINTER=0,1,0,0;LOOK=-1,-1,0,0;WALK=-1,-1,0,0",
                "v1;dead=0.18;speed=1;b=96:PINCH;POINTER=-1,-1,0,0;LOOK=-1,-1,0,0;WALK=-1,-1,0,0",
                "v1;dead=0.18;speed=1;b=96:PINCH;POINTER=0,1,0,0"}) {
            assertNull(s, PadMapping.read(s));
        }
    }

    /** A mapping saved while "Scroll (hold)" was an action: its button does nothing now, everything else stays. */
    @Test
    public void aMappingKeptWithScrollStillLoads() {
        PadMapping m = PadMapping.read("v2;dead=0.1;deadr=0.3;speed=1.2;look=2.0;scroll=2.5;curve=0.5;b=96:PINCH,"
                + PadMap.R2 + ":SCROLL,97:HOME;POINTER=0,1,0,0;LOOK=11,14,0,0;WALK=-1,-1,0,0");
        assertEquals(PINCH, m.action(96));
        assertEquals(HOME, m.action(97));
        assertNull(m.action(PadMap.R2));
        assertEquals(1.2, m.speed, 0);
        assertEquals(2.0, m.look, 0);
        assertEquals(0.5, m.curve, 0);
        assertEquals(m.write(), PadMapping.read(m.write()).write());
        assertEquals(false, m.write().contains("scroll"));
        assertEquals(false, m.write().contains("SCROLL"));
        m = PadMapping.read("v1;dead=0.25;speed=1;b=96:PINCH," + PadMap.R2 + ":SCROLL;POINTER=0,1,0,0;LOOK=11,14,0,1;WALK=-1,-1,0,0");
        assertNull(m.action(PadMap.R2));
    }

    @Test
    public void theScalesKeepTheirBounds() {
        for (PadMapping.Scale sc : new PadMapping.Scale[] {PadMapping.SPEED, PadMapping.LOOK_SPEED,
                PadMapping.DEAD_ZONE, PadMapping.CURVE}) {
            assertEquals(sc.min, sc.at(-3), 1e-9);
            assertEquals(sc.min, sc.at(0), 1e-9);
            assertEquals(sc.max, sc.at(sc.steps()), 1e-9);
            assertEquals(sc.max, sc.at(sc.steps() + 9), 1e-9);
            assertEquals(sc.normal, sc.at(sc.position(sc.normal)), sc.step / 2 + 1e-9);
            assertEquals(0, sc.position(-100));
            assertEquals(sc.steps(), sc.position(100));
            assertEquals(sc.normal, sc.clamp(Double.NaN), 0);
        }
    }

    @Test
    public void oldStoredValuesAreCarriedOver() {
        String rest = ";b=96:PINCH;POINTER=0,1,0,0;LOOK=11,14,0,1;WALK=-1,-1,0,0";
        for (int speed = 0; speed < 3; speed++) {
            PadMapping m = PadMapping.read("v1;dead=0.25;speed=" + speed + rest);
            assertEquals(PadPointer.SPEEDS[speed], m.speed, 0);
            assertEquals(0.25, m.dead, 0);
            assertEquals(0.25, m.deadRight, 0);
            assertEquals(1, m.look, 0);
            assertEquals(PadMapping.CURVE.normal, m.curve, 0);
            assertEquals(m.write(), PadMapping.read(m.write()).write());
        }
    }

    @Test
    public void theSensitivityIsKeptAndBroughtInsideItsBounds() {
        String rest = ";b=96:PINCH;POINTER=0,1,0,0;LOOK=11,14,0,0;WALK=-1,-1,0,0";
        PadMapping m = PadMapping.read("v2;dead=0.1;deadr=0.3;speed=1.2;look=2.0;scroll=0.5;curve=0.0" + rest);
        assertEquals(0.3, m.deadRight, 0);
        assertEquals(1.2, m.speed, 0);
        assertEquals(2.0, m.look, 0);
        assertEquals(0.5, m.share(0.55, 0.1), 1e-9);            // even: half the way out is half the speed
        m = PadMapping.read("v2;dead=9;deadr=-1;speed=50;look=0;scroll=1e9;curve=7" + rest);
        assertEquals(PadMapping.DEAD_ZONE.max, m.dead, 0);
        assertEquals(PadMapping.DEAD_ZONE.min, m.deadRight, 0);
        assertEquals(PadMapping.SPEED.max, m.speed, 0);
        assertEquals(PadMapping.LOOK_SPEED.min, m.look, 0);
        assertEquals(PadMapping.CURVE.max, m.curve, 0);
        for (String s : new String[] {"v2;dead=NaN;deadr=0.2;speed=1;look=1;curve=0.5" + rest,
                "v2;dead=0.2;deadr=0.2;speed=fast;look=1;curve=0.5" + rest,
                "v2;dead=0.2;speed=1;look=1;curve=0.5" + rest,
                "v2;dead=0.2;deadr=0.2;speed=Infinity;look=1;curve=0.5" + rest, "v3;" + rest}) {
            assertNull(s, PadMapping.read(s));
        }
    }

    @Test
    public void backToDefaultKeepsTheButtons() {
        PadMapping m = PadMapping.defaults(true, PadMap.Z_RZ);
        String was = m.write();
        m.speed = 1.5;
        m.look = 2;
        m.curve = 0;
        m.dead = m.deadRight = 0.4;
        m.invert(PadMapping.Work.LOOK, true, true);
        m.resetSensitivity();
        assertEquals(was, m.write());
    }

    @Test
    public void learningTakesTheFirstPressOrPush() {
        PadLearn l = new PadLearn();
        float[] a = new float[PadMapping.AXES];
        assertEquals(false, l.key(24, 115));                 // the phone's volume
        a[PadMapping.AXIS_X] = 1;                            // the stick that opened the question
        a[PadMapping.AXIS_RZ] = -1;                          // and an axis that does not rest at 0
        l.axes(a, 0, 0, true);
        assertEquals(false, l.done());
        a[PadMapping.AXIS_X] = 0;
        l.axes(a, 0, 0, true);
        assertNull("RZ was never seen at rest", l.stick);
        a[PadMapping.AXIS_RZ] = 0;
        l.axes(a, 0, 0, true);
        a[PadMapping.AXIS_RZ] = -1;
        l.axes(a, 0, 0, true);
        assertEquals("right stick", l.stick.label());

        // a trigger counts once, as its key, whichever comes first
        for (boolean keyFirst : new boolean[] {true, false}) {
            PadLearn t = new PadLearn();
            float[] rest = new float[PadMapping.AXES];
            t.axes(rest, 0, 0, false);
            if (keyFirst) {
                t.key(PadMap.R2, 312);
                t.axes(rest, 0, 1, false);
            } else {
                t.axes(rest, 0, 1, false);
                t.key(PadMap.R2, 312);
            }
            assertEquals(PadMap.R2, t.input);
        }
        PadLearn hat = new PadLearn();
        hat.axes(new float[PadMapping.AXES], 0, 0, false);
        float[] up = new float[PadMapping.AXES];
        up[PadMapping.AXIS_HAT_Y] = -1;
        hat.axes(up, 0, 0, false);
        assertEquals(PadMap.UP, hat.input);
        PadLearn unknown = new PadLearn();
        unknown.key(0, 304);
        assertEquals(PadMapping.SCAN + 304, unknown.input);
    }

    @Test
    public void theWordsAreTheMappingsOwn() {
        PadMapping m = full();
        PadMapping.Has pad = i -> i == PadMap.BUTTON_A || i == PadMap.BUTTON_B || i == PadMap.R1 || i == PadMap.R2
                || i == PadMap.BUTTON_Y;
        assertEquals("Controller: left stick moves the pointer, A pinches (hold and move to scroll), B is Home, right stick looks, D-pad walks.",
                m.hint(pad, true));
        String list = m.list(pad, true);
        assertTrue(list, list.contains("Y, R1: look straight ahead") || list.contains("R1, Y: look straight ahead"));
        assertTrue(list, list.contains("D-pad: walk"));
        m.assign(PINCH, PadMap.R1);
        assertTrue(m.hint(pad, false), m.hint(pad, false).contains("R1 pinches ("));
        assertEquals(false, m.hint(pad, false).contains("walks"));
        assertEquals("Key 304", PadMapping.name(PadMapping.SCAN + 304));
        assertEquals("Button 3", PadMapping.name(PadMap.BUTTON_1 + 2));
    }

    @Test
    public void theTestLineSaysWhatAControllerSends() {
        PadSeen s = new PadSeen();
        s.key(31, "KEYCODE_BUTTON_R2", 313, true, PadMapping.Action.PINCH);
        float[] v = new float[PadMapping.AXES];
        v[PadMapping.AXIS_GAS] = 1;
        v[PadMapping.AXIS_RZ] = -0.5f;
        v[PadMapping.AXIS_X] = 0.05f;
        s.axes(32, v);
        String t = s.text();
        org.junit.Assert.assertTrue(t, t.startsWith("BUTTON_R2 (scan 313) down, device 31: " + PadMapping.Action.PINCH.label));
        org.junit.Assert.assertTrue(t, t.endsWith("RZ -0.5  GAS 1.0, device 32"));
    }
}
