package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class StageGeometryTest {
    private static final float PHONE = StageGeometry.PHONE_ASPECT, MAC = MacView.ASPECT;

    private static void inside(StageGeometry.Box b, float w, float h) {
        assertTrue("left " + b.x, b.x >= -0.5f);
        assertTrue("top " + b.y, b.y >= -0.5f);
        assertTrue("right " + (b.x + b.w) + " of " + w, b.x + b.w <= w + 0.5f);
        assertTrue("bottom " + (b.y + b.h) + " of " + h, b.y + b.h <= h + 0.5f);
        assertTrue(b.w > 0 && b.h > 0);
    }

    @Test
    public void oneDeviceIsCentred() {
        for (float aspect : new float[] {PHONE, MAC, 0.62f}) {
            StageGeometry.Box[] b = StageGeometry.boxes(new float[] {aspect}, 328f, 260f);
            assertEquals(1, b.length);
            inside(b[0], 328f, 260f);
            assertEquals(328f / 2, b[0].x + b[0].w / 2, 0.5f);
            assertEquals(260f / 2, b[0].y + b[0].h / 2, 0.5f);
            assertEquals(aspect, b[0].w / b[0].h, 0.01f);
        }
    }

    @Test
    public void thePairFitsAtEverySizeFromASmallPhoneToATallOne() {
        float[][] sizes = {{328f, 230f}, {328f, 300f}, {360f, 260f}, {392f, 340f}, {480f, 340f}, {1080f, 800f}};
        for (float[] s : sizes) {
            StageGeometry.Box[] b = StageGeometry.boxes(new float[] {PHONE, MAC}, s[0], s[1]);
            inside(b[0], s[0], s[1]);
            inside(b[1], s[0], s[1]);
            // the phone stands low at the left, the Mac high at the right, and they overlap a little (the one behind peeks out)
            assertTrue(b[0].y + b[0].h / 2 > b[1].y + b[1].h / 2);
            assertTrue(b[0].x < b[1].x);
            assertTrue(b[0].x + b[0].w > b[1].x);
            assertEquals(PHONE, b[0].w / b[0].h, 0.01f);
            assertEquals(MAC, b[1].w / b[1].h, 0.01f);
        }
    }

    @Test
    public void aDeviceBehindIsSmallerAndDimmer() {
        assertTrue(StageGeometry.BACK_SCALE < 1f && StageGeometry.BACK_SCALE > 0.7f);
        assertEquals(0.55f, StageGeometry.BACK_ALPHA, 0.001f);
    }

    @Test
    public void aSheetClosesOnALongDragOrAFlingDown() {
        assertTrue(SheetDrag.closes(300f, 800f, 0f));
        assertTrue(!SheetDrag.closes(100f, 800f, 0f));
        assertTrue(SheetDrag.closes(40f, 800f, 2000f));
        // a fling upwards never closes; a still sheet at its place does not either
        assertTrue(!SheetDrag.closes(0f, 800f, 3000f));
        assertTrue(!SheetDrag.closes(-20f, 800f, -2000f));
    }

    @Test
    public void aGlowEndsInsideTheStage() {
        assertEquals(130f, StageGeometry.glowRadius(130f, 260f, 400f), 0.01f);
        assertEquals(60f, StageGeometry.glowRadius(130f, 260f, 60f), 0.01f);
        assertEquals(20f, StageGeometry.glowRadius(20f, 360f, 400f), 0.01f);
        assertTrue(StageGeometry.glowRadius(0f, 360f, 100f) >= 1f);
    }
}
