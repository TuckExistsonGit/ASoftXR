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

/** The boot screens' story: the playhead, the hold, part 9 by the clock, the way back's clip, the letters. */
public class BootStoryTest {
    private static BootPack real(String name) throws IOException {
        File f = new File("src/main/assets/boot/" + name);
        if (!f.isFile()) {
            return null;
        }
        BootPack p = BootPack.parse(ByteBuffer.wrap(Files.readAllBytes(f.toPath())));
        assertNotNull(name, p);
        return p;
    }

    private static int id(int frame) {
        return BootFrames.id(0, frame);
    }

    /** The stages of this phone's rootless starts (s after the spawn). */
    private static int rootlessStage(double s) {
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

    /** The stages of this phone's rooted starts. */
    private static int rootedStage(double s) {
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
    public void theMakingRunsByTheClockAPartAtItsSpeedThenARest() throws IOException {
        BootPack pack = real("boot-seed.pack");
        if (pack == null) {
            return;
        }
        BootStory s = new BootStory(pack, 400, false);
        // parts of 600, 1400, 1100 ... ms, one right after the other (no rest: the stops read as a stutter)
        assertEquals(0L, BootStory.REST_MS);
        assertEquals(0.0, s.aimAt(0), 1e-9);
        assertEquals(0.5, s.aimAt(300), 1e-9);
        assertEquals(1.0, s.aimAt(600), 1e-9);
        assertEquals(1.5, s.aimAt(600 + 700), 1e-9);
        assertEquals(2.0, s.aimAt(2000), 1e-9);
        assertEquals(2.5, s.aimAt(2000 + 550), 1e-9);
        assertEquals(11_100 + 8 * BootStory.REST_MS, s.buildMs());
        assertEquals(9.0, s.aimAt(s.buildMs()), 1e-9);
        assertEquals(9.0, s.aimAt(600_000), 1e-9);
        assertFalse(BootStory.atEnd(6.99f));
        assertTrue(BootStory.atEnd(7f));
    }

    @Test
    public void aBootThatStandsInOneStageDoesNotHoldThePicture() throws IOException {
        BootPack pack = real("boot-seed.pack");
        if (pack == null) {
            return;
        }
        // the ring never leaves stage 1; the picture is whole when its own time is up, and part 9 plays
        BootStory s = new BootStory(pack, 400, false);
        for (long t = 0; t <= 20_000; t += 33) {
            s.tick(t, 1f, false);
        }
        assertEquals(9.0, s.position(), 1e-9);
        assertTrue(s.finished());
        // and the same picture with the ring full from the first moment: no faster
        BootStory u = new BootStory(pack, 400, false);
        long whole = -1;
        for (long t = 0; t <= 20_000; t += 33) {
            u.tick(t, 10f, false);
            if (whole < 0 && u.position() >= 9.0 - 1e-9) {
                whole = t;
            }
        }
        assertEquals(u.buildMs(), whole, 67);
    }

    @Test
    public void whereItIsAskedPartNinePlaysAgainForAsLongAsTheBootTakes() throws IOException {
        BootPack pack = real("boot-seed.pack");
        if (pack == null) {
            return;
        }
        BootStory s = new BootStory(pack, 400, false, true);
        long now = 0;
        while (!s.finished()) {
            s.tick(now += 33, 6f, false);
            assertTrue(now < 30_000);
        }
        assertEquals(id(419), s.frameA());
        assertFalse(s.moving());
        assertTrue(s.creeping());
        // the last frame stays for LOOP_EVERY_MS, then part 9 again, then the last frame again; twice over
        for (int round = 0; round < 2; round++) {
            long from = now;
            while (!s.moving()) {
                s.tick(now += 100, 6f, false);
                assertTrue(now - from < 10_000);
            }
            assertEquals(BootStory.LOOP_EVERY_MS, now - from, 201);
            assertTrue(s.frameA() >= id(345) && s.frameA() < id(419));
            long began = now;
            boolean middle = false;
            while (s.moving()) {
                s.tick(now += 33, 6f, false);
                middle |= s.frameA() > id(360) && s.frameA() < id(410);
            }
            assertTrue(middle);
            assertEquals(2450, now - began, 100);
            assertEquals(id(419), s.frameA());
            assertTrue(s.finished());
        }
        // the rooted story never does, and neither does one that was not asked to
        BootPack rooted = real("boot-seed-rooted.pack");
        BootStory r = new BootStory(rooted, 700, true, true);
        for (long t = 0; t <= 60_000; t += 33) {
            r.tick(t, 10f, false);
        }
        assertTrue(r.finished());
        assertFalse(r.moving());
        assertFalse(r.creeping());
    }

    @Test
    public void rootlessTheEyeRollEndsBeforeTheFirstFrameOnTheS25sTimes() throws IOException {
        BootPack pack = real("boot-seed.pack");
        if (pack == null) {
            return;
        }
        assertEquals(10, pack.parts());
        assertEquals(420, pack.frames());
        for (long step : new long[] {33, 100}) {
            RootedBootMotion ring = new RootedBootMotion();
            BootStory s = new BootStory(pack, BootStory.ROOTLESS_HOLD_MS, false);
            long whole = -1, begun = -1, done = -1;
            for (long t = 0; t <= 45_000; t += step) {
                s.tick(t, ring.ring(t, rootlessStage(t / 1000.0)), false);
                if (whole < 0 && s.position() >= 9.0 - 1e-9) {
                    whole = t;
                }
                if (begun < 0 && s.tailBegun()) {
                    begun = t;
                }
                if (done < 0 && s.finished()) {
                    done = t;
                }
            }
            assertEquals(s.buildMs(), whole, 2 * step + 1);
            assertEquals(whole + 400, begun, 2 * step + 1);
            assertEquals(begun + 2450, done, 2 * step + 1);
            assertTrue("done " + done + " step " + step, done <= 41_300);
            assertEquals(id(419), s.frameA());
            assertEquals(id(419), s.frameB());
        }
    }

    @Test
    public void rootedTheRobotIsGoneTwoSecondsBeforeTheFirstFrameOnTheS25sTimes() throws IOException {
        BootPack pack = real("boot-seed-rooted.pack");
        if (pack == null) {
            return;
        }
        assertEquals(10, pack.parts());
        assertEquals(406, pack.frames());
        for (long step : new long[] {33, 100}) {
            RootedBootMotion ring = new RootedBootMotion();
            BootStory s = new BootStory(pack, BootStory.ROOTED_HOLD_MS, true);
            long whole = -1, done = -1, begun = -1, end = -1;
            for (long t = 0; t <= 30_000; t += step) {
                float v = ring.ring(t, rootedStage(t / 1000.0));
                s.tick(t, v, false);
                if (end < 0 && BootStory.atEnd(v)) {
                    end = t;
                }
                if (begun < 0 && s.tailBegun()) {
                    begun = t;
                }
                if (whole < 0 && s.position() >= 9.0 - 1e-9) {
                    whole = t;
                }
                if (done < 0 && s.finished()) {
                    done = t;
                }
            }
            assertTrue("whole " + whole, whole > 0);
            assertTrue("done " + done + " step " + step, done > 0 && done <= 27_400 - 2_000);
            // the picture is whole by its own time; the robot goes when the ring says the boot is at its end
            assertEquals(s.buildMs(), whole, 2 * step + 1);
            assertTrue("end " + end + " whole " + whole, end > whole);
            assertEquals(end + 700, begun, 2 * step + 1);
            assertEquals(begun + 1600, done, 2 * step + 1);
            assertEquals(id(405), s.frameA());
        }
    }

    @Test
    public void theBuildThenTheHoldThenPartNineByTheClockThenTheLastFrame() throws IOException {
        BootPack pack = real("boot-seed.pack");
        if (pack == null) {
            return;
        }
        BootStory s = new BootStory(pack, 400, false);
        long now = 0;
        s.tick(now, 0f, false);
        assertEquals(id(0), s.frameA());
        assertEquals(id(1), s.frameB());
        // the ring is full: the build ends with the whole picture, which is part 9's first frame
        while (s.position() < 9.0 - 1e-9) {
            now += 33;
            s.tick(now, 10f, false);
            assertTrue(now < 20_000);
        }
        assertEquals(id(345), s.frameA());
        assertEquals(id(345), s.frameB());
        assertTrue(s.moving());
        // the hold: 400 ms of the same picture
        for (int i = 0; i < 10; i++) {
            now += 33;
            s.tick(now, 10f, false);
        }
        assertEquals(id(345), s.frameA());
        assertFalse(s.tailBegun());
        // then part 9 plays by the clock
        for (int i = 0; i < 20; i++) {
            now += 33;
            s.tick(now, 10f, false);
        }
        assertTrue(s.tailBegun());
        assertTrue(s.frameA() > id(345) && s.frameA() < id(419));
        assertFalse(s.finished());
        for (int i = 0; i < 100; i++) {
            now += 33;
            s.tick(now, 10f, false);
        }
        assertTrue(s.finished());
        assertFalse(s.moving());
        assertEquals(id(419), s.frameA());
        // never twice in one start: the ring falls (a new boot) and fills again
        for (long t = 0; t < 30_000; t += 33) {
            now += 33;
            s.tick(now, t < 1000 ? 1f : 10f, false);
            if (s.position() >= 9.0 - 1e-9) {
                assertEquals(id(419), s.frameA());
                assertTrue(s.finished());
            }
        }
        assertTrue(s.position() >= 9.0 - 1e-9);
    }

    @Test
    public void aBoxStorysPackBringsItsOwnWaitAndItPlaysAgainAndAgain() throws IOException {
        for (String name : new String[] {"boot-mac.pack", "boot-watch.pack", "boot-ios16.pack", "boot-duo.pack", "boot-vision.pack"}) {
            BootPack pack = real(name);
            if (pack == null) {
                return;
            }
            assertEquals(name, 11, pack.parts());
            int w0 = pack.firstFrame(10), last = pack.frames() - 1;
            assertEquals(last, w0 + pack.frameCount(10));
            BootStory s = new BootStory(pack, 400, false);
            long now = 0;
            while (!s.finished()) {
                s.tick(now += 33, 3f, false);
                assertTrue(now < 40_000);
                assertTrue(name, BootFrames.frameOf(s.frameB()) <= w0);
            }
            // part 9 ends on the wait's first picture
            assertEquals(id(w0), s.frameA());
            for (int round = 0; round < 3; round++) {
                long from = now;
                while (!s.moving()) {
                    s.tick(now += 100, 3f, false);
                    assertTrue(now - from < 5_000);
                }
                assertEquals(BootStory.WAIT_EVERY_MS, now - from, 201);
                long began = now;
                boolean middle = false;
                while (s.moving()) {
                    s.tick(now += 33, 3f, false);
                    int f = BootFrames.frameOf(s.frameA());
                    assertTrue(name + " " + f, f >= w0 && f <= last);
                    middle |= f > w0 + 5 && f < last - 5;
                }
                assertTrue(middle);
                assertEquals(pack.durationMs(10), now - began, 100);
            }
            // with root the pack's wait is never played
            BootStory r = new BootStory(pack, 700, true);
            for (long t = 0; t <= 60_000; t += 33) {
                r.tick(t, 10f, false);
                assertTrue(BootFrames.frameOf(r.frameB()) <= w0);
            }
            assertFalse(r.moving());
        }
    }

    @Test
    public void iOs7sPackWaitsWithoutABreakAndBringsItsOpening() throws IOException {
        BootPack pack = real("boot-ios7.pack");
        if (pack == null) {
            return;
        }
        assertEquals(12, pack.parts());
        // a full screen picture: under the ring, and its wait and its opening each begin on a keyframe of the video
        assertFalse(pack.overRing());
        assertTrue(pack.video());
        int w0 = pack.firstFrame(10), o0 = pack.firstFrame(11);
        assertEquals(w0, pack.keyAtOrBefore(w0));
        assertEquals(o0, pack.keyAtOrBefore(o0));
        assertEquals(RootedBootMotion.LOCK_CLIP_MS, pack.durationMs(11));
        assertEquals(0f, pack.layout(0), 0f);
        assertEquals(1f, pack.layout(w0), 0f);
        BootStory s = new BootStory(pack, 400, false);
        assertTrue(s.hasOpening());
        long now = 0;
        while (!s.finished()) {
            s.tick(now += 33, 3f, false);
            assertTrue(now < 40_000);
        }
        int rounds = 0, before = w0;
        for (long end = now + 3 * pack.durationMs(10) + 200; now < end; ) {
            s.tick(now += 33, 10f, false);
            int f = BootFrames.frameOf(s.frameA());
            // the loop's last picture blends into its own first one, never into the opening
            assertTrue(f >= w0 && f < o0);
            assertTrue(BootFrames.frameOf(s.frameB()) >= w0 && BootFrames.frameOf(s.frameB()) < o0);
            assertTrue(BootFrames.frameOf(s.frameAhead()) < o0);
            rounds += f < before ? 1 : 0;
            before = f;
        }
        assertEquals(3, rounds);
        // the guest draws: from the picture that showed into the opening, which ends on the pack's last picture
        int showed = s.frameA();
        s.open(0);
        assertEquals(showed, s.frameA());
        assertEquals(id(o0), s.frameB());
        assertEquals(0f, s.fraction(), 0f);
        s.open(BootStory.OPEN_CROSS_MS / 2);
        assertEquals(showed, s.frameA());
        assertEquals(0.5f, s.fraction(), 0.01f);
        s.open(600);
        assertEquals(o0 + pack.frameCount(11) / 2, BootFrames.frameOf(s.frameA()));
        assertTrue(s.moving());
        s.open(10_000);
        assertEquals(id(pack.frames() - 1), s.frameA());
    }

    @Test
    public void aNewBootWhilePartNinePlaysEndsItForGood() throws IOException {
        BootPack pack = real("boot-seed.pack");
        if (pack == null) {
            return;
        }
        BootStory s = new BootStory(pack, 400, false);
        long now = 0;
        while (!s.tailBegun()) {
            s.tick(now, 10f, false);
            now += 33;
            assertTrue(now < 30_000);
        }
        s.tick(now += 33, 1f, false);
        assertFalse(s.tailBegun() && !s.finished());
        for (int i = 0; i < 800; i++) {
            s.tick(now += 33, 10f, false);
        }
        assertEquals(id(419), s.frameA());
    }

    @Test
    public void aFailedStartFreezesEverything() throws IOException {
        BootPack pack = real("boot-seed-rooted.pack");
        if (pack == null) {
            return;
        }
        BootStory s = new BootStory(pack, BootStory.ROOTED_HOLD_MS, true);
        long now = 0;
        for (int i = 0; i < 100; i++) {
            s.tick(now, 4f, false);
            now += 33;
        }
        double at = s.position();
        int a = s.frameA();
        assertTrue(s.sleeping());
        for (int i = 0; i < 300; i++) {
            s.tick(now, 4f, true);
            now += 33;
        }
        assertEquals(at, s.position(), 0);
        assertEquals(a, s.frameA());
        assertFalse(s.moving());
        assertFalse(s.sleeping());
        // and it also freezes in the hold and in away
        BootStory u = new BootStory(pack, 700, true);
        now = 0;
        while (!u.tailBegun()) {
            u.tick(now, 10f, false);
            now += 33;
        }
        for (int i = 0; i < 20; i++) {
            u.tick(now, 10f, false);
            now += 33;
        }
        int frozenAt = u.frameA();
        for (int i = 0; i < 100; i++) {
            u.tick(now, 10f, true);
            now += 33;
        }
        assertEquals(frozenAt, u.frameA());
        assertFalse(u.finished());
    }

    @Test
    public void aRootedBootThatStandsKeepsTheRobotAsleepAndOneThatEndsEarlyPlaysOn() throws IOException {
        BootPack pack = real("boot-seed-rooted.pack");
        if (pack == null) {
            return;
        }
        RootedBootMotion ring = new RootedBootMotion();
        BootStory s = new BootStory(pack, BootStory.ROOTED_HOLD_MS, true);
        double last = 0;
        for (long t = 0; t <= 600_000; t += 100) {
            s.tick(t, ring.ring(t, 5), false);
            assertTrue(s.position() >= last - 1e-9);
            last = s.position();
        }
        // the tree is whole, the robot has not gone: it sleeps (its letters are what moves)
        assertEquals(9.0, last, 1e-9);
        assertFalse(s.tailBegun());
        assertFalse(s.finished());
        assertFalse(s.moving());
        assertTrue(s.sleeping());
        // a boot at its end 3 s in: the parts left play at their own speed without the rests, then the robot goes
        BootStory u = new BootStory(pack, BootStory.ROOTED_HOLD_MS, true);
        long whole = -1;
        for (long t = 0; t <= 20_000; t += 33) {
            u.tick(t, t < 3000 ? 2f : 10f, false);
            if (whole < 0 && u.position() >= 9.0 - 1e-9) {
                whole = t;
            }
        }
        // (with no rests the build takes its own 11.55 s either way)
        assertTrue("whole " + whole, whole > 3000 + 8000 && whole <= u.buildMs() + 100);
        assertTrue(u.finished());
    }

    @Test
    public void theRobotSleepsFromHalfAPartUntilAwayBegins() throws IOException {
        BootPack pack = real("boot-seed-rooted.pack");
        if (pack == null) {
            return;
        }
        BootStory s = new BootStory(pack, BootStory.ROOTED_HOLD_MS, true);
        long now = 0;
        s.tick(now, 0f, false);
        assertFalse(s.sleeping());
        boolean slept = false, sleptInHold = false;
        while (!s.tailBegun() && now < 60_000) {
            now += 33;
            s.tick(now, 10f, false);
            slept |= s.sleeping();
            if (s.position() >= 9.0 - 1e-9 && !s.tailBegun()) {
                sleptInHold |= s.sleeping();
            }
            if (s.position() <= 0.5) {
                assertFalse(s.sleeping());
            }
        }
        assertTrue(slept && sleptInHold);
        assertFalse(s.sleeping());
    }

    @Test
    public void theWayBackReachesItsLastFrameThreeSecondsAfterTheFirstPicture() throws IOException {
        BootPack pack = real("boot-back.pack");
        if (pack == null) {
            return;
        }
        assertEquals(1, pack.parts());
        assertEquals(94, pack.frames());
        assertEquals(93, pack.frameCount(0));
        BootClip c = new BootClip(0, pack.firstFrame(0), pack.frameCount(0), pack.durationMs(0), pack.frames() - 1);
        c.set(0 / 3100.0);
        assertEquals(id(0), c.frameA());
        assertEquals(id(1), c.frameB());
        c.set(1550 / 3100.0);
        assertEquals(id(46), c.frameA());
        assertEquals(0.5f, c.fraction(), 0.01f);
        c.set(3099 / 3100.0);
        assertEquals(id(92), c.frameA());
        assertEquals(id(93), c.frameB());
        // the clip is time-driven: at 3.2 s (and for ever after) the last frame is held
        c.set(3200 / (double) c.durationMs());
        assertEquals(id(93), c.frameA());
        assertEquals(id(93), c.frameB());
        assertEquals(0f, c.fraction(), 0f);
        assertTrue(c.durationMs() <= 3200);
    }

    @Test
    public void packsThatAreNotTheStorysAreRefused() throws IOException {
        BootPack back = real("boot-back.pack");
        if (back == null) {
            return;
        }
        try {
            new BootStory(back, 400, false);
            fail();
        } catch (IllegalArgumentException expected) {
            // one part is no story
        }
        try {
            new BootClip(0, 0, 0, 100, 5);
            fail();
        } catch (IllegalArgumentException expected) {
            // a clip with no frames
        }
    }

    @Test
    public void everyFrameTheRealPacksNameIsThereAndIsAWebP() throws IOException {
        BootPack seed = real("boot-seed.pack");
        BootPack rooted = real("boot-seed-rooted.pack");
        BootPack back = real("boot-back.pack");
        if (seed == null || rooted == null || back == null) {
            return;
        }
        assertEquals(720, seed.side());
        assertEquals(720, rooted.side());
        assertEquals(720, back.side());
        // rootless and rooted: parts 0 to 8 as before, part 9 the time-driven one
        int[] counts = {18, 42, 33, 20, 36, 12, 40, 80, 64};
        int[] ms = {600, 1400, 1100, 800, 1500, 500, 1500, 1900, 1800};
        for (int i = 0; i < 9; i++) {
            assertEquals(counts[i], seed.frameCount(i));
            assertEquals(ms[i], seed.durationMs(i));
        }
        assertEquals(74, seed.frameCount(9));
        assertEquals(2450, seed.durationMs(9));
        assertEquals(48, rooted.frameCount(9));
        assertEquals(1600, rooted.durationMs(9));
        byte[] into = new byte[Math.max(Math.max(seed.longestFrame(), rooted.longestFrame()), back.longestFrame())];
        BootPack[] packs = {seed, rooted};
        for (int which = 0; which < 2; which++) {
            BootPack p = packs[which];
            BootStory s = new BootStory(p, which == 0 ? 400 : 700, which == 1);
            RootedBootMotion ring = new RootedBootMotion();
            for (long t = 0; t <= 50_000; t += 33) {
                s.tick(t, ring.ring(t, which == 0 ? rootlessStage(t / 1000.0) : rootedStage(t / 1000.0)), false);
                check(p, into, s.frameA(), s.frameB(), s.frameAhead());
                assertTrue(s.fraction() >= 0f && s.fraction() < 1.0001f);
            }
        }
        BootClip c = new BootClip(0, 0, back.frameCount(0), back.durationMs(0), back.frames() - 1);
        for (long t = 0; t <= 4000; t += 33) {
            c.set(t / (double) c.durationMs());
            check(back, into, c.frameA(), c.frameB(), c.frameAhead());
        }
    }

    private static void check(BootPack p, byte[] into, int... ids) {
        for (int id : ids) {
            int frame = BootFrames.frameOf(id);
            assertEquals(0, BootFrames.packOf(id));
            assertTrue("frame " + frame, frame >= 0 && frame < p.frames());
            p.readFrame(frame, into);
            if (p.video()) {
                // a temporal unit of the video: it starts with a temporal delimiter
                assertEquals(0x12, into[0]);
                assertEquals(0, into[1]);
            } else {
                assertEquals('R', into[0]);
                assertEquals('W', into[8]);
            }
        }
    }

    @Test
    public void theLettersRiseByTheClockAndFadeInAndOut() {
        for (int i = 0; i < BootZ.LETTERS; i++) {
            for (long t = 0; t < 10_000; t += 97) {
                double p = BootZ.phase(i, t);
                assertTrue(p >= 0 && p < 1);
            }
        }
        // three letters, a third of a round apart
        assertEquals(1.0 / 3, BootZ.phase(1, 0) - BootZ.phase(0, 0), 1e-9);
        // a round takes 1 / 0.42 s
        assertEquals(BootZ.phase(0, 500), BootZ.phase(0, 500 + Math.round(1000 / 0.42)), 0.002);
        double side = 1000;
        assertEquals(660, BootZ.x(0, 0, side) - 15 * Math.sin(0), 1e-6);
        assertEquals(290, BootZ.y(0, side), 1e-9);
        assertEquals(290 - 230, BootZ.y(1, side), 1e-9);
        assertEquals(26, BootZ.size(0, side), 1e-9);
        assertEquals(66, BootZ.size(1, side), 1e-9);
        assertEquals(0, BootZ.alpha(0, 1), 1e-12);
        assertEquals(0.85, BootZ.alpha(0.5, 1), 1e-12);
        assertEquals(0.425, BootZ.alpha(0.5, 0.5), 1e-12);
        assertEquals(0, BootZ.alpha(1, 1), 1e-9);
    }
}
