package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** The first run's tree: its pack and track as they ship, its playhead (OrchardPlay) and the answer's words. */
public class OrchardTest {
    private static final String DIR = "src/main/assets/boot/";

    private static BootPack pack() throws IOException {
        return BootPack.parse(ByteBuffer.wrap(Files.readAllBytes(new File(DIR + "boot-orchard.pack").toPath())));
    }

    private static String track() throws IOException {
        return new String(Files.readAllBytes(new File(DIR + "boot-orchard.track").toPath()), StandardCharsets.UTF_8);
    }

    /** Runs @p for @ms in 16 ms steps from @from; returns the end. */
    private static long run(OrchardPlay p, long from, long ms) {
        long t = from;
        for (; t < from + ms; t += 16) {
            p.tick(t);
        }
        return t;
    }

    @Test
    public void theShippedPackAndTrackFitEachOther() throws IOException {
        BootPack k = pack();
        assertTrue(OrchardPlay.fits(k));
        OrchardTrack t = OrchardTrack.parse(track(), k.frames());
        assertNotNull(t);
        float[] at = new float[3];
        assertFalse(t.first(0, 1, 0f, at));
        // the first apple's way ends where it hangs, so nothing jumps when the tree stands
        int end = k.firstFrame(OrchardPlay.GROWN);
        assertTrue(t.first(end, end, 0f, at));
        for (int i = 0; i < 3; i++) {
            assertEquals(t.hook(0)[i], at[i], i < 2 ? 3f : 0.05f);
        }
        // two at the left, two at the right
        assertTrue(t.hook(0)[0] < 0 && t.hook(2)[0] < 0 && t.hook(1)[0] > 0 && t.hook(3)[0] > 0);
    }

    @Test
    public void aBrokenTrackIsNoTrack() {
        assertNull(OrchardTrack.parse(null, 10));
        assertNull(OrchardTrack.parse("hook 1 2 3\n", 10));
        assertNull(OrchardTrack.parse("hook 1 2 3\nhook 1 2 3\nhook 1 2 3\nhook 1 2 3\nat 10 1 2 3\n", 10));
        assertNull(OrchardTrack.parse("hook 1 2 x\n", 10));
    }

    @Test
    public void theSeedWaitsUntilItIsPlanted() throws IOException {
        BootPack k = pack();
        OrchardPlay p = new OrchardPlay(k, false);
        long t = run(p, 1000, 10_000);
        assertTrue(p.waiting());
        assertTrue(p.frameA() < k.firstFrame(1));
        p.aim(OrchardPlay.PLANTED);
        run(p, t, 1200);
        assertFalse(p.waiting());
        assertTrue(p.frameA() >= k.firstFrame(1));
    }

    @Test
    public void theTreeNeverGoesBackAndStopsWhereTheCheckIs() throws IOException {
        OrchardPlay p = new OrchardPlay(pack(), false);
        p.aim(3);
        long t = 0;
        double last = 0;
        boolean planted = false;
        for (; t < 8000; t += 16) {
            p.tick(t);
            if (planted) {
                assertTrue(p.position() >= last);
            }
            planted = !p.waiting();
            last = p.position();
        }
        assertEquals(3.0, p.position(), 0.001);
        p.aim(2);
        run(p, t, 500);
        assertEquals(3.0, p.position(), 0.001);
        assertEquals(-1, p.grownFor(t));
    }

    @Test
    public void grownItStandsAndLoops() throws IOException {
        BootPack k = pack();
        OrchardPlay p = new OrchardPlay(k, false);
        p.snap(OrchardPlay.JAR);
        p.aim(OrchardPlay.GROWN);
        long t = run(p, 0, 4000);
        assertTrue(p.grown());
        assertTrue(p.grownFor(t) > 0);
        run(p, t, 20_000);
        assertTrue(p.frameA() >= k.firstFrame(OrchardPlay.GROWN) && p.frameA() < k.frames());
    }

    @Test
    public void onceTheCheckIsOverTheTreeHurries() throws IOException {
        BootPack k = pack();
        OrchardPlay p = new OrchardPlay(k, false);
        p.aim(OrchardPlay.GROWN);
        int slow = 0;
        for (int i = 1; i < OrchardPlay.GROWN; i++) {
            slow += k.durationMs(i);
        }
        long t = 0;
        while (!p.grown() && t < 60_000) {
            p.tick(t += 16);
        }
        assertTrue(p.grown());
        assertTrue(t + " of " + slow, t < slow * 0.75);
    }

    @Test
    public void withAnimationsOffItIsThereAtOnce() throws IOException {
        OrchardPlay p = new OrchardPlay(pack(), true);
        p.tick(0);
        int a = p.frameA();
        p.tick(1500);
        assertEquals(a, p.frameA());
        p.aim(OrchardPlay.GROWN);
        p.tick(1516);
        assertTrue(p.grown());
        assertTrue(p.grownFor(1516) > 100_000);
        assertEquals(0f, p.fraction(), 0f);
    }

    private static OnboardingPick.Pick pick(boolean... yes) {
        OnboardingPick.Pick p = new OnboardingPick.Pick();
        for (int i = 0; i < yes.length; i++) {
            String n = OnboardingPick.SYSTEMS[i][0];
            p.systems.add(new OnboardingPick.Row(n, yes[i], yes[i] ? "yes" : "no", n + ": needs more.", yes[i] ? OnboardingPick.SYSTEMS[i][1] : ""));
        }
        return p;
    }

    @Test
    public void theAnswerNamesWhatRuns() {
        assertEquals("This phone can run all four", OnboardingPick.heading(pick(true, true, true, true)));
        assertEquals("This phone can run iOS 27, iOS 16 and watchOS", OnboardingPick.heading(pick(true, false, true, true)));
        assertEquals("This phone can run macOS", OnboardingPick.heading(pick(false, true, false, false)));
        assertEquals("None of them fits this phone", OnboardingPick.heading(pick(false, false, false, false)));
        // no ARM phone: no rows at all
        assertEquals("None of them fits this phone", OnboardingPick.heading(new OnboardingPick.Pick()));
    }

    @Test
    public void theButtonGetsTheProposedSystemOnlyWhereItsRowSaysYes() {
        OnboardingPick.Pick p = pick(true, true, false, false);
        p.guest = TestedPhones.IOS27;
        assertEquals("iOS 27", p.first().name);
        // it fits the phone, but not its free storage
        p = pick(false, true, true, false);
        p.guest = TestedPhones.IOS27;
        assertEquals("macOS", p.first().name);
        assertNull(pick(false, false, false, false).first());
    }

    @Test
    public void anOpenedAppleSaysTheReasonWithoutItsNameTwice() {
        assertEquals("Needs more.", OnboardingPick.opened(pick(false).systems.get(0)));
        assertEquals("11 GB", OnboardingPick.opened(new OnboardingPick.Row("iOS 27", true, "yes", "long", "ios27", "11 GB")));
    }

    @Test
    public void everyAppleIsASystemOfTheAnswer() {
        for (int i = 0; i < OrchardStage.HANGING; i++) {
            HostedSystem s = OrchardStage.SYSTEMS[i];
            boolean found = false;
            for (String[] row : OnboardingPick.SYSTEMS) {
                found |= row[0].equals(s.name);
            }
            assertTrue(s.name, found);
        }
    }
}
