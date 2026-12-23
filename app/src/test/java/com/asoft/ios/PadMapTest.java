package com.asoft.ios;

import static com.asoft.ios.PadMap.Action.*;
import static com.asoft.ios.PadMap.Kind.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.InputDevice;
import android.view.KeyEvent;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

/** Which device is what, what its keys mean, and that none of it is another system's. */
public class PadMapTest {
    private static PadMap.Kind external(int sources, int type, boolean key, boolean stick) {
        return PadMap.kind(sources, type, false, true, key, stick);
    }

    @Test
    public void theNumbersAreAndroids() {
        assertEquals(InputDevice.SOURCE_GAMEPAD, PadMap.SOURCE_GAMEPAD);
        assertEquals(InputDevice.SOURCE_JOYSTICK, PadMap.SOURCE_JOYSTICK);
        assertEquals(InputDevice.SOURCE_DPAD, PadMap.SOURCE_DPAD);
        assertEquals(InputDevice.SOURCE_KEYBOARD, PadMap.SOURCE_KEYBOARD);
        assertEquals(InputDevice.SOURCE_MOUSE, PadMap.SOURCE_MOUSE);
        assertEquals(InputDevice.SOURCE_TOUCHPAD, PadMap.SOURCE_TOUCHPAD);
        assertEquals(InputDevice.KEYBOARD_TYPE_ALPHABETIC, PadMap.ALPHABETIC);
        assertEquals(KeyEvent.KEYCODE_BUTTON_A, PadMap.BUTTON_A);
        assertEquals(KeyEvent.KEYCODE_BUTTON_Y, PadMap.BUTTON_Y);
        assertEquals(KeyEvent.KEYCODE_BUTTON_R1, PadMap.R1);
        assertEquals(KeyEvent.KEYCODE_BUTTON_R2, PadMap.R2);
        assertEquals(KeyEvent.KEYCODE_BUTTON_START, PadMap.START);
        assertEquals(KeyEvent.KEYCODE_BUTTON_MODE, PadMap.MODE);
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, PadMap.CENTER);
        assertEquals(KeyEvent.KEYCODE_BACK, PadMap.BACK);
        assertEquals(KeyEvent.KEYCODE_BUTTON_16, PadMap.BUTTON_16);
    }

    @Test
    public void controllersKeyboardsAndMice() {
        int pad = PadMap.SOURCE_GAMEPAD | PadMap.SOURCE_JOYSTICK | PadMap.SOURCE_KEYBOARD;
        assertEquals(CONTROLLER, external(pad, 1, true, true));
        // a gamepad that says it is an alphabetic keyboard (some clamp-on ones report a few letters) is not typed with
        assertEquals(CONTROLLER, external(pad, PadMap.ALPHABETIC, true, true));
        // a keyboard with a joystick collection and no gamepad button is a keyboard, mouse collection or not
        assertEquals(KEYBOARD, external(PadMap.SOURCE_KEYBOARD | PadMap.SOURCE_JOYSTICK, PadMap.ALPHABETIC, false, true));
        assertEquals(KEYBOARD, external(PadMap.SOURCE_KEYBOARD | PadMap.SOURCE_DPAD | PadMap.SOURCE_MOUSE, PadMap.ALPHABETIC, true, false));
        assertEquals(KEYBOARD, external(PadMap.SOURCE_KEYBOARD | PadMap.SOURCE_TOUCHPAD, PadMap.ALPHABETIC, false, false));
        assertEquals(CONTROLLER, external(PadMap.SOURCE_JOYSTICK, 0, false, true));
        assertEquals(CONTROLLER, external(PadMap.SOURCE_KEYBOARD | PadMap.SOURCE_DPAD, 1, true, false));
        // a VR remote that is a mouse and a few keys
        assertEquals(CONTROLLER, external(PadMap.SOURCE_KEYBOARD | PadMap.SOURCE_MOUSE, 1, true, false));
        assertEquals(MOUSE, external(PadMap.SOURCE_MOUSE, 0, false, false));
        // volume keys of a headset are nothing
        assertEquals(NONE, external(PadMap.SOURCE_KEYBOARD, 1, false, false));
        // the phone's own keys and virtual devices
        assertEquals(NONE, PadMap.kind(pad, 1, false, false, true, true));
        assertEquals(NONE, PadMap.kind(pad, 1, true, true, true, true));
    }

    @Test
    public void keys() {
        for (int k : new int[] {PadMap.BUTTON_A, PadMap.R2, PadMap.CENTER, PadMap.ENTER, PadMap.BUTTON_1}) {
            assertEquals(PINCH, PadMap.action(k));
        }
        for (int k : new int[] {PadMap.BUTTON_B, PadMap.BACK, PadMap.START, PadMap.MENU}) {
            assertEquals(HOME, PadMap.action(k));
        }
        assertEquals(RECENTRE, PadMap.action(PadMap.BUTTON_Y));
        assertEquals(RECENTRE, PadMap.action(PadMap.THUMBR));
        assertEquals(AIM, PadMap.action(PadMap.R1));
        assertEquals(TILT, PadMap.action(PadMap.L1));
        assertEquals(SWALLOW, PadMap.action(PadMap.BUTTON_X));
        assertEquals(SWALLOW, PadMap.action(PadMap.SELECT));
        // the volume keys (a remote's too) go on as the phone's do: visionOS gets them
        assertEquals(PASS, PadMap.action(KeyEvent.KEYCODE_VOLUME_UP));
        assertEquals(PASS, PadMap.action(KeyEvent.KEYCODE_VOLUME_DOWN));
        assertEquals(PASS, PadMap.action(KeyEvent.KEYCODE_POWER));
        assertEquals(PASS, PadMap.action(KeyEvent.KEYCODE_MEDIA_PLAY));
    }

    @Test
    public void rightStickAndTriggers() {
        float none = Float.NaN;
        assertEquals(PadMap.Z_RZ, PadMap.rightStick(-1, -1, none, none));
        assertEquals(PadMap.Z_RZ, PadMap.rightStick(-1, -1, 0, 0));           // triggers on RX, RY
        assertEquals(PadMap.RX_RY, PadMap.rightStick(0, 0, -1, -1));          // XInput without a layout: triggers on Z, RZ
        assertEquals(PadMap.NO_STICK, PadMap.rightStick(none, none, none, none));
        assertEquals(1f, PadMap.rightTrigger(1, 0, 0), 0);
        assertEquals(0.7f, PadMap.rightTrigger(0, 0.7f, 0), 0);
        assertEquals(0.9f, PadMap.rightTrigger(0, 0, 0.9f), 0);
    }

    @Test
    public void onlyVisionOsHasControllers() {
        for (HostedSystem s : HostedSystem.EVERY) {
            assertEquals(s == HostedSystem.VISIONOS, PadMap.forSystem(s));
        }
    }

    /** The other systems' key and motion paths: the screen makes a pad for visionOS only, and every new dispatch asks for it first. */
    @Test
    public void theScreenHandsNothingToAPadForAnotherSystem() throws IOException {
        File f = new File("src/main/java/com/asoft/ios/HostedScreenActivity.java");
        String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        assertEquals(1, s.split("pad = makePad\\(", -1).length - 1);
        assertTrue(s.contains("if (PadMap.forSystem(shown)) {"));
        assertTrue(s.contains("if (pad != null && !small && pad.key(event)) {"));
        assertTrue(s.contains("return pad != null && !small && pad.motion(event) || super.dispatchGenericMotionEvent(event);"));
        assertTrue(s.contains("return pad != null && !small && pad.touched(event) || super.dispatchTouchEvent(event);"));
        assertFalse(s.contains("new HostedPad(") && s.indexOf("new HostedPad(") != s.lastIndexOf("new HostedPad("));
        // the settings of the other systems' starts: as before
        assertEquals(Arrays.asList("keyboard=1", "mouse=1"), HostedHardware.sets(true, true, true, false));
        assertEquals(Collections.singletonList("keyboard=1"), HostedHardware.sets(true, true, false, true));
    }

    @Test
    public void visionOsGetsAKeyboardAndNeverTheMouse() {
        assertEquals(Collections.singletonList("keyboard=1"), HostedHardware.visionSets(true, true, false));
        assertEquals(Collections.emptyList(), HostedHardware.visionSets(true, false, false));
        assertEquals(Collections.singletonList("keyboard=1"), HostedHardware.visionSets(true, false, true));
        assertEquals(Collections.emptyList(), HostedHardware.visionSets(false, true, true));
    }
}
