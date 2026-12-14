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

    private static final float[] KINDS = {PHONE, MAC, 0.62f};
    private static final float[][] SIZES = {{328f, 230f}, {328f, 300f}, {360f, 200f}, {360f, 260f}, {392f, 340f}, {480f, 340f}, {1080f, 800f}};

    @Test
    public void everyDeviceIsCentredAndInsideTheStageAtEverySize() {
        for (float[] s : SIZES) {
            for (float aspect : KINDS) {
                StageGeometry.Box[] b = StageGeometry.boxes(new float[] {aspect}, s[0], s[1]);
                assertEquals(1, b.length);
                inside(b[0], s[0], s[1]);
                assertEquals(s[0] / 2, b[0].x + b[0].w / 2, 0.5f);
                assertEquals(s[1] / 2, b[0].y + b[0].h / 2, 0.5f);
                assertEquals(aspect, b[0].w / b[0].h, 0.01f);
            }
        }
    }

    @Test
    public void fourDevicesStandInTheSameSlot() {
        StageGeometry.Box[] b = StageGeometry.boxes(new float[] {PHONE, MAC, 0.62f, PHONE}, 360f, 260f);
        assertEquals(4, b.length);
        for (StageGeometry.Box x : b) {
            inside(x, 360f, 260f);
            assertEquals(180f, x.x + x.w / 2, 0.5f);
        }
    }

    @Test
    public void atRestOnlyTheSelectedOneIsInTheMiddleAndTheOthersAreOutOfSight() {
        for (int sel = 0; sel < 4; sel++) {
            for (int i = 0; i < 4; i++) {
                StageGeometry.Pose p = StageGeometry.pose(i, sel, 360f);
                if (i == sel) {
                    assertTrue(p.visible);
                    assertEquals(0f, p.dx, 0.001f);
                    assertEquals(1f, p.scale, 0.001f);
                    assertEquals(1f, p.alpha, 0.001f);
                    assertEquals(1f, StageGeometry.glow(i, sel), 0.001f);
                } else {
                    assertTrue(!p.visible);
                    assertEquals(0f, StageGeometry.glow(i, sel), 0.001f);
                    // a whole stage width or more from the middle: no part of a device (at most 80% wide) is on the stage
                    assertTrue(Math.abs(p.dx) >= 360f);
                }
            }
        }
    }

    @Test
    public void halfwayThroughASwipeBothDevicesAreOnTheStageAndNeitherOverlapsTheOther() {
        // a device is at most 80% of the stage wide; at half a page both are drawn at 0.94 scale: their gap stays open
        StageGeometry.Pose a = StageGeometry.pose(0, 0.5f, 360f), b = StageGeometry.pose(1, 0.5f, 360f);
        assertTrue(a.visible && b.visible);
        assertEquals(-180f, a.dx, 0.01f);
        assertEquals(180f, b.dx, 0.01f);
        float half = 0.80f * 360f * a.scale / 2;
        assertTrue(a.dx + half <= b.dx - half + 0.01f || a.scale < 1f);
        assertTrue(a.scale < 1f && a.alpha < 1f);
        assertEquals(a.scale, b.scale, 0.0001f);
    }

    @Test
    public void aDragFollowsTheFingerOnePageToThePage() {
        // the finger moves left by one stage width: the next system is in the middle
        assertEquals(1f, StageGeometry.dragPos(0f, -360f, 360f, 4), 0.001f);
        assertEquals(0.5f, StageGeometry.dragPos(0f, -180f, 360f, 4), 0.001f);
        assertEquals(1.25f, StageGeometry.dragPos(2f, 270f, 360f, 4), 0.001f);
        assertEquals(2f, StageGeometry.dragPos(2f, 0f, 360f, 4), 0.001f);
    }

    @Test
    public void pullingPastTheFirstOrLastGivesWayAndIsBounded() {
        // before the first (finger to the right) and after the last (finger to the left)
        float first = StageGeometry.dragPos(0f, 180f, 360f, 4);
        assertTrue(first < 0f && first > -0.5f * 0.56f - 0.01f);
        assertTrue(Math.abs(first) < 0.5f);                       // less than the finger moved
        float last = StageGeometry.dragPos(3f, -180f, 360f, 4);
        assertTrue(last > 3f && last - 3f < 0.5f);
        // an enormous pull never goes past RUBBER_MAX
        assertTrue(StageGeometry.dragPos(0f, 100000f, 360f, 4) > -StageGeometry.RUBBER_MAX - 0.001f);
        assertTrue(StageGeometry.dragPos(3f, -100000f, 360f, 4) < 3f + StageGeometry.RUBBER_MAX + 0.001f);
        // monotone: pulling further moves further
        assertTrue(StageGeometry.dragPos(0f, 300f, 360f, 4) < StageGeometry.dragPos(0f, 100f, 360f, 4));
        // one system: both directions give way
        assertTrue(StageGeometry.dragPos(0f, 100f, 360f, 1) < 0f);
        assertTrue(StageGeometry.dragPos(0f, -100f, 360f, 1) > 0f);
    }

    private static final float FLING = 500f * 2f;      // 500 dp/s on a 2x screen

    @Test
    public void aSlowReleaseSettlesOnTheNearerSystem() {
        assertEquals(1, StageGeometry.settle(0f, 0.6f, 0f, FLING, 4));
        assertEquals(0, StageGeometry.settle(0f, 0.4f, 0f, FLING, 4));
        assertEquals(1, StageGeometry.settle(2f, 1.4f, 0f, FLING, 4));
        assertEquals(2, StageGeometry.settle(2f, 1.6f, 100f, FLING, 4));
    }

    @Test
    public void aFlingMovesOneSystemOnEvenFromAShortDrag() {
        // finger to the left (negative speed): the next one; to the right: the one before
        assertEquals(1, StageGeometry.settle(0f, 0.1f, -3000f, FLING, 4));
        assertEquals(1, StageGeometry.settle(2f, 1.9f, 3000f, FLING, 4));
        assertEquals(3, StageGeometry.settle(2f, 2.2f, -1200f, FLING, 4));
        // never more than one, however fast
        assertEquals(1, StageGeometry.settle(0f, 0.6f, -90000f, FLING, 4));
        // a slower move than the fling speed does not count as one
        assertEquals(0, StageGeometry.settle(0f, 0.1f, -400f, FLING, 4));
    }

    @Test
    public void aFlingAgainstTheDragIsIgnored() {
        // dragged most of the way to the next (pos 0.8) but the finger flicks back to the right at the end: the nearer wins
        assertEquals(1, StageGeometry.settle(0f, 0.8f, 3000f, FLING, 4));
    }

    @Test
    public void theEdgesDoNotWrap() {
        assertEquals(0, StageGeometry.settle(0f, -0.3f, 0f, FLING, 4));
        assertEquals(0, StageGeometry.settle(0f, -0.3f, 5000f, FLING, 4));
        assertEquals(3, StageGeometry.settle(3f, 3.3f, 0f, FLING, 4));
        assertEquals(3, StageGeometry.settle(3f, 3.1f, -5000f, FLING, 4));
        assertEquals(0, StageGeometry.settle(0f, 0f, 0f, FLING, 1));
        assertEquals(0, StageGeometry.settle(0f, 0.4f, -9000f, FLING, 1));
        assertEquals(0, StageGeometry.settle(0f, 0f, 0f, FLING, 0));
    }

    @Test
    public void twoSystemsSettleOnlyOnTheTwo() {
        assertEquals(1, StageGeometry.settle(0f, 0.7f, 0f, FLING, 2));
        assertEquals(1, StageGeometry.settle(1f, 1.4f, -4000f, FLING, 2));
        assertEquals(0, StageGeometry.settle(1f, 0.2f, 0f, FLING, 2));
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

