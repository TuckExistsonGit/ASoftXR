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
    public void aLightGreySlabWithAFewMarksIsUnusableButADarkOneWithAClockIsNot() {
        int[] slab = new int[256];
        java.util.Arrays.fill(slab, 0xffd9d9db);
        for (int i = 0; i < 24; i++) {
            slab[i] = 0xff202020;                  // a status line and a clock: about 9% of the picture
        }
        assertTrue(ScreenLook.unusable(slab));
        // a light picture with real colour is not a slab
        int[] sky = new int[256];
        java.util.Arrays.fill(sky, 0xff9fd0ff);
        for (int i = 0; i < 24; i++) {
            sky[i] = 0xff202020;
        }
        assertFalse(ScreenLook.unusable(sky));
        // a light picture with a lot on it (icons over a light wallpaper) is not a slab
        int[] busy = new int[256];
        for (int i = 0; i < busy.length; i++) {
            busy[i] = i % 3 == 0 ? 0xff303030 : 0xffd9d9db;
        }
        assertFalse(ScreenLook.unusable(busy));
    }

    @Test
    public void everySystemsWallpaperIsDeepAndItsOwn() {
        int[][] tints = {{0xffff9a5a, 0xffe8478b, 0xff7a4bd6}, {0xff64d2ff, 0xff3f7bf0, 0xff8a4bd8}, {0xff49d6b8, 0xff2a8f9e, 0xff243b7a},
                {0xff5ad1c8, 0xff2f8fe0, 0xff3a56c9}, null};
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int[] t : tints) {
            int[] s = ScreenLook.quietStops(t);
            assertEquals(3, s.length);
            for (int c : s) {
                assertEquals(0xff, c >>> 24);
                // calm: no stop is a bright colour
                assertTrue(((c >> 16) & 0xff) < 0xd0 && ((c >> 8) & 0xff) < 0xd0 && (c & 0xff) < 0xd0);
            }
            seen.add(java.util.Arrays.toString(s));
        }
        assertEquals(tints.length, seen.size());
        // the tint's deep end starts, its light end ends
        int[] s = ScreenLook.quietStops(tints[0]);
        assertTrue(luma(s[0]) < luma(s[2]));
        assertEquals(ScreenLook.quietStops(null).length, 3);
    }

    private static double luma(int c) {
        return 0.299 * ((c >> 16) & 0xff) + 0.587 * ((c >> 8) & 0xff) + 0.114 * (c & 0xff);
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

