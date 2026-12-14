package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ScreenLookTest {
    @Test
    public void aMissingPictureIsUnusable() {
        assertTrue(ScreenLook.unusable(null));
        assertTrue(ScreenLook.unusable(new int[0]));
    }

    @Test
    public void aFlatOrNearlyFlatPictureIsUnusable() {
        int[] flat = new int[64];
        java.util.Arrays.fill(flat, 0xff6b5d57);
        assertTrue(ScreenLook.unusable(flat));
        int[] almost = new int[64];
        for (int i = 0; i < almost.length; i++) {
            almost[i] = i % 2 == 0 ? 0xff6b5d57 : 0xff6e605a;
        }
        assertTrue(ScreenLook.unusable(almost));
    }

    @Test
    public void aScreenWithContentIsUsable() {
        int[] real = new int[64];
        for (int i = 0; i < real.length; i++) {
            real[i] = i % 4 == 0 ? 0xffffffff : 0xff10204a;
        }
        assertFalse(ScreenLook.unusable(real));
        // a mostly black lock screen with a bright clock still varies
        int[] lock = new int[100];
        for (int i = 0; i < 12; i++) {
            lock[i] = 0xffe0e0e0;
        }
        assertFalse(ScreenLook.unusable(lock));
    }

    @Test
    public void theWallpaperNumberIsTheSystemsVersion() {
        assertEquals("27", ScreenLook.label("iOS 27"));
        assertEquals("26", ScreenLook.label("iOS 26"));
        assertEquals("16", ScreenLook.label("iOS 16"));
        assertNull(ScreenLook.label("macOS"));
        assertNull(ScreenLook.label("watchOS"));
        assertNull(ScreenLook.label(null));
    }
}
