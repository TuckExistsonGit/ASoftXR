package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import org.junit.Test;

/** The rooted boot screen's story: the two packs' frames in order, ahead of the ring, then away, and back. */
public class BootStoryTest {
    // the packs as rendered
    private static final int[] R_FIRST = {0, 30, 72, 105}, R_COUNT = {30, 42, 33, 48}, R_MS = {1050, 1400, 1100, 1600};
    private static final int R_FRAMES = 155;
    private static final int[] S_FIRST = {0, 18, 60, 93, 113, 149, 161, 201, 281};
    private static final int[] S_COUNT = {18, 42, 33, 20, 36, 12, 40, 80, 64};
    private static final int[] S_MS = {600, 1400, 1100, 800, 1500, 500, 1500, 1900, 1800};
    private static final int S_FRAMES = 346;
    private static final int TREE = 153, STILL = 154;

    private static BootStory story(boolean back) {
        return new BootStory(R_FIRST, R_COUNT, R_MS, R_FRAMES, 720, S_FIRST, S_COUNT, S_MS, S_FRAMES, 720, back);
    }

    private static int rooted(int frame) {
        return BootFrames.id(BootStory.ROOTED, frame, false);
    }

    private static int seed(int frame, boolean eyes) {
        return BootFrames.id(BootStory.SEED, frame, eyes);
    }

    /** The stages of this phone's rooted starts (s after the spawn): the ring reads them from the log. */
    private static int stageAt(double s) {
        if (s >= 27.4) {
            return 10;
        }
        if (s >= 25.3) {
            return 8;
        }
        if (s >= 18.2) {
            return 7;
        }
        if (s >= 5.2) {
            return 6;
        }
        if (s >= 5.0) {
            return 4;
        }
        if (s >= 2.7) {
            return 3;
        }
        return 1;
    }

    @Test
    public void theStoryRunsAheadOfTheRing() {
        assertEquals(1.0, BootStory.targetOf(0f), 1e-9);
        assertEquals(4.0, BootStory.targetOf(3f), 1e-9);
        assertEquals(7.0, BootStory.targetOf(6f), 1e-9);
        assertEquals(7.75, BootStory.targetOf(6.5f), 1e-9);
        assertEquals(8.485, BootStory.targetOf(6.99f), 1e-3);
        assertEquals(9.0, BootStory.targetOf(7f), 1e-9);
        assertEquals(9.0, BootStory.targetOf(10f), 1e-9);
    }

    @Test
    public void onThisPhonesRootedStartsTheRobotIsGoneTwoSecondsBeforeTheFirstFrame() {
        for (long step : new long[] {33, 100}) {
            RootedBootMotion ring = new RootedBootMotion();
            BootStory s = story(false);
            long gone = -1, whole = -1;
            for (long t = 0; t <= 30_000; t += step) {
                s.tick(t, ring.ring(t, stageAt(t / 1000.0)), false);
                if (whole < 0 && s.position() >= 9.0 - 1e-9) {
                    whole = t;
                }
                if (gone < 0 && s.treeAlone()) {
                    gone = t;
                }
            }
            assertTrue("whole " + whole, whole > 0);
            assertTrue("gone " + gone + " step " + step, gone > 0 && gone <= 27_400 - 2_000);
            // the hold and the away are time-driven: HOLD + AWAY after the picture is whole
            assertEquals(whole + BootStory.HOLD_MS + 1600, gone, 2 * step + 1);
        }
    }

    @Test
    public void theFramesGoFromTheRootedPackToTheOtherWithTheEyesShutAndAwayAtTheEnd() {
        BootStory s = story(false);
        s.tick(0, 0f, false);
        assertEquals(rooted(0), s.frameA());
        assertEquals(rooted(1), s.frameB());
        // part 2's last frame leads on to the other pack's part 3, with the eyes over it
        s.tick(1000, 8f, false);       // only to set the aim; then walk to the end of part 2
        BootStory t = story(false);
        long now = 0;
        t.tick(now, 3f, false);
        int last = -1;
        boolean sawSeam = false;
        for (int i = 0; i < 400; i++) {
            now += 33;
            t.tick(now, 3f, false);
            if (t.frameA() == rooted(104)) {
                assertEquals(seed(93, true), t.frameB());
                sawSeam = true;
            }
            last = t.frameA();
        }
        assertTrue(sawSeam);
        // aimed at 4.0: the head stopped at the end of part 3, the other pack's frames, eyes laid over
        assertEquals(seed(113, true), last);
        // the whole picture is the other pack's end picture
        BootStory u = story(false);
        now = 0;
        for (int i = 0; i < 700; i++) {
            u.tick(now, 7f, false);
            now += 33;
            if (u.position() >= 9.0 - 1e-9) {
                assertEquals(seed(S_FRAMES - 1, true), u.frameA());
                assertEquals(seed(S_FRAMES - 1, true), u.frameB());
                break;
            }
        }
        assertTrue(u.position() >= 9.0 - 1e-9);
        // held 700 ms, then away from its first frame
        for (long t2 = 0; t2 < 600; t2 += 33) {
            now += 33;
            u.tick(now, 7f, false);
        }
        assertEquals(seed(S_FRAMES - 1, true), u.frameA());
        for (long t2 = 0; t2 < 300; t2 += 33) {
            now += 33;
            u.tick(now, 7f, false);
        }
        assertTrue(u.frameA() >= rooted(105) && u.frameA() < rooted(153));
        assertTrue(u.moving(0));
        for (long t2 = 0; t2 < 1700; t2 += 33) {
            now += 33;
            u.tick(now, 7f, false);
        }
        assertEquals(rooted(TREE), u.frameA());
        assertEquals(rooted(TREE), u.frameB());
        assertTrue(u.treeAlone());
        assertFalse(u.moving(0));
    }

    @Test
    public void aFailedStartKeepsThePictureWhereItIs() {
        BootStory s = story(false);
        long now = 0;
        for (int i = 0; i < 100; i++) {
            s.tick(now, 4f, false);
            now += 33;
        }
        double at = s.position();
        int a = s.frameA();
        for (int i = 0; i < 300; i++) {
            s.tick(now, 4f, true);
            now += 33;
        }
        assertEquals(at, s.position(), 0);
        assertEquals(a, s.frameA());
        assertFalse(s.moving(0));
        // the stalls of a frozen picture do not count when it goes on
        s.tick(now, 4f, false);
        assertEquals(at, s.position(), 0.2);
    }

    @Test
    public void aFirstStartWaitsInsideItsPart() {
        RootedBootMotion ring = new RootedBootMotion();
        BootStory s = story(false);
        double last = 0;
        // stage 5 for ten minutes: the story creeps with the ring but never finishes the part it is in
        for (long t = 0; t <= 600_000; t += 100) {
            s.tick(t, ring.ring(t, 5), false);
            assertTrue(s.position() >= last - 1e-9);
            last = s.position();
        }
        assertTrue(last < 7.0);
        assertFalse(s.treeAlone());
    }

    @Test
    public void theWayBackPlaysAwayInReverseHoldsAndOpensTheEyesAtTheLastStep() {
        BootStory s = story(true);
        long closing = RootedBootMotion.CLOSE_MS;
        s.tickBack(1000, 0, 0);
        assertEquals(rooted(TREE), s.frameA());
        s.tickBack(1000 + closing - 1, closing - 1, 1);
        assertEquals(rooted(TREE), s.frameA());
        // a third of the way through the reverse: a frame from the middle of away
        s.tickBack(3000, closing + 1600 / 3, 2);
        assertTrue(s.frameA() > rooted(105) && s.frameA() < rooted(TREE));
        assertTrue(s.moving(closing + 1600 / 3));
        // done: the robot is back with shut eyes, held while the return goes on
        s.tickBack(4000, closing + 1700, 4);
        assertEquals(rooted(105), s.frameA());
        assertEquals(0f, s.fraction(), 0f);
        assertFalse(s.moving(closing + 1700));
        // the last step: a cross-fade to the other pack's last frame with the eyes open, in 300 ms
        s.tickBack(5000, closing + 2700, 5);
        assertEquals(rooted(105), s.frameA());
        assertEquals(seed(S_FRAMES - 1, false), s.frameB());
        assertEquals(0f, s.fraction(), 0.01f);
        assertTrue(s.moving(closing + 2700));
        s.tickBack(5150, closing + 2850, 5);
        assertEquals(0.5f, s.fraction(), 0.01f);
        s.tickBack(5300, closing + 3000, 5);
        assertEquals(seed(S_FRAMES - 1, false), s.frameA());
        assertEquals(seed(S_FRAMES - 1, false), s.frameB());
        assertFalse(s.moving(closing + 3000));
    }

    @Test
    public void aReturnThatEndsSoonerNeedsNoAnimation() {
        // nothing in the story waits: any tick gives a picture, at any step, from any time
        BootStory s = story(true);
        for (int step = 0; step <= 5; step++) {
            s.tickBack(10 + step, 10 + step, step);
            assertTrue(s.frameA() >= 0 && s.frameB() >= 0);
        }
    }

    @Test
    public void packsThatAreNotTheStorysAreRefused() {
        try {
            new BootStory(R_FIRST, R_COUNT, R_MS, R_FRAMES + 1, 720, S_FIRST, S_COUNT, S_MS, S_FRAMES, 720, false);
            fail();
        } catch (IllegalArgumentException expected) {
            // the rooted pack declares two frames after its parts
        }
        try {
            new BootStory(R_FIRST, R_COUNT, R_MS, R_FRAMES, 720, S_FIRST, S_COUNT, S_MS, S_FRAMES, 640, false);
            fail();
        } catch (IllegalArgumentException expected) {
            // pictures of two sizes cannot be laid over each other
        }
    }

    private static BootPack real(String name, int extra) throws IOException {
        File f = new File("src/main/assets/boot/" + name);
        if (!f.isFile()) {
            return null;
        }
        BootPack p = BootPack.parse(ByteBuffer.wrap(Files.readAllBytes(f.toPath())), extra);
        assertNotNull(name, p);
        return p;
    }

    @Test
    public void bothRealPacksMakeAStoryAndEveryFrameItNamesIsThereAndIsAWebP() throws IOException {
        BootPack rooted = real("boot-seed-rooted.pack", 2);
        BootPack seed = real("boot-seed.pack", 1);
        if (rooted == null || seed == null) {
            return;     // run from another folder
        }
        assertEquals(4, rooted.parts());
        assertEquals(rooted.frames() - 2, rooted.firstFrame(3) + rooted.frameCount(3));
        assertEquals(2, rooted.extraFrames());
        assertEquals(9, seed.parts());
        assertEquals(rooted.side(), seed.side());
        BootPack[] packs = {seed, rooted};
        byte[] into = new byte[Math.max(rooted.longestFrame(), seed.longestFrame())];
        for (boolean back : new boolean[] {false, true}) {
            BootStory s = new BootStory(rooted, seed, back);
            RootedBootMotion ring = new RootedBootMotion();
            for (long t = 0; t <= 40_000; t += 33) {
                if (back) {
                    s.tickBack(t, t, t > 20_000 ? 5 : t > 5_000 ? 3 : 1);
                } else {
                    s.tick(t, ring.ring(t, stageAt(t / 1000.0)), false);
                }
                for (int id : new int[] {s.frameA(), s.frameB(), s.frameAhead()}) {
                    BootPack p = packs[BootFrames.packOf(id)];
                    int frame = BootFrames.frameOf(id);
                    assertTrue("frame " + frame + " at " + t, frame >= 0 && frame < p.frames());
                    p.readFrame(frame, into);
                    assertEquals('R', into[0]);
                    assertEquals('W', into[8]);
                }
                assertTrue(s.fraction() >= 0f && s.fraction() < 1.0001f);
            }
        }
        // the rooted pack's last still is where the shut eyes are cut from: the rectangle lies inside it
        assertTrue(250 + 220 <= rooted.side() && 280 + 55 <= rooted.side());
    }
}
