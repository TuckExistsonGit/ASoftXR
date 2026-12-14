package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The parts of the boot picture's layout that need no canvas. */
public class BootPainterTest {
    @Test
    public void theRingOfTheFullScreenIsTheRootedScreensOwn() {
        // 1080 x 2340: 112 units of 3 px
        assertEquals(336f, BootPainter.ringRadius(1080, 2340, false), 0.01f);
        // a narrow panel: the units follow its shorter side
        assertEquals(112f * 200 / 360, BootPainter.ringRadius(200, 2000, false), 0.01f);
        assertEquals(0.36f, BootPainter.ringCentreShare(false), 0f);
    }

    @Test
    public void theSmallWindowsRingIsAsLargeAsFitsAndInTheMiddle() {
        float r = BootPainter.ringRadius(135, 292, true);
        assertEquals(0.4f * 135, r, 0.01f);
        assertEquals(0.5f, BootPainter.ringCentreShare(true), 0f);
        // the scene's square is wider than the ring but stays in the window
        assertTrue(BootPainter.SCENE_SIDE * r <= 135f);
        assertTrue(BootPainter.SCENE_SIDE * r > 2 * r);
    }
}
