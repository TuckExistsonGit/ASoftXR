package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The playhead of the rootless boot screen's animation. */
public class BootPlayTest {
    // the pack as rendered: nine parts, the end picture after them
    private static final int[] COUNT = {18, 42, 33, 20, 36, 12, 40, 80, 64};
    private static final int[] MS = {600, 1400, 1100, 800, 1500, 500, 1500, 1900, 1800};
    private static final double EPS = 1e-6;

    private static BootPlay play() {
        int[] first = new int[COUNT.length];
        int frames = 0;
        for (int i = 0; i < COUNT.length; i++) {
            first[i] = frames;
            frames += COUNT[i];
        }
        return new BootPlay(first, COUNT, MS, frames + 1);
    }

    /** The time in ms the playhead needs to go from {@code from} to {@code to} at the natural speeds. */
    private static double naturalMs(double from, double to) {
        double ms = 0;
        double at = from;
        while (at < to - 1e-12) {
            int i = Math.min(MS.length - 1, (int) Math.floor(at + 1e-12));
            double stop = Math.min(to, i + 1);
            ms += (stop - at) * MS[i];
            at = stop;
        }
        return ms;
    }

    @Test
    public void theFirstTickMovesNothingAndTheTargetIsOnePartAheadOfTheRing() {
        BootPlay p = play();
        p.tick(1000, 0f);
        assertEquals(0.0, p.position(), EPS);
        assertEquals(1.0, p.targetOf(0f), EPS);
        assertEquals(5.5, p.targetOf(4.5f), EPS);
        assertEquals(9.0, p.targetOf(8f), EPS);
        assertEquals(9.0, p.targetOf(10f), EPS);
        assertEquals(0, p.frameA());
        assertEquals(1, p.frameB());
        assertEquals(0f, p.fraction(), 0f);
    }

    @Test
    public void thePartsPlayNoFasterThanTheirOwnTime() {
        BootPlay p = play();
        p.tick(0, 5f);
        // 600 ms of time is the lid part and not a bit more, whatever the ring says
        for (long t = 33; t <= 594; t += 33) {
            p.tick(t, 5f);
        }
        assertTrue(p.position() < 1.0);
        assertTrue(p.playing());
        p.tick(627, 5f);
        assertEquals(1.0 + 27.0 / 1400, p.position(), 0.02);
        assertTrue(p.playing());
    }

    @Test
    public void leftoverTimeGoesOnIntoTheNextPart() {
        BootPlay p = play();
        p.tick(0, 5f);
        // ticks of 100 ms: the lid part ends in the sixth, and the rest of that tick plays part 1
        for (int i = 1; i <= 6; i++) {
            p.tick(i * 100, 5f);
        }
        assertEquals(naturalMs(0, p.position()), 600, 1.0);
        p.tick(700, 5f);
        assertEquals(700, naturalMs(0, p.position()), 1.0);
    }

    @Test
    public void aGapOverOneHundredMsCountsAsOneHundred() {
        BootPlay p = play();
        p.tick(0, 10f);
        p.tick(5000, 10f);
        assertEquals(naturalMs(0, p.position()), 100, 1.0);
        p.tick(5000 + 99, 10f);
        assertEquals(naturalMs(0, p.position()), 199, 1.0);
    }

    @Test
    public void itNeverGoesBackWhileTheRingDoesNot() {
        BootPlay p = play();
        double last = 0;
        float[] rings = {0, 0, 1, 1.4f, 2, 2.2f, 5, 5.3f, 7, 7.8f, 8, 10, 10};
        long t = 0;
        for (float ring : rings) {
            for (int i = 0; i < 80; i++) {
                p.tick(t, ring);
                assertTrue(p.position() >= last - EPS);
                last = p.position();
                t += 33;
            }
        }
        assertTrue(p.whole());
        assertEquals(COUNT.length, p.position(), EPS);
    }

    @Test
    public void aNewBootRestartsFromTheNewTarget() {
        BootPlay p = play();
        long t = 0;
        for (int i = 0; i < 400; i++) {
            p.tick(t, 6f);
            t += 33;
        }
        assertTrue(p.position() > 6.5);
        // the ring fell: the engine began a new boot
        p.tick(t, 1f);
        assertEquals(2.0, p.position(), EPS);
        assertFalse(p.playing());
        t += 33;
        p.tick(t, 1f);
        assertEquals(2.0, p.position(), EPS);
    }

    @Test
    public void snapToPutsTheHeadThereWithNoReplay() {
        BootPlay p = play();
        p.snapTo(p.targetOf(7.3f));
        assertEquals(8.3, p.position(), EPS);
        p.tick(10_000, 7.3f);
        p.tick(10_033, 7.3f);
        assertEquals(8.3, p.position(), 0.001);
        p.snapTo(50);
        assertTrue(p.whole());
        p.snapTo(-3);
        assertEquals(0.0, p.position(), 0);
    }

    @Test
    public void framesAreNeighboursAndTheFractionBlendsThem() {
        BootPlay p = play();
        // half way through the lid part: frame 9 of 18, no blend
        p.snapTo(0.5);
        assertEquals(9, p.frameA());
        assertEquals(10, p.frameB());
        assertEquals(0f, p.fraction(), 0.001f);
        // a quarter of a frame further
        p.snapTo(0.5 + 0.25 / 18);
        assertEquals(9, p.frameA());
        assertEquals(0.25f, p.fraction(), 0.001f);
        // the last frame of a part leads on to the first of the next
        p.snapTo(1.0 - 0.5 / 18);
        assertEquals(17, p.frameA());
        assertEquals(18, p.frameB());
        assertEquals(0.5f, p.fraction(), 0.001f);
        // the last part's last frame leads on to the end picture
        p.snapTo(9.0 - 0.5 / 64);
        assertEquals(344, p.frameA());
        assertEquals(345, p.frameB());
        // the whole picture: the end picture alone
        p.snapTo(9);
        assertEquals(345, p.frameA());
        assertEquals(345, p.frameB());
        assertEquals(0f, p.fraction(), 0f);
    }

    /** The phone's real stage times (s after the spawn): the ring as RootedBootMotion fills it, the playhead behind it. */
    private static int stageAt(double s) {
        if (s >= 41.3) {
            return 10;
        }
        if (s >= 35.4) {
            return 8;
        }
        if (s >= 24.7) {
            return 7;
        }
        if (s >= 5.6) {
            return 6;
        }
        if (s >= 5.1) {
            return 4;
        }
        if (s >= 2.9) {
            return 3;
        }
        return 1;
    }

    @Test
    public void onThisPhonesRealTimesThePictureIsWholeThreeSecondsBeforeTheFirstFrame() {
        RootedBootMotion ring = new RootedBootMotion();
        BootPlay p = play();
        double whole = -1;
        double last = 0;
        double wholeAfterStage8 = -1;
        for (long t = 0; t <= 45_000; t += 33) {
            float v = ring.ring(t, stageAt(t / 1000.0));
            double before = p.position();
            p.tick(t, v);
            assertTrue("never back at " + t, p.position() >= last - EPS);
            // never faster than the part's own time (a tick counts at most 100 ms)
            assertTrue("rate at " + t, naturalMs(before, p.position()) <= 33.5);
            last = p.position();
            if (whole < 0 && p.whole()) {
                whole = t / 1000.0;
            }
        }
        assertTrue("whole at " + whole, whole > 0 && whole <= 41.3 - 3.0);
        // and not before stage 8 was read: the lid, then each stage's own motion in its time
        assertTrue("whole at " + whole, whole >= 35.4);
    }

    @Test
    public void whileAStageLastsThePictureCreepsWithTheRingAndNeverFinishesItsPart() {
        RootedBootMotion ring = new RootedBootMotion();
        BootPlay p = play();
        double at30 = 0, at34 = 0;
        for (long t = 0; t <= 34_000; t += 100) {
            p.tick(t, ring.ring(t, stageAt(t / 1000.0)));
            if (t == 30_000) {
                at30 = p.position();
            }
            at34 = p.position();
        }
        // in stage 7 (from 24.7 s) the head is in part 7 or just in part 8: it moves slowly and is not whole
        assertTrue(at30 > 7.9 && at30 < 9.0);
        assertTrue(at34 >= at30);
        assertFalse(p.whole());
        assertFalse(p.playing());
    }

    @Test
    public void tickToAimsWhereItIsToldAndHoldKeepsTheHeadStill() {
        BootPlay p = play();
        p.tickTo(0, 9.0, false);
        for (long t = 33; t <= 330; t += 33) {
            p.tickTo(t, 9.0, false);
        }
        double at = p.position();
        assertTrue(at > 0.4 && at < 0.6);
        // a stall of the screen: the head waits and goes on from the time of the last look
        p.hold(330);
        p.hold(5000);
        p.tickTo(5033, 9.0, false);
        assertEquals(at + 33.0 / 600, p.position(), 0.001);
        assertEquals(Math.min(345, p.frameB() + 1), p.frameAhead());
        p.tickTo(5066, 2.0, true);
        assertEquals(2.0, p.position(), EPS);
    }
}
